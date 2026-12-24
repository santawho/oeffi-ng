#include "nav_window.h"
#include "comm.h"
#include "destination_window.h"
#include "nav_menu_window.h"
#include "protocol.h"
#include "util.h"

enum {
  L_COUNTDOWN,
  L_EXPLAIN,
  L_ACTION,
  L_TARGET,
  L_POSITIONS,
  L_TRANSFER,
  L_NEXT,
  L_WARNING,
  L_DESTINATION,
  L_COUNT,
};

typedef struct {
  bool active;
  time_t time;
  time_t arrival;
  int flags;
  char action[96];
  char next_action[96];
  char explain[24];
  char target[96];
  char positions[64];
  char line[160];
  char transfer[32];
  char departure[96];
  char destination[96];
} NavState;

static NavState s_state;
static bool s_open_when_active;
static bool s_starting;
static bool s_stopping;
static NavigationChangedCallback s_changed;

static Window *s_window;
static ScrollLayer *s_scroll_layer;
static TextLayer *s_layers[L_COUNT];
static Layer *s_line_layer;
static Layer *s_menu_dot_layer;

static char s_countdown_text[24];
static char s_explain_text[40];
static char s_positions_text[64];
static char s_transfer_text[64];
static char s_next_text[200];
static char s_destination_text[120];
static char *s_line_fields[4];
static char s_line_buffer[160];
static bool s_positions_changed;

static const uint32_t s_alarm_segments[] = { 600, 200, 600, 200, 600 };

static int16_t margin(void) {
  return PBL_IF_ROUND_ELSE(is_large_display() ? 30 : 22, 6);
}

static void update_countdown(void) {
  if (!s_window) {
    return;
  }
  if (!s_state.active) {
    snprintf(s_countdown_text, sizeof(s_countdown_text), "%s", _("No active navigation"));
  } else if (s_state.time == 0) {
    snprintf(s_countdown_text, sizeof(s_countdown_text), "%s", _("Arrived"));
  } else {
    format_countdown(s_countdown_text, sizeof(s_countdown_text), s_state.time);
  }
  text_layer_set_text(s_layers[L_COUNTDOWN], s_countdown_text);
}

static void second_tick(void) {
  update_countdown();
}

static void line_layer_update(Layer *layer, GContext *ctx) {
  if (!s_line_fields[0] || !s_line_fields[0][0]) {
    return;
  }
  GRect bounds = layer_get_bounds(layer);
  bool large = is_large_display();
  int16_t badge_w = large ? 52 : 42;
  int16_t badge_h = large ? 24 : 20;
  GFont font = fonts_get_system_font(large ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD);
  int16_t text_max = bounds.size.w - badge_w - 4;
  GSize text = graphics_text_layout_get_content_size(s_line_fields[3], font,
                                                     GRect(0, 0, text_max, bounds.size.h),
                                                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft);
  int16_t x = PBL_IF_ROUND_ELSE((bounds.size.w - badge_w - 4 - text.w) / 2, 0);
  if (x < 0) {
    x = 0;
  }
  draw_line_badge(ctx, GRect(x, 2, badge_w, badge_h), s_line_fields[0],
                  s_line_fields[1], s_line_fields[2], false);
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, s_line_fields[3], font,
                     GRect(x + badge_w + 4, large ? -3 : -1, text_max, bounds.size.h),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
}

/* Shows that select opens a menu, like the system does. */
static void menu_dot_update(Layer *layer, GContext *ctx) {
  GRect bounds = layer_get_bounds(layer);
  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_fill_circle(ctx, GPoint(bounds.size.w, bounds.size.h / 2), bounds.size.w - 1);
}

