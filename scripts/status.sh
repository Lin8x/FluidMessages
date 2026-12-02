#!/usr/bin/env bash
# Shows where FluidMessages stands, without changing anything: the version on this computer, on main on GitHub, in the
# latest release, and what's waiting to be released. scripts/release runs it at the end.
#
#   ./scripts/status.sh              fetch from GitHub, then show the overview
#   ./scripts/status.sh --no-fetch   don't fetch (works offline, from what git already knows)
#   ./scripts/status.sh --json       the same, as JSON
#
# The version is versionName in app/build.gradle. Releases, drafts, pull requests and GitHub Actions runs come from the
# GitHub CLI (gh) when it's signed in, otherwise from the public GitHub API (drafts are only visible with gh).
set -euo pipefail
cd "$(dirname "$0")/.."
for arg in "$@"; do
  case "$arg" in
    --json|--no-fetch) ;;
    -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
    *) echo "Unknown option: $arg" >&2; exit 2 ;;
  esac
done
EXPECTED=$(. scripts/release-assets; declare -f expected_assets)
FM_EXPECTED_FN="$EXPECTED" exec python3 - "$@" <<'PY'
import json, os, re, shutil, subprocess, sys, urllib.request

ARGS = set(sys.argv[1:])
AS_JSON = "--json" in ARGS
FETCH = "--no-fetch" not in ARGS
GRADLE = "app/build.gradle"
RELEASE_WORKFLOWS = ["android.yml", "desktop.yml", "sign-release.yml", "docker.yml", "flatpak.yml"]
SIGNATURES = ["SHA256SUMS.txt", "SHA256SUMS.txt.asc", "SHA256SUMS.txt.minisig", "FluidMessages-SBOM.spdx.json"]


def sh(*cmd, check=False):
    try:
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
    except (OSError, subprocess.TimeoutExpired):
        return None
    if out.returncode != 0:
        return None
    return out.stdout.strip()


def version_of(text):
    m = re.search(r"versionName '([0-9.]+)'", text or "")
    return m.group(1) if m else None


def vtuple(v):
    return tuple(int(x) for x in re.findall(r"\d+", v or "0"))[:3]


notes = []

# ── Local ───────────────────────────────────────────────────────────────────────────────────────────────────────────
remote = sh("git", "remote", "get-url", "origin") or ""
m = re.search(r"github\.com[:/]([^/]+)/([^/]+?)(?:\.git)?$", remote)
owner, repo = (m.group(1), m.group(2)) if m else ("Lin8x", "FluidMessages")

fetched = None
if FETCH:
    fetched = sh("git", "fetch", "--quiet", "--tags", "origin") is not None
    if not fetched:
        notes.append("Couldn't fetch from GitHub, so main and tags are as of the last fetch.")

branch = sh("git", "rev-parse", "--abbrev-ref", "HEAD")
local = {
    "branch": branch,
    "version": version_of(open(GRADLE).read()),
    "latest_tag": sh("git", "describe", "--tags", "--abbrev=0"),
    "commit": sh("git", "log", "-1", "--format=%h %s"),
    "uncommitted_files": len([l for l in (sh("git", "status", "--porcelain") or "").splitlines() if l.strip()]),
}
counts = sh("git", "rev-list", "--left-right", "--count", "HEAD...origin/main")
if counts:
    ahead, behind = (int(x) for x in counts.split())
    local["ahead_of_main"], local["behind_main"] = ahead, behind
upstream = sh("git", "rev-parse", "--abbrev-ref", "@{upstream}")
if upstream:
    up = sh("git", "rev-list", "--left-right", "--count", "HEAD...@{upstream}")
    if up:
        a, b = (int(x) for x in up.split())
        local["upstream"] = {"name": upstream, "unpushed": a, "unpulled": b}

# ── main on GitHub ──────────────────────────────────────────────────────────────────────────────────────────────────
main = {
    "version": version_of(sh("git", "show", f"origin/main:{GRADLE}")),
    "commit": sh("git", "log", "-1", "--format=%h %s (%cr)", "origin/main"),
}

# ── GitHub: releases, pull requests, Actions ────────────────────────────────────────────────────────────────────────
use_gh = bool(shutil.which("gh")) and sh("gh", "auth", "status") is not None
source = "gh" if use_gh else "public API"
github_ok = True


def api(path):
    global github_ok
    if use_gh:
        out = sh("gh", "api", path)
        if out is not None:
            return json.loads(out)
    try:
        req = urllib.request.Request(f"https://api.github.com/{path}",
                                     headers={"Accept": "application/vnd.github+json", "User-Agent": "status.sh"})
        with urllib.request.urlopen(req, timeout=20) as r:
            return json.load(r)
    except Exception:
        github_ok = False
        return None


