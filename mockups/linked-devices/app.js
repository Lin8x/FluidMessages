// Mockup only: simulates the screens. Every name and address here is made up.
const $ = (id) => document.getElementById(id);
const screen = $('screen');
let mode = 'phone';
let view = 'list';
let back = null;
const tests = {};

const places = [
  {id: 'desk', name: 'Desk PC', address: 'http://192.168.1.20:8080', kind: 'Desktop app', state: 'ok', when: 'Synced 2 min ago', messaging: true, primary: true},
  {id: 'home', name: 'Home server', address: 'https://messages.example.net', kind: 'Docker', state: 'ok', when: 'Synced 2 min ago', messaging: true},
  {id: 'laptop', name: 'Laptop', address: 'http://192.168.1.31:8080', kind: 'Desktop app', state: 'down', when: 'Not reached since yesterday, 6:02 PM', messaging: true},
];

function el(tag, text = '', cls = '') {
  const node = document.createElement(tag);
  if (text) node.textContent = text;
  if (cls) node.className = cls;
  return node;
}
function button(text, cls, run) {
  const node = el('button', text, cls);
  node.type = 'button';
  node.addEventListener('click', run);
  return node;
}
function dot(state) { return el('span', '', 'dot' + (state === 'ok' ? '' : state === 'stale' ? ' stale' : ' down')); }

/** Where copies are: every place with a green, amber, or red dot. */
function copies(includePhone) {
  const box = el('div', '', 'copies');
  const ok = places.filter((place) => place.state === 'ok').length + 1;
  box.append(el('strong', 'Your messages are in ' + ok + ' places'));
  const chip = el('span', '', 'chip');
  chip.append(dot('ok'), includePhone ? 'Phone' : 'This phone');
  box.append(chip);
  for (const place of places) {
    const chip = el('span', '', 'chip');
    chip.append(dot(place.state), place.name + (includePhone && place.id === 'desk' ? ' (this one)' : ''));
    box.append(chip);
  }
  return box;
}