static void compose_texts(void) {
  char buffer[64];
  if (!s_state.active) {
    snprintf(s_explain_text, sizeof(s_explain_text), "%s",
             destination_window_available() ? _("Select: Navigate to") : "");
  } else if (s_state.time) {
    char clock[12];
    format_clock(clock, sizeof(clock), s_state.time);
    snprintf(s_explain_text, sizeof(s_explain_text), "%s  %s", clock, s_state.explain);
  } else {
    snprintf(s_explain_text, sizeof(s_explain_text), "%s", s_state.explain);
  }
  snprintf(buffer, sizeof(buffer), "%s", s_state.positions);
  char *fields[3];
  split_fields(buffer, fields, 3);
  s_positions_changed = atoi(fields[2]) != 0;
  if (fields[0][0] && fields[1][0]) {
    snprintf(s_positions_text, sizeof(s_positions_text), "%s  »  %s", fields[0], fields[1]);
  } else if (fields[1][0]) {
    snprintf(s_positions_text, sizeof(s_positions_text), "»  %s", fields[1]);
  } else if (fields[0][0]) {
    snprintf(s_positions_text, sizeof(s_positions_text), "%s  »", fields[0]);
  } else {
    s_positions_text[0] = '\0';
  }

  snprintf(buffer, sizeof(buffer), "%s", s_state.transfer);
  split_fields(buffer, fields, 2);
  s_transfer_text[0] = '\0';
  if (fields[0][0]) {
    snprintf(s_transfer_text, sizeof(s_transfer_text), "%s %s %s", _("Transfer"), fields[0], _("min"));
  }
  if (fields[1][0]) {
    size_t length = strlen(s_transfer_text);
    snprintf(s_transfer_text + length, sizeof(s_transfer_text) - length, "%s%s %s %s",
             length ? ", " : "", _("Walk"), fields[1], _("min"));
  }

  if (s_state.next_action[0] && s_state.departure[0]) {
    snprintf(s_next_text, sizeof(s_next_text), "%s %s", s_state.next_action, s_state.departure);
  } else {
    snprintf(s_next_text, sizeof(s_next_text), "%s%s", s_state.next_action, s_state.departure);
  }

  if (s_state.destination[0]) {
    char arrival[12] = "";
    if (s_state.arrival) {
      format_clock(arrival, sizeof(arrival), s_state.arrival);
    }
    snprintf(s_destination_text, sizeof(s_destination_text), "%s: %s  %s", _("Destination"), arrival,
             s_state.destination);
  } else {
    s_destination_text[0] = '\0';
  }

  snprintf(s_line_buffer, sizeof(s_line_buffer), "%s", s_state.line);
  split_fields(s_line_buffer, s_line_fields, 4);
}

static const char *warning_text(void) {
  if (s_state.flags & NAV_FLAG_SERVICES_CANCELLED) {
    return _("Services cancelled");
  }
  if (s_state.flags & NAV_FLAG_FUTURE_TRANSFER_CRITICAL) {
    return _("Connection at risk");
  }
  return "";
}

static int16_t place(TextLayer *layer, const char *text, int16_t y, int16_t width) {
  text_layer_set_text(layer, text);
  bool empty = !text || !text[0];
  layer_set_hidden(text_layer_get_layer(layer), empty);
  if (empty) {
    return y;
  }
  GRect frame = GRect(margin(), y, width, 2000);
  layer_set_frame(text_layer_get_layer(layer), frame);
  GSize size = text_layer_get_content_size(layer);
  frame.size.h = size.h + 6;
  layer_set_frame(text_layer_get_layer(layer), frame);
  return y + frame.size.h;
}

