#pragma once

#include <pebble.h>

typedef void (*NavigationChangedCallback)(void);

void nav_init(bool open_when_active, NavigationChangedCallback changed);
void nav_handle_message(DictionaryIterator *iter);
bool nav_is_active(void);
void nav_window_push(void);
/* Leaves the navigation once Öffi NG confirms that it has ended. */
void nav_expect_stop(void);
void nav_expect_start(void);
