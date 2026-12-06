'use strict';
// Simulates the screens only. Phone: Settings → FluidMessages Web → Sync schedule. Web and desktop: Settings →
// Performance and sync. All numbers are estimates for the mockup.

const $ = (id) => document.getElementById(id);
const el = (tag, cls, text) => { const n = document.createElement(tag); if (cls) n.className = cls; if (text != null) n.textContent = text; return n; };

const state = {
  mode: 'phone', page: 'web',
  closed: 'instant', closedCustom: [30, 's'],
  open: '20s', openCustom: [10, 's'],
  mobileData: true,
  memory: 'light', custom: {messages: 80, media: 48, lean: true},
  keepRunning: false, startAtLogin: false,
  pageCheck: 'instant', pageCustom: [10, 's'],
  mirrors: '3m', mirrorCustom: [10, 'm'],
};

const PRESETS = {
  light: {label: 'Light', messages: 40, media: 24, lean: true, mb: 170, words: 'Draws the newest 40 messages of a chat, keeps up to 24 MB of pictures. Scrolling back loads more.'},
  balanced: {label: 'Balanced', messages: 120, media: 64, lean: true, mb: 240, words: 'Draws the newest 120 messages, keeps up to 64 MB of pictures.'},
  fast: {label: 'Fast', messages: 400, media: 256, lean: false, mb: 420, words: 'Draws the newest 400 messages and keeps pictures ready. Uses the most memory.'},
};

const unitWords = {s: 'second', m: 'minute', h: 'hour'};
const every = ([n, u]) => 'Every ' + (Number(n) === 1 ? unitWords[u] : n + ' ' + unitWords[u] + 's');
const seconds = ([n, u]) => Number(n) * ({s: 1, m: 60, h: 3600})[u];

function closedLabel() {
  const map = {instant: 'Instantly', '1m': 'Every minute', '5m': 'Every 5 minutes', '15m': 'Every 15 minutes', '1h': 'Every hour', off: 'Only while open'};
  return state.closed === 'custom' ? every(state.closedCustom) : map[state.closed];
}

function choices(list, current, pick) {
  const card = el('div', 'card choices');
  for (const [value, title, small] of list) {
    const b = el('button', 'choice');
    b.setAttribute('role', 'radio');
    b.setAttribute('aria-checked', String(current === value));
    const words = el('span', 'words');
    words.append(el('strong', '', title));
    if (small) words.append(el('small', '', small));
    b.append(el('span', 'radio'), words);
    b.addEventListener('click', () => pick(value));
    card.append(b);
  }
  return card;
}

function customRow(pair, onChange, units = ['s', 'm', 'h']) {
  const row = el('div', 'custom');
  const n = el('input'); n.type = 'number'; n.min = '1'; n.value = pair[0]; n.setAttribute('aria-label', 'How many');
  const u = el('select'); u.setAttribute('aria-label', 'Unit');
  for (const unit of units) { const o = el('option', '', unitWords[unit] + 's'); o.value = unit; o.selected = unit === pair[1]; u.append(o); }
  const change = () => { pair[0] = Math.max(1, Number(n.value) || 1); pair[1] = u.value; onChange(); };
  n.addEventListener('change', change); u.addEventListener('change', change);
  row.append(el('span', '', 'Every'), n, u);
  return row;
}

function toggle(title, small, on, flip) {
  const row = el('div', 'toggle');
  const words = el('div');
  words.append(el('strong', '', title));
  if (small) words.append(el('small', '', small));
  const sw = el('button', 'sw');
  sw.setAttribute('role', 'switch'); sw.setAttribute('aria-checked', String(on)); sw.setAttribute('aria-label', title);
  sw.addEventListener('click', flip);
  row.append(words, sw);
  return row;
}

// ---------- Phone ----------

function phoneWeb(screen) {
  screen.append(el('p', 'p', 'Your phone syncs to 3 computers and servers.'));
  const card = el('div', 'card');
  const rows = [['Computers and servers', '3 linked · all up to date', null], ['Sync schedule', 'When closed: ' + closedLabel() + ' · While open: ' + openLabel(), 'schedule']];
  for (const [title, small, to] of rows) {
    const b = el('button', 'row');
    const w = el('span', 'words'); w.append(el('strong', '', title), el('small', '', small));
    b.append(w, el('span', 'chev', '›'));
    if (to) b.addEventListener('click', () => go(to));
    card.append(b);
  }
  screen.append(card);
}

function openLabel() {
  const map = {instant: 'Instantly', '5s': 'Every 5 seconds', '20s': 'Every 20 seconds', '1m': 'Every minute'};
  return state.open === 'custom' ? every(state.openCustom) : map[state.open];
}

