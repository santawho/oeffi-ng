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

package de.schildbach.oeffi.widget;

import android.Manifest;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Criteria;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.RemoteViews;

import androidx.core.content.ContextCompat;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.Constants;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.stations.DeparturesActivity;
import de.schildbach.oeffi.stations.FavoriteStationsProvider;
import de.schildbach.oeffi.stations.QueryDeparturesRunnable;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.GeoUtils;
import de.schildbach.oeffi.util.LocationHelper;
import de.schildbach.oeffi.util.Objects;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.exception.RateLimitException;
import de.schildbach.pte.provider.NetworkProvider;
import de.schildbach.pte.dto.Departure;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.QueryDeparturesResult;
import de.schildbach.pte.dto.StationDepartures;
import de.schildbach.pte.exception.BlockedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLException;

import java.io.Serial;
import java.io.Serializable;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class NearestFavoriteStationWidgetService extends JobService {
    private static Refresher refresher;
    private static final int JOB_ID_PERIODIC = 0;
    private static final int JOB_ID_IMMEDIATE = 1;

    private static final Logger log = LoggerFactory.getLogger(NearestFavoriteStationWidgetService.class);

    public static void schedulePeriodic(final Context context) {
        final JobScheduler jobScheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        final ComponentName providerName = new ComponentName(context, NearestFavoriteStationWidgetProvider.class);
        final boolean haveWidgets = AppWidgetManager.getInstance(context).getAppWidgetIds(providerName).length > 0;
        if (haveWidgets) {
            final JobInfo.Builder jobInfo = new JobInfo.Builder(JOB_ID_PERIODIC, new ComponentName(context,
                    NearestFavoriteStationWidgetService.class));
            jobInfo.setPeriodic(Constants.MINUTE_IN_MILLIS * 15);
            jobInfo.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            final JobInfo job = jobInfo.build();
            jobScheduler.schedule(job);
            log.info("Scheduled periodic job: {}", job);
        } else {
            jobScheduler.cancelAll();
        }
    }

    public static void scheduleImmediate(final Context context) {
        final JobScheduler jobScheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        final ComponentName providerName = new ComponentName(context, NearestFavoriteStationWidgetProvider.class);
        final boolean haveWidgets = AppWidgetManager.getInstance(context).getAppWidgetIds(providerName).length > 0;
        if (haveWidgets) {
            final JobInfo.Builder jobInfo = new JobInfo.Builder(JOB_ID_IMMEDIATE, new ComponentName(context,
                    NearestFavoriteStationWidgetService.class));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                jobInfo.setExpedited(true);
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                jobInfo.setImportantWhileForeground(true);
            jobInfo.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            final JobInfo job = jobInfo.build();
            jobScheduler.schedule(job);
            log.info("Scheduled immediate job: {}", job);
        } else {
            jobScheduler.cancelAll();
        }
    }

//    @Override
//    public void onCreate() {
//        super.onCreate();
//    }
//
//    @Override
//    public void onDestroy() {
//        super.onDestroy();
//    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        log.info("Job started: {}", params);
        if (refresher == null)
            refresher = new Refresher();
        refresher.schedule(this, params);
        return true;
    }

    @Override
    public boolean onStopJob(final JobParameters params) {
        log.info("Job stopped: {}", params);
        return false;
    }

    private static class Refresher extends ContextWrapper {
        private final AppWidgetManager appWidgetManager;
        private final LocationManager locationManager;
        private final ContentResolver contentResolver;
        private final Executor executor = Executors.newFixedThreadPool(2);
        private final HandlerThread backgroundThread;
        private final Handler backgroundHandler;

        public Refresher() {
            super(Application.getInstance());

            appWidgetManager = AppWidgetManager.getInstance(this);
            locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            contentResolver = getContentResolver();
            backgroundThread = new HandlerThread("widgetServiceThread", Process.THREAD_PRIORITY_BACKGROUND);
            backgroundThread.start();
            backgroundHandler = new Handler(backgroundThread.getLooper());
        }

        public void destroy() {
            backgroundThread.getLooper().quit();
        }

        public void schedule(final NearestFavoriteStationWidgetService service, final JobParameters params) {
            executor.execute(() -> {
                new Job().run();
                service.jobFinished(params, false);
                log.info("Job finished: {}", params);
            });
        }

        private class Job implements Runnable {
            @Override
            public void run() {
                final ComponentName providerName = new ComponentName(Refresher.this, NearestFavoriteStationWidgetProvider.class);
                final int[] allAppWidgetIds = appWidgetManager.getAppWidgetIds(providerName);
                int[] nearbyAppWidgetIds = new int[allAppWidgetIds.length];
                int numNearby = 0;
                for (final int appWidgetId : allAppWidgetIds) {
                    nearbyAppWidgetIds[numNearby] = appWidgetId;
                    numNearby += 1;
//                    final Bundle options = appWidgetManager.getAppWidgetOptions(appWidgetId);
//                    if (options != null) {
//                        final Location location = (Location) options.getSerializable(OPTIONS_KEY_LOCATION);
//                        if (location != null) {
//                            numNearby -= 1;
//                            final NetworkId networkId = NetworkId.valueOf(options.getString(OPTIONS_KEY_NETWORK_ID));
//                            updateWidget(
//                                    appWidgetId,
//                                    networkId,
//                                    location,
//                                    -9999.9f);
//                        }
//                    }
                    final WidgetConfiguration config = getWidgetConfig(appWidgetId);
                    if (config != null) {
                        numNearby -= 1;
                        updateWidget(
                                appWidgetId,
                                config.name,
                                config.networkId,
                                config.location,
                                -9999.9f);
                    }
                }

                if (numNearby == 0)
                    return;
                nearbyAppWidgetIds = Arrays.copyOf(nearbyAppWidgetIds, numNearby);

                if (ContextCompat.checkSelfPermission(Refresher.this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ContextCompat.checkSelfPermission(Refresher.this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED)) {
                    final PendingIntent intent = PendingIntent.getActivity(
                            Refresher.this, 0,
                            new Intent(Refresher.this, NearestFavoriteStationsWidgetPermissionActivity.class),
                            PendingIntent.FLAG_IMMUTABLE);
                    widgetsMessage(nearbyAppWidgetIds, getString(R.string.nearest_favorite_station_widget_no_location_permission), intent);
                    log.info("No location permission");
                    return;
                }

                log.info("Available location providers: {}", locationManager.getAllProviders());
                final String provider;
                if (locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                    // prefer fused provider from Google Play Services
                    provider = LocationManager.FUSED_PROVIDER;
                } else {
                    // otherwise, we want to use as little power as possible
                    final Criteria criteria = new Criteria();
                    criteria.setPowerRequirement(Criteria.POWER_LOW);
                    provider = locationManager.getBestProvider(criteria, true);
                    if (provider == null || LocationManager.PASSIVE_PROVIDER.equals(provider)) {
                        widgetsMessage(nearbyAppWidgetIds, getString(R.string.acquire_location_no_provider), null);
                        log.info("No location provider found");
                        return;
                    }
                }

                widgetsHeader(nearbyAppWidgetIds, getString(R.string.acquire_location_start, provider));
                log.info("Acquiring {} location", provider);

                final CompletableFuture<android.location.Location> future = new CompletableFuture<>();
                locationManager.requestSingleUpdate(provider, new LocationListener() {
                    public void onLocationChanged(final android.location.Location location) {
                        future.complete(location);
                    }

                    public void onProviderEnabled(final String provider) {
                    }

                    public void onProviderDisabled(final String provider) {
                    }

                    public void onStatusChanged(final String provider, final int status, final Bundle extras) {
                    }
                }, backgroundHandler.getLooper());

                try {
                    final android.location.Location here = future.get(Constants.LOCATION_BACKGROUND_UPDATE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    log.info("Widgets: {}, location: {}", Arrays.toString(nearbyAppWidgetIds), here);
                    handleLocation(nearbyAppWidgetIds, here);
                } catch (final TimeoutException x) {
                    log.info("Widgets: {}, location timed out after {} ms", Arrays.toString(nearbyAppWidgetIds),
                            Constants.LOCATION_BACKGROUND_UPDATE_TIMEOUT_MS);
                    widgetsHeader(nearbyAppWidgetIds, getString(R.string.acquire_location_timeout));
                } catch (final InterruptedException | ExecutionException x) {
                    throw new RuntimeException(x);
                }
            }

            private void widgetsMessage(
                    final int[] appWidgetIds,
                    final String message,
                    final PendingIntent intent) {
                for (final int appWidgetId : appWidgetIds) {
                    final RemoteViews views = new RemoteViews(getPackageName(), R.layout.station_widget_content);
                    setMessage(views, message);
                    views.setTextViewText(R.id.station_widget_distance, null);
                    views.setTextViewText(R.id.station_widget_lastupdated, null);
                    views.setTextViewText(R.id.station_widget_header,
                            getString(R.string.nearest_favorite_station_widget_label));
                    views.setOnClickPendingIntent(R.id.station_widget_content,
                            intent != null ? intent : clickIntent(appWidgetId));
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                }
            }

            private void widgetsHeader(final int[] appWidgetIds, final String message) {
                for (final int appWidgetId : appWidgetIds) {
                    final RemoteViews views = new RemoteViews(getPackageName(), R.layout.station_widget_content);
                    setHeader(views, appWidgetId, message);
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                }
            }

            private void handleLocation(final int[] appWidgetIds, final android.location.Location androidLocation) {
                // determine nearest station
                final List<Favorite> favorites = new ArrayList<>();

                final Cursor favCursor = contentResolver.query(FavoriteStationsProvider.CONTENT_URI(), null,
                        FavoriteStationsProvider.KEY_TYPE + "=?",
                        new String[]{String.valueOf(FavoriteStationsProvider.TYPE_FAVORITE)}, null);

                if (favCursor != null) {
                    final int networkCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NETWORK);
                    final int stationIdCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_ID);
                    final int stationTypeCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_TYPE);
                    final int stationPlaceCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PLACE);
                    final int stationNameCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NAME);
                    final int stationLatCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LAT);
                    final int stationLonCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LON);
                    final int stationNickNameCol = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NICKNAME);
                    final int stationProductsC = favCursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PRODUCTS);

                    while (favCursor.moveToNext()) {
                        final LocationType stationType = LocationType.valueOf(favCursor.getString(stationTypeCol));
                        if (stationType != LocationType.STATION)
                            continue;
                        final String network = favCursor.getString(networkCol);
                        final String stationId = favCursor.getString(stationIdCol);
                        final String stationPlace = favCursor.getString(stationPlaceCol);
                        final String stationName = favCursor.getString(stationNameCol);
                        final String stationNickName = favCursor.getString(stationNickNameCol);
                        final Set<Product> products = Product.fromCodes(favCursor.getString(stationProductsC));
                        final int lat = favCursor.getInt(stationLatCol);
                        final int lon = favCursor.getInt(stationLonCol);
                        final Point stationPoint = (lat == 0 && lon == 0) ? null : Point.from1E6(lat, lon);

                        try {
                            final NetworkId networkId = NetworkId.valueOf(network);
                            NetworkProviderFactory.provider(networkId); // check if existent

                            final Favorite favorite = new Favorite(
                                    networkId,
                                    stationId, stationType, stationPlace, stationName,
                                    stationNickName,
                                    products,
                                    stationPoint,
                                    stationPoint == null ? 99999999.9f : GeoUtils.distanceBetween(
                                            LocationHelper.locationToPoint(androidLocation),
                                            stationPoint).distanceInMeters);
                            favorites.add(favorite);
                        } catch (final IllegalArgumentException x) {
                            log.info("Unknown network {}, favorite {}", network, stationId);
                        }
                    }

                    favCursor.close();

                    Collections.sort(favorites);
                    Arrays.sort(appWidgetIds);
                    log.info("Distributing {} station favorites to {} app widgets", favorites.size(), appWidgetIds.length);

                    final int numFavorites = favorites.size();
                    for (int i = 0; i < appWidgetIds.length; i++) {
                        final int appWidgetId = appWidgetIds[appWidgetIds.length - i - 1];

                        if (numFavorites > 0) {
                            final Favorite favorite = favorites.get(i % numFavorites);
                            log.debug("Favorite: {}", favorite);

                            final String name;
                            if (favorite.nickLocation != null)
                                name = favorite.nickLocation.uniqueShortName();
                            else
                                name = favorite.location.uniqueShortName();

                            updateWidget(
                                    appWidgetId,
                                    name,
                                    favorite.networkId,
                                    favorite.location,
                                    favorite.distance);
                        } else {
                            final RemoteViews views = new RemoteViews(getPackageName(), R.layout.station_widget_content);
                            views.setViewVisibility(R.id.station_widget_departures, View.GONE);
                            views.setViewVisibility(R.id.station_widget_message, View.GONE);

                            setMessage(views, getString(R.string.nearest_favorite_station_widget_no_favorites));
                            views.setTextViewText(R.id.station_widget_header, null);
                            appWidgetManager.updateAppWidget(appWidgetId, views);
                        }
                    }
                }
            }

            private void updateWidget(
                    final int appWidgetId,
                    final String aName,
                    final NetworkId networkId,
                    final Location location,
                    final float distance) {
                final String name = aName != null ? aName : location.uniqueShortName();

                final RemoteViews views = new RemoteViews(getPackageName(), R.layout.station_widget_content);
                views.setViewVisibility(R.id.station_widget_departures, View.GONE);
                views.setViewVisibility(R.id.station_widget_message, View.GONE);

                if (distance >= 0) {
                    views.setViewVisibility(R.id.station_widget_distance, View.VISIBLE);
                    views.setTextViewText(R.id.station_widget_distance,
                            Formats.formatDistance(distance, false));
                }

                setHeader(views, appWidgetId, getString(R.string.nearest_favorite_station_widget_loading));
                appWidgetManager.updateAppWidget(appWidgetId, views);

                final NetworkProvider networkProvider = NetworkProviderFactory.provider(networkId);
                final boolean canShowJourneys = networkProvider.hasCapabilities(NetworkProvider.Capability.JOURNEY);

                try {
                    final QueryDeparturesResult result = networkProvider.queryDepartures(
                            location.id,
                            new Date(),
                            100,
                            NetworkProvider.EquivalentStationsMode.USE_META,
                            null);
                    final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(Refresher.this);
                    setResult(views, appWidgetId, networkId, result, name, location, timeFormat, canShowJourneys);
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                } catch (final ConnectException x) {
                    setHeader(views, appWidgetId, name);
                    setMessage(views, getString(R.string.nearest_favorite_station_widget_error_connect));
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                    log.info("Could not query departures for station " + location.id, x);
                } catch (final BlockedException | RateLimitException x) {
                    setHeader(views, appWidgetId, name);
                    setMessage(views, getString(R.string.nearest_favorite_station_widget_error_blocked, x.getUrl().host()));
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                    log.info("Could not query departures for station " + location.id, x);
                } catch (final SSLException x) {
                    setHeader(views, appWidgetId, name);
                    setMessage(views, getString(R.string.nearest_favorite_station_widget_error_ssl, x.getMessage()));
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                    log.info("Could not query departures for station " + location.id, x);
                } catch (final Exception x) {
                    setHeader(views, appWidgetId, name);
                    setMessage(views, getString(R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
                    appWidgetManager.updateAppWidget(appWidgetId, views);
                    log.info("Could not query departures for station " + location.id, x);
                }
            }

            private void setResult(
                    final RemoteViews views,
                    final int appWidgetId,
                    final NetworkId networkId,
                    final QueryDeparturesResult result,
                    final String aName,
                    final Location location,
                    final java.text.DateFormat timeFormat,
                    final boolean canShowJourneys) {
                final String name = aName != null ? aName : location.uniqueShortName();

                views.setTextViewText(R.id.station_widget_lastupdated,
                        getString(R.string.nearest_favorite_station_widget_lastupdated, timeFormat.format(new Date())));

                views.setTextViewText(R.id.station_widget_header, name);

                if (result.status == QueryDeparturesResult.Status.OK) {
                    setMessage(views, getString(R.string.nearest_favorite_station_widget_no_departures));

                    if (name == null) {
                        // why overwrite name ??
                        final StationDepartures stationDepartures = result.findStationDepartures(location);
                        if (stationDepartures != null && stationDepartures.location.name != null)
                            views.setTextViewText(R.id.station_widget_header, stationDepartures.location.name);
                    }

                    final List<Departure> departures = new ArrayList<>();
                    for (final StationDepartures stationDeparture : result.stationDepartures)
                        departures.addAll(stationDeparture.getNonCancelledDepartures());

                    if (!departures.isEmpty()) {
                        setDeparturesList(views, departures, appWidgetId, networkId, location, canShowJourneys);
                        log.info("Got {} departures for favorite {}", departures.size(), location.toString());
                    } else {
                        log.info("Got no station departures for favorite {}", location.toString());
                    }
                } else {
                    log.info("Got {} for favorite {}", result.toShortString(), location.toString());
                    setMessage(views, getString(QueryDeparturesRunnable.statusMsgResId(result.status)));
                }
            }

            private void setDeparturesList(
                    final RemoteViews views,
                    final List<Departure> departures, final int appWidgetId,
                    final NetworkId networkId, final Location location,
                    final boolean canShowJourneys) {
                views.setViewVisibility(R.id.station_widget_message, View.GONE);
                views.setViewVisibility(R.id.station_widget_departures, View.VISIBLE);

                views.setRemoteAdapter(R.id.station_widget_departures,
                        NearestFavoriteStationWidgetListService.getStartIntent(Refresher.this, appWidgetId, departures, canShowJourneys));

                views.setOnClickPendingIntent(R.id.station_widget_content, clickIntent(appWidgetId));

                views.setPendingIntentTemplate(R.id.station_widget_departures,
                        PendingIntent.getActivity(Refresher.this, 0,
                                DeparturesActivity.fillIntent(
                                        new Intent(Intent.ACTION_MAIN, null, Refresher.this, DeparturesActivity.class)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK),
                                        networkId, location, null),
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));
            }

            private void setHeader(
                    final RemoteViews views,
                    final int appWidgetId, final String message) {
                views.setTextViewText(R.id.station_widget_header, message);
                views.setViewVisibility(R.id.station_widget_message, View.GONE);
                views.setOnClickPendingIntent(R.id.station_widget_content, clickIntent(appWidgetId));
            }

            private void setMessage(
                    final RemoteViews views,
                    final String status) {
                views.setViewVisibility(R.id.station_widget_departures, View.GONE);
                views.setViewVisibility(R.id.station_widget_message, View.VISIBLE);
                views.setTextViewText(R.id.station_widget_message, status);
            }

            private PendingIntent clickIntent(final int appWidgetId) {
                final Intent intent = new Intent(Refresher.this, NearestFavoriteStationWidgetProvider.class);
                intent.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[]{appWidgetId});
                intent.setData(Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME)));
                return PendingIntent.getBroadcast(Refresher.this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            }
        }
    }

    private static class Favorite implements Comparable<Favorite> {
        public final NetworkId networkId;
        public final de.schildbach.pte.dto.Location location;
        public final de.schildbach.pte.dto.Location nickLocation;
        public final float distance;

        public Favorite(
                final NetworkId networkId, final String id, final LocationType type,
                final String place, final String name,
                final String nickName,
                final Set<Product> products,
                final Point coord, final float distance) {
            this.networkId = networkId;
            this.location = new de.schildbach.pte.dto.Location(type, id, coord, place, name, products);
            this.nickLocation = new de.schildbach.pte.dto.Location(type, id, coord,
                    nickName != null ? null : place,
                    nickName != null ? nickName : name,
                    products);
            this.distance = distance;
        }

        public int compareTo(final Favorite other) {
            return Float.compare(this.distance, other.distance);
        }

        @Override
        public String toString() {
            return "Favorite[" + networkId + "," + location.id + ",'" + location.place + "','" + location.name + "'," + distance + "m]";
        }
    }

