#pragma once

#include <pebble.h>

typedef void (*ReplyHandler)(int reply, DictionaryIterator *iter, const char *error);
typedef void (*NavigationHandler)(DictionaryIterator *iter);

void comm_init(NavigationHandler navigation_handler);
void comm_set_reply_handler(ReplyHandler handler);
void comm_clear_reply_handler(ReplyHandler handler);
void comm_request(int request, int32_t favorite_id);
void comm_request_destinations(const char *query);
