#!/bin/sh
# Runs the PC test of the mixer model (no Android needed).
set -e
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
javac -d "$OUT" src/app/mixxxo/MixerModel.java src/app/mixxxo/Library.java test/MixerModelTest.java
java -cp "$OUT" app.mixxxo.MixerModelTest
rm -rf "$OUT"
