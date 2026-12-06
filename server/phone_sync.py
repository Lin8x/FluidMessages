"""What the phone sends besides its texts: the photos and videos in its picture messages, its call history, and its
contacts' photos. The phone owns all of it; this server keeps the latest copy so FluidMessages Web can show it.

Files live in <files>/phone-media/<message id>, one per picture message. A sync lists the messages that still exist,
and files for messages the phone no longer has are deleted with it. The browser gets them through
/api/protocols/file, as a download, like every other attachment."""

import base64
import json
import re
import shutil
from pathlib import Path

MEDIA_ID = re.compile(r"[A-Za-z0-9_-]{1,100}")
MIME = re.compile(r"[a-z]+/[a-z0-9.+-]{1,80}")
KINDS = {"photo", "video", "audio", "voice", "contact", "file", "location"}
MAX_MEDIA = 25 * 1024 * 1024
MAX_CALLS = 600
MAX_AVATARS = 500
MAX_AVATAR = 48_000

SCHEMA = "CREATE TABLE IF NOT EXISTS phone_extras (key TEXT PRIMARY KEY, content TEXT NOT NULL, updated INTEGER NOT NULL);"


def clean_attachment(value):
    """A picture message's file, as the phone describes it: name, type, size, and kind. Raises on anything else."""
    if not isinstance(value, dict):
        raise ValueError("Invalid attachment")
    name, mime, size, kind = value.get("name", ""), value.get("mime", ""), value.get("size", 0), value.get("kind", "file")
    if not isinstance(name, str) or len(name) > 200 or any(ord(c) < 32 for c in name):
        raise ValueError("Invalid attachment name")
    if not isinstance(mime, str) or not MIME.fullmatch(mime.lower()):
        raise ValueError("Invalid attachment type")
    if type(size) is not int or not 0 <= size <= MAX_MEDIA:
        raise ValueError("Invalid attachment size")
    kind = kind.lower() if isinstance(kind, str) else kind
    if kind not in KINDS:
        raise ValueError("Invalid attachment kind")
    return {"name": name, "mime": mime.lower(), "size": size, "kind": kind}


def clean_calls(value):
    """The phone's Recents: phone-network calls from Android's call history and its own internet calls."""
    if not isinstance(value, list) or len(value) > MAX_CALLS:
        raise ValueError("Expected up to 600 calls")
    calls = []
    for call in value:
        if not isinstance(call, dict):
            raise ValueError("Invalid call")
        entry = {"name": call.get("name", ""), "address": call.get("address", ""), "protocol": call.get("protocol", "Phone"),
                 "type": call.get("type", 0), "date": call.get("date", 0), "seconds": call.get("seconds", 0),
                 "video": call.get("video", False)}
        if any(not isinstance(entry[key], str) or len(entry[key]) > 200 for key in ("name", "address", "protocol")) \
                or any(type(entry[key]) is not int or entry[key] < 0 for key in ("type", "date", "seconds")) \
                or type(entry["video"]) is not bool:
            raise ValueError("Invalid call")
        calls.append(entry)
    return calls


def digits(number):
    found = re.sub(r"[^0-9]", "", number or "")
    return found[-10:]


def clean_avatars(value):
    """Contact photos for the people in the phone's chats and calls: a name, their numbers, and a small JPEG."""
    if not isinstance(value, list) or len(value) > MAX_AVATARS:
        raise ValueError("Expected up to 500 contact photos")
    avatars = []
    for entry in value:
        if not isinstance(entry, dict):
            raise ValueError("Invalid contact photo")
        name, numbers, photo = entry.get("name", ""), entry.get("numbers", []), entry.get("photo", "")
        if not isinstance(name, str) or len(name) > 200 or not isinstance(numbers, list) or len(numbers) > 20 \
                or any(not isinstance(number, str) or len(number) > 40 for number in numbers):
            raise ValueError("Invalid contact photo")
        if not isinstance(photo, str) or len(photo) > MAX_AVATAR or not re.fullmatch(r"[A-Za-z0-9+/=]+", photo):
            raise ValueError("Invalid contact photo")
        raw = base64.b64decode(photo[:16] + "=" * (-len(photo[:16]) % 4), validate=False)
        if not raw.startswith(b"\xff\xd8"):
            raise ValueError("Contact photos must be JPEG")
        avatars.append({"name": name, "numbers": [n for n in numbers if digits(n)], "photo": photo})
    return avatars


def save(db, key, content, now):
    db.execute("INSERT OR REPLACE INTO phone_extras VALUES (?, ?, ?)", (key, json.dumps(content), now))


def load(db, key, default):
    row = db.execute("SELECT content FROM phone_extras WHERE key=?", (key,)).fetchone()
    return json.loads(row[0]) if row else default


