#include "journey_window.h"
#include "comm.h"
#include "nav_window.h"
#include "protocol.h"
#include "util.h"

#define MAX_STOPS 40

enum {
  F_INDEX,
  F_NAME,
  F_ARRIVAL,
  FIELD_COUNT,
};

typedef struct {
  char *fields[FIELD_COUNT];
} JourneyStop;

typedef struct {
  char status[160];
  char items[ITEMS_CAPACITY + 1];
  JourneyStop stops[MAX_STOPS];
} Buffers;

static Window *s_window;
static MenuLayer *s_menu_layer;
static TextLayer *s_status_layer;
static Buffers *s_buffers;
static int s_departure_index;
static int s_count;
static int s_confirm_row;
static bool s_starting;

static void show_status(const char *text) {
  snprintf(s_buffers->status, sizeof(s_buffers->status), "%s", text);
  text_layer_set_text(s_status_layer, s_buffers->status);
  layer_set_hidden(text_layer_get_layer(s_status_layer), false);
  layer_set_hidden(menu_layer_get_layer(s_menu_layer), true);
}

static void show_list(void) {
  layer_set_hidden(text_layer_get_layer(s_status_layer), true);
  layer_set_hidden(menu_layer_get_layer(s_menu_layer), false);
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if (reply == REPLY_JOURNEY && iter) {
    tuple_copy_text(dict_find(iter, KEY_ITEMS), s_buffers->items, sizeof(s_buffers->items));
    char *records[MAX_STOPS];
    s_count = split_records(s_buffers->items, records, MAX_STOPS);
    for (int i = 0; i < s_count; i++) {
      split_fields(records[i], s_buffers->stops[i].fields, FIELD_COUNT);
    }
    menu_layer_reload_data(s_menu_layer);
    show_list();
  } else if (reply == REPLY_ERROR) {
    char message[160];
    if (iter) {
      tuple_copy_text(dict_find(iter, KEY_TITLE), message, sizeof(message));
    } else {
      snprintf(message, sizeof(message), "%s", error ? error : "");
    }
    s_starting = false;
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
  const JourneyStop *stop = &s_buffers->stops[index->row];
  menu_cell_basic_draw(ctx, cell_layer, stop->fields[F_NAME],
                       index->row == s_confirm_row ? _("Again: navigate") : stop->fields[F_ARRIVAL], NULL);
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  if (index->row >= s_count || s_starting) {
    return;
  }
  if (index->row != s_confirm_row) {
    s_confirm_row = index->row;
    layer_mark_dirty(menu_layer_get_layer(menu_layer));
    return;
  }
  s_starting = true;
  show_status(_("Starting navigation..."));
  nav_expect_start();
  comm_request(REQUEST_JOURNEY_NAVIGATE, atoi(s_buffers->stops[index->row].fields[F_INDEX]));
}

static void selection_changed(MenuLayer *menu_layer, MenuIndex new_index, MenuIndex old_index, void *context) {
  if (new_index.row != old_index.row) {
    s_confirm_row = -1;
  }
}

static void remove_self(void *context) {
  if (s_window) {
    window_stack_remove(s_window, false);
  }
}

static void window_appear(Window *window) {
  comm_set_reply_handler(reply_handler);
}

static void window_disappear(Window *window) {
  comm_clear_reply_handler(reply_handler);
  if (s_starting) {
    app_timer_register(0, remove_self, NULL);
  }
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
    .selection_changed = selection_changed,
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
  comm_request(REQUEST_JOURNEY, s_departure_index);
}

static void window_unload(Window *window) {
  comm_clear_reply_handler(reply_handler);
  text_layer_destroy(s_status_layer);
  menu_layer_destroy(s_menu_layer);
  window_destroy(s_window);
  s_window = NULL;
  free(s_buffers);
  s_buffers = NULL;
}

void journey_window_push(int departure_index) {
  if (s_window) {
    return;
  }
  s_buffers = malloc(sizeof(Buffers));
  if (!s_buffers) {
    return;
  }
  s_departure_index = departure_index;
  s_count = 0;
  s_confirm_row = -1;
  s_starting = false;
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .appear = window_appear,
    .disappear = window_disappear,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);
}
