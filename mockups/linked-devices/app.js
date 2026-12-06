// Mockup only: simulates the screens. Every name and address here is made up.
const $ = (id) => document.getElementById(id);
const screen = $('screen');
let mode = 'phone';
let view = 'home';
let back = null;
const tests = {};
const list = {query: '', filter: 'all', sort: 'problems', selecting: false, picked: new Set()};
let sweep = null; // Test all: {done, total, bad}

// 50 made-up computers and servers: most fine, a few behind, a couple unreachable.
const NAMES = ['Desk PC', 'Home server', 'Laptop', 'Office PC', 'Garage NAS', 'Media box', 'Studio Mac', 'Kitchen tablet', 'Attic Pi', 'Work laptop'];
const places = [];
for (let i = 0; i < 50; i++) {
  const docker = i % 3 === 1;
  const name = i < NAMES.length ? NAMES[i] : (docker ? 'Cloud server ' : 'Backup PC ') + (i - NAMES.length + 1);
  const state = [2, 17, 33].includes(i) ? 'stale' : [21, 44].includes(i) ? 'down' : 'ok';
  const minutes = state === 'ok' ? 1 + (i * 7) % 14 : state === 'stale' ? 180 + i * 3 : 1800 + i * 9;
  places.push({id: 'p' + i, name, kind: docker ? 'Docker' : 'Desktop app', state, minutes, messaging: i % 7 !== 6, primary: i === 0,
    address: docker ? 'https://fm' + i + '.example.net' : 'http://192.168.1.' + (20 + i) + ':8080'});
}
function ago(minutes) {
  if (minutes < 60) return minutes + ' min ago';
  if (minutes < 1440) return Math.floor(minutes / 60) + ' h ago';
  return Math.floor(minutes / 1440) + ' d ago';
}
function when(place) {
  return place.state === 'down' ? 'Can’t be reached · last ' + ago(place.minutes) : 'Synced ' + ago(place.minutes);
}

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
function dot(state) { return el('span', '', 'dot' + (state === 'ok' ? '' : state === 'stale' ? ' stale' : state === 'wait' ? ' wait' : ' down')); }
const problems = () => places.filter((place) => place.state !== 'ok');

/** One summary for any number of places: counts and a bar, not a chip each. */
function summary(phoneSide) {
  const box = el('div', '', 'copies');
  const ok = places.filter((place) => place.state === 'ok').length;
  const stale = places.filter((place) => place.state === 'stale').length;
  const down = places.filter((place) => place.state === 'down').length;
  box.append(el('strong', 'Your messages are on ' + (places.length + 1) + ' devices'));
  const bar = el('div', '', 'meter');
  for (const [count, cls] of [[ok + 1, 'ok'], [stale, 'stale'], [down, 'down']]) {
    if (!count) continue;
    const part = el('span', '', cls);
    part.style.flex = String(count);
    bar.append(part);
  }
  bar.setAttribute('aria-hidden', 'true');
  box.append(bar);
  for (const [count, state, words] of [[ok + 1, 'ok', 'up to date'], [stale, 'stale', 'behind'], [down, 'down', 'can’t be reached']]) {
    if (!count) continue;
    const chip = el('span', '', 'chip');
    chip.append(dot(state), count + ' ' + words);
    box.append(chip);
  }
  box.append(el('small', phoneSide ? 'Including this phone' : 'Including your phone and this server', 'muted-line'));
  return box;
}

// Test connection for one: step by step, each a spinner, then ✓ or ✕.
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
function placeTest(place) {
  const down = place.state === 'down';
  runTest(place.id, [
    {doing: 'Reaching ' + place.address + '…', ok: 'Reached ' + place.name + ' in 84 ms', failed: 'Couldn’t reach ' + place.address, fails: down,
      fix: 'Is it on, with FluidMessages Web running, and reachable from here? Its address may have changed: open Settings → Phone and other devices on it to see it.'},
    {doing: 'Checking its certificate…', ok: 'Certificate matches the one you paired', detail: place.address.startsWith('https') ? 'Fingerprint 4F2A …' : 'Plain http on your home network'},
    {doing: 'Checking the link code…', ok: 'Link code accepted'},
    {doing: 'Sending a test sync…', ok: 'Sync went through', detail: '2,000 texts, 3 photos still to upload, 41 calls', delay: 1000},
  ], 'Everything works. ' + place.name + ' gets your texts, photos, and calls.');
}
function phoneTest() {
  runTest('phone', [
    {doing: 'Asking your phone to check in…', ok: 'Your phone answered in 3 seconds',
      detail: 'It checks in right away while FluidMessages is open on it, otherwise within 15 minutes', delay: 1600},
    {doing: 'Comparing what this server has…', ok: 'Up to date', detail: 'Texts, photos, and calls as of 1:18 PM'},
    {doing: 'Sending a test message to your phone…', ok: 'Your phone got it', detail: 'Nothing is texted to anyone'},
  ], 'Everything works. Texts you write here go out from your phone.');
}

