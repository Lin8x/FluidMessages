'use strict';
// Media like the phone: voice messages (up to 3 minutes), a player for audio files, photos that wait above the
// message box with Edit before you send them, photo quality, your own stickers, and the GIF sites to browse.
// Loaded after cards.js and uses its helpers (uploadFile, sendFile, internetChat, authorizedBlob, blobUrl).

// Voice messages

const VOICE_LIMIT = 180000;
let voice = null;
// The photo waiting above the message box, if any.
let staged = null;
// Several photos picked at once (mockups/multi-photo): up to PHOTO_BATCH_MAX, sent one message each, in order.
let stagedBatch = null;
const PHOTO_BATCH_MAX = 30;

function voiceSupported() { return !!(window.MediaRecorder && navigator.mediaDevices?.getUserMedia); }

function voiceType() {
  // AAC in MP4 like the phone where the browser can, otherwise Opus.
  for (const type of ['audio/mp4;codecs=mp4a.40.2', 'audio/mp4', 'audio/webm;codecs=opus', 'audio/ogg;codecs=opus', 'audio/webm']) {
    if (MediaRecorder.isTypeSupported?.(type)) return type;
  }
  return '';
}

const minutes = (millis) => Math.floor(millis / 60000) + ':' + String(Math.floor(millis / 1000) % 60).padStart(2, '0');

/** Records from the microphone, with a bar in the message box: the time, Cancel, and Send. */
async function startVoiceNote() {
  if (voice || !internetChat()) return;
  if (!voiceSupported()) { showError(new Error('This browser can’t record. Voice messages need HTTPS (or localhost).')); return; }
  let stream;
  try { stream = await navigator.mediaDevices.getUserMedia({audio: true}); } catch (error) {
    showError(new Error(error.name === 'NotAllowedError' ? 'The microphone is blocked for this site. Allow it in the browser’s site settings.' : 'No microphone is available.'));
    return;
  }
  const type = voiceType();
  const recorder = new MediaRecorder(stream, type ? {mimeType: type} : undefined);
  const parts = [];
  const began = Date.now();
  const chat = active;
  const bar = element('div', '', 'voice-bar');
  bar.setAttribute('role', 'group');
  bar.setAttribute('aria-label', 'Recording a voice message');
  const time = element('span', '0:00', 'voice-time');
  time.setAttribute('aria-live', 'off');
  const cancel = element('button', 'Cancel', 'quiet');
  const done = element('button', 'Send', 'primary');
  cancel.type = done.type = 'button';
  bar.append(element('span', '', 'voice-dot'), element('span', 'Recording', 'voice-label'), time, cancel, done);
  get('schedule').querySelector('.compose-row').before(bar);
  const ticker = setInterval(() => {
    const spent = Date.now() - began;
    time.textContent = minutes(spent) + ' / 3:00';
    if (spent >= VOICE_LIMIT) finish(true);
  }, 250);
  recorder.addEventListener('dataavailable', (event) => { if (event.data.size) parts.push(event.data); });
  const finish = (keep) => {
    if (!voice) return;
    voice = null;
    clearInterval(ticker);
    bar.remove();
    recorder.addEventListener('stop', () => {
      for (const track of stream.getTracks()) track.stop();
      if (!keep || active !== chat) return;
      const mime = (recorder.mimeType || type || 'audio/webm').split(';')[0];
      const blob = new Blob(parts, {type: mime});
      const duration = Math.min(VOICE_LIMIT, Date.now() - began);
      sendVoice(blob, duration).catch(showError);
    }, {once: true});
    recorder.stop();
  };
  voice = {finish};
  cancel.addEventListener('click', () => { finish(false); get('body').focus(); });
  done.addEventListener('click', () => finish(true));
  bar.addEventListener('keydown', (event) => { if (event.key === 'Escape') finish(false); });
  recorder.start(250);
  done.focus();
}

async function sendVoice(blob, duration) {
  if (blob.size < 200) { showError(new Error('That recording was empty. Try again.')); return; }
  const name = 'Voice message.' + ({'audio/mp4': 'm4a', 'audio/ogg': 'ogg'}[blob.type] || 'webm');
  say('Sending voice message…', true);
  const upload = await uploadFile(blob, name);
  await send(name, name, null, Date.now(), {upload, kind: 'voice', duration});
  if (typeof sendFeedback === 'function') sendFeedback();
}

