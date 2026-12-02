"""Settings → About and updates: checking for a new FluidMessages Web, and updating from the page.

[kind] works out how this copy was installed. Copies that can replace themselves update with one click: the
AppImage, the .deb and .rpm (your system asks for your password), and the server zip. The download is checked
against the release's SHA-256 list before anything changes, then FluidMessages Web restarts on the new version.
Copies a package manager or Docker looks after get the one command that updates them; Windows and macOS get the
installer to download. Nothing updates on its own: only when you click.
"""

import hashlib
import json
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import link_fetch

REPOSITORY = "Lin8x/FluidMessages"
LATEST = "https://api.github.com/repos/%s/releases/latest" % REPOSITORY
SERVER = Path(__file__).resolve().parent
BIGGEST = 400 * 1024 * 1024

# One command for copies a package manager or Docker looks after.
COMMANDS = {
    "docker": "docker compose pull && docker compose up -d",
    "flatpak": "flatpak update io.github.Lin8x.FluidMessages",
    "snap": "sudo snap refresh fluidmessages-web",
    "aur": "yay -Syu fluidmessages-web-bin",
    "homebrew": "brew upgrade fluidmessages-web",
    "source": "git pull",
}
# The release file each kind installs from.
ASSETS = {
    "appimage": "FluidMessages-Web-Linux-x86_64.AppImage",
    "deb": "FluidMessages-Web-Linux-amd64.deb",
    "rpm": "FluidMessages-Web-Linux-x86_64.rpm",
    "zip": "FluidMessages-Server.zip",
    "windows": "FluidMessages-Web-Windows.exe",
    "macos": "FluidMessages-Web-macOS.dmg",
}
AUTOMATIC = ("appimage", "deb", "rpm", "zip")
NAMES = {"docker": "Docker", "flatpak": "Flatpak", "snap": "Snap", "aur": "the AUR", "homebrew": "Homebrew",
         "source": "a copy of the code", "appimage": "the AppImage", "deb": "the .deb package", "rpm": "the .rpm package",
         "zip": "the server download", "windows": "the Windows app", "macos": "the macOS app"}


def current():
    """This copy's version, like "0.51.2" (version.txt, written by scripts/release)."""
    try:
        return (SERVER / "version.txt").read_text().strip() or "unknown"
    except OSError:
        return "unknown"


def parse(version):
    numbers = re.findall(r"\d+", str(version or ""))[:3]
    return tuple(int(number) for number in numbers) if numbers else ()


def newer(latest, mine):
    return bool(parse(latest)) and parse(latest) > parse(mine)


def kind(env=None, server=SERVER, system=None, frozen=None, docker=None):
    """How this copy was installed. Pure given its arguments, for the tests."""
    env = os.environ if env is None else env
    system = system or platform.system()
    frozen = getattr(sys, "frozen", False) if frozen is None else frozen
    docker = Path("/.dockerenv").exists() if docker is None else docker
    where = str(server)
    if docker:
        return "docker"
    if env.get("FLATPAK_ID") or where.startswith("/app/"):
        return "flatpak"
    if env.get("SNAP"):
        return "snap"
    if env.get("APPIMAGE"):
        return "appimage"
    if system == "Windows":
        return "windows"
    if system == "Darwin":
        return "homebrew" if "/Cellar/" in where or "/homebrew/" in where else "macos"
    if frozen:
        return "other"
    if where.startswith("/usr/share/fluidmessages-web"):
        return package_kind()
    if (server.parent / ".git").exists():
        return "source"
    return "zip"


def package_kind():
    """A system package: which package manager installed it."""
    for name, command in (("deb", ["dpkg", "-S", str(SERVER / "main.py")]), ("rpm", ["rpm", "-qf", str(SERVER / "main.py")])):
        if shutil.which(command[0]):
            try:
                if subprocess.run(command, capture_output=True, timeout=10).returncode == 0:
                    return name
            except (OSError, subprocess.SubprocessError):
                pass
    return "aur" if shutil.which("pacman") else "deb"


def fetch(url, limit):
    return link_fetch.fetch(url, limit, "application/json, application/octet-stream, */*")[2]


def latest(get=fetch):
    """The newest release: {"version", "page", "assets": {name: url}}."""
    data = json.loads(get(LATEST, 2_000_000))
    tag = str(data.get("tag_name") or "")
    assets = {item.get("name"): item.get("browser_download_url") for item in data.get("assets") or []
              if isinstance(item, dict) and str(item.get("browser_download_url", "")).startswith("https://github.com/" + REPOSITORY + "/")}
    return {"version": tag.lstrip("v"), "page": data.get("html_url") or "https://github.com/%s/releases/latest" % REPOSITORY,
            "assets": assets}


def plan(how, mine, release):
    """What the page shows: the versions, and how this copy updates."""
    out = {"current": mine, "latest": release["version"], "available": newer(release["version"], mine), "kind": how,
           "installed": NAMES.get(how, how), "page": release["page"]}
    asset = ASSETS.get(how)
    if how in AUTOMATIC and asset in release["assets"] and "SHA256SUMS.txt" in release["assets"]:
        out["update"] = "button"
        if how in ("deb", "rpm") and not shutil.which("pkexec"):
            out["update"], out["command"] = "command", package_command(how, asset)
    elif how in COMMANDS:
        out["update"], out["command"] = "command", COMMANDS[how]
    elif asset in release["assets"]:
        out["update"], out["download"] = "download", release["assets"][asset]
    else:
        out["update"] = "page"
    return out


