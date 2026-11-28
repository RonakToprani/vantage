#!/bin/sh
# Renders 1920x1080 PNG previews of every mockup (home + screensaver) with headless Chrome.
# Usage: tools/render-previews.sh   (serves ./mockups on 127.0.0.1:8765 for the duration)
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
OUT="$ROOT/previews"; mkdir -p "$OUT"
python3 -m http.server 8765 --bind 127.0.0.1 --directory "$ROOT/mockups" >/dev/null 2>&1 &
SRV=$!; trap 'kill $SRV 2>/dev/null || true' EXIT; sleep 1
for f in a-aero-nocturne b-dusk-lakehouse c-panes; do
  for mode in home saver; do
    q=""; [ "$mode" = saver ] && q="?saver=1"
    "$CHROME" --headless=new --disable-gpu --hide-scrollbars --window-size=1920,1080 --force-device-scale-factor=1 \
      --virtual-time-budget=5000 --screenshot="$OUT/$f-$mode.png" "http://127.0.0.1:8765/$f.html$q" >/dev/null 2>&1
    echo "wrote previews/$f-$mode.png"
  done
done
# extra pane views for direction C
for pane in now markets home; do
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --window-size=1920,1080 --force-device-scale-factor=1 \
    --virtual-time-budget=5000 --screenshot="$OUT/c-panes-pane-$pane.png" "http://127.0.0.1:8765/c-panes.html?pane=$pane" >/dev/null 2>&1
  echo "wrote previews/c-panes-pane-$pane.png"
done
