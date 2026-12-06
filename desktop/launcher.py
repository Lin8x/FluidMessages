"""FluidMessages Web as a desktop app.

Starts FluidMessages Web on this computer and opens it in its own app window (a Chrome, Edge, or Brave app window
when one is installed, otherwise your default browser). It listens only on this computer, which opens it without a
password; the token in the window's address also signs in installs that already have a password. Closing the window
stops it, like any app, unless Settings → Sync and memory says to keep running in the background (window.json in the
data folder, written by server/performance.py). --background starts it without a window. Your data stays in a
private folder for your user account.
"""
import json
import os
import platform
import runpy
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import webbrowser
from pathlib import Path

APP = "FluidMessages Web"


def server_folder():
    # Packaged apps unpack the server next to the launcher; from a checkout it's ../server.
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent.parent))
    return base / "server"


def data_folder():
    system = platform.system()
    if system == "Windows":
        root = Path(os.environ.get("LOCALAPPDATA", Path.home() / "AppData" / "Local"))
    elif system == "Darwin":
        root = Path.home() / "Library" / "Application Support"
    else:
        root = Path(os.environ.get("XDG_DATA_HOME", Path.home() / ".local" / "share"))
    folder = root / APP
    folder.mkdir(parents=True, exist_ok=True)
    if system != "Windows":
        folder.chmod(0o700)
    return folder


def token_for(folder):
    path = folder / "token"
    if not path.exists() or not path.read_text().strip():
        path.write_text(secrets.token_hex(32))
        if platform.system() != "Windows":
            path.chmod(0o600)
    return path.read_text().strip()


def answering(port):
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/manifest.webmanifest", timeout=1) as response:
            return b"FluidMessages" in response.read(2048)
    except OSError:
        return False


def choose_port():
    # The same port every time, so the installed app keeps its address; another one only if it's taken.
    for port in (8484, 8485, 8486, 8487):
        if answering(port):
            return port, True
        with socket.socket() as probe:
            if probe.connect_ex(("127.0.0.1", port)) != 0:
                return port, False
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1], False


def browser():
    system = platform.system()
    if system == "Windows":
        roots = [os.environ.get(name, "") for name in ("PROGRAMFILES(X86)", "PROGRAMFILES", "LOCALAPPDATA")]
        candidates = [Path(root) / path for root in roots if root for path in (
            "Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe",
            "BraveSoftware/Brave-Browser/Application/brave.exe")]
    elif system == "Darwin":
        candidates = [Path("/Applications") / name for name in (
            "Google Chrome.app/Contents/MacOS/Google Chrome", "Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
            "Brave Browser.app/Contents/MacOS/Brave Browser")]
    else:
        candidates = [Path(found) for name in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser",
                                                "microsoft-edge", "brave-browser") if (found := shutil.which(name))]
    return next((str(path) for path in candidates if path.exists()), None)


# One page needs far less than a full browser: no extensions, translation, syncing, or background updates, one
# process for pages, and a small cache. About half the memory of a plain app window.
LEAN = ["--renderer-process-limit=1", "--process-per-site", "--disable-extensions", "--disable-component-extensions-with-background-pages",
        "--disable-background-networking", "--disable-component-update", "--disable-sync", "--disable-default-apps",
        "--disable-breakpad", "--no-pings", "--enable-low-end-device-mode", "--js-flags=--optimize-for-size", "--disk-cache-size=16777216", "--media-cache-size=16777216",
        "--disable-features=Translate,OptimizationHints,MediaRouter,DialMediaRouteProvider,AutofillServerCommunication,"
        "InterestFeedContentSuggestions,SpareRendererForSitePerProcess,BackForwardCache,PrivacySandboxSettings4"]


def window_options(folder):
    """Settings → Sync and memory, as the server last saved them: lean window and keep running."""
    try:
        options = json.loads((folder / "window.json").read_text())
        return options if isinstance(options, dict) else {}
    except (OSError, ValueError):
        return {}


def launch_command():
    """How to start this app again, for Start when you sign in. None inside Flatpak or Snap, which manage that."""
    if os.environ.get("FLATPAK_ID") or os.environ.get("SNAP"):
        return None
    if os.environ.get("APPIMAGE"):
        return [os.environ["APPIMAGE"]]
    if getattr(sys, "frozen", False):
        return [sys.executable]
    return [sys.executable, str(Path(__file__).resolve())]


