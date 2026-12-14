#!/bin/sh
# Extract the _() strings into po/oeffi-ng.pot and merge them into every po/*.po.
set -e
cd "$(dirname "$0")/.."
xgettext --from-code=UTF-8 --language=C --keyword=_ --add-comments=TRANSLATORS \
    --package-name="Öffi NG for Pebble" --output=po/oeffi-ng.pot src/c/*.c
for po in po/*.po; do
    msgmerge --quiet --update --backup=none "$po" po/oeffi-ng.pot
done
