#include "trip_window.h"
#include "comm.h"
#include "protocol.h"
#include "util.h"

#define MAX_LEGS 16

enum {
  F_LINE,
  F_FG,
  F_BG,
  F_DIRECTION,
  F_FROM,
  F_DEPARTURE,
  F_TO,
  F_ARRIVAL,
  FIELD_COUNT,
};

/* Legs without a line are walks, with their minutes in the second field. */
#define F_WALK_MINUTES F_FG

typedef struct {
  char *fields[FIELD_COUNT];
} Leg;

typedef struct {
  char status[160];
  char items[ITEMS_CAPACITY + 1];
  Leg legs[MAX_LEGS];
} Buffers;

static Window *s_window;
static MenuLayer *s_menu_layer;
static TextLayer *s_status_layer;
static Buffers *s_buffers;
static int s_count;

static void show_status(const char *text) {
  snprintf(s_buffers->status, sizeof(s_buffers->status), "%s", text);
  text_layer_set_text(s_status_layer, s_buffers->status);
  layer_set_hidden(text_layer_get_layer(s_status_layer), false);
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if (reply == REPLY_TRIP && iter) {
    tuple_copy_text(dict_find(iter, KEY_ITEMS), s_buffers->items, sizeof(s_buffers->items));
    char *records[MAX_LEGS];
    s_count = split_records(s_buffers->items, records, MAX_LEGS);
    for (int i = 0; i < s_count; i++) {
      split_fields(records[i], s_buffers->legs[i].fields, FIELD_COUNT);
    }
    menu_layer_reload_data(s_menu_layer);
    layer_set_hidden(text_layer_get_layer(s_status_layer), true);
  } else if (reply == REPLY_ERROR) {
    show_status(error ? error : "");
  }
}

static int16_t line_height(void) {
  return is_large_display() ? 22 : 18;
}

static bool is_walk(const Leg *leg) {
  return !leg->fields[F_LINE][0];
}

static uint16_t get_num_rows(MenuLayer *menu_layer, uint16_t section, void *context) {
  return s_count;
}

static int16_t get_cell_height(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  if (index->row < s_count && is_walk(&s_buffers->legs[index->row])) {
    return line_height() + 8;
  }
  return 5 * line_height() + 10;
}

static void draw_text(GContext *ctx, const char *text, bool bold, GRect box) {
  bool large = is_large_display();
  const char *font = large ? (bold ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_18)
                           : (bold ? FONT_KEY_GOTHIC_14_BOLD : FONT_KEY_GOTHIC_14);
  graphics_draw_text(ctx, text, fonts_get_system_font(font), box,
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
}

static void draw_row(GContext *ctx, const Layer *cell_layer, MenuIndex *index, void *context) {
  if (index->row >= s_count) {
    return;
  }
  const Leg *leg = &s_buffers->legs[index->row];
  GRect bounds = layer_get_bounds(cell_layer);
  bool highlighted = menu_cell_layer_is_highlighted(cell_layer);
  GColor text = highlighted ? GColorWhite : GColorBlack;
  int16_t line = line_height();
  int16_t x = PBL_IF_ROUND_ELSE(is_large_display() ? 30 : 22, 5);
  int16_t width = bounds.size.w - 2 * x;
  int16_t y = 2;
  graphics_context_set_text_color(ctx, text);
  if (is_walk(leg)) {
    char walk[40];
    snprintf(walk, sizeof(walk), "%s %s %s", _("Walk"), leg->fields[F_WALK_MINUTES], _("min"));
    draw_text(ctx, walk, false, GRect(x, y, width, line));
    return;
  }
  int16_t badge_w = is_large_display() ? 48 : 38;
  draw_line_badge(ctx, GRect(x, y + 1, badge_w, line), leg->fields[F_LINE],
                  leg->fields[F_FG], leg->fields[F_BG], highlighted);
  graphics_context_set_text_color(ctx, text);
  draw_text(ctx, leg->fields[F_DIRECTION], true, GRect(x + badge_w + 4, y, width - badge_w - 4, line));
  y += line + 3;
  draw_text(ctx, leg->fields[F_DEPARTURE], true, GRect(x, y, width, line));
  y += line;
  draw_text(ctx, leg->fields[F_FROM], false, GRect(x, y, width, line));
  y += line;
  draw_text(ctx, leg->fields[F_ARRIVAL], true, GRect(x, y, width, line));
  y += line;
  draw_text(ctx, leg->fields[F_TO], false, GRect(x, y, width, line));
}

static void window_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  GRect bounds = layer_get_bounds(root);

  s_menu_layer = menu_layer_create(bounds);
  menu_layer_set_callbacks(s_menu_layer, NULL, (MenuLayerCallbacks) {
    .get_num_rows = get_num_rows,
    .get_cell_height = get_cell_height,
    .draw_row = draw_row,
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

  show_status(_("Loading..."));
}

static void window_appear(Window *window) {
  comm_set_reply_handler(reply_handler);
  if (s_count == 0) {
    comm_request(REQUEST_TRIP, 0);
  }
}

static void window_disappear(Window *window) {
  comm_clear_reply_handler(reply_handler);
}

static void window_unload(Window *window) {
  text_layer_destroy(s_status_layer);
  menu_layer_destroy(s_menu_layer);
  window_destroy(s_window);
  s_window = NULL;
  free(s_buffers);
  s_buffers = NULL;
}

void trip_window_push(void) {
  if (s_window) {
    return;
  }
  s_buffers = malloc(sizeof(Buffers));
  if (!s_buffers) {
    return;
  }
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
