#include "util.h"
#include "protocol.h"

static int split(char *text, char separator, char **parts, int max_parts) {
  if (!text || !*text) {
    return 0;
  }
  int count = 0;
  char *start = text;
  while (count < max_parts) {
    parts[count++] = start;
    char *end = strchr(start, separator);
    if (!end) {
      break;
    }
    *end = '\0';
    start = end + 1;
  }
  return count;
}

int split_records(char *text, char **records, int max_records) {
  return split(text, RECORD_SEPARATOR, records, max_records);
}

int split_fields(char *record, char **fields, int max_fields) {
  int count = split(record, FIELD_SEPARATOR, fields, max_fields);
  for (int i = count; i < max_fields; i++) {
    fields[i] = "";
  }
  return count;
}

void tuple_copy_text(const Tuple *tuple, char *buffer, size_t size) {
  if (!tuple || tuple->type != TUPLE_CSTRING || size == 0) {
    if (size > 0) {
      buffer[0] = '\0';
    }
    return;
  }
  size_t length = tuple->length;
  if (length >= size) {
    length = size - 1;
  }
  memcpy(buffer, tuple->value->cstring, length);
  buffer[length] = '\0';
}

int32_t tuple_int(const Tuple *tuple) {
  if (!tuple) {
    return 0;
  }
  if (tuple->type == TUPLE_INT) {
    switch (tuple->length) {
      case 1: return tuple->value->int8;
      case 2: return tuple->value->int16;
      default: return tuple->value->int32;
    }
  }
  if (tuple->type == TUPLE_UINT) {
    switch (tuple->length) {
      case 1: return tuple->value->uint8;
      case 2: return tuple->value->uint16;
      default: return (int32_t)tuple->value->uint32;
    }
  }
  return 0;
}

GColor color_from_hex(const char *hex, GColor fallback) {
  if (!hex || strlen(hex) != 6) {
    return fallback;
  }
  uint32_t value = 0;
  for (int i = 0; i < 6; i++) {
    char c = hex[i];
    value <<= 4;
    if (c >= '0' && c <= '9') {
      value |= (uint32_t)(c - '0');
    } else if (c >= 'A' && c <= 'F') {
      value |= (uint32_t)(c - 'A' + 10);
    } else if (c >= 'a' && c <= 'f') {
      value |= (uint32_t)(c - 'a' + 10);
    } else {
      return fallback;
    }
  }
  return GColorFromHEX(value);
}

GColor readable_text_color(GColor background) {
#ifdef PBL_COLOR
  int brightness = background.r * 3 + background.g * 6 + background.b;
  return brightness > 15 ? GColorBlack : GColorWhite;
#else
  return gcolor_equal(background, GColorWhite) ? GColorBlack : GColorWhite;
#endif
}

void draw_line_badge(GContext *ctx, GRect box, const char *label,
                     const char *fg_hex, const char *bg_hex, bool highlighted) {
#ifdef PBL_COLOR
  (void)highlighted;
  GColor bg = color_from_hex(bg_hex, GColorDarkGray);
  GColor fg = color_from_hex(fg_hex, readable_text_color(bg));
  if (gcolor_equal(fg, bg)) {
    fg = readable_text_color(bg);
  }
#else
  (void)fg_hex;
  (void)bg_hex;
  GColor bg = highlighted ? GColorWhite : GColorBlack;
  GColor fg = highlighted ? GColorBlack : GColorWhite;
#endif
  graphics_context_set_fill_color(ctx, bg);
  graphics_fill_rect(ctx, box, 3, GCornersAll);
  graphics_context_set_text_color(ctx, fg);
  GFont font = fonts_get_system_font(FONT_KEY_GOTHIC_14_BOLD);
  GRect text_box = GRect(box.origin.x + 1, box.origin.y + (box.size.h - 18) / 2,
                         box.size.w - 2, 18);
  graphics_draw_text(ctx, label, font, text_box, GTextOverflowModeTrailingEllipsis,
                     GTextAlignmentCenter, NULL);
}

static int16_t s_display_width = PBL_DISPLAY_WIDTH;

/* Measured at runtime, because the Watchy runs the flint binary on a 200x200 display (watchy.c). */
void display_init(Window *window) {
  s_display_width = layer_get_bounds(window_get_root_layer(window)).size.w;
}

bool is_large_display(void) {
  return s_display_width >= 200;
}

void format_clock(char *buffer, size_t size, time_t time) {
  strftime(buffer, size, clock_is_24h_style() ? "%H:%M" : "%I:%M %p", localtime(&time));
}

void format_countdown(char *buffer, size_t size, time_t event_time) {
  int32_t left = (int32_t)(event_time - time(NULL)) + 5;
  bool negative = left < 0;
  if (negative) {
    left = -left;
  }
  if (left < 70) {
    snprintf(buffer, size, "%s", _("NOW"));
    return;
  }
  int32_t minutes = left / 60;
  if (minutes < 60) {
    snprintf(buffer, size, "%s%d %s", negative ? "-" : "", (int)minutes, _("min"));
  } else {
    snprintf(buffer, size, "%s%d h %02d", negative ? "-" : "", (int)(minutes / 60), (int)(minutes % 60));
  }
}

static TickCallback s_minute_callback;
static TickCallback s_second_callback;

static void tick_handler(struct tm *tick_time, TimeUnits units_changed) {
  if (s_second_callback) {
    s_second_callback();
  }
  if (s_minute_callback && (units_changed & MINUTE_UNIT)) {
    s_minute_callback();
  }
}

static void ticks_update(void) {
  tick_timer_service_unsubscribe();
  if (s_second_callback) {
    tick_timer_service_subscribe(SECOND_UNIT, tick_handler);
  } else if (s_minute_callback) {
    tick_timer_service_subscribe(MINUTE_UNIT, tick_handler);
  }
}

void ticks_set_minute_callback(TickCallback callback) {
  s_minute_callback = callback;
  ticks_update();
}

void ticks_set_second_callback(TickCallback callback) {
  s_second_callback = callback;
  ticks_update();
}
