#pragma once

/* Translations come from po/<language>.po, compiled into translations.c by the wscript at build time. */

void i18n_init(void);
const char *i18n_translate(const char *msgid);

#define _(msgid) i18n_translate(msgid)