/** Voice messages and audio files play in the chat, with Download beside them. */
function attachmentAudio(message, bubble) {
  const file = message.attachment;
  if (!file || !/^audio\//i.test(file.mime || '')) return false;
  const holder = element('span', '', 'media audio-note');
  const voiceNote = file.kind === 'voice' || /^Voice message/.test(file.name || '');
  holder.append(element('small', (voiceNote ? '🎙️ Voice message' : '🎵 ' + (file.name || 'Audio')) + (file.duration ? ' · ' + minutes(file.duration) : ''), 'audio-label'));
  const player = Object.assign(document.createElement('audio'), {controls: true, preload: 'metadata'});
  player.setAttribute('aria-label', voiceNote ? 'Voice message' : file.name || 'Audio');
  holder.append(player);
  bubble.prepend(holder);
  authorizedBlob('/api/protocols/file?id=' + encodeURIComponent(message.id)).then((src) => {
    const blob = src && blobFiles.get(src);
    if (!blob) { holder.replaceWith(element('span', 'Audio unavailable', 'muted')); return; }
    // The server sends every file as a download; the real type lets the browser play it.
    const playable = blobUrl(new Blob([blob], {type: file.mime}));
    player.src = playable;
    holder.append(downloadButton(playable, file.name, 'Download ' + (voiceNote ? 'voice message' : 'audio')));
  });
  return true;
}

(() => {
  const row = document.querySelector('.compose-row');
  if (!row) return;
  const mic = element('button', '🎙️', 'icon-button voice-button');
  mic.type = 'button';
  mic.title = 'Record a voice message';
  mic.setAttribute('aria-label', 'Record a voice message');
  mic.addEventListener('click', () => startVoiceNote());
  get('send').before(mic);
  // With nothing typed, the microphone sits beside Send, as on the phone.
  const update = () => { mic.hidden = !!get('body').value.trim() || !!staged || !!stagedBatch || !active || !internet(threadProtocol(active)) || !voiceSupported(); };
  get('body').addEventListener('input', update);
  new MutationObserver(update).observe(get('recipient'), {childList: true, characterData: true, subtree: true});
  window.updateVoiceButton = update;
  update();
})();

// Photos waiting to send: Edit, or × to drop it. Send takes your words as its caption.

const QUALITY = {saver: [1024, .7], standard: [1600, .85], high: [4096, .92]};

function photoQuality() {
  const choice = localStorage.getItem('photoQuality') || 'auto';
  if (choice !== 'auto') return choice;
  const connection = navigator.connection;
  return connection && (connection.saveData || /(^|-)2g|3g/.test(connection.effectiveType || '')) ? 'saver' : 'standard';
}

/** Settings → Media → Remove location and camera details from files you send. On unless turned off; this browser's. */
function stripDetails() { return localStorage.getItem('stripMetadata') !== 'off'; }

/**
 * Resized for the photo quality setting and saved again, which also drops location and camera details. With
 * Remove location and camera details off, a photo that's already small enough goes as it is, details and all.
 */
async function preparePhoto(blob, name) {
  if (!/^image\/(jpeg|png|webp)$/.test(blob.type)) return [blob, name];
  const [longest, quality] = QUALITY[photoQuality()] || QUALITY.standard;
  let bitmap;
  try { bitmap = await createImageBitmap(blob); } catch (error) { return [blob, name]; }
  if (!stripDetails() && Math.max(bitmap.width, bitmap.height) <= longest) { bitmap.close?.(); return [blob, name]; }
  const scale = Math.min(1, longest / Math.max(bitmap.width, bitmap.height));
  const canvas = Object.assign(document.createElement('canvas'), {width: Math.max(1, Math.round(bitmap.width * scale)), height: Math.max(1, Math.round(bitmap.height * scale))});
  canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close?.();
  // A see-through picture stays a PNG.
  const keepAlpha = blob.type === 'image/png' && hasTransparency(canvas);
  const type = keepAlpha ? 'image/png' : 'image/jpeg';
  const out = await new Promise((resolve) => canvas.toBlob(resolve, type, quality));
  if (!out) return [blob, name];
  return [out, name.replace(/\.\w{2,5}$/, '') + (keepAlpha ? '.png' : '.jpg')];
}

function hasTransparency(canvas) {
  const data = canvas.getContext('2d').getImageData(0, 0, canvas.width, canvas.height).data;
  for (let index = 3; index < data.length; index += 4) if (data[index] < 255) return true;
  return false;
}

/** Puts a photo above the message box. Returns false for other files, which send right away. */
function stageAttachment(file, name = file.name || 'Photo.jpg') {
  if (!/^image\/(jpeg|png|webp|gif|avif|heic)$/i.test(file.type || '')) return false;
  clearStaged();
  const chip = element('div', '', 'staged');
  chip.setAttribute('role', 'group');
  chip.setAttribute('aria-label', 'Photo waiting to send');
  const url = URL.createObjectURL(file);
  const thumb = Object.assign(element('img', ''), {src: url, alt: ''});
  const words = element('span', '', 'staged-words');
  words.append(element('strong', name), element('small', /gif/i.test(file.type) ? 'GIF · sends as it is' : 'Send adds your words as a caption'));
  const edit = element('button', 'Edit');
  edit.type = 'button';
  edit.hidden = typeof openPhotoEditor !== 'function';
  edit.addEventListener('click', () => openPhotoEditor(file, {done: (blob, edited, now) => {
    if (!now) { stageAttachment(blob, edited); return; }
    clearStaged();
    sendEdited(blob, edited).catch(showError);
  }}));
  const drop = element('button', '×', 'icon-button small');
  drop.type = 'button';
  drop.setAttribute('aria-label', 'Remove the photo');
  drop.addEventListener('click', () => { clearStaged(); get('body').focus(); });
  chip.append(thumb, words, edit, drop);
  get('schedule').querySelector('.compose-row').before(chip);
  staged = {file, name, chip, url, chat: active};
  window.updateVoiceButton?.();
  get('body').focus();
  return true;
}

const STAGE_TYPES = /^(image\/(jpeg|png|webp|gif|avif|heic)|video\/(mp4|webm|quicktime|ogg))$/i;
const isVideo = (file) => /^video\//i.test(file.type || '');

/**
 * Puts several photos in a row above the message box, or one the usual way (stageAttachment). Joins any already
 * waiting, up to PHOTO_BATCH_MAX. Returns the files it didn't take (not photos), which send right away as before.
 */
function stageAttachments(files) {
  const photos = [...files].filter((file) => STAGE_TYPES.test(file.type || ''));
  const others = [...files].filter((file) => !STAGE_TYPES.test(file.type || ''));
  if (!photos.length) return others;
  // One photo alone goes in the usual preview; one video alone sends right away, as before.
  if (photos.length === 1 && !stagedBatch) { if (isVideo(photos[0])) others.unshift(photos[0]); else stageAttachment(photos[0]); return others; }
  const items = stagedBatch ? stagedBatch.items : [];
  if (staged && !stagedBatch) {
    items.push({file: staged.file, name: staged.name, url: URL.createObjectURL(staged.file)});
    clearStaged();
  }
  for (const file of photos) {
    if (items.length >= PHOTO_BATCH_MAX) { say('You can send up to ' + PHOTO_BATCH_MAX + ' at a time.'); break; }
    items.push({file, name: file.name || 'Photo.jpg', url: URL.createObjectURL(file)});
  }
  renderBatch(items);
  return others;
}

function renderBatch(items) {
  const chip = stagedBatch?.chip || element('div', '', 'staged-batch');
  if (!stagedBatch) {
    chip.setAttribute('role', 'group');
    get('schedule').querySelector('.compose-row').before(chip);
  }
  stagedBatch = {items, chip, chat: active};
  if (!items.length) { clearBatch(); return; }
  const noun = items.some((item) => isVideo(item.file)) ? ' photos and videos' : ' photos';
  chip.setAttribute('aria-label', items.length + noun + ' waiting to send');
  const head = element('div', '', 'batch-head');
  const clear = element('button', 'Remove all', 'link-button');
  clear.type = 'button';
  clear.addEventListener('click', () => { clearBatch(); get('body').focus(); });
  head.append(element('span', items.length + noun + ' · ' + (PHOTO_BATCH_MAX - items.length) + ' more allowed'), clear);
  const row = element('div', '', 'batch-row');
  items.forEach((item, index) => {
    const tile = element('div', '', 'batch-tile');
    const open = Object.assign(element('button', ''), {type: 'button', title: typeof openPhotoEditor === 'function' ? 'Edit' : item.name});
    const video = isVideo(item.file);
    open.setAttribute('aria-label', (video ? 'Video ' : 'Photo ') + (index + 1) + ' of ' + items.length + (typeof openPhotoEditor === 'function' && !video ? ', edit' : ''));
    open.append(video ? Object.assign(document.createElement('video'), {src: item.url + '#t=0.1', muted: true, preload: 'metadata', playsInline: true})
      : Object.assign(element('img', ''), {src: item.url, alt: ''}));
    if (video) open.append(element('span', '▶', 'set-play'));
    if (typeof openPhotoEditor === 'function' && !/gif/i.test(item.file.type) && !video) open.addEventListener('click', () => openPhotoEditor(item.file, {done: (blob, name) => {
      URL.revokeObjectURL(item.url);
      items[index] = {file: blob, name, url: URL.createObjectURL(blob)};
      renderBatch(items);
    }}));
    const drop = Object.assign(element('button', '×', 'batch-drop'), {type: 'button'});
    drop.setAttribute('aria-label', 'Remove photo ' + (index + 1));
    drop.addEventListener('click', () => { URL.revokeObjectURL(item.url); items.splice(index, 1); renderBatch(items); });
    tile.append(open, element('span', String(index + 1), 'batch-number'), drop);
    row.append(tile);
  });
  if (items.length < PHOTO_BATCH_MAX && typeof attachFile === 'function') {
    const more = Object.assign(element('button', '+', 'batch-more'), {type: 'button'});
    more.setAttribute('aria-label', 'Add more photos');
    more.addEventListener('click', () => attachFile());
    row.append(more);
  }
  chip.replaceChildren(head, row, element('small', 'Your text goes with the first one. They arrive as one set, in this order.', 'batch-note'));
  window.updateVoiceButton?.();
}

function clearBatch() {
  if (!stagedBatch) return;
  for (const item of stagedBatch.items) URL.revokeObjectURL(item.url);
  stagedBatch.chip.remove();
  stagedBatch = null;
  window.updateVoiceButton?.();
}

function clearStaged() {
  if (!staged) return;
  staged.chip.remove();
  URL.revokeObjectURL(staged.url);
  staged = null;
  window.updateVoiceButton?.();
}

/** Sends the waiting photo with the typed words (app.js, when you press Send). */
async function sendStaged() {
  if (stagedBatch) return sendBatch();
  if (!staged) return false;
  if (staged.chat !== active) { clearStaged(); return false; }
  const {file, name} = staged;
  get('send').disabled = true;
  try {
    const [blob, finalName] = /gif/i.test(file.type) ? [file, name] : await preparePhoto(file, name);
    await sendFile(blob, finalName);
    clearStaged();
    if (typeof sendFeedback === 'function') sendFeedback();
  } catch (error) { showError(error); }
  finally { get('send').disabled = false; }
  return true;
}

/** Sends the waiting photos in order, the typed words with the first; any that fail stay in the row. */
async function sendBatch() {
  const batch = stagedBatch;
  if (batch.chat !== active) { clearBatch(); return false; }
  get('send').disabled = true;
  const total = batch.items.length;
  try {
    while (batch.items.length) {
      const item = batch.items[0];
      say('Sending ' + (total - batch.items.length + 1) + ' of ' + total + '…', true);
      const [blob, finalName] = /gif/i.test(item.file.type) || isVideo(item.file) ? [item.file, item.name] : await preparePhoto(item.file, item.name);
      await sendFile(blob, finalName);
      URL.revokeObjectURL(item.url);
      batch.items.shift();
      if (batch.items.length) renderBatch(batch.items);
    }
    clearBatch();
    if (typeof sendFeedback === 'function') sendFeedback();
  } catch (error) { showError(error); }
  finally { get('send').disabled = false; }
  return true;
}

async function sendEdited(blob, name) {
  if (!internetChat()) return;
  const [ready, finalName] = await preparePhoto(blob, name);
  await sendFile(ready, finalName);
  if (typeof sendFeedback === 'function') sendFeedback();
}

/** + → Edit a photo: pick one, edit it, then send it or put it in the message box. */
function pickPhotoToEdit() {
  if (!internetChat() || typeof openPhotoEditor !== 'function') return;
  const input = Object.assign(element('input', ''), {type: 'file', accept: 'image/*'});
  input.addEventListener('change', () => {
    const file = input.files[0];
    if (file) openPhotoEditor(file, {done: (blob, name, now) => (now ? sendEdited(blob, name).catch(showError) : stageAttachment(blob, name))});
  });
  input.click();
}

// Pasting or dropping a picture into the message box puts it above the box too.
(() => {
  const body = get('body');
  const take = (files) => {
    const images = [...files].filter((item) => /^image\//.test(item.type));
    if (!images.length || !active || !internet(threadProtocol(active))) return false;
    if (images.length === 1 && !stagedBatch) return stageAttachment(images[0], images[0].name || 'Pasted photo.png');
    stageAttachments(images);
    return true;
  };
  body.addEventListener('paste', (event) => { if (event.clipboardData?.files.length && take(event.clipboardData.files)) event.preventDefault(); });
  const form = get('schedule');
  form.addEventListener('dragover', (event) => { if ([...event.dataTransfer.types].includes('Files')) event.preventDefault(); });
  form.addEventListener('drop', (event) => { if (event.dataTransfer.files.length && take(event.dataTransfer.files)) event.preventDefault(); });
  // A waiting photo belongs to its chat.
  new MutationObserver(() => {
    if (staged && staged.chat !== active) clearStaged();
    if (stagedBatch && stagedBatch.chat !== active) clearBatch();
  })
    .observe(get('recipient'), {childList: true, characterData: true, subtree: true});
})();

// Your stickers: made with Make a sticker, kept in this browser (IndexedDB), and sent as pictures.

function stickerStore(mode, run) {
  return new Promise((resolve, reject) => {
    const opening = indexedDB.open('fluid-stickers', 1);
    opening.onupgradeneeded = () => opening.result.createObjectStore('stickers', {keyPath: 'id'});
    opening.onerror = () => reject(opening.error);
    opening.onsuccess = () => {
      const db = opening.result;
      const transaction = db.transaction('stickers', mode);
      const request = run(transaction.objectStore('stickers'));
      transaction.oncomplete = () => { db.close(); resolve(request?.result); };
      transaction.onerror = () => { db.close(); reject(transaction.error); };
    };
  });
}

const listStickers = () => stickerStore('readonly', (store) => store.getAll()).then((items) => (items || []).sort((a, b) => b.date - a.date));
const saveSticker = (blob) => stickerStore('readwrite', (store) => store.put({id: newCardId() + newCardId(), blob, date: Date.now()}));
const deleteSticker = (id) => stickerStore('readwrite', (store) => store.delete(id));

async function sendSticker(item) {
  if (!internetChat()) return;
  const name = 'sticker-' + item.id + '.png';
  const upload = await uploadFile(item.blob, name);
  await send(name, name, null, Date.now(), {upload});
  if (typeof sendFeedback === 'function') sendFeedback();
}

/** "Your stickers" at the top of the GIF picker (cards.js openGifs). */
function stickerShelf(close) {
  const shelf = element('div', '', 'sticker-shelf');
  const grid = element('div', '', 'gif-grid sticker-grid');
  const make = element('button', '✂️ Make a sticker');
  make.type = 'button';
  make.addEventListener('click', () => { close(); makeSticker(); });
  shelf.append(element('small', 'Your stickers', 'muted'), grid, make);
  listStickers().then((items) => {
    if (!items.length) { grid.replaceWith(element('p', 'Make one from any photo: the background is taken out for you.', 'muted')); return; }
    for (const item of items.slice(0, 60)) {
      const button = element('button', '', 'gif-cell sticker-cell');
      button.type = 'button';
      button.setAttribute('aria-label', 'Send this sticker');
      const url = URL.createObjectURL(item.blob);
      button.append(Object.assign(element('img', ''), {src: url, alt: 'Sticker'}));
      button.addEventListener('click', () => { close(); sendSticker(item).catch(showError); });
      grid.append(button);
    }
  }).catch(() => grid.replaceWith(element('p', 'Stickers aren’t available in this browser.', 'muted')));
  return shelf;
}

/** + → Make a sticker: a photo opens in the editor with its background already being removed. */
function makeSticker() {
  if (typeof openPhotoEditor !== 'function') return;
  const input = Object.assign(element('input', ''), {type: 'file', accept: 'image/*'});
  input.addEventListener('change', () => {
    const file = input.files[0];
    if (!file) return;
    openPhotoEditor(file, {sticker: true, done: async (blob) => {
      try { await saveSticker(blob); say('Sticker saved. It’s in GIF or sticker → Your stickers.'); } catch (error) { showError(new Error('Couldn’t keep the sticker in this browser.')); }
    }});
  });
  input.click();
}

// GIF sites to browse: the built-in ones can each be turned off, and you can add your own with {query}.

const GIF_SITE_DEFAULTS = [{id: 'tenor', name: 'Tenor', search: 'https://tenor.com/search/{query}-gifs'},
  {id: 'giphy', name: 'GIPHY', search: 'https://giphy.com/search/{query}'}, {id: 'imgur', name: 'Imgur', search: 'https://imgur.com/search?q={query}'},
  {id: 'reddit', name: 'Reddit r/gifs', search: 'https://www.reddit.com/r/gifs/search/?q={query}&restrict_sr=1'}];

function storedList(key) { try { const value = JSON.parse(localStorage.getItem(key) || '[]'); return Array.isArray(value) ? value : []; } catch (error) { return []; } }

function gifSites() {
  const off = storedList('gifSites.off');
  const own = storedList('gifSites.own').filter((site) => typeof site?.name === 'string' && /^https:\/\/[^\s]+\{query\}/.test(site.search || ''));
  return GIF_SITE_DEFAULTS.filter((site) => !off.includes(site.id)).concat(own);
}

// GIF search in the picker: Tenor or GIPHY with your own key, or off ("none"), and an optional API address in place
// of the service's own. All three stay in this browser.
const GIF_SEARCH = [['none', 'Off · browse sites instead'], ['tenor', 'Tenor'], ['giphy', 'GIPHY']];
function gifSearchSource() { const value = localStorage.getItem('gifSource') || 'tenor'; return GIF_SEARCH.some(([key]) => key === value) ? value : 'tenor'; }
const GIF_API_ADDRESS = /^https:\/\/[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?)+(?::443)?(?:\/[A-Za-z0-9._~-]+)*\/?$/;
function gifApiAddress() { const value = (localStorage.getItem('gifApi') || '').trim(); return GIF_API_ADDRESS.test(value) ? value : ''; }

/** Settings → Media, GIFs, and fun: GIFs and stickers, GIF sites to browse, and Photos and videos, as on the phone. */
function mediaSettingsSection() {
  const gifs = element('section', '', 'settings-section');
  gifs.id = 'settings-media';
  gifs.append(element('h3', 'GIFs and stickers'));
  // Sending GIFs and stickers: for every browser on this server, like Fun and effects.
  const send = (name) => async (value) => {
    prefs = {...prefs, [name]: value};
    try { companionSettings = await api('settings', {prefs: {[name]: value}}); } catch (error) { showError(error); }
  };
  gifs.append(checkbox('GIFs', prefs.sendGifs !== false, send('sendGifs'), 'Send GIFs from the + menu.'),
    checkbox('Stickers', prefs.sendStickers !== false, send('sendStickers'), 'Send stickers, and make your own from photos.'));
  // Search in the GIF picker, with your own free key; it stays in this browser.
  const source = element('select', '');
  for (const [value, label] of GIF_SEARCH) source.append(Object.assign(element('option', label), {value}));
  source.value = gifSearchSource();
  const key = Object.assign(element('input', ''), {type: 'password', autocomplete: 'off', value: localStorage.getItem('gifKey') || '',
    placeholder: 'Your free API key', maxLength: 200});
  key.addEventListener('change', () => localStorage.setItem('gifKey', key.value.trim()));
  const address = Object.assign(element('input', ''), {type: 'url', autocomplete: 'off', spellcheck: false, maxLength: 300,
    value: localStorage.getItem('gifApi') || '', placeholder: 'https://gifs.example.org'});
  const addressProblem = element('p', '', 'error');
  addressProblem.setAttribute('role', 'alert');
  address.addEventListener('change', () => {
    const value = address.value.trim();
    if (value && !GIF_API_ADDRESS.test(value)) { addressProblem.textContent = 'The address needs to start with https://, with no ? or # in it.'; return; }
    addressProblem.textContent = '';
    if (value) localStorage.setItem('gifApi', value); else localStorage.removeItem('gifApi');
  });
  const keyField = field('API key', key, 'Create a free key at developers.google.com/tenor or developers.giphy.com. Saved in this browser.');
  const addressField = field('API address', address, 'Optional. A compatible server or proxy, starting with https://. Leave blank to use the service directly.');
  addressField.append(addressProblem);
  const showSearch = () => { keyField.hidden = addressField.hidden = source.value === 'none'; };
  source.addEventListener('change', () => { localStorage.setItem('gifSource', source.value); showSearch(); });
  showSearch();
  gifs.append(field('Search results in the picker', source, 'Searches go through your server to the service you pick. Off: no searching, '
    + 'and nothing is sent anywhere until you send a GIF.'), keyField, addressField);
  const stickers = element('div', '', 'subsection');
  stickers.append(element('h4', 'Your stickers'));
  const count = element('p', 'Checking…', 'muted');
  const make = element('button', 'Make a sticker');
  make.type = 'button';
  make.addEventListener('click', () => makeSticker());
  const clear = confirmButton('Delete all stickers', 'Tap again to delete them', async () => {
    for (const item of await listStickers()) await deleteSticker(item.id);
    count.textContent = 'No stickers yet.';
  }, 'quiet');
  const row = element('div', '', 'button-row');
  row.append(make, clear);
  stickers.append(count, row);
  listStickers().then((items) => { count.textContent = items.length ? items.length + (items.length === 1 ? ' sticker' : ' stickers') + ' in this browser.' : 'No stickers yet.'; })
    .catch(() => { count.textContent = 'Stickers aren’t available in this browser.'; });
  gifs.append(stickers);

  const section = element('section', '', 'settings-section');
  section.id = 'settings-gif-sites';
  section.append(element('h3', 'GIF sites to browse'));
  const sites = element('fieldset', '', 'stack');
  sites.append(element('legend', 'GIF sites to browse', 'visually-hidden'));
  const draw = () => {
    sites.replaceChildren(element('legend', 'GIF sites to browse', 'visually-hidden'));
    const off = storedList('gifSites.off');
    for (const site of GIF_SITE_DEFAULTS) {
      sites.append(checkbox(site.name, !off.includes(site.id), (value) => {
        const next = storedList('gifSites.off').filter((id) => id !== site.id);
        localStorage.setItem('gifSites.off', JSON.stringify(value ? next : [...next, site.id]));
      }));
    }
    for (const site of storedList('gifSites.own')) {
      const row = element('div', '', 'account-row');
      const words = element('span', '', 'account-words');
      words.append(element('strong', site.name), element('span', site.search, 'muted'));
      const remove = element('button', 'Remove', 'quiet');
      remove.type = 'button';
      remove.addEventListener('click', () => {
        localStorage.setItem('gifSites.own', JSON.stringify(storedList('gifSites.own').filter((item) => item.search !== site.search)));
        draw();
      });
      row.append(words, remove);
      sites.append(row);
    }
    const add = element('details', '', 'more');
    add.append(element('summary', 'Add your own site'));
    const name = Object.assign(element('input', ''), {maxLength: 40, placeholder: 'My GIF site'});
    const search = Object.assign(element('input', ''), {type: 'url', maxLength: 300, placeholder: 'https://example.org/search?q={query}'});
    const status = element('p', '', 'error');
    const save = element('button', 'Add site', 'primary');
    save.type = 'button';
    save.addEventListener('click', () => {
      if (!name.value.trim() || !/^https:\/\/[^\s]+\{query\}/.test(search.value.trim())) {
        status.textContent = 'Give it a name and an https:// address with {query} where the search words go.';
        return;
      }
      localStorage.setItem('gifSites.own', JSON.stringify([...storedList('gifSites.own'), {name: name.value.trim(), search: search.value.trim()}].slice(-12)));
      draw();
    });
    add.append(field('Name', name), field('Search address', search), status, save);
    sites.append(add, element('small', 'Open a site from GIF or sticker, copy a GIF’s link, and paste it there to send. Saved in this browser.', 'hint'));
  };
  draw();
  section.append(sites);


  const photo = element('section', '', 'settings-section');
  photo.id = 'settings-photos';
  photo.append(element('h3', 'Photos and videos'));
  photo.append(choiceGroup('Photo quality', 'photo-quality', [
    ['auto', 'Automatic', 'Smaller photos on a slow connection.'], ['saver', 'Data saver', 'Up to 1024 pixels.'],
    ['standard', 'Standard', 'Up to 1600 pixels.'], ['high', 'High quality', 'Up to 4096 pixels.']],
  localStorage.getItem('photoQuality') || 'auto', (value) => localStorage.setItem('photoQuality', value)),
  checkbox('Remove location and camera details from files you send', stripDetails(),
    (value) => localStorage.setItem('stripMetadata', value ? 'on' : 'off'),
    'Photos are saved again before they go, which removes them. Other files, like videos, PDFs, and documents, are sent as they are, '
      + 'with any details inside them. Off: a photo that’s already small enough goes as it is.'),
  element('p', 'Saved in this browser.', 'muted'));

  return [gifs, section, photo];
}

// Photo and video sets: photos and videos from the same person, sent the same way in the same minute, show together
// as one set (like the phone's MediaSets.kt). Tap a tile to flip through them; Info shows each one's details.

let messageSets = new Map();   // first message id → the set's messages, as last drawn
const openedSets = new Map();  // items of sets shown one by one (⋯ → Show one by one) → their set's first message id
const SET_PICTURE = /^image\/(png|jpe?g|gif|webp|heic|avif)$/i;
const SET_VIDEO = /^video\/(mp4|webm|ogg|quicktime)$/i;

function setMedia(message) {
  const file = message?.attachment;
  if (!file || message.event || (typeof failedMessage === 'function' && failedMessage(message))) return false;
  if ((file.name || '').startsWith('sticker')) return false;
  if (SET_PICTURE.test(file.mime || '')) return typeof prefs === 'undefined' || prefs.gifs || !/gif/i.test(file.mime);
  return SET_VIDEO.test(file.mime || '');
}

/** The words a photo or video carries, if any (not just its file name or "Photo"). */
function mediaWords(message) {
  const body = message.body || '';
  return body && body !== message.attachment?.name && !/^(Photo|Video|sticker\.\w+)$/.test(body) ? body : '';
}

/** Runs of two or more: positions where a set starts (→ its messages) and the positions it folds away. */
function findMediaSets(history, sender) {
  const starts = new Map();
  const hidden = new Set();
  for (let at = 0; at < history.length;) {
    const first = history[at];
    if (!setMedia(first) || openedSets.has(first.id)) { at++; continue; }
    const minute = Math.floor(timeOf(first) / 60000);
    let end = at + 1;
    while (end < history.length) {
      const next = history[end];
      if (!setMedia(next) || openedSets.has(next.id) || sender(next) !== sender(first) || (next.protocol || 'sms') !== (first.protocol || 'sms')
        || Math.floor(timeOf(next) / 60000) !== minute || mediaWords(next)) break;
      end++;
    }
    if (end - at >= 2) {
      starts.set(at, history.slice(at, end));
      for (let folded = at + 1; folded < end; folded++) hidden.add(folded);
    }
    at = end;
  }
  messageSets = new Map([...starts.values()].map((list) => [list[0].id, list]));
  return {starts, hidden};
}

function statusWords(message) {
  if ([4, 6].includes(message.type)) return 'Sending…';
  if (message.type === 5) return 'Not delivered';
  return message.status || (message.type === 1 ? 'Received' : 'Sent');
}

/** "Sending 3 of 6…" while any is on its way, else what they all say. */
function setStatus(list) {
  const waiting = list.filter((message) => [4, 6].includes(message.type)).length;
  if (waiting) return 'Sending ' + (list.length - waiting + 1) + ' of ' + list.length + '…';
  return [...new Set(list.map(statusWords))].join(' · ');
}

/** How a message went, in words. */
function sentWithWords(message) {
  const protocol = message.protocol || 'sms';
  if ((protocol === 'sms' || protocol === 'mms') && message.attachment) return 'Picture message (MMS)';
  if (protocol === 'sms') return 'Text message (SMS)';
  if (protocol === 'rcs') return 'RCS (preview)';
  return labels[protocol] || protocol;
}

/** The rows of Message details and of a photo's Info. */
function messageInfoRows(message, brief) {
  const incoming = message.type === 1;
  const time = new Date(message.date);
  const rows = [];
  if (!brief) rows.push(['Direction', incoming ? 'Incoming' : 'Outgoing']);
  rows.push(['Status', statusWords(message)]);
  rows.push([incoming ? 'Received' : 'Sent', time.toLocaleDateString([], {weekday: 'long', year: 'numeric', month: 'long', day: 'numeric'})
    + ' · ' + (brief ? clock(message.date) : time.toLocaleTimeString())]);
  if (message.sentAt > 0 && message.sentAt !== message.date) rows.push(['Sent by their phone', new Date(message.sentAt).toLocaleString()]);
  rows.push([incoming ? 'Came by' : 'Sent with', sentWithWords(message)]);
  rows.push([incoming ? 'From' : 'To', incoming ? message.author || threadTitle(active) : threadTitle(active)]);
  if (['sms', 'mms', 'rcs'].includes(message.protocol || 'sms')) rows.push(['Encrypted', 'No · texts and picture messages aren’t encrypted']);
  return rows;
}

function detailRows(rows) {
  const list = element('dl', '', 'details-list');
  for (const [term, value] of rows) if (value) list.append(element('dt', term), element('dd', value));
  return list;
}

/** A blob: address for a message's photo or video, typed so the browser can play it. */
function setSource(message) {
  const path = '/api/protocols/file?id=' + encodeURIComponent(message.id);
  if (cardBlobs.has(path)) return cardBlobs.get(path);
  const pending = fetch(path, {headers: REQUEST_HEADERS}).then((response) => (response.ok ? response.blob() : null))
    .then((blob) => (blob ? blobUrl(new Blob([blob], {type: message.attachment.mime})) : null)).catch(() => null);
  cardBlobs.set(path, pending);
  return pending;
}

const clockLength = (seconds) => Math.floor(seconds / 60) + ':' + String(Math.floor(seconds % 60)).padStart(2, '0');

/** Two side by side, three as one wide and two below, four or more as a grid with +N on the last tile. */
function mediaSetGrid(list, bubble) {
  const grid = element('div', '', 'media-set n' + Math.min(list.length, 4));
  list.slice(0, 4).forEach((message, index) => {
    const video = SET_VIDEO.test(message.attachment.mime || '');
    const tile = element('button', '', 'set-tile' + ([4, 6].includes(message.type) ? ' wait' : ''));
    tile.type = 'button';
    tile.setAttribute('aria-label', (video ? 'Video ' : 'Photo ') + (index + 1) + ' of ' + list.length);
    if (index === 3 && list.length > 4) { tile.classList.add('more'); tile.dataset.more = '+' + (list.length - 4); }
    if (video) {
      tile.append(element('span', '▶', 'set-play'));
      if (message.attachment.duration > 0) tile.append(element('span', clockLength(message.attachment.duration / 1000), 'set-length'));
    }
    if (phonePending(message)) { blurredMedia(message, list, tile); grid.append(tile); return; }
    setSource(message).then((src) => {
      if (!src) { tile.classList.add('missing'); return; }
      tile.prepend(video ? Object.assign(document.createElement('video'), {src: src + '#t=0.1', muted: true, preload: 'metadata', playsInline: true})
        : Object.assign(element('img', ''), {src, alt: '', loading: 'lazy'}));
    });
    tile.addEventListener('click', (event) => { event.stopPropagation(); openSetViewer(list, index); });
    grid.append(tile);
  });
  // Any not here yet: one Load for the whole set.
  const pending = list.filter(phonePending);
  if (pending.length) {
    const wrap = element('div', '', 'set-load');
    wrap.append(blurredMedia(pending[0], pending).querySelector('.load-media'));
    grid.append(wrap);
  }
  bubble.prepend(grid);
  bubble.classList.add('set-bubble');
}

/** When a JPEG was taken, from its EXIF DateTimeOriginal (or DateTime), or ''. */
async function takenAt(src) {
  try {
    const whole = blobFiles.get(src);
    if (!whole) return '';
    const bytes = new DataView(await whole.slice(0, 196608).arrayBuffer());
    if (bytes.getUint16(0) !== 0xFFD8) return '';
    let at = 2;
    while (at + 4 < bytes.byteLength) {
      const marker = bytes.getUint16(at);
      const size = bytes.getUint16(at + 2);
      if (marker === 0xFFE1 && bytes.getUint32(at + 4) === 0x45786966) {
        const tiff = at + 10;
        const little = bytes.getUint16(tiff) === 0x4949;
        const u16 = (offset) => bytes.getUint16(tiff + offset, little);
        const u32 = (offset) => bytes.getUint32(tiff + offset, little);
        const read = (ifd, wanted) => {
          const count = u16(ifd);
          for (let entry = 0; entry < count; entry++) {
            const place = ifd + 2 + entry * 12;
            if (u16(place) === wanted) return u32(place + 8);
          }
          return 0;
        };
        const text = (offset) => offset ? String.fromCharCode(...new Uint8Array(bytes.buffer, tiff + offset, 19)) : '';
        const first = u32(4);
        const exif = read(first, 0x8769);
        const value = (exif && text(read(exif, 0x9003))) || text(read(first, 0x0132));
        const match = /^(\d{4}):(\d\d):(\d\d) (\d\d):(\d\d)/.exec(value);
        return match ? new Date(+match[1], match[2] - 1, +match[3], +match[4], +match[5]).toLocaleString([], {dateStyle: 'medium', timeStyle: 'short'}) : '';
      }
      if ((marker & 0xFF00) !== 0xFF00) return '';
      at += 2 + size;
    }
  } catch (error) { /* not a JPEG we can read */ }
  return '';
}

/**
 * The viewer over a set (or one photo or video): ‹ › or the arrow keys flip, Info (or ↑, or a swipe up) shows the
 * item's details and how it was sent, Download saves it, Escape closes.
 */
function openSetViewer(list, start) {
  let at = start;
  let infoOpen = false;
  const overlay = element('div', '', 'viewer set-viewer');
  overlay.setAttribute('role', 'dialog');
  overlay.setAttribute('aria-modal', 'true');
  overlay.setAttribute('aria-label', list.length > 1 ? 'Photos and videos' : 'Photo');
  const stage = element('div', '', 'set-stage');
  const bar = element('div', '', 'viewer-bar');
  const button = (label, className = 'viewer-button') => Object.assign(element('button', label, className), {type: 'button'});
  const info = button('ⓘ Info');
  info.setAttribute('aria-expanded', 'false');
  const save = button('');
  save.append(iconSvg(DOWNLOAD_ICON), element('span', 'Download'));
  const close = button('✕', 'viewer-button viewer-close');
  close.setAttribute('aria-label', 'Close');
  bar.append(info, save, close);
  const previous = button('‹', 'set-nav prev');
  previous.setAttribute('aria-label', 'Previous');
  const next = button('›', 'set-nav next');
  next.setAttribute('aria-label', 'Next');
  const foot = element('div', '', 'set-foot');
  const panel = element('section', '', 'set-info');
  panel.hidden = true;
  const opener = document.activeElement;
  let edit = null;
  const show = async () => {
    const message = list[at];
    const video = SET_VIDEO.test(message.attachment.mime || '');
    stage.replaceChildren(element('span', 'Loading…', 'muted'));
    previous.hidden = at === 0 || list.length < 2;
    next.hidden = at === list.length - 1 || list.length < 2;
    foot.textContent = list.length > 1 ? (at + 1) + ' of ' + list.length : '';
    edit?.remove();
    edit = null;
    const src = await setSource(message);
    if (list[at] !== message) return;
    if (!src) { stage.replaceChildren(element('span', 'Unavailable', 'muted')); return; }
    const media = video ? Object.assign(document.createElement('video'), {src, controls: true, autoplay: true, playsInline: true})
      : Object.assign(element('img', ''), {src, alt: message.attachment.name || 'Photo'});
    media.addEventListener('click', (event) => event.stopPropagation());
    stage.replaceChildren(media);
    // Edit opens the photo editor on this picture (editor.js).
    if (!video && typeof viewerEditButton === 'function') { edit = viewerEditButton(src, () => done()); if (edit) bar.prepend(edit); }
    if (infoOpen) fillInfo(message, src, media);
  };
  const fillInfo = async (message, src, media) => {
    const video = SET_VIDEO.test(message.attachment.mime || '');
    const file = message.attachment;
    panel.replaceChildren(element('h3', video ? 'Video details' : 'Photo details'));
    const rows = messageInfoRows(message, true);
    if (list.length > 1) rows.push(['In a set', (at + 1) + ' of ' + list.length]);
    rows.push(['File', file.name], ['Type', (file.mime || '').replace(/^(image|video)\//, '').toUpperCase() + (video ? ' video' : ' picture')],
      ['Size', file.size > 0 ? (file.size >= 1048576 ? (file.size / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(file.size / 1024)) + ' KB') : '']);
    const list_ = detailRows(rows);
    panel.append(list_);
    const add = (term, value) => { if (value) list_.append(element('dt', term), element('dd', value)); };
    const sized = () => {
      const width = video ? media.videoWidth : media.naturalWidth;
      const height = video ? media.videoHeight : media.naturalHeight;
      add('Dimensions', width && height ? width + ' × ' + height : '');
      if (video) add('Length', Number.isFinite(media.duration) && media.duration >= .5 ? clockLength(media.duration) : '');
    };
    if (video ? media.readyState >= 1 : media.complete) sized();
    else media.addEventListener(video ? 'loadedmetadata' : 'load', sized, {once: true});
    if (!video) add('Taken', await takenAt(src));
  };
  const toggleInfo = (open = !infoOpen) => {
    infoOpen = open;
    panel.hidden = !open;
    info.setAttribute('aria-expanded', String(open));
    if (open) { const media = stage.querySelector('img,video'); if (media) setSource(list[at]).then((src) => fillInfo(list[at], src, media)); }
  };
  const flip = (step) => {
    const target = Math.max(0, Math.min(list.length - 1, at + step));
    if (target !== at) { at = target; show(); }
  };
  const done = () => { overlay.remove(); document.removeEventListener('keydown', key); opener?.focus?.(); };
  const key = (event) => {
    if (event.key === 'Escape') { if (infoOpen) toggleInfo(false); else done(); }
    else if (event.key === 'ArrowRight') flip(1);
    else if (event.key === 'ArrowLeft') flip(-1);
    else if (event.key === 'ArrowUp') toggleInfo(true);
    else if (event.key === 'ArrowDown') toggleInfo(false);
  };
  // Swipes on touch screens: sideways flips, up shows Info, down hides it or closes.
  let touch = null;
  stage.addEventListener('pointerdown', (event) => { if (event.pointerType !== 'mouse') touch = {x: event.clientX, y: event.clientY}; });
  stage.addEventListener('pointerup', (event) => {
    if (!touch) return;
    const dx = event.clientX - touch.x, dy = event.clientY - touch.y;
    touch = null;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(dy)) flip(dx < 0 ? 1 : -1);
    else if (dy < -60) toggleInfo(true);
    else if (dy > 60) { if (infoOpen) toggleInfo(false); else done(); }
  });
  info.addEventListener('click', (event) => { event.stopPropagation(); toggleInfo(); });
  save.addEventListener('click', (event) => {
    event.stopPropagation();
    setSource(list[at]).then((src) => saveMedia(src, list[at].attachment.name)).catch(showError);
  });
  close.addEventListener('click', (event) => { event.stopPropagation(); done(); });
  previous.addEventListener('click', (event) => { event.stopPropagation(); flip(-1); });
  next.addEventListener('click', (event) => { event.stopPropagation(); flip(1); });
  panel.addEventListener('click', (event) => event.stopPropagation());
  overlay.addEventListener('click', done);
  document.addEventListener('keydown', key);
  overlay.append(stage, previous, next, foot, panel, bar);
  document.body.append(overlay);
  show();
  requestAnimationFrame(() => { overlay.classList.add('open'); info.focus(); });
}

/** Copies a photo as a picture, so it pastes into other apps (browsers copy PNG). */
async function copyPhoto(message) {
  const src = await setSource(message);
  if (!src) throw new Error('That photo isn’t available.');
  const picture = await new Promise((resolve, reject) => Object.assign(new Image(), {onload() { resolve(this); }, onerror: reject, src}));
  const canvas = Object.assign(document.createElement('canvas'), {width: picture.naturalWidth, height: picture.naturalHeight});
  canvas.getContext('2d').drawImage(picture, 0, 0);
  const png = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'));
  await navigator.clipboard.write([new ClipboardItem({'image/png': png})]);
  say('Copied the photo.');
}

/** Shares photos and videos as files with the system share sheet, where the browser offers one. */
async function shareMedia(list) {
  const files = [];
  for (const message of list) {
    const src = await setSource(message);
    if (!src) continue;
    const blob = blobFiles.get(src);
    if (!blob) continue;
    files.push(new File([blob], message.attachment.name || 'Photo', {type: message.attachment.mime || blob.type}));
  }
  if (!files.length || !navigator.canShare({files})) throw new Error('This browser can’t share these files. Use Download instead.');
  await navigator.share({files}).catch((error) => { if (error.name !== 'AbortError') throw error; });
}

// Forward on a photo, video, or set: the files wait in the next chat's row (or preview) with their words in the box.
let forwarding = null;

function forwardMedia(list, words) {
  forwarding = {list, until: Date.now() + 10 * 60 * 1000};
  openNewChat(words);
}

/** Called once the forwarded-to chat is open (companion.js): stages what Forward picked. */
async function takeForwardedMedia() {
  const pending = forwarding;
  forwarding = null;
  if (!pending || Date.now() > pending.until) return;
  const files = [];
  for (const message of pending.list) {
    const src = await setSource(message);
    if (!src) continue;
    const blob = blobFiles.get(src);
    if (!blob) continue;
    files.push(new File([blob], message.attachment.name || 'Photo', {type: message.attachment.mime || blob.type}));
  }
  if (files.length === 1 && isVideo(files[0])) { stageOneVideo(files[0]); return; }
  stageAttachments(files);
}

/** One forwarded video has no preview to wait in; it goes into a one-item row so you can still add words or cancel. */
function stageOneVideo(file) {
  const items = [{file, name: file.name, url: URL.createObjectURL(file)}];
  renderBatch(items);
}

// How a photo, video, or file is named in replies and forwards: kind, when it was sent, and file name, like
// "Photo · Dec 6, 2026, 9:41 AM · IMG_2041.jpg" (the phone's MediaSets.kt quoteText). A set is named by its count.

const sentLabel = (message) => new Date(message.date).toLocaleString([], {dateStyle: 'medium', timeStyle: 'short'});

function mediaKind(message) {
  const mime = message.attachment?.mime || '';
  if (/^image\//.test(mime)) return 'Photo';
  if (/^video\//.test(mime)) return 'Video';
  if (/^audio\//.test(mime)) return message.attachment.kind === 'voice' ? 'Voice message' : 'Audio';
  return 'File';
}

function quoteOf(message) {
  if (!message.attachment) return message.body || '';
  const set = messageSets.get(message.id);
  const words = mediaWords(message);
  if (set) {
    const kinds = new Set(set.map(mediaKind));
    const noun = kinds.size === 1 && kinds.has('Photo') ? 'photos' : kinds.size === 1 && kinds.has('Video') ? 'videos' : 'photos and videos';
    return set.length + ' ' + noun + ' · ' + sentLabel(message) + (words ? ': ' + words : '');
  }
  const kind = mediaKind(message);
  const name = message.attachment.name && message.attachment.name !== kind && !message.attachment.name.startsWith('sticker') ? message.attachment.name : '';
  return [kind, sentLabel(message), name].filter(Boolean).join(' · ') + (words ? ': ' + words : '');
}


// Photos and videos from the phone come as a blurred preview first (about 1 KB); the full file is fetched only when
// you open it, like WhatsApp, so nothing big downloads by itself. The phone sends it on its next check-in, in seconds
// when it keeps its connection open (server/phone_sync.py request_media).

/** Whether this is the phone's photo or video and the full file isn't on this server yet. */
function phonePending(message) {
  return !!(message?.attachment && message.media_ready === false);
}

const requestedMedia = new Set();

async function requestPhoneMedia(list) {
  const ids = list.filter(phonePending).map((message) => message.id).filter((id) => !requestedMedia.has(id));
  if (!ids.length) return;
  ids.forEach((id) => requestedMedia.add(id));
  try { await api('phone/media/request', {ids}); }
  catch (error) { ids.forEach((id) => requestedMedia.delete(id)); throw error; }
  // Checks back a few times; the chat redraws by itself once the files are here.
  for (const wait of [3000, 5000, 8000, 15000, 30000]) {
    await new Promise((resolve) => setTimeout(resolve, wait));
    await refresh().catch(() => {});
    if (!list.some((message) => (inbox.find((row) => row.id === message.id) || message).media_ready === false)) return;
  }
}

function sizeWords(bytes) {
  if (!(bytes > 0)) return '';
  return bytes >= 1048576 ? (bytes / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(bytes / 1024)) + ' KB';
}

/** The blurred preview with a Load button: one photo or video, or a whole set when [list] has several. */
function blurredMedia(message, list = [message], tile = null) {
  const video = /^video\//.test(message.attachment.mime || '');
  const holder = tile || element('span', '', 'media blurred-media' + (video ? ' video' : ''));
  holder.classList.add('blurred-media');
  if (message.thumbnail) {
    holder.prepend(Object.assign(element('img', ''), {src: 'data:image/jpeg;base64,' + message.thumbnail, alt: '', className: 'blur-preview'}));
  }
  if (tile) return holder;
  const total = list.reduce((sum, item) => sum + (item.attachment.size || 0), 0);
  const label = list.length > 1 ? 'Load ' + list.length + ' · ' + sizeWords(total)
    : (video ? '▶ Load video' : 'Load photo') + (sizeWords(total) ? ' · ' + sizeWords(total) : '');
  const waiting = list.some((item) => requestedMedia.has(item.id));
  const load = element('button', waiting ? 'Getting it from your phone…' : label, 'load-media');
  load.type = 'button';
  load.disabled = waiting;
  load.addEventListener('click', async (event) => {
    event.stopPropagation();
    load.disabled = true;
    load.textContent = 'Getting it from your phone…';
    try { await requestPhoneMedia(list); }
    catch (error) { load.disabled = false; load.textContent = label; showError(error); }
  });
  holder.append(load);
  return holder;
}
