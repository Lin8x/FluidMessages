"""Settings → Sync and memory, for this computer only (not copied to other servers): how much memory the page may
use, how often it checks for new messages, how often other servers copy from this one, and, in the desktop app,
whether it keeps running with its window closed and starts when you sign in.

The desktop launcher reads window.json in the data folder (desktop/launcher.py), so the window's lean mode and
keep-running choice apply before the server starts. Start at sign-in writes the system's own autostart entry."""

import json
import os
import platform
from pathlib import Path

PRESETS = {"light": (40, 24, True), "balanced": (120, 64, True), "fast": (400, 256, False)}
DEFAULTS = {"memory": "light", "messages": 40, "media": 24, "lean": True, "check": 0, "mirrors": 180,
            "keepRunning": False, "startAtLogin": False}
# Whatever was saved last; mirrors.py and the desktop window watch read it.
CURRENT = dict(DEFAULTS)
APP_ID = "io.github.Lin8x.FluidMessages.Web"


def _number(value, low, high):
    if type(value) is not int or not low <= value <= high:
        raise ValueError("Invalid sync and memory setting")
    return value


def clean(value):
    if not isinstance(value, dict):
        raise ValueError("Invalid sync and memory settings")
    result = dict(DEFAULTS)
    memory = value.get("memory", "light")
    if memory not in (*PRESETS, "custom"):
        raise ValueError("Invalid memory use")
    result["memory"] = memory
    if memory == "custom":
        result["messages"] = _number(value.get("messages", 80), 20, 5000)
        result["media"] = _number(value.get("media", 48), 8, 2048)
        result["lean"] = value.get("lean", True) is not False
    else:
        result["messages"], result["media"], result["lean"] = PRESETS[memory]
    # 0 is "Instantly": the page waits for this computer to say something changed.
    result["check"] = _number(value.get("check", 0), 0, 86_400)
    result["mirrors"] = _number(value.get("mirrors", 180), 30, 86_400)
    result["keepRunning"] = value.get("keepRunning") is True
    result["startAtLogin"] = value.get("startAtLogin") is True
    return result


def read(db):
    row = db.execute("SELECT value FROM protocol_state WHERE key='performance'").fetchone()
    try:
        return clean(json.loads(row[0])) if row else dict(DEFAULTS)
    except (ValueError, TypeError):
        return dict(DEFAULTS)


def save(db, value, folder, desktop):
    settings = clean(value)
    db.execute("INSERT OR REPLACE INTO protocol_state VALUES ('performance', ?)", (json.dumps(settings),))
    load(settings, folder, desktop)
    return settings


def load(settings, folder, desktop):
    """Puts [settings] in effect: CURRENT for this server, window.json and the autostart entry for the desktop app."""
    CURRENT.clear()
    CURRENT.update(settings)
    if not desktop:
        return
    try:
        (Path(folder) / "window.json").write_text(json.dumps({"lean": settings["lean"], "keepRunning": settings["keepRunning"]}))
    except OSError:
        pass
    try:
        set_autostart(settings["startAtLogin"], settings["keepRunning"])
    except OSError:
        pass


def launch_command():
    """How to start the desktop app again, from desktop/launcher.py (FLUID_LAUNCH), or None in a sandbox."""
    try:
        command = json.loads(os.environ.get("FLUID_LAUNCH", ""))
    except ValueError:
        return None
    return command if isinstance(command, list) and command and all(isinstance(part, str) for part in command) else None


def autostart_supported():
    return launch_command() is not None and platform.system() in ("Linux", "Windows", "Darwin")


def set_autostart(on, background):
    command = launch_command()
    if command is None:
        return
    if background:
        command = [*command, "--background"]
    system = platform.system()
    if system == "Linux":
        path = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config") / "autostart" / (APP_ID + ".desktop")
        if not on:
            path.unlink(missing_ok=True)
            return
        quoted = " ".join('"' + part.replace("\\", "\\\\").replace('"', '\\"') + '"' for part in command)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("[Desktop Entry]\nType=Application\nName=FluidMessages Web\nExec=" + quoted
                        + "\nIcon=io.github.Lin8x.FluidMessages\nX-GNOME-Autostart-enabled=true\nNoDisplay=true\n")
    elif system == "Windows":
        import subprocess
        import winreg
        key = winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Run", 0, winreg.KEY_SET_VALUE)
        with key:
            if on:
                winreg.SetValueEx(key, "FluidMessages Web", 0, winreg.REG_SZ, subprocess.list2cmdline(command))
            else:
                try:
                    winreg.DeleteValue(key, "FluidMessages Web")
                except FileNotFoundError:
                    pass
    elif system == "Darwin":
        import plistlib
        path = Path.home() / "Library" / "LaunchAgents" / (APP_ID + ".plist")
        if not on:
            path.unlink(missing_ok=True)
            return
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(plistlib.dumps({"Label": APP_ID, "ProgramArguments": command, "RunAtLoad": True}))
