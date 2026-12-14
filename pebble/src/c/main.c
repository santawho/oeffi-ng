#include <pebble.h>

#include "board_window.h"
#include "comm.h"
#include "destination_window.h"
#include "favorites_window.h"
#include "nav_window.h"
#include "protocol.h"
#include "util.h"

typedef enum {
  ITEM_NAVIGATION,
  ITEM_NAVIGATE_TO,
  ITEM_NEAREST,
  ITEM_FAVORITES,
  ITEM_COUNT,
} MenuItem;

static Window *s_window;
static MenuLayer *s_menu_layer;
static bool s_has_microphone;
static GBitmap *s_icons[ITEM_COUNT];

static bool item_visible(MenuItem item) {
  switch (item) {
    case ITEM_NAVIGATION: return nav_is_active();
    case ITEM_NAVIGATE_TO: return s_has_microphone;
    default: return true;
  }
}

static int item_count(void) {
  int count = 0;
  for (int item = 0; item < ITEM_COUNT; item++) {
    count += item_visible(item) ? 1 : 0;
  }
  return count;
}

static MenuItem item_at(int row) {
  for (int item = 0; item < ITEM_COUNT; item++) {
    if (item_visible(item) && row-- == 0) {
      return (MenuItem)item;
    }
  }
  return ITEM_COUNT;
}

static const char *item_title(MenuItem item) {
  switch (item) {
    case ITEM_NAVIGATION: return _("Navigation");
    case ITEM_NAVIGATE_TO: return _("Navigate to");
    case ITEM_NEAREST: return _("Nearby");
    case ITEM_FAVORITES: return _("Favorites");
    case ITEM_COUNT: break;
  }
  return "";
}

static uint16_t get_num_rows(MenuLayer *menu_layer, uint16_t section, void *context) {
  return item_count();
}

static int16_t get_header_height(MenuLayer *menu_layer, uint16_t section, void *context) {
  return PBL_IF_ROUND_ELSE(0, MENU_CELL_BASIC_HEADER_HEIGHT);
}

static void draw_header(GContext *ctx, const Layer *cell_layer, uint16_t section, void *context) {
#ifdef PBL_COLOR
  GRect bounds = layer_get_bounds(cell_layer);
  graphics_context_set_fill_color(ctx, GColorMayGreen);
  graphics_fill_rect(ctx, bounds, 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
  graphics_draw_text(ctx, "Öffi NG", fonts_get_system_font(FONT_KEY_GOTHIC_14_BOLD),
                     GRect(4, -2, bounds.size.w - 8, bounds.size.h + 2),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
#else
  menu_cell_basic_header_draw(ctx, cell_layer, "Öffi NG");
#endif
}

static void draw_row(GContext *ctx, const Layer *cell_layer, MenuIndex *index, void *context) {
  MenuItem item = item_at(index->row);
  GRect bounds = layer_get_bounds(cell_layer);
  bool highlighted = menu_cell_layer_is_highlighted(cell_layer);
  GFont font = fonts_get_system_font(is_large_display() ? FONT_KEY_GOTHIC_28_BOLD : FONT_KEY_GOTHIC_24_BOLD);
  const char *title = item_title(item);
  const int16_t icon_size = 25;
  const int16_t gap = 8;
  int16_t text_max = bounds.size.w - icon_size - gap - 12;
  GSize text = graphics_text_layout_get_content_size(title, font, GRect(0, 0, text_max, bounds.size.h),
                                                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft);
  int16_t x = PBL_IF_ROUND_ELSE((bounds.size.w - icon_size - gap - text.w) / 2, 6);
  if (x < 4) {
    x = 4;
  }
  graphics_context_set_compositing_mode(ctx, GCompOpSet);
  graphics_draw_bitmap_in_rect(ctx, s_icons[item],
                               GRect(x, (bounds.size.h - icon_size) / 2, icon_size, icon_size));
  graphics_context_set_text_color(ctx, highlighted ? GColorWhite : GColorBlack);
  int16_t text_h = is_large_display() ? 34 : 30;
  graphics_draw_text(ctx, title, font,
                     GRect(x + icon_size + gap, (bounds.size.h - text_h) / 2 - 2, text_max, text_h),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  switch (item_at(index->row)) {
    case ITEM_NAVIGATION:
      nav_window_push();
      break;
    case ITEM_NAVIGATE_TO:
      destination_window_push();
      break;
    case ITEM_NEAREST:
      board_window_push(REQUEST_NEAREST, 0, _("Nearby"));
      break;
    case ITEM_FAVORITES:
      favorites_window_push();
      break;
    case ITEM_COUNT:
      break;
  }
}

static void navigation_changed(void) {
  if (s_menu_layer) {
    menu_layer_reload_data(s_menu_layer);
  }
}

static void window_load(Window *window) {
  display_init(window);
  Layer *root = window_get_root_layer(window);
  s_menu_layer = menu_layer_create(layer_get_bounds(root));
  menu_layer_set_callbacks(s_menu_layer, NULL, (MenuLayerCallbacks) {
    .get_num_rows = get_num_rows,
    .get_header_height = get_header_height,
    .draw_header = draw_header,
    .draw_row = draw_row,
    .select_click = select_click,
  });
  menu_layer_set_highlight_colors(s_menu_layer, PBL_IF_COLOR_ELSE(GColorMayGreen, GColorBlack), GColorWhite);
  menu_layer_set_click_config_onto_window(s_menu_layer, window);
  layer_add_child(root, menu_layer_get_layer(s_menu_layer));
}

static void window_unload(Window *window) {
  menu_layer_destroy(s_menu_layer);
  s_menu_layer = NULL;
}

#if defined(PBL_MICROPHONE)
static void unused_dictation_callback(DictationSession *session, DictationSessionStatus status,
                                      char *transcription, void *context) {
}
#endif

/* Checked at runtime, because the Watchy runs the flint binary but has no microphone. */
static bool microphone_available(void) {
#if defined(PBL_MICROPHONE)
  DictationSession *session = dictation_session_create(0, unused_dictation_callback, NULL);
  if (session) {
    dictation_session_destroy(session);
    return true;
  }
#endif
  return false;
}

static void init(void) {
  i18n_init();
  s_has_microphone = microphone_available();
  s_icons[ITEM_NAVIGATION] = gbitmap_create_with_resource(RESOURCE_ID_IMAGE_MENU_ICON);
#if defined(PBL_MICROPHONE)
  s_icons[ITEM_NAVIGATE_TO] = gbitmap_create_with_resource(RESOURCE_ID_IMAGE_MENU_DICTATE);
#endif
  s_icons[ITEM_NEAREST] = gbitmap_create_with_resource(RESOURCE_ID_IMAGE_MENU_NEAREST);
  s_icons[ITEM_FAVORITES] = gbitmap_create_with_resource(RESOURCE_ID_IMAGE_MENU_FAVORITES);
  comm_init(nav_handle_message);
  nav_init(true, navigation_changed);

  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);

  if (launch_reason() == APP_LAUNCH_PHONE) {
    vibes_double_pulse();
    light_enable_interaction();
  }
  comm_request(REQUEST_NAVIGATION, 0);
}

static void deinit(void) {
  window_destroy(s_window);
  for (int i = 0; i < ITEM_COUNT; i++) {
    if (s_icons[i]) {
      gbitmap_destroy(s_icons[i]);
    }
  }
}

int main(void) {
  init();
  app_event_loop();
  deinit();
}
