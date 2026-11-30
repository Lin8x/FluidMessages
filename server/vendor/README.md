# Vendored libraries

FluidMessages Web serves these two files as they came from npm, so backups (Settings → Storage and devices →
Backups, `settings.js`) can use the same format as the phone. They load only when a backup is saved or opened, are
served from this server (`main.py` FILES, `/vendor/…`), and are cached for offline use (`sw.js`). Nothing is fetched
from anywhere else. Both use WebAssembly; without it the web saves backups with PBKDF2 instead of Argon2id and says
it can't open Argon2id or xz backups.

| File | Package | Version | Used for | License |
| --- | --- | --- | --- | --- |
| `hash-wasm-argon2.umd.min.js` | [hash-wasm](https://www.npmjs.com/package/hash-wasm) `dist/argon2.umd.min.js` | 4.13.0 | Argon2id keys for encrypted backups | MIT |
| `xz-decompress.min.js` | [xz-decompress](https://www.npmjs.com/package/xz-decompress) `dist/package/xz-decompress.min.js` | 0.2.3 | Opening the phone's xz-compressed backups | MIT (with public-domain xz-embedded) |

## Checksums

SHA-256 of the files here:

    acfe11b015852f593aaddc51116f71dc7850e4551e6b34d42c1f88cf39635f03  hash-wasm-argon2.umd.min.js
    a71f8d927bdbbe43f3ae531ae4e00bc21b776e0cccc4e790d57a256ff0700888  xz-decompress.min.js

`hash-wasm-argon2.umd.min.js` is byte for byte the npm file. `xz-decompress.min.js` is the npm file with one final
newline added (the repository's formatting rule); the npm file itself is
`d83649874b6198df07340a88377613ccd2267aebb9f18b3be26c6904a81bac52`.

The npm tarballs matched the registry's published integrity:

    hash-wasm-4.13.0.tgz      sha512-GrWl7wsV46fKIXQZB5ebskLZLAmKL6d9RS0fspCxDeQyjoNu1AfTJTMLPOJyfzaQm0ldFiwFN21/w+sE/kgEFQ==
    xz-decompress-0.2.3.tgz   sha512-O8v6HG8T0PrKBcpyWA13GkSYWFvncwzuzcLx5A7++l3HsE3atmoetXjIxrZ/JV/nbvSZ7WS4+3XvREZuVn+rEA==

To update, download the new tarball from the npm registry, check its integrity, copy the same file here, add a
final newline if it lacks one, update the table and checksums, and run `scripts/backup-format-test`.

## Licenses

### hash-wasm

The package's LICENSE file. Its Argon2 is based on Go's `golang.org/x/crypto/argon2` (BSD-3-Clause), and its BLAKE2b
on the BLAKE2 reference code (CC0 1.0, OpenSSL License, or Apache 2.0, at your option), as its sources say.

```
MIT License

Copyright (c) 2020 Dani Biró

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### xz-decompress

The package declares the MIT license (`package.json`) and ships no separate license file; the file's own header
names its parts: xzwasm © Steve Sanderson (MIT), the fork by Tim Perry / HTTP Toolkit (MIT), xz-embedded by Lasse
Collin and Igor Pavlov (public domain), and walloc © 2020 Igalia, S.L. (MIT). The MIT terms:

```
MIT License

Copyright (c) Steve Sanderson
Copyright (c) Tim Perry
Copyright (c) 2020 Igalia, S.L.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
