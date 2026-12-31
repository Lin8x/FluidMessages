<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.png">
  <img src="docs/images/logo.png" width="112" height="112" alt="FluidMessages logo">
</picture>

# FluidMessages

**Take your messages back.**

A free messaging app with no ads, no tracking, and no big company in the middle.<br>Better texting on Android. Private chat on every device.

**8 ways to message, in one inbox:**<br>
💬 Texts (SMS) · 🖼️ Picture messages (MMS) · 🟦 Matrix · 🟢 XMPP · ✉️ Email · #️⃣ IRC · 🔹 Telegram · 📡 Nearby (no internet or signal)<br>
<sub>RCS is a preview until carriers support it. Telegram isn’t an open standard, so it may stop working until an update; Secret Chats are on the phone only.</sub>

<a href="https://github.com/Lin8x/FluidMessages/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Lin8x/FluidMessages?label=release&color=3bb85f&style=for-the-badge"></a> <a href="LICENSE"><img alt="Free and open source" src="https://img.shields.io/badge/free-open%20source-7b4fe0?style=for-the-badge"></a> <img alt="No ads, no tracking" src="https://img.shields.io/badge/no%20ads-no%20tracking-ff2d55?style=for-the-badge"><br><a href="https://github.com/Lin8x/FluidMessages/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Lin8x/FluidMessages/total?label=downloads&style=flat-square"></a> <a href="https://github.com/Lin8x/FluidMessages/actions/workflows/android.yml"><img alt="Tests" src="https://img.shields.io/github/actions/workflow/status/Lin8x/FluidMessages/android.yml?label=tests&style=flat-square"></a> <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/github/license/Lin8x/FluidMessages?style=flat-square"></a>

<br>

<a href="#android"><img src="docs/images/get-android.svg" height="56" alt="Get it for Android"></a> <a href="#windows"><img src="docs/images/get-windows.svg" height="56" alt="Get it for Windows"></a> <a href="#mac"><img src="docs/images/get-mac.svg" height="56" alt="Get it for Mac"></a><br><a href="#linux"><img src="docs/images/get-linux.svg" height="56" alt="Get it for Linux"></a> <a href="#iphone-and-ipad"><img src="docs/images/get-iphone.svg" height="56" alt="Use it on iPhone or iPad"></a> <a href="#self-hosting"><img src="docs/images/get-docker.svg" height="56" alt="Run it with Docker"></a><br><a href="https://github.com/Lin8x/FluidMessages/releases"><img src="docs/images/get-releases.svg" height="56" alt="All releases and downloads"></a>

</div>

<br>

<p align="center">
  <img src="docs/images/card-1.webp" width="32%" alt="All your chats, one inbox. Texts, email, Matrix and more, side by side.">
  <img src="docs/images/card-2.webp" width="32%" alt="Pick a day, take a vote. Polls, plans and games, right in the chat.">
  <img src="docs/images/card-3.webp" width="32%" alt="On your computer too. The same chats, with a real keyboard.">
  <br><sub>FluidMessages Web at phone and computer size, with its made-up sample chats.</sub>
</p>

