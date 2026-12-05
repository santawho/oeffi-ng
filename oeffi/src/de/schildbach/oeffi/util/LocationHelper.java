/*
 * Copyright the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.oeffi.util;

import static java.util.concurrent.TimeUnit.NANOSECONDS;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;

import androidx.annotation.RequiresPermission;
import androidx.core.content.ContextCompat;

import de.schildbach.oeffi.Constants;
import de.schildbach.pte.dto.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LocationHelper {
    public interface Callback {
        void onLocationStart(String provider);

        void onLocationStop(boolean timedOut);

        void onLocation(Point here);

        void onLocationFail();
    }

    private final Context context;
    private final LocationManager manager;
    private final Handler handler = new Handler();
    private LocationListener listener;
    private final Callback callback;
    private long startTime;

    private static final Logger log = LoggerFactory.getLogger(LocationHelper.class);

    public LocationHelper(final Context context, final Callback callback) {
        this.context = context;
        this.manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        this.callback = callback;
    }

    @RequiresPermission(allOf = {Manifest.permission.ACCESS_COARSE_LOCATION})
    public void startLocation(final Criteria criteria, final long timeout) {
        startLocation(criteria, Constants.MINUTE_IN_MILLIS, timeout);
    }

    @RequiresPermission(allOf = {Manifest.permission.ACCESS_COARSE_LOCATION})
    public void startLocation(final Criteria criteria, final long includeLastKnownIfYoungerThanMillis, final long timeout) {
        if (isRunning())
            throw new IllegalStateException();

        startTime = System.currentTimeMillis();

        final String provider = manager.getBestProvider(criteria, true);

        if ("static".equals(provider)) {
            // special handling for Google TV
            final Location location = manager.getLastKnownLocation(provider);
            if (location.getLatitude() != 0 || location.getLongitude() != 0) {
                log.info("LocationHelper returned static {}", location);
                callback.onLocation(locationToPoint(location));
            }
        } else if (provider != null) {
            callback.onLocationStart(provider);

            final String gpsProvider = LocationManager.GPS_PROVIDER;
            // also start GPS provider explicitly
            final boolean useGPSproviderExplicitly = !gpsProvider.equals(provider)
                    && ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;

            if (includeLastKnownIfYoungerThanMillis > 0) {
                final Location gpsLocation = useGPSproviderExplicitly ? manager.getLastKnownLocation(gpsProvider) : null;
                final Location regularLocation = manager.getLastKnownLocation(provider);
                final Location location;
                if (gpsLocation == null)
                    location = regularLocation;
                else if (regularLocation == null)
                    location = gpsLocation;
                else if (gpsLocation.getElapsedRealtimeNanos() > regularLocation.getElapsedRealtimeNanos())
                    location = gpsLocation;
                else
                    location = regularLocation;

                if (location != null && (location.getLatitude() != 0 || location.getLongitude() != 0)) {
                    final long ageNanos = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
                    if (NANOSECONDS.toMillis(ageNanos) > includeLastKnownIfYoungerThanMillis) {
                        log.info("ignoring too old last known {}", location);
                    } else {
                        log.info("LocationHelper returned last known {}", location);
                        callback.onLocation(locationToPoint(location));
                    }
                }
            }

            listener = new LocationListener() {
                private boolean regularRunning = true;
                private boolean gpsRunning = useGPSproviderExplicitly;

                public void onLocationChanged(final Location location) {
                    // early remove listener, just to make sure no location updates pile up while callback is
                    // running
                    // manager.removeUpdates(this);

                    log.info("LocationHelper took {} ms, returned {}", System.currentTimeMillis() - startTime, location);

                    final String fromProvider = location.getProvider();
                    if (fromProvider.equals(provider))
                        regularRunning = false;
                    else if (fromProvider.equals(gpsProvider))
                        gpsRunning = false;

                    callback.onLocation(locationToPoint(location));

                    if (!regularRunning && !gpsRunning)
                        stop(false);
                }

                public void onProviderDisabled(final String provider) {
                }

                public void onProviderEnabled(final String provider) {
                }

                public void onStatusChanged(final String provider, final int status, final Bundle extras) {
                }
            };

            manager.requestLocationUpdates(provider, 100, 0, listener);

            if (useGPSproviderExplicitly)
                manager.requestLocationUpdates(gpsProvider, 100, 0, listener);

            if (timeout > 0) {
                handler.postDelayed(() -> {
                    log.info("LocationHelper timed out");
                    stop(true);
                }, timeout);
            }
        } else {
            log.info("LocationHelper failed");
            callback.onLocationFail();
        }
    }

    public void stop() {
        stop(false);
    }

    private void stop(final boolean timedOut) {
        handler.removeCallbacksAndMessages(null);

        if (listener != null) {
            manager.removeUpdates(listener);
            listener = null;

            callback.onLocationStop(timedOut);
        }
    }

    public boolean isRunning() {
        return listener != null;
    }

    public static Point locationToPoint(final Location location) {
        return Point.fromDouble(location.getLatitude(), location.getLongitude());
    }
}