// Test connection, step by step. Each step turns from a spinner into ✓ or ✕.
function runTest(key, steps, done) {
  tests[key] = {steps: steps.map((step) => ({...step, state: 'wait'})), at: 0, verdict: null};
  const next = () => {
    const test = tests[key];
    if (!test || test.at >= test.steps.length) return;
    const step = test.steps[test.at];
    step.state = step.fails ? 'bad' : 'ok';
    test.at = step.fails ? test.steps.length : test.at + 1;
    if (step.fails) test.steps.forEach((other) => { if (other.state === 'wait') other.state = 'skip'; });
    if (test.at >= test.steps.length) test.verdict = step.fails ? {ok: false, text: step.fix} : {ok: true, text: done};
    draw();
    if (test.at < test.steps.length) setTimeout(next, step.delay || 600);
  };
  draw();
  setTimeout(next, steps[0].delay || 600);
}
function testBox(key) {
  const test = tests[key];
  if (!test) return null;
  const box = el('div', '', 'test');
  box.setAttribute('aria-live', 'polite');
  for (const step of test.steps) {
    if (step.state === 'skip') continue;
    const row = el('div', '', 'step ' + step.state);
    row.append(el('span', step.state === 'ok' ? '✓' : step.state === 'bad' ? '✕' : '', 'mark'));
    const words = el('span', step.state === 'wait' ? step.doing : step.state === 'bad' ? step.failed : step.ok);
    if (step.state === 'ok' && step.detail) words.append(el('small', step.detail));
    row.append(words);
    box.append(row);
  }
  if (test.verdict) box.append(el('p', test.verdict.text, 'verdict ' + (test.verdict.ok ? 'ok' : 'bad')));
  return box;
}
function phoneTest(place) {
  const down = place.state === 'down';
  runTest(place.id, [
    {doing: 'Reaching ' + place.address + '…', ok: 'Reached ' + place.name + ' in 84 ms', failed: 'Couldn’t reach ' + place.address, fails: down,
      fix: 'Is the laptop on, with FluidMessages Web open, and on the same Wi-Fi as this phone? Its address may also have changed: open Settings → Phone and other devices on it to see it.'},
    {doing: 'Checking its certificate…', ok: 'Certificate matches the one you paired', detail: place.address.startsWith('https') ? 'Fingerprint 4F2A …' : 'Plain http on your home network'},
    {doing: 'Checking the link code…', ok: 'Link code accepted'},
    {doing: 'Sending a test sync…', ok: 'Sync went through', detail: '2,000 texts, 3 photos still to upload, 41 calls', delay: 1100},
  ], 'Everything works. ' + place.name + ' gets your texts, photos, and calls, and texts written there go out from this phone.');
}
function webTest() {
  runTest('phone', [
    {doing: 'Asking your phone to check in…', ok: 'Your phone answered in 3 seconds',
      detail: 'It checks in right away while FluidMessages is open on it, otherwise within 15 minutes', delay: 1600},
    {doing: 'Comparing what this server has…', ok: 'Up to date', detail: 'Texts, photos, and calls as of 1:18 PM'},
    {doing: 'Sending a test message to your phone…', ok: 'Your phone got it', detail: 'Nothing is texted to anyone'},
  ], 'Everything works. Texts you write here go out from your phone.');
}
function serverTest(place) {
  const down = place.state === 'down';
  runTest('web-' + place.id, [
    {doing: 'Reaching ' + place.address + '…', ok: 'Reached ' + place.name + ' in 31 ms', failed: 'Couldn’t reach ' + place.name, fails: down,
      fix: 'It’s off or its address changed. This server keeps everything it already copied and tries again every few minutes.'},
    {doing: 'Checking the link code…', ok: 'Link code accepted'},
    {doing: 'Comparing copies…', ok: 'Both have the same messages', detail: 'Newest from your phone: 1:18 PM'},
  ], 'Everything works. Each keeps a full copy of the other.');
}

// The phone: Settings → FluidMessages Web

function phoneList() {
  $('title').textContent = 'FluidMessages Web';
  back = null;
  screen.append(copies(false));
  screen.append(el('div', 'Computers and servers', 'section'));
  const card = el('div', '', 'card');
  for (const place of places) {
    const row = button('', 'row', () => { view = 'detail:' + place.id; draw(); });
    row.append(dot(place.state));
    const words = el('span', '', 'words');
    const name = el('strong', place.name);
    if (place.primary) name.append(el('span', 'Settings', 'badge'));
    words.append(name, el('small', place.kind + ' · ' + place.when));
    row.append(words, el('span', '›', 'chev'));
    card.append(row);
  }
  const add = button('', 'row', () => { view = 'add'; draw(); });
  add.append(el('span', '+', 'add'), el('span', 'Add another computer or server', 'words add'));
  card.append(add);
  screen.append(card);
  screen.append(el('p', 'Each sync goes to every one, so if this phone or a computer breaks, the others still have your texts, photos, calls, and contacts. A text you write on any of them goes out once.', 'p'));
  const all = button('Test all', 'btn', () => { places.forEach((place) => { view = 'list'; phoneTest(place); }); });
  const wrap = el('div', '', 'btns');
  wrap.append(all);
  screen.append(wrap);
  for (const place of places) {
    const box = testBox(place.id);
    if (box) { box.prepend(el('strong', place.name)); screen.append(box); }
  }
}