def folder(files):
    return Path(files) / "phone-media"


def media_path(files, message_id):
    if not isinstance(message_id, str) or not MEDIA_ID.fullmatch(message_id):
        raise ValueError("Invalid message")
    return folder(files) / message_id


def missing(files, ids):
    """Which of these picture messages' files this server doesn't have yet."""
    if not isinstance(ids, list) or len(ids) > 2000:
        raise ValueError("Expected up to 2,000 ids")
    return [item for item in ids if isinstance(item, str) and MEDIA_ID.fullmatch(item) and not media_path(files, item).is_file()]


def store(files, message_id, stream, size):
    """Saves one file the phone sends, written to a .part file first so a broken upload never looks complete."""
    if not 0 < size <= MAX_MEDIA:
        raise ValueError("Files can be up to 25 MB")
    path = media_path(files, message_id)
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_name(path.name + ".part")
    left = size
    try:
        with open(partial, "wb") as output:
            while left:
                chunk = stream.read(min(left, 256 * 1024))
                if not chunk:
                    raise ValueError("The upload stopped early")
                output.write(chunk)
                left -= len(chunk)
        partial.replace(path)
    finally:
        partial.unlink(missing_ok=True)
    return {"ok": True}


def prune(files, messages):
    """Deletes files for picture messages the phone no longer sends (deleted, expired, or hidden)."""
    root = folder(files)
    if not root.is_dir():
        return
    keep = {str(message.get("id")) for message in messages if isinstance(message, dict) and message.get("attachment")}
    for entry in root.iterdir():
        if entry.is_symlink() or entry.is_file():
            if entry.name.removesuffix(".part") not in keep:
                entry.unlink(missing_ok=True)


def erase(files):
    root = folder(files)
    if root.is_dir() and not root.is_symlink():
        shutil.rmtree(root, ignore_errors=True)


def snapshot(db, hide=None):
    """Calls and contact photos for /api/inbox. A browser that hasn't opened the private folder doesn't see its calls."""
    calls = load(db, "calls", [])
    if hide:
        calls = [call for call in calls if not hide(call.get("address"))]
    row = db.execute("SELECT updated FROM phone_extras WHERE key='avatars'").fetchone()
    # Only a version: the photos themselves come from /api/phone/avatars when it changes.
    return {"phone_calls": calls, "phone_avatars_version": row[0] if row else 0}


# Photos and videos the browser asked for: the phone sends them on its next check-in (WAKE wakes it right away).

def request_media(db, ids, now):
    if not isinstance(ids, list) or not 0 < len(ids) <= 100 or not all(isinstance(item, str) and MEDIA_ID.fullmatch(item) for item in ids):
        raise ValueError("Choose photos or videos to get")
    wanted = {item: at for item, at in load(db, "requested", {}).items() if now - at < 86_400_000}
    for item in ids:
        wanted.setdefault(item, now)
    save(db, "requested", dict(list(wanted.items())[-500:]), now)
    return {"ok": True}


def requested(db, files, now):
    """The ones still wanted and not here yet, oldest first. Asked for more than a day ago, they're forgotten."""
    wanted = load(db, "requested", {})
    still = {item: at for item, at in wanted.items() if now - at < 86_400_000 and not media_path(files, item).is_file()}
    if len(still) != len(wanted):
        save(db, "requested", still, now)
    return sorted(still, key=still.get)


def has_media(files, message_id):
    try:
        return media_path(files, str(message_id)).is_file()
    except ValueError:
        return False


# Texts read on FluidMessages Web: the phone marks them read too (and clears their notifications) on its next check-in,
# woken right away. Until it has, the web shows them read. Forgotten after a day, like photo requests.

def mark_read(db, ids, now):
    if not isinstance(ids, list) or not 0 < len(ids) <= 500 or not all(isinstance(item, str) and MEDIA_ID.fullmatch(item) for item in ids):
        raise ValueError("Choose texts to mark read")
    marks = {item: at for item, at in load(db, "read", {}).items() if now - at < 86_400_000}
    for item in ids:
        marks.setdefault(item, now)
    save(db, "read", dict(list(marks.items())[-2000:]), now)
    return {"ok": True}


def read_marks(db, now):
    """The texts still to mark read on the phone."""
    return [item for item, at in load(db, "read", {}).items() if now - at < 86_400_000]


def read_done(db, ids, now):
    """The phone marked these read; its next sync says so itself."""
    if not isinstance(ids, list) or len(ids) > 2000:
        raise ValueError("Expected up to 2,000 ids")
    done = {item for item in ids if isinstance(item, str)}
    marks = load(db, "read", {})
    save(db, "read", {item: at for item, at in marks.items() if item not in done and now - at < 86_400_000}, now)
    return {"ok": True}
