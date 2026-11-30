#!/usr/bin/env bash
# Checks that a long press on home selects the tile under the finger after a visit to another space, and that a visit
# to another space ends edit mode.
# Home makes a new pager per space; a gesture that kept the first one looked the press up on the wrong page, so a
# tile had no edit bar and could not be removed until the launcher was started again.
#
# usage: press-after-space.sh emulator-NNNN
# Needs a rooted emulator (adb root) of 1080x2400 at 420 dpi with the launcher installed, its first run done and
# gestures.swipe-up at "spaces". It REPLACES that launcher's widgets and home layout with three test tiles, so it
# refuses anything but an emulator: use one that nobody else works on.
# Exit: 0 PASS, 1 FAIL (the fault is there), 2 refused, 3 SETUP (a step did not get where it must, so nothing is proven).
set -euo pipefail
IFS=$'\n\t'

serial="${1:?usage: press-after-space.sh emulator-NNNN}"
[[ "$serial" == emulator-* ]] || { echo "refused: $serial is not an emulator"; exit 2; }
pkg=dev.omalauncher.ormus
files="/data/data/$pkg/files"
dump=/sdcard/press-after-space.xml
tmp="$(mktemp -d)"

sh_() { adb -s "$serial" shell "$@"; }
setup() { echo "SETUP: $1"; exit 3; }

[[ "$(sh_ getprop ro.kernel.qemu | tr -d '\r')" == 1 || "$(sh_ getprop ro.boot.qemu | tr -d '\r')" == 1 ]] || { echo "refused: $serial is not an emulator"; exit 2; }
trap 'rm -rf "${tmp:?}"; sh_ rm -f "$dump" > /dev/null 2>&1 || true' EXIT

# Two tile pages in now, each with a tile in the same place, and one page in raven. Each tile shows a text of its own.
tile() { printf 'widget "%s" {\n  size: 5x4\n  Text { text: "%s" }\n}\n' "$1" "$2" > "$tmp/$1.owl"; }
tile press-one "press page one"
tile press-two "press page two"
tile press-raven "press page raven"
cat > "$tmp/layout.toml" <<'TOML'
version = 1
columns = 5

[[page]]
space = "now"
tiles = [
  { widget = "press-one.owl", x = 0, y = 0, w = 5, h = 4 },
]

[[page]]
space = "now"
tiles = [
  { widget = "press-two.owl", x = 0, y = 0, w = 5, h = 4 },
]

[[page]]
space = "raven"
tiles = [
  { widget = "press-raven.owl", x = 0, y = 0, w = 5, h = 4 },
]
TOML

start() {
  sh_ am force-stop "$pkg" || setup "cannot stop the launcher"
  # Only the test's tiles: a widget left out of layout.toml goes to a page of its own.
  sh_ "rm -rf $files/widgets/*.owl $files/widgets/.removed $files/home/*" || setup "cannot clear the widgets (adb root?)"
  local name
  for name in press-one press-two press-raven; do
    adb -s "$serial" push "$tmp/$name.owl" "$files/widgets/$name.owl" > /dev/null 2>&1 || setup "cannot push $name.owl"
  done
  adb -s "$serial" push "$tmp/layout.toml" "$files/home/layout.toml" > /dev/null 2>&1 || setup "cannot push layout.toml"
  sh_ "chown -R \$(stat -c %u:%g $files) $files/home $files/widgets && chcon -R \$(ls -dZ $files | cut -d' ' -f1) $files/home $files/widgets" > /dev/null 2>&1 || setup "cannot give the files to the launcher"
  sh_ am start -W -n "$pkg/dev.omalauncher.MainActivity" > /dev/null || setup "cannot start the launcher"
  sleep 5
  shows "press page one"
}

# The texts on screen, one a line, in $screen.
screen=""
look() {
  sh_ "rm -f $dump; uiautomator dump $dump" > /dev/null 2>&1 || setup "uiautomator cannot read the screen"
  screen="$(sh_ cat "$dump" | tr '>' '\n' | sed -n 's/.* text="\([^"]*\)".*/\1/p')" || setup "no screen dump"
}

# The page that must be on screen now, and the only test page there.
shows() {
  look
  local seen
  seen="$(grep '^press page ' <<< "$screen" || true)"
  [[ "$seen" == "$1" ]] || setup "\"$1\" must be on screen, not \"$seen\""
}

swipe() { sh_ input swipe "$1" "$2" "$3" "$4" 180 || setup "a swipe did not go"; sleep 2; }
next_page() { swipe 900 1980 150 1980; }
next_space() { swipe 500 1980 500 900; }
last_space() { swipe 500 900 500 1980; }

# Long-presses the tile on screen; the number of "remove" buttons is in $bars.
bars=0
press() {
  sh_ input swipe 500 494 500 494 900 || setup "the long press did not go"
  sleep 2
  look
  bars="$(grep -cx remove <<< "$screen" || true)"
}

start
next_page
shows "press page two"
press
before="$bars"
[[ "$before" == 1 ]] || setup "the press shows no bar even without a space change"

start
next_space
shows "press page raven"
last_space
shows "press page one"
next_page
shows "press page two"
press
after="$bars"
echo "edit bar without a space change: $before, after now > raven > now: $after"
[[ "$after" == 1 ]] || { echo "FAIL: the press after a space change selects no tile on the page shown"; exit 1; }

# In edit mode a swipe on the page is the editor's, so the spaces turn by a swipe up on the bar. There are seven, and
# after the last one now comes round again.
start
press
[[ "$bars" == 1 ]] || setup "the press on page one shows no bar"
swipe 500 2250 500 1500
shows "press page raven"
for _ in 1 2 3 4 5 6; do swipe 500 2250 500 1500; done
shows "press page one"
kept="$(grep -cx remove <<< "$screen" || true)"
echo "edit bar after a trip through every space: $kept"
[[ "$kept" == 0 ]] || { echo "FAIL: a visit to another space leaves the tile selected"; exit 1; }
echo PASS