/** Test all (or the ones picked): a few at a time, one progress bar, problems counted as they come. */
function testMany(targets) {
  sweep = {done: 0, total: targets.length, bad: 0};
  targets.forEach((place) => { place.testing = 'wait'; });
  let next = 0;
  const lane = () => {
    if (next >= targets.length) return;
    const place = targets[next++];
    setTimeout(() => {
      place.testing = place.state === 'down' ? 'bad' : 'ok';
      if (place.state === 'stale') { place.state = 'ok'; place.minutes = 0; }
      sweep.done++;
      if (place.testing === 'bad') sweep.bad++;
      draw();
      lane();
    }, 120 + (next % 5) * 40);
  };
  for (let i = 0; i < 6; i++) lane();
  draw();
}
function sweepBox() {
  if (!sweep) return null;
  const box = el('div', '', 'test sweep');
  box.setAttribute('aria-live', 'polite');
  const finished = sweep.done >= sweep.total;
  box.append(el('strong', finished ? 'Tested ' + sweep.total : 'Testing ' + sweep.done + ' of ' + sweep.total + '…'));
  const bar = el('div', '', 'progress');
  const fill = el('span');
  fill.style.width = (100 * sweep.done / sweep.total) + '%';
  bar.append(fill);
  box.append(bar);
  if (finished) {
    box.append(el('p', sweep.bad ? (sweep.total - sweep.bad) + ' work · ' + sweep.bad + ' can’t be reached' : 'All ' + sweep.total + ' work.',
      'verdict ' + (sweep.bad ? 'bad' : 'ok')));
    if (sweep.bad) box.append(button('Show the ' + sweep.bad + ' that failed', 'btn', () => { list.filter = 'problems'; open('list'); }));
  } else if (sweep.bad) box.append(el('small', sweep.bad + ' problem' + (sweep.bad === 1 ? '' : 's') + ' so far', 'muted-line'));
  return box;
}

function open(next) { view = next; draw(); }

// The full-screen list: search, filters, sort, select several, and Add at the bottom. Works the same for 3 or 300.