function phoneDetail(place) {
  $('title').textContent = place.name;
  back = 'list';
  const card = el('div', '', 'card');
  const head = el('div', '', 'row');
  head.append(dot(place.state));
  const words = el('span', '', 'words');
  words.append(el('strong', place.when), el('small', place.address));
  head.append(words);
  card.append(head);
  screen.append(card);
  const tools = el('div', '', 'btns');
  tools.append(button('Test connection', 'btn primary', () => phoneTest(place)));
  screen.append(tools);
  const box = testBox(place.id);
  if (box) screen.append(box);
  screen.append(el('div', 'Options', 'section'));
  const options = el('div', '', 'card');
  const toggle = (label, hint, on, flip) => {
    const row = el('div', '', 'toggle');
    const text = el('span', label);
    text.append(el('small', hint));
    const sw = button('', 'switcher', () => { flip(); draw(); });
    sw.setAttribute('role', 'switch');
    sw.setAttribute('aria-checked', String(on));
    sw.setAttribute('aria-label', label);
    row.append(text, sw);
    options.append(row);
  };
  toggle('Browser messaging', 'Texts, photos, and calls sync here, and texts written here go out from this phone', place.messaging, () => { place.messaging = !place.messaging; });
  toggle('Settings come from here', 'Themes and chat settings stay the same as on this one. Only one can be on', !!place.primary,
    () => { places.forEach((other) => { other.primary = other === place; }); });
  screen.append(options);
  const remove = el('div', '', 'btns');
  remove.append(button('Remove ' + place.name, 'btn danger', () => {
    places.splice(places.indexOf(place), 1);
    view = 'list';
    draw();
  }));
  screen.append(remove);
}

function phoneAdd() {
  $('title').textContent = 'Add a computer or server';
  back = 'list';
  screen.append(el('p', 'Open FluidMessages Web on the other computer, or the server in Docker, and go to Settings → Phone and other devices → Connect your phone.', 'p'));
  const card = el('div', '', 'card');
  for (const [label, hint] of [['Find on this Wi-Fi', 'You click Connect on the computer'], ['Scan QR code', 'It shows when you choose Connect your phone'], ['Enter address and link code', 'For a server elsewhere, like https://messages.example.net']]) {
    const row = button('', 'row', () => {
      places.push({id: 'new' + places.length, name: 'Office PC', address: 'http://192.168.1.44:8080', kind: 'Desktop app', state: 'ok', when: 'Synced just now', messaging: true});
      view = 'list';
      draw();
    });
    const words = el('span', '', 'words');
    words.append(el('strong', label), el('small', hint));
    row.append(words, el('span', '›', 'chev'));
    card.append(row);
  }
  screen.append(card);
  screen.append(el('p', 'The ones you already have stay connected. In this mockup, any choice adds a made-up “Office PC”.', 'p'));
}

// The web: Settings → Phone and other devices

