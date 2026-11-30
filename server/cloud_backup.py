"""Bounded backup transfers to administrator-configured destinations.

Every destination comes from the server's environment, never from a request: FLUID_BACKUP_<NAME> names an rclone
remote and folder (OneDrive, Google Drive, S3 and S3-compatible storage, Dropbox, WebDAV, SFTP, SMB, FTP), and
FLUID_BACKUP_HTTP_URL an address that takes each backup by HTTP(S) PUT or POST, done here without rclone.

After a successful upload, dated backups beyond the newest FLUID_BACKUP_KEEP (default 10, 0 keeps all) are deleted;
fixed-name backups are one file and stay as they are. Before a backup is streamed back to a phone its header is
checked (FMB1, or FMB2 with sane fields); the full integrity check is the decryption or hash on the phone.

Passwords, keys, and tokens (in rclone remotes, URLs, or HTTP headers) never go into answers, errors, or logs: rclone's
own messages are read only to choose a plain sentence, and are never passed on.
"""
import json
import os
import re
import shutil
import struct
import subprocess
import tempfile
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path

MAX_BYTES = 64 * 1024 * 1024 + 64
NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9 _.()-]{0,79}\.fmb")
# Names the phone (BackupNames.suggest) and this server give dated backups. Only these are ever pruned.
DATED = re.compile(r"FluidMessages_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}(?:-\d{1,6})?_[0-9a-f]{8}\.fmb")
DEFAULT_KEEP = 10

# id → label, in the order FluidMessages Web and the phone list them. The first three are the original targets, which
# older phones know by these ids; keep them. Each rclone target reads FLUID_BACKUP_<ID>.
RCLONE_TARGETS = {
    "onedrive": "OneDrive",
    "drive": "Google Drive",
    "s3": "S3",
    "dropbox": "Dropbox",
    "webdav": "WebDAV (Nextcloud, ownCloud)",
    "sftp": "SFTP",
    "smb": "SMB (Windows or NAS share)",
    "ftp": "FTP",
    "b2": "Backblaze B2",
    "r2": "Cloudflare R2",
    "wasabi": "Wasabi",
    "minio": "MinIO",
    "s3compatible": "S3-compatible storage",
}
HTTP = "http"
TARGETS = (*RCLONE_TARGETS, HTTP)
LABELS = {**RCLONE_TARGETS, HTTP: "HTTP(S) upload"}


def keep():
    value = os.environ.get("FLUID_BACKUP_KEEP", "").strip()
    try:
        return max(0, min(int(value), 10_000)) if value else DEFAULT_KEEP
    except ValueError:
        return DEFAULT_KEEP


def remotes():
    """Only configuration on the server chooses a destination: id → rclone remote (or "http" → its address)."""
    found = {
        key: value.strip().rstrip("/")
        for key in RCLONE_TARGETS
        if (value := os.environ.get(f"FLUID_BACKUP_{key.upper()}", "").strip())
    }
    if http_settings():
        found[HTTP] = HTTP
    return found


def describe():
    """What FluidMessages Web and the phone show for each configured destination. Nothing secret."""
    n = keep()
    rows = []
    for key in remotes():
        http = key == HTTP
        rows.append({"id": key, "label": LABELS[key], "kind": "http" if http else "rclone",
                     # An HTTP target only receives files, so nothing there is pruned or listed.
                     "keep": 0 if http else n, "prunes": not http and n > 0,
                     "restore": bool(http_settings().get("latest")) if http else True})
    return rows


# Pre-restore and pre-upload checks

class Refused(ValueError):
    """A plain sentence about why a file isn't a usable backup."""


DAMAGED = "This file is damaged or isn't a FluidMessages backup"
NEWER = "This backup was made by a newer FluidMessages. Update FluidMessages Web and the app, then try again"


