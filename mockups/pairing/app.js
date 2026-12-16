'use strict';
// A clickable mockup only: no network. The phone and the computer share one pretend state.

const PHONE_NAME = 'Pixel 8', COMPUTER = 'Office desktop', MATCH = '482 913', CODE = 'K7Q2-XM4P';
const state = {where: 'nearby', phone: 'add', anywhere: false, request: false, linked: false, via: '', searching: true, problem: '', tested: ''};

const phone = document.getElementById('phone'), web = document.getElementById('web');
const html = (strings, ...values) => strings.reduce((out, part, i) => out + part + (i < values.length ? values[i] : ''), '');

// A pretend QR code: finder squares and a fixed pattern, so it looks right without encoding anything.
function qr() {
  let cells = '';
  let seed = 7;
  for (let y = 0; y < 25; y++) for (let x = 0; x < 25; x++) {
    const finder = (x < 8 && y < 8) || (x > 16 && y < 8) || (x < 8 && y > 16);
    seed = (seed * 9301 + 49297) % 233280;
    if (!finder && seed / 233280 > .52) cells += `<rect x="${x}" y="${y}" width="1" height="1"/>`;
  }
  const finder = (x, y) => `<rect x="${x}" y="${y}" width="7" height="7"/><rect x="${x + 1}" y="${y + 1}" width="5" height="5" fill="#fff"/><rect x="${x + 2}" y="${y + 2}" width="3" height="3"/>`;
  return `<svg class="qr" viewBox="0 0 25 25" role="img" aria-label="QR code to scan with the phone" shape-rendering="crispEdges"><g fill="#111">${cells}${finder(0, 0)}${finder(18, 0)}${finder(0, 18)}</g></svg>`;
}

const keyhole = (size = 42) => `<svg class="icon" width="${size}" height="${size}" viewBox="0 0 100 100" aria-hidden="true"><defs><linearGradient id="t" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3E9BFF"/><stop offset="1" stop-color="#0060D6"/></linearGradient></defs><rect width="100" height="100" rx="22.5" fill="url(#t)"/><path d="M50 24C68 24 82 34 82 48C82 62 68 72 50 72C46 72 42 71.5 38.5 70.6C34 74.5 28 77 22 77.5C25 74 27 70.5 27.6 66.5C21.6 61.8 18 55.3 18 48C18 34 32 24 50 24Z" fill="#fff"/><circle cx="50" cy="43.5" r="6.6" fill="#1673EC"/><path d="M46.4 46.5H53.6L55.4 58.5H44.6Z" fill="#1673EC"/></svg>`;

