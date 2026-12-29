'use strict';
// A clickable mockup only. Fictional people and numbers.
{
  const phone = document.getElementById('phone');
  const state = {start: 'suggest', screen: 'inbox', merged: false, dismissed: false, picked: '', replyBy: 'matrix'};
  const CHATS = [
    {id: 'jordan-sms', name: 'Jordan Ellis', sub: 'Text · +1 954 555 0173', last: 'Running 5 min late', color: '#e8590c'},
    {id: 'jordan-mx', name: 'Jordan Ellis', sub: 'Matrix · @jordan:example.org', last: 'Sent a photo', color: '#e8590c'},
    {id: 'book', name: 'Book club', sub: 'Group text · 4 people', last: 'Chapter 9 was wild', color: '#2f9e44'},
    {id: 'dentist', name: 'Bright Smile Dental', sub: 'Text · 72975', last: 'Reminder: Tue 3:30 PM', color: '#1098ad'},
  ];
  const avatar = (c, size = 42) => `<span style="width:${size}px;height:${size}px;border-radius:50%;background:${c.color};color:#fff;display:grid;place-items:center;font-weight:700;flex:none">${c.name[0]}</span>`;
  const row = (c, extra = '') => `<div class="found" style="border:0;padding:10px 4px">${avatar(c)}<div class="grow"><h4>${c.name}</h4><p class="muted">${extra || c.last}</p></div></div>`;

  function inbox() {
    const list = state.merged ? CHATS.filter((c) => c.id !== 'jordan-mx') : CHATS;
    const suggestion = state.start === 'suggest' && !state.merged && !state.dismissed ? `
      <div class="card request" role="region" aria-label="Suggestion">
        <h4>These look like the same person</h4>
        <p class="muted">Two chats with Jordan Ellis from your contacts: a text chat and a Matrix chat.</p>
        <div class="row"><button class="btn" data-act="review">Review</button><button class="btn ghost" data-act="dismiss">Not the same</button></div>
      </div>` : '';
    return `<h3>Messages</h3>${suggestion}<div class="list">${list.map((c) => `<button type="button" data-open="${c.id}">${avatar(c)}<span><b>${c.name}</b><small>${state.merged && c.id === 'jordan-sms' ? 'Text and Matrix · ' + c.last : c.last}</small></span></button>`).join('')}</div>
      ${state.merged ? '<p class="muted" role="status">Merged. Jordan Ellis is one chat now. Undo from the chat’s details.</p>' : ''}`;
  }
  function chat() {
    const c = CHATS[0];
    return `<button class="btn ghost" data-act="back" style="align-self:flex-start">‹ Back</button>
      <div class="row">${avatar(c, 36)}<h3>${c.name}</h3></div>
      <div class="card" style="gap:6px"><p class="muted">Text · Running 5 min late</p><p class="muted">Matrix · Sent a photo</p></div>
      <div style="margin-top:auto;display:grid;gap:6px">
        <div class="row" role="group" aria-label="Reply by"><span class="muted">Reply by</span>
          <button class="btn ${state.replyBy === 'text' ? '' : 'ghost'}" data-reply="text">Text</button>
          <button class="btn ${state.replyBy === 'matrix' ? '' : 'ghost'}" data-reply="matrix">Matrix</button></div>
        <input class="type" style="font-size:16px;letter-spacing:0;text-transform:none;text-align:start" placeholder="${state.replyBy === 'matrix' ? 'Matrix message' : 'Text message'}" aria-label="Message">
      </div>`;
  }
  function details() {
    const c = CHATS[0];
    return `<button class="btn ghost" data-act="back" style="align-self:flex-start">‹ Back</button>
      <div style="display:grid;justify-items:center;gap:6px">${avatar(c, 72)}<h3>${c.name}</h3><p class="muted">${state.merged ? 'Text and Matrix' : c.sub}</p></div>
      <div class="card"><h4>Contact info</h4><p class="muted">+1 954 555 0173 · tap to copy</p>${state.merged ? '<p class="muted">@jordan:example.org · tap to copy</p>' : ''}</div>
      <div class="list">
        ${state.merged ? '<button type="button" data-act="unmerge">↔<span>Unmerge<small>Split back into a text chat and a Matrix chat</small></span></button>'
          : '<button type="button" data-act="pick">⇄<span>Merge with another chat…<small>For the same person on another number or app</small></span><span class="chev">›</span></button>'}
      </div>`;
  }
  function pick() {
    return `<button class="btn ghost" data-act="back" style="align-self:flex-start">‹ Back</button>
      <h3>Merge Jordan Ellis with…</h3><p class="muted">Pick the other chat for the same person.</p>
      <div class="list">${CHATS.slice(1).map((c) => `<button type="button" data-pick="${c.id}">${avatar(c)}<span><b>${c.name}</b><small>${c.sub}</small></span></button>`).join('')}</div>`;
  }
  function confirm() {
    const a = CHATS[0], b = CHATS.find((c) => c.id === (state.picked || 'jordan-mx'));
    return `<button class="btn ghost" data-act="back" style="align-self:flex-start">‹ Back</button>
      <h3>Merge into one chat?</h3>
      <p class="muted">Check these are the same person. Their messages show together, newest last. Nothing is deleted, and you can unmerge later.</p>
      <div class="card">${row(a, a.sub + ' · “' + a.last + '”')}${row(b, b.sub + ' · “' + b.last + '”')}</div>
      <p class="muted">Your replies go the way they last wrote to you. Reply by, above the message box, switches it.</p>
      <button class="btn wide" data-act="merge">Merge</button><button class="btn ghost wide" data-act="back">They’re not the same</button>`;
  }
  function draw() {
    phone.innerHTML = {inbox, details, pick, confirm, chat}[state.screen]();
  }
  document.addEventListener('click', (event) => {
    const t = event.target;
    const start = t.closest('[data-start]');
    if (start) {
      document.querySelectorAll('[data-start]').forEach((b) => b.setAttribute('aria-pressed', String(b === start)));
      Object.assign(state, {start: start.dataset.start, screen: 'inbox', merged: false, dismissed: false, picked: ''});
      return draw();
    }
    const pickId = t.closest('[data-pick]')?.dataset.pick;
    if (pickId) { state.picked = pickId; state.screen = 'confirm'; return draw(); }
    const open = t.closest('[data-open]')?.dataset.open;
    if (open) { if (open.startsWith('jordan')) state.screen = state.merged ? 'chat' : 'details'; return draw(); }
    const reply = t.closest('[data-reply]')?.dataset.reply;
    if (reply) { state.replyBy = reply; return draw(); }
    const act = t.closest('[data-act]')?.dataset.act;
    if (!act) return;
    if (act === 'review') state.screen = 'confirm';
    else if (act === 'dismiss') state.dismissed = true;
    else if (act === 'back') state.screen = state.screen === 'confirm' && state.start === 'manual' ? 'pick' : state.screen === 'pick' ? 'details' : 'inbox';
    else if (act === 'details') state.screen = 'details';
    else if (act === 'pick') state.screen = 'pick';
    else if (act === 'merge') { state.merged = true; state.screen = 'inbox'; }
    else if (act === 'unmerge') { state.merged = false; state.dismissed = true; state.screen = 'inbox'; }
    draw();
  });
  draw();
}