releases = api(f"repos/{owner}/{repo}/releases?per_page=30") or []
published = [r for r in releases if not r.get("draft")]
stable = next((r for r in published if not r.get("prerelease")), None)
pre = next((r for r in published if r.get("prerelease")), None)
if pre and stable and (pre.get("published_at") or "") <= (stable.get("published_at") or ""):
    pre = None

expected_fn = os.environ.get("FM_EXPECTED_FN", "")


def release_info(r):
    if not r:
        return None
    version = r["tag_name"].lstrip("v")
    have = {a["name"] for a in r.get("assets", [])}
    names = sh("bash", "-c", expected_fn + '\nexpected_assets "$1"', "_", version)
    expected = names.splitlines() if names else []
    return {
        "version": version,
        "tag": r["tag_name"],
        "date": (r.get("published_at") or "")[:10],
        "channel": "beta" if r.get("prerelease") else "stable",
        "url": r.get("html_url"),
        "assets": len(have),
        "missing_assets": [n for n in expected if n not in have],
        "missing_signatures": [n for n in SIGNATURES if n not in have],
    }


latest = release_info(stable)
prerelease = release_info(pre)
drafts = [{"tag": r["tag_name"], "name": r.get("name")} for r in releases if r.get("draft")]

pulls = api(f"repos/{owner}/{repo}/pulls?state=open&per_page=50") or []
release_prs = [{"number": p["number"], "title": p["title"], "url": p["html_url"]}
               for p in pulls if re.search(r"\brelease\b", p.get("title", ""), re.I)]

runs = (api(f"repos/{owner}/{repo}/actions/runs?per_page=50") or {}).get("workflow_runs", [])
workflows = []
seen = set()
for run in runs:  # newest first: the latest run of each release workflow
    wf = (run.get("path") or "").rsplit("/", 1)[-1]
    if wf not in RELEASE_WORKFLOWS or wf in seen:
        continue
    seen.add(wf)
    state = run["status"] if run["status"] != "completed" else run.get("conclusion")
    if state not in ("success", "skipped", "cancelled", "neutral"):
        workflows.append({"workflow": run.get("name") or wf, "file": wf, "state": state,
                          "for": run.get("head_branch"), "url": run.get("html_url")})

# ── Waiting to be released ──────────────────────────────────────────────────────────────────────────────────────────
TYPES = ["feat", "fix", "perf", "refactor", "docs", "test", "build", "ci", "chore", "style", "revert"]
pending = {"base": latest["tag"] if latest else local["latest_tag"], "groups": {}, "count": 0, "housekeeping": 0}
log = None
if pending["base"] and sh("git", "rev-parse", "-q", "--verify", f"refs/tags/{pending['base']}"):
    log = sh("git", "log", "--no-merges", "--format=%h%x00%s", f"{pending['base']}..origin/main")
elif pending["base"]:
    notes.append(f"Tag {pending['base']} isn't in this clone, so pending commits couldn't be listed.")
bump = None
for line in (log or "").splitlines():
    sha, _, subject = line.partition("\0")
    if re.match(r"(Release \d|Packages: |AUR: )", subject):
        pending["housekeeping"] += 1
        continue
    m = re.match(r"(\w+)(\([^)]*\))?(!)?:\s*(.*)", subject)
    kind = m.group(1).lower() if m and m.group(1).lower() in TYPES else "other"
    breaking = bool(m and m.group(3)) or "BREAKING CHANGE" in subject
    pending["groups"].setdefault("breaking" if breaking else kind, []).append(f"{sha} {subject}")
    pending["count"] += 1
    level = 3 if breaking else 2 if kind == "feat" else 1
    bump = max(bump or 0, level)
base_v = latest["version"] if latest else local["version"]
if bump and base_v:
    a, b, c = (list(vtuple(base_v)) + [0, 0, 0])[:3]
    pending["next_version"] = f"{a+1}.0.0" if bump == 3 else f"{a}.{b+1}.0" if bump == 2 else f"{a}.{b}.{c+1}"
    pending["next_reason"] = {3: "a breaking change", 2: "a new feature (feat:)", 1: "fixes and other changes"}[bump]
# scripts/release --bump raises the patch number; a feat: commit suggests a minor release instead.

if not github_ok:
    notes.append("Couldn't reach GitHub, so release, pull request and Actions details may be missing.")

