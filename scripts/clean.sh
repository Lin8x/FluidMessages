#!/usr/bin/env bash
# Removes build output and caches: build/, dist/, Gradle's build folders, and Python caches. Keeps .venv, your
# signing keys, and build/dev-data (./scripts/dev.sh's data) unless you pass --all.
#
#   ./scripts/clean.sh [--all]
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q clean 2>/dev/null || rm -rf app/build
if [[ "${1:-}" == "--all" ]]; then rm -rf build .venv; else find build -mindepth 1 -maxdepth 1 ! -name dev-data -exec rm -rf {} + 2>/dev/null || true; fi
rm -rf dist
find . -name __pycache__ -type d -prune -not -path './.git/*' -exec rm -rf {} +
echo "Clean."
