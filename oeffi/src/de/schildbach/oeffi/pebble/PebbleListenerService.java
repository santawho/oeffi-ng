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

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import de.schildbach.oeffi.directions.navigation.NavigationNotification;
import io.rebble.pebblekit2.client.java.BaseJavaPebbleListenerService;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;
import io.rebble.pebblekit2.common.model.ReceiveResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PebbleListenerService extends BaseJavaPebbleListenerService {
    private static final Logger log = LoggerFactory.getLogger(PebbleListenerService.class);

    @Override
    protected void onAppOpened(final UUID watchappUUID, final String watch) {
        if (PebbleProtocol.WATCHAPP_UUID.equals(watchappUUID))
            PebbleBridge.onWatchAppOpened();
    }

    @Override
    protected void onAppClosed(final UUID watchappUUID, final String watch) {
        if (PebbleProtocol.WATCHAPP_UUID.equals(watchappUUID))
            PebbleBridge.onWatchAppClosed();
    }

    @Override
    protected void onMessageReceived(
            final UUID watchappUUID,
            final Map<Integer, ? extends PebbleDictionaryItem> data,
            final String watch,
            final Consumer<ReceiveResult> responder) {
        if (!PebbleProtocol.WATCHAPP_UUID.equals(watchappUUID)) {
            responder.accept(ReceiveResult.Nack.INSTANCE);
            return;
        }
        final int request = intValue(data.get(PebbleProtocol.KEY_REQUEST));
        final long favoriteId = intValue(data.get(PebbleProtocol.KEY_FAVORITE_ID));
        final int capacity = intValue(data.get(PebbleProtocol.KEY_CAPACITY));
        final int destinationId = intValue(data.get(PebbleProtocol.KEY_DESTINATION_ID));
        final PebbleDictionaryItem queryItem = data.get(PebbleProtocol.KEY_QUERY);
        final String query = queryItem instanceof PebbleDictionaryItem.Text
                ? ((PebbleDictionaryItem.Text) queryItem).getValue() : null;
        responder.accept(ReceiveResult.Ack.INSTANCE);
        log.info("pebble request {}", request);

        final Context context = getApplicationContext();
        PebbleBridge.runInBackground(() -> {
            switch (request) {
                case PebbleProtocol.REQUEST_NEAREST:
                    PebbleBridge.send(PebbleStations.nearest(context, capacity));
                    break;
                case PebbleProtocol.REQUEST_FAVORITES:
                    PebbleBridge.send(PebbleStations.favorites(context, capacity));
                    break;
                case PebbleProtocol.REQUEST_DEPARTURES:
                    PebbleBridge.send(PebbleStations.departuresOfFavorite(context, favoriteId, capacity));
                    break;
                case PebbleProtocol.REQUEST_NAVIGATION:
                    PebbleBridge.sendCurrentNavigation(context);
                    break;
                case PebbleProtocol.REQUEST_NAVIGATION_REFRESH:
                    if (!NavigationNotification.refreshFromWatch(context))
                        PebbleBridge.sendCurrentNavigation(context);
                    break;
                case PebbleProtocol.REQUEST_DESTINATIONS:
                    PebbleBridge.send(PebbleTrips.destinations(context, query, capacity));
                    break;
                case PebbleProtocol.REQUEST_NAVIGATE:
                    PebbleBridge.send(PebbleTrips.navigateToDestination(context, destinationId));
                    break;
                default:
                    log.info("unknown pebble request {}", request);
                    break;
            }
        });
    }

    /* Numbers arrive as Int32 or UInt32; UInt32 boxes a kotlin.UInt, so go through its text form. */
    private static int intValue(final PebbleDictionaryItem item) {
        if (item == null || item instanceof PebbleDictionaryItem.Text || item instanceof PebbleDictionaryItem.Bytes)
            return 0;
        try {
            return (int) Long.parseLong(String.valueOf(item.getValue()));
        } catch (final NumberFormatException x) {
            return 0;
        }
    }
}