static void layout(void) {
  if (!s_window) {
    return;
  }
  compose_texts();
  update_countdown();

  Layer *root = window_get_root_layer(s_window);
  GRect bounds = layer_get_bounds(root);
  int16_t width = bounds.size.w - 2 * margin();
  bool critical = s_state.flags & NAV_FLAG_TIME_CRITICAL;
  bool transfer_critical = s_state.flags & NAV_FLAG_TRANSFER_CRITICAL;
  GColor accent = PBL_IF_COLOR_ELSE(GColorRed, GColorBlack);

  text_layer_set_text_color(s_layers[L_COUNTDOWN], critical ? accent : GColorBlack);
  text_layer_set_text_color(s_layers[L_POSITIONS], s_positions_changed ? accent : GColorBlack);
  text_layer_set_text_color(s_layers[L_TRANSFER], transfer_critical ? accent : GColorBlack);
  text_layer_set_text_color(s_layers[L_WARNING], accent);

  int16_t y = PBL_IF_ROUND_ELSE(is_large_display() ? 24 : 16, 0);
  y = place(s_layers[L_COUNTDOWN], s_countdown_text, y, width);
  y = place(s_layers[L_EXPLAIN], s_explain_text, y - 6, width);
  y = place(s_layers[L_ACTION], s_state.active ? s_state.action : "", y, width);
  y = place(s_layers[L_TARGET], s_state.active ? s_state.target : "", y - 4, width);

  bool has_line = s_state.active && s_line_fields[0] && s_line_fields[0][0];
  layer_set_hidden(s_line_layer, !has_line);
  if (has_line) {
    int16_t h = is_large_display() ? 30 : 24;
    layer_set_frame(s_line_layer, GRect(margin(), y, width, h));
    layer_mark_dirty(s_line_layer);
    y += h + 2;
  }

  y = place(s_layers[L_POSITIONS], s_state.active ? s_positions_text : "", y, width);
  y = place(s_layers[L_TRANSFER], s_state.active ? s_transfer_text : "", y, width);
  y = place(s_layers[L_NEXT], s_state.active ? s_next_text : "", y, width);
  y = place(s_layers[L_WARNING], s_state.active ? warning_text() : "", y, width);
  y = place(s_layers[L_DESTINATION], s_state.active ? s_destination_text : "", y, width);
  y += PBL_IF_ROUND_ELSE(40, 8);

  scroll_layer_set_content_size(s_scroll_layer, GSize(bounds.size.w, y));
}

static void select_handler(ClickRecognizerRef recognizer, void *context) {
  if (s_state.active) {
    nav_menu_window_push();
  } else {
    destination_window_push(0);
  }
}

static void click_config_provider(void *context) {
  window_single_click_subscribe(BUTTON_ID_SELECT, select_handler);
}

static TextLayer *create_text_layer(ScrollLayer *parent, const char *font_key) {
  TextLayer *layer = text_layer_create(GRect(0, 0, 10, 10));
  text_layer_set_font(layer, fonts_get_system_font(font_key));
  text_layer_set_background_color(layer, GColorClear);
  text_layer_set_overflow_mode(layer, GTextOverflowModeWordWrap);
  text_layer_set_text_alignment(layer, PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft));
  scroll_layer_add_child(parent, text_layer_get_layer(layer));
  return layer;
}

static void window_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  GRect bounds = layer_get_bounds(root);
  bool large = is_large_display();

  s_scroll_layer = scroll_layer_create(bounds);
  scroll_layer_set_callbacks(s_scroll_layer, (ScrollLayerCallbacks) {
    .click_config_provider = click_config_provider,
  });
  scroll_layer_set_click_config_onto_window(s_scroll_layer, window);
  scroll_layer_set_shadow_hidden(s_scroll_layer, true);
  layer_add_child(root, scroll_layer_get_layer(s_scroll_layer));

  ScrollLayer *content = s_scroll_layer;
  s_layers[L_COUNTDOWN] = create_text_layer(content, FONT_KEY_GOTHIC_28_BOLD);
  s_layers[L_EXPLAIN] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14);
  s_layers[L_ACTION] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14);
  s_layers[L_TARGET] = create_text_layer(content, large ? FONT_KEY_GOTHIC_28_BOLD : FONT_KEY_GOTHIC_24_BOLD);
  s_line_layer = layer_create(GRect(0, 0, 10, 10));
  layer_set_update_proc(s_line_layer, line_layer_update);
  scroll_layer_add_child(s_scroll_layer, s_line_layer);
  s_layers[L_POSITIONS] = create_text_layer(content, large ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD);
  s_layers[L_TRANSFER] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_14_BOLD);
  s_layers[L_NEXT] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14);
  s_layers[L_WARNING] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_14_BOLD);
  s_layers[L_DESTINATION] = create_text_layer(content, large ? FONT_KEY_GOTHIC_18 : FONT_KEY_GOTHIC_14);

  int16_t dot = 7;
  s_menu_dot_layer = layer_create(GRect(bounds.size.w - dot, bounds.size.h / 2 - dot, dot, 2 * dot));
  layer_set_update_proc(s_menu_dot_layer, menu_dot_update);
  layer_add_child(root, s_menu_dot_layer);

  layout();
  ticks_set_second_callback(second_tick);
  comm_request(REQUEST_NAVIGATION, 0);
}

