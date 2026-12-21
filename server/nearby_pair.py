"""Phones asking to connect from the same Wi-Fi (Find my computer on Android), approved here with one click.

A phone that found this computer (lan_announce) sends a hello with its model name and a random secret it keeps. Both
sides then show the same six-digit code, made from that secret and this computer's certificate fingerprint: the
phone from the certificate it actually connected to, this computer from its own. If someone on the Wi-Fi sat in the
middle with another certificate, the codes would differ. Clicking Connect here makes the pairing token
(auth.make_pairing), which only that phone can collect, once, with its secret. Nothing is written to disk; requests
are gone after three quiet minutes or a restart.

Connect a phone also shows an invite (Invite): a QR code holding a ticket, and an eight-character pairing code. The
ticket alone pairs a phone (whoever scans the code is looking at this screen); the code only finds this computer among
others on the Wi-Fi, and Connect is still clicked here. Both change every ten minutes, and the ticket after each use.
"""

import hashlib
import hmac
import secrets
import threading
import time

EXPIRES = 180
MOST = 16
HELLOS_PER_MINUTE = 6
INVITE_SECONDS = 600
# No 0/O, 1/I/L, or U, so a code read off the screen is typed right; 30^8 codes.
CODE_LETTERS = "23456789ABCDEFGHJKMNPQRSTVWXYZ"


def code(fingerprint, secret):
    """The six digits both sides show, as "123 456"."""
    digest = hashlib.sha256(("fluidmessages-pair:" + fingerprint.replace(":", "").lower() + ":" + secret).encode()).digest()
    number = int.from_bytes(digest[:4], "big") % 1_000_000
    text = "%06d" % number
    return text[:3] + " " + text[3:]


def typed_code(value):
    """A pairing code as typed: capitals, no spaces or dashes, look-alike letters read as the ones in CODE_LETTERS."""
    text = "".join(ch for ch in str(value or "").upper() if ch.isalnum())
    return text.translate(str.maketrans({"O": "0", "I": "1", "L": "1", "U": "V"}))


class Invite:
    """What Connect a phone shows: a ticket for the QR code and a pairing code, renewed every INVITE_SECONDS."""

    def __init__(self, clock=time.time):
        self.clock = clock
        self.lock = threading.Lock()
        self.made = 0.0
        self.code = ""
        self.ticket = ""

    def _renew(self):
        self.made = self.clock()
        self.code = "".join(secrets.choice(CODE_LETTERS) for _ in range(8))
        self.ticket = secrets.token_hex(24)

    def _fresh(self):
        if not self.code or self.clock() - self.made >= INVITE_SECONDS:
            self._renew()

    def current(self):
        """{"code": "K7Q2-XM4P", "ticket": hex, "expires": seconds since the epoch}."""
        with self.lock:
            self._fresh()
            return {"code": self.code[:4] + "-" + self.code[4:], "ticket": self.ticket, "expires": int(self.made + INVITE_SECONDS)}

    def code_matches(self, value):
        with self.lock:
            self._fresh()
            return hmac.compare_digest(typed_code(value).encode(), self.code.encode())

    def take_ticket(self, value):
        """True once for the QR code's ticket; then the code on screen changes, so one picture pairs one phone."""
        if not isinstance(value, str) or not 32 <= len(value) <= 128:
            return False
        with self.lock:
            self._fresh()
            if not hmac.compare_digest(value.encode(), self.ticket.encode()):
                return False
            self._renew()
            return True


def clean_name(value):
    text = "".join(ch for ch in str(value or "") if ch.isprintable()).strip()[:40]
    return text or "An Android phone"


class Requests:
    def __init__(self, clock=time.time):
        self.clock = clock
        self.lock = threading.Lock()
        self.items = {}
        self.hellos = {}

    def _prune(self):
        now = self.clock()
        for key in [key for key, item in self.items.items() if now - item["seen"] > EXPIRES]:
            del self.items[key]
        self.hellos = {client: [moment for moment in moments if now - moment < 60] for client, moments in self.hellos.items()}
        self.hellos = {client: moments for client, moments in self.hellos.items() if moments}

    def knock(self, client):
        """Counts a request from [client] toward the per-minute limit. OverflowError past it."""
        with self.lock:
            self._prune()
            moments = self.hellos.setdefault(client, [])
            if len(moments) >= HELLOS_PER_MINUTE:
                raise OverflowError("Too many requests from this phone. Wait a minute and try again.")
            moments.append(self.clock())

    def hello(self, client, name, secret, fingerprint, pair_code=None, invite=None):
        """A phone asking to connect. Returns its request id. ValueError for a bad request; OverflowError when busy.
        With a typed [pair_code], LookupError when it isn't [invite]'s: the phone then tries the next computer."""
        if not isinstance(secret, str) or not 32 <= len(secret) <= 128 or not secret.isalnum():
            raise ValueError("The phone's request wasn't right. Update FluidMessages on your phone.")
        if not fingerprint:
            raise ValueError("This computer's HTTPS port isn't on, so phones can't connect this way.")
        with self.lock:
            self._prune()
            moments = self.hellos.setdefault(client, [])
            if len(moments) >= HELLOS_PER_MINUTE:
                raise OverflowError("Too many requests from this phone. Wait a minute and try again.")
            moments.append(self.clock())
            if pair_code is not None and (invite is None or not invite.code_matches(pair_code)):
                raise LookupError("That pairing code isn't on this computer.")
            digest = hashlib.sha256(secret.encode()).hexdigest()
            # The same phone asking again (its page reopened) keeps one request.
            for key, item in list(self.items.items()):
                if item["client"] == client or hmac.compare_digest(item["secret"], digest):
                    del self.items[key]
            if len(self.items) >= MOST:
                raise OverflowError("Too many phones are asking to connect right now. Try again in a few minutes.")
            key = secrets.token_hex(12)
            self.items[key] = {"client": client, "name": clean_name(name), "secret": digest, "code": code(fingerprint, secret),
                               "seen": self.clock(), "made": self.clock(), "state": "waiting", "token": None,
                               "typed": pair_code is not None}
            return key

    def wait(self, key, secret):
        """What the phone sees while it waits: waiting, approved (with its token, given once), declined, or gone."""
        with self.lock:
            self._prune()
            item = self.items.get(key) if isinstance(key, str) else None
            if not item or not isinstance(secret, str) \
                    or not hmac.compare_digest(item["secret"], hashlib.sha256(secret.encode()).hexdigest()):
                return {"state": "gone"}
            item["seen"] = self.clock()
            if item["state"] == "approved":
                del self.items[key]
                return {"state": "approved", "token": item["token"]}
            if item["state"] == "declined":
                del self.items[key]
                return {"state": "declined"}
            return {"state": "waiting"}

    def waiting(self):
        """The phones waiting now, newest first, for the Connect your phone screen."""
        with self.lock:
            self._prune()
            now = self.clock()
            shown = [{"id": key, "name": item["name"], "code": item["code"], "seconds": int(now - item["made"]), "typed": item["typed"]}
                     for key, item in self.items.items() if item["state"] == "waiting"]
        return sorted(shown, key=lambda item: item["seconds"])

    def answer(self, key, allow, make_token):
        """Connect or Not this one. [make_token] makes the pairing token, only when allowed."""
        with self.lock:
            self._prune()
            item = self.items.get(key) if isinstance(key, str) else None
            if not item or item["state"] != "waiting":
                raise ValueError("That phone stopped asking. Open Find my computer on it again.")
            if allow:
                item["token"] = make_token()
                item["state"] = "approved"
            else:
                item["state"] = "declined"
            return item["name"]
