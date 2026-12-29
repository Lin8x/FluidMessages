'use strict';
// Organizing chats like the phone: pin, archive, mute, and block (the inbox filter at the top trailing edge
// switches between Inbox, Archived, and Blocked), chat codes that hide a chat until you enter its code, more in
// each message's ⋯ menu, and the sample chats, which try everything with fictional people and send nothing.
// Loaded after app.js, companion.js, and cards.js, and uses their helpers.

const NO_CHATS = () => ({pinned: [], archived: [], blocked: [], muted: [], mute_until: {}, locks: {}});
let webChats = NO_CHATS();

/** The snapshot's web chat settings and new messages (app.js refresh). */
function noticeSnapshot(snapshot) {
  webChats = {...NO_CHATS(), ...(snapshot.web_chats || {})};
  ircChannels = snapshot.channels && typeof snapshot.channels === 'object' ? snapshot.channels : {};
  if (typeof lookNoticeIncoming === 'function') lookNoticeIncoming(snapshot.messages);
}

function chatState() { return sampleOn ? sampleChats : webChats; }

function saveChats(next) {
  if (sampleOn) sampleChats = next; else webChats = next;
  showThreads();
  if (typeof updateMuteMark === 'function') updateMuteMark();
  if (!sampleOn) api('settings', {web_chats: next}).catch(showError);
}

/** Folders: this web app's, plus the phone's when it has synced (app.js showThreads). */
function chatFolders() {
  const own = chatState();
  // Once the phone merges settings (sync-merge.js), its folders are already in this web app's own.
  const phone = sampleOn || (typeof mergeActive === 'function' && mergeActive()) ? {} : appearance.folders || {};
  const both = (key) => [...new Set([...(own[key] || []), ...(phone[key] || [])])];
  return {pinned: both('pinned'), archived: both('archived'), blocked: both('blocked')};
}

function inFolder(address, key) { return chatFolders()[key].includes(address); }
/** Kept quiet: muted now (by itself or its server, and not yet run out) or blocked. */
function chatMuted(address) { return chatMuteEnds(address) !== null || inFolder(address, 'blocked'); }
function chatLocked(key) { return !!chatLockKey(key); }

// Lock every chat of one kind, as on the phone (Settings → Security → Chat locks): one code for all texts,
// or all Matrix, XMPP, Email, IRC, or Telegram chats, kept with the chat codes as "service:<kind>". A chat's own code comes first.
const LOCK_KINDS = [['sms', 'All texts'], ['matrix', 'All Matrix chats'], ['xmpp', 'All XMPP chats'], ['email', 'All Email chats'], ['irc', 'All IRC chats'],
  ['telegram', 'All Telegram chats']];
const serviceLock = (kind) => 'service:' + kind;

/** The code a chat asks for: its own, or its kind's. '' when it has none. */
function chatLockKey(key, state = chatState()) {
  if (!key) return '';
  const address = threadAddress(key);
  if (state.locks?.[address]) return address;
  const kind = serviceLock(family(threadProtocol(key)));
  return state.locks?.[kind] ? kind : '';
}

/** How many chats have their own code, and which kinds are locked. */
function lockCounts(state = chatState()) {
  const keys = Object.keys(state.locks || {});
  return {chats: keys.filter((key) => !key.startsWith('service:')).length, kinds: keys.filter((key) => key.startsWith('service:')).length};
}

/** A lock that opens with this computer's screen lock (WebAuthn) instead of a code: only its credential id is kept. */
const deviceLock = (lock) => !!lock && typeof lock.credential === 'string' && lock.credential !== '';

/**
 * Which chat stays unlocked after moving to [next] (a chat's address, or '' for the chat list): only the one you
 * stay in. Going back to the list or opening another chat locks it again, as on the phone (ChatLocks.kt).
 */
function stillUnlocked(unlocked, next) { return unlocked && unlocked === next ? unlocked : ''; }

// Muting, for a while or for good: a chat, everyone's chats with one person, or every channel and room on a server.
// Muted chats don't notify, chime, or vibrate, and don't count on the tabs; their messages still arrive and show
// unread. Keys are kept in web_chats.muted as before: a chat's address, or "server:<account id>" for a whole
// server. web_chats.mute_until says when a timed mute ends; a key without one is muted forever, as every mute
// from before was. A mute whose time is up simply stops counting, with nothing to run in the background, and is
// tidied away on the next save. Same rules as the phone (Mutes.kt). [muteClock] is swapped in the tests.

const MUTE_CHOICES = [['1 hour', 3600000], ['6 hours', 6 * 3600000], ['1 day', 86400000], ['1 week', 7 * 86400000], ['Forever', 0]];
const SERVER_MUTE = 'server:';
let muteClock = () => Date.now();

/** When [key]'s own mute ends: 0 for forever, the time it ends, or null when it isn't muted (or its time is up). */
function muteEnds(key, state = chatState(), now = muteClock()) {
  if (!key || !(state.muted || []).includes(key)) return null;
  const until = Number((state.mute_until || {})[key]) || 0;
  return until && until <= now ? null : until;
}

/** The longer of two mutes: forever beats any time, and null is no mute. */
function longerMute(a, b) {
  if (a === null || a === undefined) return b ?? null;
  if (b === null || b === undefined) return a;
  return a === 0 || b === 0 ? 0 : Math.max(a, b);
}

/** The server (account id) a chat's address belongs to, for chats in a channel, room, or server DM. */
function muteServerOf(address) {
  const route = (typeof routes === 'undefined' ? [] : routes).find((item) => item.address === address && item.account);
  return route ? route.account : '';
}

/** When a chat's mute ends, counting its server's: 0 forever, a time, or null when it isn't muted. */
function chatMuteEnds(address, state = chatState(), now = muteClock()) {
  const server = muteServerOf(address);
  return longerMute(muteEnds(address, state, now), server ? muteEnds(SERVER_MUTE + server, state, now) : null);
}

/** Several keys, such as a person's chats, are muted when every one of them is; the soonest end is what shows. */
function keysMuteEnds(keys, state = chatState(), now = muteClock()) {
  if (!keys.length) return null;
  let soonest = 0;
  for (const key of keys) {
    const ends = key.startsWith(SERVER_MUTE) ? muteEnds(key, state, now) : chatMuteEnds(key, state, now);
    if (ends === null) return null;
    if (ends && (!soonest || ends < soonest)) soonest = ends;
  }
  return soonest;
}

/** The chat settings with mutes whose time is up taken out. */
function pruneMutes(state, now = muteClock()) {
  const until = {...(state.mute_until || {})};
  const muted = (state.muted || []).filter((key) => {
    const ends = Number(until[key]) || 0;
    if (ends && ends <= now) { delete until[key]; return false; }
    return true;
  });
  for (const key of Object.keys(until)) if (!muted.includes(key) || !(Number(until[key]) > 0)) delete until[key];
  return {...state, muted, mute_until: until};
}

/** Mutes [keys] for [duration] milliseconds, or forever with 0. */
function muteKeys(keys, duration, state = chatState(), now = muteClock()) {
  const next = pruneMutes(state, now);
  for (const key of keys) {
    if (!next.muted.includes(key)) next.muted = [...next.muted, key];
    if (duration > 0) next.mute_until[key] = now + duration; else delete next.mute_until[key];
  }
  return next;
}

function unmuteKeys(keys, state = chatState(), now = muteClock()) {
  const next = pruneMutes(state, now);
  next.muted = next.muted.filter((key) => !keys.includes(key));
  for (const key of keys) delete next.mute_until[key];
  return next;
}

/**
 * When a timed mute ends, in this device's time zone, language, and clock: "3:45 PM" later today, "tomorrow 9:00 AM",
 * "Tue 3:45 PM" within the week, or "Dec 1, 3:45 PM" further out. [locale] and [timeZone] are for tests; the browser's
 * own are used otherwise. The same rule as the phone (Mutes.endsAt).
 */
function muteWhen(ends, now = muteClock(), locale = undefined, timeZone = undefined) {
  const format = (options) => new Intl.DateTimeFormat(locale, {timeZone, ...options});
  const dayNumber = (time) => {
    const parts = Object.fromEntries(format({year: 'numeric', month: 'numeric', day: 'numeric'}).formatToParts(time)
      .map((part) => [part.type, part.value]));
    return Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day)) / 86400000;
  };
  const days = Math.round(dayNumber(ends) - dayNumber(now));
  const time = format({hour: 'numeric', minute: '2-digit'}).format(ends);
  if (days <= 0) return time;
  if (days === 1) return 'tomorrow ' + time;
  if (days < 7) return format({weekday: 'short'}).format(ends) + ' ' + time;
  return format({month: 'short', day: 'numeric'}).format(ends) + ', ' + time;
}

const MUTED_FOREVER = 'Muted until you turn it back on';

/**
 * "Muted until Tue 3:45 PM" and the like, [forever] for a mute with no end ("Muted" in small places, MUTED_FOREVER
 * on a details row), or "" when not muted.
 */
function muteLabel(ends, now = muteClock(), forever = 'Muted', locale = undefined, timeZone = undefined) {
  if (ends === null || ends === undefined) return '';
  if (!ends) return forever;
  return 'Muted until ' + muteWhen(ends, now, locale, timeZone);
}

/** The small outlined bell with a slash through it. A button when [open] is given. */
function muteMark(label, open) {
  const mark = element(open ? 'button' : 'span', '', 'mute-mark');
  if (open) {
    mark.type = 'button';
    mark.setAttribute('aria-label', label + '. Change or unmute');
    mark.addEventListener('click', (event) => { event.stopPropagation(); open(); });
    mark.addEventListener('keydown', (event) => event.stopPropagation());
  } else {
    mark.setAttribute('role', 'img');
    mark.setAttribute('aria-label', label);
  }
  mark.title = label;
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 16 16');
  svg.setAttribute('aria-hidden', 'true');
  for (const d of ['M4 11.5V7.2a4 4 0 0 1 6.4-3.2M12 6.6v4.9l1 1H5.5', 'M6.6 13.6a1.5 1.5 0 0 0 2.8 0', 'M2.5 2.5l11 11']) {
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    for (const [name, value] of [['d', d], ['fill', 'none'], ['stroke', 'currentColor'], ['stroke-width', '1.5'],
      ['stroke-linecap', 'round'], ['stroke-linejoin', 'round']]) path.setAttribute(name, value);
    svg.append(path);
  }
  mark.append(svg);
  return mark;
}

/**
 * The mute page: how long, or Unmute, as a list of choices on a full page. [keys] are chat addresses (a person's
 * every address) or a server key. [what] says what it covers. [back] runs afterwards and for Back.
 */
