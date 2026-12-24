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

package de.schildbach.oeffi.pebble;

import static de.schildbach.oeffi.pebble.PebbleProtocol.*;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.LocationManager;
import android.os.Build;
import android.os.Looper;
import android.text.format.DateFormat;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.stations.FavoriteStationsProvider;
import de.schildbach.oeffi.stations.QueryDeparturesRunnable;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.oeffi.util.GeoUtils;
import de.schildbach.oeffi.util.LocationHelper;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Departure;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.NearbyLocationsResult;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.QueryDeparturesResult;
import de.schildbach.pte.dto.StationDepartures;
import de.schildbach.pte.provider.NetworkProvider;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class PebbleStations {
    private static final long LOCATION_MAX_AGE_MS = 10 * 60 * 1000;
    private static final long LOCATION_TIMEOUT_MS = 20 * 1000;
    private static final int MAX_DEPARTURES = 16;
    private static final int MAX_NEARBY_STATIONS = 16;

    private static final Logger log = LoggerFactory.getLogger(PebbleStations.class);

    private static List<Favorite> nearbyStations = Collections.emptyList();

    private PebbleStations() {
    }

    /* A favorite, or a nearby station with a negative row id. */
    static final class Favorite {
        final long rowId;
        final NetworkId networkId;
        final Location location;
        final String displayName;
        final String place;
        float distance = -1;

        Favorite(final long rowId, final NetworkId networkId, final Location location, final String nickName) {
            this.rowId = rowId;
            this.networkId = networkId;
            this.location = location;
            this.displayName = nickName != null ? nickName : location.uniqueShortName();
            this.place = nickName != null ? null : location.place;
        }
    }

    private static List<Favorite> loadFavorites(final Context context) {
        final List<Favorite> favorites = new ArrayList<>();
        final Cursor cursor = context.getContentResolver().query(FavoriteStationsProvider.CONTENT_URI(), null,
                FavoriteStationsProvider.KEY_TYPE + "=?",
                new String[] { String.valueOf(FavoriteStationsProvider.TYPE_FAVORITE) },
                FavoriteStationsProvider.KEY_STATION_NAME + " COLLATE LOCALIZED ASC");
        if (cursor == null)
            return favorites;
        try {
            final int rowIdCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_ROWID);
            final int networkCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NETWORK);
            final int typeCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_TYPE);
            final int idCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_ID);
            final int placeCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PLACE);
            final int nameCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NAME);
            final int latCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LAT);
            final int lonCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_LON);
            final int nickNameCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_NICKNAME);
            final int productsCol = cursor.getColumnIndexOrThrow(FavoriteStationsProvider.KEY_STATION_PRODUCTS);
            while (cursor.moveToNext()) {
                final LocationType type = LocationType.valueOf(cursor.getString(typeCol));
                if (type != LocationType.STATION)
                    continue;
                final String network = cursor.getString(networkCol);
                try {
                    final NetworkId networkId = NetworkId.valueOf(network);
                    NetworkProviderFactory.provider(networkId);
                    final int lat = cursor.getInt(latCol);
                    final int lon = cursor.getInt(lonCol);
                    final Point point = lat == 0 && lon == 0 ? null : Point.from1E6(lat, lon);
                    final Location location = new Location(type, cursor.getString(idCol), point,
                            cursor.getString(placeCol), cursor.getString(nameCol),
                            Product.fromCodes(cursor.getString(productsCol)));
                    favorites.add(new Favorite(cursor.getLong(rowIdCol), networkId, location,
                            cursor.getString(nickNameCol)));
                } catch (final IllegalArgumentException x) {
                    log.info("unknown network {} of favorite", network);
                }
            }
        } finally {
            cursor.close();
        }
        return favorites;
    }

    static Map<Integer, PebbleDictionaryItem> favorites(final Context context, final int capacity) {
        final List<Favorite> favorites = loadFavorites(context);
        if (favorites.isEmpty())
            return error(context.getString(R.string.nearest_favorite_station_widget_no_favorites));
        return stationList(favorites, capacity);
    }

    private static Map<Integer, PebbleDictionaryItem> stationList(final List<Favorite> stations, final int capacity) {
        final RecordList items = new RecordList(capacity);
        for (final Favorite station : stations) {
            final String place = station.place != null ? station.place : "";
            final String detail = station.distance >= 0
                    ? (Formats.formatDistance(station.distance, false) + "  " + place).trim() : place;
            if (!items.add(record(Long.toString(station.rowId), station.displayName, detail)))
                break;
        }
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_STATIONS));
        data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(items.toString()));
        return data;
    }

    /* Returns null if there is no such station (anymore). */
    static Favorite findStation(final Context context, final long id) {
        final List<Favorite> stations;
        if (id < 0) {
            synchronized (PebbleStations.class) {
                stations = nearbyStations;
            }
        } else {
            stations = loadFavorites(context);
        }
        for (final Favorite station : stations)
            if (station.rowId == id)
                return station;
        return null;
    }

    static Map<Integer, PebbleDictionaryItem> departuresOfStation(final Context context, final long id,
            final int capacity) {
        final Favorite station = findStation(context, id);
        if (station == null)
            return error(context.getString(R.string.pebble_no_destinations));
        return departures(context, station, capacity);
    }

    static Map<Integer, PebbleDictionaryItem> nearby(
            final Context context, final Point hereFromWatch, final int capacity) {
        final Point herePoint;
        if (hereFromWatch != null) {
            herePoint = hereFromWatch;
        } else {
            if (!hasLocationPermission(context))
                return error(context.getString(R.string.pebble_no_location_permission));
            final android.location.Location here = acquireLocation(context);
            if (here == null)
                return error(context.getString(R.string.acquire_location_timeout));
            herePoint = LocationHelper.locationToPoint(here);
        }

        final NetworkId network = Application.getInstance().prefsGetNetworkId(false);
        final NearbyLocationsResult result;
        try {
            result = NetworkProviderFactory.provider(network).queryNearbyLocations(
                    EnumSet.of(LocationType.STATION), new Location(LocationType.COORD, null, herePoint),
                    NetworkProvider.EquivalentStationsMode.META_IF_SAME_NAME, 0, MAX_NEARBY_STATIONS, null);
        } catch (final Exception x) {
            log.info("could not query nearby stations", x);
            return error(context.getString(R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
        }

        final List<Favorite> stations = new ArrayList<>();
        if (result.status == NearbyLocationsResult.Status.OK) {
            for (final Location location : result.locations) {
                if (location.type != LocationType.STATION || !location.hasId())
                    continue;
                final Favorite station = new Favorite(-1 - stations.size(), network, location, null);
                if (location.coord != null)
                    station.distance = GeoUtils.distanceBetween(herePoint, location.coord).distanceInMeters;
                stations.add(station);
            }
        }
        if (stations.isEmpty())
            return error(context.getString(R.string.pebble_no_nearby_stations));
        stations.sort((a, b) -> Float.compare(
                a.distance >= 0 ? a.distance : Float.MAX_VALUE, b.distance >= 0 ? b.distance : Float.MAX_VALUE));
        synchronized (PebbleStations.class) {
            nearbyStations = stations;
        }
        return stationList(stations, capacity);
    }

    static boolean hasLocationPermission(final Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("MissingPermission")
    static android.location.Location acquireLocation(final Context context) {
        final LocationManager locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        android.location.Location best = null;
        for (final String provider : locationManager.getProviders(true)) {
            try {
                final android.location.Location location = locationManager.getLastKnownLocation(provider);
                if (location != null && (best == null || location.getTime() > best.getTime()))
                    best = location;
            } catch (final SecurityException x) {
                log.info("no access to last location of {}", provider);
            }
        }
        if (best != null && System.currentTimeMillis() - best.getTime() < LOCATION_MAX_AGE_MS)
            return best;

        final String provider = locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)
                ? LocationManager.FUSED_PROVIDER
                : locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                        ? LocationManager.NETWORK_PROVIDER
                        : LocationManager.GPS_PROVIDER;
        final CompletableFuture<android.location.Location> future = new CompletableFuture<>();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                locationManager.getCurrentLocation(provider, null, Runnable::run, future::complete);
            else
                locationManager.requestSingleUpdate(provider, future::complete, Looper.getMainLooper());
            final android.location.Location current = future.get(LOCATION_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return current != null ? current : best;
        } catch (final Exception x) {
            log.info("could not get current location from {}: {}", provider, x.toString());
            return best;
        }
    }

    private static Map<Integer, PebbleDictionaryItem> departures(final Context context, final Favorite favorite,
            final int capacity) {
        final NetworkProvider networkProvider = NetworkProviderFactory.provider(favorite.networkId);
        final QueryDeparturesResult result;
        try {
            result = networkProvider.queryDepartures(favorite.location.id, new Date(), 100,
                    NetworkProvider.EquivalentStationsMode.USE_META, null);
        } catch (final Exception x) {
            log.info("could not query departures for {}", favorite.location.id, x);
            return error(context.getString(R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
        }
        if (result.status != QueryDeparturesResult.Status.OK)
            return error(context.getString(QueryDeparturesRunnable.statusMsgResId(result.status)));

        final List<Departure> departures = new ArrayList<>();
        final Map<Departure, Location> locations = new IdentityHashMap<>();
        for (final StationDepartures stationDepartures : result.stationDepartures) {
            for (final Departure departure : stationDepartures.getNonCancelledDepartures()) {
                departures.add(departure);
                locations.put(departure, stationDepartures.location);
            }
        }
        departures.sort((a, b) -> Long.compare(time(a), time(b)));

        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(context);
        final RecordList items = new RecordList(capacity);
        final List<PebbleJourney.Boarding> boardings = new ArrayList<>();
        for (final Departure departure : departures) {
            if (boardings.size() >= MAX_DEPARTURES || !items.add(departureRecord(departure, timeFormat)))
                break;
            boardings.add(new PebbleJourney.Boarding(favorite.networkId, locations.get(departure), departure));
        }
        PebbleJourney.setBoardings(boardings);

        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_DEPARTURES));
        data.put(KEY_TITLE, new PebbleDictionaryItem.Text(clean(favorite.displayName)));
        final String updated = context.getString(R.string.nearest_favorite_station_widget_lastupdated,
                timeFormat.format(new Date()));
        data.put(KEY_SUBTITLE, new PebbleDictionaryItem.Text(clean(favorite.distance >= 0
                ? Formats.formatDistance(favorite.distance, false) + "  " + updated
                : updated)));
        if (items.isEmpty())
            data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(""));
        else
            data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(items.toString()));
        return data;
    }

    static long time(final Departure departure) {
        if (departure.predictedTime != null)
            return departure.predictedTime.getTime();
        if (departure.plannedTime != null)
            return departure.plannedTime.getTime();
        return Long.MAX_VALUE;
    }

    private static String departureRecord(final Departure departure, final java.text.DateFormat timeFormat) {
        final Line line = departure.line;
        final String fg = line.style != null ? color(line.style.foregroundColor) : "";
        final String bg = line.style != null ? color(line.style.backgroundColor) : "";
        final long time = time(departure);
        final long delayMins = departure.predictedTime != null && departure.plannedTime != null
                ? (departure.predictedTime.getTime() - departure.plannedTime.getTime()) / 60000 : 0;
        final Position position = departure.getPosition();
        int flags = 0;
        if (position != null && !position.equals(departure.plannedPosition))
            flags |= DEPARTURE_FLAG_POSITION_CHANGED;
        if (departure.predictedTime != null)
            flags |= DEPARTURE_FLAG_PREDICTED;
        if (departure.message != null)
            flags |= DEPARTURE_FLAG_MESSAGE;
        return record(
                line.label != null ? line.label : "",
                fg, bg,
                departure.destination != null ? departure.destination.uniqueShortName() : "",
                timeFormat.format(new Date(time)),
                Long.toString(time / 1000),
                Long.toString(delayMins),
                position != null ? position.toString() : "",
                Integer.toString(flags));
    }

    static Map<Integer, PebbleDictionaryItem> error(final String message) {
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_ERROR));
        data.put(KEY_TITLE, new PebbleDictionaryItem.Text(clean(message)));
        return data;
    }
}