def package_command(how, asset):
    url = "https://github.com/%s/releases/latest/download/%s" % (REPOSITORY, asset)
    installer = "sudo apt install" if how == "deb" else "sudo dnf install"
    return "curl -fLO %s && %s ./%s" % (url, installer, asset)


def sums(text):
    found = {}
    for line in text.splitlines():
        parts = line.strip().split()
        if len(parts) == 2 and re.fullmatch(r"[0-9a-f]{64}", parts[0]):
            found[parts[1].lstrip("*")] = parts[0]
    return found


# The release's minisign public key (the Base64 line of minisign.pub, from scripts/make-signing-key). Once it's here,
# updates install only when SHA256SUMS.txt carries a valid signature by it (SHA256SUMS.txt.minisig, sign-release.yml),
# so a changed checksum list on GitHub isn't enough to change what installs. Empty: the SHA-256 list alone.
RELEASE_KEY = ""


def checked_sums(release, get=fetch, key=None):
    """The release's SHA-256 list, after checking its signature when a release key is set."""
    key = RELEASE_KEY if key is None else key
    text = get(release["assets"]["SHA256SUMS.txt"], 200_000)
    if key:
        import fluid_crypto
        signature = release["assets"].get("SHA256SUMS.txt.minisig")
        if not signature or not fluid_crypto.minisign_verify(key, get(signature, 10_000).decode("utf-8", "replace"), text):
            raise ValueError("This release's checksums aren't signed by FluidMessages, so nothing was changed.")
    return sums(text.decode("utf-8", "replace"))


def download(release, asset, get=fetch, key=None):
    """The asset's bytes, only if they match the release's SHA-256 list (signed, once RELEASE_KEY is set)."""
    listed = checked_sums(release, get, key)
    expected = listed.get(asset)
    if not expected:
        raise ValueError("The release doesn't list a checksum for %s, so nothing was changed." % asset)
    data = get(release["assets"][asset], BIGGEST)
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError("The download didn't match the release's checksum, so nothing was changed. Try again later.")
    return data


def unpack_server(data, target=SERVER):
    """Replaces the server folder's files with the zip's FluidMessages-Server/server/, keeping anything else there."""
    with tempfile.TemporaryDirectory(prefix="fluid-update-") as folder:
        archive = Path(folder) / "server.zip"
        archive.write_bytes(data)
        with zipfile.ZipFile(archive) as bundle:
            members = [name for name in bundle.namelist() if name.startswith("FluidMessages-Server/server/") and not name.endswith("/")]
            if not any(name.endswith("/main.py") for name in members):
                raise ValueError("The download isn't a FluidMessages Web server, so nothing was changed.")
            staged = Path(folder) / "staged"
            for name in members:
                relative = Path(name[len("FluidMessages-Server/server/"):])
                if relative.is_absolute() or ".." in relative.parts:
                    raise ValueError("The download has an unsafe file name, so nothing was changed.")
                destination = staged / relative
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_bytes(bundle.read(name))
        for source in staged.rglob("*"):
            if source.is_file():
                destination = target / source.relative_to(staged)
                destination.parent.mkdir(parents=True, exist_ok=True)
                temporary = destination.with_name(destination.name + ".updating")
                shutil.copyfile(source, temporary)
                os.replace(temporary, destination)


def install(how, release, get=fetch):
    """Downloads, checks, and installs the new version. Returns how to restart: argv for os.execv."""
    asset = ASSETS[how]
    data = download(release, asset, get)
    if how == "appimage":
        path = Path(os.environ["APPIMAGE"])
        temporary = path.with_name(path.name + ".updating")
        temporary.write_bytes(data)
        temporary.chmod(0o755)
        os.replace(temporary, path)
        return [str(path)]
    if how in ("deb", "rpm"):
        with tempfile.TemporaryDirectory(prefix="fluid-update-") as folder:
            package = Path(folder) / asset
            package.write_bytes(data)
            package.chmod(0o644)
            Path(folder).chmod(0o755)
            if how == "deb":
                command = ["pkexec", "apt-get", "install", "-y", str(package)]
            elif shutil.which("zypper"):
                command = ["pkexec", "zypper", "--non-interactive", "install", "--allow-unsigned-rpm", str(package)]
            else:
                command = ["pkexec", "dnf", "install", "-y", str(package)]
            result = subprocess.run(command, capture_output=True, timeout=900)
            if result.returncode in (126, 127):
                raise ValueError("Updating needs your password, and it wasn't entered. Nothing was changed.")
            if result.returncode != 0:
                raise ValueError("The package didn't install. Try the command instead.")
        return [shutil.which("fluidmessages-web") or "/usr/bin/fluidmessages-web"]
    unpack_server(data)
    return [sys.executable] + ([] if getattr(sys, "frozen", False) else [sys.argv[0]]) + sys.argv[1:]