def check_archive(head, size):
    """Checks a backup's header (the first 44 bytes or more) and size before it's stored or restored.

    FMB1: "FMB1", a flag byte, then salt, nonce, and ciphertext (encrypted) or gzip. FMB2: the 16-byte header from the
    shared design, then salt and nonce when encrypted, then the payload with a 16-byte tag (encrypted) or a 32-byte
    SHA-256 (plain). Refuses unknown versions and values, and key-derivation costs a crafted file could use to exhaust
    memory (Argon2id over 1 GiB, t over 20, p over 8).
    """
    if not 5 <= size <= MAX_BYTES:
        raise Refused("This backup is empty or larger than 64 MiB")
    magic = bytes(head[:4])
    if magic == b"FMB1":
        if head[4] != 0 and size < 5 + 16 + 12 + 16:
            raise Refused(DAMAGED)
        return {"format": 1, "encrypted": head[4] != 0}
    if magic != b"FMB2":
        if magic[:3] == b"FMB" and magic[3:4].isdigit():
            raise Refused(NEWER)
        raise Refused(DAMAGED)
    if len(head) < 16 or size < 16 + 32:
        raise Refused(DAMAGED)
    version, compression, encryption, kdf = head[4], head[5], head[6], head[7]
    (memory,) = struct.unpack(">I", bytes(head[8:12]))
    time_cost, parallelism, reserved = head[12], head[13], bytes(head[14:16])
    if version != 2 or compression not in (1, 2) or encryption not in (0, 1) or kdf not in (0, 1, 2):
        raise Refused(NEWER)
    if reserved != b"\0\0":
        raise Refused(DAMAGED)
    if encryption == 0:
        if kdf != 0 or memory or time_cost or parallelism:
            raise Refused(DAMAGED)
    else:
        if size < 44 + 16 or kdf == 0:
            raise Refused(DAMAGED)
        if kdf == 1 and not (1 <= memory <= 10_000_000 and time_cost == 0 and parallelism == 0):
            raise Refused(DAMAGED)
        if kdf == 2 and not (1 <= parallelism <= 8 and 1 <= time_cost <= 20 and 8 * parallelism <= memory <= 1024 * 1024):
            raise Refused(DAMAGED)
    return {"format": 2, "encrypted": encryption == 1, "compression": "xz" if compression == 2 else "gzip",
            "kdf": ("", "pbkdf2", "argon2id")[kdf]}


def check_file(path):
    size = path.stat().st_size
    with path.open("rb") as content:
        return check_archive(content.read(64), size)


# Names and retention

def valid_name(name):
    return NAME.fullmatch(name) is not None and not name[:-4].endswith(".")


def dated_name():
    timestamp = datetime.now(timezone.utc).strftime("%Y-%m-%d_%H-%M-%S-%f")
    return f"FluidMessages_{timestamp}_{uuid.uuid4().hex[:8]}.fmb"


def prune_plan(files, keep_last):
    """Which dated backups to delete so the newest [keep_last] stay: files are (name, modified) pairs.

    0 keeps every backup. Names that aren't dated FluidMessages backups (a fixed name, other files) are never touched.
    Newest goes by modification time, then by name, the way restore picks the newest.
    """
    if keep_last <= 0:
        return []
    dated = sorted(((modified, name) for name, modified in files if DATED.fullmatch(name)), reverse=True)
    return [name for _, name in dated[keep_last:]]


def modification(row):
    try:
        return datetime.fromisoformat(row.get("ModTime", "").replace("Z", "+00:00")).timestamp()
    except (TypeError, ValueError, OverflowError):
        return 0


# Secrets

_SECRET_WORDS = r"(?:pass(?:word)?|token|secret(?:_access_key)?|access_key_id|key|account_key|client_secret|bearer_token|sas_url|auth)"


