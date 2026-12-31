'use strict';
// A clickable mockup only. Fictional people. Sounds are synthesized here (original), never copied.
{
  const state = {device: 'phone', open: null, sound: false};
  const stage = document.getElementById('stage');
  const esc = (t) => String(t).replace(/[&<>"']/g, (c) => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));
  const ICON = {
    filter: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M4 7h16M7 12h10M10 17h4"/></svg>',
    compose: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M11 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5M18.4 2.6a2 2 0 0 1 2.9 2.9L12 14.8 8 16l1.2-4z"/></svg>',
    video: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><rect x="3" y="6" width="13" height="12" rx="3"/><path d="M16 10l5-3v10l-5-3z"/></svg>',
    phone: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z"/></svg>',
    chats: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 3C6.5 3 2 6.8 2 11.4c0 2.6 1.4 4.9 3.6 6.4L5 21l3.6-1.9c1.1.3 2.2.5 3.4.5 5.5 0 10-3.8 10-8.4S17.5 3 12 3z"/></svg>',
    up: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><path d="M12 19V5M6 11l6-6 6 6"/></svg>',
  };
  const PEOPLE = {
    maya: {name: 'Maya Chen', color: 'linear-gradient(180deg,#ff9f6b,#e8590c)', route: 'rcs', tag: 'RCS', when: '3:43 PM', unread: true, pinned: true,
      lines: [['stamp', 'Today 3:30 PM'], ['in', 'Are we still on for coffee at ten?'], ['in', 'Here’s the place', 'card'], ['out', 'Yes! See you there 😊'],
        ['note', 'Disappearing messages are on. New messages disappear after 1 day.'], ['in', 'Bring the good beans this time ☕', null, '👍']]},
    weekend: {name: 'Weekend Plans', color: 'linear-gradient(180deg,#5fd18b,#1f9e55)', route: 'sms', tag: 'Group · MMS', when: '3:12 PM', pinned: true, lines: [['in', 'Hike Saturday?'], ['out', 'yes']]},
    jordan: {name: 'Jordan Ellis', color: 'linear-gradient(180deg,#8fb6ff,#3d6fe0)', route: 'rcs', tag: 'Text and Matrix', when: '2:58 PM', pinned: true, lines: [['in', 'Running 5 min late']]},
    astro: {name: '#astronomy', color: 'linear-gradient(180deg,#b3a3ff,#6e55e8)', route: 'rcs', tag: 'IRC', when: '1:28 PM', unread: true, lines: [['in', 'Clear skies forecast through Sunday!']]},
    dentist: {name: 'Bright Smile Dental', color: 'linear-gradient(180deg,#6fd3e0,#1098ad)', route: 'sms', tag: 'Text · 72975', when: 'Yesterday', lines: [['in', 'Reminder: Tue 3:30 PM. Reply C to confirm.']]},
    seed: {name: 'Seed Swap', color: 'linear-gradient(180deg,#a8e07f,#4c9a2a)', route: 'rcs', tag: 'Matrix', when: 'Tuesday', lines: [['in', 'I have extra sunflower seeds 🌻']]},
  };
  const initials = (n) => n.replace(/[^A-Za-z ]/g, '').split(' ').filter(Boolean).slice(0, 2).map((w) => w[0]).join('') || '#';
  const avatar = (p, cls = '') => `<span class="avatar ${cls}" style="background:${p.color}">${esc(initials(p.name))}</span>`;
  const last = (p) => [...p.lines].reverse().find((l) => l[0] === 'in' || l[0] === 'out')?.[1] || '';

  // Sounds: a soft rising swoosh to send, a gentle two-note chime to receive (Web Audio, made here).
  let audio;
  function sound(kind) {
    if (!state.sound) return;
    audio ||= new (window.AudioContext || window.webkitAudioContext)();
    const t = audio.currentTime, out = audio.createGain();
    out.connect(audio.destination);
    if (kind === 'send') {
      const noise = audio.createBuffer(1, audio.sampleRate * .22, audio.sampleRate);
      const data = noise.getChannelData(0);
      for (let i = 0; i < data.length; i++) data[i] = (Math.random() * 2 - 1) * (1 - i / data.length);
      const src = audio.createBufferSource(); src.buffer = noise;
      const band = audio.createBiquadFilter(); band.type = 'bandpass'; band.Q.value = 2.2;
      band.frequency.setValueAtTime(700, t); band.frequency.exponentialRampToValueAtTime(3800, t + .18);
      out.gain.setValueAtTime(.0001, t); out.gain.exponentialRampToValueAtTime(.35, t + .03); out.gain.exponentialRampToValueAtTime(.0001, t + .22);
      src.connect(band).connect(out); src.start(t);
      const pop = audio.createOscillator(), popGain = audio.createGain();
      pop.type = 'sine'; pop.frequency.setValueAtTime(1500, t + .17); pop.frequency.exponentialRampToValueAtTime(2300, t + .22);
      popGain.gain.setValueAtTime(.0001, t + .17); popGain.gain.exponentialRampToValueAtTime(.12, t + .18); popGain.gain.exponentialRampToValueAtTime(.0001, t + .26);
      pop.connect(popGain).connect(audio.destination); pop.start(t + .17); pop.stop(t + .3);
    } else {
      for (const [freq, at] of [[1318.5, 0], [1760, .11]]) {
        const osc = audio.createOscillator(), g = audio.createGain();
        osc.type = 'sine'; osc.frequency.value = freq;
        g.gain.setValueAtTime(.0001, t + at); g.gain.exponentialRampToValueAtTime(.18, t + at + .01); g.gain.exponentialRampToValueAtTime(.0001, t + at + .5);
        osc.connect(g).connect(out); osc.start(t + at); osc.stop(t + at + .55);
      }
      out.gain.value = 1;
    }
  }

  function inboxHtml() {
    const ids = Object.keys(PEOPLE);
    const pins = ids.filter((id) => PEOPLE[id].pinned);
    const rest = ids.filter((id) => !PEOPLE[id].pinned);
    return `<div class="inbox">
      <div class="bar"><button aria-label="Filters">${ICON.filter}</button><button aria-label="New chat">${ICON.compose}</button></div>
      <div class="title">Messages</div>
      <div class="search">⌕ <span>Search</span></div>
      <div class="scroll">
        <div class="pins">${pins.map((id) => `<button class="pin" data-open="${id}">${avatar(PEOPLE[id])}<span>${esc(PEOPLE[id].name.split(' ')[0])}</span></button>`).join('')}</div>
        ${rest.map((id) => {
          const p = PEOPLE[id];
          return `<button class="row" data-open="${id}" aria-current="${state.open === id}"><span class="dot" style="visibility:${p.unread ? 'visible' : 'hidden'}"></span>${avatar(p)}
            <span class="text"><span class="name">${esc(p.name)}</span><span class="when">${p.when} ›</span><span class="preview"><span class="tag">${esc(p.tag)}</span> · ${esc(last(p))}</span></span></button>`;
        }).join('')}
      </div>
      ${state.device === 'phone' ? `<div class="tabs"><button>${ICON.phone}<span>Calls</span></button><button aria-current="true">${ICON.chats}<span>Messages</span></button></div>` : ''}
    </div>`;
  }

  function bubbles(p) {
    const html = [];
    const lines = p.lines;
    lines.forEach((l, i) => {
      const [kind, text, extra, react] = l;
      if (kind === 'stamp') { html.push(`<div class="stamp"><b>${esc(text.split(' ')[0])}</b> ${esc(text.split(' ').slice(1).join(' '))}</div>`); return; }
      if (kind === 'note') { html.push(`<div class="note">${esc(text)}</div>`); return; }
      const next = lines[i + 1], prev = lines[i - 1];
      const tail = !next || next[0] !== kind;
      const gap = prev && prev[0] !== kind && (prev[0] === 'in' || prev[0] === 'out');
      const cls = `b ${kind} ${kind === 'out' ? p.route : ''} ${tail ? 'tail' : ''} ${gap ? 'gap' : ''} ${l.fresh ? 'new' : ''} ${extra === 'card' ? 'card' : ''}`;
      const body = extra === 'card' ? `<div class="pic">☕</div><div class="meta">Harbor Street Café<small>cafe.example.org</small></div>` : esc(text);
      html.push(`<div class="${cls}" data-line="${i}">${body}${react ? `<span class="react ${l.freshReact ? 'new' : ''}">${react}</span>` : ''}</div>`);
    });
    const lastOut = [...lines].map((l, i) => [l, i]).reverse().find(([l]) => l[0] === 'out');
    if (lastOut && lastOut[1] === lines.length - 1) html.push(`<div class="status">${p.read ? 'Read 3:44 PM' : 'Delivered'}</div>`);
    if (p.typing) html.push('<div class="typing" aria-label="Typing"><i></i><i></i><i></i></div>');
    return html.join('');
  }

  function chatHtml() {
    const p = PEOPLE[state.open || 'maya'];
    const placeholder = p.route === 'sms' ? 'Text Message · SMS' : 'Text Message · RCS';
    return `<div class="chat ${(state.open && !state.sliding) || state.device === 'web' ? 'open' : ''}">
      <div class="chathead">${state.device === 'phone' ? '<button class="back" data-back>‹ <span>2</span></button>' : '<span></span>'}
        <button class="who">${avatar(p)}<span>${esc(p.name)} ›</span><small>${esc(p.tag)}</small></button>
        <span class="icons">${ICON.video}${ICON.phone}</span></div>
      <div class="messages" id="messages">${bubbles(p)}</div>
      <form class="compose" data-compose><button type="button" class="plus" aria-label="More: photos, voice, effects, games">+</button>
        <label class="field"><input id="typed" autocomplete="off" placeholder="${placeholder}" aria-label="Message"><button class="send" id="sendbtn" disabled aria-label="Send">${ICON.up}</button></label></form>
    </div>`;
  }

  function draw() {
    const typed = document.getElementById('typed')?.value || '';
    if (state.device === 'phone') stage.innerHTML = `<div class="phone"><div class="screen">${inboxHtml()}${chatHtml()}</div></div>`;
    else stage.innerHTML = `<div class="window"><aside class="sidebar"><div class="lights"><span></span><span></span><span></span></div>${inboxHtml()}</aside><section class="chatpane">${chatHtml()}</section></div>`;
    const field = document.getElementById('typed');
    if (field) { field.value = typed; document.getElementById('sendbtn').disabled = !typed.trim(); }
    const list = document.getElementById('messages');
    if (list) list.scrollTop = list.scrollHeight;
  }

  function send(text) {
    const p = PEOPLE[state.open || 'maya'];
    p.lines.forEach((l) => { delete l.fresh; delete l.freshReact; });
    const line = ['out', text]; line.fresh = true;
    p.lines.push(line); p.read = false; p.typing = false;
    document.getElementById('typed').value = '';
    draw(); sound('send');
    setTimeout(() => { p.read = true; p.typing = true; draw(); }, 900);
    setTimeout(() => {
      p.typing = false;
      const reply = ['in', ['Sounds good!', 'Perfect 👌', 'On my way', 'Ha, love it'][p.lines.length % 4]]; reply.fresh = true;
      p.lines.push(reply); draw(); sound('receive');
    }, 2600);
  }

  function tapbacks(index) {
    const p = PEOPLE[state.open || 'maya'];
    const host = stage.querySelector('.screen, .chatpane');
    const veil = document.createElement('div');
    veil.className = 'veil';
    veil.innerHTML = `<div class="tapbar">${['❤️', '👍', '👎', '😂', '‼️', '❓', '＋'].map((e) => `<button data-tap="${e}">${e}</button>`).join('')}</div>
      <div class="b ${p.lines[index][0]} ${p.lines[index][0] === 'out' ? p.route : ''} tail" style="max-width:80%">${esc(p.lines[index][1] || 'Harbor Street Café')}</div>
      <div class="menu"><button data-menu>Reply</button><button data-menu>Copy</button><button data-menu>Translate</button><button data-menu>More…</button></div>`;
    host.append(veil);
    requestAnimationFrame(() => veil.classList.add('on'));
    veil.addEventListener('click', (event) => {
      const tap = event.target.closest('[data-tap]')?.dataset.tap;
      if (tap && tap !== '＋') { p.lines.forEach((l) => { delete l.fresh; delete l.freshReact; }); p.lines[index][3] = tap; p.lines[index].freshReact = true; }
      veil.remove(); draw();
    });
  }

  let press;
  stage.addEventListener('pointerdown', (event) => {
    const b = event.target.closest('.b[data-line]');
    if (!b) return;
    press = setTimeout(() => { press = null; tapbacks(Number(b.dataset.line)); }, 420);
  });
  stage.addEventListener('pointerup', () => clearTimeout(press));
  stage.addEventListener('contextmenu', (event) => { const b = event.target.closest('.b[data-line]'); if (b) { event.preventDefault(); tapbacks(Number(b.dataset.line)); } });
  stage.addEventListener('input', (event) => { if (event.target.id === 'typed') document.getElementById('sendbtn').disabled = !event.target.value.trim(); });
  stage.addEventListener('submit', (event) => { event.preventDefault(); const text = document.getElementById('typed').value.trim(); if (text) send(text); });
  document.addEventListener('click', (event) => {
    const t = event.target;
    const dev = t.closest('[data-device]');
    if (dev) { state.device = dev.dataset.device; document.querySelectorAll('[data-device]').forEach((b) => b.setAttribute('aria-pressed', String(b === dev))); if (state.device === 'web' && !state.open) state.open = 'maya'; draw(); return; }
    const mode = t.closest('[data-mode]');
    if (mode) { document.documentElement.dataset.mode = mode.dataset.mode; document.querySelectorAll('[data-mode]').forEach((b) => b.setAttribute('aria-pressed', String(b === mode))); return; }
    const snd = t.closest('[data-sound]');
    if (snd) { state.sound = !state.sound; snd.setAttribute('aria-pressed', String(state.sound)); snd.textContent = state.sound ? 'Sounds on' : 'Sounds off'; if (state.sound) sound('receive'); return; }
    const open = t.closest('[data-open]');
    if (open) { state.open = open.dataset.open; PEOPLE[state.open].unread = false; state.sliding = state.device === 'phone'; draw();
      if (state.sliding) requestAnimationFrame(() => requestAnimationFrame(() => { state.sliding = false; stage.querySelector('.chat')?.classList.add('open'); }));
      return; }
    if (t.closest('[data-back]')) { stage.querySelector('.chat')?.classList.remove('open'); setTimeout(() => { state.open = null; draw(); }, 360); }
  });
  draw();
}