function shown() {
  const words = list.query.trim().toLowerCase();
  let rows = places.filter((place) => (!words || (place.name + ' ' + place.address + ' ' + place.kind).toLowerCase().includes(words))
    && (list.filter === 'all' || (list.filter === 'problems' ? place.state !== 'ok' : place.kind === list.filter)));
  const rank = {down: 0, stale: 1, ok: 2};
  rows = rows.slice().sort(list.sort === 'name' ? (a, b) => a.name.localeCompare(b.name, undefined, {numeric: true})
    : list.sort === 'recent' ? (a, b) => a.minutes - b.minutes
    : (a, b) => rank[a.state] - rank[b.state] || a.name.localeCompare(b.name, undefined, {numeric: true}));
  return rows;
}
function fullList(target) {
  const head = el('div', '', 'list-head');
  const search = el('input', '', 'search');
  search.type = 'search';
  search.placeholder = 'Search ' + places.length + ' by name or address';
  search.value = list.query;
  search.setAttribute('aria-label', 'Search computers and servers');
  search.addEventListener('input', () => { list.query = search.value; draw(); const again = screen.querySelector('.search'); again.focus(); again.setSelectionRange(again.value.length, again.value.length); });
  head.append(search);
  const chips = el('div', '', 'chips');
  const kinds = [['all', 'All ' + places.length], ['problems', 'Problems ' + problems().length], ['Docker', 'Docker'], ['Desktop app', 'Desktop app']];
  for (const [key, label] of kinds) {
    const chip = button(label, 'filter' + (list.filter === key ? ' on' : ''), () => { list.filter = key; draw(); });
    chip.setAttribute('aria-pressed', String(list.filter === key));
    chips.append(chip);
  }
  head.append(chips);
  const tools = el('div', '', 'list-tools');
  const sort = el('select', '', 'sort');
  sort.setAttribute('aria-label', 'Sort');
  for (const [key, label] of [['problems', 'Problems first'], ['recent', 'Last synced'], ['name', 'Name']]) {
    const option = el('option', label);
    option.value = key;
    option.selected = list.sort === key;
    sort.append(option);
  }
  sort.addEventListener('change', () => { list.sort = sort.value; draw(); });
  const rows = shown();
  tools.append(el('span', rows.length + (rows.length === 1 ? ' shown' : ' shown'), 'count'), sort,
    button(list.selecting ? 'Done' : 'Select', 'link', () => { list.selecting = !list.selecting; list.picked.clear(); draw(); }));
  head.append(tools);
  target.append(head);

  const sweepNow = sweepBox();
  if (sweepNow) target.append(sweepNow);
  const card = el('div', '', 'card');
  if (!rows.length) card.append(el('p', 'No matches for “' + list.query.trim() + '”', 'p'));
  for (const place of rows) {
    const row = button('', 'row compact' + (list.picked.has(place.id) ? ' picked' : ''), () => {
      if (list.selecting) { list.picked.has(place.id) ? list.picked.delete(place.id) : list.picked.add(place.id); draw(); }
      else open('detail:' + place.id);
    });
    if (list.selecting) row.append(el('span', list.picked.has(place.id) ? '✓' : '', 'check'));
    row.append(dot(place.testing === 'wait' ? 'wait' : place.state));
    const words = el('span', '', 'words');
    const name = el('strong', place.name);
    if (place.primary) name.append(el('span', 'Settings', 'badge'));
    words.append(name, el('small', place.kind + ' · ' + when(place)));
    row.append(words);
    if (place.testing === 'ok') row.append(el('span', '✓', 'result ok'));
    else if (place.testing === 'bad') row.append(el('span', '✕', 'result bad'));
    else if (!list.selecting) row.append(el('span', '›', 'chev'));
    card.append(row);
  }
  target.append(card);
  // Selecting: act on the ones picked. Otherwise Add and Test all stay at the bottom, however long the list is.
  const dock = el('div', '', 'dock');
  if (list.selecting) {
    const picked = places.filter((place) => list.picked.has(place.id));
    dock.append(el('span', picked.length + ' selected', 'count'),
      button('All shown', 'btn', () => { rows.forEach((place) => list.picked.add(place.id)); draw(); }),
      button('Test', 'btn primary', () => { if (picked.length) { list.selecting = false; list.picked.clear(); testMany(picked); } }),
      button('Remove', 'btn danger', () => {
        if (!picked.length) return;
        for (const place of picked) places.splice(places.indexOf(place), 1);
        list.picked.clear();
        list.selecting = false;
        draw();
      }));
  } else {
    dock.append(button('Test all', 'btn', () => testMany(places.slice())), button('+ Add', 'btn primary', () => open('add')));
  }
  target.append(dock);
}

// The phone

function phoneHome() {
  $('title').textContent = 'FluidMessages Web';
  back = null;
  screen.append(summary(true));
  const sweepNow = sweepBox();
  if (sweepNow) screen.append(sweepNow);
  const card = el('div', '', 'card');
  const all = button('', 'row', () => open('list'));
  const words = el('span', '', 'words');
  words.append(el('strong', 'Computers and servers'), el('small', places.length + ' connected · tap to search, sort, and manage'));
  all.append(words, el('span', String(places.length), 'count-pill'), el('span', '›', 'chev'));
  card.append(all);
  const add = button('', 'row', () => open('add'));
  add.append(el('span', '+', 'add'), el('span', 'Add another computer or server', 'words add'));
  card.append(add);
  screen.append(card);
  // Only what needs you is listed here, at most three, so this page stays short with any number.
  const needs = problems().sort((a, b) => (a.state === 'down' ? 0 : 1) - (b.state === 'down' ? 0 : 1));
  if (needs.length) {
    screen.append(el('div', 'Needs attention', 'section'));
    const box = el('div', '', 'card');
    for (const place of needs.slice(0, 3)) {
      const row = button('', 'row compact', () => open('detail:' + place.id));
      row.append(dot(place.state));
      const text = el('span', '', 'words');
      text.append(el('strong', place.name), el('small', when(place)));
      row.append(text, el('span', '›', 'chev'));
      box.append(row);
    }
    if (needs.length > 3) {
      const more = button('', 'row compact', () => { list.filter = 'problems'; open('list'); });
      more.append(el('span', 'See all ' + needs.length, 'words add'), el('span', '›', 'chev'));
      box.append(more);
    }
    screen.append(box);
  }
  const tools = el('div', '', 'btns');
  tools.append(button('Test all ' + places.length, 'btn', () => testMany(places.slice())));
  screen.append(tools);
  screen.append(el('p', 'Each sync goes to every one, so if this phone or a computer breaks, the others still have your texts, photos, calls, and contacts. A text written on any of them goes out once. Syncs go to a few at a time, so many servers don’t slow your phone down.', 'p'));
}

