#include "board_window.h"
#include "comm.h"
#include "destination_window.h"
#include "journey_window.h"
#include "protocol.h"
#include "util.h"

#define MAX_DEPARTURES 16
#define FIELD_COUNT 9

enum {
  F_LINE,
  F_FG,
  F_BG,
  F_DESTINATION,
  F_TIME,
  F_EPOCH,
  F_DELAY,
  F_POSITION,
  F_FLAGS,
};

typedef struct {
  char *fields[FIELD_COUNT];
  time_t epoch;
  int delay;
  int flags;
} Departure;

static Window *s_window;
static MenuLayer *s_menu_layer;
static TextLayer *s_status_layer;

static int32_t s_station_id;
static char s_title[64];
static char s_subtitle[64];
static char s_status[160];
static char s_items[ITEMS_CAPACITY + 1];
static Departure s_departures[MAX_DEPARTURES];
static int s_count;

/* The first row starts a navigation from this station, on watches that can ask for the destination. */
static int first_departure_row(void) {
  return destination_window_available() ? 1 : 0;
}

static int16_t row_height(void) {
  return is_large_display() ? 58 : 46;
}

static int16_t header_height(void) {
  return is_large_display() ? 46 : 38;
}

static int16_t horizontal_inset(void) {
  return PBL_IF_ROUND_ELSE(is_large_display() ? 22 : 16, 2);
}

static void show_status(const char *text) {
  snprintf(s_status, sizeof(s_status), "%s", text);
  text_layer_set_text(s_status_layer, s_status);
  layer_set_hidden(text_layer_get_layer(s_status_layer), false);
}

static void show_list(void) {
  layer_set_hidden(text_layer_get_layer(s_status_layer), true);
}

static void parse_items(void) {
  char *records[MAX_DEPARTURES];
  s_count = split_records(s_items, records, MAX_DEPARTURES);
  for (int i = 0; i < s_count; i++) {
    Departure *d = &s_departures[i];
    split_fields(records[i], d->fields, FIELD_COUNT);
    d->epoch = (time_t)atoi(d->fields[F_EPOCH]);
    d->delay = atoi(d->fields[F_DELAY]);
    d->flags = atoi(d->fields[F_FLAGS]);
  }
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if (reply == REPLY_DEPARTURES && iter) {
    tuple_copy_text(dict_find(iter, KEY_TITLE), s_title, sizeof(s_title));
    tuple_copy_text(dict_find(iter, KEY_SUBTITLE), s_subtitle, sizeof(s_subtitle));
    tuple_copy_text(dict_find(iter, KEY_ITEMS), s_items, sizeof(s_items));
    parse_items();
    menu_layer_reload_data(s_menu_layer);
    if (s_count == 0) {
      show_status(_("No departures"));
    } else {
      menu_layer_set_selected_index(s_menu_layer, MenuIndex(0, first_departure_row()),
                                    MenuRowAlignCenter, false);
      show_list();
    }
  } else if (reply == REPLY_ERROR) {
    char message[160];
    if (iter) {
      tuple_copy_text(dict_find(iter, KEY_TITLE), message, sizeof(message));
    } else {
      snprintf(message, sizeof(message), "%s", error ? error : "");
    }
    s_count = 0;
    menu_layer_reload_data(s_menu_layer);
    show_status(message);
  }
}

static void request(void) {
  show_status(_("Loading..."));
  comm_request(REQUEST_DEPARTURES, s_station_id);
}

static uint16_t get_num_rows(MenuLayer *menu_layer, uint16_t section, void *context) {
  return s_count > 0 ? s_count + first_departure_row() : 0;
}

static int16_t get_header_height(MenuLayer *menu_layer, uint16_t section, void *context) {
  return header_height();
}

static int16_t get_cell_height(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  return index->row < first_departure_row() ? (is_large_display() ? 38 : 30) : row_height();
}

