#pragma once

#include <pebble.h>

/* Shows the next stops of a departure, given by its row in the last departures. */
void journey_window_push(int departure_index);
