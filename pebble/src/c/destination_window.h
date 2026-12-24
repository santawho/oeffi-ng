#pragma once

#include <pebble.h>

#if defined(PBL_MICROPHONE)
/* Checked at runtime, because the Watchy runs the flint binary but has no microphone. */
bool destination_window_available(void);
/* Starts at the station with this id, or at the current location if it is 0. */
void destination_window_push(int32_t origin_id);
#else
static inline bool destination_window_available(void) { return false; }
static inline void destination_window_push(int32_t origin_id) {}
#endif
