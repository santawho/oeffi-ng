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

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/* Keep in sync with src/c/protocol.h of the watch app. */
public final class PebbleProtocol {
    public static final UUID WATCHAPP_UUID = UUID.fromString("9bc709bb-a99d-46ca-8d64-1b1d2d205ee7");

    public static final int KEY_REQUEST = 1;
    /* Favorites have positive ids, stations of the last nearby list negative ones; 0 is the current location. */
    public static final int KEY_STATION_ID = 2;
    public static final int KEY_CAPACITY = 3;
    public static final int KEY_QUERY = 4;
    public static final int KEY_DESTINATION_ID = 5;
    /* In millionths of a degree. The watch gets the location from the Pebble app, if it can. */
    public static final int KEY_LATITUDE = 6;
    public static final int KEY_LONGITUDE = 7;
    /* Row of the last departures or of the last journey. */
    public static final int KEY_INDEX = 8;

    public static final int KEY_REPLY = 10;
    public static final int KEY_TITLE = 11;
    public static final int KEY_SUBTITLE = 12;
    public static final int KEY_ITEMS = 13;

    public static final int KEY_NAV_ACTIVE = 20;
    public static final int KEY_NAV_ACTION = 21;
    public static final int KEY_NAV_NEXT_ACTION = 22;
    public static final int KEY_NAV_TIME = 23;
    public static final int KEY_NAV_EXPLAIN = 24;
    public static final int KEY_NAV_TARGET = 25;
    public static final int KEY_NAV_POSITIONS = 26;
    public static final int KEY_NAV_LINE = 27;
    public static final int KEY_NAV_TRANSFER = 28;
    public static final int KEY_NAV_DEPARTURE = 29;
    public static final int KEY_NAV_DESTINATION = 30;
    public static final int KEY_NAV_FLAGS = 31;
    public static final int KEY_VIBRATE = 32;
    public static final int KEY_NAV_ARRIVAL = 33;

    public static final int REQUEST_NEARBY = 1;
    public static final int REQUEST_FAVORITES = 2;
    public static final int REQUEST_DEPARTURES = 3;
    public static final int REQUEST_NAVIGATION = 4;
    public static final int REQUEST_NAVIGATION_REFRESH = 5;
    public static final int REQUEST_DESTINATIONS = 6;
    public static final int REQUEST_NAVIGATE = 7;
    /* Answered by src/pkjs/index.js of the watch app. */
    public static final int REQUEST_LOCATION = 8;
    public static final int REQUEST_TRIP = 9;
    public static final int REQUEST_NAVIGATION_STOP = 10;
    public static final int REQUEST_JOURNEY = 11;
    public static final int REQUEST_JOURNEY_NAVIGATE = 12;

    public static final int REPLY_DEPARTURES = 1;
    public static final int REPLY_STATIONS = 2;
    public static final int REPLY_NAVIGATION = 3;
    public static final int REPLY_ERROR = 4;
    public static final int REPLY_DESTINATIONS = 5;
    public static final int REPLY_NAVIGATION_STARTING = 6;
    public static final int REPLY_LOCATION = 7;
    public static final int REPLY_TRIP = 8;
    public static final int REPLY_JOURNEY = 9;

    public static final int DEPARTURE_FLAG_POSITION_CHANGED = 1;
    public static final int DEPARTURE_FLAG_PREDICTED = 2;
    public static final int DEPARTURE_FLAG_MESSAGE = 4;

    public static final int POSITION_FLAG_FROM_CHANGED = 1;
    public static final int POSITION_FLAG_TO_CHANGED = 2;

    public static final int NAV_FLAG_TIME_CRITICAL = 1;
    public static final int NAV_FLAG_TRANSFER_CRITICAL = 2;
    public static final int NAV_FLAG_FUTURE_TRANSFER_CRITICAL = 4;
    public static final int NAV_FLAG_SERVICES_CANCELLED = 8;

    public static final int VIBRATE_REMINDER = 1;
    public static final int VIBRATE_ALARM = 2;

    public static final char FIELD_SEPARATOR = '\u001f';
    public static final char RECORD_SEPARATOR = '\u001e';

    /* The watch sends the space it has for items with each request; this is the upper bound. */
    public static final int MAX_ITEMS_BYTES = 1500;
    public static final int MAX_TEXT_BYTES = 120;

    private PebbleProtocol() {
    }

    public static String color(final int argb) {
        return String.format("%06X", argb & 0xFFFFFF);
    }

    public static String clean(final String text) {
        if (text == null)
            return "";
        final StringBuilder b = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == '\u200b' || c == '\u2060' || c == '\ufeff')
                continue; // zero width
            /* The fonts of the watch lack the special spaces, like the thin one in distances. */
            b.append(c == FIELD_SEPARATOR || c == RECORD_SEPARATOR || c == '\n' || c == '\r'
                    || Character.isSpaceChar(c) ? ' ' : c);
        }
        return truncate(b.toString().trim(), MAX_TEXT_BYTES);
    }

    public static String truncate(final String text, final int maxBytes) {
        if (text.getBytes(StandardCharsets.UTF_8).length <= maxBytes)
            return text;
        int end = text.length();
        while (end > 0 && text.substring(0, end).getBytes(StandardCharsets.UTF_8).length > maxBytes)
            end--;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1)))
            end--;
        return text.substring(0, end);
    }

    public static String record(final Object... fields) {
        final StringBuilder b = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0)
                b.append(FIELD_SEPARATOR);
            b.append(fields[i] instanceof String ? clean((String) fields[i]) : String.valueOf(fields[i]));
        }
        return b.toString();
    }

    public static final class RecordList {
        private final StringBuilder b = new StringBuilder();
        private final int maxBytes;
        private int bytes = 0;

        public RecordList(final int capacity) {
            this.maxBytes = capacity > 0 ? Math.min(capacity, MAX_ITEMS_BYTES) : MAX_ITEMS_BYTES;
        }

        public boolean add(final String record) {
            final int recordBytes = record.getBytes(StandardCharsets.UTF_8).length + (b.length() > 0 ? 1 : 0);
            if (bytes + recordBytes > maxBytes)
                return false;
            if (b.length() > 0)
                b.append(RECORD_SEPARATOR);
            b.append(record);
            bytes += recordBytes;
            return true;
        }

        public boolean isEmpty() {
            return b.length() == 0;
        }

        @Override
        public String toString() {
            return b.toString();
        }
    }
}
