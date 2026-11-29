#!/usr/bin/env bash
# Static checks, quick and with no extra installs: Python compiles, JavaScript parses, shell scripts parse, JSON and
# YAML files load, and no file has trailing spaces or a missing final newline (./scripts/format.sh fixes those).
# With --android it also runs Android lint (slow).
#
#   ./scripts/lint.sh [--android]
set -euo pipefail
cd "$(dirname "$0")/.."
failed=0
step() { printf '%-28s' "$1"; }
pass() { echo "ok"; }
flunk() { echo "FAILED"; printf '%s\n' "$1" | sed 's/^/    /'; failed=1; }

step "Python"
out=$(python3 -m py_compile server/*.py desktop/*.py 2>&1) && pass || flunk "$out"
find server desktop -name __pycache__ -type d -prune -exec rm -rf {} + 2>/dev/null || true
step "JavaScript"
if command -v node >/dev/null; then
  out=$(for f in server/*.js server/shared/*.js website/*.js; do [[ -f "$f" ]] && node --check "$f" 2>&1 | head -5; done) && [[ -z "$out" ]] && pass || flunk "$out"
else echo "skipped (node isn't installed)"; fi
step "Shell scripts"
out=$(for f in scripts/* install.sh; do [[ -f "$f" ]] && head -1 "$f" | grep -q 'bash' && bash -n "$f" 2>&1; done; true) && [[ -z "$out" ]] && pass || flunk "$out"
step "JSON and YAML"
out=$(python3 - <<'PY'
import json, pathlib, sys
bad = []
for path in [*pathlib.Path(".").glob("deploy/**/*.json"), pathlib.Path("server/manifest.webmanifest")]:
    try: json.loads(path.read_text())
    except Exception as error: bad.append("%s: %s" % (path, error))
try:
    import yaml
    for path in [*pathlib.Path(".github").rglob("*.yml"), *pathlib.Path("deploy").rglob("*.y*ml"), pathlib.Path("compose.yaml")]:
        try: yaml.safe_load(path.read_text())
        except Exception as error: bad.append("%s: %s" % (path, error))
except ImportError:
    pass
print("\n".join(bad)); sys.exit(1 if bad else 0)
PY
) && pass || flunk "$out"
step "Whitespace"
out=$(./scripts/format.sh --check 2>&1) && pass || flunk "$out"
if [[ "${1:-}" == "--android" ]]; then
  step "Android lint"
  out=$(./gradlew -q :app:lintDebug 2>&1) && pass || flunk "$(tail -20 <<<"$out")"
fi
exit $failed
