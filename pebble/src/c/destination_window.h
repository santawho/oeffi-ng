#pragma once

#include <pebble.h>

#if defined(PBL_MICROPHONE)
void destination_window_push(void);
#else
static inline void destination_window_push(void) {}
#endif
