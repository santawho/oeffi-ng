#pragma once

#include <pebble.h>

#include "i18n.h"

int split_records(char *text, char **records, int max_records);
int split_fields(char *record, char **fields, int max_fields);

void tuple_copy_text(const Tuple *tuple, char *buffer, size_t size);
int32_t tuple_int(const Tuple *tuple);

GColor color_from_hex(const char *hex, GColor fallback);
GColor readable_text_color(GColor background);

void draw_line_badge(GContext *ctx, GRect box, const char *label,
                     const char *fg_hex, const char *bg_hex, bool highlighted);

void display_init(Window *window);
bool is_large_display(void);
void format_clock(char *buffer, size_t size, time_t time);
void format_countdown(char *buffer, size_t size, time_t event_time);

typedef void (*TickCallback)(void);
void ticks_set_minute_callback(TickCallback callback);
void ticks_set_second_callback(TickCallback callback);
