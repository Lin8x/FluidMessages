"""Encryption and password hashing for the server, from audited libraries only.

Everything here comes from pyca/cryptography (OpenSSL underneath), which every FluidMessages Web install already
has: XMPP encryption (omemo, x3dh, doubleratchet) needs it. When it is missing (a bare python3 with only aiohttp),
callers keep working with the standard library's scrypt and their older formats.

  * seal/open: AES-256-GCM-SIV (stays safe even if a random nonce ever repeats), or AES-256-GCM where OpenSSL is
    older than 3.2. Every box names its algorithm: {"v": 2, "alg": ..., "nonce": hex, "data": hex}.
  * Password hashes: Argon2id v1.3, 256 MiB, 3 passes, 1 lane (about a third of a second on a desktop), stored with
    their settings, so stronger settings later still read today's hashes.
  * Keys on Windows are wrapped with DPAPI, so another Windows account (or a copied disk) can't use them.
"""

import ctypes
import hmac
import os
import sys
import threading

try:
    from cryptography.exceptions import InvalidTag
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCMSIV
        AESGCMSIV(bytes(32)).encrypt(bytes(12), b"", None)
    except Exception:  # Older cryptography, or OpenSSL before 3.2
        AESGCMSIV = None
    try:
        from cryptography.hazmat.primitives.kdf.argon2 import Argon2id
        Argon2id(salt=bytes(16), length=32, iterations=1, lanes=1, memory_cost=8).derive(b"")
    except Exception:
        Argon2id = None
except ImportError:
    InvalidTag = AESGCM = AESGCMSIV = Argon2id = None

AVAILABLE = AESGCM is not None
ALGORITHM = "aes-256-gcm-siv" if AESGCMSIV is not None else "aes-256-gcm"
ARGON2 = {"m": 256 * 1024, "t": 3, "p": 1}
# Stored hashes asking for more are refused, so a damaged settings file can't use up the computer's memory.
ARGON2_LIMITS = {"m": 1024 * 1024, "t": 20, "p": 8}
# One Argon2id at a time: each takes 256 MiB, and several sign-ins at once shouldn't take a small server's memory.
_argon2_lock = threading.Lock()


def _aead(algorithm, key):
    if algorithm == "aes-256-gcm-siv" and AESGCMSIV is not None:
        return AESGCMSIV(key)
    if algorithm == "aes-256-gcm" and AESGCM is not None:
        return AESGCM(key)
    return None


def seal(key, data, aad=b""):
    """A box holding data, readable only with key and the same aad."""
    nonce = os.urandom(12)
    return {"v": 2, "alg": ALGORITHM, "nonce": nonce.hex(), "data": _aead(ALGORITHM, key).encrypt(nonce, data, aad or None).hex()}


def open_box(key, box, aad=b""):
    """The original bytes, or None when the key or aad is wrong, the box was changed, or it names an unknown algorithm."""
    try:
        cipher = _aead(box.get("alg"), key) if box.get("v") == 2 else None
        if cipher is None:
            return None
        return cipher.decrypt(bytes.fromhex(box["nonce"]), bytes.fromhex(box["data"]), aad or None)
    except (AttributeError, KeyError, TypeError, ValueError):
        return None
    except Exception as error:  # InvalidTag
        if InvalidTag is not None and isinstance(error, InvalidTag):
            return None
        raise


def argon2_hash(password, salt, settings, length=32):
    with _argon2_lock:
        return Argon2id(salt=salt, length=length, iterations=settings["t"], lanes=settings["p"],
                        memory_cost=settings["m"]).derive(password.encode())


def argon2_usable(settings):
    try:
        m, t, p = int(settings["m"]), int(settings["t"]), int(settings["p"])
    except (KeyError, TypeError, ValueError):
        return False
    return 1 <= t <= ARGON2_LIMITS["t"] and 1 <= p <= ARGON2_LIMITS["p"] and 8 * p <= m <= ARGON2_LIMITS["m"]


def same(a, b):
    return hmac.compare_digest(a, b)


# Windows: keys wrapped with DPAPI (CryptProtectData), tied to this Windows account.

class _Blob(ctypes.Structure):
    _fields_ = [("size", ctypes.c_uint32), ("data", ctypes.POINTER(ctypes.c_char))]


def _dpapi(data, protect):
    crypt32, kernel32 = ctypes.windll.crypt32, ctypes.windll.kernel32
    buffer = ctypes.create_string_buffer(data, len(data))
    given, result = _Blob(len(data), ctypes.cast(buffer, ctypes.POINTER(ctypes.c_char))), _Blob()
    entropy_bytes = b"FluidMessages Web key"
    entropy_buffer = ctypes.create_string_buffer(entropy_bytes, len(entropy_bytes))
    entropy = _Blob(len(entropy_bytes), ctypes.cast(entropy_buffer, ctypes.POINTER(ctypes.c_char)))
    call = crypt32.CryptProtectData if protect else crypt32.CryptUnprotectData
    # CRYPTPROTECT_UI_FORBIDDEN: never show a prompt.
    if not call(ctypes.byref(given), None, ctypes.byref(entropy), None, None, 0x1, ctypes.byref(result)):
        raise OSError("DPAPI refused")
    try:
        return ctypes.string_at(result.data, result.size)
    finally:
        kernel32.LocalFree(result.data)


def protect_key(key):
    """How a key is written to disk: DPAPI-wrapped on Windows ("dpapi:" hex), otherwise as hex in a 0600 file."""
    if sys.platform == "win32":
        try:
            return "dpapi:" + _dpapi(key, True).hex()
        except (OSError, AttributeError):
            pass
    return key.hex()


def unprotect_key(text):
    text = text.strip()
    if text.startswith("dpapi:"):
        return _dpapi(bytes.fromhex(text[6:]), False)
    return bytes.fromhex(text)


def minisign_verify(public_key, signature, data):
    """Whether signature (a .minisig file's text) is a valid minisign signature of data by public_key (minisign.pub's
    text, or just its Base64 line). Ed25519 from pyca/cryptography; both the plain ("Ed") and the BLAKE2b-prehashed
    ("ED") forms, and the trusted comment's own signature. False whenever anything doesn't check out."""
    import base64
    import binascii
    import hashlib
    try:
        from cryptography.exceptions import InvalidSignature
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey
    except ImportError:
        return False
    try:
        key_line = [line for line in public_key.strip().splitlines() if line and not line.startswith("untrusted comment:")][-1]
        key = base64.b64decode(key_line, validate=True)
        lines = signature.strip().splitlines()
        if len(key) != 42 or key[:2] != b"Ed" or len(lines) != 4 or not lines[2].startswith("trusted comment: "):
            return False
        sig = base64.b64decode(lines[1], validate=True)
        global_sig = base64.b64decode(lines[3], validate=True)
        if len(sig) != 74 or sig[:2] not in (b"Ed", b"ED") or sig[2:10] != key[2:10] or len(global_sig) != 64:
            return False
        verifier = Ed25519PublicKey.from_public_bytes(key[10:])
        message = hashlib.blake2b(data, digest_size=64).digest() if sig[:2] == b"ED" else data
        verifier.verify(sig[10:], message)
        verifier.verify(global_sig, sig[10:] + lines[2][len("trusted comment: "):].encode())
        return True
    except (InvalidSignature, ValueError, binascii.Error, IndexError):
        return False
