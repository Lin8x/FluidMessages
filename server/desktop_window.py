"""The desktop app stops when its window closes, like any app.

When the launcher can't watch the window itself (it opened in your default browser, as in the Flatpak and Snap, or
the browser handed it to a copy that was already running), the page says it's here every 20 seconds and says
goodbye when it closes (app.js). Closing the last FluidMessages page stops FluidMessages Web a few seconds later;
reloading doesn't, because the new page says it's here first. If the browser quit without a goodbye, it stops once
no page has checked in for a few minutes (background tabs check in less often). Only the desktop app does this
(FLUID_QUIT_WHEN_CLOSED, set by desktop/launcher.py); a server stays on.
"""

import threading
import time

AFTER_GOODBYE = 6
QUIET = 180
FIRST = 180


class Watch:
    """Pure timing, for the tests: [should_stop] says when the last page is gone. Each page has its own id."""

    def __init__(self, clock=time.monotonic):
        self.clock = clock
        self.lock = threading.Lock()
        self.started = clock()
        self.pages = {}
        self.goodbye = None

    def here(self, page):
        with self.lock:
            if len(self.pages) < 64 or page in self.pages:
                self.pages[page] = self.clock()

    def closed(self, page):
        with self.lock:
            if self.pages.pop(page, None) is not None:
                self.goodbye = self.clock()

    def should_stop(self):
        with self.lock:
            now = self.clock()
            for page in [page for page, seen in self.pages.items() if now - seen >= QUIET]:
                del self.pages[page]
            if self.pages:
                return False
            if self.goodbye is not None:
                return now - self.goodbye >= AFTER_GOODBYE
            return now - self.started >= FIRST


def run(watch, stop, every=1.0):
    """Checks [watch] every second on a background thread and calls [stop] once the window is gone."""
    def loop():
        while not watch.should_stop():
            time.sleep(every)
        stop()
    threading.Thread(target=loop, name="fluid-window-watch", daemon=True).start()