**Contents:** [Overview](#what-is-fluidmessages) · [Features](#features) · [Who can read it?](#who-can-read-your-messages) · [Your friends](#your-friends-dont-need-the-app) · [Good to know](#good-to-know) · [Installation](#installation) ([Android](#android) · [Windows](#windows) · [Mac](#mac) · [Linux](#linux) · [iPhone and iPad](#iphone-and-ipad) · [Docker](#self-hosting)) · [Why I made this](#why-i-made-this) · [Building from source](#building-from-source) · [Verifying downloads](#verifying-downloads) · [Self-hosting](#self-hosting) · [Documentation](#documentation) · [Contributing](#contributing) · [Security](#security) · [License](#license)

<br>

# What is FluidMessages?

One person in the group chat has an Android phone, so the whole chat turns green. Hearts show up as the words *Loved “Movie at 8?”*, and sooner or later somebody says it: *“Just get an iPhone.”*

The phone was never the problem. Apple and Google each keep their best features for their own app, so the good parts break when a message goes from one to the other. Your texts are stuck there too. They live in the app your phone came with, and when you switch phones they may not come along.

FluidMessages takes over from that app on Android. You keep your number, your friends and your old texts. Hearts are hearts again, every chat shows you who could read it, and a backup locked with your password brings it all back on your next phone. People on Matrix, XMPP, email and IRC land in the same inbox, and you can reach them from a computer or an iPhone even if you've never owned an Android phone.

<p align="center">
  <img src="docs/images/fm-green.svg" width="600" alt="A group chat on an iPhone. iPhone friends are blue. Sam, on Android, is green. Sam’s reaction shows up as the sentence Laughed at, and a friend says ugh, green bubble.">
</p>

<p align="center">
  <img src="docs/images/web-app.png" width="860" alt="FluidMessages on a computer: the inbox on the left, and a chat with Maya Chen with a link to a café, a thumbs-up on a message and a red open lock under Maya's name. Made-up names.">
  <br><sub>FluidMessages on a computer. The people are made up.</sub>
</p>

<br>

# Features

<p align="center">
  <img src="docs/images/fm-devices.svg" width="600" alt="One FluidMessages inbox gathers texts (SMS) and open chat services: Matrix, XMPP, Email, and IRC. The same inbox shows on an Android phone and on a computer, with a lock on every chat. The Android phone sends your texts. A computer, iPhone, or iPad gets the chat services on its own, and texts too if you link your Android phone.">
</p>

<table>
<tr>
<td width="50%" valign="top"><h3>💬 Text like normal</h3>Same number, same friends, same old texts.</td>
<td width="50%" valign="top"><h3>📥 Use one inbox</h3>Texts, email, Matrix and more.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>❤️ Get real hearts</h3>No more “Loved your text” messages.</td>
<td width="50%" valign="top"><h3>📊 Vote and make plans</h3>Polls, events and games, right in the chat.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>🔒 See who can read it</h3>Every chat has a lock you can check.</td>
<td width="50%" valign="top"><h3>💾 Keep your texts</h3>A locked backup brings them back.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>📡 Lose signal, keep talking</h3>Reach friends close by with no internet.</td>
<td width="50%" valign="top"><h3>💻 Type on your computer</h3>Link your phone and text from there.</td>
</tr>
</table>

<details>
<summary><b>See every feature</b></summary>
<br>

**Messages**
- Texts (SMS) and picture messages (MMS) on Android, plus Matrix, XMPP, Email, IRC and Telegram
- Replies, reactions, forwarding and polls, in texts and on every service it supports
- Fix a typo after you send, blur a message until your friend taps it, and add effects like confetti and fireworks
- Voice messages, voice and video calls, meeting links, and communities with many rooms
- A photo editor with crop, filters, drawing and stickers
- Mute a chat for an hour, a day or for good, and keep spam and unknown senders out of your way
- Eight themes, each in light and dark, with your own colors, wallpapers and sounds, even for one chat

**Privacy**
- **App lock:** opens only with your fingerprint or code
- **Hidden folder:** private chats vanish from your inbox until you unlock them
- **Decoy code:** a second code opens a harmless pretend inbox, for when someone makes you unlock your phone
- **Emergency erase:** a special code quietly wipes everything
- **Disappearing messages:** messages delete themselves after an hour, a day or a week

**Backups and devices**
- Backups of your texts, photos and settings to your phone, your own computer or a cloud like Google Drive, on a schedule
- Your texts on your computer when you link your Android phone, marked read on both

[Everything it can do, in detail →](docs/features.md)

</details>

<br>

# Who can read your messages?

A normal text is like a postcard. Your phone company can read it, and so can anyone who breaks in along the way. That isn't a made-up fear: in 2024, hackers got into big U.S. phone companies, and the FBI [told people to use encrypted messages](https://www.npr.org/2024/12/17/nx-s1-5223490/text-messaging-security-fbi-chinese-hackers-security-encryption) instead.

Most texting apps never bring this up. FluidMessages puts a lock on every chat:

<p align="center">
  <img src="docs/images/fm-locks.svg" width="600" alt="Three locks. Green: only you and the other person can read it. Yellow: protected on the way, but the service could read it. Red open lock: a text (SMS), which your phone carrier could read.">
</p>

If your friend has FluidMessages too, you can lock your texts to each other, and they turn green.

<br>

# Your friends don't need the app

<p align="center">
  <img src="docs/images/fm-friends.svg" width="600" alt="You send a poll from FluidMessages. Your friend, on any phone with no app, gets a normal text that says Pizza or tacos, reply 1 for Pizza, reply 2 for Tacos. They reply 1 and your poll counts the vote.">
</p>

Send a poll to someone without FluidMessages and they get a normal text: *“Reply 1 for Pizza. Reply 2 for Tacos.”* They text back **1**, and your poll counts the vote.

<br>

# Good to know

| Your device | Chat services | Texts |
|---|:---:|:---:|
| 🤖 Android phone | ✅ | ✅ |
| 🪟 Windows, 🍎 Mac, 🐧 Linux | ✅ | ✅ if you link an Android phone |
| 📱 iPhone, iPad (in the browser) | ✅ | ✅ if you link an Android phone |

- **It can't open WhatsApp or iMessage.** The companies that own them don't let other apps in.
- **There's no iPhone texting app.** Apple doesn't let anyone else make one.
- **It doesn't do RCS chats yet.** That's the newer texting in Google Messages. If you have it on, turn it off there before you switch, so no messages get stuck.
- **Linking a computer takes some setup.** The app walks you through it. The phone app works fine on its own.
- **Nearby is on Android only,** and it's off until you turn it on.

Want the longer story, with pictures? Read [FluidMessages, explained](docs/explained.md), or [what still works without internet](docs/offline-guide.md).

<br>

<a id="get-it"></a>

# Installation

Free. No account. No ads. Pick your device to see the ways to install it.

<p align="center">
  <a href="#android"><img src="docs/images/get-android.svg" height="60" alt="Get it for Android"></a>
  <a href="#windows"><img src="docs/images/get-windows.svg" height="60" alt="Get it for Windows"></a>
  <a href="#mac"><img src="docs/images/get-mac.svg" height="60" alt="Get it for Mac"></a>
  <a href="#linux"><img src="docs/images/get-linux.svg" height="60" alt="Get it for Linux"></a>
  <a href="#iphone-and-ipad"><img src="docs/images/get-iphone.svg" height="60" alt="Use it on iPhone or iPad"></a>
  <a href="#self-hosting"><img src="docs/images/get-docker.svg" height="60" alt="Run it with Docker"></a>
</p>

<p align="center">
  <a href="https://github.com/Lin8x/FluidMessages/releases"><img src="docs/images/get-releases.svg" height="60" alt="All releases and downloads"></a>
</p>

## Android

For Android 13 or newer. Pick one:

<p align="center">
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages.apk"><img src="docs/images/get-github.svg" height="60" alt="Download the APK from GitHub"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22org.fluidmessages%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FLin8x%2FFluidMessages%22%2C%22author%22%3A%22Lin8x%22%2C%22name%22%3A%22FluidMessages%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22%5EFluidMessages-%5B0-9.%5D%2B%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D"><img src="docs/images/badge-obtainium.png" height="60" alt="Get it on Obtainium"></a>
</p>

- **From GitHub:** download `FluidMessages.apk` on your phone, open it, and tap **Install**. If your phone asks, allow installs from your browser. FluidMessages checks for updates itself in **Settings → About and updates**, and gets the right one for your phone.

<details>
<summary><b>Older phones, Chromebooks and Obtainium</b></summary>
<br>

- **Which APK?** `FluidMessages.apk` fits almost every phone. If your phone says "App not installed", it's an older 32-bit phone: get [`FluidMessages-armeabi-v7a.apk`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-armeabi-v7a.apk) instead. [`FluidMessages-x86_64.apk`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-x86_64.apk) is for emulators and some Chromebooks.
- **With Obtainium:** Obtainium installs FluidMessages from GitHub and keeps it up to date for you. With Obtainium on your phone, tap **Get it on Obtainium**. That button opens a page on Obtainium's own website, which has ads and analytics. To skip it, open Obtainium, tap **Add app**, paste `https://github.com/Lin8x/FluidMessages`, and set **Filter APKs by regular expression** to `^FluidMessages-[0-9.]+\.apk$` (on an older 32-bit phone, `^FluidMessages-[0-9.]+-armeabi-v7a\.apk$`).

</details>

Then the app helps you make it your texting app. You can switch back any time.

- On Android 15, if that last step is blocked: **Settings → Apps → FluidMessages → ⋮ → Allow restricted settings**.
- Coming from an iPhone? Turn off iMessage on it first (**Settings → Apps → Messages**), or texts from iPhone friends can get lost.

## Windows

For Windows 10 or 11. Pick one:

<p align="center">
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows.exe"><img src="docs/images/get-github.svg" height="60" alt="Download the .exe from GitHub"></a>
  <a href="#windows-command"><img src="docs/images/get-command.svg" height="60" alt="Install with one command"></a>
</p>

- **From GitHub:** download `FluidMessages-Web-Windows.exe` and open it. Windows may warn you the first time. [Here's what to do.](docs/self-hosting.md#desktop-apps)
- <a id="windows-command"></a>**With one command:** open PowerShell and paste this. It checks the download first, puts FluidMessages Web in your Start menu, and needs no administrator. Run it again to update.

  ```powershell
  irm https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.ps1 | iex
  ```

  To remove it: `& ([scriptblock]::Create((irm https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.ps1))) -Uninstall`

<details>
<summary><b>More ways to install on Windows</b></summary>
<br>

- **Installer (.msi):** [`FluidMessages-Web-Windows.msi`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows.msi) installs it for you only (no administrator), with a Start menu entry. Open a newer one to update; remove it in **Settings → Apps**.
- **Portable:** [`FluidMessages-Web-Windows-portable.zip`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Windows-portable.zip). Unzip it anywhere, even a USB drive, and open **FluidMessages Web.exe**. Nothing is installed.
- **With Scoop:** `scoop bucket add lin8x https://github.com/Lin8x/scoop-bucket`, then `scoop install fluidmessages-web`. Update with `scoop update fluidmessages-web`; remove with `scoop uninstall fluidmessages-web`.
- **winget and Chocolatey:** coming soon (`winget install Lin8x.FluidMessagesWeb`, `choco install fluidmessages-web`).
- **Microsoft Store:** coming soon.

</details>

## Mac

For Macs with Apple silicon (M1 or newer) or Intel. Pick one:

<p align="center">
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-macOS.dmg"><img src="docs/images/get-github.svg" height="60" alt="Download the .dmg from GitHub"></a>
  <a href="#homebrew"><img src="docs/images/get-homebrew.svg" height="60" alt="Install with Homebrew"></a>
  <a href="#mac-command"><img src="docs/images/get-command.svg" height="60" alt="Install with one command"></a>
</p>

- **From GitHub:** download `FluidMessages-Web-macOS.dmg` (Apple silicon) or [`FluidMessages-Web-macOS-Intel.dmg`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-macOS-Intel.dmg) (Intel), open it, and drag **FluidMessages Web** to **Applications**. Your Mac may warn you the first time. [Here's what to do.](docs/self-hosting.md#desktop-apps)
- <a id="homebrew"></a>**With Homebrew:** open Terminal and paste this:

  ```bash
  brew install --cask lin8x/tap/fluidmessages-web
  ```

  To update: `brew upgrade --cask fluidmessages-web`. To remove it: `brew uninstall --cask fluidmessages-web`.
- <a id="mac-command"></a>**With one command:** open Terminal and paste this. It checks the download first and installs the app in Applications. Run it again to update.

  ```bash
  curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.sh | bash
  ```

  To remove it, add `-s -- --uninstall` after `bash`.

## Linux

For 64-bit PCs (x86_64). On a Linux phone or another ARM device, open **Linux phones and ARM computers** below. Pick one:

<p align="center">
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.deb"><img src="docs/images/get-deb.svg" height="60" alt="Download the .deb for Debian or Ubuntu"></a>
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.rpm"><img src="docs/images/get-rpm.svg" height="60" alt="Download the .rpm for Fedora or openSUSE"></a>
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.AppImage"><img src="docs/images/get-appimage.svg" height="60" alt="Download the AppImage for any Linux"></a>
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.snap"><img src="docs/images/get-snap.svg" height="60" alt="Download the .snap file"></a>
  <a href="https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.flatpak"><img src="docs/images/get-flatpak.svg" height="60" alt="Download the .flatpak file"></a>
  <a href="#linux-command"><img src="docs/images/get-command.svg" height="60" alt="Install with one command"></a>
</p>

- **From GitHub:** pick your file above, or see the exact steps below.
- <a id="linux-command"></a>**With one command:** paste this in a terminal. It checks the download first, adds FluidMessages Web to your app menu, and needs no sudo. Run it again to update.

  ```bash
  curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidMessages/main/install.sh | bash
  ```

  To remove it, add `-s -- --uninstall` after `bash`.
- **From an app store:** coming soon. Snap Store, Flathub, AUR, Fedora COPR and openSUSE are packaged and waiting to be published.

<details>
<summary><b>Steps for each file (.deb, .rpm, AppImage, Snap, Flatpak, Nix)</b></summary>
<br>

- **Debian or Ubuntu** (22.04 and newer): [`FluidMessages-Web-Linux-amd64.deb`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.deb), then `sudo apt install ./FluidMessages-Web-Linux-amd64.deb`
- **Fedora or openSUSE:** [`FluidMessages-Web-Linux-x86_64.rpm`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.rpm), then `sudo dnf install ./FluidMessages-Web-Linux-x86_64.rpm` (or `sudo zypper install` on openSUSE)
- **Any other Linux:** [`FluidMessages-Web-Linux-x86_64.AppImage`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.AppImage). Allow it to run (right-click → **Properties → Allow executing**, or `chmod +x` it), and open it.
- **Snap:** [`FluidMessages-Web-Linux-amd64.snap`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-amd64.snap), then `sudo snap install --dangerous ./FluidMessages-Web-Linux-amd64.snap`. `--dangerous` is needed because the file doesn't come from the Snap Store, and it won't update itself; install the next version the same way.
- **Any Linux, no install:** [`FluidMessages-Web-Linux-x86_64.tar.gz`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.tar.gz). Unpack it and run `./fluidmessages-web`.
- **Nix or NixOS:** `nix run github:Lin8x/FluidMessages`
- **Flatpak:** [`FluidMessages-Web-Linux-x86_64.flatpak`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-x86_64.flatpak), then `flatpak install --user ./FluidMessages-Web-Linux-x86_64.flatpak`. Flatpak offers to add Flathub for the runtime it needs. It won't update itself until it's on Flathub; install the next version the same way.

</details>

<details>
<summary><b>Linux phones and ARM computers</b></summary>
<br>

**Linux phones and ARM computers** (PinePhone, Librem 5, postmarketOS, Mobian, Raspberry Pi, ARM laptops): the same files are built for ARM64. On a phone, FluidMessages Web shows its phone layout, and it appears in Phosh's app list.

- **Debian, Mobian or Ubuntu:** [`FluidMessages-Web-Linux-arm64.deb`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-arm64.deb), then `sudo apt install ./FluidMessages-Web-Linux-arm64.deb`
- **Fedora:** [`FluidMessages-Web-Linux-aarch64.rpm`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-aarch64.rpm)
- **Flatpak (postmarketOS and any other):** [`FluidMessages-Web-Linux-aarch64.flatpak`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-aarch64.flatpak), then `flatpak install --user ./FluidMessages-Web-Linux-aarch64.flatpak`
- **AppImage or no install:** [`FluidMessages-Web-Linux-aarch64.AppImage`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-aarch64.AppImage) or [`FluidMessages-Web-Linux-aarch64.tar.gz`](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Web-Linux-aarch64.tar.gz)
- **With one command, Nix, or the AUR:** the same as above; they pick ARM64 by themselves.
- It opens in Chromium, so install Chromium first if your phone doesn't have it.

</details>

On a computer, link your Android phone in **Settings → Phone and other devices** to see your texts there too.

## iPhone and iPad

Apple doesn't let any iPhone app read or send texts (SMS), so on iPhone and iPad FluidMessages shows your chats and, through FluidMessages Web on a computer linked to your Android phone, your texts.

- **As a web app, no install:** run FluidMessages Web on a computer at home, open its address in Safari, and tap **Share → Add to Home Screen**. Alerts only come while it is open.
- **A native app:** coming soon, as an `.ipa` for AltStore or SideStore and as an Xcode project you can build yourself. TestFlight and the App Store come later.

## Updating and uninstalling

- **Android:** **Settings → About and updates**, or Obtainium. Uninstall like any app; make a backup first if you want your texts.
- **Computer:** FluidMessages Web checks for updates in **Settings → About and updates**, and updates itself with one click when it can (AppImage, .deb, .rpm, the server download). Otherwise it shows the one command for your package manager. Each section above says how to remove it. Your messages stay in your user folder when you uninstall.

<br>

# Why I made this

I made FluidMessages because I was tired of being the green bubble, and tired of a phone maker deciding how I talk to my friends. I looked for an app that fixed texting, kept my messages private and worked on all my devices, and I couldn't find one. So I built it. ([Privacy policy](docs/privacy.md))

In 2022 a man told Tim Cook that he couldn't send his mum certain videos, because he had an iPhone and she didn't, and asked if Apple would fix it. Cook's answer was ["Buy your mom an iPhone."](https://www.npr.org/2022/09/08/1121756012/iphone-android-text-message-green-blue-tim-cook) Apple had already talked about this in private. Years before, one of its executives [wrote in an email](https://www.theverge.com/2021/4/9/22375128/apple-imessage-android-eddy-cue-emails-epic-deposition) that putting iMessage on Android would make it easier for iPhone families to give their kids Android phones. The green bubble was a decision, and it sells iPhones.

Samsung does its own version of this. It ran ads making fun of Apple for taking away the headphone jack, and when it took away its own, it [quietly took the ads down](https://appleinsider.com/articles/19/08/08/samsung-removes-ads-mocking-apple-after-removing-headphone-jack).

After a while you see it everywhere. Your phone or your app won't do some ordinary thing, and you assume it must be hard. Usually it isn't. Somebody worked out that they'd make more money if you couldn't. That bothers me, because tech is the one place where a person with an idea can make almost anything, and most people only ever get to see the fences. You should have some of that freedom too.

So I want there to be free, open source versions of the apps we use every day. They should be safe, with all the code out in the open so anyone can check it. You should be able to back them up, and they should feel good enough that you'd put them on your mum's phone. I build them with AI because that's the quickest way for me to get an app to that point, keep it free, and still add the things people ask for. If something is missing or broken, [tell me](https://github.com/Lin8x/FluidMessages/issues).

If you'd like to help me keep going, you can [support me on PayPal](https://paypal.me/parprogrammer) (@parprogrammer). The apps stay free either way.

<br>

# Building from source

```sh
./scripts/setup.sh          # tools and libraries (Android SDK, JDK 17, Python 3.10+)
./scripts/doctor.sh         # checks your setup and says how to fix anything missing
./scripts/dev.sh            # FluidMessages Web at http://localhost:8080, restarting on changes
./scripts/build.sh android  # or: server, docker, linux, macos, windows, ios, ios-xcode, all
./scripts/test.sh           # all the tests
```

More in [docs/building.md](docs/building.md) and [docs/development.md](docs/development.md).

# Verifying downloads

Every release has `SHA256SUMS.txt` with the SHA-256 of every file, signed with minisign and OpenPGP (`SHA256SUMS.txt.minisig` and `.asc`, public keys `minisign.pub` and `fluidmessages-release.asc` in this repository), an SBOM, and a Docker image signed with cosign. On Android, **Settings → About and updates** shows whether your copy matches the official signing key. [How to check any download →](docs/verify.md)

# Self-hosting

Run FluidMessages Web on your own machine or home server and open it from any device's browser. It works on its own for Matrix, XMPP, Email, and IRC, and a linked Android phone adds your texts. It runs anywhere Docker does, even a Raspberry Pi (x86-64 and ARM64).

```sh
docker compose up -d
```

Or without Compose:

```sh
docker run -d --name fluidmessages -p 127.0.0.1:8080:8080 -p 127.0.0.1:8081:8081 \
  -e FLUID_LOCAL_ONLY=1 -v fluid-data:/data --restart unless-stopped ghcr.io/lin8x/fluidmessages-web:latest
```

Open <http://localhost:8080>. On that computer it opens straight into a short welcome, with no password or code. To use it from other devices or link your phone, open **Settings → Phone and other devices**. Health checks: `/healthz` and `/readyz`.

Ready-made setups: [Portainer](deploy/portainer-stack.yml), [Unraid](deploy/unraid/fluidmessages-web.xml), [TrueNAS SCALE](deploy/truenas/compose.yaml), [CasaOS](deploy/casaos/docker-compose.yml), and the [server download](https://github.com/Lin8x/FluidMessages/releases/latest/download/FluidMessages-Server.zip). [Full self-hosting guide →](docs/self-hosting.md) (HTTPS with Caddy, nginx or Traefik, linking your phone, and installing it as an app)

# Documentation

| | |
|---|---|
| 📖 [Features](docs/features.md) | Everything the app can do. |
| 💬 [FluidMessages, explained](docs/explained.md) | Green bubbles, locks, backups and more, with pictures. |
| 📦 [Installation](docs/installation.md) | Every way to install, update and remove it. |
| 🏠 [Self-hosting](docs/self-hosting.md) | Docker, Portainer, HTTPS, and desktop apps. |
| 🧱 [Build from source](docs/building.md) | Build steps for the app and FluidMessages Web. |
| 🛠️ [Development](docs/development.md) | Testing and releasing. |
| 🔌 [REST API](docs/api.md) | Script against FluidMessages Web. |
| ✅ [Verifying downloads](docs/verify.md) | Checksums, signatures and the SBOM. |
| 🛡️ [Privacy policy](docs/privacy.md) | What the app sends, and where. |
| 📝 [Changelog](CHANGELOG.md) | What changed in each version. |

Built with <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-7F52FF?logo=kotlin&logoColor=white"> <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white"> <img alt="Python" src="https://img.shields.io/badge/Python-3776AB?logo=python&logoColor=white"> <img alt="Docker" src="https://img.shields.io/badge/Docker-2496ED?logo=docker&logoColor=white"> <img alt="Matrix" src="https://img.shields.io/badge/Matrix-000000?logo=matrix&logoColor=white"> <img alt="XMPP" src="https://img.shields.io/badge/XMPP-002B5C?logo=xmpp&logoColor=white">

# Contributing

Everyone is welcome, and you don't have to write code to help.

| | |
|---|---|
| 🐛 **Report a bug** | [Open an issue](https://github.com/Lin8x/FluidMessages/issues/new) with what you did and what happened. |
| 💡 **Suggest an idea** | [Open an issue](https://github.com/Lin8x/FluidMessages/issues/new) and tell us what you'd like. |
| 📱 **Test on your phone** | Try new releases and tell us what works on your phone and carrier. |
| 🧑‍💻 **Write code** | Fix a bug or build a feature, then open a pull request. |

Fork the repo, run `./scripts/setup.sh`, make your change, run `./scripts/test.sh`, and open a pull request (add a screenshot for screen changes). Please use made-up names and messages in screenshots and tests. Read [CONTRIBUTING.md](CONTRIBUTING.md) and the [code of conduct](CODE_OF_CONDUCT.md).

# Security

Found a security problem? Please report it privately, as described in [SECURITY.md](SECURITY.md). FluidMessages has no telemetry and no crash reporting.

# License

FluidMessages is free and open source under the [Apache License 2.0](LICENSE).

<div align="center">
<br>
<img src="docs/images/logo.png" width="40" alt=""><br>
<sub>Made with 💙 for everyone tired of the walls.</sub>
</div>