function phoneSchedule(screen) {
  screen.append(el('div', 'section', 'When FluidMessages is closed'));
  screen.append(choices([
    ['instant', 'Instantly', 'Stays connected, so texts sent from the web go out in seconds. Shows the “Staying connected” notification.'],
    ['1m', 'Every minute', 'Shows the “Staying connected” notification.'],
    ['5m', 'Every 5 minutes', 'Shows the “Staying connected” notification.'],
    ['15m', 'Every 15 minutes', 'No notification. Android may wait a little longer to save battery.'],
    ['1h', 'Every hour', 'No notification.'],
    ['custom', 'Custom', state.closed === 'custom' ? every(state.closedCustom) : 'Any number of seconds, minutes or hours'],
    ['off', 'Only while FluidMessages is open', 'Nothing runs in the background.'],
  ], state.closed, (v) => { state.closed = v; render(); }));
  if (state.closed === 'custom') screen.lastChild.append(customRow(state.closedCustom, render));
  const s = state.closed === 'custom' ? seconds(state.closedCustom) : null;
  if (s !== null && s < 900) screen.append(el('p', 'p', 'Under 15 minutes keeps the “Staying connected” notification so Android doesn’t stop it.'));
  if (s !== null && s < 60) screen.append(el('p', 'warn', '⚠ Every few seconds uses noticeably more battery and data. Instantly is usually faster and lighter.'));

  screen.append(el('div', 'section', 'While FluidMessages is open'));
  screen.append(choices([
    ['instant', 'Instantly', 'Sends each change as it happens.'],
    ['5s', 'Every 5 seconds', ''],
    ['20s', 'Every 20 seconds', 'Default.'],
    ['1m', 'Every minute', ''],
    ['custom', 'Custom', state.open === 'custom' ? every(state.openCustom) : 'Any number of seconds, minutes or hours'],
  ], state.open, (v) => { state.open = v; render(); }));
  if (state.open === 'custom') screen.lastChild.append(customRow(state.openCustom, render));

  screen.append(el('div', 'section', 'Data'));
  const card = el('div', 'card');
  card.append(toggle('Sync on mobile data', 'Off: syncs only on Wi-Fi or Ethernet. Texts from the web wait for Wi-Fi.', state.mobileData, () => { state.mobileData = !state.mobileData; render(); }));
  screen.append(card);
}

// ---------- Web and desktop ----------

function webSettings(screen) {
  screen.style.padding = '0';
  const shell = el('div', 'web-shell');
  const nav = el('nav');
  for (const [name, on] of [['Accounts', false], ['Messaging', false], ['Themes and appearance', false], ['Devices', false], ['Performance and sync', true], ['Privacy', false]]) {
    const b = el('button', on ? 'on' : '', name); nav.append(b);
  }
  const pane = el('div', 'pane');
  shell.append(nav, pane);
  screen.append(shell);

  const preset = state.memory === 'custom' ? {...state.custom, mb: Math.round(110 + state.custom.messages * 0.35 + state.custom.media * 0.9 + (state.custom.lean ? 0 : 90))} : PRESETS[state.memory];
  const meter = el('div', 'meter');
  meter.append(el('small', '', 'This window, about'), el('div', 'big', preset.mb + ' MB'));
  const bar = el('div', 'bar2'); const fill = el('div', 'fill'); fill.style.width = Math.min(100, preset.mb / 5) + '%'; bar.append(fill);
  meter.append(bar, el('small', '', 'Before this update: about 410 MB. Your phone and servers aren’t affected.'));
  pane.append(meter);

  pane.append(el('div', 'section', 'Memory use'));
  pane.append(choices([
    ['light', 'Light', PRESETS.light.words + ' Default.'],
    ['balanced', 'Balanced', PRESETS.balanced.words],
    ['fast', 'Fast', PRESETS.fast.words],
    ['custom', 'Custom', 'Choose each one yourself.'],
  ], state.memory, (v) => { if (v === 'custom' && state.memory !== 'custom') Object.assign(state.custom, {messages: PRESETS[state.memory].messages, media: PRESETS[state.memory].media, lean: PRESETS[state.memory].lean}); state.memory = v; render(); }));
  if (state.memory === 'custom') {
    const box = el('div', 'sliders');
    const slider = (label, key, min, max, step, suffix) => {
      const l = el('label'); const out = el('output', '', state.custom[key] + suffix);
      l.append(document.createTextNode(label), out);
      const r = el('input'); r.type = 'range'; r.min = min; r.max = max; r.step = step; r.value = state.custom[key]; r.setAttribute('aria-label', label);
      r.addEventListener('input', () => { state.custom[key] = Number(r.value); out.textContent = r.value + suffix; });
      r.addEventListener('change', render);
      box.append(l, r);
    };
    slider('Messages drawn per chat', 'messages', 20, 1000, 20, '');
    slider('Memory for pictures and videos', 'media', 8, 512, 8, ' MB');
    pane.lastChild.append(box);
    const card = el('div', 'card');
    card.append(toggle('Lean window', 'The desktop app’s window leaves out browser extras it doesn’t need. Takes effect next time it opens.', state.custom.lean, () => { state.custom.lean = !state.custom.lean; render(); }));
    pane.append(card);
  }

  pane.append(el('div', 'section', 'In the background (desktop app)'));
  const bg = el('div', 'card');
  bg.append(toggle('Keep running when the window is closed', 'Your phone and other servers keep syncing here, and texts scheduled here still go out. Uses about 50 MB with no window. Open FluidMessages again from your apps.', state.keepRunning, () => { state.keepRunning = !state.keepRunning; render(); }));
  bg.append(toggle('Start when you sign in to this computer', state.keepRunning ? 'Starts in the background, without a window.' : 'Opens the window when you sign in.', state.startAtLogin, () => { state.startAtLogin = !state.startAtLogin; render(); }));
  pane.append(bg);

  pane.append(el('div', 'section', 'Check for new messages'));
  pane.append(el('p', 'p', 'While this window is open'));
  pane.append(choices([
    ['instant', 'Instantly', 'This computer tells the window the moment something arrives. Default.'],
    ['5s', 'Every 5 seconds', ''],
    ['30s', 'Every 30 seconds', ''],
    ['1m', 'Every minute', ''],
    ['custom', 'Custom', state.pageCheck === 'custom' ? every(state.pageCustom) : 'Any number of seconds, minutes or hours'],
  ], state.pageCheck, (v) => { state.pageCheck = v; render(); }));
  if (state.pageCheck === 'custom') pane.lastChild.append(customRow(state.pageCustom, render));

  pane.append(el('p', 'p', 'Copies between your servers'));
  pane.append(choices([
    ['1m', 'Every minute', ''],
    ['3m', 'Every 3 minutes', 'Default.'],
    ['15m', 'Every 15 minutes', ''],
    ['1h', 'Every hour', ''],
    ['custom', 'Custom', state.mirrors === 'custom' ? every(state.mirrorCustom) : 'Any number of seconds, minutes or hours'],
  ], state.mirrors, (v) => { state.mirrors = v; render(); }));
  if (state.mirrors === 'custom') pane.lastChild.append(customRow(state.mirrorCustom, render));
  pane.append(el('p', 'p', 'How often your phone syncs is set on the phone: Settings → FluidMessages Web → Sync schedule.'));
}