static void window_unload(Window *window) {
  ticks_set_second_callback(NULL);
  for (int i = 0; i < L_COUNT; i++) {
    text_layer_destroy(s_layers[i]);
    s_layers[i] = NULL;
  }
  layer_destroy(s_line_layer);
  layer_destroy(s_menu_dot_layer);
  scroll_layer_destroy(s_scroll_layer);
  window_destroy(s_window);
  s_window = NULL;
}

void nav_window_push(void) {
  if (s_window) {
    if (window_stack_get_top_window() != s_window) {
      window_stack_remove(s_window, false);
    } else {
      return;
    }
  }
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);
}

static void vibrate(int level) {
  if (level == VIBRATE_ALARM) {
    VibePattern pattern = {
      .durations = s_alarm_segments,
      .num_segments = ARRAY_LENGTH(s_alarm_segments),
    };
    vibes_enqueue_custom_pattern(pattern);
  } else if (level == VIBRATE_REMINDER) {
    vibes_double_pulse();
  }
  if (level) {
    light_enable_interaction();
  }
}

void nav_handle_message(DictionaryIterator *iter) {
  static NavState state;
  bool was_active = s_state.active;
  memset(&state, 0, sizeof(state));
  state.active = tuple_int(dict_find(iter, KEY_NAV_ACTIVE)) != 0;
  if (state.active) {
    state.time = (time_t)tuple_int(dict_find(iter, KEY_NAV_TIME));
    state.arrival = (time_t)tuple_int(dict_find(iter, KEY_NAV_ARRIVAL));
    state.flags = tuple_int(dict_find(iter, KEY_NAV_FLAGS));
    tuple_copy_text(dict_find(iter, KEY_NAV_ACTION), state.action, sizeof(state.action));
    tuple_copy_text(dict_find(iter, KEY_NAV_NEXT_ACTION), state.next_action, sizeof(state.next_action));
    tuple_copy_text(dict_find(iter, KEY_NAV_EXPLAIN), state.explain, sizeof(state.explain));
    tuple_copy_text(dict_find(iter, KEY_NAV_TARGET), state.target, sizeof(state.target));
    tuple_copy_text(dict_find(iter, KEY_NAV_POSITIONS), state.positions, sizeof(state.positions));
    tuple_copy_text(dict_find(iter, KEY_NAV_LINE), state.line, sizeof(state.line));
    tuple_copy_text(dict_find(iter, KEY_NAV_TRANSFER), state.transfer, sizeof(state.transfer));
    tuple_copy_text(dict_find(iter, KEY_NAV_DEPARTURE), state.departure, sizeof(state.departure));
    tuple_copy_text(dict_find(iter, KEY_NAV_DESTINATION), state.destination, sizeof(state.destination));
  }
  s_state = state;

  int level = state.active ? tuple_int(dict_find(iter, KEY_VIBRATE)) : 0;
  vibrate(level);

  bool open = state.active && (s_open_when_active || level != 0);
  s_open_when_active = false;
  /* A navigation started from an open navigation window has to get back to its front. */
  bool started = state.active && s_starting;
  s_starting = s_starting && !state.active;
  if (!state.active && s_stopping) {
    s_stopping = false;
    nav_menu_window_remove();
    if (s_window) {
      window_stack_remove(s_window, true);
    }
    vibes_short_pulse();
  } else if (open && (!s_window || started)) {
    nav_window_push();
  } else {
    layout();
  }
  if (was_active != state.active && s_changed) {
    s_changed();
  }
}

bool nav_is_active(void) {
  return s_state.active;
}

void nav_init(bool open_when_active, NavigationChangedCallback changed) {
  s_open_when_active = open_when_active;
  s_changed = changed;
}

void nav_expect_stop(void) {
  s_stopping = true;
}

void nav_expect_start(void) {
  s_starting = true;
  s_stopping = false;
  s_open_when_active = true;
}