# ── Summary ─────────────────────────────────────────────────────────────────────────────────────────────────────────
rel_v = latest["version"] if latest else None
parts = []
if pending["count"] == 0 and rel_v and local["version"] == main["version"] == rel_v \
        and not local["uncommitted_files"] and not local.get("ahead_of_main"):
    summary = f"Up to date: local = main = release {rel_v}"
else:
    if pending["count"]:
        parts.append(f"main is {pending['count']} commit{'s' * (pending['count'] != 1)} ahead of release {rel_v}"
                     + (f" → next would be {pending['next_version']}" if pending.get("next_version") else ""))
    elif rel_v:
        parts.append(f"main matches release {rel_v}")
    if main["version"] and rel_v and main["version"] != rel_v:
        parts.append(f"main's version is {main['version']}")
    if local.get("ahead_of_main"):
        parts.append(f"{branch} has {local['ahead_of_main']} commit{'s' * (local['ahead_of_main'] != 1)} not on main")
    if local.get("behind_main"):
        parts.append(f"{branch} is {local['behind_main']} behind main")
    if local["uncommitted_files"]:
        parts.append(f"{local['uncommitted_files']} uncommitted file{'s' * (local['uncommitted_files'] != 1)}")
    summary = "; ".join(parts) or "Couldn't work out the status"
if latest and latest["missing_assets"]:
    summary += f"; release {rel_v} is missing {len(latest['missing_assets'])} download(s)"
if latest and latest["missing_signatures"]:
    summary += f"; release {rel_v} isn't fully signed"
if any(w["state"] in ("failure", "timed_out", "startup_failure") for w in workflows):
    summary += "; a release workflow failed"

result = {"repo": f"{owner}/{repo}", "github_source": source, "fetched": fetched, "local": local, "main": main,
          "latest_release": latest, "newer_prerelease": prerelease, "drafts": drafts, "release_prs": release_prs,
          "release_workflows": workflows, "pending": pending, "notes": notes, "summary": summary}

if AS_JSON:
    print(json.dumps(result, indent=2))
    sys.exit(0)

tty = sys.stdout.isatty()
B = (lambda s: f"\033[1m{s}\033[0m") if tty else (lambda s: s)
print(B("Local") + f"  ({local['branch']})")
print(f"  version      {local['version'] or '?'}    latest tag {local['latest_tag'] or 'none'}")
print(f"  commit       {local['commit']}")
print(f"  changes      {local['uncommitted_files'] or 'none'} uncommitted")
if "ahead_of_main" in local:
    print(f"  vs main      {local['ahead_of_main']} ahead, {local['behind_main']} behind origin/main")
if local.get("upstream"):
    u = local["upstream"]
    print(f"  vs {u['name']:<9} {u['unpushed']} to push, {u['unpulled']} to pull")
print(B("main on GitHub"))
print(f"  version      {main['version'] or '?'}")
print(f"  commit       {main['commit'] or '?'}")
print(B("Latest release") + f"  (from {source})")
if latest:
    print(f"  {latest['version']}  {latest['date']}  {latest['channel']}  {latest['assets']} files  {latest['url']}")
    if latest["missing_assets"]:
        print(f"  missing      {', '.join(latest['missing_assets'])}")
    else:
        print("  downloads    all expected files are attached")
    if latest["missing_signatures"]:
        print(f"  not signed   {', '.join(latest['missing_signatures'])} missing"
              " (sign-release.yml adds them once the signing keys are GitHub secrets)")
    else:
        print("  signatures   checksums, OpenPGP and minisign signatures and the SBOM are attached")
else:
    print("  none found")
if prerelease:
    print(f"  newer beta   {prerelease['version']}  {prerelease['date']}  {prerelease['url']}")
print(B("Waiting to be released"))
if pending["count"]:
    order = ["breaking"] + TYPES + ["other"]
    for kind in sorted(pending["groups"], key=order.index):
        print(f"  {kind}:")
        for c in pending["groups"][kind]:
            print(f"    {c}")
    if pending.get("next_version"):
        print(f"  next version {pending['next_version']} ({pending['next_reason']})")
else:
    print(f"  nothing on main since {pending['base'] or 'the last release'}"
          + (f" (besides {pending['housekeeping']} release housekeeping commit(s))" if pending["housekeeping"] else ""))
for d in drafts:
    print(f"  draft        {d['tag']}  {d['name'] or ''}")
for p in release_prs:
    print(f"  pull request #{p['number']} {p['title']}  {p['url']}")
for w in workflows:
    print(f"  workflow     {w['workflow']}: {w['state']} (for {w['for']})  {w['url']}")
for n in notes:
    print(f"Note: {n}")
print()
print(B(summary))
PY
