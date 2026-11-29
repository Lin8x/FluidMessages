#!/usr/bin/env bash
# Runs FluidMessages Web from this checkout at http://localhost:8080 (FLUID_PORT changes it), with its data in
# build/dev-data so it never touches a real install. Web files (.js, .css, .html) are read fresh on every load:
# reload the page to see a change. Python changes restart the server by themselves.
#
#   ./scripts/dev.sh
#   FLUID_PORT=8090 ./scripts/dev.sh
set -euo pipefail
cd "$(dirname "$0")/.."
PY=python3; [[ -x .venv/bin/python ]] && PY=.venv/bin/python
export FLUID_DB="${FLUID_DB:-$PWD/build/dev-data/fluid.sqlite}" FLUID_PORT="${FLUID_PORT:-8080}" FLUID_BIND="${FLUID_BIND:-127.0.0.1}"
export FLUID_TLS_PORT="${FLUID_TLS_PORT:-0}" FLUID_MDNS_PORT="${FLUID_MDNS_PORT:-0}"
mkdir -p "$(dirname "$FLUID_DB")"
stamp() { find server -name '*.py' -newer "$1" -print -quit; }
marker=$(mktemp); trap 'rm -f "$marker"; [[ -n "${pid:-}" ]] && kill "$pid" 2>/dev/null' EXIT
echo "FluidMessages Web (development) at http://localhost:$FLUID_PORT. Ctrl+C stops it."
while true; do
  touch "$marker"
  "$PY" server/main.py & pid=$!
  while kill -0 "$pid" 2>/dev/null; do
    sleep 1
    if [[ -n "$(stamp "$marker")" ]]; then echo "Python changed: restarting."; kill "$pid"; wait "$pid" 2>/dev/null || true; break; fi
  done
  kill -0 "$pid" 2>/dev/null || [[ -n "$(stamp "$marker")" ]] || { wait "$pid" 2>/dev/null; echo "The server stopped."; exit 1; }
done
