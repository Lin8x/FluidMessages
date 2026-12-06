"""Other servers with a copy (Settings → Phone and other devices → Other servers): other FluidMessages Web servers,
on another computer or in Docker, that keep the same copy of your phone's texts, photos, calls, and contacts.

Each one is added here with its address and its link code. Every few minutes this server compares notes with each,
a few at a time: whichever heard from the phone more recently gives its copy to the other, photos and videos
included, so the phone only has to reach one of them. They use the same endpoints a phone does, with the other's
link code as the bearer token, plus /api/mirror/snapshot to read a copy.

Texts written on a server are still sent by the phone from that server's own queue, once."""

import io
import hashlib
import http.client
import json
import re
import secrets
import socket
import ssl
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from urllib.parse import quote, urlsplit

import phone_sync

SCHEMA = """CREATE TABLE IF NOT EXISTS mirrors (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, address TEXT NOT NULL, token TEXT NOT NULL, pin TEXT NOT NULL DEFAULT '',
    added INTEGER NOT NULL, last_ok INTEGER NOT NULL DEFAULT 0, last_try INTEGER NOT NULL DEFAULT 0,
    last_error TEXT NOT NULL DEFAULT '', phone_updated INTEGER NOT NULL DEFAULT 0
);"""
MAX_MIRRORS = 500
EVERY = 180
TIMEOUT = 8
LANES = 4


def clean_address(value):
    if not isinstance(value, str):
        raise ValueError("Enter the other server's address")
    value = value.strip().rstrip("/")
    if "://" not in value:
        value = "http://" + value
    parts = urlsplit(value)
    if parts.scheme not in ("http", "https") or not parts.hostname or parts.path or parts.query or parts.username:
        raise ValueError("Enter an address like https://messages.example.net or http://192.168.1.20:8080")
    return parts.scheme + "://" + parts.netloc


def clean_pin(value):
    pin = re.sub(r"[^0-9A-Fa-f]", "", value or "").lower()
    if pin and len(pin) != 64:
        raise ValueError("A certificate fingerprint is 64 letters and numbers, or leave it empty")
    return pin


class Remote:
    """Requests to one other server, trusting only its certificate's fingerprint when one was given."""

    def __init__(self, address, token, pin=""):
        self.address, self.token, self.pin = address, token, pin
        parts = urlsplit(address)
        self.https = parts.scheme == "https"
        self.host, self.port = parts.hostname, parts.port or (443 if self.https else 80)

    def _connection(self, timeout):
        if not self.https:
            return http.client.HTTPConnection(self.host, self.port, timeout=timeout)
        if self.pin:
            context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
            context.check_hostname = False
            context.verify_mode = ssl.CERT_NONE
        else:
            context = ssl.create_default_context()
        return http.client.HTTPSConnection(self.host, self.port, timeout=timeout, context=context)

    def request(self, method, path, body=None, content_type="application/json", timeout=TIMEOUT, raw=False):
        connection = self._connection(timeout)
        try:
            connection.connect()
            if self.https and self.pin:
                peer = connection.sock.getpeercert(binary_form=True) or b""
                if not secrets.compare_digest(hashlib.sha256(peer).hexdigest(), self.pin):
                    raise CertificateChanged("Its certificate doesn't match the fingerprint")
            data = json.dumps(body).encode() if body is not None and not isinstance(body, bytes) else body
            headers = {"Authorization": "Bearer " + self.token, "Accept": "application/json"}
            if data is not None:
                headers["Content-Type"] = content_type
            connection.request(method, path, body=data, headers=headers)
            response = connection.getresponse()
            content = response.read(64 * 1024 * 1024 if raw else 32 * 1024 * 1024)
            if response.status in (401, 403):
                raise Refused("It didn't accept the link code")
            if response.status != 200:
                raise OSError("It answered with HTTP %d" % response.status)
            return content if raw else json.loads(content or b"{}")
        finally:
            connection.close()


class CertificateChanged(OSError):
    pass


class Refused(OSError):
    pass


def problem(error):
    if isinstance(error, (CertificateChanged, Refused)):
        return str(error)
    if isinstance(error, (socket.timeout, TimeoutError)):
        return "It didn't answer in time"
    if isinstance(error, ssl.SSLError):
        return "Its certificate isn't trusted. Add its fingerprint, or use its http:// address on your own network"
    if isinstance(error, (ConnectionError, socket.gaierror, OSError)):
        return "Couldn't reach it. Is it on, and can this computer reach that address?"
    return "Something went wrong talking to it"


# This server's own copy, in the shape both sides understand.

def snapshot(db):
    row = db.execute("SELECT content, updated FROM inbox WHERE id=1").fetchone()
    look = db.execute("SELECT content FROM phone_appearance WHERE id=1").fetchone()
    return {"updated": row["updated"] if row and row["updated"] else 0, "messages": json.loads(row["content"]) if row else [],
            "appearance": json.loads(look[0]) if look else {}, "calls": phone_sync.load(db, "calls", []),
            "avatars": phone_sync.load(db, "avatars", [])}


