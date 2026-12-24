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

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import de.schildbach.oeffi.tripeval.TripRenderer;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Trip;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;

final class PebbleNavigation {
    private PebbleNavigation() {
    }

    static Map<Integer, PebbleDictionaryItem> buildInactive() {
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_NAVIGATION));
        data.put(KEY_NAV_ACTIVE, new PebbleDictionaryItem.UInt8(0));
        return data;
    }

    static Map<Integer, PebbleDictionaryItem> build(
            final Context context,
            final Trip trip,
            final TripRenderer r,
            final int vibrate) {
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_NAVIGATION));
        data.put(KEY_NAV_ACTIVE, new PebbleDictionaryItem.UInt8(1));

        if (r.nextEventCurrentStringId > 0)
            putText(data, KEY_NAV_ACTION, context.getString(r.nextEventCurrentStringId));
        if (r.nextEventNextStringId > 0)
            putText(data, KEY_NAV_NEXT_ACTION, context.getString(r.nextEventNextStringId));

        final boolean finished = r.nextEventTimeLeftValue == null || r.nextEventEstimatedTime == null;
        data.put(KEY_NAV_TIME, new PebbleDictionaryItem.Int32(
                finished ? 0 : (int) (r.nextEventEstimatedTime.getTime() / 1000)));
        putText(data, KEY_NAV_EXPLAIN, r.nextEventTimeLeftExplainStr);
        putText(data, KEY_NAV_TARGET, r.nextEventTargetName);

        if (r.nextEventPositionsAvailable) {
            int flags = 0;
            if (r.nextEventArrivalPosChanged)
                flags |= POSITION_FLAG_FROM_CHANGED;
            if (r.nextEventDeparturePosChanged)
                flags |= POSITION_FLAG_TO_CHANGED;
            putRecord(data, KEY_NAV_POSITIONS,
                    record(nonNull(r.nextEventArrivalPosName), nonNull(r.nextEventDeparturePosName), flags));
        }

        final Line line = r.nextEventTransportLine;
        if (line != null) {
            final String fg = line.style != null ? color(line.style.foregroundColor) : "";
            final String bg = line.style != null ? color(line.style.backgroundColor) : "";
            putRecord(data, KEY_NAV_LINE,
                    record(nonNull(line.label), fg, bg, nonNull(r.nextEventTransportDestinationName)));
        }

        if (r.nextEventChangeOverAvailable) {
            putRecord(data, KEY_NAV_TRANSFER, record(
                    r.nextEventTransferAvailable ? nonNull(r.nextEventTransferLeftTimeValue) : "",
                    r.nextEventTransferWalkAvailable ? nonNull(r.nextEventTransferWalkTimeValue) : ""));
        }

        putText(data, KEY_NAV_DEPARTURE, r.nextEventDepartureName);

        final Trip.Public lastPublicLeg = trip.getLastPublicLeg();
        if (lastPublicLeg != null)
            putText(data, KEY_NAV_DESTINATION, lastPublicLeg.arrivalStop.location.uniqueShortName());
        final Date arrival = trip.getLastArrivalTime();
        if (arrival != null)
            data.put(KEY_NAV_ARRIVAL, new PebbleDictionaryItem.Int32((int) (arrival.getTime() / 1000)));

        int flags = 0;
        if (r.nextEventTimeLeftCritical)
            flags |= NAV_FLAG_TIME_CRITICAL;
        if (r.nextEventTransferAvailable && r.nextEventTransferLeftTimeCritical)
            flags |= NAV_FLAG_TRANSFER_CRITICAL;
        if (r.futureTransferCritical)
            flags |= NAV_FLAG_FUTURE_TRANSFER_CRITICAL;
        if (r.servicesCancelled)
            flags |= NAV_FLAG_SERVICES_CANCELLED;
        data.put(KEY_NAV_FLAGS, new PebbleDictionaryItem.UInt8(flags));

        if (vibrate != 0)
            data.put(KEY_VIBRATE, new PebbleDictionaryItem.UInt8(vibrate));
        return data;
    }

    /* A record per leg: line, colors, direction, from, departure, to, arrival. Without a line, it is a walk of the
     * minutes in the second field. */
    static Map<Integer, PebbleDictionaryItem> buildTrip(final Context context, final Trip trip, final int capacity) {
        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(context);
        final RecordList items = new RecordList(capacity);
        for (final Trip.Leg leg : trip.legs) {
            final String item;
            if (leg instanceof Trip.Public) {
                final Trip.Public publicLeg = (Trip.Public) leg;
                final Line line = publicLeg.line;
                item = record(
                        line.label != null && !line.label.isEmpty() ? line.label : "?",
                        line.style != null ? color(line.style.foregroundColor) : "",
                        line.style != null ? color(line.style.backgroundColor) : "",
                        publicLeg.destination != null ? nonNull(publicLeg.destination.uniqueShortName()) : "",
                        nonNull(publicLeg.departureStop.location.uniqueShortName()),
                        PebbleTimeline.stopDetails(context, timeFormat, publicLeg.departureStop, true),
                        nonNull(publicLeg.arrivalStop.location.uniqueShortName()),
                        PebbleTimeline.stopDetails(context, timeFormat, publicLeg.arrivalStop, false));
            } else if (leg instanceof Trip.Individual && ((Trip.Individual) leg).min > 0) {
                item = record("", Integer.toString(((Trip.Individual) leg).min));
            } else {
                continue;
            }
            if (!items.add(item))
                break;
        }
        final Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(KEY_REPLY, new PebbleDictionaryItem.UInt8(REPLY_TRIP));
        data.put(KEY_ITEMS, new PebbleDictionaryItem.Text(items.toString()));
        return data;
    }

    private static void putText(final Map<Integer, PebbleDictionaryItem> data, final int key, final String text) {
        if (text != null && !text.isEmpty())
            data.put(key, new PebbleDictionaryItem.Text(clean(text)));
    }

    private static void putRecord(final Map<Integer, PebbleDictionaryItem> data, final int key, final String record) {
        data.put(key, new PebbleDictionaryItem.Text(record));
    }

    private static String nonNull(final String text) {
        return text != null ? text : "";
    }
}
