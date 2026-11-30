"""Telegram on FluidMessages Web, with Telethon (MIT), a client for Telegram's own protocol (MTProto).

Telegram isn't an open standard like Matrix, XMPP, Email, or IRC: its servers and rules belong to one company and can
change at any time, so this can stop working until FluidMessages is updated. Every app that talks to Telegram needs an
"API ID" and "API hash" from my.telegram.org. FluidMessages ships a placeholder pair (below) until it has its own;
anyone can use their own instead, per account or with FLUID_TELEGRAM_API_ID and FLUID_TELEGRAM_API_HASH.

Signing in takes your phone number, then the code Telegram sends to your other Telegram apps (or by text), then your
two-step password if you set one. What's kept is Telethon's session string, which is as good as a password for your
account, so it's stored like the other accounts' passwords (accounts.py) and never shown or synced.

Secret Chats are end-to-end encrypted and tied to one device, so they only exist in FluidMessages for Android; here
you see your cloud chats (the normal ones), as in Telegram's own web and desktop apps.
"""

import asyncio
import collections
import os
import secrets
import socket
import threading
import time
import warnings

try:
    import telethon
    from telethon import TelegramClient, events
    from telethon.errors import (ApiIdInvalidError, FloodWaitError, PasswordHashInvalidError, PhoneCodeExpiredError,
                                 PhoneCodeInvalidError, PhoneNumberInvalidError, SessionPasswordNeededError)
    from telethon.network.connection import ConnectionTcpFull
    from telethon.sessions import StringSession
except ImportError:  # Optional: without Telethon, Telegram is simply unavailable.
    telethon = None

# A placeholder API ID and hash, made up, until FluidMessages registers its own at my.telegram.org. Telegram refuses
# them; use your own in the account's advanced settings, or FLUID_TELEGRAM_API_ID and FLUID_TELEGRAM_API_HASH.
PLACEHOLDER_API_ID = 27140651
PLACEHOLDER_API_HASH = "5f0c9b7e2d4a41a8b3e6c1d07a9f2e54"
DISCLAIMER = ("Telegram isn’t an open standard: its servers and rules belong to one company and can change at any time, "
              "so Telegram in FluidMessages may stop working until an update. Secret Chats work on the phone only.")
LOGIN_EXPIRES = 600


def available():
    return telethon is not None


def credentials(account=None):
    """The API ID and hash to use: the account's own, then the server's (environment), then the placeholder. Each
    pair goes together, since an ID only works with its own hash."""
    account = account or {}
    if account.get("api_id") and account.get("api_hash"):
        api_id, api_hash = account["api_id"], account["api_hash"]
    elif os.environ.get("FLUID_TELEGRAM_API_ID") and os.environ.get("FLUID_TELEGRAM_API_HASH"):
        api_id, api_hash = os.environ["FLUID_TELEGRAM_API_ID"], os.environ["FLUID_TELEGRAM_API_HASH"]
    else:
        api_id, api_hash = PLACEHOLDER_API_ID, PLACEHOLDER_API_HASH
    try:
        api_id = int(api_id)
    except (TypeError, ValueError):
        api_id = PLACEHOLDER_API_ID
    return api_id, str(api_hash)


def placeholder(account=None):
    return credentials(account) == (PLACEHOLDER_API_ID, PLACEHOLDER_API_HASH)