function web() {
  $('title').textContent = 'Settings';
  back = null;
  const cols = el('div', '', 'web-cols');
  const nav = el('nav', '', 'web-nav');
  for (const label of ['Appearance', 'Notifications', 'Phone and other devices', 'Accounts', 'Privacy', 'Backups']) {
    nav.append(el('div', label, label === 'Phone and other devices' ? 'on' : ''));
  }
  const main = el('div', '', 'web-main');
  main.append(copies(true));
  main.append(el('div', 'Your phone', 'section'));
  const phone = el('div', '', 'card');
  const row = el('div', '', 'row');
  row.append(dot('ok'));
  const words = el('span', '', 'words');
  words.append(el('strong', 'Pixel 7'), el('small', 'Last synced 1:18 PM · also syncs to Home server and Laptop'));
  row.append(words);
  phone.append(row);
  main.append(phone);
  const tools = el('div', '', 'btns');
  tools.append(button('Test connection', 'btn primary', webTest), button('Connect another phone', 'btn', () => {}));
  main.append(tools);
  const box = testBox('phone');
  if (box) main.append(box);

  main.append(el('div', 'Other servers with a copy', 'section'));
  const others = el('div', '', 'card');
  for (const place of places.filter((item) => item.id !== 'desk')) {
    const line = el('div', '', 'row');
    line.append(dot(place.state));
    const text = el('span', '', 'words');
    text.append(el('strong', place.name + ' · ' + place.kind),
      el('small', place.address + ' · ' + (place.state === 'ok' ? 'Copied 1 min ago, both ways' : 'Not reached since yesterday, 6:02 PM')));
    line.append(text, button('Test', 'btn', () => serverTest(place)));
    others.append(line);
  }
  main.append(others);
  for (const place of places.filter((item) => item.id !== 'desk')) {
    const result = testBox('web-' + place.id);
    if (result) { result.prepend(el('strong', place.name)); main.append(result); }
  }
  main.append(el('p', 'This server and these copy your phone’s texts, photos, calls, and contacts from each other. If your phone can only reach one of them, the rest still catch up, and if this computer dies, they still have everything. A text you write on any of them goes out once, from your phone.', 'p'));
  main.append(el('div', 'Add a server', 'section'));
  const form = el('div', '', 'card');
  form.style.padding = '4px 14px 10px';
  for (const [label, hint] of [['Address', 'https://messages.example.net'], ['Link code', 'From that server: Settings → Phone and other devices → Add a server']]) {
    const field = el('label', '', 'field');
    const input = el('input');
    input.placeholder = hint;
    field.append(el('span', label), input);
    form.append(field);
  }
  const connect = el('div', '', 'btns');
  connect.append(button('Connect', 'btn primary', () => {
    places.push({id: 'new' + places.length, name: 'Cloud VPS', address: 'https://fm.example.org', kind: 'Docker', state: 'ok', when: 'Synced just now', messaging: true});
    draw();
  }));
  form.append(connect);
  main.append(form);
  cols.append(nav, main);
  screen.append(cols);
}

const NOTES = {
  phone: [
    'Settings → FluidMessages Web lists every computer and server, each with a green, amber, or red dot and when it last synced.',
    'Each sync goes to all of them. Texts written on any of them are sent once.',
    'Test connection checks each step and says which one broke, and how to fix it.',
    'One of them is where settings come from (the “Settings” badge), so themes don’t fight.',
  ],
  web: [
    'Settings → Phone and other devices adds Test connection for your phone.',
    'Other servers, such as one in Docker, copy everything from each other, so losing the phone or this computer loses nothing.',
    'Add a server takes its address and a link code from that server.',
  ],
};
const TRIES = {
  phone: ['Tap Test all: the laptop fails and says why.', 'Open Home server and turn on Settings come from here.', 'Add another computer.'],
  web: ['Test connection: watch your phone answer.', 'Test the Laptop: it can’t be reached.', 'Connect a new server.'],
};

let drawn = '';
function draw() {
  // Test steps redraw in place; a new page starts at the top.
  const page = mode + view;
  const scroll = page === drawn ? (mode === 'web' ? screen.querySelector('.web-main')?.scrollTop : screen.scrollTop) || 0 : 0;
  drawn = page;
  screen.replaceChildren();
  $('device').classList.toggle('web', mode === 'web');
  if (mode === 'web') web();
  else if (view === 'add') phoneAdd();
  else if (view.startsWith('detail:')) {
    const place = places.find((item) => item.id === view.slice(7));
    if (place) phoneDetail(place); else { view = 'list'; phoneList(); }
  } else phoneList();
  if (mode === 'web') { const main = screen.querySelector('.web-main'); if (main) main.scrollTop = scroll; } else screen.scrollTop = scroll;
  $('back').disabled = !back;
  $('notes').replaceChildren(...NOTES[mode].map((text) => el('li', text)));
  $('tries').replaceChildren(...TRIES[mode].map((text) => el('li', text)));
}

$('back').addEventListener('click', () => { if (back) { view = back; draw(); } });
for (const [id, which] of [['as-phone', 'phone'], ['as-web', 'web']]) {
  $(id).addEventListener('click', () => {
    mode = which;
    $('as-phone').setAttribute('aria-selected', String(which === 'phone'));
    $('as-web').setAttribute('aria-selected', String(which === 'web'));
    draw();
  });
}
draw();