function openMutePage({keys, title, what, back}) {
  const done = back || (() => closeDetailsPage());
  const draw = () => {
    const now = muteClock();
    const ends = keysMuteEnds(keys, chatState(), now);
    const status = element('section', '', 'settings-section mute-status');
    const line = element('p', '', 'mute-line');
    if (ends !== null) line.append(muteMark(muteLabel(ends, now)), document.createTextNode(' ' + muteLabel(ends, now)));
    else line.textContent = 'Notifications are on.';
    status.append(line, element('p', what + ' No notifications, sounds, or vibration while muted. Messages still arrive and '
      + 'show as unread, and muted chats don’t count on the tabs.', 'muted'));
    if (ends !== null) {
      const unmute = element('button', 'Unmute', 'primary');
      unmute.type = 'button';
      unmute.addEventListener('click', () => { saveChats(unmuteKeys(keys)); say('Unmuted.'); done(); });
      status.append(unmute);
    }
    const list = element('section', '', 'settings-section mute-choices');
    list.setAttribute('role', 'group');
    list.append(element('h3', ends === null ? 'Mute for' : 'Change to'));
    for (const [label, duration] of MUTE_CHOICES) {
      const row = element('button', '', 'member-row mute-choice');
      row.type = 'button';
      row.dataset.duration = String(duration);
      const words = element('span', '', 'detail-words');
      words.append(element('strong', label), element('small', duration ? 'Until ' + muteWhen(now + duration, now) : 'Until you turn it back on'));
      row.append(words, element('span', '›', 'chevron'));
      row.addEventListener('click', () => {
        saveChats(muteKeys(keys, duration));
        say(duration ? 'Muted for ' + label + '.' : 'Muted.');
        done();
      });
      list.append(row);
    }
    detailsPage(ends === null ? 'Mute ' + title : 'Muted · ' + title, [status, list], done);
  };
  draw();
}

/** Mute for one chat, from its details, the inbox menu, or the header's mark. */
function openChatMute(key, back) {
  const address = threadAddress(key);
  const server = muteServerOf(address);
  const serverMuted = server && muteEnds(SERVER_MUTE + server) !== null;
  openMutePage({keys: [address], title: threadTitle(key), back,
    what: serverMuted ? 'Its whole server is muted too; unmute the server from the server’s bar to hear its other chats.' : 'Just this chat.'});
}

/** Mute for a person's contact page: all of their chats and numbers at once (people.js). */
function personMuteSection(person, chats) {
  const addresses = [...new Set([...chats.map(threadAddress), ...(person.numbers || [])])];
  const section = element('section', '', 'settings-section');
  section.append(element('h3', 'Notifications'));
  const ends = addresses.length ? keysMuteEnds(addresses) : null;
  const row = element('button', '', 'member-row');
  row.type = 'button';
  row.disabled = !addresses.length;
  const words = element('span', '', 'detail-words');
  words.append(element('strong', ends === null ? 'Mute ' + person.name : muteLabel(ends, muteClock(), MUTED_FOREVER)),
    element('small', ends === null ? 'All of their chats and numbers' : 'All of their chats and numbers · tap to change or unmute'));
  if (ends !== null) row.append(muteMark(muteLabel(ends)));
  row.append(words, element('span', '›', 'chevron'));
  row.addEventListener('click', () => openMutePage({keys: addresses, title: person.name, what: 'All of ' + person.name + '’s chats and numbers.',
    back: () => (typeof openPersonPage === 'function' ? openPersonPage(person).catch(showError) : closeDetailsPage())}));
  section.append(row);
  return section;
}

/** A server's mark and Mute button, for its bar or header (servers.js): every channel, room, and DM on it. */
function serverMuteControls(accountId, name) {
  const key = SERVER_MUTE + accountId;
  const ends = muteEnds(key);
  const open = () => openMutePage({keys: [key], title: name, what: 'Every channel, room, and direct message on ' + name + '.'});
  const nodes = [];
  if (ends !== null) nodes.push(muteMark(muteLabel(ends), open));
  const button = element('button', ends === null ? 'Mute' : 'Muted');
  button.type = 'button';
  button.setAttribute('aria-pressed', String(ends !== null));
  button.addEventListener('click', open);
  nodes.push(button);
  return nodes;
}

/** The mark beside the chat header's lock (app.js select, and after any change). */
function updateMuteMark() {
  const old = document.getElementById('mute-mark');
  const address = typeof active === 'string' && active ? threadAddress(active) : '';
  const ends = address ? chatMuteEnds(address) : null;
  if (ends === null) { old?.remove(); return; }
  const mark = muteMark(muteLabel(ends), () => openChatMute(active));
  mark.id = 'mute-mark';
  if (old) old.replaceWith(mark);
  else (document.getElementById('security-badge') || get('transport')).after(mark);
}

// End of muting.

// Mute opens its own page with how long (openChatMute), so it isn't a toggle like the folders.
const FOLDER_ACTIONS = {pinned: ['Pin', 'Unpin'], archived: ['Archive', 'Unarchive'], muted: ['Mute…', 'Muted…'], blocked: ['Block', 'Unblock']};
const FOLDER_DONE = {pinned: ['Pinned.', 'Unpinned.'], archived: ['Archived.', 'Moved back to the inbox.'],
  blocked: ['Blocked here. FluidMessages Web moves it to Blocked; delivery isn’t blocked.', 'Unblocked.']};

function toggleChat(address, key) {
  const state = chatState();
  const list = state[key] || [];
  if (!list.includes(address) && inFolder(address, key)) {
    say('Your phone set this. Change it there, or choose “This web app’s own” settings.', true);
    return;
  }
  const next = {...state, [key]: list.includes(address) ? list.filter((item) => item !== address) : [...list, address]};
  // Archived and blocked are separate folders, like the phone's.
  if (key === 'archived' && next.archived.includes(address)) next.blocked = (next.blocked || []).filter((item) => item !== address);
  if (key === 'blocked' && next.blocked.includes(address)) next.archived = (next.archived || []).filter((item) => item !== address);
  saveChats(next);
  say(FOLDER_DONE[key][next[key].includes(address) ? 0 : 1]);
}

/**
 * Blocks or unblocks [addresses] (one chat, or all of a person's chats and numbers) in Blocked here. Returns a note
 * when some were blocked by the phone, which has to unblock them itself.
 */
function setBlockedAddresses(addresses, on) {
  const state = chatState();
  const phoneSet = addresses.filter((address) => inFolder(address, 'blocked') && !(state.blocked || []).includes(address));
  saveChats({...state, blocked: on ? [...new Set([...(state.blocked || []), ...addresses])]
    : (state.blocked || []).filter((item) => !addresses.includes(item)),
  archived: on ? (state.archived || []).filter((item) => !addresses.includes(item)) : state.archived});
  return !on && phoneSet.length ? 'Your phone blocked some of these. Unblock them there, or choose “This web app’s own” settings.' : '';
}

/** Block or Unblock one person, for a chat's details and their contact page. Block asks again right here, not in a pop-up. */
function blockControl(name, addresses) {
  const box = element('div', '', 'block-control');
  const draw = (note = '') => {
    box.replaceChildren();
    const blocked = addresses.length > 0 && addresses.every((address) => inFolder(address, 'blocked'));
    const button = element('button', (blocked ? 'Unblock ' : 'Block ') + name, blocked ? 'quiet' : 'danger-text');
    button.type = 'button';
    button.disabled = !addresses.length;
    button.addEventListener('click', () => {
      if (blocked) { const phone = setBlockedAddresses(addresses, false); say('Unblocked.'); draw(phone); return; }
      box.replaceChildren();
      const ask = element('p', '');
      ask.append(element('strong', 'Block ' + name + '?'), document.createTextNode(' Their chats move to Blocked here and stop chiming. '
        + 'It doesn’t stop delivery; block on your phone for that. You can unblock them here anytime.'));
      const yes = element('button', 'Block', 'danger-button');
      const no = element('button', 'Cancel');
      yes.type = no.type = 'button';
      yes.addEventListener('click', () => { setBlockedAddresses(addresses, true); say('Blocked.'); draw(); box.querySelector('button')?.focus(); });
      no.addEventListener('click', () => { draw(); box.querySelector('button')?.focus(); });
      const choices = element('div', '', 'button-row wrap');
      choices.append(yes, no);
      box.append(ask, choices);
      yes.focus();
    });
    box.append(element('p', note || (blocked ? 'Blocked. Their chats are in Blocked here and don’t chime.'
      : 'Moves their chats to Blocked here and stops their chimes.'), 'muted'), button);
  };
  draw();
  if (!addresses.length) box.append(element('p', 'There’s no chat or number to block yet.', 'muted'));
  return box;
}

/** Marks in the inbox row, and the menu from right-click, long-press, or the context-menu key (app.js showThreads). */
function decorateThread(key, button, copy) {
  const address = threadAddress(key);
  const time = button.querySelector('time');
  if (chatLocked(key)) copy.lastElementChild.textContent = '🔒 Locked';
  // Muted: the bell with a slash, beside the protocol tags (or the name when tags are hidden).
  const muted = chatMuteEnds(address);
  if (muted !== null) {
    const mark = muteMark(muteLabel(muted));
    const tags = copy.querySelector('.tags');
    if (tags) tags.append(mark); else copy.querySelector('strong')?.append(mark);
  }
  if (inFolder(address, 'pinned') && time) time.prepend('Pinned · ');
  button.addEventListener('contextmenu', (event) => { event.preventDefault(); threadMenu(key, button); });
  let timer = 0;
  button.addEventListener('pointerdown', (event) => {
    if (event.pointerType !== 'touch') return;
    timer = setTimeout(() => { timer = -1; threadMenu(key, button); }, 550);
  });
  const cancel = () => { if (timer > 0) clearTimeout(timer); };
  button.addEventListener('pointerup', cancel);
  button.addEventListener('pointerleave', cancel);
  button.addEventListener('click', (event) => { if (timer === -1) { event.stopImmediatePropagation(); timer = 0; } }, true);
}