//    private static String OPTIONS_KEY_NETWORK_ID = "networkId";
//    private static String OPTIONS_KEY_LOCATION = "location";

    public static class WidgetConfiguration implements Serializable {
        @Serial
        private static final long serialVersionUID = -3272993585382827465L;

        String name;
        NetworkId networkId;
        Location location;
    }

    private final static String PREF_KEY_WIDGET_CONFIG_FOR_ID = NearestFavoriteStationWidgetService.class.getName() + ".config.%d";

    private static String getWidgetConfigPrefKey(final int widgetId) {
        return String.format(PREF_KEY_WIDGET_CONFIG_FOR_ID, widgetId);
    }

    public static void configureWidget(
            final Context context,
            final int widgetId,
            final String name,
            final NetworkId networkId,
            final Location location) {
// this does not work with Xiaomi Launchers ...
//        final AppWidgetManager widgetManager = AppWidgetManager.getInstance(context);
//        final Bundle options = new Bundle();
//        options.putString(OPTIONS_KEY_NETWORK_ID, networkId.name());
//        options.putSerializable(OPTIONS_KEY_LOCATION, location);
//        widgetManager.updateAppWidgetOptions(widgetId, options);
        final WidgetConfiguration config = new WidgetConfiguration();
        config.name = name;
        config.networkId = networkId;
        config.location = location;
        Application.getInstance().getSharedPreferences().edit()
                .putString(getWidgetConfigPrefKey(widgetId), Objects.serializeToString(config))
                .apply();
    }

    public static WidgetConfiguration getWidgetConfig(final int widgetId) {
        return (WidgetConfiguration) Objects.deserializeFromString(
                Application.getInstance().getSharedPreferences()
                        .getString(getWidgetConfigPrefKey(widgetId), null));
    }
}
