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

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.directions.navigation.NavigationNotification;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.util.LocationHelper;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.LocationType;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.QueryTripsResult;
import de.schildbach.pte.dto.SuggestLocationsResult;
import de.schildbach.pte.dto.Trip;
import de.schildbach.pte.provider.NetworkProvider;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class PebbleTrips {
    private static final int MAX_DESTINATIONS = 8;
    private static final long MISSED_DEPARTURE_TOLERANCE_MS = 60 * 1000;

    private static final Logger log = LoggerFactory.getLogger(PebbleTrips.class);

    private static NetworkId destinationsNetwork;
    private static List<Location> destinations = Collections.emptyList();

    private PebbleTrips() {
    }

    static synchronized Map<Integer, PebbleDictionaryItem> destinations(
            final Context context, final String query, final int capacity) {
        if (query == null || query.trim().isEmpty())
            return PebbleStations.error(context.getString(R.string.pebble_no_destinations));
        final NetworkId network = Application.getInstance().prefsGetNetworkId(false);
        final NetworkProvider provider = NetworkProviderFactory.provider(network);
        final SuggestLocationsResult result;
        try {
            result = provider.suggestLocations(query.trim(),
                    EnumSet.of(LocationType.STATION, LocationType.POI, LocationType.ADDRESS), MAX_DESTINATIONS);
        } catch (final Exception x) {
            log.info("could not suggest locations for {}", query, x);
            return PebbleStations.error(context.getString(
                    R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
        }
        final List<Location> found = result.status == SuggestLocationsResult.Status.OK
                ? result.getLocations() : Collections.emptyList();
        if (found.isEmpty())
            return PebbleStations.error(context.getString(R.string.pebble_no_destinations));

        final List<Location> kept = new ArrayList<>();
        final RecordList items = new RecordList(capacity);
        for (final Location location : found) {
            if (kept.size() >= MAX_DESTINATIONS)
                break;
            if (!items.add(record(Integer.toString(kept.size()), location.uniqueShortName(),
                    location.place != null ? location.place : "")))
                break;
            kept.add(location);
        }
        destinationsNetwork = network;
        destinations = kept;

        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_DESTINATIONS));
        data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(items.toString()));
        return data;
    }

    static Map<Integer, PebbleDictionaryItem> navigateToDestination(
            final Context context, final int index, final long originId, final Point here) {
        final NetworkId network;
        final Location to;
        synchronized (PebbleTrips.class) {
            if (index < 0 || index >= destinations.size())
                return PebbleStations.error(context.getString(R.string.pebble_no_destinations));
            network = destinationsNetwork;
            to = destinations.get(index);
        }
        return navigate(context, network, originId, here, to);
    }

    /* Returns a reply only for errors; on success the navigation update itself reaches the watch. */
    private static Map<Integer, PebbleDictionaryItem> navigate(
            final Context context, final NetworkId network, final long originId, final Point hereFromWatch,
            final Location to) {
        if (!hasNotificationPermission(context))
            return PebbleStations.error(context.getString(R.string.pebble_no_notification_permission));
        final Location from;
        if (originId != 0) {
            final PebbleStations.Favorite origin = PebbleStations.findStation(context, originId);
            if (origin == null || origin.networkId != network)
                return PebbleStations.error(context.getString(R.string.pebble_no_destinations));
            from = origin.location;
        } else if (hereFromWatch != null) {
            from = new Location(LocationType.COORD, null, hereFromWatch);
        } else {
            if (!PebbleStations.hasLocationPermission(context))
                return PebbleStations.error(context.getString(R.string.pebble_no_location_permission_navigation));
            final android.location.Location here = PebbleStations.acquireLocation(context);
            if (here == null)
                return PebbleStations.error(context.getString(R.string.acquire_location_timeout));
            from = new Location(LocationType.COORD, null, LocationHelper.locationToPoint(here));
        }

        final QueryTripsResult result;
        try {
            result = NetworkProviderFactory.provider(network).queryTrips(from, null, to, new Date(), true,
                    null, false);
        } catch (final Exception x) {
            log.info("could not query trips to {}", to, x);
            return PebbleStations.error(context.getString(
                    R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
        }
        final Trip trip = result.status == QueryTripsResult.Status.OK ? pickTrip(result.trips) : null;
        if (trip == null)
            return PebbleStations.error(context.getString(R.string.pebble_no_trip));

        return start(context, network, trip);
    }

    /* The notification holds the state of the navigation, so without it the watch would be told there is none. */
    private static boolean hasNotificationPermission(final Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static Map<Integer, PebbleDictionaryItem> start(
            final Context context, final NetworkId network, final Trip trip) {
        if (!hasNotificationPermission(context))
            return PebbleStations.error(context.getString(R.string.pebble_no_notification_permission));
        if (!NavigationNotification.startHeadless(context, network, trip))
            return PebbleStations.error(context.getString(R.string.pebble_no_exact_alarms));
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_NAVIGATION_STARTING));
        return data;
    }

    private static Trip pickTrip(final List<Trip> trips) {
        if (trips == null)
            return null;
        final long earliest = System.currentTimeMillis() - MISSED_DEPARTURE_TOLERANCE_MS;
        for (final Trip trip : trips) {
            if (trip.getFirstPublicLeg() == null)
                continue;
            final Date departure = trip.getFirstDepartureTime();
            if (departure != null && departure.getTime() >= earliest)
                return trip;
        }
        return null;
    }
}