/** A row of choices that opens under the chat in the list (not a pop-up). */
function threadMenu(key, button) {
  document.querySelector('.thread-actions')?.remove();
  const address = threadAddress(key);
  const row = element('div', '', 'thread-actions');
  row.setAttribute('role', 'group');
  row.setAttribute('aria-label', 'Choices for ' + threadTitle(key));
  const state = chatState();
  for (const [folder, [on, off]] of Object.entries(FOLDER_ACTIONS)) {
    const set = folder === 'muted' ? chatMuteEnds(address, state) !== null : inFolder(address, folder);
    const item = element('button', set ? off : on);
    item.type = 'button';
    item.addEventListener('click', () => {
      row.remove();
      if (folder === 'muted') { select(key); openChatMute(key); } else toggleChat(address, folder);
    });
    row.append(item);
  }
  // Mark as unread or read, like email (app.js markedUnread).
  const marked = markedUnread.has(key);
  const unreadItem = element('button', marked ? 'Mark as read' : 'Mark as unread');
  unreadItem.type = 'button';
  unreadItem.addEventListener('click', () => { row.remove(); if (marked) markRead(key); setMarkedUnread(key, !marked); });
  row.append(unreadItem);
  // Move to private folder, once it's set up (privacy.js).
  const hide = typeof privateMenuItem === 'function' ? privateMenuItem(key, row) : null;
  if (hide) row.append(hide);
  const details = element('button', 'Details');
  details.type = 'button';
  details.addEventListener('click', () => { row.remove(); select(key); openDetails().catch(showError); });
  const close = element('button', '×', 'icon-button small');
  close.type = 'button';
  close.setAttribute('aria-label', 'Close');
  close.addEventListener('click', () => { row.remove(); button.focus(); });
  row.append(details, close);
  row.addEventListener('keydown', (event) => { if (event.key === 'Escape') { row.remove(); button.focus(); } });
  button.after(row);
  row.querySelector('button').focus();
}

// Chat codes: the chat's preview is hidden and it asks for the code before opening, as on the phone. Only a
// salted PBKDF2 hash is kept. It's a privacy screen for this browser; anyone signed in could remove it from Details.

let unlockedAddress = '';
let gateLast = '';

const hexOf2 = (buffer) => [...new Uint8Array(buffer)].map((byte) => byte.toString(16).padStart(2, '0')).join('');

async function codeHash(code, salt) {
  if (!crypto.subtle) throw new Error('Chat codes need FluidMessages Web opened over HTTPS (or at localhost).');
  const bytes = new Uint8Array(salt.match(/../g).map((pair) => parseInt(pair, 16)));
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(code), 'PBKDF2', false, ['deriveBits']);
  return hexOf2(await crypto.subtle.deriveBits({name: 'PBKDF2', hash: 'SHA-256', salt: bytes, iterations: 100000}, key, 256));
}

async function codeMatches(address, code) {
  // [address] is a chat's address, or a kind's lock ("service:email").
  const lock = chatState().locks[address];
  return !!lock && !deviceLock(lock) && await codeHash(code, lock.salt) === lock.hash;
}

// This computer's screen lock (Windows Hello, Touch ID, or the device PIN), through WebAuthn with user verification
// required. Like the codes, it's a privacy screen in this browser: only the credential id is kept with the lock.

