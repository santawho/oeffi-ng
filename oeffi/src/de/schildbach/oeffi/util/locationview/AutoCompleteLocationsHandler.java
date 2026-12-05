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

package de.schildbach.oeffi.util.locationview;

import android.Manifest;
import android.app.Activity;
import android.app.ProgressDialog;
import android.content.pm.PackageManager;
import android.location.Criteria;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.util.LocationHelper;
import de.schildbach.oeffi.util.LocationUtils;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.Product;

public class AutoCompleteLocationsHandler {
    public static final String HERE_LOCATION = "@here";

    public static class Result {
        public boolean success;
        public Location location;
    }
    private final Activity activity;
    private final NetworkId network;
    private final String usage;
    private final Handler handler;
    private final Set<Product> preferredProducts;
    private final AtomicInteger numAwaitedLocations = new AtomicInteger();
    private final AtomicInteger numBadLocations = new AtomicInteger();
    private final List<Runnable> jobs = new ArrayList<>();
    private Consumer<Result> readyListener;
    private ProgressDialog progressDialog;

    public AutoCompleteLocationsHandler(
            final Activity activity,
            final NetworkId network,
            final String usage,
            final Handler handler,
            final Set<Product> preferredProducts) {
        this.activity = activity;
        this.network = network;
        this.usage = usage;
        this.handler = handler;
        this.preferredProducts = preferredProducts;
    }

    public void addJob(final CharSequence constraint, final @NonNull LocationView locationView) {
        addJob(constraint, locationView, locationView.isStationsOnly());
    }

    public void addJob(final CharSequence constraint, final boolean stationsOnly) {
        addJob(constraint, null, stationsOnly);
    }

    private void addJob(final CharSequence constraint, final LocationView locationView, final boolean stationsOnly) {
        if (locationView != null)
            locationView.reset();
        if (constraint == null)
            return;

        final boolean isHereLocation = constraint.equals(HERE_LOCATION)
                && ContextCompat.checkSelfPermission(activity,
                    Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;

        if (locationView != null) {
            if (isHereLocation) {
                locationView.setToCurrentLocation();
            } else {
                locationView.setLocation(null);
                locationView.setText(constraint);
            }
        }

        jobs.add(() -> {
            if (isHereLocation) {
                final LocationHelper locationHelper = new LocationHelper(
                        activity,
                        new LocationHelper.Callback() {
                            boolean done;

                            void onLocationFinished() {
                                if (!done) {
                                    done = true;
                                    jobFinished(null);
                                }
                            }

                            @Override
                            public void onLocationStart(final String provider) {
                            }

                            @Override
                            public void onLocationStop(final boolean timedOut) {
                                onLocationFinished();
                            }

                            @Override
                            public void onLocationFail() {
                                onLocationFinished();
                            }

                            @Override
                            public void onLocation(final Point here) {
                                if (done)
                                    return;
                                done = true;
                                final Location location = LocationUtils.locationFromCoord(here);
                                activity.runOnUiThread(() -> {
                                    if (locationView != null)
                                        locationView.setLocation(location);
                                    jobFinished(location);
                                });
                            }
                        });
                final Criteria criteria = new Criteria();
                criteria.setPowerRequirement(Criteria.POWER_MEDIUM);
                criteria.setAccuracy(Criteria.ACCURACY_COARSE);
                locationHelper.startLocation(criteria, Constants.LOCATION_FOREGROUND_UPDATE_TIMEOUT_MS);
            } else {
                final List<LocationSuggestionsCollector.Result> locations = LocationSuggestionsCollector.collectSuggestions(
                        constraint.toString(),
                        stationsOnly
                                ? EnumSet.of(LocationType.STATION)
                                : EnumSet.of(LocationType.STATION, LocationType.ADDRESS, LocationType.POI),
                        network, usage, null);
                final Location location = getMatchingLocation(locations);
                if (location != null) {
                    activity.runOnUiThread(() -> {
                        if (locationView != null)
                            locationView.setLocation(location);
                        jobFinished(location);
                    });
                } else {
                    jobFinished(null);
                }
            }
        });
    }

    private Location getMatchingLocation(final List<LocationSuggestionsCollector.Result> locations) {
        if (locations == null || locations.isEmpty())
            return null;
        int numLocationsChecked = 0;
        int bestMatchNumProducts = 0;
        Location bestMatchLocation = null;
        for (final LocationSuggestionsCollector.Result locationResult : locations) {
            final Location location = locationResult.location;
            final Set<Product> locationProducts = location.products;
            if (locationProducts == null) {
                // no products, then this location was maybe loaded from the history database
                // a bit hacky, but then this is a bestmatch
                bestMatchLocation = location;
                break;
            }
            int numMatches = 0;
            for (final Product preferredProduct : preferredProducts) {
                if (locationProducts.contains(preferredProduct))
                    numMatches += 1;
            }
            if (bestMatchLocation == null || numMatches > bestMatchNumProducts) {
                bestMatchLocation = location;
                bestMatchNumProducts = numMatches;
            }

            numLocationsChecked += 1;
            if (numLocationsChecked >= 3)
                break;
        }
        return bestMatchLocation;
    }

    public void start(final Consumer<Result> readyListener) {
        this.readyListener = readyListener;
        final int numJobs = jobs.size();
        numAwaitedLocations.set(numJobs);
        numBadLocations.set(numJobs);

        progressDialog = ProgressDialog.show(activity, null,
                activity.getString(R.string.locations_query_progress),
                true, true, dialog -> {
                    // cancelled
                    numAwaitedLocations.set(-1); // set so that it never will decrement to zero
                });
        progressDialog.setCanceledOnTouchOutside(false);

        for (final Runnable job : jobs)
            handler.post(job);
    }

    private void jobFinished(final Location location) {
        if (location != null)
            numBadLocations.decrementAndGet();
        final boolean allReady = numAwaitedLocations.decrementAndGet() == 0;
        if (allReady) {
            progressDialog.dismiss();
            if (readyListener != null) {
                final Result result = new Result();
                result.success = numBadLocations.get() <= 0;
                result.location = location;
                readyListener.accept(result);
            }
        }
    }
}