def redact(text, secrets=()):
    """Text with passwords, tokens, and keys taken out, for anything that might reach a log."""
    text = str(text)
    for secret in sorted((s for s in secrets if s and len(s) >= 3), key=len, reverse=True):
        text = text.replace(secret, "•••")
    text = re.sub(r"(?i)(://[^/\s:@]+:)[^@\s/]+@", r"\1•••@", text)
    text = re.sub(r"(?i)\b(" + _SECRET_WORDS + r")\s*([=:])\s*(?:\"[^\"]*\"|'[^']*'|[^,\s;&}]+)", r"\1\2•••", text)
    text = re.sub(r"(?i)\b(Bearer|Basic|Token)\s+[A-Za-z0-9._~+/=-]+", r"\1 •••", text)
    return text


# rclone

class Unreachable(Exception):
    """The destination couldn't be used. [args[0]] is a plain sentence with nothing secret in it."""


def _rclone_problem(stderr):
    """A plain sentence for what went wrong. rclone's own text can hold secrets, so it's only matched, never shown."""
    text = stderr.lower()
    if "didn't find section in config" in text or "not found in config" in text or "config file" in text and "not found" in text:
        return "rclone has no remote by that name. Run rclone config on the server, then check FLUID_BACKUP_ settings."
    if any(word in text for word in ("401", "403", "unauthorized", "forbidden", "accessdenied", "invalidaccesskeyid",
                                      "signaturedoesnotmatch", "invalid_grant", "token expired", "authentication",
                                      "login incorrect", "permission denied", "530 ")):
        return "The destination refused the sign-in. Check the account in rclone config on the server."
    if any(word in text for word in ("no such host", "connection refused", "i/o timeout", "network is unreachable",
                                      "timeout", "dial tcp", "no route to host", "tls:", "certificate")):
        return "Couldn't reach the destination. Check the server's internet connection and the address in rclone config."
    if "bucket" in text and ("not exist" in text or "nosuchbucket" in text):
        return "The bucket doesn't exist. Create it, or fix the bucket name in FLUID_BACKUP_ settings."
    return "The destination answered with an error. Run rclone lsd with the remote on the server for details."


def rclone(*args, allow_missing=False):
    try:
        result = subprocess.run(["rclone", *args], stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=180)
    except FileNotFoundError:
        raise Unreachable("rclone isn't installed on this server.") from None
    except subprocess.TimeoutExpired:
        raise Unreachable("The destination didn't answer in time.") from None
    if result.returncode:
        stderr = result.stderr.decode("utf-8", "replace")
        if allow_missing and ("directory not found" in stderr.lower() or "not found" in stderr.lower()
                              and "config" not in stderr.lower()):
            return None
        raise Unreachable(_rclone_problem(stderr))
    return result.stdout


def object_path(remote, name):
    return remote + ("" if remote.endswith(":") else "/") + name


def _listing(remote):
    output = rclone("lsjson", "--files-only", "--include", "*.fmb", "--", remote, allow_missing=True)
    entries = json.loads(output) if output else []
    return [row for row in entries if isinstance(row, dict) and valid_name(row.get("Name", ""))]


def prune(remote, keep_last):
    """Deletes dated backups beyond the newest [keep_last]. Returns how many went; a failure here keeps the upload."""
    if keep_last <= 0:
        return 0
    try:
        doomed = prune_plan([(row["Name"], modification(row)) for row in _listing(remote)], keep_last)
        for name in doomed:
            rclone("deletefile", "--", object_path(remote, name))
        return len(doomed)
    except (Unreachable, ValueError):
        return 0


# HTTP(S)

def http_settings():
    url = os.environ.get("FLUID_BACKUP_HTTP_URL", "").strip()
    if not url.lower().startswith(("https://", "http://")):
        return {}
    method = os.environ.get("FLUID_BACKUP_HTTP_METHOD", "PUT").strip().upper() or "PUT"
    latest = os.environ.get("FLUID_BACKUP_HTTP_LATEST_URL", "").strip()
    return {"url": url, "method": method if method in ("PUT", "POST") else "PUT",
            "headers": parse_headers(os.environ.get("FLUID_BACKUP_HTTP_HEADERS", "")),
            "latest": latest if latest.lower().startswith(("https://", "http://")) else ""}


