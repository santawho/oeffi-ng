#include "comm.h"
#include "protocol.h"
#include "util.h"

#define REPLY_TIMEOUT_MS 45000
#define RETRY_DELAY_MS 500
#define LOCATION_TIMEOUT_MS 12000

static NavigationHandler s_navigation_handler;
static ReplyHandler s_reply_handler;
static AppTimer *s_timeout_timer;
static AppTimer *s_retry_timer;

#define QUEUE_SIZE 4

typedef struct {
  int request;
  int32_t id;
  int32_t origin_id;
  bool located;
  int32_t latitude;
  int32_t longitude;
} Request;

static bool s_sending;
static Request s_queue[QUEUE_SIZE];
static int s_queue_length;
static Request s_in_flight;
static int s_retries;
/* Waits for the location of the phone before it is sent. */
static Request s_waiting;
static AppTimer *s_location_timer;
#if defined(PBL_MICROPHONE)
static char s_query[QUERY_SIZE];
#endif

static void stop_waiting(void) {
  if (s_location_timer) {
    app_timer_cancel(s_location_timer);
    s_location_timer = NULL;
  }
}

static bool needs_location(const Request *request) {
  return request->request == REQUEST_NEARBY
      || (request->request == REQUEST_NAVIGATE && request->origin_id == 0);
}

static bool is_navigation_request(int request) {
  return request == REQUEST_NAVIGATION || request == REQUEST_NAVIGATION_REFRESH;
}

static void enqueue(Request request, bool front) {
  for (int i = 0; i < s_queue_length; i++) {
    if (s_queue[i].request == request.request
        || (!is_navigation_request(request.request) && !is_navigation_request(s_queue[i].request))) {
      if (!front) {
        s_queue[i] = request;
      }
      return;
    }
  }
  if (s_queue_length == QUEUE_SIZE) {
    s_queue_length--;
  }
  if (front) {
    memmove(&s_queue[1], &s_queue[0], sizeof(Request) * s_queue_length);
    s_queue[0] = request;
  } else {
    s_queue[s_queue_length] = request;
  }
  s_queue_length++;
}

static void fail(const char *message) {
  stop_waiting();
  if (s_timeout_timer) {
    app_timer_cancel(s_timeout_timer);
    s_timeout_timer = NULL;
  }
  if (s_reply_handler) {
    s_reply_handler(REPLY_ERROR, NULL, message);
  }
}

static void timeout_callback(void *context) {
  s_timeout_timer = NULL;
  fail(_("No answer from Öffi NG. Is it installed on your phone?"));
}

static void send_queued(void) {
  if (s_sending || s_queue_length == 0) {
    return;
  }
  DictionaryIterator *iter;
  if (app_message_outbox_begin(&iter) != APP_MSG_OK) {
    return;
  }
  Request next = s_queue[0];
  dict_write_uint8(iter, KEY_REQUEST, (uint8_t)next.request);
  dict_write_uint16(iter, KEY_CAPACITY, ITEMS_CAPACITY);
  if (next.request == REQUEST_DEPARTURES) {
    dict_write_int32(iter, KEY_STATION_ID, next.id);
  } else if (next.request == REQUEST_NAVIGATE) {
    dict_write_int32(iter, KEY_DESTINATION_ID, next.id);
    dict_write_int32(iter, KEY_STATION_ID, next.origin_id);
  } else if (next.request == REQUEST_JOURNEY || next.request == REQUEST_JOURNEY_NAVIGATE) {
    dict_write_int32(iter, KEY_INDEX, next.id);
#if defined(PBL_MICROPHONE)
  } else if (next.request == REQUEST_DESTINATIONS) {
    dict_write_cstring(iter, KEY_QUERY, s_query);
#endif
  }
  if (next.located) {
    dict_write_int32(iter, KEY_LATITUDE, next.latitude);
    dict_write_int32(iter, KEY_LONGITUDE, next.longitude);
  }
  if (app_message_outbox_send() == APP_MSG_OK) {
    s_sending = true;
    s_in_flight = next;
    s_queue_length--;
    memmove(&s_queue[0], &s_queue[1], sizeof(Request) * s_queue_length);
  }
}

static void send_waiting(void) {
  enqueue(s_waiting, false);
  if (!s_retry_timer) {
    send_queued();
  }
}

