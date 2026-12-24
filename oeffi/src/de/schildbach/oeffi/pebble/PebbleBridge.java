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
import android.content.Intent;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.directions.navigation.NavigationNotification;
import de.schildbach.oeffi.tripeval.TripRenderer;
import de.schildbach.pte.dto.Trip;
import io.rebble.pebblekit2.client.java.DefaultJavaPebbleSender;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;
import io.rebble.pebblekit2.common.model.TimelinePin;
import io.rebble.pebblekit2.common.model.TimelineResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PebbleBridge {
    public static final String PREFS_KEY_NAVIGATION_ALERTS = "pebble_navigation_alerts";
    private static final String ACTION_SEND_DATA = "io.rebble.pebblekit2.SEND_DATA_TO_WATCH";

    private static final Logger log = LoggerFactory.getLogger(PebbleBridge.class);
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final AtomicInteger openWatchApps = new AtomicInteger();
    private static DefaultJavaPebbleSender sender;

    private PebbleBridge() {
    }

    static void runInBackground(final Runnable runnable) {
        executor.execute(() -> {
            try {
                runnable.run();
            } catch (final RuntimeException x) {
                log.warn("pebble request failed", x);
            }
        });
    }

    static void onWatchAppOpened() {
        openWatchApps.incrementAndGet();
    }

    static void onWatchAppClosed() {
        if (openWatchApps.decrementAndGet() < 0)
            openWatchApps.set(0);
    }

    public static boolean isWatchAppOpen() {
        return openWatchApps.get() > 0;
    }

    public static boolean isPebbleAppInstalled(final Context context) {
        return !context.getPackageManager().queryIntentServices(new Intent(ACTION_SEND_DATA), 0).isEmpty();
    }

    private static synchronized DefaultJavaPebbleSender sender() {
        if (sender == null)
            sender = new DefaultJavaPebbleSender(Application.getInstance());
        return sender;
    }

    static void send(final Map<Integer, PebbleDictionaryItem> data) {
        sender().sendDataToPebble(PebbleProtocol.WATCHAPP_UUID, data,
                result -> log.debug("sent to pebble: {}", result));
    }

    static void insertTimelinePin(final TimelinePin pin, final Consumer<Boolean> listener) {
        sender().insertTimelinePin(PebbleProtocol.WATCHAPP_UUID, pin, result -> {
            log.info("pebble timeline pin {}: {}", pin.getId(), result);
            listener.accept(TimelineResult.Success.INSTANCE.equals(result));
        });
    }

    static void syncTimelineOfActiveNavigation(final Context context) {
        runInBackground(() -> {
            final NavigationNotification active = NavigationNotification.findActive(context);
            if (active != null && active.getTrip() != null && isTimelineEnabled(context))
                PebbleTimeline.sync(context, active.getTrip());
        });
    }

    static void deleteTimelinePin(final String id) {
        sender().deleteTimelinePin(PebbleProtocol.WATCHAPP_UUID, id,
                result -> log.info("pebble timeline pin {} deleted: {}", id, result));
    }

    private static boolean isTimelineEnabled(final Context context) {
        return Application.getInstance().getSharedPreferences().getBoolean(PebbleTimeline.PREFS_KEY_TIMELINE, true)
                && isPebbleAppInstalled(context);
    }

    private static void startWatchApp() {
        sender().startAppOnTheWatch(PebbleProtocol.WATCHAPP_UUID,
                result -> log.info("started pebble watch app: {}", result));
    }

    /* Called from the navigation handler thread whenever the navigation notification is rebuilt. */
    public static void onNavigationUpdate(
            final Context context,
            final Trip trip,
            final TripRenderer tripRenderer,
            final int vibrate) {
        final boolean alertsEnabled = Application.getInstance().getSharedPreferences()
                .getBoolean(PREFS_KEY_NAVIGATION_ALERTS, true);
        if (isWatchAppOpen()) {
            send(PebbleNavigation.build(context, trip, tripRenderer, alertsEnabled ? vibrate : 0));
        } else if (vibrate != 0 && alertsEnabled && isPebbleAppInstalled(context)) {
            startWatchApp();
        }
        if (isTimelineEnabled(context))
            runInBackground(() -> PebbleTimeline.sync(context, trip));
    }

    public static void onNavigationEnded(final Context context, final Trip trip) {
        if (isWatchAppOpen())
            send(PebbleNavigation.buildInactive());
        if (trip != null && isPebbleAppInstalled(context))
            runInBackground(() -> PebbleTimeline.end(trip));
    }

    /* Also tells the watch if there was nothing to stop, as it waits for this. */
    public static void onNavigationStoppedFromWatch(final Context context, final Trip trip) {
        send(PebbleNavigation.buildInactive());
        if (trip != null)
            runInBackground(() -> PebbleTimeline.end(trip));
    }

    static void sendCurrentTrip(final Context context, final int capacity) {
        final NavigationNotification active = NavigationNotification.findActive(context);
        send(active == null || active.getTrip() == null
                ? PebbleNavigation.buildInactive()
                : PebbleNavigation.buildTrip(context, active.getTrip(), capacity));
    }

    static void sendCurrentNavigation(final Context context) {
        final NavigationNotification active = NavigationNotification.findActive(context);
        if (active == null || active.getTrip() == null) {
            send(PebbleNavigation.buildInactive());
            return;
        }
        final Trip trip = active.getTrip();
        send(PebbleNavigation.build(context, trip, new TripRenderer(null, trip, false, new java.util.Date()), 0));
    }
}
