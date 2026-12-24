#include "nav_menu_window.h"
#include "comm.h"
#include "nav_window.h"
#include "protocol.h"
#include "trip_window.h"
#include "util.h"

typedef enum {
  ITEM_TRIP,
  ITEM_REFRESH,
  ITEM_STOP,
  ITEM_COUNT,
} MenuItem;

static Window *s_window;
static MenuLayer *s_menu_layer;
static bool s_confirm_stop;
static bool s_stopping;
static char s_error[96];

static uint16_t get_num_rows(MenuLayer *menu_layer, uint16_t section, void *context) {
  return ITEM_COUNT;
}

static int16_t get_cell_height(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  return is_large_display() ? 56 : 44;
}

static void draw_row(GContext *ctx, const Layer *cell_layer, MenuIndex *index, void *context) {
  const char *title = "";
  const char *subtitle = NULL;
  switch ((MenuItem)index->row) {
    case ITEM_TRIP:
      title = _("Trip");
      break;
    case ITEM_REFRESH:
      title = _("Refresh");
      break;
    case ITEM_STOP:
      title = _("End navigation");
      if (s_error[0]) {
        subtitle = s_error;
      } else if (s_stopping) {
        subtitle = _("Ending...");
      } else if (s_confirm_stop) {
        subtitle = _("Press again to end");
      }
      break;
    case ITEM_COUNT:
      break;
  }
  menu_cell_basic_draw(ctx, cell_layer, title, subtitle, NULL);
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  switch ((MenuItem)index->row) {
    case ITEM_TRIP:
      trip_window_push();
      break;
    case ITEM_REFRESH:
      comm_request(REQUEST_NAVIGATION_REFRESH, 0);
      vibes_short_pulse();
      window_stack_remove(s_window, true);
      break;
    case ITEM_STOP:
      if (s_stopping) {
        break;
      }
      s_error[0] = '\0';
      if (s_confirm_stop) {
        s_confirm_stop = false;
        s_stopping = true;
        nav_expect_stop();
        comm_request(REQUEST_NAVIGATION_STOP, 0);
      } else {
        s_confirm_stop = true;
      }
      layer_mark_dirty(menu_layer_get_layer(s_menu_layer));
      break;
    case ITEM_COUNT:
      break;
  }
}

static void selection_changed(MenuLayer *menu_layer, MenuIndex new_index, MenuIndex old_index, void *context) {
  /* Also called without a change when the menu is reloaded. */
  if (new_index.row != old_index.row) {
    s_confirm_stop = false;
  }
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if (reply == REPLY_ERROR) {
    s_stopping = false;
    snprintf(s_error, sizeof(s_error), "%s", error ? error : "");
    layer_mark_dirty(menu_layer_get_layer(s_menu_layer));
  }
}

static void window_appear(Window *window) {
  comm_set_reply_handler(reply_handler);
}

static void window_disappear(Window *window) {
  comm_clear_reply_handler(reply_handler);
}

static void window_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  s_menu_layer = menu_layer_create(layer_get_bounds(root));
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
}

static void window_unload(Window *window) {
  menu_layer_destroy(s_menu_layer);
  s_menu_layer = NULL;
  window_destroy(s_window);
  s_window = NULL;
}

void nav_menu_window_push(void) {
  if (s_window) {
    return;
  }
  s_confirm_stop = false;
  s_stopping = false;
  s_error[0] = '\0';
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .appear = window_appear,
    .disappear = window_disappear,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);
}

void nav_menu_window_remove(void) {
  if (s_window) {
    window_stack_remove(s_window, false);
  }
}
