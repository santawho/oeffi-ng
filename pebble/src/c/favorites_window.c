#include "favorites_window.h"
#include "board_window.h"
#include "comm.h"
#include "protocol.h"
#include "util.h"

#define MAX_FAVORITES 48

enum {
  F_ID,
  F_NAME,
  F_PLACE,
  FIELD_COUNT,
};

typedef struct {
  char *fields[FIELD_COUNT];
} Favorite;

static Window *s_window;
static MenuLayer *s_menu_layer;
static TextLayer *s_status_layer;
static char s_status[160];
static char s_items[ITEMS_CAPACITY + 1];
static Favorite s_favorites[MAX_FAVORITES];
static int s_count;
static int s_request;

static void show_status(const char *text) {
  snprintf(s_status, sizeof(s_status), "%s", text);
  text_layer_set_text(s_status_layer, s_status);
  layer_set_hidden(text_layer_get_layer(s_status_layer), false);
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if (reply == REPLY_STATIONS && iter) {
    tuple_copy_text(dict_find(iter, KEY_ITEMS), s_items, sizeof(s_items));
    char *records[MAX_FAVORITES];
    s_count = split_records(s_items, records, MAX_FAVORITES);
    for (int i = 0; i < s_count; i++) {
      split_fields(records[i], s_favorites[i].fields, FIELD_COUNT);
    }
    menu_layer_reload_data(s_menu_layer);
    layer_set_hidden(text_layer_get_layer(s_status_layer), s_count > 0);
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

static uint16_t get_num_rows(MenuLayer *menu_layer, uint16_t section, void *context) {
  return s_count;
}

static int16_t get_cell_height(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  return is_large_display() ? 56 : 44;
}

static void draw_row(GContext *ctx, const Layer *cell_layer, MenuIndex *index, void *context) {
  if (index->row >= s_count) {
    return;
  }
  const Favorite *favorite = &s_favorites[index->row];
  menu_cell_basic_draw(ctx, cell_layer, favorite->fields[F_NAME],
                       favorite->fields[F_PLACE][0] ? favorite->fields[F_PLACE] : NULL, NULL);
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  if (index->row >= s_count) {
    return;
  }
  const Favorite *favorite = &s_favorites[index->row];
  board_window_push(atoi(favorite->fields[F_ID]), favorite->fields[F_NAME]);
}

static void window_appear(Window *window) {
  comm_set_reply_handler(reply_handler);
}

static void window_disappear(Window *window) {
  comm_clear_reply_handler(reply_handler);
}

static void window_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  GRect bounds = layer_get_bounds(root);

  s_menu_layer = menu_layer_create(bounds);
  menu_layer_set_callbacks(s_menu_layer, NULL, (MenuLayerCallbacks) {
    .get_num_rows = get_num_rows,
    .get_cell_height = get_cell_height,
    .draw_row = draw_row,
    .select_click = select_click,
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
  show_status(_("Loading..."));
  comm_request(s_request, 0);
}

static void window_unload(Window *window) {
  comm_clear_reply_handler(reply_handler);
  text_layer_destroy(s_status_layer);
  menu_layer_destroy(s_menu_layer);
  window_destroy(s_window);
  s_window = NULL;
}

static void push(int request) {
  if (s_window) {
    return;
  }
  s_request = request;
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

void favorites_window_push(void) {
  push(REQUEST_FAVORITES);
}

void nearby_window_push(void) {
  push(REQUEST_NEARBY);
}