def parse_headers(text):
    """FLUID_BACKUP_HTTP_HEADERS: a JSON object, or "Name: value" lines (a real line break or \\n between them)."""
    text = (text or "").strip()
    if not text:
        return {}
    pairs = []
    if text.startswith("{"):
        try:
            pairs = [(str(k), str(v)) for k, v in json.loads(text).items()]
        except (ValueError, AttributeError):
            pairs = []
    else:
        for line in text.replace("\\n", "\n").splitlines():
            name, colon, value = line.partition(":")
            if colon:
                pairs.append((name, value))
    headers = {}
    for name, value in pairs:
        name, value = name.strip(), value.strip()
        # No line breaks or odd characters that could split a request.
        if re.fullmatch(r"[A-Za-z0-9-]{1,64}", name) and "\r" not in value and "\n" not in value and len(value) <= 4096:
            headers[name] = value
    return headers


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    # A redirect could carry the sign-in headers to another address; stop instead.
    def redirect_request(self, *args, **kwargs):
        return None


def _open(request, timeout=180):
    opener = urllib.request.build_opener(_NoRedirect())
    return opener.open(request, timeout=timeout)


def _http_problem(error):
    if isinstance(error, urllib.error.HTTPError):
        if error.code in (401, 403):
            return "The address refused the sign-in. Check FLUID_BACKUP_HTTP_HEADERS."
        if 300 <= error.code < 400:
            return "The address redirects elsewhere. Use the final address in FLUID_BACKUP_HTTP_URL."
        if error.code == 404:
            return "Nothing answers at that address (HTTP 404)."
        if error.code == 413:
            return "The address doesn't take files this large (HTTP 413)."
        return f"The address answered with HTTP {error.code}."
    return "Couldn't reach the address in FLUID_BACKUP_HTTP_URL."


def http_target_url(url, name):
    if "{name}" in url:
        return url.replace("{name}", urllib.request.quote(name))
    return url + name if url.endswith("/") else url


def http_upload(settings, file, name):
    size = file.stat().st_size
    headers = {**settings["headers"], "Content-Type": "application/octet-stream", "Content-Length": str(size),
               "X-Fluid-Backup-Name": name}
    url = http_target_url(settings["url"], name)
    try:
        with file.open("rb") as body, _open(urllib.request.Request(url, data=body, headers=headers,
                                                                   method=settings["method"])) as response:
            response.read(4096)
    except (urllib.error.URLError, OSError, ValueError) as error:
        raise Unreachable(_http_problem(error)) from None


# Transfers

def _receive(source, size, file):
    with file.open("wb") as output:
        remaining = size
        while remaining:
            chunk = source.read(min(remaining, 128 * 1024))
            if not chunk:
                raise ValueError("Incomplete archive")
            output.write(chunk)
            remaining -= len(chunk)


def upload(remote, source, size, fixed_name=None):
    if fixed_name is not None and not valid_name(fixed_name):
        raise ValueError("Invalid backup file name")
    if not 5 <= size <= MAX_BYTES:
        raise ValueError("Invalid archive size")
    with tempfile.TemporaryDirectory() as scratch:
        file = Path(scratch) / "backup.fmb"
        _receive(source, size, file)
        check_file(file)
        name = fixed_name or dated_name()
        if remote == HTTP:
            http_upload(http_settings(), file, name)
            return {"name": name}
        rclone("copyto", "--ignore-times" if fixed_name else "--immutable", "--", str(file), object_path(remote, name))
        return {"name": name, "pruned": 0 if fixed_name else prune(remote, keep())}


