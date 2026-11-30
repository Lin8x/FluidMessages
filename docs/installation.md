# Installation

Every way to install FluidMessages, how it updates, and how to remove it. Download links use
`https://github.com/Lin8x/FluidMessages/releases/latest/download/<file>`, so they always fetch the newest version.
Check any download with [verify.md](verify.md).

FluidMessages is two apps:

- **FluidMessages** for Android, your texting app.
- **FluidMessages Web**, the same inbox on a computer or server, for Matrix, XMPP, Email and IRC, and your texts once
  your Android phone is linked.

## Android

| Way | Install | Update | Remove |
|---|---|---|---|
| APK | [`FluidMessages.apk`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages.apk) (most phones) | Settings → About and updates | Uninstall like any app |
| APK, older 32-bit phone | [`FluidMessages-armeabi-v7a.apk`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-armeabi-v7a.apk) | Settings → About and updates | Uninstall like any app |
| APK, emulator or Chromebook | [`FluidMessages-x86_64.apk`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-x86_64.apk) | Settings → About and updates | Uninstall like any app |
| Obtainium | Add `https://github.com/Lin8x/FluidMessages`, APK filter `^FluidMessages-[0-9.]+\.apk$` (older 32-bit phones: `^FluidMessages-[0-9.]+-armeabi-v7a\.apk$`) | Automatic | Uninstall in Obtainium |
| F-Droid | Metadata is in [`docs/fdroid`](fdroid); listing coming soon | | |

Android 13 or newer. Each phone needs the APK for its processor type. `FluidMessages.apk` is for almost every phone
from the last several years (arm64-v8a). If it says "App not installed" or "not compatible", your phone is an older
32-bit one: use `FluidMessages-armeabi-v7a.apk`. The update check in the app downloads the right one by itself.
FluidMessages 0.55 and earlier were one APK for every phone; an older 32-bit phone updating from one of those downloads
`FluidMessages-armeabi-v7a.apk` once by hand.

## Windows (10 and 11, x64)

| Way | Install | Update | Remove |
|---|---|---|---|
| One command | `irm https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.ps1 \| iex` | Run it again | `… -Uninstall` (see the README) |
| Installer | [`FluidMessages-Web-Windows.msi`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows.msi), per user, no administrator | Open a newer .msi | Settings → Apps |
| App | [`FluidMessages-Web-Windows.exe`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows.exe) | Download the new one | Delete it |
| Portable | [`FluidMessages-Web-Windows-portable.zip`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows-portable.zip) | Unzip the new one | Delete the folder |
| Scoop | `scoop bucket add lin8x https://github.com/Lin8x/scoop-bucket` then `scoop install fluidmessages-web` | `scoop update fluidmessages-web` | `scoop uninstall fluidmessages-web` |
| winget | Coming soon: `winget install Lin8x.FluidMessagesWeb` | `winget upgrade` | `winget uninstall` |
| Chocolatey | Coming soon: `choco install fluidmessages-web` | `choco upgrade` | `choco uninstall` |
| Microsoft Store | Coming soon (.msix) | | |

## macOS (Apple silicon and Intel)

| Way | Install | Update | Remove |
|---|---|---|---|
| One command | `curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.sh \| bash` | Run it again | Add `-s -- --uninstall` after `bash` |
| Homebrew | `brew install --cask lin8x/tap/fluidmessages-web` | `brew upgrade --cask fluidmessages-web` | `brew uninstall --cask fluidmessages-web` |
| Disk image | [`FluidMessages-Web-macOS.dmg`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-macOS.dmg) (Apple silicon), [`FluidMessages-Web-macOS-Intel.dmg`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-macOS-Intel.dmg) (Intel) | Settings → About and updates | Drag it to the Trash |

The app isn't notarized by Apple yet; see [self-hosting.md](self-hosting.md#desktop-apps) for the first open.

## Linux (x86-64)

| Way | Install | Update | Remove |
|---|---|---|---|
| One command | `curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.sh \| bash` (no sudo) | Run it again | Add `-s -- --uninstall` after `bash` |
| .deb (Debian, Ubuntu 22.04+) | [`FluidMessages-Web-Linux-amd64.deb`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.deb) | Settings → About and updates | `sudo apt remove fluidmessages-web` |
| .rpm (Fedora, openSUSE) | [`FluidMessages-Web-Linux-x86_64.rpm`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.rpm) | Settings → About and updates | `sudo dnf remove fluidmessages-web` |
| AppImage | [`FluidMessages-Web-Linux-x86_64.AppImage`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.AppImage) | Settings → About and updates | Delete it |
| Tarball | [`FluidMessages-Web-Linux-x86_64.tar.gz`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.tar.gz) | Unpack the new one | Delete the folder |
| Flatpak | [`FluidMessages-Web-Linux-x86_64.flatpak`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.flatpak); Flathub coming soon | `flatpak update` once on Flathub | `flatpak uninstall io.github.Lin8x.FluidMessages` |
| Snap | [`FluidMessages-Web-Linux-amd64.snap`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.snap); Snap Store coming soon | Install the next one | `sudo snap remove fluidmessages-web` |
| Nix | `nix run github:Lin8x/FluidMessages` | `nix flake update` | |
| AUR, COPR, OBS | Packaged in [`deploy/`](../deploy); listings coming soon | Your package manager | Your package manager |

## iPhone and iPad

Apple doesn't let any iPhone app read or send texts, so on iPhone and iPad FluidMessages shows your chats and, through
FluidMessages Web linked to your Android phone, your texts.

- **Web app (no install):** open your FluidMessages Web address in Safari, then **Share → Add to Home Screen**.
- **Native app:** coming soon as `FluidMessages-iOS.ipa` (AltStore or SideStore) and `FluidMessages-iOS-Xcode.zip`
  (build it yourself with Xcode).

## Server (Docker and others)

| Way | Where |
|---|---|
| Docker Compose | [`compose.yaml`](../compose.yaml): `docker compose up -d` |
| `docker run` | See the README's [Self-hosting](../README.md#self-hosting) |
| Portainer | [`deploy/portainer-stack.yml`](../deploy/portainer-stack.yml) |
| Unraid | [`deploy/unraid/fluidmessages-web.xml`](../deploy/unraid/fluidmessages-web.xml) |
| TrueNAS SCALE | [`deploy/truenas/compose.yaml`](../deploy/truenas/compose.yaml) (Install via YAML) |
| CasaOS / ZimaOS | [`deploy/casaos/docker-compose.yml`](../deploy/casaos/docker-compose.yml) (Custom Install) |
| Without Docker | [`FluidMessages-Server.zip`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Server.zip) and `scripts/web-app` |

The image `ghcr.io/lin8x/fluidmessages-web` is for x86-64 and ARM64. Update with `docker compose pull && docker compose up -d`.
Your data stays in the `fluid-data` volume. [Self-hosting guide](self-hosting.md).