function phoneList() {
  $('title').textContent = 'Computers and servers';
  back = 'home';
  fullList(screen);
}

function detail(place, target) {
  const card = el('div', '', 'card');
  const head = el('div', '', 'row');
  head.append(dot(place.state));
  const words = el('span', '', 'words');
  words.append(el('strong', when(place)), el('small', place.kind + ' · ' + place.address));
  head.append(words);
  card.append(head);
  target.append(card);
  const tools = el('div', '', 'btns');
  tools.append(button('Test connection', 'btn primary', () => placeTest(place)));
  target.append(tools);
  const box = testBox(place.id);
  if (box) target.append(box);
  target.append(el('div', 'Options', 'section'));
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
  toggle('Browser messaging', 'Texts, photos, and calls sync here, and texts written here go out from your phone', place.messaging, () => { place.messaging = !place.messaging; });
  toggle('Settings come from here', 'Themes and chat settings match this one. Only one can be on', !!place.primary,
    () => { places.forEach((other) => { other.primary = other === place; }); });
  target.append(options);
  const remove = el('div', '', 'btns');
  remove.append(button('Remove ' + place.name, 'btn danger', () => { places.splice(places.indexOf(place), 1); open(back); }));
  target.append(remove);
}

function phoneAdd() {
  $('title').textContent = 'Add a computer or server';
  back = 'home';
  screen.append(el('p', 'Open FluidMessages Web on the other computer, or the server in Docker, and go to Settings → Phone and other devices → Connect your phone.', 'p'));
  const card = el('div', '', 'card');
  for (const [label, hint] of [['Find on this Wi-Fi', 'You click Connect on the computer'], ['Scan QR code', 'It shows when you choose Connect your phone'], ['Enter address and link code', 'For a server elsewhere, like https://messages.example.net']]) {
    const row = button('', 'row', () => {
      places.unshift({id: 'n' + Date.now(), name: 'New PC ' + (places.length + 1), address: 'http://192.168.1.99:8080', kind: 'Desktop app', state: 'ok', minutes: 0, messaging: true});
      list.filter = 'all';
      open('list');
    });
    const words = el('span', '', 'words');
    words.append(el('strong', label), el('small', hint));
    row.append(words, el('span', '›', 'chev'));
    card.append(row);
  }
  screen.append(card);
  screen.append(el('p', 'There’s no limit; the ones you have stay connected. In this mockup, any choice adds a made-up “New PC”.', 'p'));
}

// The web: Settings → Phone and other devices, with Other servers as a full page of its own