def plain_error(error):
    """What went wrong, in plain words, for the sign-in page."""
    if telethon is None:
        return "Telegram needs the Telethon library on this server (pip install telethon)."
    if isinstance(error, ApiIdInvalidError):
        return ("Telegram didn’t accept this app’s API ID. FluidMessages doesn’t have its own yet: get yours at my.telegram.org "
                "(API development tools) and enter it under Advanced.")
    if isinstance(error, PhoneNumberInvalidError):
        return "That phone number isn’t right. Include your country code, like +1 202 555 0123."
    if isinstance(error, PhoneCodeInvalidError):
        return "That code isn’t right. Check the newest message from Telegram."
    if isinstance(error, PhoneCodeExpiredError):
        return "That code expired. Start again to get a new one."
    if isinstance(error, PasswordHashInvalidError):
        return "That two-step password isn’t right."
    if isinstance(error, FloodWaitError):
        return "Telegram asks to wait %d minutes before trying again." % max(1, (error.seconds + 59) // 60)
    return "Telegram couldn’t be reached or refused the sign-in. Try again in a little while."


class Logins:
    """Sign-ins in progress: phone number → code → two-step password. Each runs its own client on its own loop until
    it finishes or expires; only the finished session string leaves here."""

    def __init__(self, clock=time.time):
        self.clock = clock
        self.lock = threading.Lock()
        self.items = {}

    def _prune(self):
        now = self.clock()
        for key in [key for key, item in self.items.items() if now - item["made"] > LOGIN_EXPIRES]:
            self._close(self.items.pop(key))

    @staticmethod
    def _close(item):
        try:
            asyncio.run_coroutine_threadsafe(item["client"].disconnect(), item["loop"]).result(10)
        except Exception:
            pass
        item["loop"].call_soon_threadsafe(item["loop"].stop)

    @staticmethod
    def _run(item, coroutine, timeout=60):
        return asyncio.run_coroutine_threadsafe(coroutine, item["loop"]).result(timeout)

    def start(self, phone, api_id=None, api_hash=None, proxy=None):
        """Sends the code. Returns the sign-in's id. [proxy]: Tor's SOCKS address (host, port), or None."""
        if telethon is None:
            raise ValueError(plain_error(None))
        phone = "".join(ch for ch in str(phone or "") if ch.isdigit() or ch == "+")
        if not 6 <= len(phone.lstrip("+")) <= 16:
            raise ValueError("Enter your phone number with its country code, like +1 202 555 0123.")
        own = bool(api_id and api_hash)
        api_id, api_hash = credentials({"api_id": api_id, "api_hash": api_hash})
        loop = asyncio.new_event_loop()
        threading.Thread(target=loop.run_forever, name="fluid-telegram-login", daemon=True).start()
        client = asyncio.run_coroutine_threadsafe(_make(StringSession(), api_id, api_hash, proxy), loop).result(10)
        # [own]: the API ID and hash were typed in, so the account keeps them.
        item = {"client": client, "loop": loop, "phone": phone, "made": self.clock(), "hash": None,
                "api_id": api_id, "api_hash": api_hash, "own": own}
        try:
            self._run(item, client.connect())
            sent = self._run(item, client.send_code_request(phone))
            item["hash"] = sent.phone_code_hash
        except Exception as error:
            self._close(item)
            raise ValueError(plain_error(error)) from error
        with self.lock:
            self._prune()
            key = secrets.token_hex(12)
            self.items[key] = item
        return key

    def _take(self, key):
        with self.lock:
            self._prune()
            item = self.items.get(key) if isinstance(key, str) else None
        if not item:
            raise ValueError("That sign-in expired. Start again.")
        return item

    def _finish(self, key, item):
        session = item["client"].session.save()
        me = self._run(item, item["client"].get_me())
        with self.lock:
            self.items.pop(key, None)
        self._close(item)
        name = " ".join(part for part in (getattr(me, "first_name", ""), getattr(me, "last_name", "")) if part) or item["phone"]
        return {"phone": item["phone"], "session": session, "name": name, "user_id": getattr(me, "id", 0),
                "api_id": item["api_id"], "api_hash": item["api_hash"], "own": item["own"]}

    def code(self, key, code):
        """The code from Telegram. Returns the account, or {"password": True} when two-step verification is on."""
        item = self._take(key)
        code = "".join(ch for ch in str(code or "") if ch.isdigit())
        try:
            self._run(item, item["client"].sign_in(item["phone"], code, phone_code_hash=item["hash"]))
        except SessionPasswordNeededError:
            return {"password": True}
        except Exception as error:
            raise ValueError(plain_error(error)) from error
        return self._finish(key, item)

    def password(self, key, password):
        item = self._take(key)
        try:
            self._run(item, item["client"].sign_in(password=str(password or "")))
        except Exception as error:
            raise ValueError(plain_error(error)) from error
        return self._finish(key, item)


if telethon is not None:
    class TorConnection(ConnectionTcpFull):
        """Telethon's usual connection, opened through Tor's SOCKS5 proxy with tor_route's own handshake, so Telegram
        needs no extra SOCKS library. Telegram's servers are IP addresses, so there's no name to keep from DNS."""

        async def _proxy_connect(self, timeout=None, local_addr=None):
            import tor_route
            host, port = self._proxy[0], int(self._proxy[1])

            def opened():
                try:
                    sock = socket.create_connection((host, port), timeout=timeout or 10)
                except OSError as error:
                    raise tor_route.TorError(tor_route.NOT_READY) from error
                try:
                    sock.settimeout(timeout or 10)
                    tor_route.socks5_connect(sock, self._ip, self._port)
                except BaseException:
                    sock.close()
                    raise
                sock.setblocking(False)
                return sock

            return await asyncio.get_running_loop().run_in_executor(None, opened)


async def _make(session, api_id, api_hash, proxy=None):
    # A generic device description, like other clients send, so this isn't singled out (blending in).
    options = {}
    if proxy:
        # Telethon warns that it ignores a proxy without python-socks; TorConnection reads it itself.
        options = {"connection": TorConnection, "proxy": (proxy[0], int(proxy[1]))}
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        return TelegramClient(session, api_id, api_hash, device_model="Desktop", system_version="Windows 10",
                              app_version="1.0", lang_code="en", system_lang_code="en", receive_updates=True, **options)


def _name(entity):
    """A person's or chat's name as Telegram shows it."""
    return getattr(entity, "title", None) or " ".join(
        part for part in (getattr(entity, "first_name", ""), getattr(entity, "last_name", "")) if part) or ""


class TelegramClientRunner:
    """A signed-in account: new messages in, messages out, until stop(). The same shape as XmppClient.

    on_message(conversation, author, text, message_id, date_ms, outgoing, extra), where conversation is the chat's id
    ("user:123", "chat:456", or "channel:789") and extra has "title", "group", "contact", and "reply_to" when there
    are any. [auto]() is Reconnect automatically; [proxy] is Tor's SOCKS address (host, port) or None."""

    RETRY = 30

    def __init__(self, account, on_message, on_event=None, auto=None, proxy=None):
        if telethon is None:
            raise RuntimeError("Install Telethon on the server to use Telegram")
        self.account = account
        self.on_message = on_message
        self.on_event = on_event or (lambda *args: None)
        self.auto = auto or (lambda: True)
        self.proxy = proxy
        self.loop = None
        self.client = None
        self.stopped = False
        self.dropped = False  # Disconnect: nothing until Connect or Reconnect
        self.wake = threading.Event()
        self.ready = threading.Event()
        # Ids of messages sent from here, so Telegram's copy of them isn't stored a second time.
        self.sent = collections.deque(maxlen=200)
        self.status = {"state": "connecting", "network": "Telegram", "retry_at": 0, "error": "", "manual": False}

    @staticmethod
    def conversation(peer):
        for kind in ("user_id", "chat_id", "channel_id"):
            value = getattr(peer, kind, None)
            if value:
                return kind.split("_")[0] + ":" + str(value)
        return ""

    async def _received(self, event):
        message = event.message
        if message.out and str(message.id) in self.sent:
            return
        chat = await event.get_chat()
        sender = await event.get_sender() if not event.is_private else None
        author = (_name(sender) or None) if sender is not None else None
        extra = {"title": _name(chat), "group": not event.is_private,
                 "contact": bool(event.is_private and getattr(chat, "contact", False))}
        if message.reply_to and getattr(message.reply_to, "reply_to_msg_id", None):
            extra["reply_to"] = str(message.reply_to.reply_to_msg_id)
        text = message.message or ("[%s]" % type(message.media).__name__.replace("MessageMedia", "") if message.media else "")
        self.on_message(self.conversation(message.peer_id), author, text, str(message.id),
                        int(message.date.timestamp() * 1000), bool(message.out), extra)

    def run(self):
        self.loop = asyncio.new_event_loop()
        asyncio.set_event_loop(self.loop)
        api_id, api_hash = credentials(self.account)
        self.client = self.loop.run_until_complete(_make(StringSession(self.account["session"]), api_id, api_hash, self.proxy))
        self.client.add_event_handler(self._received, events.NewMessage())
        go = self.auto()
        while not self.stopped:
            if not go or self.dropped:
                # Reconnect automatically is off (or Disconnect): wait for Reconnect.
                self.status = {**self.status, "state": "disconnected", "manual": True, "retry_at": 0}
                self.wake.wait()
                self.wake.clear()
                go, self.dropped = True, False
                continue
            try:
                self.status = {**self.status, "state": "connecting", "error": ""}
                self.loop.run_until_complete(self.client.connect())
                if not self.loop.run_until_complete(self.client.is_user_authorized()):
                    self.status = {**self.status, "state": "disconnected", "manual": True,
                                   "error": "Telegram signed this device out. Sign in again in Settings → Accounts."}
                    return
                self.ready.set()
                self.status = {**self.status, "state": "connected", "manual": False, "error": ""}
                self.loop.run_until_complete(self.client.run_until_disconnected())
            except Exception as error:
                self.status = {**self.status, "error": str(error)[:300] if isinstance(error, OSError) else plain_error(error)}
            self.ready.clear()
            if self.stopped or self.dropped:
                continue
            if not self.auto():
                go = False
                continue
            self.status = {**self.status, "state": "reconnecting", "retry_at": int((time.time() + self.RETRY) * 1000)}
            self.wake.wait(self.RETRY)
            self.wake.clear()

    def _disconnect(self):
        if self.loop and self.client and self.loop.is_running():
            asyncio.run_coroutine_threadsafe(self.client.disconnect(), self.loop)
        elif self.loop and self.client:
            # Between connections the loop isn't running; the next one won't start.
            pass

    def stop(self):
        self.stopped = True
        self.wake.set()
        self._disconnect()

    def reconnect_now(self):
        self.dropped = False
        self.wake.set()

    def disconnect_now(self):
        self.dropped = True
        self._disconnect()
        self.wake.set()

    def _call(self, coroutine, timeout=60):
        if not self.ready.wait(20):
            coroutine.close()
            raise ConnectionError("Telegram isn’t connected right now")
        return asyncio.run_coroutine_threadsafe(coroutine, self.loop).result(timeout)

    @staticmethod
    def peer(conversation):
        from telethon.tl.types import PeerChannel, PeerChat, PeerUser
        kind, _, number = conversation.partition(":")
        return {"user": PeerUser, "chat": PeerChat, "channel": PeerChannel}[kind](int(number))

    def send(self, conversation, text, reply=None, file=None):
        """Sends [text] to "user:…", "chat:…", or "channel:…", with [file] (path, name) as its attachment when there is
        one. Returns the new message's id."""
        async def sending():
            reply_to = int(reply) if reply else None
            if file:
                # Stored files have no extension (they're named by message id), so the name goes along as an attribute.
                from telethon.tl.types import DocumentAttributeFilename
                sent = await self.client.send_file(self.peer(conversation), file[0], caption=text or None, reply_to=reply_to,
                                                   attributes=[DocumentAttributeFilename(file[1])], force_document=True)
            else:
                sent = await self.client.send_message(self.peer(conversation), text, reply_to=reply_to)
            self.sent.append(str(sent.id))
            return str(sent.id)
        return self._call(sending())

    def lookup(self, name):
        """The chat for an @username or a phone number in your contacts, or "" when Telegram doesn't know it."""
        async def finding():
            from telethon import utils
            try:
                entity = await self.client.get_entity(name)
            except (ValueError, TypeError):
                return ""
            return self.conversation(utils.get_peer(entity))
        return self._call(finding())

    def dialogs(self, limit=100):
        """Your chats, newest first: [{"conversation", "title", "group"}]."""
        async def listing():
            from telethon import utils
            found = await self.client.get_dialogs(limit=limit)
            return [{"conversation": self.conversation(utils.get_peer(dialog.entity)), "title": dialog.name or "",
                     "group": not dialog.is_user} for dialog in found]
        try:
            return self._call(listing())
        except ConnectionError:
            return []
