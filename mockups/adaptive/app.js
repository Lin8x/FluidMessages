'use strict';
// A clickable mockup only. The layout is picked from the window's own width and height (ResizeObserver), never from
// the device, using the named sizes below: the one shared place every screen would switch at.
{
  const SIZES = [
    {id: 'very-short', name: 'Very short', rule: 'under 360 tall', what: 'Extras hide first; navigation in a menu'},
    {id: 'short-wide', name: 'Short and wide', rule: 'under 480 tall, 600+ wide', what: 'Side rail, slim header, content keeps the height'},
    {id: 'narrow', name: 'Narrow and tall', rule: 'under 600 wide, or about 9:16', what: 'One pane, bottom navigation'},
    {id: 'medium', name: 'Medium', rule: '600 to 839 wide', what: 'Side rail, list and chat side by side'},
    {id: 'wide', name: 'Wide', rule: '840 to 1599 wide', what: 'Full sidebar, list and chat'},
    {id: 'very-wide', name: 'Very wide', rule: '1600+ wide', what: 'Sidebar, list, chat, and details; text kept readable'},
  ];
  function shape(width, height) {
    if (height < 360) return 'very-short';
    if (height < 480 && width >= 600) return 'short-wide';
    if (width < 600 || (height / width >= 1.6 && width < 840)) return 'narrow';
    if (width < 840) return 'medium';
    if (width < 1600) return 'wide';
    return 'very-wide';
  }
  const PRESETS = [
    ['Phone', 390, 800], ['Foldable', 700, 820], ['Laptop', 1180, 760], ['Ultrawide', 1700, 760],
    ['Phone sideways', 820, 390], ['Split screen', 1000, 330],
  ];

  const CHATS = [
    {id: 'maya', name: 'Maya Torres', color: '#e8590c', preview: 'See you at 7?', lines: [['them', 'Are we still on for dinner?'], ['me', 'Yes! The usual place?'], ['them', 'See you at 7?']]},
    {id: 'book', name: 'Book club', color: '#2f9e44', preview: 'Chapter 9 was wild', lines: [['them', 'Who finished it?'], ['me', 'Just now'], ['them', 'Chapter 9 was wild']]},
    {id: 'sam', name: 'Sam Okafor', color: '#7048e8', preview: 'Sent a photo', lines: [['them', 'Look at this view'], ['them', 'Sent a photo'], ['me', 'Wow, where is that?']]},
    {id: 'dentist', name: 'Bright Smile Dental', color: '#1098ad', preview: 'Reminder: Tue 3:30 PM', lines: [['them', 'Reminder: Tue 3:30 PM. Reply C to confirm.']]},
  ];
  const ICONS = {
    messages: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" aria-hidden="true"><path d="M4 5h16v11H9l-5 4z"/></svg>',
    phone: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" aria-hidden="true"><path d="M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z"/></svg>',
    settings: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1 7 17M17 7l2.1-2.1"/></svg>',
  };
  const TABS = [['messages', 'Messages'], ['phone', 'Phone'], ['settings', 'Settings']];

  // What survives every change of layout.
  const state = {tab: 'messages', open: 'maya', showingChat: false, draft: '', menu: false, platform: 'android', current: ''};
  const win = document.getElementById('window'), app = document.getElementById('app');
  const esc = (text) => String(text).replace(/[&<>"']/g, (c) => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));

  const navButtons = (labels) => TABS.map(([id, label]) =>
    `<button type="button" data-tab="${id}" ${state.tab === id ? 'aria-current="page"' : ''} aria-label="${label}">${ICONS[id]}${labels ? `<span>${label}</span>` : ''}</button>`).join('');
  const nav = (kind) => kind === 'sidebar'
    ? `<nav class="nav sidebar" aria-label="Main"><div class="brand">FluidMessages</div>${navButtons(true)}</nav>`
    : `<nav class="nav ${kind}" aria-label="Main">${navButtons(true)}</nav>`;

  function list(head = true) {
    if (state.tab !== 'messages') return `<section class="pane">${head ? `<div class="head"><h2>${state.tab === 'phone' ? 'Phone' : 'Settings'}</h2></div>` : ''}<div class="empty">${state.tab === 'phone' ? 'Recent calls and the keypad' : 'Settings'} live here, the same in every layout.</div></section>`;
    return `<section class="pane list">${head ? '<div class="head"><h2>Messages</h2></div>' : ''}<div class="scroll">${CHATS.map((c) =>
      `<button type="button" class="thread" data-open="${c.id}" aria-current="${state.open === c.id}"><span class="avatar" style="background:${c.color}">${c.name[0]}</span><span><b>${esc(c.name)}</b><span class="preview">${esc(c.preview)}</span></span></button>`).join('')}</div></section>`;
  }
  function chat(back, extra = '') {
    const c = CHATS.find((item) => item.id === state.open);
    if (state.tab !== 'messages' || !c) return '';
    return `<section class="pane chat"><div class="head">${back ? '<button class="back" type="button" data-back aria-label="Back">‹</button>' : ''}${extra}<span class="avatar" style="background:${c.color};width:34px;height:34px">${c.name[0]}</span><h2>${esc(c.name)}</h2></div>
      <div class="scroll"><div class="messages">${c.lines.map(([who, text]) => `<div class="bubble ${who}">${esc(text)}</div>`).join('')}</div></div>
      <form class="composer" data-send><input id="draft" aria-label="Message" placeholder="Text message" autocomplete="off"><button class="send" type="submit">Send</button></form></section>`;
  }
  function details() {
    const c = CHATS.find((item) => item.id === state.open);
    if (state.tab !== 'messages' || !c) return '';
    return `<section class="pane details"><div class="head"><h2>Details</h2></div><div class="scroll"><span class="avatar" style="background:${c.color}">${c.name[0]}</span><b>${esc(c.name)}</b><p class="muted">Texts · SMS and RCS preview</p><p class="muted">Shared photos, search in chat, and chat settings sit here on very wide windows, and one tap away everywhere else.</p></div></section>`;
  }

  function render() {
    const width = win.clientWidth, height = win.clientHeight;
    const now = shape(width, height);
    // Keep what's typed, and where the cursor was, across the redraw.
    const typing = document.activeElement?.id === 'draft' ? document.activeElement.selectionStart : null;
    let columns = '', body = '';
    app.classList.toggle('compact-head', now === 'short-wide' || now === 'very-short');
    if (now === 'narrow') {
      const inChat = state.showingChat && state.tab === 'messages';
      body = (inChat ? chat(true) : list()) + (inChat ? '' : nav('bottom'));
      app.style.gridTemplateColumns = '1fr';
      app.style.gridTemplateRows = inChat ? '1fr' : '1fr auto';
    } else if (now === 'very-short') {
      const menu = `<button class="menu" type="button" data-menu aria-expanded="${state.menu}" aria-label="Menu">☰</button>`;
      body = (state.menu ? nav('rail') : '') + (width >= 600 ? list(false) : '') + (chat(false, menu) || `<section class="pane"><div class="head">${menu}</div>${list(false)}</section>`);
      columns = `${state.menu ? 'auto ' : ''}${width >= 600 ? 'minmax(200px,280px) ' : ''}1fr`;
    } else if (now === 'short-wide' || now === 'medium') {
      body = nav('rail') + list() + chat(false);
      columns = state.tab === 'messages' ? 'auto minmax(220px,300px) 1fr' : 'auto 1fr';
    } else if (now === 'wide') {
      body = nav('sidebar') + list() + chat(false);
      columns = state.tab === 'messages' ? '220px minmax(260px,340px) 1fr' : '220px 1fr';
    } else {
      body = nav('sidebar') + list() + chat(false) + details();
      columns = state.tab === 'messages' ? '240px minmax(300px,380px) minmax(0,1fr) 340px' : '240px 1fr';
    }
    if (now !== 'narrow') { app.style.gridTemplateColumns = columns; app.style.gridTemplateRows = '1fr'; }
    app.innerHTML = body;
    const input = document.getElementById('draft');
    if (input) {
      input.value = state.draft;
      if (typing !== null) { input.focus(); input.setSelectionRange(typing, typing); }
    }
    if (now !== state.current) {
      state.current = now;
      document.querySelectorAll('.size').forEach((card) => card.setAttribute('aria-current', String(card.dataset.size === now)));
    }
    readout();
  }

  function readout() {
    const width = win.clientWidth, height = win.clientHeight;
    const size = SIZES.find((item) => item.id === shape(width, height));
    document.getElementById('readout').innerHTML = `Window ${width} × ${height} · <b>${size.name}</b>: ${size.what}${state.platform === 'android' ? ' (on Android: size classes)' : ' (on the web: CSS container sizes)'}`;
  }

  document.getElementById('sizes').innerHTML = SIZES.map((s) => `<div class="size" data-size="${s.id}"><b>${s.name}</b>${s.rule}<br><span class="muted">${s.what}</span></div>`).join('');
  document.getElementById('presets').innerHTML = PRESETS.map(([name, w, h]) => `<button type="button" data-preset="${w}x${h}">${name}</button>`).join('');

  document.addEventListener('click', (event) => {
    const t = event.target;
    const preset = t.closest('[data-preset]');
    if (preset) {
      const [w, h] = preset.dataset.preset.split('x').map(Number);
      win.style.width = Math.min(w, win.parentElement.clientWidth - 2) + 'px';
      win.style.height = h + 'px';
      document.querySelectorAll('[data-preset]').forEach((b) => b.setAttribute('aria-pressed', String(b === preset)));
      check();
      setTimeout(check, 300);
      return;
    }
    const platform = t.closest('[data-platform]');
    if (platform) {
      state.platform = platform.dataset.platform;
      document.querySelectorAll('[data-platform]').forEach((b) => b.setAttribute('aria-pressed', String(b === platform)));
      render();
      return;
    }
    const tab = t.closest('[data-tab]');
    if (tab) { state.tab = tab.dataset.tab; state.menu = false; render(); return; }
    const open = t.closest('[data-open]');
    if (open) { state.open = open.dataset.open; state.showingChat = true; render(); return; }
    if (t.closest('[data-back]')) { state.showingChat = false; render(); return; }
    if (t.closest('[data-menu]')) { state.menu = !state.menu; render(); }
  });
  document.addEventListener('input', (event) => { if (event.target.id === 'draft') state.draft = event.target.value; });
  document.addEventListener('submit', (event) => {
    event.preventDefault();
    const c = CHATS.find((item) => item.id === state.open);
    if (c && state.draft.trim()) { c.lines.push(['me', state.draft.trim()]); c.preview = state.draft.trim(); state.draft = ''; render(); }
  });
  // Only a change of shape redraws, so scroll positions and the cursor stay put while the window is dragged.
  function check() { if (shape(win.clientWidth, win.clientHeight) !== state.current) render(); else readout(); }
  const watch = new ResizeObserver(check);
  // Also after a preset, a browser resize, or the end of a drag, in case the observer is held back (a background tab).
  window.addEventListener('resize', check);
  win.addEventListener('pointerup', check);
  win.addEventListener('transitionend', check);
  render();
  watch.observe(win);
}
