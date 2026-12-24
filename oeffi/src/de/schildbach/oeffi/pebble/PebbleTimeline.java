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

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.R;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.Stop;
import de.schildbach.pte.dto.Trip;
import io.rebble.pebblekit2.common.model.TimelineAction;
import io.rebble.pebblekit2.common.model.TimelineActionType;
import io.rebble.pebblekit2.common.model.TimelineLayout;
import io.rebble.pebblekit2.common.model.TimelineLayoutType;
import io.rebble.pebblekit2.common.model.TimelinePin;
import kotlin.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class PebbleTimeline {
    static final String PREFS_KEY_TIMELINE = "pebble_timeline";
    private static final String PREFS_KEY_PINS = "pebble_timeline_pins";
    private static final String ICON = "app://images/TRANSIT";
    private static final String OEFFI_GREEN = "#40A33F";
    private static final long RETRY_DELAY_MS = 15 * 1000;
    private static final int MAX_RETRIES = 8;

    private static final Logger log = LoggerFactory.getLogger(PebbleTimeline.class);

    private static boolean retryScheduled;
    private static int retries;

    private PebbleTimeline() {
    }

    private static final class Pin {
        final String id;
        final long time;
        final String signature;
        final TimelinePin pin;

        Pin(final String id, final long time, final String signature, final TimelinePin pin) {
            this.id = id;
            this.time = time;
            this.signature = signature;
            this.pin = pin;
        }
    }

    static String tripKey(final Trip trip) {
        return "oeffi-" + Integer.toHexString(trip.getUniqueId().hashCode());
    }

    static synchronized void sync(final Context context, final Trip trip) {
        final String tripKey = tripKey(trip);
        final List<Pin> pins = buildPins(context, trip, tripKey);
        final JSONObject stored = loadStored();
        final List<String> wanted = new ArrayList<>();
        for (final Pin pin : pins) {
            wanted.add(pin.id);
            final JSONObject entry = stored.optJSONObject(pin.id);
            if (entry != null && entry.optBoolean("ok") && pin.signature.equals(entry.optString("s")))
                continue;
            PebbleBridge.insertTimelinePin(pin.pin, success -> onInserted(context, pin, success));
            try {
                stored.put(pin.id, new JSONObject().put("s", pin.signature).put("t", pin.time).put("ok", false));
            } catch (final JSONException x) {
                throw new RuntimeException(x);
            }
        }
        final Iterator<String> keys = stored.keys();
        final List<String> obsolete = new ArrayList<>();
        while (keys.hasNext()) {
            final String id = keys.next();
            if (id.startsWith(tripKey + "-") && !wanted.contains(id))
                obsolete.add(id);
        }
        for (final String id : obsolete) {
            PebbleBridge.deleteTimelinePin(id);
            stored.remove(id);
        }
        saveStored(stored);
    }

    private static synchronized void onInserted(final Context context, final Pin pin, final boolean success) {
        if (!success) {
            scheduleRetry(context);
            return;
        }
        retries = 0;
        final JSONObject stored = loadStored();
        final JSONObject entry = stored.optJSONObject(pin.id);
        if (entry == null || !pin.signature.equals(entry.optString("s")))
            return;
        try {
            entry.put("ok", true);
        } catch (final JSONException x) {
            throw new RuntimeException(x);
        }
        saveStored(stored);
    }

    /* The Pebble app refuses the first pins while it asks the user for permission to add them. */
    private static void scheduleRetry(final Context context) {
        if (retryScheduled || retries >= MAX_RETRIES)
            return;
        retryScheduled = true;
        retries++;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            synchronized (PebbleTimeline.class) {
                retryScheduled = false;
            }
            PebbleBridge.syncTimelineOfActiveNavigation(context);
        }, RETRY_DELAY_MS);
    }

    /* Pins of a stopped navigation that still lie ahead are removed; pins in the past stay as history. */
    static synchronized void end(final Trip trip) {
        final String tripKey = tripKey(trip);
        final JSONObject stored = loadStored();
        final long now = System.currentTimeMillis();
        final Iterator<String> keys = stored.keys();
        final List<String> ended = new ArrayList<>();
        while (keys.hasNext()) {
            final String id = keys.next();
            if (id.startsWith(tripKey + "-"))
                ended.add(id);
        }
        for (final String id : ended) {
            final JSONObject entry = stored.optJSONObject(id);
            if (entry != null && entry.optLong("t") > now)
                PebbleBridge.deleteTimelinePin(id);
            stored.remove(id);
        }
        saveStored(stored);
    }

    private static List<Pin> buildPins(final Context context, final Trip trip, final String tripKey) {
        final java.text.DateFormat timeFormat = DateFormat.getTimeFormat(context);
        final String appName = context.getString(R.string.app_name);
        final List<Pin> pins = new ArrayList<>();
        Trip.Public lastLeg = null;
        for (int i = 0; i < trip.legs.size(); i++) {
            final Trip.Leg leg = trip.legs.get(i);
            if (!(leg instanceof Trip.Public))
                continue;
            final Trip.Public publicLeg = (Trip.Public) leg;
            lastLeg = publicLeg;
            final Date departure = publicLeg.departureStop.getDepartureTime();
            if (departure == null)
                continue;
            final Line line = publicLeg.line;
            final String direction = publicLeg.destination != null
                    ? publicLeg.destination.uniqueShortName()
                    : publicLeg.arrivalStop.location.uniqueShortName();
            final String title = PebbleProtocol.clean((line.label != null ? line.label + " » " : "") + direction);
            final String fromName = PebbleProtocol.clean(publicLeg.departureStop.location.uniqueShortName());
            final String toName = PebbleProtocol.clean(publicLeg.arrivalStop.location.uniqueShortName());
            final String fromDetails = stopDetails(context, timeFormat, publicLeg.departureStop, true);
            final String toDetails = stopDetails(context, timeFormat, publicLeg.arrivalStop, false);
            final String background = line.style != null ? "#" + PebbleProtocol.color(line.style.backgroundColor) : OEFFI_GREEN;
            final String foreground = line.style != null ? "#" + PebbleProtocol.color(line.style.foregroundColor) : "#FFFFFF";

            final String id = tripKey + "-d" + i + "-" + Integer.toHexString(
                    (line.label + publicLeg.departureStop.location.id).hashCode());
            final TimelineLayout layout = new TimelineLayout(
                    TimelineLayoutType.GENERIC_PIN,
                    title, fromName, null,
                    ICON, null, null,
                    foreground, foreground, background,
                    Arrays.asList(fromName, toName),
                    Arrays.asList(fromDetails, toDetails),
                    null);
            final String signature = title + '|' + departure.getTime() + '|' + fromDetails + '|' + toDetails
                    + '|' + background;
            pins.add(new Pin(id, departure.getTime(), signature,
                    newPin(id, departure.getTime(), layout, appName)));
        }

        if (lastLeg != null && lastLeg.arrivalStop.getArrivalTime() != null) {
            final Stop arrivalStop = lastLeg.arrivalStop;
            final Date arrival = arrivalStop.getArrivalTime();
            final String name = PebbleProtocol.clean(arrivalStop.location.uniqueShortName());
            final String details = stopDetails(context, timeFormat, arrivalStop, false);
            final String id = tripKey + "-a-" + Integer.toHexString(String.valueOf(arrivalStop.location.id).hashCode());
            final TimelineLayout layout = new TimelineLayout(
                    TimelineLayoutType.GENERIC_PIN,
                    name, details, null,
                    ICON, null, null,
                    "#FFFFFF", "#FFFFFF", OEFFI_GREEN,
                    null, null, null);
            pins.add(new Pin(id, arrival.getTime(), name + '|' + arrival.getTime() + '|' + details,
                    newPin(id, arrival.getTime(), layout, appName)));
        }
        return pins;
    }

    static String stopDetails(
            final Context context,
            final java.text.DateFormat timeFormat,
            final Stop stop,
            final boolean departure) {
        final Date time = departure ? stop.getDepartureTime() : stop.getArrivalTime();
        final Long delay = departure ? stop.getDepartureDelay() : stop.getArrivalDelay();
        final Position position = departure ? stop.getDeparturePosition() : stop.getArrivalPosition();
        final StringBuilder b = new StringBuilder();
        if (time != null)
            b.append(timeFormat.format(time));
        if (delay != null && delay / 60000 != 0)
            b.append(String.format(java.util.Locale.US, " (%+d)", delay / 60000));
        if (position != null) {
            if (b.length() > 0)
                b.append(", ");
            b.append(context.getString(R.string.position_platform, position.toString()));
        }
        return PebbleProtocol.clean(b.toString());
    }

    /*
     * TimelinePin and TimelineAction take Kotlin value classes (Duration, UInt), so their constructors
     * are not visible to javac. Their public DefaultConstructorMarker constructors take the boxed values,
     * which may be null here.
     */
    private static TimelinePin newPin(final String id, final long time, final TimelineLayout layout,
            final String actionTitle) {
        try {
            final Class<?> marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
            final Constructor<TimelineAction> actionConstructor = TimelineAction.class.getConstructor(
                    String.class, TimelineActionType.class, Class.forName("kotlin.UInt"), marker);
            final TimelineAction action = actionConstructor.newInstance(
                    actionTitle, TimelineActionType.OPEN_WATCH_APP, null, null);
            final Constructor<TimelinePin> pinConstructor = TimelinePin.class.getConstructor(
                    String.class, Instant.class, Class.forName("kotlin.time.Duration"), TimelineLayout.class,
                    List.class, List.class, marker);
            return pinConstructor.newInstance(id, Instant.Companion.fromEpochMilliseconds(time), null, layout,
                    Collections.emptyList(), Collections.singletonList(action), null);
        } catch (final ReflectiveOperationException x) {
            throw new IllegalStateException("incompatible PebbleKit version", x);
        }
    }

    private static JSONObject loadStored() {
        final String json = prefs().getString(PREFS_KEY_PINS, null);
        if (json == null)
            return new JSONObject();
        try {
            return new JSONObject(json);
        } catch (final JSONException x) {
            log.info("dropping unreadable timeline pin state");
            return new JSONObject();
        }
    }

    private static void saveStored(final JSONObject stored) {
        prefs().edit().putString(PREFS_KEY_PINS, stored.toString()).apply();
    }

    private static SharedPreferences prefs() {
        return Application.getInstance().getSharedPreferences();
    }
}
