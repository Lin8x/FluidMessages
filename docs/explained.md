# FluidMessages, explained

The longer answers, with pictures. For the short version, see the [README](../README.md).

- [Why not just use WhatsApp?](#why-not-just-use-whatsapp)
- [Who can read your texts?](#who-can-read-your-texts)
- [Your phone came with walls](#your-phone-came-with-walls)
- [FluidMessages opens the gate](#fluidmessages-opens-the-gate)
- [On Android: the texting app you should have had](#on-android-the-texting-app-you-should-have-had)
- [No Android phone? Message people another way](#no-android-phone-message-people-another-way)
- [No internet? Use Nearby](#no-internet-use-nearby)
- [Privacy you can see](#privacy-you-can-see)
- [Never lose a text again](#never-lose-a-text-again)
- [Text from your computer](#text-from-your-computer)

## Why not just use WhatsApp?

<p align="center">
  <img src="images/fm-open.svg" width="600" alt="A closed app versus open services. A closed app is an island: its users can only reach other users of that same app. Open services work like email: people on different apps reach each other. Anyone can run a server or pick a provider, nobody can lock you in, and your friends don't need FluidMessages.">
</p>

A closed app like WhatsApp is an island. **WhatsApp users can only message other WhatsApp users**, and one company makes all the rules.

Open services work like email. You can send an email from Gmail to someone on Outlook, and it just works. Matrix, XMPP, and IRC are the same:

- **Anyone can run a server or pick a provider.** There is no single company in charge.
- **Nobody can lock you in.** Switch apps or providers and keep talking to the same people.
- **Your friends don't need FluidMessages.** They can answer from any app or device that speaks the same service. From an Android phone, you can text them too.

## Who can read your texts?

<p align="center">
  <img src="images/fm-postcard.svg" width="600" alt="A regular text travels like a postcard: the phone company and hackers along the way can read it. An encrypted message travels sealed and scrambled, and only your friend can open it.">
</p>

A text message (SMS) is like a **postcard**. It is not sealed. Your phone company can read it, and so can anyone who breaks in along the way.

This is not a made-up fear:

- **In 2024, hackers broke into major U.S. phone companies.** They were able to see who was texting and calling whom, and in some cases the calls and texts themselves.
- **The FBI then told Americans to use encrypted messaging** instead of plain texts. ([NPR](https://www.npr.org/2024/12/17/nx-s1-5223490/text-messaging-security-fbi-chinese-hackers-security-encryption), [NBC News](https://www.nbcnews.com/tech/security/us-officials-urge-americans-use-encrypted-apps-cyberattack-rcna182694))
- Phone companies keep records of who you text and when. Police and governments can ask for those records.

**Encrypted**, or **locked**, means your message is scrambled on your phone, so only the person you sent it to can read it. It is a **sealed letter** instead of a postcard.

### Which way is your message going?

Every message you send travels one of a few ways:

- **As a text (SMS)**, through your phone carrier. Plain texts are not locked.
- **Through an internet chat service**, like Matrix or Email. Some of these are locked, and some are not.

Most texting apps never tell you which way a message went, or if it was locked. FluidMessages always shows you.

<p align="center">
  <img src="images/fm-send.svg" width="600" alt="Two messages going out. A text to Jo goes through the phone carrier and gets a red open lock: not locked, your carrier could read it. A Matrix message to Nia gets a green lock: locked, only you and Nia can read it.">
</p>

## Your phone came with walls

<p align="center">
  <img src="images/fm-walls.svg" width="600" alt="Two walled gardens. In Apple’s garden, blue bubbles only work on Apple devices. In Google’s or Samsung’s garden, your texts live in their app. A message that tries to cross the wall turns green and plain. Their app, their rules, their cloud.">
</p>

When you bought your phone, you also got a messaging app picked by a giant company.

- **On an iPhone, it is Apple's.** Blue bubbles are nice, but they only work between Apple devices. Text someone outside the wall and the good parts go away.
- **On Android, it is Google's or Samsung's.** The app that came with your phone decides what you can do, how it looks, and where your messages are kept.

Either way, it is **their app, their rules, and their cloud**. You can't change it much. You can't easily take your messages with you. And you can't see what happens to them.

People call this a **walled garden**. It is pretty inside, but you can't leave with your stuff.

The walls are also why iPhones and Android phones don't match. Each company keeps its best features inside, so they break when a message crosses over. That is a big reason so many Americans stick with iPhones, even though Android users make up a huge share of the people who text.

### Switching phones can lose your texts

<p align="center">
  <img src="images/fm-switch.svg" width="600" alt="Switching phones. Without a backup, the texts on your old phone get left behind, and the new phone starts with no old texts. With FluidMessages, your texts go into a backup locked with your password, and on your new phone they all come back.">
</p>

Your texts live inside that company's app. When you get a new phone, they may not come along. This happens going from iPhone to Android, and even from one Android phone to another.

FluidMessages keeps a **locked backup** of your texts. On your new Android phone, install FluidMessages, restore the backup, and your texts are back. [How backups work ↓](#never-lose-a-text-again)

> [!TIP]
> **Coming from an iPhone?** FluidMessages can't pull old texts out of Apple's app. Turn off iMessage before you switch, so new texts reach your new phone.

### Blue bubbles and green bubbles

<p align="center">
  <img src="images/fm-green.svg" width="600" alt="A group chat on an iPhone. iPhone friends are blue. Sam, on Android, is green. Sam’s reaction shows up as the sentence Laughed at, and a friend says ugh, green bubble.">
</p>

The colors are not just for looks. They tell you **how the message traveled**:

- **Blue** means Apple's own service, iMessage, carried it. That only works iPhone to iPhone.
- **Green** means it fell back to plain texting (SMS), usually because someone in the chat has Android.

When a chat falls back to green, reactions turn into odd sentences and group chats break. The Android person gets blamed, and friends say *"just get an iPhone."*

That is the wall doing its job. **Android phones can do better. The texting apps just never tried.**

### What your iPhone friends see

<p align="center">
  <img src="images/fm-reaction.svg" width="600" alt="Your heart reaction, sent to an iPhone. In FluidMessages you put a heart on Movie at 8. Over plain texting it travels as the words Loved “Movie at 8?”, the same way every texting app sends a reaction. On the iPhone, Apple's Messages app decides how to show it: as a heart, or as those words.">
</p>

Say you put a ❤️ on a friend's text. Over plain texting, FluidMessages sends it the way every texting app does: as words, like *Loved "Movie at 8?"*

Whether your iPhone friend sees a heart or those words is **up to Apple's Messages app**, not FluidMessages. FluidMessages can only make things work on its own side. Apple's rules also keep it from being a texting app on iPhones. If I could make one, I would.

On your side, it works both ways. When an iPhone friend's *Liked "…"* text arrives, FluidMessages turns it back into a reaction on the right message.


## FluidMessages opens the gate

<p align="center">
  <img src="images/fm-free.svg" width="600" alt="A wall with an open gate. A checklist: no ads, no tracking, no account to make, no company holding your messages, free with public code anyone can check, works on every device.">
</p>

FluidMessages is a messaging app that **belongs to the people who use it**, not to a phone maker.

- **No ads. No tracking.** Nobody is selling your attention.
- **No account with us.** There is nothing to sign up for.
- **No company holding your messages.** They stay on your own devices.
- **Free, and the code is public.** Anyone can read it and check what it does.
- **Your choice, always.** Change how it looks. Back up your messages where you want. Leave any time, and your texts stay on your phone.


## On Android: the texting app you should have had

<p align="center">
  <img src="images/fm-compare.svg" width="600" alt="The same chat with Ava, side by side. Plain texting: a like shows up as the sentence Liked “Movie at 8?”, Ava's answer “The space one” has no link to your question, and there is no lock. FluidMessages: a real heart on Ava's bubble, a reply card that quotes “Which one?”, and a green lock that says only you and Ava can read it.">
</p>
<p align="center"><sub>The lock is green here because Ava uses FluidMessages too. With a friend on plain texting, it shows red.</sub></p>

FluidMessages takes the place of the texting app your phone came with. You keep **your same phone number**. You text **the same people**. Your old texts are already there when you open it.

What gets better:

- ❤️ **Real reactions.** Sentences like *Loved "See you at 7"* turn back into hearts, even from iPhone friends.
- 📊 **Polls, plans, and games** right in the chat.
- 🎉 **Effects** like confetti and fireworks.
- ↩️ **Replies and forwarding** for one message at a time.
- 🔒 **A lock on every chat** that shows if it is private.
- 📦 **Backups** locked with your password.
- 💻 **Texting from your computer**, if you set up the link (see below).
- 🎨 **Your colors, your style.**

> [!NOTE]
> **What you give up, honestly.** FluidMessages does not do "RCS chats" yet (the newer kind of texting in Google Messages, with typing dots and sharper videos). Your texts go as plain texts (SMS) and picture messages (MMS). If RCS chats is on in Google Messages, **turn it off there before you switch**, so no messages get stuck in the old app.

### Your friends don't need the app

<p align="center">
  <img src="images/fm-friends.svg" width="600" alt="You send a poll from FluidMessages. Your friend, on any phone with no app, gets a normal text that says Pizza or tacos, reply 1 for Pizza, reply 2 for Tacos. They reply 1 and your poll counts the vote.">
</p>

You can use every feature with **anyone**, on any phone. They do not have to install anything.

Say you send a poll. A friend without FluidMessages gets a **normal text message** with the question and simple directions, like *"Reply 1 for Pizza. Reply 2 for Tacos."* They text back **1**, and your poll counts their vote.

So nothing breaks for them. It just looks simple on their phone, and fancy on yours. If two people both have FluidMessages, they both get the fancy version. They can also **lock their texts to each other**: you both type in the same secret code once, and after that only your two phones can read those texts.

### Make it look like you

<p align="center">
  <img src="images/fm-themes.svg" width="600" alt="One chat changing through four themes: Fluid, Ember, Midnight, and Love.">
</p>

Pick from 8 themes, each in light and dark. Then change the bubble colors, the wallpaper, the sounds, and how much things move. You can even give one chat its own look.

<details>
<summary><b>🖼️ See all eight themes</b></summary>
<br>
<p align="center"><img src="images/themes.png" width="860" alt="The eight color themes, each in light and dark (illustration)"></p>
</details>


## No Android phone? Message people another way

**Texting (SMS) in FluidMessages needs an Android phone.** Apple does not let any other app send texts on an iPhone, so there is no FluidMessages iPhone app. On a computer, texting only works while it can reach your linked Android phone.

When texting can't work, you can still message people through **open chat services**. These work in FluidMessages on **Windows, Mac, Linux, iPhone, and iPad**, with or without an Android phone.

<p align="center">
  <img src="images/fm-nophone.svg" width="600" alt="You, on an iPhone or a computer. A text (SMS) can't go out, because texting needs your Android phone. But messages on Matrix, XMPP, Email, and IRC still reach your friends, whatever app they use.">
</p>

No single company owns these services, so no single company can lock you in. Your friends can use FluidMessages or any other app that speaks the same service.

- **Matrix:** modern group chat. Used by communities, schools, and workplaces.
- **XMPP:** simple, private chat. It works like email: pick any provider and talk to people on all the others.
- **Email:** your normal email, shown as chats.
- **IRC:** big public chat rooms for hobbies and projects.

You also get voice and video calls, meeting links for Zoom, Google Meet, Teams, and Jitsi, communities with many rooms, and the same themes, reactions, polls, and games. FluidMessages walks you through setting up each one, step by step.

**How it works on each device**

<table><tr>
<td width="62%"><img src="images/fm-device-table.svg" alt="What works where. Android phone: chat services yes, texts yes. Windows, Mac, Linux: chat services yes, texts if you link your Android phone. iPhone or iPad, in the browser: chat services yes, texts if you link your Android phone."></td>
<td width="38%" align="center"><img src="images/web-phone-inbox.png" width="240" alt="FluidMessages Web on a phone-sized screen: the sample inbox with chats tagged MMS, IRC, RCS, and Matrix (real capture with made-up names)"><br><sub>On a phone-sized screen. Real capture with made-up names.</sub></td>
</tr></table>

| Your device | How you use FluidMessages | Chat services | Texting with your phone number |
|---|---|:---:|:---:|
| 🤖 Android phone | Install the app | ✅ | ✅ |
| 🪟 Windows, 🍎 Mac, 🐧 Linux | Install the computer app | ✅ | ✅ if you link an Android phone (takes some setup) |
| 📱 iPhone, iPad | Open it in your browser from a computer that runs FluidMessages, then add it to your home screen | ✅ | ✅ if you link an Android phone (takes some setup) |

## No internet? Use Nearby

<p align="center">
  <img src="images/fm-nearby.svg" width="600" alt="No internet and no cell signal. Four phones stand in a row, linked by dotted lines. A locked message, Meet at the library, hops from your phone to two phones nearby and on to Sam. Sam gets it. A green lock says only you and Sam can read it, not the phones that carried it.">
</p>

When the power is out, the cell towers are down, or the Wi-Fi has no internet, **Nearby** still lets you message FluidMessages friends close by. It works over Bluetooth or the same Wi-Fi, with no internet and no cell signal. It's good for blackouts, big events, camping, and school or office Wi-Fi that won't go online.

- **See who's close by.** People with Nearby on show up in the app. Tap someone to chat.
- **Locked between you two.** Only you and your friend can read your messages.
- **Phones help carry messages.** Other phones nearby can pass a message along, so it can reach someone a bit farther away, a little later. They can't read it.
- **Community channels.** Open rooms, like “Neighborhood”, for everyone close by.

Nearby can't reach people far away with no phones in between, and it can't make calls. It's on the Android app only, and it's off until you turn it on.

Read **[Staying in touch without internet](offline-guide.md)** to see what still works when the internet or the cell network is down, and what to set up before you need it.


## Privacy you can see

<p align="center">
  <img src="images/fm-locks.svg" width="600" alt="Three locks. Green: only you and the other person can read it. Yellow: protected on the way, but the service could read it. Red open lock: a text (SMS), which your phone carrier could read.">
</p>

Every chat shows a small lock in one of three colors:

- **Green lock: locked.** Only you and the person you're talking to can read it. Nobody in between can, not even the company that carries it.
- **Yellow lock: locked on the way.** It is sealed while it travels, but the company or server that runs the service could open it and read it. Email and IRC usually get yellow.
- **Red open lock: not locked.** Anyone who carries it could read it, like a postcard. **Plain texting (SMS) gets red**, because your phone carrier can read every text.

The one exception for texts: if you and a friend both use FluidMessages, you can lock your texts to each other, and they turn green.

<p align="center">
  <img src="images/fm-privacy-tools.svg" width="600" alt="Five privacy tools: app lock, hidden folder, decoy code, emergency erase, and disappearing messages.">
</p>

- **App lock:** opens only with your fingerprint or code.
- **Hidden folder:** private chats vanish from your inbox until you unlock them.
- **Decoy code:** a second code opens a harmless pretend inbox, for when someone makes you unlock your phone.
- **Emergency erase:** a special code quietly wipes everything.
- **Disappearing messages:** messages delete themselves after an hour, a day, or a week.

## Never lose a text again

<p align="center">
  <img src="images/fm-backup.svg" width="600" alt="Your messages are packed into a backup locked with your password, saved on your phone, your own computer, or a cloud you pick. On a new phone, everything comes back.">
</p>

Phones break. Phones get lost. With most texting apps, your messages go with them.

FluidMessages saves your texts, photos, and settings in a **backup locked with your password**. You pick where it goes: your phone, your own computer, or a cloud like Google Drive. Set it once and it backs up on its own. Get a new phone, and everything comes back.

## Text from your computer

<p align="center">
  <img src="images/fm-sync.svg" width="600" alt="A phone and a laptop linked together. A message typed on the laptop shows up on the phone, and a reply on the phone shows up on the laptop.">
</p>

Typing on a phone is slow. Link your Android phone to FluidMessages on your computer, and your texts show up there too. Read a message on one, and it is marked read on both.

> [!NOTE]
> **Linking takes some setup today.** It is not one tap yet. FluidMessages has to run on a computer at home with a secure web address, and the app's guide walks you through it. If that sounds like too much, the phone app works great on its own.
