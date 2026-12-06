{
  // The mockup's state: the picker's choice, the tray, and the thread. Pictures are drawn, not photos; people are made up.
  const MAX = 30;
  const $ = (id) => document.getElementById(id);
  const device = $('device');
  const PALETTES = [['#ff9a62', '#ffd27a', '#3b2a5c'], ['#5fb8ff', '#c9ecff', '#1d4e7a'], ['#7bd389', '#e4f7c8', '#2d5a3a'],
    ['#f27ea9', '#ffd6e5', '#5a2440'], ['#b39bff', '#e7e0ff', '#2e2466'], ['#ffcf5c', '#fff1c2', '#6b4a12']];
  const KINDS = ['hill', 'sea', 'plant', 'city', 'moon', 'cup'];
  const SIZES = [[4032, 3024], [3024, 4032], [1920, 1080], [2048, 1536]];
  const LIBRARY = Array.from({length: 48}, (_, i) => {
    const video = i % 11 === 4 || i % 13 === 9;
    const [w, h] = video ? [1920, 1080] : SIZES[i % SIZES.length];
    return {id: i, kind: KINDS[(i * 7) % KINDS.length], pal: PALETTES[(i * 5) % PALETTES.length], video, w, h,
      length: video ? `0:${String(8 + (i % 40)).padStart(2, '0')}` : '',
      name: (video ? 'VID_' : 'IMG_') + `202612${String(1 + (i % 5)).padStart(2, '0')}_${String(100000 + i * 3713).slice(0, 6)}` + (video ? '.mp4' : '.jpg'),
      size: video ? (3.2 + (i % 7) * 1.1).toFixed(1) + ' MB' : (0.8 + (i % 9) * 0.27).toFixed(1) + ' MB',
      taken: `Dec ${1 + (i % 5)}, 2026, ${1 + (i % 11)}:${String((i * 17) % 60).padStart(2, '0')} PM`};
  });
  let web = false;
  let picked = [];     // ids, in the order they were ticked
  let tray = [];       // ids waiting to send
  let thread = [];     // {type:'time'} | {type:'text', side, text, at, status} | {type:'media', side, id, at, status, caption}
  let snackTimer = 0;
  let minute = 41;     // the mockup's clock: 9:41, moved on by "Wait a minute"

  const via = () => (web ? 'Matrix' : 'MMS');
  const viaLong = () => (web ? 'Matrix · end-to-end encrypted' : 'Picture message (MMS)');
  const clock = () => `9:${String(minute).padStart(2, '0')}`;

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

  // A video's play mark and length, on any thumbnail.
  const badge = (item) => (item.video ? `<span class="play" aria-hidden="true">▶</span><span class="vid">${item.length}</span>` : '');

  function startThread() {
    minute = 41;
    thread = [{type: 'time', text: 'Today'},
      {type: 'text', side: 'in', text: 'How was the trip? Send pictures!', at: '9:12', status: 'Received'},
      {type: 'media', side: 'in', id: 30, at: '9:14', status: 'Received', caption: 'Here are mine from the lake'},
      {type: 'media', side: 'in', id: 35, at: '9:14', status: 'Received'},
      {type: 'media', side: 'in', id: 31, at: '9:14', status: 'Received'},
      {type: 'text', side: 'out', text: 'So many. Picking the good ones now', at: '9:20', status: 'Delivered'}];
  }

  // Photos and videos from the same person in the same minute show together as one set.
  function groups() {
    const out = [];
    thread.forEach((m, index) => {
      const last = out[out.length - 1];
      if (m.type === 'media' && last && last.type === 'set' && last.side === m.side && last.at === m.at) last.items.push(index);
      else if (m.type === 'media') out.push({type: 'set', side: m.side, at: m.at, items: [index]});
      else out.push({...m, index});
    });
    return out;
  }

  function setStatus(items) {
    const list = items.map((i) => thread[i]);
    const sending = list.filter((m) => m.status === 'Sending').length;
    if (sending) return `Sending ${list.length - sending + 1} of ${list.length}…`;
    return list[0].status;
  }

  function renderThread() {
    $('thread').innerHTML = groups().map((g) => {
      if (g.type === 'time') return `<div class="time">${g.text}</div>`;
      if (g.type === 'text') {
        return `<div class="msg ${g.side}" data-msg="${g.index}" tabindex="0">${escape(g.text)}<span class="meta">${g.at}${g.side === 'out' ? ' · ' + g.status : ''}</span></div>`;
      }
      const shown = g.items.slice(0, 4);
      const more = g.items.length - shown.length;
      const caption = thread[g.items[0]].caption;
      const tiles = shown.map((index, i) => {
        const m = thread[index];
        const item = LIBRARY[m.id];
        const extra = i === 3 && more > 0 ? ` more" data-more="+${more}` : '';
        return `<button class="ph${m.status === 'Sending' ? ' wait' : ''}${extra}" data-open="${g.items.join(',')}" data-at="${i}" aria-label="${item.video ? 'Video' : 'Photo'} ${i + 1} of ${g.items.length}">${art(item)}${badge(item)}</button>`;
      }).join('');
      const count = g.items.length;
      return `<div class="bundle ${g.side}" data-set="${g.items.join(',')}" tabindex="0"><div class="set n${Math.min(count, 4)}">${tiles}</div>`
        + (caption ? `<div class="cap">${escape(caption)}</div>` : '')
        + `<span class="meta">${g.at}${g.side === 'out' ? ' · ' + setStatus(g.items) : ''}${count > 1 ? ' · ' + count + ' items' : ''}</span></div>`;
    }).join('');
    $('thread').scrollTop = $('thread').scrollHeight;
  }

  function renderTray() {
    $('tray').hidden = tray.length === 0;
    $('tray-count').textContent = tray.length + (tray.length === 1 ? ' item' : ' items') + ' · ' + (MAX - tray.length) + ' more allowed';
    $('tray-row').innerHTML = tray.map((id, i) => `<div class="thumb"><button class="thumb" data-view="${i}" aria-label="See item ${i + 1}">${art(LIBRARY[id])}${badge(LIBRARY[id])}</button><span class="n">${i + 1}</span><button class="x" data-drop="${i}" aria-label="Remove item ${i + 1}">✕</button></div>`).join('')
      + `<button class="thumb more" id="tray-add" aria-label="Add more" ${tray.length >= MAX ? 'disabled' : ''}>+</button>`;
    $('tray-note').textContent = 'Your text goes with the first one. They arrive as one set, in this order.';
  }

  function renderPicker() {
    const room = MAX - tray.length;
    $('picker-title').textContent = picked.length ? `${picked.length} of ${room} selected` : `Select up to ${room}`;
    $('picker-add').disabled = picked.length === 0;
    $('picker-add').textContent = picked.length ? `Add (${picked.length})` : 'Add';
    $('grid').innerHTML = LIBRARY.map((item) => {
      const order = picked.indexOf(item.id);
      return `<button class="cell${order >= 0 ? ' on' : ''}" data-pick="${item.id}" aria-pressed="${order >= 0}" aria-label="${item.video ? 'Video' : 'Picture'} ${item.id + 1}">${art(item)}<span class="tick">${order >= 0 ? order + 1 : ''}</span>${item.video ? `<span class="vid">${item.length}</span>` : ''}</button>`;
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
    $('caption').value = '';
    if (!tray.length) {
      if (text) { thread.push({type: 'text', side: 'out', text, at: clock(), status: 'Sending'}); renderThread(); settle([thread.length - 1]); }
      return;
    }
    const start = thread.length;
    tray.forEach((id, i) => thread.push({type: 'media', side: 'out', id, at: clock(), status: 'Sending', caption: i === 0 ? text : '', via: via()}));
    const indexes = tray.map((_, i) => start + i);
    tray = [];
    renderTray();
    renderThread();
    settle(indexes);
  }

  // One at a time, as the app sends them; texts then get their delivery reports.
  function settle(indexes) {
    let at = 0;
    const tick = () => {
      thread[indexes[at]].status = 'Sent';
      at += 1;
      renderThread();
      if (at < indexes.length) setTimeout(tick, 420);
      else setTimeout(() => { indexes.forEach((i) => { thread[i].status = web ? 'Read' : 'Delivered'; }); renderThread(); }, 900);
    };
    setTimeout(tick, 420);
  }

  // The viewer flips through a set; Info (or a swipe up) shows what the item is and how it was sent.
  let viewing = null;
  function view(entries, index, fromTray) {
    viewing = {entries, at: index, fromTray};
    $('viewer').hidden = false;
    $('info').hidden = true;
    $('viewer-edit').hidden = !fromTray;
    showViewer();
  }

  function showViewer() {
    const {entries, at} = viewing;
    const entry = entries[at];
    const item = LIBRARY[entry.id];
    $('viewer-count').textContent = entries.length > 1 ? `${at + 1} of ${entries.length}` : (item.video ? 'Video' : 'Photo');
    $('viewer-img').innerHTML = art(item) + (item.video ? '<span class="big-play" aria-hidden="true">▶</span>' : '');
    $('viewer-dots').innerHTML = entries.length > 1 ? entries.map((_, i) => `<span class="${i === at ? 'on' : ''}"></span>`).join('') : '';
    $('viewer-prev').hidden = at === 0;
    $('viewer-next').hidden = at === entries.length - 1;
    $('swipe-hint').textContent = 'Swipe up or tap Info for details';
    if (!$('info').hidden) renderInfo();
  }

  function flip(step) {
    if (!viewing) return;
    viewing.at = Math.max(0, Math.min(viewing.entries.length - 1, viewing.at + step));
    showViewer();
  }

  function rows(list) {
    return '<dl class="rows">' + list.filter(([, value]) => value).map(([term, value]) => `<dt>${term}</dt><dd>${value}</dd>`).join('') + '</dl>';
  }

  function renderInfo() {
    const entry = viewing.entries[viewing.at];
    const item = LIBRARY[entry.id];
    const out = entry.side === 'out';
    const sentWith = entry.side ? (entry.via === 'Matrix' || (web && !entry.via) ? 'Matrix · end-to-end encrypted' : 'Picture message (MMS)') : '';
    $('info-body').innerHTML = `<h3>${item.video ? 'Video' : 'Photo'} details</h3>` + rows([
      ['Status', entry.side ? (out ? statusLong(entry.status) : 'Received') : 'Not sent yet · item ' + (viewing.at + 1) + ' of ' + viewing.entries.length],
      [out ? 'Sent' : entry.side ? 'Received' : '', entry.side ? 'Today, ' + entry.at + ' AM' : ''],
      [out ? 'Sent with' : entry.side ? 'Came by' : '', sentWith],
      [out ? 'To' : entry.side ? 'From' : '', entry.side ? 'Rin Takeda' : ''],
      ['In a set', viewing.entries.length > 1 ? `${viewing.at + 1} of ${viewing.entries.length}` : ''],
      ['File', item.name],
      ['Type', item.video ? 'MP4 video' : 'JPEG photo'],
      ['Size', item.size],
      ['Dimensions', `${item.w} × ${item.h}`],
      ['Length', item.length],
      ['Taken', item.taken],
    ]);
  }

  const statusLong = (status) => ({Sending: 'Sending…', Sent: 'Sent · waiting for delivery report', Delivered: 'Delivered', Read: 'Read'}[status] || status);

  function openInfo() { $('info').hidden = false; renderInfo(); }

  // Press and hold (or right-click) a message for its menu; Message details lists time, status, and how it went.
  let menuFor = null;
  function openMenu(target, x, y) {
    menuFor = target;
    const box = device.getBoundingClientRect();
    const menu = $('menu');
    menu.hidden = false;
    menu.style.left = Math.min(x - box.left, box.width - 200) + 'px';
    menu.style.top = Math.min(y - box.top, box.height - 150) + 'px';
  }

  function details() {
    $('menu').hidden = true;
    const indexes = menuFor.dataset.set ? menuFor.dataset.set.split(',').map(Number) : [Number(menuFor.dataset.msg)];
    const first = thread[indexes[0]];
    const out = first.side === 'out';
    const sentWith = first.type === 'text' ? (web ? 'Matrix · end-to-end encrypted' : 'Text message (SMS)') : (first.via === 'Matrix' || (web && !first.via) ? 'Matrix · end-to-end encrypted' : 'Picture message (MMS)');
    let html = rows([
      ['Direction', out ? 'Outgoing' : 'Incoming'],
      [out ? 'To' : 'From', 'Rin Takeda'],
      ['When', 'Sunday, December 6, 2026 · ' + first.at + ' AM'],
      ['Sent with', sentWith],
      ['Status', out ? (indexes.length > 1 ? setStatus(indexes) : statusLong(first.status)) : 'Received'],
      ['Encrypted', sentWith.includes('encrypted') ? 'Yes' : 'No · texts and picture messages aren\'t encrypted'],
      ['Items', indexes.length > 1 ? indexes.length + ' in this set' : ''],
    ]);
    if (first.type === 'media') {
      html += '<h3>Each item</h3><ul class="items">' + indexes.map((index, i) => {
        const m = thread[index];
        const item = LIBRARY[m.id];
        return `<li><span class="mini">${art(item)}</span><span><b>${i + 1}. ${item.video ? 'Video ' + item.length : 'Photo'}</b> · ${item.size}<br><small>${out ? statusLong(m.status) : 'Received'} · ${m.at}</small></span></li>`;
      }).join('') + '</ul>';
    }
    $('details-body').innerHTML = html;
    $('details').hidden = false;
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

  function closeAll() { ['sheet', 'picker', 'viewer', 'info', 'menu', 'details'].forEach((id) => { $(id).hidden = true; }); }

  function reset() {
    tray = []; picked = [];
    closeAll();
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
    if (seen) { view(tray.map((id) => ({id})), Number(seen.dataset.view), true); return; }
    if (event.target.closest('#tray-add')) openPicker();
  };

  // Tap a tile to open the set there; hold or right-click a message for its menu.
  let hold = 0;
  let held = false;
  $('thread').addEventListener('pointerdown', (event) => {
    const target = event.target.closest('[data-set],[data-msg]');
    held = false;
    if (!target) return;
    hold = setTimeout(() => { held = true; openMenu(target, event.clientX, event.clientY); }, 480);
  });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach((name) => $('thread').addEventListener(name, () => clearTimeout(hold)));
  $('thread').addEventListener('contextmenu', (event) => {
    const target = event.target.closest('[data-set],[data-msg]');
    if (!target) return;
    event.preventDefault();
    openMenu(target, event.clientX, event.clientY);
  });
  $('thread').onclick = (event) => {
    if (held) { held = false; return; }
    const tile = event.target.closest('[data-open]');
    if (!tile) return;
    const entries = tile.dataset.open.split(',').map((i) => thread[Number(i)]);
    view(entries, Number(tile.dataset.at), false);
  };
  $('menu').onclick = (event) => {
    const choice = event.target.closest('[data-do]');
    if (!choice) return;
    if (choice.dataset.do === 'details') details();
    else $('menu').hidden = true;
  };
  document.addEventListener('pointerdown', (event) => { if (!$('menu').hidden && !event.target.closest('#menu')) $('menu').hidden = true; });
  $('details-close').onclick = () => { $('details').hidden = true; };

  $('viewer-close').onclick = () => { $('viewer').hidden = true; viewing = null; };
  $('viewer-prev').onclick = () => flip(-1);
  $('viewer-next').onclick = () => flip(1);
  $('viewer-info').onclick = () => ($('info').hidden ? openInfo() : ($('info').hidden = true));
  $('info-close').onclick = () => { $('info').hidden = true; };
  $('viewer-edit').onclick = () => { $('swipe-hint').textContent = 'The photo editor opens here (crop, draw, blur), as it does today.'; };
  let drag = null;
  $('viewer-img').addEventListener('pointerdown', (event) => { drag = {x: event.clientX, y: event.clientY}; });
  $('viewer-img').addEventListener('pointerup', (event) => {
    if (!drag) return;
    const dx = event.clientX - drag.x;
    const dy = event.clientY - drag.y;
    drag = null;
    if (dy < -50 && Math.abs(dy) > Math.abs(dx)) openInfo();
    else if (dy > 50 && Math.abs(dy) > Math.abs(dx)) { if (!$('info').hidden) $('info').hidden = true; else { $('viewer').hidden = true; viewing = null; } }
    else if (Math.abs(dx) > 40) flip(dx < 0 ? 1 : -1);
  });
  document.addEventListener('keydown', (event) => {
    if (!viewing || $('viewer').hidden) return;
    if (event.key === 'ArrowRight') flip(1);
    else if (event.key === 'ArrowLeft') flip(-1);
    else if (event.key === 'ArrowUp') openInfo();
    else if (event.key === 'ArrowDown') $('info').hidden = true;
    else if (event.key === 'Escape') { $('viewer').hidden = true; viewing = null; }
  });

  $('clear').onclick = () => { tray = []; renderTray(); };
  $('send').onclick = send;
  $('caption').onkeydown = (event) => { if (event.key === 'Enter') send(); };
  $('fill').onclick = () => { tray = [3, 8, 4, 14, 21, 27].filter((id) => !tray.includes(id)).concat(tray).slice(0, MAX); closeAll(); renderTray(); };
  $('later').onclick = () => { minute += 1; snack(`It's now ${clock()}. What you send next starts a new set.`); };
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