/* Without a location from the Pebble app, Öffi NG tries to find it. */
static void location_timeout_callback(void *context) {
  s_location_timer = NULL;
  send_waiting();
}

static void location_received(DictionaryIterator *iter) {
  if (!s_location_timer) {
    return;
  }
  stop_waiting();
  Tuple *latitude = dict_find(iter, KEY_LATITUDE);
  Tuple *longitude = dict_find(iter, KEY_LONGITUDE);
  if (latitude && longitude) {
    s_waiting.located = true;
    s_waiting.latitude = tuple_int(latitude);
    s_waiting.longitude = tuple_int(longitude);
  }
  send_waiting();
}

static void retry_callback(void *context) {
  s_retry_timer = NULL;
  send_queued();
}

static void outbox_sent(DictionaryIterator *iter, void *context) {
  s_sending = false;
  s_retries = 0;
  send_queued();
}

static void outbox_failed(DictionaryIterator *iter, AppMessageResult reason, void *context) {
  s_sending = false;
  if (s_retries < 2) {
    s_retries++;
    enqueue(s_in_flight, true);
    if (!s_retry_timer) {
      s_retry_timer = app_timer_register(RETRY_DELAY_MS, retry_callback, NULL);
    }
    return;
  }
  s_retries = 0;
  if (!is_navigation_request(s_in_flight.request)) {
    fail(_("No answer from Öffi NG. Is it installed on your phone?"));
  }
  send_queued();
}

static void inbox_received(DictionaryIterator *iter, void *context) {
  Tuple *reply = dict_find(iter, KEY_REPLY);
  if (!reply) {
    return;
  }
  int type = tuple_int(reply);
  if (type == REPLY_NAVIGATION) {
    if (s_navigation_handler) {
      s_navigation_handler(iter);
    }
    return;
  }
  if (type == REPLY_LOCATION) {
    location_received(iter);
    return;
  }
  if (s_timeout_timer) {
    app_timer_cancel(s_timeout_timer);
    s_timeout_timer = NULL;
  }
  if (s_reply_handler) {
    s_reply_handler(type, iter, NULL);
  }
}

void comm_init(NavigationHandler navigation_handler) {
  s_navigation_handler = navigation_handler;
  app_message_register_inbox_received(inbox_received);
  app_message_register_outbox_sent(outbox_sent);
  app_message_register_outbox_failed(outbox_failed);
  uint32_t inbox = app_message_inbox_size_maximum();
  if (inbox > INBOX_SIZE) {
    inbox = INBOX_SIZE;
  }
  app_message_open(inbox, OUTBOX_SIZE);
}

void comm_set_reply_handler(ReplyHandler handler) {
  s_reply_handler = handler;
}

void comm_clear_reply_handler(ReplyHandler handler) {
  if (s_reply_handler == handler) {
    s_reply_handler = NULL;
    stop_waiting();
    if (s_timeout_timer) {
      app_timer_cancel(s_timeout_timer);
      s_timeout_timer = NULL;
    }
  }
}

static void submit(Request request) {
  bool navigation = is_navigation_request(request.request);
  if (!connection_service_peek_pebble_app_connection()) {
    if (!navigation) {
      fail(_("Phone not connected"));
    }
    return;
  }
  if (!navigation) {
    stop_waiting();
  }
  if (needs_location(&request)) {
    s_waiting = request;
    s_location_timer = app_timer_register(LOCATION_TIMEOUT_MS, location_timeout_callback, NULL);
    request = (Request){ .request = REQUEST_LOCATION };
  }
  enqueue(request, false);
  if (!navigation) {
    if (s_timeout_timer) {
      app_timer_cancel(s_timeout_timer);
    }
    s_timeout_timer = app_timer_register(REPLY_TIMEOUT_MS, timeout_callback, NULL);
  }
  if (!s_retry_timer) {
    send_queued();
  }
}

void comm_request(int request, int32_t id) {
  submit((Request){ .request = request, .id = id });
}

#if defined(PBL_MICROPHONE)
void comm_request_navigate(int32_t destination_id, int32_t origin_id) {
  submit((Request){ .request = REQUEST_NAVIGATE, .id = destination_id, .origin_id = origin_id });
}

void comm_request_destinations(const char *query) {
  snprintf(s_query, sizeof(s_query), "%s", query ? query : "");
  comm_request(REQUEST_DESTINATIONS, 0);
}
#endif