// ---------- Frame ----------

const NOTES = {
  phone: ['A new Sync schedule page under Settings → FluidMessages Web.', 'Pick how often to sync when the app is closed: instantly, every minute, 5 or 15 minutes, hourly, any custom time, or only while open.', 'And separately while the app is open.', 'Under 15 minutes keeps the “Staying connected” notification; under a minute warns about battery.', 'Sync on mobile data can be turned off.'],
  web: ['A new Settings → Performance and sync page.', 'Memory use: Light is the new default, then Balanced, Fast, or Custom with your own numbers.', 'The desktop app can keep running after you close its window, and start when you sign in.', 'Choose how often the window checks for messages and how often your servers copy from each other, any custom time included.'],
};
const TRIES = {
  phone: ['Open Sync schedule.', 'Pick Custom and type 10 seconds: see the battery note.', 'Go back: the row shows your choice.'],
  web: ['Switch Memory use between Light, Balanced and Fast: the estimate changes.', 'Pick Custom and drag the sliders.', 'Turn on Keep running when the window is closed.', 'Set Check for new messages to Custom.'],
};

function go(page) { state.page = page; render(); $('screen').scrollTop = 0; }

function render() {
  const screen = $('screen');
  const keep = screen.scrollTop;
  screen.replaceChildren();
  screen.style.padding = '';
  const phone = state.mode === 'phone';
  $('device').classList.toggle('web', !phone);
  $('back').disabled = !phone || state.page === 'web';
  $('title').textContent = phone ? (state.page === 'schedule' ? 'Sync schedule' : 'FluidMessages Web') : 'Settings';
  if (!phone) webSettings(screen);
  else if (state.page === 'schedule') phoneSchedule(screen);
  else phoneWeb(screen);
  screen.scrollTop = keep;
  $('notes').replaceChildren(...NOTES[state.mode].map((t) => el('li', '', t)));
  $('tries').replaceChildren(...TRIES[state.mode].map((t) => el('li', '', t)));
}

$('back').addEventListener('click', () => go('web'));
for (const [id, mode] of [['as-phone', 'phone'], ['as-web', 'web']]) {
  $(id).addEventListener('click', () => {
    state.mode = mode;
    $('as-phone').setAttribute('aria-selected', String(mode === 'phone'));
    $('as-web').setAttribute('aria-selected', String(mode === 'web'));
    render(); $('screen').scrollTop = 0;
  });
}
render();