static void draw_header(GContext *ctx, const Layer *cell_layer, uint16_t section, void *context) {
  GRect bounds = layer_get_bounds(cell_layer);
  int16_t inset = PBL_IF_ROUND_ELSE(horizontal_inset() + 8, 4);
  bool large = is_large_display();
#ifdef PBL_COLOR
  graphics_context_set_fill_color(ctx, GColorMayGreen);
  graphics_fill_rect(ctx, bounds, 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
#else
  graphics_context_set_text_color(ctx, GColorBlack);
#endif
  GTextAlignment alignment = PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft);
  graphics_draw_text(ctx, s_title,
                     fonts_get_system_font(large ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD),
                     GRect(inset, -3, bounds.size.w - 2 * inset, large ? 28 : 22),
                     GTextOverflowModeTrailingEllipsis, alignment, NULL);
  graphics_draw_text(ctx, s_subtitle,
                     fonts_get_system_font(large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14),
                     GRect(inset, large ? 22 : 17, bounds.size.w - 2 * inset, large ? 22 : 18),
                     GTextOverflowModeTrailingEllipsis, alignment, NULL);
}

static void draw_navigate_row(GContext *ctx, const Layer *cell_layer) {
  GRect bounds = layer_get_bounds(cell_layer);
  bool large = is_large_display();
  int16_t inset = horizontal_inset() + 2;
  int16_t text_h = large ? 28 : 22;
  graphics_context_set_text_color(ctx, menu_cell_layer_is_highlighted(cell_layer) ? GColorWhite : GColorBlack);
  graphics_draw_text(ctx, _("Navigate from here"),
                     fonts_get_system_font(large ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD),
                     GRect(inset, (bounds.size.h - text_h) / 2 - 2, bounds.size.w - 2 * inset, text_h),
                     GTextOverflowModeTrailingEllipsis,
                     PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft), NULL);
}

static void draw_row(GContext *ctx, const Layer *cell_layer, MenuIndex *index, void *context) {
  int row = index->row - first_departure_row();
  if (row < 0) {
    draw_navigate_row(ctx, cell_layer);
    return;
  }
  if (row >= s_count) {
    return;
  }
  const Departure *d = &s_departures[row];
  GRect bounds = layer_get_bounds(cell_layer);
  bool highlighted = menu_cell_layer_is_highlighted(cell_layer);
  bool large = is_large_display();
  int16_t inset = horizontal_inset();
  int16_t width = bounds.size.w - 2 * inset;
  int16_t badge_w = large ? 48 : 38;
  int16_t badge_h = large ? 22 : 19;
  int16_t countdown_w = large ? 40 : 30;
  int16_t first_line_h = large ? 28 : 22;

  GColor text = highlighted ? GColorWhite : GColorBlack;
  GColor accent = highlighted ? GColorWhite : PBL_IF_COLOR_ELSE(GColorRed, GColorBlack);

  draw_line_badge(ctx, GRect(inset, 3, badge_w, badge_h), d->fields[F_LINE],
                  d->fields[F_FG], d->fields[F_BG], highlighted);

  graphics_context_set_text_color(ctx, text);
  int16_t destination_x = inset + badge_w + 4;
  graphics_draw_text(ctx, d->fields[F_DESTINATION],
                     fonts_get_system_font(large ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD),
                     GRect(destination_x, large ? -3 : -1, width - badge_w - 4, first_line_h),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);

  GFont small = fonts_get_system_font(large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14);
  GFont small_bold = fonts_get_system_font(large ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_14_BOLD);
  int16_t y = first_line_h - (large ? 2 : 1);
  int16_t h = large ? 24 : 18;
  int16_t x = inset;
  int16_t available = width - countdown_w;

  int32_t minutes = (int32_t)((d->epoch - time(NULL)) / 60);
  if (minutes < 100) {
    char countdown[8];
    snprintf(countdown, sizeof(countdown), "%d'", (int)(minutes < 0 ? 0 : minutes));
    graphics_draw_text(ctx, countdown, small_bold, GRect(inset + available, y, countdown_w, h),
                       GTextOverflowModeFill, GTextAlignmentRight, NULL);
  }

  GSize size = graphics_text_layout_get_content_size(d->fields[F_TIME], small_bold,
                                                     GRect(0, 0, available, h),
                                                     GTextOverflowModeFill, GTextAlignmentLeft);
  graphics_draw_text(ctx, d->fields[F_TIME], small_bold, GRect(x, y, available, h),
                     GTextOverflowModeFill, GTextAlignmentLeft, NULL);
  x += size.w + 4;

  if (d->delay != 0) {
    char delay[8];
    snprintf(delay, sizeof(delay), "%+d", d->delay);
    graphics_context_set_text_color(ctx, d->delay > 0 ? accent : text);
    size = graphics_text_layout_get_content_size(delay, small_bold, GRect(0, 0, available, h),
                                                 GTextOverflowModeFill, GTextAlignmentLeft);
    graphics_draw_text(ctx, delay, small_bold, GRect(x, y, available, h),
                       GTextOverflowModeFill, GTextAlignmentLeft, NULL);
    x += size.w + 4;
  }

  if (d->fields[F_POSITION][0]) {
    bool changed = d->flags & DEPARTURE_FLAG_POSITION_CHANGED;
    graphics_context_set_text_color(ctx, changed ? accent : text);
    int16_t remaining = inset + available - x;
    if (remaining > 10) {
      graphics_draw_text(ctx, d->fields[F_POSITION], changed ? small_bold : small,
                         GRect(x, y, remaining, h),
                         GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
    }
  }
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  if (index->row < first_departure_row()) {
    destination_window_push(s_station_id);
  } else {
    journey_window_push(index->row - first_departure_row());
  }
}

static void select_long_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  vibes_short_pulse();
  request();
}

