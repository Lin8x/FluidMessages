#!/usr/bin/env bash
# Fixes the formatting rules every file follows: no trailing spaces and one final newline. The code's own style is
# kept by hand (see CONTRIBUTING.md), so this never reflows code.
#
#   ./scripts/format.sh           fix them
#   ./scripts/format.sh --check   only list files that need it (exit 1 if any)
set -euo pipefail
cd "$(dirname "$0")/.."
CHECK=0; [[ "${1:-}" == "--check" ]] && CHECK=1
python3 - "$CHECK" <<'PY'
import subprocess, sys
check = sys.argv[1] == "1"
files = subprocess.run(["git", "ls-files", "-z", "--", "*.py", "*.js", "*.css", "*.html", "*.kt", "*.java", "*.md", "*.sh",
                        "*.yml", "*.yaml", "*.json", "*.xml", "*.gradle", "*.txt"], capture_output=True).stdout.split(b"\0")
needs = []
for name in filter(None, files):
    path = name.decode()
    # Code copied from Android (com/android/...) and test vectors stay byte for byte as they came.
    if path.startswith(("app/src/main/java/com/android/", "app/src/test/resources/")):
        continue
    try:
        data = open(path, "rb").read()
    except OSError:
        continue
    if not data or b"\0" in data:
        continue
    lines = data.split(b"\n")
    fixed = b"\n".join(line.rstrip(b" \t") for line in lines).rstrip(b"\n") + b"\n"
    if fixed != data:
        needs.append(path)
        if not check:
            open(path, "wb").write(fixed)
if needs:
    print(("Needs formatting: " if check else "Formatted: ") + ", ".join(needs))
sys.exit(1 if check and needs else 0)
PY