def _send(handler, file, size):
    handler.send_response(200)
    handler.send_header("Content-Type", "application/octet-stream")
    handler.send_header("Content-Length", str(size))
    handler.send_header("Cache-Control", "no-store")
    handler.end_headers()
    with file.open("rb") as content:
        shutil.copyfileobj(content, handler.wfile, length=128 * 1024)


def download_latest(remote, handler):
    with tempfile.TemporaryDirectory() as scratch:
        file = Path(scratch) / "backup.fmb"
        if remote == HTTP:
            settings = http_settings()
            if not settings.get("latest"):
                handler.reply(404, {"error": "This HTTP destination only receives backups. Set FLUID_BACKUP_HTTP_LATEST_URL to restore from it."})
                return
            try:
                with _open(urllib.request.Request(settings["latest"], headers=settings["headers"])) as response:
                    length = int(response.headers.get("Content-Length") or 0)
                    if length > MAX_BYTES:
                        raise Refused("This backup is empty or larger than 64 MiB")
                    data = response.read(MAX_BYTES + 1)
            except (urllib.error.URLError, OSError) as error:
                raise Unreachable(_http_problem(error)) from None
            if len(data) > MAX_BYTES:
                raise Refused("This backup is empty or larger than 64 MiB")
            file.write_bytes(data)
            check_file(file)
            _send(handler, file, len(data))
            return
        files = [row for row in _listing(remote) if 5 <= row.get("Size", -1) <= MAX_BYTES]
        files.sort(key=lambda row: (modification(row), row["Name"]), reverse=True)
        problem = None
        for row in files:
            file.unlink(missing_ok=True)
            rclone("copyto", "--max-transfer", str(MAX_BYTES), "--", object_path(remote, row["Name"]), str(file))
            size = file.stat().st_size
            if size != row["Size"] or size > MAX_BYTES:
                raise ValueError("Backup changed during download")
            try:
                check_file(file)
            except Refused as error:
                # Skip a damaged or foreign .fmb for the next newest, and say why if none is usable.
                problem = problem or str(error)
                continue
            _send(handler, file, size)
            return
    if problem:
        handler.reply(422, {"error": problem})
    else:
        handler.reply(404, {"error": "No backups at this destination"})


def test(target):
    """Test connection: lists the folder (rclone) or asks with HEAD (HTTP), and never writes anything."""
    remote = remotes().get(target)
    if not remote:
        return {"ok": False, "error": "This destination isn't set up on this server."}
    label = LABELS[target]
    if remote == HTTP:
        settings = http_settings()
        address = settings["latest"] or settings["url"].replace("{name}", "")
        try:
            with _open(urllib.request.Request(address, headers=settings["headers"], method="HEAD"), timeout=20):
                pass
        except urllib.error.HTTPError as error:
            # Reachable and signed in: an address that only takes uploads may well answer HEAD with 404 or 405.
            if error.code not in (401, 403) and 400 <= error.code < 500:
                return {"ok": True, "message": f"Reached {label}. It answered HEAD with HTTP {error.code}, which is "
                                               "fine for an address that only receives uploads."}
            return {"ok": False, "error": _http_problem(error)}
        except (urllib.error.URLError, OSError, ValueError) as error:
            return {"ok": False, "error": _http_problem(error)}
        return {"ok": True, "message": f"Reached {label}."}
    try:
        rows = _listing(remote)
    except Unreachable as error:
        return {"ok": False, "error": str(error)}
    except ValueError:
        return {"ok": False, "error": "The destination answered with something rclone couldn't read."}
    if not rows:
        return {"ok": True, "backups": 0, "message": f"Reached {label}. No backups there yet."}
    newest = max(rows, key=lambda row: (modification(row), row["Name"]))
    when = datetime.fromtimestamp(modification(newest), timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    return {"ok": True, "backups": len(rows), "newest": when,
            "message": f"Reached {label}. {len(rows)} backup{'s' if len(rows) != 1 else ''}, newest {when}."}