def adopt(db, copy, check_messages, clean_appearance):
    """Takes another server's copy when it heard from the phone more recently. Returns whether it was taken."""
    updated = copy.get("updated")
    if type(updated) is not int or updated <= 0:
        raise ValueError("Invalid copy")
    row = db.execute("SELECT updated FROM inbox WHERE id=1").fetchone()
    if row and (row[0] or 0) >= updated:
        return False
    messages = copy.get("messages")
    check_messages(messages)
    calls = phone_sync.clean_calls(copy.get("calls", []))
    avatars = phone_sync.clean_avatars(copy.get("avatars", []))
    db.execute("INSERT OR REPLACE INTO inbox VALUES (1, ?, ?)", (json.dumps(messages), updated))
    db.execute("INSERT OR REPLACE INTO phone_appearance VALUES (1, ?)", (json.dumps(clean_appearance(copy.get("appearance"))),))
    phone_sync.save(db, "calls", calls, updated)
    phone_sync.save(db, "avatars", avatars, updated)
    return True


def media_ids(messages):
    return [str(message.get("id")) for message in messages if isinstance(message, dict) and message.get("attachment")]


class Mirrors:
    def __init__(self, connect, sealer, files, check_messages, clean_appearance, clock=time.time):
        self.connect, self.sealer, self.files = connect, sealer, files
        self.check_messages, self.clean_appearance, self.clock = check_messages, clean_appearance, clock
        self.lock = threading.Lock()
        self.wake = threading.Event()
        self.running = set()

    @contextmanager
    def db(self):
        db = self.connect()
        try:
            with db:
                yield db
        finally:
            db.close()

    def now(self):
        return int(self.clock() * 1000)

    def _token(self, row):
        try:
            return (self.sealer.open(json.loads(row["token"])) or b"").decode()
        except (ValueError, TypeError, AttributeError):
            return ""

    def remote(self, row):
        return Remote(row["address"], self._token(row), row["pin"])

    def rows(self, db, ids=None):
        rows = db.execute("SELECT * FROM mirrors ORDER BY added").fetchall()
        return [row for row in rows if ids is None or row["id"] in ids]

    def view(self, db):
        """For Settings: no tokens, ever."""
        return {"mirrors": [{"id": row["id"], "name": row["name"], "address": row["address"], "pinned": bool(row["pin"]),
                             "last_ok": row["last_ok"], "last_try": row["last_try"], "last_error": row["last_error"],
                             "phone_updated": row["phone_updated"]} for row in self.rows(db)]}

    def add(self, data, here_name):
        """Checks the other server answers with this link code, then keeps it. Returns its row for Settings."""
        address = clean_address(data.get("address"))
        token = data.get("token")
        if not isinstance(token, str) or not re.fullmatch(r"[0-9A-Za-z_-]{32,128}", token.strip()):
            raise ValueError("Enter the other server's link code, from its Settings → Phone and other devices → Connect your phone")
        token = token.strip()
        pin = clean_pin(data.get("pin"))
        remote = Remote(address, token, pin)
        try:
            about = remote.request("GET", "/api/ping")
        except Exception as error:
            raise ValueError(problem(error))
        if about.get("instance") and about.get("instance") == data.get("_self"):
            raise ValueError("That's this server")
        name = str(about.get("name") or urlsplit(address).hostname)[:80]
        with self.db() as db:
            if db.execute("SELECT count(*) FROM mirrors").fetchone()[0] >= MAX_MIRRORS:
                raise ValueError("That's 500 servers already")
            if db.execute("SELECT 1 FROM mirrors WHERE address=?", (address,)).fetchone():
                raise ValueError("That server is already here")
            key = "m-" + secrets.token_hex(8)
            db.execute("INSERT INTO mirrors (id, name, address, token, pin, added) VALUES (?, ?, ?, ?, ?, ?)",
                       (key, name, address, json.dumps(self.sealer.seal(token.encode())), pin, self.now()))
        self.wake.set()
        with self.db() as db:
            return next(item for item in self.view(db)["mirrors"] if item["id"] == key)

    def remove(self, ids):
        if not isinstance(ids, list) or not all(isinstance(item, str) for item in ids):
            raise ValueError("Choose servers to remove")
        with self.db() as db:
            db.executemany("DELETE FROM mirrors WHERE id=?", [(item,) for item in ids])
        return {"ok": True}

    def test(self, key):
        """Test connection, step by step: reach it, link code, then compare copies (and bring them level)."""
        with self.db() as db:
            row = next(iter(self.rows(db, {key})), None)
        if row is None:
            raise ValueError("That server isn't here anymore")
        steps = []
        remote = self.remote(row)
        started = time.monotonic()
        try:
            remote.request("GET", "/healthz", timeout=5)
            steps.append({"ok": True, "text": "Reached %s in %d ms" % (row["name"], (time.monotonic() - started) * 1000)})
        except Exception as error:
            steps.append({"ok": False, "text": "Couldn't reach " + row["name"], "fix": problem(error)})
            self._note(key, problem(error))
            return {"steps": steps, "ok": False}
        try:
            remote.request("GET", "/api/ping", timeout=5)
            steps.append({"ok": True, "text": "Link code accepted"})
        except Exception as error:
            steps.append({"ok": False, "text": "Link code not accepted" if isinstance(error, Refused) else "Couldn't check the link code",
                          "fix": "Copy the link code again from its Settings → Phone and other devices → Connect your phone"
                          if isinstance(error, Refused) else problem(error)})
            self._note(key, problem(error))
            return {"steps": steps, "ok": False}
        try:
            outcome = self.exchange(row)
            steps.append({"ok": True, "text": outcome})
        except Exception as error:
            steps.append({"ok": False, "text": "Couldn't compare copies", "fix": problem(error)})
            self._note(key, problem(error))
            return {"steps": steps, "ok": False}
        return {"steps": steps, "ok": True}

    def _note(self, key, error, ok=False, phone_updated=None):
        with self.db() as db:
            now = self.now()
            if ok:
                db.execute("UPDATE mirrors SET last_ok=?, last_try=?, last_error='', phone_updated=? WHERE id=?",
                           (now, now, phone_updated or 0, key))
            else:
                db.execute("UPDATE mirrors SET last_try=?, last_error=? WHERE id=?", (now, error[:200], key))

    def exchange(self, row):
        """Brings this server and [row] level: the newer copy wins, files and all. Returns what happened, in words."""
        remote = self.remote(row)
        theirs = remote.request("GET", "/api/mirror/snapshot", timeout=30)
        with self.db() as db:
            mine = snapshot(db)
        if theirs.get("updated", 0) > mine["updated"]:
            with self.db() as db:
                adopt(db, theirs, self.check_messages, self.clean_appearance)
            got = self.fetch_media(remote, theirs.get("messages", []))
            phone_sync.prune(self.files, theirs.get("messages", []))
            words = "Took its newer copy" + (" and %d photos and videos" % got if got else "")
            newest = theirs["updated"]
        elif mine["updated"] > theirs.get("updated", 0):
            missing = remote.request("POST", "/api/mirror/push", mine, timeout=30).get("missing", [])
            sent = self.send_media(remote, missing)
            words = "Gave it this server's newer copy" + (" and %d photos and videos" % sent if sent else "")
            newest = mine["updated"]
        else:
            # Same copy: just fill in any photo either side is missing.
            missing = remote.request("POST", "/api/sync/media/missing", {"ids": media_ids(mine["messages"])}, timeout=30).get("missing", [])
            self.send_media(remote, missing)
            self.fetch_media(remote, mine["messages"])
            words = "Both have the same copy"
            newest = mine["updated"]
        self._note(row["id"], "", ok=True, phone_updated=newest)
        return words

    def fetch_media(self, remote, messages):
        got = 0
        for key in phone_sync.missing(self.files, media_ids(messages)):
            content = remote.request("GET", "/api/protocols/file?id=" + quote(key), timeout=120, raw=True)
            if content:
                phone_sync.store(self.files, key, io.BytesIO(content), len(content))
                got += 1
        return got

    def send_media(self, remote, missing):
        sent = 0
        for key in missing if isinstance(missing, list) else []:
            try:
                path = phone_sync.media_path(self.files, key)
            except ValueError:
                continue
            if path.is_file():
                remote.request("POST", "/api/sync/media?id=" + quote(key), path.read_bytes(), "application/octet-stream", timeout=120)
                sent += 1
        return sent

    def run_once(self):
        with self.db() as db:
            rows = self.rows(db)
        def one(row):
            if row["id"] in self.running:
                return
            self.running.add(row["id"])
            try:
                self.exchange(row)
            except Exception as error:
                self._note(row["id"], problem(error))
            finally:
                self.running.discard(row["id"])
        with ThreadPoolExecutor(LANES) as pool:
            list(pool.map(one, rows))

    def start(self):
        def loop():
            while True:
                # Settings → Sync and memory → Copies between your servers (performance.py); 3 minutes unless changed.
                try:
                    import performance
                    every = performance.CURRENT.get("mirrors", EVERY)
                except ImportError:
                    every = EVERY
                self.wake.wait(every)
                self.wake.clear()
                try:
                    self.run_once()
                except Exception:
                    pass
        threading.Thread(target=loop, name="fluid-mirrors", daemon=True).start()
        self.wake.set()
