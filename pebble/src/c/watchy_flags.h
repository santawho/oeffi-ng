/* Forced into the flint build only (wscript): sets PROCESS_INFO_HAS_PLATFORM_INFO (1 << 11 in the Watchy's
   PebbleOS) in the header the SDK generates, whose flags are PROCESS_INFO_PLATFORM_FLINT. See watchy.c. */
#pragma once
#include "pebble_process_info.h"
#define PROCESS_INFO_PLATFORM_FLINT (PROCESS_INFO_PLATFORM_FLINT | (1 << 11))
