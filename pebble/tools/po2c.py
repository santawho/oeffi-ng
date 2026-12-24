"""Compile gettext .po files into the C lookup tables used by src/c/i18n.c."""

import ast
import os
import sys


def parse_po(path):
    entries = {}
    msgid = msgstr = None
    current = None
    fuzzy = False

    def flush():
        if msgid and msgstr is not None and not fuzzy:
            entries[msgid] = msgstr

    with open(path, encoding='utf-8') as po:
        for raw in po:
            line = raw.strip()
            if not line:
                continue
            if line.startswith('#,'):
                flush()
                msgid = msgstr = current = None
                fuzzy = 'fuzzy' in line
                continue
            if line.startswith('#'):
                continue
            if line.startswith('msgctxt'):
                continue
            if line.startswith('msgid '):
                if current == 'msgstr':
                    flush()
                    fuzzy = False
                msgid = ast.literal_eval(line[6:])
                msgstr = None
                current = 'msgid'
            elif line.startswith('msgstr '):
                msgstr = ast.literal_eval(line[7:])
                current = 'msgstr'
            elif line.startswith('"'):
                text = ast.literal_eval(line)
                if current == 'msgid':
                    msgid += text
                elif current == 'msgstr':
                    msgstr += text
    flush()
    return entries


def c_string(text):
    out = ['"']
    for byte in text.encode('utf-8'):
        char = chr(byte)
        if char in '"\\':
            out.append('\\' + char)
        elif char == '\n':
            out.append('\\n')
        elif 32 <= byte < 127:
            out.append(char)
        else:
            out.append('\\%03o' % byte)
    out.append('"')
    return ''.join(out)


def generate(po_paths):
    languages = {os.path.splitext(os.path.basename(p))[0]: parse_po(p) for p in sorted(po_paths)}
    msgids = sorted({m for entries in languages.values() for m in entries}, key=lambda m: m.encode('utf-8'))
    lines = ['#include <pebble.h>', '', '/* Generated from the po files by tools/po2c.py. Do not edit. */', '',
             'typedef struct {', '  const char *language;', '  const char *const *msgstrs;', '} I18nLanguage;', '',
             'const int i18n_msgid_count = %d;' % len(msgids), '',
             'const char *const i18n_msgids[] = {']
    lines += ['  %s,' % c_string(m) for m in msgids] or ['  ""']
    lines += ['};', '']
    for language, entries in languages.items():
        lines.append('static const char *const s_msgstrs_%s[] = {' % language)
        lines += ['  %s,' % c_string(entries.get(m, '')) for m in msgids] or ['  ""']
        lines += ['};', '']
    lines.append('const int i18n_language_count = %d;' % len(languages))
    lines.append('')
    lines.append('const I18nLanguage i18n_languages[] = {')
    lines += ['  { %s, s_msgstrs_%s },' % (c_string(language), language) for language in languages] or ['  { "", NULL }']
    lines += ['};', '']
    return '\n'.join(lines)


if __name__ == '__main__':
    sys.stdout.write(generate(sys.argv[1:]))