static void window_appear(Window *window) {
  comm_set_reply_handler(reply_handler);
}

static void window_disappear(Window *window) {
  comm_clear_reply_handler(reply_handler);
}

static void minute_tick(void) {
  if (s_menu_layer) {
    menu_layer_reload_data(s_menu_layer);
  }
}

static void window_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  GRect bounds = layer_get_bounds(root);

  s_menu_layer = menu_layer_create(bounds);
  menu_layer_set_callbacks(s_menu_layer, NULL, (MenuLayerCallbacks) {
    .get_num_rows = get_num_rows,
    .get_header_height = get_header_height,
    .get_cell_height = get_cell_height,
    .draw_header = draw_header,
    .draw_row = draw_row,
    .select_click = select_click,
    .select_long_click = select_long_click,
  });
  menu_layer_set_highlight_colors(s_menu_layer, PBL_IF_COLOR_ELSE(GColorMayGreen, GColorBlack), GColorWhite);
  menu_layer_set_click_config_onto_window(s_menu_layer, window);
  layer_add_child(root, menu_layer_get_layer(s_menu_layer));

  int16_t margin = PBL_IF_ROUND_ELSE(24, 8);
  s_status_layer = text_layer_create(GRect(margin, bounds.size.h / 2 - 40, bounds.size.w - 2 * margin, 90));
  text_layer_set_font(s_status_layer, fonts_get_system_font(is_large_display() ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD));
  text_layer_set_text_alignment(s_status_layer, GTextAlignmentCenter);
  text_layer_set_background_color(s_status_layer, GColorClear);
  layer_add_child(root, text_layer_get_layer(s_status_layer));

  comm_set_reply_handler(reply_handler);
  ticks_set_minute_callback(minute_tick);
  request();
}

static void window_unload(Window *window) {
  ticks_set_minute_callback(NULL);
  comm_clear_reply_handler(reply_handler);
  text_layer_destroy(s_status_layer);
  menu_layer_destroy(s_menu_layer);
  s_status_layer = NULL;
  s_menu_layer = NULL;
  window_destroy(s_window);
  s_window = NULL;
}

void board_window_push(int32_t station_id, const char *title) {
  if (s_window) {
    window_stack_remove(s_window, false);
  }
  s_station_id = station_id;
  snprintf(s_title, sizeof(s_title), "%s", title ? title : "");
  s_subtitle[0] = '\0';
  s_count = 0;

  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .appear = window_appear,
    .disappear = window_disappear,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);
}
