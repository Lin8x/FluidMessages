#!/usr/bin/env bash
# Sets up a development environment: checks the tools, installs the server's optional Python libraries into a
# local virtual environment (.venv), and fetches the Android build's dependencies. Safe to run again.
#
#   ./scripts/setup.sh            everything
#   ./scripts/setup.sh --server   only the server (no Android SDK needed)
set -euo pipefail
cd "$(dirname "$0")/.."
SERVER_ONLY=0; [[ "${1:-}" == "--server" ]] && SERVER_ONLY=1
need() { command -v "$1" >/dev/null || { echo "setup: $1 is needed. $2" >&2; exit 1; }; }
need python3 "Install Python 3.10 or newer."
need git "Install git."
python3 - <<'PY' || exit 1
import sys
if sys.version_info < (3, 10):
    sys.exit("setup: Python 3.10 or newer is needed (this is %d.%d)." % sys.version_info[:2])
PY
if [[ ! -d .venv ]]; then python3 -m venv .venv; fi
# The same optional libraries the Docker image and desktop apps include: XMPP, OMEMO encryption, Matrix, and Telegram.
.venv/bin/pip install -q --upgrade pip
.venv/bin/pip install -q "slixmpp==1.17.0" "aiohttp>=3.10" "cryptography>=44" "omemo==2.1.0" "doubleratchet==1.3.0" "x3dh==1.3.0" "xeddsa==1.2.0" \
  "matrix-nio[e2e]==0.26.0" "telethon==1.46.0" || echo "setup: some optional libraries didn't install; their features are skipped in tests." >&2
echo "Server: ready. Start it with ./scripts/dev.sh"
if ((SERVER_ONLY)); then exit 0; fi
if [[ -z "${ANDROID_HOME:-}" && -d "$HOME/Android/Sdk" ]]; then export ANDROID_HOME="$HOME/Android/Sdk"; fi
if [[ -z "${ANDROID_HOME:-}" ]]; then
  echo "Android: set ANDROID_HOME to your Android SDK (Android Studio installs it in ~/Android/Sdk), then run this again." >&2
  exit 0
fi
need java "Install a JDK 17 (for example Temurin)."
# TDLib for the phone's own Telegram connection: downloaded once (about 50 MB), checked against app/tdlib.properties.
./scripts/fetch-tdlib
./gradlew -q :app:dependencies >/dev/null && echo "Android: dependencies and TDLib downloaded. Build with ./scripts/build.sh android"