function web() {
  $('title').textContent = 'Settings';
  const cols = el('div', '', 'web-cols');
  const nav = el('nav', '', 'web-nav');
  for (const label of ['Appearance', 'Notifications', 'Phone and other devices', 'Accounts', 'Privacy', 'Backups']) {
    nav.append(el('div', label, label === 'Phone and other devices' ? 'on' : ''));
  }
  const main = el('div', '', 'web-main');
  if (view === 'list') {
    back = 'home';
    main.append(el('h2', 'Other servers with a copy', 'page-title'));
    fullList(main);
  } else if (view.startsWith('detail:')) {
    const place = places.find((item) => item.id === view.slice(7));
    back = 'list';
    main.append(el('h2', place.name, 'page-title'));
    detail(place, main);
  } else if (view === 'add') {
    back = 'home';
    main.append(el('h2', 'Add a server', 'page-title'));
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
      places.unshift({id: 'n' + Date.now(), name: 'Cloud server ' + (places.length + 1), address: 'https://fm-new.example.org', kind: 'Docker', state: 'ok', minutes: 0, messaging: true});
      list.filter = 'all';
      open('list');
    }));
    form.append(connect);
    main.append(form);
  } else {
    back = null;
    main.append(summary(false));
    main.append(el('div', 'Your phone', 'section'));
    const phone = el('div', '', 'card');
    const row = el('div', '', 'row');
    row.append(dot('ok'));
    const words = el('span', '', 'words');
    words.append(el('strong', 'Pixel 7'), el('small', 'Last synced 1:18 PM'));
    row.append(words);
    phone.append(row);
    main.append(phone);
    const tools = el('div', '', 'btns');
    tools.append(button('Test connection', 'btn primary', phoneTest), button('Connect another phone', 'btn', () => {}));
    main.append(tools);
    const box = testBox('phone');
    if (box) main.append(box);
    main.append(el('div', 'Other servers', 'section'));
    const card = el('div', '', 'card');
    const all = button('', 'row', () => open('list'));
    const text = el('span', '', 'words');
    text.append(el('strong', 'Other servers with a copy'), el('small', places.length + ' connected · ' + problems().length + ' need attention'));
    all.append(text, el('span', String(places.length), 'count-pill'), el('span', '›', 'chev'));
    card.append(all);
    const add = button('', 'row', () => open('add'));
    add.append(el('span', '+', 'add'), el('span', 'Add a server', 'words add'));
    card.append(add);
    main.append(card);
    main.append(el('p', 'This server and these copy your phone’s texts, photos, calls, and contacts from each other, so if your phone or this computer dies, the rest still have everything. A text you write on any of them goes out once, from your phone.', 'p'));
  }
  cols.append(nav, main);
  screen.append(cols);
}

const NOTES = {
  phone: [
    'Settings → FluidMessages Web stays short with any number: one summary with counts, the few that need attention, and a row that opens the full list.',
    'The full list fills the screen: search by name or address, filter (Problems, Docker, Desktop app), sort, and Select to test or remove many at once. Add and Test all stay pinned at the bottom.',
    'Test all checks them a few at a time with one progress bar, then offers to show only the ones that failed.',
    'Each one still opens to its own page with Test connection step by step.',
  ],
  web: [
    'Settings → Phone and other devices adds Test connection for your phone.',
    'Other servers open as a full page with the same search, filters, sort, select, and Test all.',
    'Add a server takes its address and a link code from that server. There’s no limit.',
  ],
};
const TRIES = {
  phone: ['Tap Test all 50: watch the bar, then show the failed ones.', 'Open Computers and servers, search “cloud”, and filter Docker.', 'Select several and remove them.'],
  web: ['Test connection: watch your phone answer.', 'Open Other servers and sort by Last synced.', 'Add a server.'],
};

let drawn = '';
function draw() {
  // Updates redraw in place; a new page starts at the top.
  const page = mode + view;
  const scroller = () => (mode === 'web' ? screen.querySelector('.web-main') : screen);
  const scroll = page === drawn ? scroller()?.scrollTop || 0 : 0;
  drawn = page;
  screen.replaceChildren();
  $('device').classList.toggle('web', mode === 'web');
  if (mode === 'web') web();
  else if (view === 'add') phoneAdd();
  else if (view === 'list') phoneList();
  else if (view.startsWith('detail:')) {
    const place = places.find((item) => item.id === view.slice(7));
    if (!place) { view = 'home'; phoneHome(); } else {
      $('title').textContent = place.name;
      back = 'list';
      detail(place, screen);
    }
  } else phoneHome();
  const target = scroller();
  if (target) target.scrollTop = scroll;
  $('back').disabled = !back;
  $('notes').replaceChildren(...NOTES[mode].map((text) => el('li', text)));
  $('tries').replaceChildren(...TRIES[mode].map((text) => el('li', text)));
}

$('back').addEventListener('click', () => { if (back) { list.selecting = false; open(back); } });
for (const [id, which] of [['as-phone', 'phone'], ['as-web', 'web']]) {
  $(id).addEventListener('click', () => {
    mode = which;
    view = 'home';
    $('as-phone').setAttribute('aria-selected', String(which === 'phone'));
    $('as-web').setAttribute('aria-selected', String(which === 'web'));
    draw();
  });
}
draw();
