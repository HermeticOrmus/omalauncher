#!/usr/bin/env bash
# Omalauncher Ormus: a source with a tile of its own (Ormus, 2026-12-05: "Omi actions should be in a separate widget to
# the main wait on you widget"). That tile is the decisions tile with four lines changed: its name, its page (the
# page of the chats and Today, where it goes under Today), its size, and `only`, the one source it shows. The
# decisions tile leaves that source out (`apart` in 32-decisions.owl).
# Run from the repo root after editing 32-decisions.owl; OrmusWidgetsTest pins the copy to it, so a copy edited by
# hand fails the gate.
#   scripts/ormus-decisions-tiles.sh
set -euo pipefail
dir="${1:-app/src/main/assets/ormus/widgets}"
tiles=(omi:OMI:2:6x3)
for entry in "${tiles[@]}"; do
  IFS=: read -r name src page size <<< "$entry"
  out="$dir/33-decisions-$name.owl"
  sed -e "s/^widget \"decisions\" {\$/widget \"decisions-$name\" {/" \
      -e "s/^  page: 1\$/  page: $page/" \
      -e "s/^  size: 6x9\$/  size: $size/" \
      -e "s/^  let only = \"\"\$/  let only = \"$src\"/" \
      "$dir/32-decisions.owl" > "$out"
  [ "$(diff "$dir/32-decisions.owl" "$out" | grep -c '^>')" = 4 ] || { echo "$out: not four lines changed" >&2; exit 1; }
done
echo "decisions tiles: ${#tiles[@]} written in $dir"
