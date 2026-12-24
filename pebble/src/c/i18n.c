#include <pebble.h>

#include "i18n.h"

typedef struct {
  const char *language;
  const char *const *msgstrs;
} I18nLanguage;

extern const int i18n_msgid_count;
extern const char *const i18n_msgids[];
extern const int i18n_language_count;
extern const I18nLanguage i18n_languages[];

static const char *const *s_msgstrs;

void i18n_init(void) {
  const char *locale = i18n_get_system_locale();
  s_msgstrs = NULL;
  if (!locale) {
    return;
  }
  for (int i = 0; i < i18n_language_count; i++) {
    size_t length = strlen(i18n_languages[i].language);
    if (strncmp(locale, i18n_languages[i].language, length) == 0
        && (locale[length] == '\0' || locale[length] == '_')) {
      s_msgstrs = i18n_languages[i].msgstrs;
      return;
    }
  }
}

const char *i18n_translate(const char *msgid) {
  if (!s_msgstrs) {
    return msgid;
  }
  int low = 0;
  int high = i18n_msgid_count - 1;
  while (low <= high) {
    int middle = (low + high) / 2;
    int order = strcmp(msgid, i18n_msgids[middle]);
    if (order == 0) {
      const char *msgstr = s_msgstrs[middle];
      return msgstr && msgstr[0] ? msgstr : msgid;
    }
    if (order < 0) {
      high = middle - 1;
    } else {
      low = middle + 1;
    }
  }
  return msgid;
}
