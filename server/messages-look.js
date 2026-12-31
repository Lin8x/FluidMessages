'use strict';
// The Messages look (messages-look.css): pinned chats as circles above the list, Delivered under your last message,
// and only new bubbles animating in (a chat you just opened draws still). Nothing here changes what the app does.

/** Pinned chats as circles above the list (app.js showThreads calls it). Pinned rows move up into the circles. */
function showPinnedCircles() {
  const list = get('threads');
  let grid = document.getElementById('ml-pins');
  const folders = typeof chatFolders === 'function' ? chatFolders() : {};
  const pinned = new Set(folders.pinned || []);
  const searching = !!get('search')?.value.trim();
  const rows = searching ? [] : [...list.querySelectorAll('.thread[data-key]')].filter((row) => pinned.has(threadAddress(row.dataset.key)));
  if (!rows.length) { grid?.remove(); return; }
  if (!grid) {
    grid = element('div', '', 'ml-pins');
    grid.id = 'ml-pins';
    grid.setAttribute('role', 'list');
    grid.setAttribute('aria-label', 'Pinned');
  }
  list.prepend(grid);
  grid.replaceChildren(...rows.slice(0, 9).map((row) => {
    const key = row.dataset.key;
    const pin = element('button', '', 'ml-pin');
    pin.type = 'button';
    pin.setAttribute('role', 'listitem');
    pin.setAttribute('aria-current', String(key === active));
    const name = threadTitle(key);
    pin.setAttribute('aria-label', name + (row.dataset.unread === 'true' ? ', unread' : ''));
    const face = row.querySelector('.avatar')?.cloneNode(true) || element('span', name.slice(0, 1), 'avatar');
    face.removeAttribute('aria-hidden');
    pin.append(face, element('span', name.split(' ')[0]));
    pin.addEventListener('click', () => row.click());
    row.hidden = true;
    return pin;
  }));
}

// New bubbles: the first draw of a chat marks what's there as seen; later draws animate only messages not seen yet.
const mlSeen = new Map();
function markNewBubbles() {
  const conversation = get('conversation');
  if (!conversation || !active) return;
  const seen = mlSeen.get(active);
  const rows = [...conversation.querySelectorAll(':scope > .message[data-id]')];
  if (!seen) { mlSeen.set(active, new Set(rows.map((row) => row.dataset.id))); return; }
  for (const row of rows) {
    if (seen.has(row.dataset.id)) continue;
    seen.add(row.dataset.id);
    row.classList.add('ml-new');
  }
}

/** "Delivered" under your last message when it's the newest in the chat and it went out. */
function showDelivered() {
  const conversation = get('conversation');
  if (!conversation) return;
  conversation.querySelector(':scope > .ml-status')?.remove();
  const rows = conversation.querySelectorAll(':scope > .message');
  const last = rows[rows.length - 1];
  if (!last || !last.classList.contains('out') || last.querySelector('.failed, .error')) return;
  // Only once it went out: not a sample, a scheduled text, one still sending, or one that failed.
  if (/not sent|couldn|waiting|scheduled|sending|failed|queued|sends when/i.test(last.textContent)) return;
  const status = element('p', 'Delivered', 'ml-status');
  status.setAttribute('aria-hidden', 'true');
  last.after(status);
}

(() => {
  const conversation = get('conversation');
  if (!conversation) return;
  // Its own Delivered line coming and going doesn't count as a change.
  const ours = (node) => node.nodeType === 1 && node.classList.contains('ml-status');
  new MutationObserver((records) => {
    if (records.every((record) => [...record.addedNodes, ...record.removedNodes].every(ours))) return;
    markNewBubbles();
    showDelivered();
  }).observe(conversation, {childList: true});
})();