def open_window(url, folder):
    """Opens the app window. With Chrome, Edge, or Brave it's a browser of its own (its own profile in the data
    folder), so it's returned, and closing the window ends it. Otherwise None: the page says when it closes."""
    app = browser()
    if app:
        profile = folder / "window"
        profile.mkdir(exist_ok=True)
        lean = LEAN if window_options(folder).get("lean", True) is not False else []
        return subprocess.Popen([app, "--app=" + url, "--user-data-dir=" + str(profile), "--no-first-run",
                                 "--no-default-browser-check", "--class=" + APP, *lean],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    # In the Flatpak and Snap, xdg-open hands the address to your browser outside the sandbox. Python's webbrowser
    # looks for it only when there's a display, which those sandboxes don't need anymore.
    opener = shutil.which("xdg-open") if platform.system() == "Linux" else None
    if opener:
        subprocess.Popen([opener, url], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    else:
        webbrowser.open(url)
    return None


def check():
    """For build machines: start the packaged server, make sure it answers with the web app, and stop."""
    import tempfile
    folder = Path(tempfile.mkdtemp(prefix="fluid-check-"))
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    server = server_folder()
    os.environ.update(FLUID_TOKEN=secrets.token_hex(32), FLUID_DB=str(folder / "fluid.sqlite"), FLUID_BIND="127.0.0.1",
                      FLUID_PORT=str(port), FLUID_FILES=str(folder / "files"))
    sys.path.insert(0, str(server))
    threading.Thread(target=runpy.run_path, args=(str(server / "main.py"),), kwargs={"run_name": "__main__"}, daemon=True).start()
    # Build machines can be slow to unpack and start the app the first time: allow a minute.
    for _ in range(600):
        if answering(port):
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/", timeout=2) as page:
                ok = b"FluidMessages" in page.read()
            print("FluidMessages Web check:", "ok" if ok else "page missing")
            sys.exit(0 if ok else 1)
        time.sleep(0.1)
    print("FluidMessages Web check: the server didn't start")
    sys.exit(1)


def main():
    if "--check" in sys.argv:
        check()
    folder = data_folder()
    token = token_for(folder)
    # Restarting after Update now (server/updates.py): the same port, and the window that's open reloads onto it.
    restarted = os.environ.pop("FLUID_RESTARTED", "") == "1"
    again = os.environ.pop("FLUID_RESTART_PORT", "")
    port, running = (int(again), False) if restarted and again.isdigit() else choose_port()
    # The token goes in the address's # part, which never leaves the browser; the page signs in and removes it.
    url = f"http://localhost:{port}/#token={token}"
    background = "--background" in sys.argv
    if running:
        if not background:
            open_window(url, folder)
        return
    server = server_folder()
    # The page answers only this computer. Settings → Phone and other devices → "Let my phone connect" opens just the
    # HTTPS port to the local network, for pairing a phone (FLUID_DESKTOP, server/main.py). FLUID_QUIT_WHEN_CLOSED
    # stops it when the page closes, for windows this can't watch (server/desktop_window.py).
    os.environ.update(FLUID_TOKEN=token, FLUID_DB=str(folder / "fluid.sqlite"), FLUID_BIND="127.0.0.1",
                      FLUID_PORT=str(port), FLUID_FILES=str(folder / "protocol-files"), FLUID_DESKTOP="1",
                      FLUID_QUIT_WHEN_CLOSED="1")
    command = launch_command()
    if command:
        os.environ["FLUID_LAUNCH"] = json.dumps(command)
    sys.path.insert(0, str(server))
    thread = threading.Thread(target=runpy.run_path, args=(str(server / "main.py"),), kwargs={"run_name": "__main__"},
                              daemon=True)
    thread.start()
    for _ in range(100):
        if answering(port):
            break
        time.sleep(0.1)
    window = None if restarted or background else open_window(url, folder)
    print(f"{APP} is open at http://localhost:{port}. Close its window, or press Ctrl+C here, to stop it.", flush=True)
    try:
        if window:
            opened = time.monotonic()
            window.wait()
            # A window that ended at once handed itself to a copy already running: the page says when it closes.
            # Keep running in the background (Settings → Sync and memory): the server stays; open the app to see it.
            if time.monotonic() - opened > 5 and not window_options(folder).get("keepRunning"):
                os._exit(0)
        thread.join()
    except KeyboardInterrupt:
        pass
    os._exit(0)


if __name__ == "__main__":
    main()
