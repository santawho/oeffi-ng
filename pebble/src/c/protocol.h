#pragma once

/* Keep in sync with de.schildbach.oeffi.pebble.PebbleProtocol in Oeffi NG. */

#define KEY_REQUEST 1
/* Favorites have positive ids, stations of the last nearby list negative ones; 0 is the current location. */
#define KEY_STATION_ID 2
#define KEY_CAPACITY 3
#define KEY_QUERY 4
#define KEY_DESTINATION_ID 5
/* In millionths of a degree. Sent by src/pkjs/index.js and passed on to Oeffi NG. */
#define KEY_LATITUDE 6
#define KEY_LONGITUDE 7
/* Row of the last departures or of the last journey. */
#define KEY_INDEX 8

#define KEY_REPLY 10
#define KEY_TITLE 11
#define KEY_SUBTITLE 12
#define KEY_ITEMS 13

#define KEY_NAV_ACTIVE 20
#define KEY_NAV_ACTION 21
#define KEY_NAV_NEXT_ACTION 22
#define KEY_NAV_TIME 23
#define KEY_NAV_EXPLAIN 24
#define KEY_NAV_TARGET 25
#define KEY_NAV_POSITIONS 26
#define KEY_NAV_LINE 27
#define KEY_NAV_TRANSFER 28
#define KEY_NAV_DEPARTURE 29
#define KEY_NAV_DESTINATION 30
#define KEY_NAV_FLAGS 31
#define KEY_VIBRATE 32
#define KEY_NAV_ARRIVAL 33

#define REQUEST_NEARBY 1
#define REQUEST_FAVORITES 2
#define REQUEST_DEPARTURES 3
#define REQUEST_NAVIGATION 4
#define REQUEST_NAVIGATION_REFRESH 5
#define REQUEST_DESTINATIONS 6
#define REQUEST_NAVIGATE 7
/* Answered by src/pkjs/index.js, not by Oeffi NG. */
#define REQUEST_LOCATION 8
#define REQUEST_TRIP 9
#define REQUEST_NAVIGATION_STOP 10
#define REQUEST_JOURNEY 11
#define REQUEST_JOURNEY_NAVIGATE 12

#define REPLY_DEPARTURES 1
#define REPLY_STATIONS 2
#define REPLY_NAVIGATION 3
#define REPLY_ERROR 4
#define REPLY_DESTINATIONS 5
#define REPLY_NAVIGATION_STARTING 6
#define REPLY_LOCATION 7
#define REPLY_TRIP 8
#define REPLY_JOURNEY 9

#define DEPARTURE_FLAG_POSITION_CHANGED 1
#define DEPARTURE_FLAG_PREDICTED 2
#define DEPARTURE_FLAG_MESSAGE 4

#define POSITION_FLAG_FROM_CHANGED 1
#define POSITION_FLAG_TO_CHANGED 2

#define NAV_FLAG_TIME_CRITICAL 1
#define NAV_FLAG_TRANSFER_CRITICAL 2
#define NAV_FLAG_FUTURE_TRANSFER_CRITICAL 4
#define NAV_FLAG_SERVICES_CANCELLED 8

#define VIBRATE_REMINDER 1
#define VIBRATE_ALARM 2

#define FIELD_SEPARATOR '\x1f'
#define RECORD_SEPARATOR '\x1e'

#define INBOX_SIZE 2048
#define ITEMS_CAPACITY 1500
#define OUTBOX_SIZE PBL_IF_MICROPHONE_ELSE(256, 64)
#define QUERY_SIZE 128
