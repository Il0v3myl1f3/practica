#!/usr/bin/env bash
# Linii de cod si marimea bundle-ului pentru frontend.
# Folosire (din radacina repo-ului): bash docs/benchmark/front.sh <eticheta>
# Iesire: docs/benchmark/<eticheta>-front.md
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$ROOT/frontend/src"
OUT="$ROOT/docs/benchmark/${1:?eticheta lipseste}-front.md"

row() { # $1 = nume, restul = fisiere
  local name=$1; shift
  printf '| %s | %d | %d | %d |\n' "$name" "$#" "$(cat "$@" | wc -l)" "$(cat "$@" | grep -cv '^[[:space:]]*$' || true)"
}

(cd "$ROOT/frontend" && npx --no-install ng build >/dev/null)
DIST="$ROOT/frontend/dist/notificari-mud-web/browser"
initial=$(grep -oE '(src|href)="[^"]*\.(js|css)"' "$DIST/index.html" | sed 's/.*="//;s/"$//' | sort -u)
kb() { awk '{s+=$1} END {printf "%.1f", s/1024}'; }

{
  echo "| Folder | Fisiere | Linii | Linii nevide |"
  echo "|---|---:|---:|---:|"
  for d in core pages shared; do
    mapfile -t f < <(find "$APP/app/$d" -name '*.ts' | sort)
    row "app/$d" "${f[@]}"
  done
  mapfile -t f < <(find "$APP" -maxdepth 2 \( -name '*.ts' -o -name '*.scss' -o -name '*.html' \) ! -path '*/core/*' ! -path '*/pages/*' ! -path '*/shared/*' | sort)
  row "rest (app.*, main, styles, index)" "${f[@]}"
  mapfile -t f < <(find "$APP" \( -name '*.ts' -o -name '*.scss' -o -name '*.html' \) | sort)
  row "**total**" "${f[@]}"
  echo
  echo "| Bundle (build de productie) | kB |"
  echo "|---|---:|"
  echo "| initial (JS + CSS incarcate la pornire) | $(for x in $initial; do stat -c %s "$DIST/$x"; done | kb) |"
  echo "| toate fisierele JS + CSS | $(stat -c %s "$DIST"/*.js "$DIST"/*.css | kb) |"
} > "$OUT"
cat "$OUT"
