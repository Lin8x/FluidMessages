{
  // The mockup's state: the picker's choice, the tray, and the thread. Pictures are drawn, not photos.
  const MAX = 30;
  const $ = (id) => document.getElementById(id);
  const device = $('device');
  const PALETTES = [['#ff9a62', '#ffd27a', '#3b2a5c'], ['#5fb8ff', '#c9ecff', '#1d4e7a'], ['#7bd389', '#e4f7c8', '#2d5a3a'],
    ['#f27ea9', '#ffd6e5', '#5a2440'], ['#b39bff', '#e7e0ff', '#2e2466'], ['#ffcf5c', '#fff1c2', '#6b4a12']];
  const KINDS = ['hill', 'sea', 'plant', 'city', 'moon', 'cup'];
  const LIBRARY = Array.from({length: 48}, (_, i) => ({id: i, kind: KINDS[(i * 7) % KINDS.length], pal: PALETTES[(i * 5) % PALETTES.length], video: i % 11 === 4}));
  let web = false;
  let picked = [];     // ids, in the order they were ticked
  let tray = [];       // ids waiting to send
  let thread = [];     // {type:'in'|'out'|'time', text} or {type:'set', ids, pending}
  let snackTimer = 0;

  function art(item) {
    const [a, b, c] = item.pal;
    const shape = {
      hill: `<path d="M0 70 Q25 45 50 62 T100 55 V100 H0Z" fill="${c}"/><circle cx="72" cy="30" r="12" fill="${b}"/>`,
      sea: `<circle cx="50" cy="48" r="16" fill="${b}"/><path d="M0 62 Q12 58 25 62 T50 62 T75 62 T100 62 V100 H0Z" fill="${c}"/>`,
      plant: `<rect x="38" y="66" width="24" height="22" rx="3" fill="${c}"/><path d="M50 66 C30 50 30 30 50 22 C70 30 70 50 50 66Z" fill="${b}"/>`,
      city: `<path d="M8 100V60h14V44h12v56M40 100V36h16v64M62 100V54h12V40h14v60" fill="${c}"/>`,
      moon: `<circle cx="58" cy="40" r="18" fill="${b}"/><circle cx="66" cy="34" r="16" fill="${a}"/><path d="M0 80 Q50 66 100 80V100H0Z" fill="${c}"/>`,
      cup: `<rect x="30" y="44" width="34" height="34" rx="6" fill="${c}"/><path d="M64 52 a8 8 0 0 1 0 16" stroke="${c}" stroke-width="5" fill="none"/><path d="M40 38 q4-8 0-14 M52 38 q4-8 0-14" stroke="${b}" stroke-width="3" fill="none"/>`,
    }[item.kind];
    return `<svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><defs><linearGradient id="g${item.id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient></defs><rect width="100" height="100" fill="url(#g${item.id})"/>${shape}</svg>`;
  }

  function startThread() {
    thread = [{type: 'time', text: 'Today 9:12'}, {type: 'in', text: 'How was the trip? Send pictures!'},
      {type: 'out', text: 'So many. Picking the good ones now'}];
  }

  function renderThread() {
    $('thread').innerHTML = thread.map((m, index) => {
      if (m.type === 'time') return `<div class="time">${m.text}</div>`;
      if (m.type !== 'set') return `<div class="msg ${m.type}">${escape(m.text)}</div>`;
      // Each photo is its own message, as photos are today; the text goes with the first.
      return m.ids.map((id, i) => `<div class="set one"><button class="ph${i >= m.sent ? ' wait' : ''}" data-set="${index}" data-i="${i}" aria-label="Photo ${i + 1} of ${m.ids.length}">${art(LIBRARY[id])}</button></div>`
        + (i === 0 && m.text ? `<div class="msg out caption-out">${escape(m.text)}</div>` : '')).join('')
        + `<div class="status-line">${m.sent < m.ids.length ? 'Sending ' + (m.sent + 1) + ' of ' + m.ids.length + '…' : m.ids.length + (m.ids.length === 1 ? ' photo' : ' photos') + ' · Delivered'}</div>`;
    }).join('');
    $('thread').scrollTop = $('thread').scrollHeight;
  }

  function renderTray() {
    $('tray').hidden = tray.length === 0;
    $('tray-count').textContent = tray.length + (tray.length === 1 ? ' photo' : ' photos') + ' · ' + (MAX - tray.length) + ' more allowed';
    $('tray-row').innerHTML = tray.map((id, i) => `<div class="thumb"><button class="thumb" data-view="${i}" aria-label="See photo ${i + 1}">${art(LIBRARY[id])}</button><span class="n">${i + 1}</span><button class="x" data-drop="${i}" aria-label="Remove photo ${i + 1}">✕</button></div>`).join('')
      + `<button class="thumb more" id="tray-add" aria-label="Add more" ${tray.length >= MAX ? 'disabled' : ''}>+</button>`;
    $('tray-note').textContent = 'Your text goes with photo 1. Each photo sends as its own message, in this order.';
    $('send').disabled = false;
  }

  function renderPicker() {
    const room = MAX - tray.length;
    $('picker-title').textContent = picked.length ? `${picked.length} of ${room} selected` : `Select up to ${room}`;
    $('picker-add').disabled = picked.length === 0;
    $('picker-add').textContent = picked.length ? `Add (${picked.length})` : 'Add';
    $('grid').innerHTML = LIBRARY.map((item) => {
      const order = picked.indexOf(item.id);
      return `<button class="cell${order >= 0 ? ' on' : ''}" data-pick="${item.id}" aria-pressed="${order >= 0}" aria-label="Picture ${item.id + 1}${item.video ? ', video' : ''}">${art(item)}<span class="tick">${order >= 0 ? order + 1 : ''}</span>${item.video ? '<span class="vid">0:12</span>' : ''}</button>`;
    }).join('');
  }

  function snack(text) {
    $('snack').textContent = text;
    $('snack').hidden = false;
    clearTimeout(snackTimer);
    snackTimer = setTimeout(() => { $('snack').hidden = true; }, 2600);
  }

  function openPicker() {
    $('sheet').hidden = true;
    picked = [];
    $('picker').hidden = false;
    renderPicker();
  }

  function send() {
    const text = $('caption').value.trim();
    if (!tray.length) {
      if (text) { thread.push({type: 'out', text}); $('caption').value = ''; renderThread(); }
      return;
    }
    const set = {type: 'set', ids: tray.slice(), text, sent: 0};
    thread.push(set);
    tray = [];
    $('caption').value = '';
    renderTray();
    renderThread();
    const tick = () => {
      set.sent += 1;
      renderThread();
      if (set.sent < set.ids.length) setTimeout(tick, 450);
    };
    setTimeout(tick, 450);
  }

  function view(ids, index) {
    let at = index;
    const show = () => {
      $('viewer-count').textContent = (at + 1) + ' of ' + ids.length + (ids.length > 1 ? ' · swipe or use ← →' : '');
      $('viewer-img').innerHTML = art(LIBRARY[ids[at]]);
    };
    $('viewer').hidden = false;
    $('viewer').onkeydown = null;
    $('viewer-img').onclick = (event) => {
      const half = event.clientX - $('viewer-img').getBoundingClientRect().left > $('viewer-img').clientWidth / 2;
      at = Math.max(0, Math.min(ids.length - 1, at + (half ? 1 : -1)));
      show();
    };
    document.onkeydown = (event) => {
      if ($('viewer').hidden) return;
      if (event.key === 'ArrowRight') at = Math.min(ids.length - 1, at + 1);
      else if (event.key === 'ArrowLeft') at = Math.max(0, at - 1);
      else if (event.key === 'Escape') { $('viewer').hidden = true; return; }
      show();
    };
    show();
  }

  function escape(text) {
    return String(text).replace(/[&<>"']/g, (c) => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));
  }

  function setWeb(on) {
    web = on;
    device.classList.toggle('web', on);
    $('as-phone').setAttribute('aria-selected', String(!on));
    $('as-web').setAttribute('aria-selected', String(on));
    document.querySelector('.who small').textContent = on ? 'Matrix · end-to-end encrypted' : 'Text message · SMS/MMS';
    $('caption').placeholder = on ? 'Message (drop photos here too)' : 'Text message';
  }

  function reset() {
    tray = []; picked = [];
    ['sheet', 'picker', 'viewer'].forEach((id) => { $(id).hidden = true; });
    $('caption').value = '';
    startThread();
    renderTray(); renderThread();
  }

  $('plus').onclick = () => { $('sheet').hidden = !$('sheet').hidden; };
  $('sheet').onclick = (event) => {
    const source = event.target.closest('[data-source]');
    if (!source) return;
    if (source.dataset.source === 'gallery') openPicker();
    else { $('sheet').hidden = true; }
  };
  $('grid').onclick = (event) => {
    const cell = event.target.closest('[data-pick]');
    if (!cell) return;
    const id = Number(cell.dataset.pick);
    const at = picked.indexOf(id);
    if (at >= 0) picked.splice(at, 1);
    else if (picked.length >= MAX - tray.length) { snack(`You can send up to ${MAX} at a time.`); return; }
    else picked.push(id);
    renderPicker();
  };
  $('picker-close').onclick = () => { $('picker').hidden = true; };
  $('picker-add').onclick = () => { tray = tray.concat(picked.filter((id) => !tray.includes(id))).slice(0, MAX); $('picker').hidden = true; renderTray(); };
  $('tray-row').onclick = (event) => {
    const drop = event.target.closest('[data-drop]');
    if (drop) { tray.splice(Number(drop.dataset.drop), 1); renderTray(); return; }
    const seen = event.target.closest('[data-view]');
    if (seen) { view(tray, Number(seen.dataset.view)); return; }
    if (event.target.closest('#tray-add')) openPicker();
  };
  $('thread').onclick = (event) => {
    const photo = event.target.closest('[data-set]');
    if (photo) view([thread[Number(photo.dataset.set)].ids[Number(photo.dataset.i)]], 0);
  };
  $('viewer-close').onclick = () => { $('viewer').hidden = true; };
  $('viewer-edit').onclick = () => { $('viewer-count').textContent = 'The photo editor opens here (crop, draw, blur), as it does today.'; };
  $('clear').onclick = () => { tray = []; renderTray(); };
  $('send').onclick = send;
  $('caption').onkeydown = (event) => { if (event.key === 'Enter') send(); };
  $('fill').onclick = () => { tray = [3, 8, 14, 21, 27].filter((id) => !tray.includes(id)).concat(tray).slice(0, MAX); $('sheet').hidden = $('picker').hidden = true; renderTray(); };
  $('reset').onclick = reset;
  $('as-phone').onclick = () => setWeb(false);
  $('as-web').onclick = () => setWeb(true);
  device.addEventListener('dragover', (event) => { if (web) event.preventDefault(); });
  device.addEventListener('drop', (event) => {
    if (!web) return;
    event.preventDefault();
    const room = MAX - tray.length;
    const count = Math.min(room, Math.max(1, event.dataTransfer.files.length));
    const free = LIBRARY.map((item) => item.id).filter((id) => !tray.includes(id)).slice(0, count);
    tray = tray.concat(free);
    renderTray();
  });

  reset();
}