function drawPhone() {
  const s = state;
  if (s.phone === 'add') {
    const found = s.where === 'nearby' && !s.searching;
    phone.innerHTML = html`
      <h3>Add a computer</h3>
      <p class="muted">Open FluidMessages Web on the computer. If it's on this Wi-Fi, it shows up here.</p>
      ${s.searching ? `<div class="found"><span class="spin" aria-hidden="true"></span><div class="grow"><h4>Looking on this Wi-Fi…</h4></div></div>` : ''}
      ${found ? `<div class="found">${keyhole()}<div class="grow"><h4>${COMPUTER}</h4><p class="muted">FluidMessages Web · on this Wi-Fi</p></div><button class="btn" data-act="ask">Connect</button></div>` : ''}
      ${!s.searching && s.where === 'away' ? `<div class="card"><h4>Nothing on this Wi-Fi</h4><p class="muted">Away from the computer? Scan its QR code. To connect from anywhere, turn on Reach this computer from anywhere on the computer first.</p></div>` : ''}
      <h4 style="margin-top:6px">Other ways</h4>
      <div class="list">
        <button type="button" data-act="scan">📷<span>Scan the QR code<small>On the computer: Connect a phone</small></span><span class="chev">›</span></button>
        <button type="button" data-act="code">🔢<span>Type a pairing code<small>On the same Wi-Fi</small></span><span class="chev">›</span></button>
        <button type="button" data-act="address">🌐<span>Enter an address<small>For your own domain or private network</small></span><span class="chev">›</span></button>
      </div>`;
  } else if (s.phone === 'waiting') {
    phone.innerHTML = html`
      <h3>Connect to ${COMPUTER}</h3>
      <p class="muted">Check that the computer shows the same number, then click Connect there.</p>
      <div class="code">${MATCH}</div>
      <div class="found"><span class="spin" aria-hidden="true"></span><div class="grow"><h4>Waiting for the computer…</h4></div></div>
      <button class="btn ghost wide" data-act="cancel">Cancel</button>`;
  } else if (s.phone === 'code') {
    phone.innerHTML = html`
      <h3>Type a pairing code</h3>
      <p class="muted">It's on the computer, under Connect a phone. Works on the same Wi-Fi.</p>
      <input class="type" id="typed" maxlength="9" placeholder="XXXX-XXXX" aria-label="Pairing code" value="${CODE}">
      ${s.problem ? `<p class="muted" role="alert">${s.problem}</p>` : ''}
      <button class="btn wide" data-act="codego">Connect</button>
      <button class="btn ghost wide" data-act="back">Back</button>`;
  } else if (s.phone === 'scan') {
    phone.innerHTML = html`
      <h3>Scan the QR code</h3>
      <div style="aspect-ratio:1;border-radius:20px;background:#111;display:grid;place-items:center;color:#9aa4b2">Camera</div>
      ${s.problem ? `<div class="card" role="alert"><h4>Couldn't reach it from here</h4><p class="muted">${s.problem}</p></div>` : ''}
      <button class="btn wide" data-act="scanned">Pretend it saw the code</button>
      <button class="btn ghost wide" data-act="back">Back</button>`;
  } else if (s.phone === 'address') {
    phone.innerHTML = html`
      <h3>Enter an address</h3>
      <p class="muted">Only for a computer you reach by your own domain or a private network like Tailscale. Most people won't need this.</p>
      <input class="type" style="font-size:16px;letter-spacing:0;text-transform:none" value="https://messages.example.org" aria-label="Address">
      <input class="type" style="font-size:16px;letter-spacing:0;text-transform:none" value="link code from the computer" aria-label="Link code">
      <button class="btn wide" data-act="back">Back</button>`;
  } else if (s.phone === 'linked') {
    const home = s.where === 'nearby';
    phone.innerHTML = html`
      <h3>${COMPUTER}</h3>
      <div class="row"><span class="dot ok"></span><p class="muted">Connected ${s.via}</p></div>
      <div class="card">
        <h4>Ways to reach it</h4>
        <div class="row"><span class="dot ${home ? 'ok' : 'off'}"></span><div class="grow"><b>Home Wi-Fi</b><p class="muted">${home ? 'In use · fastest' : 'Not on that Wi-Fi now'}</p></div></div>
        <div class="row"><span class="dot ${s.anywhere ? (home ? 'wait' : 'ok') : 'off'}"></span><div class="grow"><b>From anywhere, through Tor</b><p class="muted">${s.anywhere ? (home ? 'Ready when you leave' : 'In use · a little slower') : 'Off on the computer'}</p></div></div>
        <p class="muted">If the computer's address changes, the phone finds it again on the same Wi-Fi by itself.</p>
      </div>
      <button class="btn ghost wide" data-act="test">Test connection</button>
      ${s.tested ? `<p class="muted" role="status">${s.tested}</p>` : ''}
      <button class="btn ghost wide" data-act="restart">Start over</button>`;
  }
}

function drawWeb() {
  const s = state;
  const request = s.request ? html`
    <div class="card request" role="alert">
      <h4>${PHONE_NAME} wants to connect</h4>
      <p class="muted">Check that the phone shows the same number.</p>
      <div class="code small">${MATCH}</div>
      <div class="row"><button class="btn" data-act="allow">Connect</button><button class="btn ghost" data-act="deny">Not now</button></div>
    </div>` : '';
  const linked = s.linked ? html`
    <div class="card"><div class="row"><span class="dot ok"></span><div class="grow"><h4>${PHONE_NAME}</h4><p class="muted">Connected ${s.via}</p></div></div></div>` : '';
  web.innerHTML = html`
    <h3>Connect a phone</h3>
    ${request}${linked}
    <div class="connect">
      ${qr()}
      <div style="display:flex;flex-direction:column;gap:10px">
        <p class="muted">In FluidMessages on the phone: Settings → FluidMessages Web → Add a computer. On the same Wi-Fi it finds this computer by itself, or scan this code.</p>
        <div><p class="muted">Or type this pairing code</p><div class="code small">${CODE}</div></div>
        <p class="muted">${s.anywhere ? 'This QR code also works away from home.' : 'This QR code works on the same Wi-Fi.'}</p>
      </div>
    </div>
    <div class="card">
      <div class="row">
        <div class="grow"><h4>Reach this computer from anywhere</h4><p class="muted">Your phone can sync when it isn't on this Wi-Fi, through Tor: no account, no router settings, and no company in between. A little slower than home Wi-Fi. This computer has to stay on.</p></div>
        <button class="toggle" role="switch" aria-checked="${s.anywhere}" aria-label="Reach this computer from anywhere" data-act="anywhere"></button>
      </div>
    </div>
    <details class="card"><summary><b>Addresses, for typing in by hand</b></summary>
      <p class="muted">On the same Wi-Fi: https://192.168.1.24:8443 · Private network: https://100.88.12.4:8443${s.anywhere ? ' · From anywhere: a long .onion address' : ''}</p>
    </details>`;
}

function draw() { drawPhone(); drawWeb(); }

function search() {
  state.searching = true;
  draw();
  setTimeout(() => { state.searching = false; draw(); }, 1300);
}

function link(via) {
  Object.assign(state, {phone: 'linked', linked: true, request: false, via, problem: '', tested: ''});
  draw();
}

document.addEventListener('click', (event) => {
  const start = event.target.closest('[data-start]');
  if (start) {
    document.querySelectorAll('[data-start]').forEach((b) => b.setAttribute('aria-pressed', String(b === start)));
    Object.assign(state, {where: start.dataset.start, phone: 'add', request: false, linked: false, problem: ''});
    search();
    return;
  }
  const act = event.target.closest('[data-act]')?.dataset.act;
  if (!act) return;
  const s = state;
  if (act === 'ask') { Object.assign(s, {phone: 'waiting', request: true}); }
  else if (act === 'allow') { link('on this Wi-Fi'); return; }
  else if (act === 'deny' || act === 'cancel') { Object.assign(s, {phone: 'add', request: false}); }
  else if (act === 'code') { Object.assign(s, {phone: 'code', problem: ''}); }
  else if (act === 'codego') {
    if (s.where === 'away') { s.problem = 'No computer with that code on this Wi-Fi. Away from home, scan the QR code instead.'; }
    else { Object.assign(s, {phone: 'waiting', request: true}); }
  }
  else if (act === 'scan') { Object.assign(s, {phone: 'scan', problem: ''}); }
  else if (act === 'scanned') {
    if (s.where === 'nearby') { link('on this Wi-Fi'); return; }
    if (s.anywhere) { link('from anywhere, through Tor'); return; }
    s.problem = 'This phone isn\'t on the computer\'s Wi-Fi. On the computer, turn on Reach this computer from anywhere, then scan again.';
  }
  else if (act === 'address') { s.phone = 'address'; }
  else if (act === 'back') { Object.assign(s, {phone: 'add', problem: ''}); }
  else if (act === 'anywhere') {
    s.anywhere = !s.anywhere;
    if (s.linked && s.where === 'away') s.via = s.anywhere ? 'from anywhere, through Tor' : 'not right now';
  }
  else if (act === 'test') { s.tested = s.where === 'nearby' || s.anywhere ? 'Test connection: it answered.' : 'Test connection: can\'t reach it from this network.'; }
  else if (act === 'restart') { Object.assign(s, {phone: 'add', linked: false, request: false}); search(); return; }
  draw();
});

search();
