# Changelog

Every release of FluidMessages (the Android app) and FluidMessages Web, newest first. Versions follow
[semantic versioning](https://semver.org); downloads are on each [release page](https://github.com/Lin8x/FluidMessages/releases).
`scripts/release` adds each new version here from its release notes.

## Unreleased

## 0.82.5 (2026-12-31)

FluidMessages Web on a computer has the phone app's tab bar under the chat list: Calls, Messages, and Settings with their names under the icons, instead of three tiny buttons at the top.

## 0.82.4 (2026-12-31)

Service tags are colored again: small outlined labels in each service's color (RCS, SMS, Matrix, XMPP, Email, IRC, Automated), the same on the phone and the web.

## 0.82.3 (2026-12-31)

Back to the 0.81 layout on the phone and the web, now in Inter: full-size Chats and Communities, the service and lock under each chat's name, the via chip over the box, and the roomier inbox rows.

## 0.82.2 (2026-12-31)

The service, members, lock, connection, and Tor marks are back under the chat's name, the "via RCS" chip is back over the message box, and inbox rows list every service a chat uses again.

## 0.82.1 (2026-12-30)

Chats and Communities are back as a switch right under search, where they were, instead of tucked in the Filters menu.

## 0.82.0 (2026-12-30)

Looks and feels much more like iOS Messages: the Inter typeface with Apple's spacing, iOS sizes for bubbles, rows, the search field, and the message box, a cleaner inbox (search right under the title, Chats and Communities in Filters), a header with just the photo and name, group names above the bubbles, frameless photos, and Send later and the send method in the + menu. Every feature is still there.

## 0.81.0 (2026-12-30)

Even closer to iOS Messages, with every feature kept: press and hold a message to blur the chat and react or pick an action, swipe right to reply and left to see times, replies drawn as quoted bubbles, iOS-style bubble tails, a title that folds as you scroll, inbox swipes to pin, mute, archive, or mark read, chats that slide in and out, and a cleaner message box.

## 0.80.0 (2026-12-30)

A fresh look with the feel of Messages: pinned chats as big circles above your chats, a centered chat header, bubble tails at the end of each run, a slimmer message box, and new messages that spring in. New soft sounds: a gentle swoosh when you send and a two-note chime when a message arrives (the earlier ones stay as Classic). Every feature is still here.

## 0.79.0 (2026-12-30)

Merge chats that are the same person: several numbers, a number and a Matrix, Telegram, or email address, or a chat split by mistake. FluidMessages suggests chats with the same saved name and asks before merging; any chat's details have Merge with another chat and Unmerge. A merged chat replies the way they last wrote, and you can switch it. Merges sync with FluidMessages Web.

## 0.78.0 (2026-12-29)

One number, one chat: 954 555 0100 and +1 954 555 0100 are now the same conversation, on the phone and FluidMessages Web, so messages and pictures no longer seem to go missing in a second copy. Every picture in a picture message now arrives, senders without a number (businesses, email) come through, and a picture message that can't be opened says so.

## 0.77.0 (2026-12-29)

Copy someone's number or username from their contact details with one tap. Press and hold a number for Message, Call, Email, or Map. Chats with someone not in your contacts now show their number or username there too.

## 0.76.0 (2026-12-21)

Easier pairing with FluidMessages Web: Add a computer finds it on your Wi-Fi by itself, or scan its QR code (always shown now) or type its pairing code. Several phones can stay connected. Turn on Reach this computer from anywhere on the computer to sync over any network through Tor. If the computer's address changes, your phone finds it again. On tablets, foldables, and wide or landscape screens, the chat list now sits beside the open chat.

## 0.75.0 (2026-12-16)

Faster sync with FluidMessages Web: texts you get, send, read, or answer from a notification now show on the web within seconds when the Sync schedule is Instantly, instead of at the next background sync. After switching between Wi-Fi and mobile data, the connection comes back right away.

## 0.74.0 (2026-12-13)

FluidMessages Web's icon now has rounded corners like iPhone apps, in the desktop app and when installed from the browser. On the web, Settings → Privacy → Tab name and icon now offers the dark Keyhole icon too.

## 0.73.0 (2026-12-13)

The app icon no longer switches to the dark version in dark mode. Choose light or dark yourself in Settings → Privacy → App icon and name, next to the everyday-app disguises.

## 0.72.0 (2026-12-13)

New app icon: a white message bubble with a keyhole, on blue. In dark mode it switches to a blue bubble on black. FluidMessages Web, the desktop app, and the website use it too.

## 0.71.0 (2026-12-06)

Sync schedule in Settings → FluidMessages Web (and Battery and sync): choose how often this phone syncs while FluidMessages is closed (Instantly, every minute, 5 minutes, 15 minutes, an hour, any custom number of seconds, minutes, or hours, or only while open) and while it's open. Plus Sync on mobile data. Under 15 minutes it keeps running with the Staying connected notification.

## 0.70.0 (2026-12-06)

Security and sign-in codes get a Copy button on their notification and under the message, on the phone and on FluidMessages Web. FluidMessages Web has Settings → Sync and memory: memory use, how often it checks, and keeping the desktop app running in the background.

## 0.69.0 (2026-12-06)

Fixed chats on FluidMessages Web that stopped showing messages at a text with a map link (and didn't highlight in the list). Pictures, videos and voice messages load only as you scroll to them and are kept within a memory budget, so the web app uses less memory.

## 0.68.0 (2026-12-06)

Texts you read on FluidMessages Web are marked read on your phone too, and their notifications go away, within seconds while the phone is connected.

## 0.67.0 (2026-12-06)

Chats on FluidMessages Web open at the newest message and stay there while photos and previews load, also after the Calls tab or Settings. Long chats draw only their newest messages, with Show earlier messages at the top, so the web app uses much less memory. The desktop app's window starts with fewer background browser features.

## 0.66.0 (2026-12-06)

- Texts written on the web go out in seconds: the phone keeps a quiet connection open (you can turn it off).
- Photos and videos show on the web as blurred previews; the full file loads when you tap it.
- Test connection on the web stops waiting after 45 seconds and offers Try again or pairing again.
- Less lag: unchanged syncs aren't sent again, and the web only downloads what changed.

## 0.65.0 (2026-12-06)

- Sync to as many computers and servers as you like, such as a desktop and one in Docker. Each gets your texts, photos, and calls, so losing one loses nothing.
- A full-screen list with search, filters, sort, select, and Test all.
- Test connection on the phone and the web checks each step and says what to fix.
- FluidMessages Web servers can keep copies of each other.

## 0.64.0 (2026-12-06)

- Photos and videos from your phone's picture messages now show on FluidMessages Web, grouped into sets.
- Your phone's calls and contact photos show on the web.
- Texts scheduled on the web show in their chat as Scheduled until your phone sends them.
- Backups include all picture and internet messages, files up to 5 MB, call history, and disappearing timers. Restoring again fills in missing photos.

## 0.63.0 (2026-12-06)

- Replying to or forwarding a photo, video, or file now names it by kind, when it was sent, and its file name, like "Photo · Dec 6, 2026, 9:41 AM · IMG_2041.jpg". A set is named by its count, like "3 photos · Dec 6, 2026, 9:41 AM".
- The menu you get by holding a photo, video, or set now opens where you pressed, and always stays on screen.

## 0.62.0 (2026-12-06)

- Press and hold a photo, video, or set of them for the same menu as any message: reactions, Reply, Forward, Copy, Save, Share, Message details, Mark unread, and Delete. On a set, Forward, Save, Share, and Delete cover every photo and video in it.
- Show one by one can be undone: hold any photo from that set and choose Show as a set.

## 0.61.0 (2026-12-06)

- Photos and videos sent in the same minute show as one set in the chat: two side by side, three as one big and two small, four or more as a grid with +N. Tap any to flip through them all. This works for ones you receive too.
- Swipe up on a photo or video, or tap Info, to see its status, when and how it was sent, and its file name, size, dimensions, length, and when it was taken.
- Message details now show the time, status, what the message was sent with, and whether it's encrypted. For a set, they list each photo or video with its own status.

## 0.60.0 (2026-12-06)

- Send several photos at once: pick up to 30 in Gallery. They wait in a numbered row above the message box, where you can edit or remove any of them or add more. Send sends each as its own message, in order, with your text on the first. One photo works the same as before.
- FluidMessages Web takes several photos at once too: from the file picker, by pasting, or by dragging them in.

## 0.59.0 (2026-12-02)

- Stronger encryption on your phone: stored messages and secrets now use XChaCha20-Poly1305, with the key kept in your phone's StrongBox security chip when it has one. Chat and private folder passcodes now use Argon2id. Older data is upgraded the next time it's saved.
- Encrypted texts can use the new FM2 format. FluidMessages reads it now and replies with it once the other person sends one.
- Backups use more memory (up to 256 MiB) to protect their password. A strength meter shows how hard your backup password is to guess.
- FluidMessages Web stores passwords with Argon2id and its secrets with AES-256-GCM-SIV, only talks to your phone over TLS 1.3, and has a strength meter for new passwords.

## 0.58.1 (2026-12-01)

- FluidMessages Web and the desktop apps give text more room: lines no longer sit too close together, and the Chats and Communities switch no longer touches the Messages title.

## 0.58.0 (2026-12-01)

- Map links open in any maps app: a Google Maps, Apple Maps, OpenStreetMap, Waze, or geo: link (or plain coordinates) shows a card with Open in buttons. Hold a button to copy that app's link, so a Google Maps place can go to a friend as an Apple Maps link. Pick which apps show in Settings → Media, GIFs, and fun.

## 0.57.0 (2026-11-30)

- Settings is easier to find your way around: Privacy and Security are now two pages instead of one long list.
- A chat's own sounds work like the usual ones: pick from the same list, choose any tone or audio file on your phone, and tap Hear to try them.

## 0.56.0 (2026-11-29)

- Telegram on your phone, no computer needed: choose This phone when you add Telegram. New one-to-one chats start as Secret Chats (end-to-end encrypted, on this phone only), which you can turn off.
- Telegram notifications without Google: with Stay connected, or through a UnifiedPush app if you have one.
- Smaller downloads per phone: FluidMessages.apk is for most phones (64-bit); older 32-bit phones use FluidMessages-armeabi-v7a.apk.

## 0.55.0 (2026-11-29)

- Backups are smaller and harder to crack: the new .fmb format packs with xz and locks with Argon2id and AES-256-GCM. Every older backup still restores.
- More places for backups: Dropbox, WebDAV and Nextcloud, SFTP, SMB, FTP, Backblaze B2, Cloudflare R2, Wasabi, MinIO, any S3 storage, and plain HTTP upload, through FluidMessages Web.
- Keep the last backups (10 by default), Test connection for every destination, quick starts for Nextcloud, Synology and Hetzner, and a damaged file is caught before restoring.

## 0.54.0 (2026-11-29)

- Telegram: sign in through FluidMessages Web and your Telegram chats show in your inbox, with their own color and filter. Telegram isn't an open standard and can change at any time, so it may stop working until an update.
- The phone's own Telegram connection, with Secret Chats (on by default for new chats), comes in a later update.

## 0.53.0 (2026-11-29)

- Settings is simpler: a search box finds any setting, five groups instead of eight, and the guides on one Help and guides page.
- Each chat can have its own send and new-message sounds (chat details → Sounds).
- Mark unread from here, in a message's menu, and Mark as unread on a chat, like email.
- App icon and name: show up as Messages, Calendar, Calculator and more, in plain, solid or vivid styles to match your phone.
- Decoy mode fills itself with everyday chats that look current, can use names from your contacts, and can always open in decoy mode.
- Privacy: remove tracking from links you send, turn off server directory searches, and every connection looks like an ordinary browser.

## 0.52.0 (2026-11-29)

- FluidMessages Web for more computers: a Windows installer (.msi) and portable .zip, Scoop, an Intel Mac app, a Linux tarball, Nix, and Unraid, TrueNAS and CasaOS setups.
- Every release lists its software (SBOM), the Docker image is signed, and the server answers health checks at /healthz and /readyz.

## 0.51.2 (2026-11-29)

- Settings has icons beside each category, like FluidMessages Web.
- FluidMessages Web can update itself from Settings → About and updates, and explains a missing pairing QR code with the one step that shows it.

## 0.51.1 (2026-11-29)

- FluidMessages Web: Running on this server no longer lists Disappearing messages as running when no chat has a timer.

## 0.51.0 (2026-11-29)

- FluidMessages Web on your computer now closes like any app: close its window and it stops, with no "running" window left behind. Your phone syncs with it while it's open.

## 0.50.0 (2026-11-27)

- Find my computer: your phone finds FluidMessages Web on the same Wi-Fi, and the computer lists phones looking for it. Check that both show the same six digits, then click Connect on the computer.

## 0.49.1 (2026-11-27)

- The computer app can now pair with your phone: turn on Let my phone connect in Settings → Phone and other devices.

## 0.49.0 (2026-11-26)

- The computer app now comes as a .deb, .rpm, and Snap for Linux.
- A clearer install section on the project page.

## 0.48.0 (2026-11-26)

- Installs from Obtainium, Galaxy Store, and AppGallery leave updates to them.
- About and updates says when an app store signed your copy.
- New app bundle for app stores.

## 0.47.1 (2026-11-26)

- FluidMessages Web answers sooner when it starts. No other changes.

## 0.47.0 (2026-11-26)

- Quick setup: pick Everything on, Standard, App lock + fewer leaks, Encrypted only, Encrypted + Tor, or Nearby only. Each says who it's for and what it doesn't protect.
- Only send encrypted messages switch.
- What is Nearby? and What is Tor? pages.
- Nearby has its own turquoise color.
- Add server explains Communities and each service first.
- Battery and sync is clearer.

## 0.46.2 (2026-11-26)

- Builds with any JDK 17 or newer, so F-Droid's build server can build it.

## 0.46.1 (2026-11-26)

- Screenshots for the F-Droid listing.
- Connections: each server's switch now reads "Connect to this server", so it no longer says Connected while a connection is down.

## 0.46.0 (2026-11-26)

- Nearby: see people close by and message them in one tap; first messages arrive as requests. Choose who can see you, and look for people on your Wi-Fi.
- New guide: staying in touch without internet.
- Tor per chat, with an onion mark on chats that go through Tor. This F-Droid build uses the Orbot app for Tor.
- Settings: Running now shows what FluidMessages keeps going.
- What is ...? guides in Accounts and Add server.

## 0.45.0 (2026-11-25)

- New release signing key; older installs update in place.
- XMPP chats locked with OMEMO, compatible with Conversations.
- Nearby: message people close by with no internet, over Wi-Fi or Bluetooth, plus community channels during a blackout.
- Optional Tor through Orbot, off by default.
- Scan a QR code to pair with FluidMessages Web.
- Two-step sign-in for FluidMessages Web.
- Private keyboard, on by default.

## 0.44.0 (2026-11-25)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.44.0).

## 0.43.0 (2026-11-25)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.43.0).

## 0.42.0 (2026-11-25)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.42.0).

## 0.41.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.41.0).

## 0.40.1 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.40.1).

## 0.40.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.40.0).

## 0.39.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.39.0).

## 0.38.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.38.0).

## 0.37.1 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.37.1).

## 0.37.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.37.0).

## 0.36.2 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.36.2).

## 0.36.1 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.36.1).

## 0.36.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.36.0).

## 0.35.0 (2026-11-24)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.35.0).

## 0.34.1 (2026-11-23)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.34.1).

## 0.34.0 (2026-11-23)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.34.0).

## 0.33.1 (2026-11-23)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.33.1).

## 0.33.0 (2026-11-23)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.33.0).

## 0.32.0 (2026-11-23)

- See the [release notes](https://github.com/Lin8x/FluidMessages/releases/tag/v0.32.0).
