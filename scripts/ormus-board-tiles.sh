#!/usr/bin/env bash
# Omalauncher Ormus: each workboard has a board tile (the sessions tile with three lines changed: its name, its page,
# and `only`, the workboard it shows) and a comms tile (the comms tile with the same three), on one page.
# Run from the repo root after editing 10-sessions.owl or 12-comms.owl; OrmusWidgetsTest pins the copies to them,
# so a copy edited by hand fails the gate.
#   scripts/ormus-board-tiles.sh
set -euo pipefail
dir="${1:-app/src/main/assets/ormus/widgets}"
# The page of each workboard's two tiles, in the space it belongs to (Ormus.SPACES): raven and clients in justice
# (501 is the raven tile's), ormus in perseverance (after the sessions, projects and PRs tiles), alqvimia in good.
boards=(raven:502 ormus:403 alqvimia:801 clients:503)
copy() { # <source file> <widget name> <copy prefix> <board> <page>
  sed -e "s/^widget \"$2\" {\$/widget \"$2-$4\" {/" \
      -e "s/^  page: -\{0,1\}[0-9]\{1,\}\$/  page: $5/" \
      -e "s/^  let only = \"\"\$/  let only = \"$4\"/" \
      "$dir/$1" > "$dir/$3-$4.owl"
  [ "$(diff "$dir/$1" "$dir/$3-$4.owl" | grep -c '^>')" = 3 ] || { echo "$3-$4.owl: not three lines changed" >&2; exit 1; }
}
for entry in "${boards[@]}"; do
  board="${entry%%:*}"
  page="${entry##*:}"
  copy 10-sessions.owl sessions 11-board "$board" "$page"
  copy 12-comms.owl comms 13-comms "$board" "$page"
done
echo "board tiles: ${#boards[@]} boards, $(( ${#boards[@]} * 2 )) files written in $dir"
