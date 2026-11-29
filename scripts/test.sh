#!/usr/bin/env bash
# Runs the tests: the Android unit tests (JVM, no emulator), then scripts/test-local, which starts real FluidMessages
# Web servers and checks the web app, sign-in, sync and conflict merging, pairing, backups, updates, packaging
# metadata, and the APK. Emulator UI checks are separate: ./scripts/test-emulator.sh --headless.
#
#   ./scripts/test.sh             everything
#   ./scripts/test.sh --server    skip Android (no SDK needed)
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -z "${ANDROID_HOME:-}" && -d "$HOME/Android/Sdk" ]]; then export ANDROID_HOME="$HOME/Android/Sdk"; fi
if [[ "${1:-}" != "--server" && -n "${ANDROID_HOME:-}" ]]; then
  echo "Android unit tests"
  ./gradlew -q :app:testDebugUnitTest
  ./scripts/test-local --build
else
  ./scripts/test-local
fi
