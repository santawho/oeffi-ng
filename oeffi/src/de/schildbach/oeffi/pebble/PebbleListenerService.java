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
import de.schildbach.pte.dto.Point;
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
        final long stationId = intValue(data.get(PebbleProtocol.KEY_STATION_ID));
        final int capacity = intValue(data.get(PebbleProtocol.KEY_CAPACITY));
        final int destinationId = intValue(data.get(PebbleProtocol.KEY_DESTINATION_ID));
        final int index = intValue(data.get(PebbleProtocol.KEY_INDEX));
        final Point here = data.containsKey(PebbleProtocol.KEY_LATITUDE)
                && data.containsKey(PebbleProtocol.KEY_LONGITUDE)
                ? Point.from1E6(intValue(data.get(PebbleProtocol.KEY_LATITUDE)),
                        intValue(data.get(PebbleProtocol.KEY_LONGITUDE))) : null;
        final PebbleDictionaryItem queryItem = data.get(PebbleProtocol.KEY_QUERY);
        final String query = queryItem instanceof PebbleDictionaryItem.Text
                ? ((PebbleDictionaryItem.Text) queryItem).getValue() : null;
        responder.accept(ReceiveResult.Ack.INSTANCE);
        log.info("pebble request {}", request);

        final Context context = getApplicationContext();
        PebbleBridge.runInBackground(() -> {
            switch (request) {
                case PebbleProtocol.REQUEST_NEARBY:
                    PebbleBridge.send(PebbleStations.nearby(context, here, capacity));
                    break;
                case PebbleProtocol.REQUEST_FAVORITES:
                    PebbleBridge.send(PebbleStations.favorites(context, capacity));
                    break;
                case PebbleProtocol.REQUEST_DEPARTURES:
                    PebbleBridge.send(PebbleStations.departuresOfStation(context, stationId, capacity));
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
                    PebbleBridge.send(PebbleTrips.navigateToDestination(context, destinationId, stationId, here));
                    break;
                case PebbleProtocol.REQUEST_JOURNEY:
                    PebbleBridge.send(PebbleJourney.journey(context, index, capacity));
                    break;
                case PebbleProtocol.REQUEST_JOURNEY_NAVIGATE:
                    PebbleBridge.send(PebbleJourney.navigate(context, index));
                    break;
                case PebbleProtocol.REQUEST_TRIP:
                    PebbleBridge.sendCurrentTrip(context, capacity);
                    break;
                case PebbleProtocol.REQUEST_NAVIGATION_STOP:
                    NavigationNotification.stopFromWatch(context);
                    break;
                case PebbleProtocol.REQUEST_LOCATION:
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
