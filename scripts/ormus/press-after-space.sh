#!/usr/bin/env bash
# Checks that a long press on home selects the tile under the finger after a visit to another space.
# Home makes a new pager per space; a gesture that kept the first one looked the press up on the wrong page, so a
# tile had no edit bar and could not be removed until the launcher was started again.
#
# usage: press-after-space.sh emulator-NNNN
# Needs a rooted emulator (adb root) of 1080x2400 at 420 dpi with the launcher installed and its first run done.
# It REPLACES that launcher's widgets and home layout with three test tiles, so it refuses anything but an emulator.
set -euo pipefail
IFS=$'\n\t'

serial="${1:?usage: press-after-space.sh emulator-NNNN}"
[[ "$serial" == emulator-* ]] || { echo "refused: $serial is not an emulator"; exit 2; }
pkg=dev.omalauncher.ormus
files="/data/data/$pkg/files"
widgets="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../app/src/main/assets/ormus/widgets" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "${tmp:?}"' EXIT

sh_() { adb -s "$serial" shell "$@"; }
swipe() { sh_ "input swipe $1 $2 $3 $4 $5"; sleep 2; }

[[ "$(sh_ getprop ro.kernel.qemu | tr -d '\r')" == 1 || "$(sh_ getprop ro.boot.qemu | tr -d '\r')" == 1 ]] || { echo "refused: $serial is not an emulator"; exit 2; }

# Two tile pages in now, each with a tile in the same place, and one page in raven.
cat > "$tmp/layout.toml" <<'TOML'
version = 1
columns = 5

[[page]]
space = "now"
tiles = [
  { widget = "12-comms.owl", x = 0, y = 0, w = 5, h = 4 },
]

[[page]]
space = "now"
tiles = [
  { widget = "31-needs.owl", x = 0, y = 0, w = 5, h = 4 },
]

[[page]]
space = "raven"
tiles = [
  { widget = "11-board-raven.owl", x = 0, y = 0, w = 5, h = 6 },
]
TOML

start() {
  sh_ am force-stop "$pkg"
  # Only the test's tiles: a widget left out of layout.toml goes to a page of its own. The cells saved before go too.
  sh_ "rm -rf $files/widgets/*.owl $files/widgets/.removed $files/home/* $files/style/layout.json"
  local name
  for name in 12-comms.owl 31-needs.owl 11-board-raven.owl; do
    adb -s "$serial" push "$widgets/$name" "$files/widgets/$name" > /dev/null 2>&1
  done
  adb -s "$serial" push "$tmp/layout.toml" "$files/home/layout.toml" > /dev/null 2>&1
  sh_ "chown -R \$(stat -c %u:%g $files) $files/home $files/widgets; chcon -R \$(ls -dZ $files | cut -d' ' -f1) $files/home $files/widgets" > /dev/null 2>&1
  sh_ am start -W -n "$pkg/dev.omalauncher.MainActivity" > /dev/null
  sleep 5
}

# Long-presses the second now page's tile; prints how many "remove" buttons the screen then has.
press() {
  swipe 900 1980 150 1980 180
  sh_ input swipe 500 494 500 494 900
  sleep 2
  sh_ "rm -f /sdcard/press.xml; uiautomator dump /sdcard/press.xml" > /dev/null 2>&1
  sh_ cat /sdcard/press.xml | { grep -o 'text="remove"' || true; } | wc -l
}

start
before="$(press)"
start
swipe 500 1980 500 900 180 # up to the next space
swipe 500 900 500 1980 180 # and back to now
after="$(press)"

echo "edit bar without a space change: $before, after now > raven > now: $after"
[[ "$before" == 1 ]] || { echo "SETUP: the press shows no bar even without a space change"; exit 3; }
[[ "$after" == 1 ]] || { echo "FAIL: the press after a space change selects no tile on the page shown"; exit 1; }
echo PASS
