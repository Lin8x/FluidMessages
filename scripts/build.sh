#!/usr/bin/env bash
# Builds FluidMessages into dist/. With no platform, builds everything this computer can.
#
#   ./scripts/build.sh [android|server|docker|linux|macos|windows|ios|ios-xcode|all]
#
#   android     debug APK (release builds are signed by ./scripts/release)
#   server      FluidMessages-Server.zip (the server and web app, for scripts/web-app or Docker)
#   docker      the container image, tagged fluidmessages-web:dev
#   linux, macos, windows   the desktop app, on that system (AppImage/.deb/.rpm/tar.gz, .dmg, .exe/.msi/.zip)
#   ios, ios-xcode          the iPhone app and its Xcode project (macOS only; CI builds them for releases)
set -euo pipefail
cd "$(dirname "$0")/.."
VERSION=$(cat server/version.txt)
mkdir -p dist
system=$(uname -s)
android() { ./gradlew -q assembleDebug && cp app/build/outputs/apk/debug/app-universal-debug.apk "dist/FluidMessages-$VERSION-debug.apk" && echo "Built dist/FluidMessages-$VERSION-debug.apk"; }
server() {
  python3 - "dist/FluidMessages-Server-$VERSION.zip" <<'PY'
import pathlib, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
    for path in sorted(pathlib.Path("server").glob("**/*")):
        if path.is_file() and "__pycache__" not in path.parts and not path.name.endswith(".pyc"):
            archive.write(path, "FluidMessages-Server/" + str(path))
    for name in ("compose.yaml", "LICENSE", "scripts/web-app", "scripts/web-app.ps1"):
        archive.write(name, "FluidMessages-Server/" + name)
print("Built", sys.argv[1])
PY
}
docker_image() { docker build -t fluidmessages-web:dev server && echo "Built the image fluidmessages-web:dev"; }
desktop() {
  local want="$1"
  case "$want:$system" in
    linux:Linux|macos:Darwin|windows:MINGW*|windows:MSYS*|windows:CYGWIN*) python3 desktop/build.py --version "$VERSION" ;;
    *) echo "build: the $want app builds on $want itself (or in GitHub Actions for releases)." >&2; return 1 ;;
  esac
}
ios() {
  [[ "$system" == Darwin ]] || { echo "build: the iPhone app builds on macOS with Xcode (or in GitHub Actions for releases)." >&2; return 1; }
  [[ -x ios/build.sh ]] || { echo "build: the iPhone app isn't in this checkout yet." >&2; return 1; }
  ios/build.sh "$1"
}
case "${1:-all}" in
  android) android ;;
  server) server ;;
  docker) docker_image ;;
  linux|macos|windows) desktop "$1" ;;
  ios) ios ipa ;;
  ios-xcode) ios xcode ;;
  all)
    server
    [[ -n "${ANDROID_HOME:-}" || -d "$HOME/Android/Sdk" ]] && { export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"; android; }
    case "$system" in Linux) desktop linux ;; Darwin) desktop macos; ios ipa || true ;; esac
    command -v docker >/dev/null && docker_image || true ;;
  *) echo "usage: build.sh [android|server|docker|linux|macos|windows|ios|ios-xcode|all]" >&2; exit 2 ;;
esac
