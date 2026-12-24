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

import android.content.Context;
import android.text.format.DateFormat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import de.schildbach.oeffi.R;
import de.schildbach.oeffi.directions.TripUtils;
import de.schildbach.oeffi.network.NetworkProviderFactory;
import de.schildbach.oeffi.util.GeoUtils;
import de.schildbach.pte.NetworkId;
import de.schildbach.pte.dto.Departure;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.QueryJourneyResult;
import de.schildbach.pte.dto.Stop;
import de.schildbach.pte.dto.Trip;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/* The stops of a departure on the watch, from where it can be navigated to one of them. */
final class PebbleJourney {
    private static final int MAX_STOPS = 40;
    private static final float SAME_STATION_METERS = 500;
    private static final long SAME_DEPARTURE_MS = 2 * 60 * 1000;

    private static final Logger log = LoggerFactory.getLogger(PebbleJourney.class);

    private static List<Boarding> boardings = Collections.emptyList();
    private static NetworkId journeyNetwork;
    private static Trip.Public journeyLeg;
    private static List<Stop> journeyStops = Collections.emptyList();

    private PebbleJourney() {
    }

    static final class Boarding {
        final NetworkId network;
        final Location location;
        final Departure departure;

        Boarding(final NetworkId network, final Location location, final Departure departure) {
            this.network = network;
            this.location = location;
            this.departure = departure;
        }
    }

    static synchronized void setBoardings(final List<Boarding> newBoardings) {
        boardings = newBoardings;
    }

    static Map<Integer, PebbleDictionaryItem> journey(final Context context, final int index, final int capacity) {
        final Boarding boarding;
        synchronized (PebbleJourney.class) {
            boarding = index >= 0 && index < boardings.size() ? boardings.get(index) : null;
        }
        if (boarding == null || boarding.departure.journeyRef == null)
            return PebbleStations.error(context.getString(R.string.pebble_no_journey));

        final QueryJourneyResult result;
        try {
            result = NetworkProviderFactory.provider(boarding.network)
                    .queryJourney(boarding.departure.journeyRef, false, false);
        } catch (final Exception x) {
            log.info("could not query journey {}", boarding.departure.journeyRef, x);
            return PebbleStations.error(context.getString(
                    R.string.nearest_favorite_station_widget_error_exception, x.getMessage()));
        }
        if (result == null || result.status != QueryJourneyResult.Status.OK || result.journeyLegs == null)
            return PebbleStations.error(context.getString(R.string.pebble_no_journey));

        final Trip.Public leg = result.journeyLegs.get(0);
        final List<Stop> all = new ArrayList<>();
        all.add(leg.departureStop);
        if (leg.intermediateStops != null)
            all.addAll(leg.intermediateStops);
        all.add(leg.arrivalStop);
        final int boardingIndex = findBoarding(all, boarding);
        if (boardingIndex < 0)
            return PebbleStations.error(context.getString(R.string.pebble_no_journey));

        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(context);
        final RecordList items = new RecordList(capacity);
        final List<Stop> stops = all.subList(boardingIndex, all.size());
        int count = 0;
        for (int i = 1; i < stops.size() && count < MAX_STOPS; i++) {
            final Stop stop = stops.get(i);
            if (stop.getArrivalTime() == null)
                continue;
            if (!items.add(record(Integer.toString(i), stop.location.uniqueShortName(),
                    PebbleTimeline.stopDetails(context, timeFormat, stop, false))))
                break;
            count++;
        }
        if (count == 0)
            return PebbleStations.error(context.getString(R.string.pebble_no_journey));
        synchronized (PebbleJourney.class) {
            journeyNetwork = boarding.network;
            journeyLeg = leg;
            journeyStops = stops;
        }

        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_JOURNEY));
        data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(items.toString()));
        return data;
    }

    /* The board and the journey may use different ids for a station, or the ids of its platforms. */
    private static int findBoarding(final List<Stop> stops, final Boarding boarding) {
        final Date planned = boarding.departure.plannedTime;
        final long time = planned != null ? planned.getTime() : PebbleStations.time(boarding.departure);
        int best = -1;
        long bestDiff = SAME_DEPARTURE_MS + 1;
        for (int i = 0; i < stops.size() - 1; i++) {
            final Stop stop = stops.get(i);
            final Date departure = stop.getDepartureTime(planned != null);
            if (departure == null || !isSameStation(stop.location, boarding.location))
                continue;
            final long diff = Math.abs(departure.getTime() - time);
            if (diff < bestDiff) {
                best = i;
                bestDiff = diff;
            }
        }
        return best;
    }

    private static boolean isSameStation(final Location a, final Location b) {
        if (a.id != null && a.id.equals(b.id))
            return true;
        if (a.coord != null && b.coord != null)
            return GeoUtils.distanceBetween(a.coord, b.coord).distanceInMeters <= SAME_STATION_METERS;
        return Objects.equals(a.name, b.name);
    }

    static Map<Integer, PebbleDictionaryItem> navigate(final Context context, final int stopIndex) {
        final NetworkId network;
        final Trip.Public journey;
        final List<Stop> stops;
        synchronized (PebbleJourney.class) {
            network = journeyNetwork;
            journey = journeyLeg;
            stops = journeyStops;
        }
        if (stopIndex < 1 || stopIndex >= stops.size())
            return PebbleStations.error(context.getString(R.string.pebble_no_journey));
        final Stop from = stops.get(0);
        final Stop to = stops.get(stopIndex);
        final Trip.Public leg = new Trip.Public(journey.line, journey.destination, from, to,
                new ArrayList<>(stops.subList(1, stopIndex)), journey.message, journey.journeyRef, journey.loadedAt);
        return PebbleTrips.start(context, network,
                TripUtils.createTripFromJourney(journey.loadedAt, leg, from.location, to.location));
    }
}