const toBase64Url = (buffer) => btoa(String.fromCharCode(...new Uint8Array(buffer))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const fromBase64Url = (text) => Uint8Array.from(atob(text.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((text.length + 3) % 4)),
  (letter) => letter.charCodeAt(0));

/** '' when this browser can use the computer's screen lock; otherwise why not, in one line. null until checked. */
let deviceSupport = null;
const deviceSupportReady = (async () => {
  if (!window.isSecureContext || !window.PublicKeyCredential || !navigator.credentials) {
    return 'Locks use a code here, because this page isn’t opened over HTTPS (or at localhost), so it can’t use your computer’s screen lock.';
  }
  try { if (await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable()) return ''; } catch {}
  return 'Locks use a code here, because this computer has no screen lock (like Windows Hello or Touch ID) that the browser can use.';
})().then((reason) => { deviceSupport = reason; return reason; });

/** Makes a screen-lock credential for a lock on this computer and returns its id. */
async function createDeviceLock() {
  const credential = await navigator.credentials.create({publicKey: {
    challenge: crypto.getRandomValues(new Uint8Array(32)),
    rp: {name: 'FluidMessages'},
    user: {id: crypto.getRandomValues(new Uint8Array(16)), name: 'FluidMessages chat lock', displayName: 'Chat lock'},
    pubKeyCredParams: [{type: 'public-key', alg: -7}, {type: 'public-key', alg: -257}],
    authenticatorSelection: {authenticatorAttachment: 'platform', userVerification: 'required', residentKey: 'discouraged'},
    attestation: 'none', timeout: 60000,
  }});
  if (!credential) throw new Error('Your screen lock didn’t confirm it.');
  return toBase64Url(credential.rawId);
}

/** Asks for this computer's screen lock for [credential]. True only when it confirmed it's you. */
async function confirmDeviceLock(credential) {
  try {
    const result = await navigator.credentials.get({publicKey: {
      challenge: crypto.getRandomValues(new Uint8Array(32)),
      allowCredentials: [{type: 'public-key', id: fromBase64Url(credential)}],
      userVerification: 'required', timeout: 60000,
    }});
    // Byte 32 of the authenticator data holds the flags; 0x04 says the person was verified, not only present.
    return !!result && (new Uint8Array(result.response.authenticatorData)[32] & 0x04) !== 0;
  } catch { return false; }
}

const DEVICE_LABEL = 'Use this computer’s screen lock (Windows Hello, Touch ID, or your device PIN)';
const DEVICE_FAILED = 'That didn’t unlock it. A screen lock from another computer can’t open it here.';

/**
 * Called before a chat is drawn (app.js showMessages). Returns true when the chat waits to be unlocked. It never
 * asks on its own: the screen lock prompt opens only when you press Unlock, so a redraw can't ask again and again.
 */
function chatLockGate(conversation) {
  if (typeof applyChatWallpaper === 'function') applyChatWallpaper();
  const address = active ? threadAddress(active) : '';
  if (address !== gateLast) { gateLast = address; unlockedAddress = stillUnlocked(unlockedAddress, address); }
  if (sampleOn && active) get('schedule').hidden = false;
  const lockKey = chatLockKey(active);
  if (!address || !lockKey || unlockedAddress === address) return false;
  get('schedule').hidden = true;
  const lock = chatState().locks[lockKey];
  const kind = LOCK_KINDS.find(([name]) => serviceLock(name) === lockKey);
  const status = element('p', '', 'error');
  status.setAttribute('role', 'alert');
  // Opens the chat only if you're still on it when the unlock finishes.
  const opened = () => {
    if (!active || threadAddress(active) !== address) return;
    unlockedAddress = address;
    select(active);
  };
  if (deviceLock(lock)) {
    const box = element('div', '', 'empty-state lock-gate');
    box.append(element('span', '🔒', 'lock-mark'), element('h2', 'This chat is locked'),
      element('p', (kind ? kind[1] + ' open' : 'It opens') + ' with this computer’s screen lock.', 'muted'));
    const open = element('button', 'Unlock', 'primary');
    open.type = 'button';
    open.addEventListener('click', async () => {
      open.disabled = true;
      status.textContent = '';
      if (await confirmDeviceLock(lock.credential)) opened();
      else { status.textContent = DEVICE_FAILED; open.disabled = false; }
    });
    box.append(status, open);
    conversation.append(box);
    requestAnimationFrame(() => open.focus());
    return true;
  }
  const box = element('form', '', 'empty-state lock-gate');
  box.append(element('span', '🔒', 'lock-mark'), element('h2', kind ? 'This chat is locked' : 'This chat has a code'),
    element('p', kind ? kind[1] + ' ask for a passcode. Enter it to open the chat.' : 'Enter it to open the chat.', 'muted'));
  const input = Object.assign(element('input', ''), {type: 'password', autocomplete: 'off', required: true, maxLength: 64, inputMode: 'numeric'});
  input.setAttribute('aria-label', 'Chat code');
  const open = element('button', 'Open chat', 'primary');
  box.append(input, status, open);
  box.addEventListener('submit', async (event) => {
    event.preventDefault();
    open.disabled = true;
    try {
      if (await codeMatches(lockKey, input.value)) opened();
      else { status.textContent = kind ? 'That isn’t the passcode.' : 'That isn’t this chat’s code.'; input.select(); }
    } catch (error) { status.textContent = error.message; }
    finally { open.disabled = false; }
  });
  conversation.append(box);
  requestAnimationFrame(() => input.focus());
  return true;
}

/** Locks the open chat again when you leave it for the chat list (app.js Back) or another section. */
function leaveChatLock() {
  if (!unlockedAddress) return;
  unlockedAddress = '';
  gateLast = '';
  showMessages();
}

function lockSection(address, key = '') {
  const section = element('section', '', 'settings-section');
  const kind = key ? LOCK_KINDS.find(([name]) => chatState().locks[serviceLock(name)] && serviceLock(name) === serviceLock(family(threadProtocol(key)))) : null;
  lockCodeForm(section, address, {
    title: 'Chat lock',
    label: 'Chat lock',
    on: 'On. This chat asks you to unlock it before it opens, and its preview is hidden in the inbox and search.',
    off: kind ? 'This chat is locked with ' + kind[1].toLowerCase() + ' (Settings → Security → Chat locks). '
      + 'Turn this on to give it a lock of its own.' : 'Off. Turn it on to hide this chat’s preview and ask before it opens.',
    wrong: 'That isn’t this chat’s code.',
    saved: () => { if (address === threadAddress(active || '')) unlockedAddress = address; showMessages(true); },
  });
  return section;
}

/**
 * The lock switches for a chat ([lockKey] is its address) or a kind ("service:email"), the same in a chat's details
 * and in Settings: the lock itself, and once it's on, "Use this computer's screen lock" under it. Turning a lock on
 * uses the screen lock when this browser can; otherwise a code, with a line saying why. Turning it off, or switching
 * between the two, asks for the current one first. Draws into [section] and redraws there after each change.
 */
function lockCodeForm(section, lockKey, {title, label = 'Lock', on, off, wrong, saved = () => {}}) {
  // What the form below the switches asks for: '' (nothing), 'new' (a new code), 'off' (the code, to turn the lock
  // off), or 'device' (the code, to switch to the screen lock).
  let pending = '';
  let problem = '';
  const save = (value) => { const state = chatState(); saveChats({...state, locks: {...state.locks, [lockKey]: value}}); };
  const remove = () => { const state = chatState(); const locks = {...state.locks}; delete locks[lockKey]; saveChats({...state, locks}); };
  const draw = () => {
    section.replaceChildren(element('h3', title));
    const lock = chatState().locks[lockKey];
    const locked = !!lock, device = deviceLock(lock);
    const fail = (text) => { problem = text; draw(); };
    const done = (added) => { pending = ''; problem = ''; draw(); saved(added); };
    const switches = element('div', '', 'details-switches');
    switches.append(checkbox(label, locked, async (wanted) => {
      problem = '';
      if (wanted) {
        if ((deviceSupport ?? await deviceSupportReady) !== '') { pending = 'new'; draw(); return; }
        try { save({credential: await createDeviceLock()}); done(true); }
        catch { fail('Your screen lock didn’t confirm it, so the lock is still off.'); }
        return;
      }
      if (!device) { pending = 'off'; draw(); return; }
      if (await confirmDeviceLock(lock.credential)) { remove(); done(false); }
      else fail(DEVICE_FAILED);
    }, locked ? on : off));
    if (locked && (device || deviceSupport === '')) {
      switches.append(checkbox(DEVICE_LABEL, device, async (wanted) => {
        problem = '';
        if (wanted) { pending = 'device'; draw(); return; }
        // Back to a code: the screen lock confirms it's you, then you choose the code.
        if (await confirmDeviceLock(lock.credential)) { pending = 'new'; draw(); }
        else fail(DEVICE_FAILED);
      }, device ? 'Asks for this computer’s screen lock to open.' : 'Off · asks for a code instead.'));
    }
    section.append(switches);
    if (deviceSupport) section.append(element('small', deviceSupport, 'hint'));
    if (pending) {
      const form = element('form', '', 'stack');
      const code = Object.assign(element('input', ''), {type: 'password', autocomplete: 'new-password', required: true, minLength: 4, maxLength: 64});
      const again = Object.assign(element('input', ''), {type: 'password', autocomplete: 'new-password', required: true, minLength: 4, maxLength: 64});
      const status = element('p', problem, 'error');
      status.setAttribute('role', 'alert');
      const fresh = pending === 'new';
      const go = element('button', fresh ? 'Save code' : pending === 'off' ? 'Turn off the lock' : 'Continue', 'primary');
      const cancel = element('button', 'Cancel');
      cancel.type = 'button';
      cancel.addEventListener('click', () => { pending = ''; problem = ''; draw(); });
      form.append(field(fresh ? 'Code (at least 4 characters)' : 'Current code', code));
      if (fresh) form.append(field('Type it again', again));
      form.append(status, go, cancel);
      form.addEventListener('submit', async (event) => {
        event.preventDefault();
        go.disabled = true;
        try {
          if (fresh) {
            if (code.value !== again.value) { status.textContent = 'The two codes don’t match.'; return; }
            const salt = hexOf2(crypto.getRandomValues(new Uint8Array(16)));
            save({salt, hash: await codeHash(code.value, salt)});
            done(true);
          } else if (!await codeMatches(lockKey, code.value)) status.textContent = wrong;
          else if (pending === 'off') { remove(); done(false); }
          else {
            try { save({credential: await createDeviceLock()}); done(true); }
            catch { status.textContent = 'Your screen lock didn’t confirm it, so this lock still uses its code.'; }
          }
        } catch (error) { status.textContent = error.message; }
        finally { go.disabled = false; }
      });
      section.append(form);
      requestAnimationFrame(() => code.focus());
    } else if (problem) {
      const status = element('p', problem, 'error');
      status.setAttribute('role', 'alert');
      section.append(status);
    }
    if (locked && !device) section.append(element('small', 'A forgotten code can’t be recovered here, but removing the code needs it.', 'hint'));
  };
  draw();
  // The screen lock switch shows once this browser has said whether it can use one.
  if (deviceSupport === null) deviceSupportReady.then(() => { if (section.isConnected && !pending) draw(); });
  return section;
}

/** A chat's own sections for its details page (companion.js openDetails): its folders, its code, and its wallpaper. */
function detailsExtras(key, {block = true} = {}) {
  const address = threadAddress(key);
  const chat = element('section', '', 'settings-section');
  chat.append(element('h3', 'Conversation'));
  const row = element('div', '', 'details-switches');
  const backHere = () => (typeof openDetails === 'function' && active === key ? openDetails().catch(showError) : closeDetailsPage());
  const draw = () => {
    row.replaceChildren();
    const state = chatState();
    // On/off settings are switches. Turning Mute on asks how long, on its own page; turning it off unmutes.
    const ends = chatMuteEnds(address, state);
    row.append(checkbox('Mute notifications', ends !== null, (on) => {
      if (on) { openChatMute(key, backHere); return; }
      saveChats(unmuteKeys([address]));
      say(chatMuteEnds(address) !== null ? 'Unmuted. Its whole server is still muted; unmute it from the server’s bar.' : 'Unmuted.');
      draw();
    }, ends !== null ? muteLabel(ends, muteClock(), MUTED_FOREVER) : 'Choose 1 hour, 6 hours, 1 day, 1 week, or forever'));
    for (const [folder, title, onDetail, offDetail] of [['pinned', 'Pin conversation', 'Shown at the top of your inbox', 'Keep this chat at the top'],
      ['archived', 'Archive conversation', 'In Archived', 'Move this chat out of your inbox']]) {
      const set = inFolder(address, folder);
      row.append(checkbox(title, set, () => { toggleChat(address, folder); draw(); }, set ? onDetail : offDetail));
    }
    // This chat's own sounds (look.js chatSound), or the usual ones from Settings → Sounds and notifications.
    // The same picker and Play button as Settings → Sounds and notifications (notify.js soundPicker).
    if (typeof setChatSound === 'function' && typeof soundPicker === 'function') {
      for (const [receive, label, list] of [[false, 'Send sound', SEND_SOUNDS], [true, 'Receive sound', RECEIVE_SOUNDS]]) {
        row.append(soundPicker(label, receive, list, chatSound(address, receive) || '', (value) => setChatSound(address, receive, value)));
      }
    }
    const hide = typeof privateDetailsButton === 'function' ? privateDetailsButton(address) : null;
    if (hide) row.append(hide);
  };
  draw();
  chat.append(row, element('p', 'Muted chats don’t notify or chime, for as long as you choose; messages still arrive.', 'muted'));
  // Block is for one person; in a group, each member's own page has it.
  // On a person's page, one Block for the whole person stands in for these.
  if (block && !threadIsGroup(key)) chat.append(blockControl(threadTitle(key), [address]));
  // Sender type, for one-to-one texts as on the phone (its conversation details): merged with the phone's.
  if (['sms', 'mms', '', undefined].includes(threadProtocol(key)) && !address.startsWith('mms:')) {
    const select = element('select', '');
    select.id = 'chat-sender-type';
    for (const [value, label] of [['', 'Automatic'], ['automated', 'Automated sender'], ['person', 'A person']]) {
      const option = element('option', label);
      option.value = value;
      select.append(option);
    }
    select.value = chatState().senders?.[address] || '';
    select.addEventListener('change', () => {
      const state = chatState();
      const senders = {...(state.senders || {})};
      if (select.value) senders[address] = select.value; else delete senders[address];
      saveChats({...state, senders});
      showMessages(true);
    });
    chat.append(field('Sender type', select, 'Automated senders, like codes and alerts, get their own bubble color. Automatic decides from the number.'));
  }
  // Customize: this chat's theme, colors, and wallpaper on a page of their own, as on the phone (look.js).
  let wall = null;
  if (typeof openChatAppearance === 'function') {
    wall = element('section', '', 'settings-section');
    wall.append(element('h3', 'Customize'));
    const row = element('button', '', 'settings-row');
    row.type = 'button';
    const words = element('span', '', 'settings-words');
    words.append(element('strong', 'Theme and wallpaper'), element('small', chatAppearanceLabel(address)));
    const icon = element('span', '', 'settings-icon');
    if (typeof settingsIcon === 'function') icon.append(settingsIcon('palette'));
    const chevron = element('span', '', 'settings-chevron');
    if (typeof settingsIcon === 'function') chevron.append(settingsIcon('chevron'));
    row.append(icon, words, chevron);
    row.addEventListener('click', () => openChatAppearance(key, () => (typeof openDetails === 'function' && active === key
      ? openDetails().catch(showError) : closeDetailsPage())));
    wall.append(row);
  }
  return {conversation: chat, code: lockSection(address, key), wallpaper: wall};
}

// Conversation details: a full page in the chat pane, like the phone's (ConversationDetails in ProfileEditor.kt),
// opened from the chat's name or avatar, its ⓘ button, or Details in the inbox menu.

// The sample groups' people, as on the phone (MainActivity SAMPLE_GROUPS). Fictional names, 555-01xx numbers, example.org.
const SAMPLE_MEMBERS = {
  'mms:+12025550131,+12025550142': [['Sam Rivera', '+12025550131'], ['Jordan Ellis', '+12025550142']],
  'sample-photo-walk': [['Ana Ortiz', '+12025550155'], ['Leo Park', '+12025550166'], ['Maya Chen', '+12025550123']],
  'sample-radio-club': [['Kestrel', '@kestrel:example.org'], ['Orbital', '@orbital:example.org'], ['Mosaic', '@mosaic:example.org']],
};
// IRC channels' live member lists and topics, from the server (main.py /api/inbox "channels").
let ircChannels = {};
const looksLikeHandle = (value) => /^[@#!+]|^[^\s@]+@[^\s@]+\.[^\s@]+$|^@?[^\s:]+:[^\s]+$|^\+?[\d ().-]{5,}$/.test(value);

/** Everyone in a group chat besides you: name, address or handle, and protocol. */
function threadMembers(key) {
  if (!key) return [];
  const address = threadAddress(key);
  const protocol = threadProtocol(key);
  const found = [];
  const add = (name, handle = '', via = protocol) => {
    name = String(name || '').trim();
    handle = String(handle || '').trim();
    if (!name && !handle) return;
    const same = (a, b) => !!a && !!b && a.toLowerCase() === b.toLowerCase();
    const known = found.find((member) => same(member.name, name || handle) || same(member.address, handle) || same(member.address, name));
    if (known) { if (!known.address && handle) known.address = handle; return; }
    found.push({name: name || handle, address: handle, protocol: via});
  };
  if (sampleOn) for (const [name, handle] of SAMPLE_MEMBERS[address] || []) add(name, handle);
  if (address.startsWith('mms:')) {
    // Group texts: the numbers are in the address, and the phone sends their names, in order, as the title.
    const numbers = address.slice(4).split(',').filter(Boolean);
    const names = (threads.get(key) || []).find((row) => row.title)?.title?.split(', ') || [];
    numbers.forEach((number, index) => add(names.length === numbers.length ? names[index] : number, number, 'mms'));
  }
  const route = typeof routeFor === 'function' ? routeFor(key) : null;
  for (const name of route?.members || []) add(name, looksLikeHandle(name) ? name : '');
  for (const nick of ircChannels[address]?.members || []) add(nick, nick, 'irc');
  for (const row of threads.get(key) || []) {
    if (row.type === 1 && row.author && !row.event) add(row.author, looksLikeHandle(row.author) ? row.author : '', row.protocol || protocol);
  }
  return found;
}

/** Group chats: group texts, group rooms and channels, the sample groups, and any chat with more than one sender. */
function threadIsGroup(key) {
  if (!key) return false;
  const address = threadAddress(key);
  if (address.startsWith('mms:') || ircChannels[address] || (sampleOn && SAMPLE_MEMBERS[address])) return true;
  const route = typeof routeFor === 'function' ? routeFor(key) : null;
  if (route?.group) return true;
  return new Set((threads.get(key) || []).filter((row) => row.type === 1 && row.author).map((row) => row.author)).size > 1;
}

const protocolName = (protocol) => protocol === 'rcs' ? 'RCS preview' : labels[protocol] || 'SMS';

/** The line under a chat's name: its protocol, or for a group how many people are in it, as on the phone. */
function headerSubtitle(key) {
  const protocol = threadProtocol(key);
  if (automatedThread(key)) return 'SMS · Automated sender';
  // "from alice@example.org" when the service has more than one account (servers.js).
  const via = typeof accountVia === 'function' && typeof routeFor === 'function' ? accountVia(routeFor(key)) : '';
  if (!threadIsGroup(key)) return (sampleOn ? 'Sample ' : '') + protocolName(protocol) + via;
  const count = threadMembers(key).length + 1;
  return (sampleOn ? 'Sample group · ' : '') + count + ' members · ' + protocolName(protocol) + via;
}

function detailsPageNode() {
  let page = document.getElementById('details-page');
  if (!page) {
    page = element('section', '', 'details-page');
    page.id = 'details-page';
    page.hidden = true;
    page.setAttribute('aria-labelledby', 'details-title');
    page.addEventListener('keydown', (event) => {
      if (event.key !== 'Escape' || event.defaultPrevented) return;
      event.preventDefault();
      page.querySelector('.details-head .sheet-back')?.click();
    });
    document.querySelector('.thread-pane').append(page);
  }
  return page;
}

/** Shows [nodes] as a full page over the chat. [back] runs for Back and Esc; by default it returns to the chat. */
function detailsPage(title, nodes, back) {
  const page = detailsPageNode();
  const head = element('div', '', 'details-head');
  const button = element('button', '', 'sheet-back');
  button.type = 'button';
  const arrow = element('span', '‹');
  arrow.setAttribute('aria-hidden', 'true');
  button.append(arrow, document.createTextNode(' Back'));
  button.setAttribute('aria-label', back ? 'Back' : 'Back to the chat');
  button.addEventListener('click', () => (back ? back() : closeDetailsPage()));
  const heading = element('h2', title);
  heading.id = 'details-title';
  heading.tabIndex = -1;
  head.append(button, heading);
  const body = element('div', '', 'details-body');
  body.append(...nodes.filter(Boolean));
  page.replaceChildren(head, body);
  page.hidden = false;
  get('workspace').dataset.details = 'true';
  page.scrollTop = 0;
  heading.focus({preventScroll: true});
}

function closeDetailsPage(focus = true) {
  const page = document.getElementById('details-page');
  if (!page || page.hidden) return;
  page.hidden = true;
  page.replaceChildren();
  delete get('workspace').dataset.details;
  if (focus) (get('details').hidden ? get('conversation') : get('details')).focus();
}

/** The big avatar, name, and line at the top of a details page. */
function detailsHero(name, line, lock) {
  const hero = element('div', '', 'details-hero');
  hero.append(typeof avatarFor === 'function' ? avatarFor(name, 'details-avatar') : element('span', initials(name), 'avatar details-avatar'),
    element('h3', name));
  if (line) hero.append(element('p', line, 'muted'));
  if (lock) hero.append(lock);
  return hero;
}

/** One labelled row with a value and Copy, for addresses and numbers. */
/** Puts [text] on the clipboard: the browser's clipboard where it's allowed, else the older copy command (plain http). */
async function copyPlainText(text) {
  try {
    if (navigator.clipboard?.writeText && window.isSecureContext) { await navigator.clipboard.writeText(text); return true; }
  } catch (error) { /* falls back below */ }
  const field = Object.assign(document.createElement('textarea'), {value: text, readOnly: true});
  field.style.cssText = 'position:fixed;inset-inline-start:-9999px;top:0;opacity:0';
  document.body.append(field);
  field.select();
  let copied = false;
  try { copied = document.execCommand('copy'); } catch (error) { copied = false; }
  field.remove();
  return copied;
}

/** A number, username, or address on a details or contact page: a tap anywhere on it copies it. */
function detailRow(label, value, extra) {
  const row = element('div', '', 'detail-row');
  const words = element('button', '', 'detail-words detail-copy');
  words.type = 'button';
  words.setAttribute('aria-label', 'Copy ' + label + ': ' + value);
  words.append(element('strong', value), element('small', label));
  const hint = element('span', 'Copy', 'detail-copy-hint');
  hint.setAttribute('aria-hidden', 'true');
  words.addEventListener('click', async () => {
    const copied = await copyPlainText(value);
    hint.textContent = copied ? 'Copied' : 'Select to copy';
    if (typeof say === 'function') say(copied ? 'Copied ' + value + '.' : 'Couldn’t copy. Press and hold it to select it.', !copied);
    clearTimeout(words.reset);
    words.reset = setTimeout(() => { hint.textContent = 'Copy'; }, 1800);
  });
  row.append(words);
  if (extra) row.append(extra);
  row.append(hint);
  return row;
}

/** Every address known for a one-to-one chat: its number or handle, and any address linked to it. */
function contactAddresses(key) {
  const address = threadAddress(key);
  const out = [];
  const add = (label, value) => { if (value && !out.some(([, known]) => known.toLowerCase() === value.toLowerCase())) out.push([label, value]); };
  const route = typeof routeFor === 'function' ? routeFor(key) : null;
  if (!/^(web|sample|irc)-/.test(address)) add(automatedThread(key) ? 'Automated sender · SMS' : protocolName(threadProtocol(key)), address);
  if (route) add(protocolName(route.protocol) + (typeof accountVia === 'function' ? accountVia(route) : ''), route.target);
  for (const linked of (typeof routes === 'undefined' ? [] : routes)) if (linked.address === address) add(protocolName(linked.protocol), linked.target);
  // The same person in another chat, when chats aren't combined.
  const title = threadTitle(key);
  for (const other of threads.keys()) {
    if (other === key || threadTitle(other) !== title || threadIsGroup(other)) continue;
    const otherRoute = typeof routeFor === 'function' ? routeFor(other) : null;
    add(protocolName(threadProtocol(other)), otherRoute ? otherRoute.target : threadAddress(other));
  }
  return out;
}

/** The chat a group member also has with you, if any. */
function memberThread(member) {
  for (const key of threads.keys()) {
    if (threadIsGroup(key)) continue;
    const route = typeof routeFor === 'function' ? routeFor(key) : null;
    const address = threadAddress(key);
    if (member.address && (address === member.address || route?.target?.toLowerCase() === member.address.toLowerCase())) return key;
    if (threadTitle(key) === member.name) return key;
  }
  return '';
}

/** The Members card: everyone in the group. Tapping someone opens their details, with Back returning here. */
// More than ten people fold up to the first five, with a button to show everyone. The phone uses the same numbers
// (MemberLists.kt).
const MEMBERS_FOLD_OVER = 10;
const MEMBERS_PREVIEW = 5;

/** The members to show: everyone when [expanded] or when there are ten or fewer, otherwise the first five. */
function visibleMembers(members, expanded) {
  return !expanded && members.length > MEMBERS_FOLD_OVER ? members.slice(0, MEMBERS_PREVIEW) : members;
}

/** The button under a folded list, or '' when the list doesn't fold. */
function membersToggleLabel(count, expanded) {
  if (count <= MEMBERS_FOLD_OVER) return '';
  return expanded ? 'Show fewer' : 'Show all ' + count + ' members';
}

function memberList(key, members) {
  const section = element('section', '', 'settings-section');
  section.append(element('h3', 'Members'));
  const list = element('div', '', 'member-list');
  list.id = 'member-list-' + Math.random().toString(36).slice(2, 8);
  let expanded = false;
  const toggle = element('button', '', 'quiet member-toggle');
  toggle.type = 'button';
  toggle.setAttribute('aria-controls', list.id);
  const draw = () => {
    list.replaceChildren();
    for (const member of visibleMembers(members, expanded)) {
      const row = element('button', '', 'member-row');
      row.type = 'button';
      const words = element('span', '', 'detail-words');
      words.append(element('strong', member.name), element('small', [member.address !== member.name ? member.address : '', protocolName(member.protocol)].filter(Boolean).join(' · ')));
      row.append(typeof avatarFor === 'function' ? avatarFor(member.name) : element('span', initials(member.name), 'avatar'), words,
        element('span', '›', 'chevron'));
      row.setAttribute('aria-label', member.name + ', ' + (member.address && member.address !== member.name ? member.address + ', ' : '') + protocolName(member.protocol) + '. Open details');
      row.addEventListener('click', () => openMemberDetails(key, member));
      list.append(row);
    }
    if (!members.length) list.append(element('p', 'No one else has written here yet.', 'muted'));
    toggle.textContent = membersToggleLabel(members.length, expanded);
    toggle.hidden = !toggle.textContent;
    toggle.setAttribute('aria-expanded', String(expanded));
  };
  toggle.addEventListener('click', () => { expanded = !expanded; draw(); toggle.focus(); });
  draw();
  section.append(list, toggle);
  return section;
}

/** A group member's contact page (people.js), with Back returning to the group's details. */
function openMemberDetails(groupKey, member) {
  const backToGroup = () => { select(groupKey); openDetails().catch(showError); };
  if (typeof openMemberContact === 'function') { openMemberContact(member, backToGroup).catch(showError); return; }
  const own = memberThread(member);
  if (own) { select(own); openDetails({back: backToGroup}).catch(showError); return; }
  const info = element('section', '', 'settings-section');
  info.append(element('h3', 'Contact info'));
  if (member.address) info.append(detailRow(protocolName(member.protocol), member.address));
  else info.append(element('p', 'Only their name is known here.', 'muted'));
  const shared = element('section', '', 'settings-section');
  shared.append(element('h3', 'In this group'), element('p', threadTitle(groupKey), 'muted'));
  const nodes = [detailsHero(member.name, (sampleOn ? 'Sample contact · ' : '') + protocolName(member.protocol)), info, shared];
  // A number can get a new text; it waits for your phone.
  if (!sampleOn && /^\+?[\d ().-]{5,}$/.test(member.address) && senderAddress(member.address)) {
    const text = element('button', 'Text ' + member.name, 'primary');
    text.type = 'button';
    text.addEventListener('click', () => { closeDetailsPage(false); select(''); get('address').value = member.address; get('body').focus(); });
    info.append(text);
  }
  detailsPage(member.name, nodes, backToGroup);
}

/** Photos and files sent in this chat, newest first. */
function sharedMedia(key) {
  const section = element('section', '', 'settings-section');
  section.append(element('h3', 'Photos and files'));
  const files = (threads.get(key) || []).filter((row) => row.attachment).reverse().slice(0, 24);
  if (!files.length) { section.append(element('p', 'Photos, videos, and files you share here show up here.', 'muted')); return section; }
  const grid = element('div', '', 'media-grid');
  for (const message of files) {
    const tile = element('div', '', 'media-tile');
    if (!(typeof attachmentPicture === 'function' && attachmentPicture(message, tile))) {
      const file = element('button', '📎 ' + message.attachment.name, 'file-card');
      file.type = 'button';
      file.addEventListener('click', () => download(message).catch(showError));
      tile.append(file);
    }
    grid.append(tile);
  }
  section.append(grid);
  return section;
}

// The chat's name and avatar open its details too.
(() => {
  const info = get('head-info');
  const open = () => { if (active && threadAddress(active)) openDetails().catch(showError); };
  info.addEventListener('click', open);
  info.addEventListener('keydown', (event) => {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    open();
  });
  const sync = () => {
    const on = !!active && !!threadAddress(active);
    info.classList.toggle('opens', on);
    if (on) { info.setAttribute('role', 'button'); info.tabIndex = 0; info.setAttribute('aria-label', 'Conversation details for ' + threadTitle(active)); }
    else { info.removeAttribute('role'); info.removeAttribute('tabindex'); info.removeAttribute('aria-label'); }
  };
  new MutationObserver(sync).observe(get('recipient'), {childList: true, characterData: true, subtree: true});
  sync();
})();

// More in a message's ⋯ menu (app.js messageActions): any emoji, select text, share, details, and delete for me.

function firstEmoji(text) {
  const value = text.trim();
  const first = window.Intl?.Segmenter ? [...new Intl.Segmenter(undefined, {granularity: 'grapheme'}).segment(value)][0]?.segment : [...value][0];
  return first && isEmoji(first) ? first : null;
}

function moreMessageActions(message, row, {action, quick, more, sendable}) {
  const menu = () => row.querySelector('details.message-tools');
  if (sendable && message.body) {
    const plus = element('button', '+', 'more-emoji');
    plus.type = 'button';
    plus.setAttribute('aria-label', 'More emoji');
    plus.addEventListener('click', () => {
      const existing = quick.parentElement.querySelector('.emoji-form');
      if (existing) { existing.remove(); return; }
      const form = element('form', '', 'emoji-form');
      const input = Object.assign(element('input', ''), {placeholder: 'Type or paste an emoji', maxLength: 16, autocomplete: 'off'});
      input.setAttribute('aria-label', 'Emoji');
      const go = element('button', 'React', 'primary');
      form.append(input, go);
      form.addEventListener('submit', (event) => {
        event.preventDefault();
        const emoji = firstEmoji(input.value);
        if (!emoji) { input.setCustomValidity('Use an emoji'); input.reportValidity(); return; }
        menu().open = false;
        reactWith(message, row, emoji);
      });
      input.addEventListener('input', () => input.setCustomValidity(''));
      quick.after(form);
      input.focus();
    });
    quick.append(plus);
  }
  if (message.body && !message.attachment) {
    action('Select text', () => {
      const sheet = dialog('Select text');
      const text = element('p', (typeof parseEffect === 'function' && parseEffect(message.body)?.words) || message.body, 'selectable settings-section');
      sheet.append(text);
      sheet.showModal();
      const range = document.createRange();
      range.selectNodeContents(text);
      getSelection().removeAllRanges();
      getSelection().addRange(range);
    });
    if (navigator.share) action('Share', () => navigator.share({text: message.body}).catch(() => {}));
  }
  // A photo or video copies and shares itself, the file rather than its name (media.js); a set shares every item.
  if (message.attachment && typeof setMedia === 'function' && setMedia(message)) {
    const set = typeof messageSets !== 'undefined' ? messageSets.get(message.id) : null;
    if (!set && /^image\//.test(message.attachment.mime || '') && navigator.clipboard?.write) action('Copy photo', () => copyPhoto(message).catch(showError));
    if (mediaWords(message)) action('Copy text', () => navigator.clipboard?.writeText(mediaWords(message)));
    if (navigator.canShare) action(set ? 'Share all ' + set.length : 'Share', () => shareMedia(set || [message]).catch(showError));
  }
  action('Message details', () => messageDetails(message));
  // A set of photos and videos (media.js): show each as its own message again, for Reply, React, and Delete.
  // A photo or video from a set shown one by one: put the whole set back together.
  if (typeof openedSets !== 'undefined' && openedSets.has(message.id)) {
    action('Show as a set', () => {
      const first = openedSets.get(message.id);
      for (const [id, owner] of [...openedSets]) if (owner === first) openedSets.delete(id);
      showMessages(true);
    });
  }
  if (typeof messageSets !== 'undefined' && messageSets.has(message.id)) {
    action('Show one by one', () => { for (const one of messageSets.get(message.id)) openedSets.set(one.id, message.id); showMessages(true); });
  }
  if (message.type === 1 && active) action('Mark unread from here', () => markUnreadFrom(active, message));
  const removable = sampleOn || (internet(message.protocol) && /^[A-Za-z0-9_-]{1,120}$/.test(message.id || ''));
  if (removable && typeof confirmButton === 'function') {
    // A set of photos and videos (media.js) deletes every item.
    const set = typeof messageSets !== 'undefined' ? messageSets.get(message.id) : null;
    more.append(confirmButton(set ? 'Delete all ' + set.length + ' for me' : 'Delete for me', 'Tap again to delete', async () => {
      menu().open = false;
      if (set) await deleteAllForMe(set); else await deleteForMe(message);
    }, 'delete-for-me'));
  }
}

async function deleteAllForMe(list) {
  const ids = new Set();
  for (const message of list) {
    if (!sampleOn) { try { await api('protocols/delete', {id: message.id}); } catch (error) { showError(error); break; } }
    ids.add(message.id);
  }
  inbox = inbox.filter((row) => !ids.has(row.id));
  rebuildThreads();
  showThreads();
  showMessages(true);
  say('Deleted ' + ids.size + ' from FluidMessages Web. Other people keep their copy.');
}

async function deleteForMe(message) {
  if (sampleOn) inbox = inbox.filter((row) => row.id !== message.id);
  else {
    try { await api('protocols/delete', {id: message.id}); } catch (error) { showError(error); return; }
    inbox = inbox.filter((row) => row.id !== message.id);
  }
  rebuildThreads();
  showThreads();
  showMessages(true);
  say('Deleted from FluidMessages Web. Other people keep their copy.');
}

function messageDetails(message) {
  const sheet = dialog('Message details');
  const box = element('section', '', 'settings-section');
  // Time, status, and how it went (media.js); a set adds each photo or video with its own status.
  const set = typeof messageSets !== 'undefined' ? messageSets.get(message.id) : null;
  const rows = messageInfoRows(message, false);
  if (set) {
    rows.splice(1, 1, ['Status', setStatus(set)]);
    rows.push(['Items', set.length + ' in this set']);
  }
  const list = detailRows(rows);
  const add = (term, value) => { if (value) list.append(element('dt', term), element('dd', value)); };
  if (message.attachment && !set) add('File', message.attachment.name + ' · ' + Math.max(1, Math.round((message.attachment.size || 0) / 1024)) + ' KB');
  if (message.reactions?.size) add('Reactions', [...message.reactions].map(([who, emoji]) => emoji + ' ' + (who === 'me' ? 'you' : who.replace(/^from:/, '') || 'them')).join(', '));
  box.append(list);
  if (set) {
    box.append(element('h3', 'Each item'));
    const items = element('ol', '', 'set-items');
    for (const one of set) {
      const video = /^video\//.test(one.attachment.mime || '');
      items.append(element('li', (video ? 'Video' : 'Photo') + ' · ' + Math.max(1, Math.round((one.attachment.size || 0) / 1024)) + ' KB · '
        + statusWords(one) + ' · ' + clock(one.date)));
    }
    box.append(items);
  }
  if (message.earlier?.length) {
    box.append(element('h3', 'Earlier versions'));
    for (const version of message.earlier) box.append(element('p', typeof plainPreview === 'function' ? plainPreview(version) : version, 'earlier-version'));
  }
  sheet.append(box);
  sheet.showModal();
}

// The sample chats: fictional people and messages, drawn only in this page. Nothing is sent or saved.

let sampleOn = false;
let sampleSeq = 0;
let sampleChats = NO_CHATS();
let sampleSender = 'me';
let sampleSaved = null;
const sampleBlobs = new Map();

// Each visit's messages get new ids, so an effect sent in the sample inbox plays even after an earlier visit.
let sampleRun = '';
const sampleId = () => 'sample-' + sampleRun + '-' + (++sampleSeq);

// The sample's link preview, photo, and voice message come from this page, never from another site or the server's
// file store: the preview and its picture are filled in before they're asked for (cards.js previews and cardBlobs),
// the photo is the phone's own sample picture (/samples/lakeside.webp), and the voice message is a few soft tones.
const SAMPLE_LINK = 'https://cafe.example.org/harbor-street';
const SAMPLE_PREVIEW = {site: 'cafe.example.org', title: 'Harbor Street Café', description: 'A sample page: coffee, pastries, and a quiet back room.',
  image: 'https://cafe.example.org/sample-cover.png'};
const SAMPLE_COVER = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 90">'
  + '<rect width="160" height="90" fill="#f3d9b1"/><rect y="62" width="160" height="28" fill="#b9825a"/>'
  + '<path d="M58 34h40v22a14 14 0 0 1-14 14h-12a14 14 0 0 1-14-14z" fill="#fff"/><path d="M98 40h6a8 8 0 0 1 0 16h-6" fill="none" stroke="#fff" stroke-width="5"/>'
  + '<path d="M70 26c-4-6 4-8 0-14M82 26c-4-6 4-8 0-14" fill="none" stroke="#8a5a3c" stroke-width="3" stroke-linecap="round"/></svg>');
const SAMPLE_LEAH = 'leah.morgan@example.org';

/** A short voice message made here: a few seconds of soft, speech-like tones as an 8 kHz WAV. */
function sampleVoiceBlob(seconds = 4) {
  const rate = 8000, count = rate * seconds;
  const bytes = new Uint8Array(44 + count);
  const view = new DataView(bytes.buffer);
  const text = (offset, value) => [...value].forEach((char, index) => { bytes[offset + index] = char.charCodeAt(0); });
  text(0, 'RIFF'); view.setUint32(4, 36 + count, true); text(8, 'WAVE'); text(12, 'fmt ');
  view.setUint32(16, 16, true); view.setUint16(20, 1, true); view.setUint16(22, 1, true); view.setUint32(24, rate, true);
  view.setUint32(28, rate, true); view.setUint16(32, 1, true); view.setUint16(34, 8, true); text(36, 'data'); view.setUint32(40, count, true);
  for (let index = 0; index < count; index++) {
    const time = index / rate;
    const syllable = time < seconds - .25 ? Math.max(0, Math.sin(Math.PI * time * 3.1)) ** 2 : 0;
    const pitch = 170 + 35 * Math.sin(time * 2.3);
    const wave = Math.sin(2 * Math.PI * pitch * time) * .55 + Math.sin(4 * Math.PI * pitch * time) * .2;
    bytes[44 + index] = 128 + Math.round(wave * syllable * 56);
  }
  return new Blob([bytes], {type: 'audio/wav'});
}

/** Puts the sample's own preview, photo, and voice message where the cards look for them, so nothing is fetched for them. */
function seedSampleMedia(rows) {
  if (typeof previews !== 'undefined') previews.set(SAMPLE_LINK, Promise.resolve(SAMPLE_PREVIEW));
  if (typeof cardBlobs === 'undefined') return;
  cardBlobs.set('/api/picture?url=' + encodeURIComponent(SAMPLE_PREVIEW.image), Promise.resolve(SAMPLE_COVER));
  for (const row of rows) {
    if (!row.attachment) continue;
    const path = '/api/protocols/file?id=' + encodeURIComponent(row.id);
    // Audio and video are kept under their type too (authorizedBlob in cards.js).
    if (row.attachment.kind === 'voice') cardBlobs.set(path + '#' + row.attachment.mime, Promise.resolve(blobUrl(sampleVoiceBlob(Math.round(row.attachment.duration / 1000)))));
    else cardBlobs.set(path, fetch('/samples/lakeside.webp').then((response) => (response.ok ? response.blob() : null))
      .then((blob) => (blob ? blobUrl(blob) : null)).catch(() => null));
  }
}

function forgetSampleMedia() {
  if (typeof previews !== 'undefined') previews.delete(SAMPLE_LINK);
  if (typeof cardBlobs === 'undefined') return;
  for (const key of [...cardBlobs.keys()]) if (key.includes('id=sample-') || key.includes(encodeURIComponent(SAMPLE_PREVIEW.image))) cardBlobs.delete(key);
}

/**
 * Everything FluidMessages does, with fictional people: one-to-one chats on every service and groups (for Favorites,
 * Groups, Direct messages, and each service's filter), unread chats, a chat muted for a few hours and a muted server,
 * a link preview, a disappearing message, a chat setting notice, a poll, an event with RSVPs, a game, reactions,
 * invisible ink, an edited message, a photo, a voice message, an automated sender, and the sample servers' channels
 * and rooms (servers.js SAMPLE_DIRECTORY). Same people as the phone's sample.
 */
function sampleMessages() {
  sampleRun = Date.now().toString(36);
  const now = Date.now();
  const minute = 60000;
  const rows = [];
  const add = (address, protocol, title, body, type, ago, author = '', read = 1) => {
    const row = {id: sampleId(), address, protocol, title, body, type, date: now - ago * minute, read, author};
    rows.push(row);
    return row;
  };
  const maya = '+12025550123';
  add(maya, 'sms', 'Maya Chen', 'Coffee at ten?', 1, 97);
  add(maya, 'sms', 'Maya Chen', 'Here’s the place: ' + SAMPLE_LINK, 1, 96);
  // A chat setting notice, shown locally as the outlined note a real one gets (cards.js). The messages after it
  // disappear a day after they were sent, with the ⏱ beside their time.
  if (typeof timerNoticeText === 'function') add(maya, 'sms', 'Maya Chen', timerNoticeText(86400), 2, 92);
  for (const row of [add(maya, 'sms', 'Maya Chen', 'See you there!', 2, 90),
    add(maya, 'sms', 'Maya Chen', 'Bring the *good* beans this time ☕ and ||the secret recipe||', 1, 88)]) row.expires = row.date + 86400000;
  // Maya likes your message. " (my message)" would mean she liked her own, so it wouldn't fold onto yours.
  add(maya, 'sms', 'Maya Chen', 'Liked “See you there!”', 1, 87);
  const jordan = '+12025550142';
  add(jordan, 'sms', 'Jordan Ellis', 'Did you get the invite?', 2, 150);
  add(jordan, 'sms', 'Jordan Ellis', typeof effectText === 'function' ? effectText('Surprise party for Sam, Friday at Nora’s 🤫', 'Invisible ink')
    : 'Surprise party for Sam, Friday at Nora’s 🤫', 1, 146);
  add(jordan, 'sms', 'Jordan Ellis', 'My lips are sealed 🤐', 2, 140);
  const elena = '@elenavasquez:example.org';
  add(elena, 'matrix', 'Elena Vasquez', 'Can you send the directions? I’m driving later.', 2, 215);
  const voice = add(elena, 'matrix', 'Elena Vasquez', 'Voice message.wav', 1, 205);
  voice.attachment = {name: 'Voice message.wav', mime: 'audio/wav', size: 32044, kind: 'voice', duration: 4000};
  add(elena, 'matrix', 'Elena Vasquez', 'Got it, thank you!', 2, 200);
  const amir = 'amir@example.org';
  add(amir, 'xmpp', 'Amir Nasser', 'Rematch? 😄', 1, 180);
  if (typeof gameText === 'function') add(amir, 'xmpp', 'Amir Nasser', gameText('ttt', 'smplttt1', true, ['5'], 'I took the middle. Your move!'), 1, 178);
  // Muted for a few hours (startSample): its bell shows in the row, and it doesn't count as unread.
  add(SAMPLE_LEAH, 'email', 'Leah Morgan', 'The newsletter draft is ready. Notes by Thursday?', 1, 130, '', 0);
  const plans = 'mms:+12025550131,+12025550142';
  add(plans, 'mms', 'Weekend Plans', 'Who’s in for Saturday?', 1, 300, 'Sam Rivera');
  add(plans, 'mms', 'Weekend Plans', '📊 Poll: Where should we hike?\n1. Ridge loop\n2. Lake trail\n3. Pine meadow\nReply with a number to vote · poll smpl01', 2, 290);
  add(plans, 'mms', 'Weekend Plans', '2', 1, 280, 'Jordan Ellis');
  add(plans, 'mms', 'Weekend Plans', '🗳️ Ridge loop · voted in “Where should we hike?” (poll smpl01)', 1, 275, 'Sam Rivera');
  const saturday = new Date(now + 3 * 86400000);
  saturday.setHours(9, 0, 0, 0);
  if (typeof eventText === 'function') {
    add(plans, 'mms', 'Weekend Plans', eventText({title: 'Saturday hike', start: saturday.getTime(), end: saturday.getTime() + 4 * 3600000, allDay: false,
      location: 'Ridge trailhead', notes: 'Bring water and a snack'}), 2, 260);
    add(plans, 'mms', 'Weekend Plans', 'yes', 1, 250, 'Jordan Ellis');
  }
  const walk = 'sample-photo-walk';
  add(walk, 'rcs', 'Photo Walk', 'Golden hour starts at six!\n(sent with Confetti 🎉)', 1, 40, 'Ana Ortiz');
  const photo = add(walk, 'rcs', 'Photo Walk', 'The lake just before sunset.', 1, 38, 'Ana Ortiz');
  photo.attachment = {name: 'lakeside.webp', mime: 'image/webp', size: 158998, kind: 'photo'};
  add(walk, 'rcs', 'Photo Walk', '🎲 Rolled 2d6: 3 + 5 = 8', 2, 35);
  // Unread chats, for the inbox filter's Unread.
  add(walk, 'rcs', 'Photo Walk', 'I’ll bring the tripod', 1, 30, 'Leo Park', 0);
  // An automated sender (a short code), like the phone's Trail Alerts; your reply shows in the automated color.
  add('55123', 'sms', 'Trail Alerts', 'Trail update: the south entrance is open. Reply STOP to stop receiving these messages.', 1, 600);
  add('55123', 'sms', 'Trail Alerts', 'STOP', 2, 598);
  const radio = 'sample-radio-club';
  add(radio, 'matrix', 'Radio Club', 'Antenna night is Thursday', 2, 70);
  add(radio, 'matrix', 'Radio Club', '✏️ Edited “Antenna night is Thursday” to: Antenna night is Friday at 7', 2, 69);
  add(radio, 'matrix', 'Radio Club', 'Loved “Antenna night is Friday at 7”', 1, 60, 'Kestrel');
  add(radio, 'matrix', 'Radio Club', 'I can bring the analyzer', 1, 58, 'Kestrel', 0);
  // The sample servers' channels and rooms (servers.js), under Messages → Communities. Garden Commons is muted.
  add('sample-irc-astronomy', 'irc', '#astronomy', 'Saturn is high after 9 tonight', 1, 400, 'vega');
  add('sample-irc-astronomy', 'irc', '#astronomy', 'Anyone tried the new 2x Barlow?', 1, 380, 'nightowl');
  add('sample-irc-astronomy', 'irc', '#astronomy', 'Clear skies forecast through Sunday!', 1, 25, 'orion', 0);
  add('sample-irc-telescopes', 'irc', '#telescopes', 'Collimate at night, once the mirror settles', 1, 3000, 'dob_dan');
  add('sample-irc-telescopes', 'irc', '#telescopes', 'Thanks, that fixed my blurry stars', 2, 2990);
  add('sample-irc-meteors', 'irc', '#meteor-watch', 'Peak is Thursday before dawn. Look northeast.', 1, 900, 'perseid');
  add('sample-mx-seeds', 'matrix', 'Seed Swap', 'I have extra sunflower seeds if anyone wants some 🌻', 1, 55, 'Fern', 0);
  add('sample-mx-allotments', 'matrix', 'Allotment News', 'Water days are Tuesday and Saturday this month', 1, 1500, 'Plot Steward');
  add('sample-mx-compost', 'matrix', 'Compost Corner', 'Remember: browns, greens, browns 🍂', 1, 4300, 'Moss');
  add('+12025550188', 'sms', 'Old Neighbor', 'Thanks again for the ladder!', 1, 4000);
  add('+12025550199', 'sms', '', 'You won a prize! Reply YES to claim', 1, 2000);
  // A message request from a new number (requests.js).
  if (typeof sampleRequestRows === 'function') sampleRequestRows(add);
  return rows.sort((a, b) => b.date - a.date);
}

function sampleBanner() {
  let banner = document.getElementById('sample-banner');
  if (!sampleOn) { banner?.remove(); return; }
  if (!banner) {
    banner = element('div', '', 'sample-banner');
    banner.id = 'sample-banner';
    banner.setAttribute('role', 'status');
    document.querySelector('.sidebar-head').after(banner);
  }
  banner.replaceChildren();
  const words = element('span', '');
  words.append(element('strong', 'Sample inbox — nothing here is sent'), element('small', 'Fictional people. Your own chats come back when you exit.'));
  const exit = element('button', 'Exit', 'quiet');
  exit.type = 'button';
  exit.setAttribute('aria-label', 'Exit the sample inbox');
  exit.addEventListener('click', exitSample);
  banner.append(words, exit);
  // Send as: you, or someone in the group, to try reactions, polls, and games from both sides.
  const people = [...new Set((threads.get(active) || []).filter((row) => row.author).map((row) => row.author))];
  if (people.length) {
    const who = element('select', '');
    for (const name of ['me', ...people]) who.append(Object.assign(element('option', name === 'me' ? 'Send as me' : 'Send as ' + name), {value: name}));
    who.value = people.includes(sampleSender) ? sampleSender : 'me';
    who.setAttribute('aria-label', 'Send as');
    who.addEventListener('change', () => { sampleSender = who.value; });
    banner.append(who);
  } else sampleSender = 'me';
}

let sampleExit = null;

/** Opens the sample inbox. [onExit] runs after Exit, like returning to the setup guide (welcome.js). */
function startSample(options) {
  closeDetailsPage(false);
  if (!sampleOn || typeof options?.onExit === 'function') sampleExit = typeof options?.onExit === 'function' ? options.onExit : null;
  if (typeof showSection === 'function') showSection('messages');  // From the Settings tab too.
  if (!sampleOn) sampleSaved = {routes: typeof routes === 'undefined' ? [] : routes};
  sampleOn = true;
  sampleSeq = 0;
  // A chat muted for 6 hours and a whole server muted until you unmute it, so the bell and Unmute can be tried.
  sampleChats = {...NO_CHATS(), pinned: ['mms:+12025550131,+12025550142'], archived: ['+12025550188'], blocked: ['+12025550199'],
    muted: [SAMPLE_LEAH, SERVER_MUTE + 'sample:matrix'], mute_until: {[SAMPLE_LEAH]: Date.now() + 6 * 3600000}};
  // Only the sample's own servers and rooms while it's open: your joined channels and linked chats stay out of it.
  if (typeof routes !== 'undefined') routes = typeof sampleServerRoutes === 'function' ? sampleServerRoutes() : [];
  if (typeof sampleCommunity !== 'undefined') Object.assign(sampleCommunity, {view: 'chats', sort: 'recent', collapsed: new Set()});
  if (typeof sampleCallsSeen !== 'undefined') sampleCallsSeen = false;
  inbox = sampleMessages();
  seedSampleMedia(inbox);
  active = '';
  delete get('workspace').dataset.thread;
  get('schedule').hidden = true;
  get('recipient').textContent = 'Messages';
  get('transport').textContent = '';
  get('avatar').textContent = '';
  rebuildThreads();
  get('folder').value = 'Inbox';
  get('search').value = '';
  showThreads();
  showMessages();
  sampleBanner();
  if (typeof showSection === 'function') showSection('messages');
  get('threads').querySelector('.thread')?.focus();
}

function exitSample() {
  closeDetailsPage(false);
  sampleOn = false;
  sampleBanner();
  forgetSampleMedia();
  inbox = [];
  threads.clear();
  active = '';
  delete get('workspace').dataset.thread;
  get('schedule').hidden = true;
  get('recipient').textContent = 'Messages';
  get('transport').textContent = '';
  get('avatar').textContent = '';
  if (sampleSaved && typeof routes !== 'undefined') routes = sampleSaved.routes;
  refreshed = false;
  lastLook = '';
  refresh().catch(showError);
  showMessages();
  const then = sampleExit;
  sampleExit = null;
  if (then) then();
}

/** The sample chats never reach the server (app.js refresh). */
function sampleRefresh() {
  if (sampleOn) sampleBanner();
  return sampleOn;
}

/** In the sample chats, a "sent" message is added to this page only (app.js send and queueSms). */
function sampleSend(body, attachment) {
  if (!sampleOn) return false;
  const key = active;
  const first = (threads.get(key) || [])[0] || {};
  const other = sampleSender !== 'me';
  const message = {id: sampleId(), address: threadAddress(key), protocol: threadProtocol(key), title: first.title || '', body,
    type: other ? 1 : 2, date: Date.now(), read: 1, author: other ? sampleSender : '', status: other ? '' : 'Sample · not sent'};
  const file = attachment?.upload && sampleBlobs.get(attachment.upload);
  if (file) {
    message.attachment = {name: file.name, mime: file.blob.type, size: file.blob.size, kind: attachment.kind || 'file', duration: attachment.duration || 0};
    // Shown from this page's copy, the way received files are shown from the server's.
    if (typeof cardBlobs !== 'undefined') {
      const shown = Promise.resolve(blobUrl(file.blob));
      cardBlobs.set('/api/protocols/file?id=' + message.id, shown);
      if (/^(audio|video)\//.test(file.blob.type)) cardBlobs.set('/api/protocols/file?id=' + message.id + '#' + file.blob.type, shown);
    }
  }
  inbox = [message, ...inbox];
  rebuildThreads();
  showThreads();
  showMessages();
  say('Sample chat · nothing was sent.');
  return true;
}

// In the sample chats, photos and voice messages stay in this page.
if (typeof uploadFile === 'function') {
  const serverUpload = uploadFile;
  uploadFile = async function sampleAwareUpload(blob, name) {
    if (!sampleOn) return serverUpload(blob, name);
    const id = 'sample-upload-' + sampleRun + '-' + (++sampleSeq);
    sampleBlobs.set(id, {blob, name});
    return id;
  };
}

// Settings pieces (settings.js): chat codes in Privacy and security, and cloud destinations in Backups.

/** Privacy and security → Chat codes. */
function chatCodesSection() {
  const section = element('section', '', 'settings-section');
  section.id = 'settings-chat-codes';
  const {chats: codes, kinds} = lockCounts(webChats);
  section.append(element('h3', 'Chat codes'),
    element('p', codes ? codes + (codes === 1 ? ' chat has a code.' : ' chats have codes.') + ' Their previews stay hidden in the inbox and search.'
      : 'Give a chat a code in its details: its preview is hidden and it asks for the code before it opens.', 'muted'));
  // Lock every chat of one kind (settings.js chatLocksPage).
  if (typeof settingsLink === 'function' && settingsItem('chat-locks')) {
    section.append(settingsLink('chat-locks', kinds ? kinds + (kinds === 1 ? ' kind of chat is locked' : ' kinds of chats are locked')
      : 'Lock a chat from its details, or every chat of one kind here'));
  }
  const relock = element('button', 'Lock chats with codes now');
  relock.type = 'button';
  relock.disabled = !codes && !kinds;
  relock.addEventListener('click', () => { unlockedAddress = ''; showMessages(); say('Chats with codes are locked.'); relock.textContent = 'Locked'; });
  section.append(relock);
  return section;
}

/** Privacy and security → Keep things private: what stays on the phone. */
function privateNoteSection() {
  const section = element('section', '', 'settings-section');
  section.append(element('h3', 'Your phone and this browser'),
    element('p', 'Your phone’s private folder and decoy chats never sync here, and FluidMessages Web hides its copies. Messages sent '
      + 'from the browser aren’t FluidMessages-encrypted; that key stays on your phone. On another device, FluidMessages Web always asks for its password.', 'muted'));
  return section;
}

/** Backups → Cloud destinations set up on this server: each with Test connection and how many dated backups it keeps. */
function cloudBackupsSection() {
  const section = element('section', '', 'settings-section');
  section.id = 'settings-backups';
  const where = element('p', 'Checking…', 'muted');
  const list = element('div', '', 'cloud-backup-list');
  section.append(element('h3', 'Cloud backups'), element('p', 'FluidMessages for Android makes encrypted backups (.fmb) and can send them through '
    + 'this server to the destinations below. Chats and accounts here live in the server’s data volume; back that up with your server.', 'muted'), where, list);
  const keepWords = (row) => row.kind === 'http' ? 'Only receives backups; nothing there is deleted'
    : row.keep > 0 ? 'Keeps the newest ' + row.keep + ' dated backups; a fixed file name is one file' : 'Keeps every backup';
  api('backups').then((result) => {
    // Older servers answer with ids alone.
    const names = {onedrive: 'OneDrive', drive: 'Google Drive', s3: 'S3'};
    const rows = result.destinations || (result.targets || []).map((id) => ({id, label: names[id] || id, kind: 'rclone', keep: 0}));
    where.textContent = rows.length ? 'Destinations set up on this server:'
      : 'No cloud destinations are set up on this server. See the self-hosting guide to add OneDrive, Google Drive, Dropbox, '
        + 'S3-compatible storage, WebDAV, SFTP, SMB, FTP (with rclone), or an HTTP(S) address.';
    for (const row of rows) {
      const line = element('div', '', 'contact-row');
      const words = element('div');
      const status = element('small', keepWords(row) + (row.restore === false ? ' · restore isn’t set up' : ''), 'muted');
      words.append(element('strong', row.label), element('br'), status);
      const test = element('button', 'Test connection', 'quiet');
      test.type = 'button';
      test.addEventListener('click', () => {
        test.disabled = true;
        status.textContent = 'Connecting…';
        api('backups/' + encodeURIComponent(row.id) + '/test').then((answer) => {
          status.textContent = answer.ok ? answer.message : answer.error;
        }).catch((error) => {
          status.textContent = /Unknown endpoint/.test(error.message) ? 'Update FluidMessages Web to test connections.' : error.message;
        }).finally(() => { test.disabled = false; });
      });
      line.append(words, test);
      list.append(line);
    }
  }).catch(() => { where.textContent = ''; });
  return section;
}
