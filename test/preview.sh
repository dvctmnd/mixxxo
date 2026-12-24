#!/bin/sh
# Draws the layout of every page to PNG files in the given directory.
set -e
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
javac -d "$OUT" src/app/mixxxo/MixerModel.java src/app/mixxxo/Library.java test/Preview.java
java -Djava.awt.headless=true -cp "$OUT" app.mixxxo.Preview "${1:-.}"
rm -rf "$OUT"
