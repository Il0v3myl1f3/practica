#!/usr/bin/env bash
# Numara liniile de cod Java din backend, pe total si pe pachete de prim nivel.
# Folosire (din radacina repo-ului sau din backend/): bash docs/benchmark/loc.sh <eticheta>
# Iesire: docs/benchmark/<eticheta>-loc.md
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SRC="$ROOT/backend/src/main/java/md/mud/notificari"
OUT="$ROOT/docs/benchmark/${1:?eticheta lipseste}-loc.md"

row() { # $1 = nume, restul = fisiere
  local name=$1; shift
  if [ $# -eq 0 ]; then printf '| %s | 0 | 0 | 0 |\n' "$name"; return; fi
  local total nonblank
  total=$(cat "$@" | wc -l)
  nonblank=$(cat "$@" | grep -cv '^[[:space:]]*$' || true)
  printf '| %s | %d | %d | %d |\n' "$name" "$#" "$total" "$nonblank"
}

{
  echo "| Pachet | Fisiere | Linii | Linii nevide |"
  echo "|---|---:|---:|---:|"
  for pkg in config domain errors repository security service web; do
    mapfile -t files < <(find "$SRC/$pkg" -name '*.java' 2>/dev/null | sort)
    row "$pkg" "${files[@]}"
  done
  mapfile -t rest < <(find "$SRC" -maxdepth 1 -name '*.java' | sort; find "$SRC" -mindepth 1 -maxdepth 1 -type d \
    ! -name config ! -name domain ! -name errors ! -name repository ! -name security ! -name service ! -name web \
    -exec find {} -name '*.java' \; | sort)
  row "rest" "${rest[@]}"
  mapfile -t all < <(find "$SRC" -name '*.java' | sort)
  row "**total**" "${all[@]}"
} > "$OUT"

cat "$OUT"
