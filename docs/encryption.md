# How FluidMessages encrypts

FluidMessages only uses cryptography from audited libraries: Google's Tink and Bouncy Castle on the phone,
pyca/cryptography (OpenSSL) on FluidMessages Web, and the browser's Web Crypto with hash-wasm for web backups. Every
stored form names its algorithm and settings, so later versions can strengthen them and still read what's here
today. Old data is upgraded the next time it's saved, and backups from every earlier version still restore.

None of this has had a third-party review yet. Until one happens, FluidMessages doesn't call it "audited".

## On the phone

| What | How |
| --- | --- |
| Stored secrets and messages (`e2:`) | XChaCha20-Poly1305 (Tink) with a 32-byte data key. The data key is stored only wrapped by an Android Keystore AES-256-GCM key, in the StrongBox security chip when the phone has one. Older `e1:` values (AES-256-GCM) are still read and sealed again as `e2:` when saved. |
| Chat, kind, and erase passcodes | `a2$memory$passes$lanes$salt$hash`: Argon2id v1.3, 64 MiB, 3 passes, 1 lane (RFC 9106's second recommendation; Java can't spare 256 MiB on most phones). Older PBKDF2 passcodes are checked once more and saved again as Argon2id. |
| Private folder | Its private key is sealed with XChaCha20-Poly1305 under an Argon2id key from the passcode; `vault.kdf` names the settings. Folders locked the older way (PBKDF2, AES-GCM) are locked again the next time they open. |
| Encrypted texts (`FM2:`) | Base64 of a 4-byte key id, then XChaCha20-Poly1305 with `FM2` and the key id as associated data, under Argon2id(shared key, `FluidMessages SMS 2`, 64 MiB, 3 passes, 1 lane). FM1 (AES-256-GCM, PBKDF2) is still read; replies use FM2 once the other person has sent one. |
| Backups (`.fmb`) | FMB2: AES-256-GCM under a fresh Argon2id key per file, with the whole header as associated data. The header records the Argon2id memory, passes, and lanes. The phone uses up to 256 MiB, as much as its memory allows. Encrypted unless you turn it off. FMB1 and every earlier FMB2 still restore. |

## On FluidMessages Web

| What | How |
| --- | --- |
| Server secrets (two-step sign-in keys) | `{"v": 2, "alg": "aes-256-gcm-siv", ...}`, or `aes-256-gcm` where OpenSSL is older than 3.2. The key is a random 32-byte file (0600), wrapped with DPAPI on Windows. Version 1 boxes (HMAC-SHA256 counter mode, from before) are still read. |
| Passwords and privacy codes | Argon2id v1.3, 256 MiB, 3 passes, 1 lane, stored with their settings, one at a time so sign-ins can't use up a small server's memory. Older scrypt and PBKDF2 hashes are checked once more and saved again as Argon2id. |
| The phone link | TLS 1.3 only, to a certificate the phone pins when pairing. OpenSSL 3.5 and newer offer the post-quantum X25519MLKEM768 key exchange by default. |
| Web backups | The same FMB2 format, with Argon2id at 256 MiB (64 MiB in browsers that can't spare it). |
| Updates | The SHA-256 list must match. Once a release key is set in `updates.py`, the list must also carry a valid minisign (Ed25519) signature. |

## Still to come

- Encrypting attachments and the web server's message database at rest.
- Post-quantum hybrid device keys (X25519 with ML-KEM-768) and end-to-end encrypted sync, so the web server stores only ciphertext.
- Signed releases (minisign now, a post-quantum signature later).
