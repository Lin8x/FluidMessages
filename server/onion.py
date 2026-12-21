"""Settings → Phone and other devices → Reach this computer from anywhere: a Tor onion service, off by default.

With it on, FluidMessages Web starts its own Tor (the tor program installed on this computer) with an onion service
whose address phones can use from any network: no account, no router settings, and no company in between. Its keys
stay in the data folder (tor-onion/service), so the address stays the same from one start to the next; turning it off
stops Tor but keeps them.

Tor delivers every visitor from 127.0.0.1, which on the normal ports would count as "this computer" (auth.
from_this_computer, which opens the page without a password). So the onion service points at a port of its own
(main.OnionHandler), whose requests never count as this computer and share one rate limit, and which serves the same
certificate as the HTTPS port, so a phone pins the same fingerprint at home and away.

Tor exits on its own when this process does (__OwningControllerProcess), so a crash never leaves it running.
"""

import os
import shutil
import subprocess
import threading
import time
from pathlib import Path

MISSING = ("Reaching this computer from anywhere needs Tor. Install it on this computer (Debian or Ubuntu: sudo apt "
           "install tor; Fedora: sudo dnf install tor; macOS with Homebrew: brew install tor), then turn this on again.")
NO_HTTPS = "Reaching this computer from anywhere needs HTTPS for phones, which is off on this computer."
# Tor builds its circuits and publishes the service: usually under a minute, sometimes a few on a slow network.
READY_WORDS = "Bootstrapped 100%"


def tor_program():
    """The tor program to run: FLUID_TOR (a full path), else tor on the PATH. None when there isn't one."""
    named = os.environ.get("FLUID_TOR", "").strip()
    if named:
        return named if Path(named).is_file() and os.access(named, os.X_OK) else None
    return shutil.which("tor")


class Onion:
    def __init__(self, folder):
        self.base = Path(folder) / "tor-onion"
        self.lock = threading.Lock()
        self.process = None
        self.state = "off"
        self.problem = ""
        self.lines = []

    def address(self):
        """This computer's .onion name, once Tor has made it (it stays the same while the keys are kept)."""
        try:
            name = (self.base / "service" / "hostname").read_text().strip()
        except OSError:
            return ""
        return name if name.endswith(".onion") and len(name) == 62 else ""

    def status(self):
        with self.lock:
            running = self.process is not None and self.process.poll() is None
            if self.state in ("starting", "ready") and not running:
                self.state, self.problem = "failed", self._last_words() or "Tor stopped."
            address = self.address() if self.state == "ready" else ""
            return {"state": self.state, "address": address, "problem": self.problem, "installed": bool(tor_program())}

    def _last_words(self):
        for line in reversed(self.lines):
            if "[err]" in line or "[warn]" in line:
                return "Tor stopped: " + line.split("]", 1)[-1].strip()[:200]
        return ""

    def start(self, port):
        """Starts Tor with the onion service pointing at 127.0.0.1:[port]. Returns a problem in plain words, or None."""
        program = tor_program()
        with self.lock:
            self._stop()
            if not program:
                self.state, self.problem = "missing", MISSING
                return MISSING
            for folder in (self.base, self.base / "data", self.base / "service"):
                folder.mkdir(parents=True, exist_ok=True)
                os.chmod(folder, 0o700)
            config = self.base / "torrc"
            config.write_text("\n".join([
                "DataDirectory " + str(self.base / "data"),
                "SocksPort 0",
                "HiddenServiceDir " + str(self.base / "service"),
                "HiddenServicePort 443 127.0.0.1:%d" % port,
                "__OwningControllerProcess %d" % os.getpid(),
                "AvoidDiskWrites 1",
                "Log notice stdout",
            ]) + "\n")
            self.lines = []
            try:
                self.process = subprocess.Popen([program, "-f", str(config), "--ignore-missing-torrc"],
                                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                                text=True, errors="replace")
            except OSError as error:
                self.state, self.problem = "failed", "Tor didn't start: " + str(error)
                return self.problem
            self.state, self.problem = "starting", ""
            process = self.process
        threading.Thread(target=self._read, args=(process,), name="fluid-onion", daemon=True).start()
        return None

    def _read(self, process):
        for line in process.stdout:
            line = line.rstrip()
            with self.lock:
                self.lines = (self.lines + [line])[-40:]
                if process is self.process and READY_WORDS in line:
                    self.state = "ready"

    def wait_ready(self, seconds):
        """For tests: waits up to [seconds] for Tor to be ready. Returns the status."""
        end = time.time() + seconds
        while time.time() < end and self.status()["state"] == "starting":
            time.sleep(0.2)
        return self.status()

    def _stop(self):
        process, self.process = self.process, None
        if process and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
        self.state, self.problem = "off", ""

    def stop(self):
        with self.lock:
            self._stop()
