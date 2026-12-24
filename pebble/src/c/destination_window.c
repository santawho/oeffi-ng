#include "destination_window.h"
#include "comm.h"
#include "nav_window.h"
#include "protocol.h"
#include "util.h"

#if defined(PBL_MICROPHONE)

#define MAX_DESTINATIONS 24

enum {
  F_ID,
  F_NAME,
  F_PLACE,
  FIELD_COUNT,
};

typedef enum {
  STATE_DICTATING,
  STATE_SEARCHING,
  STATE_LIST,
  STATE_STARTING,
  STATE_FAILED,
} State;

typedef struct {
  char *fields[FIELD_COUNT];
} Destination;

static Window *s_window;
static MenuLayer *s_menu_layer;
static TextLayer *s_status_layer;
static State s_state;
typedef struct {
  char status[200];
  char items[ITEMS_CAPACITY + 1];
  Destination destinations[MAX_DESTINATIONS];
} Buffers;

/* Heap allocated while the window is open. */
static Buffers *s_buffers;
static int s_count;
static bool s_retry_dictation;
static int32_t s_origin_id;

static DictationSession *s_dictation;

static void start(void);

static void status_select(ClickRecognizerRef recognizer, void *context) {
  if (s_state == STATE_FAILED && s_retry_dictation) {
    start();
  }
}

static void status_click_config(void *context) {
  window_single_click_subscribe(BUTTON_ID_SELECT, status_select);
}

static void show_status(State state, const char *text) {
  s_state = state;
  snprintf(s_buffers->status, sizeof(s_buffers->status), "%s", text);
  text_layer_set_text(s_status_layer, s_buffers->status);
  layer_set_hidden(text_layer_get_layer(s_status_layer), false);
  layer_set_hidden(menu_layer_get_layer(s_menu_layer), true);
  window_set_click_config_provider(s_window, status_click_config);
}

static void show_list(void) {
  s_state = STATE_LIST;
  layer_set_hidden(text_layer_get_layer(s_status_layer), true);
  layer_set_hidden(menu_layer_get_layer(s_menu_layer), false);
  menu_layer_reload_data(s_menu_layer);
  menu_layer_set_click_config_onto_window(s_menu_layer, s_window);
}

static void dictation_callback(DictationSession *session, DictationSessionStatus status,
                               char *transcription, void *context) {
  if (status == DictationSessionStatusSuccess && transcription && transcription[0]) {
    char text[200];
    snprintf(text, sizeof(text), "%s\n\"%s\"", _("Searching..."), transcription);
    show_status(STATE_SEARCHING, text);
    comm_request_destinations(transcription);
  } else if (status == DictationSessionStatusFailureTranscriptionRejected) {
    window_stack_remove(s_window, true);
  } else {
    s_retry_dictation = true;
    show_status(STATE_FAILED, _("Sorry, I did not catch that. Press select to try again."));
  }
}

static void start(void) {
  s_retry_dictation = false;
  show_status(STATE_DICTATING, _("Navigate to"));
  dictation_session_start(s_dictation);
}

static void reply_handler(int reply, DictionaryIterator *iter, const char *error) {
  if ((reply == REPLY_DESTINATIONS) && iter) {
    tuple_copy_text(dict_find(iter, KEY_ITEMS), s_buffers->items, sizeof(s_buffers->items));
    char *records[MAX_DESTINATIONS];
    s_count = split_records(s_buffers->items, records, MAX_DESTINATIONS);
    for (int i = 0; i < s_count; i++) {
      split_fields(records[i], s_buffers->destinations[i].fields, FIELD_COUNT);
    }
    show_list();
  } else if (reply == REPLY_NAVIGATION_STARTING) {
    show_status(STATE_STARTING, _("Starting navigation..."));
  } else if (reply == REPLY_ERROR) {
    char message[160];
    if (iter) {
      tuple_copy_text(dict_find(iter, KEY_TITLE), message, sizeof(message));
    } else {
      snprintf(message, sizeof(message), "%s", error ? error : "");
    }
    s_retry_dictation = true;
    show_status(STATE_FAILED, message);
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
  const Destination *destination = &s_buffers->destinations[index->row];
  menu_cell_basic_draw(ctx, cell_layer, destination->fields[F_NAME],
                       destination->fields[F_PLACE][0] ? destination->fields[F_PLACE] : NULL, NULL);
}

static void select_click(MenuLayer *menu_layer, MenuIndex *index, void *context) {
  if (index->row >= s_count) {
    return;
  }
  int32_t id = atoi(s_buffers->destinations[index->row].fields[F_ID]);
  show_status(STATE_STARTING, _("Starting navigation..."));
  nav_expect_start();
  comm_request_navigate(id, s_origin_id);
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
  if (s_state == STATE_STARTING) {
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
  });
  menu_layer_set_highlight_colors(s_menu_layer, PBL_IF_COLOR_ELSE(GColorMayGreen, GColorBlack), GColorWhite);
  layer_add_child(root, menu_layer_get_layer(s_menu_layer));

  int16_t margin = PBL_IF_ROUND_ELSE(24, 8);
  s_status_layer = text_layer_create(GRect(margin, bounds.size.h / 2 - 50, bounds.size.w - 2 * margin, 110));
  text_layer_set_font(s_status_layer, fonts_get_system_font(is_large_display() ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_18_BOLD));
  text_layer_set_text_alignment(s_status_layer, GTextAlignmentCenter);
  text_layer_set_background_color(s_status_layer, GColorClear);
  layer_add_child(root, text_layer_get_layer(s_status_layer));

  comm_set_reply_handler(reply_handler);
  start();
}

static void window_unload(Window *window) {
  comm_clear_reply_handler(reply_handler);
  text_layer_destroy(s_status_layer);
  menu_layer_destroy(s_menu_layer);
  dictation_session_destroy(s_dictation);
  s_dictation = NULL;
  window_destroy(s_window);
  s_window = NULL;
  free(s_buffers);
  s_buffers = NULL;
}

static void unused_dictation_callback(DictationSession *session, DictationSessionStatus status,
                                      char *transcription, void *context) {
}

bool destination_window_available(void) {
  static bool checked;
  static bool available;
  if (!checked) {
    checked = true;
    DictationSession *session = dictation_session_create(0, unused_dictation_callback, NULL);
    if (session) {
      dictation_session_destroy(session);
      available = true;
    }
  }
  return available;
}

void destination_window_push(int32_t origin_id) {
  if (s_window) {
    return;
  }
  s_origin_id = origin_id;
  s_count = 0;
  s_buffers = malloc(sizeof(Buffers));
  if (!s_buffers) {
    return;
  }
  s_dictation = dictation_session_create(0, dictation_callback, NULL);
  if (!s_dictation) {
    free(s_buffers);
    s_buffers = NULL;
    return;
  }
  dictation_session_enable_confirmation(s_dictation, true);
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers) {
    .load = window_load,
    .appear = window_appear,
    .disappear = window_disappear,
    .unload = window_unload,
  });
  window_stack_push(s_window, true);
}

#endif
