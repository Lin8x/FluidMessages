#!/usr/bin/env bash
# Checks the tools, versions, ports, and configuration used to build and run FluidMessages, and says how to fix
# anything missing. Changes nothing.
#
#   ./scripts/doctor.sh
cd "$(dirname "$0")/.."
problems=0
ok() { printf '  ok    %s\n' "$*"; }
warn() { printf '  fix   %s\n' "$*"; problems=$((problems + 1)); }
note() { printf '  --    %s\n' "$*"; }
version_at_least() { [[ "$(printf '%s\n%s\n' "$2" "$1" | sort -V | head -1)" == "$2" ]]; }

echo "Server"
if command -v python3 >/dev/null; then
  v=$(python3 -c 'import sys; print("%d.%d" % sys.version_info[:2])')
  if version_at_least "$v" 3.10; then ok "Python $v"; else warn "Python $v is too old: install 3.10 or newer."; fi
else warn "Python 3 is missing: install Python 3.10 or newer."; fi
if command -v openssl >/dev/null; then ok "openssl (makes the certificate phones pair with)"; else warn "openssl is missing: phones can't pair over HTTPS. Install openssl."; fi
if command -v rclone >/dev/null; then ok "rclone (cloud backups)"; else note "rclone isn't installed: cloud backups are off (optional)."; fi
[[ -d .venv ]] && ok ".venv exists" || note "No .venv: run ./scripts/setup.sh for the optional XMPP, OMEMO and Matrix libraries."
for port in 8080 8484; do
  if (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null; then note "Port $port is in use (dev.sh picks it with FLUID_PORT=...)."; else ok "Port $port is free"; fi
done
grep -qx "$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" app/build.gradle)" server/version.txt \
  && ok "server/version.txt matches app/build.gradle" || warn "server/version.txt differs from app/build.gradle's versionName (scripts/release fixes it)."

echo "Android"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
if [[ -d "$SDK" ]]; then ok "Android SDK at $SDK"; else warn "No Android SDK: install Android Studio, or set ANDROID_HOME."; fi
if command -v java >/dev/null; then
  jv=$(java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
  if [[ -n "$jv" ]] && ((jv >= 17)); then ok "Java $jv"; else warn "Java ${jv:-?}: install JDK 17 or newer."; fi
else warn "Java is missing: install JDK 17 (for example Temurin)."; fi
if ./scripts/fetch-tdlib --check >/dev/null 2>&1; then ok "TDLib (Telegram) is unpacked in app/build/tdlib"
else note "TDLib isn't downloaded yet: the first build does it, or run ./scripts/fetch-tdlib (needs curl or gh, and unzip)."; fi
command -v unzip >/dev/null && ok "unzip (unpacks TDLib)" || warn "unzip is missing: the Android build can't unpack TDLib. Install unzip."
command -v adb >/dev/null || [[ -x "$SDK/platform-tools/adb" ]] && ok "adb" || note "adb isn't on PATH (only needed for ./scripts/test-emulator.sh)."

echo "Releases and packaging"
command -v gh >/dev/null && { gh auth status >/dev/null 2>&1 && ok "GitHub CLI signed in" || warn "GitHub CLI isn't signed in: gh auth login."; } || note "GitHub CLI isn't installed (only needed to release)."
[[ -f "$HOME/.config/fluidmessages/release.jks" ]] && ok "Android release key" || note "No Android release key here (only the maintainer releases)."
[[ -f minisign.pub ]] && ok "minisign.pub (releases are signed)" || note "No minisign.pub yet: run ./scripts/make-signing-key once to sign releases."
command -v docker >/dev/null && ok "Docker" || note "Docker isn't installed (only needed for ./scripts/build.sh docker)."

echo
if ((problems)); then echo "$problems thing(s) to fix, above."; exit 1; else echo "Everything needed is in place."; fi
