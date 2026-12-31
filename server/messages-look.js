'use strict';
// The Messages look (messages-look.css), the parts that need the page: the toolbar at the top of the sidebar, pinned
// chats as circles, the large title that shrinks as you scroll, chats sliding in and out on phones, timestamps,
// tapback badges, quoted replies, Delivered, new bubbles animating in, swipe left for times, and the press-and-hold
// menu over a blurred chat. Every action still comes from app.js and chats.js; nothing here changes what they do.

const mlRoot = document.documentElement;
const mlNarrow = () => mlRoot.dataset.shape === 'narrow';
const mlMoving = () => mlRoot.dataset.motion !== 'off' && !matchMedia('(prefers-reduced-motion: reduce)').matches;

/** A small line icon (24×24, drawn here) for menus. */
function mlIcon(d) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  path.setAttribute('d', d);
  for (const [name, value] of [['fill', 'none'], ['stroke', 'currentColor'], ['stroke-width', '1.8'], ['stroke-linecap', 'round'], ['stroke-linejoin', 'round']]) path.setAttribute(name, value);
  svg.append(path);
  const holder = element('span', '', 'ml-icon');
  holder.setAttribute('aria-hidden', 'true');
  holder.append(svg);
  return holder;
}

// The sidebar's toolbar: the sync line joins Calls, Messages, and Settings (it hides on phones, as it did before).
(() => {
  const rail = document.querySelector('.rail');
  const status = get('status');
  if (!rail) return;
  for (const button of rail.querySelectorAll('button[data-section]')) button.title = button.textContent.trim();
  if (status) rail.append(status);
})();

// New chat sits at the upper trailing edge beside Filters while search is at the top; with search at the bottom it
// stays at the end of the search bar (Themes and appearance → Search position).
function mlPlaceCompose() {
  const button = get('new'), head = document.querySelector('.sidebar-head'), dock = document.querySelector('.search-dock');
  if (!button || !head || !dock) return;
  const place = mlRoot.dataset.search === 'bottom' ? dock : head;
  if (button.parentElement !== place) place.append(button);
}
mlPlaceCompose();
new MutationObserver(mlPlaceCompose).observe(mlRoot, {attributes: true, attributeFilter: ['data-search']});

// The large title shrinks into the bar once the list scrolls (phones).
(() => {
  const list = get('threads'), sidebar = document.querySelector('.sidebar'), head = document.querySelector('.sidebar-head'), title = get('inbox-title');
  if (!list || !sidebar || !head || !title) return;
  const name = () => { head.dataset.title = title.textContent; };
  new MutationObserver(name).observe(title, {childList: true, characterData: true, subtree: true});
  name();
  list.addEventListener('scroll', () => {
    const top = list.scrollTop;
    if (top > 28) sidebar.classList.add('ml-scrolled'); else if (top < 8) sidebar.classList.remove('ml-scrolled');
  }, {passive: true});
})();

// Phones: a chat slides in from the right over the list, and slides back out, whichever way you leave it.
(() => {
  const workspace = get('workspace');
  if (!workspace) return;
  let open = workspace.dataset.thread === 'true', timer = 0;
  new MutationObserver(() => {
    const now = workspace.dataset.thread === 'true';
    if (now === open) return;
    open = now;
    workspace.classList.remove('ml-entering', 'ml-leaving');
    clearTimeout(timer);
    if (!mlNarrow() || !mlMoving() || document.body.dataset.section !== 'messages' || workspace.dataset.details === 'true') return;
    workspace.classList.add(now ? 'ml-entering' : 'ml-leaving');
    timer = setTimeout(() => workspace.classList.remove('ml-entering', 'ml-leaving'), now ? 400 : 340);
  }).observe(workspace, {attributes: true, attributeFilter: ['data-thread']});
})();

// Back shows how many chats are unread, like "‹ 3".
(() => {
  const back = get('back'), rail = document.querySelector('.rail');
  if (!back || !rail) return;
  const count = element('span', '', 'ml-back-count');
  count.setAttribute('aria-hidden', 'true');
  back.append(count);
  const update = () => {
    const badge = rail.querySelector('button[data-section="messages"] .tab-badge');
    const text = badge ? badge.textContent : '';
    if (count.textContent !== text) count.textContent = text;
  };
  new MutationObserver(update).observe(rail, {childList: true, subtree: true, characterData: true});
  update();
})();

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
    const unread = row.dataset.unread === 'true';
    if (unread) pin.classList.add('unread');
    pin.setAttribute('aria-label', name + (unread ? ', unread' : ''));
    const face = row.querySelector('.avatar')?.cloneNode(true) || element('span', name.slice(0, 1), 'avatar');
    face.removeAttribute('aria-hidden');
    pin.append(face, element('span', name.split(' ')[0]));
    pin.addEventListener('click', () => row.click());
    // Right-click or touch and hold opens the chat's choices (pin, archive, mute, and the rest), as on its row.
    const choices = (event) => {
      row.dispatchEvent(new MouseEvent('contextmenu', {bubbles: true, cancelable: true, clientX: event.clientX, clientY: event.clientY}));
      list.querySelector('.thread-actions')?.scrollIntoView?.({block: 'nearest'});
    };
    pin.addEventListener('contextmenu', (event) => { event.preventDefault(); choices(event); });
    let timer = 0;
    pin.addEventListener('pointerdown', (event) => {
      if (event.pointerType !== 'touch') return;
      timer = setTimeout(() => { timer = -1; navigator.vibrate?.(8); choices(event); }, 550);
    });
    for (const name of ['pointerup', 'pointerleave', 'pointercancel']) pin.addEventListener(name, () => { if (timer > 0) clearTimeout(timer); });
    pin.addEventListener('click', (event) => { if (timer === -1) { event.stopImmediatePropagation(); timer = 0; } }, true);
    row.hidden = true;
    return pin;
  }));
}

/** Rows read like Messages: the name with the time (and any muted or connection mark beside it) on the first line,
 * then two lines of gray preview that start with the service of the newest message ("RCS · I'll bring…"). The tags
 * line stays in the page, hidden, so nothing that adds to it breaks (app.js showThreads calls this). */
function mlTidyRows() {
  for (const row of get('threads')?.querySelectorAll('.thread[data-key]') || []) {
    const copy = row.querySelector('.thread-copy'), tags = copy?.querySelector(':scope > .tags'), preview = copy?.querySelector(':scope > small');
    if (!copy || row.dataset.mlRow) continue;
    row.dataset.mlRow = 'done';
    const time = row.querySelector('time');
    const marks = [...copy.querySelectorAll('.connection-mark, .mute-mark')];
    if (marks.length && time) {
      const holder = element('span', '', 'ml-row-marks');
      holder.append(...marks);
      time.prepend(holder);
    }
    if (!tags || !preview) continue;
    const newest = (threads.get(row.dataset.key) || []).at(-1);
    const all = [...tags.querySelectorAll('.tag')];
    const tag = all.find((one) => newest && one.classList.contains('p-' + (newest.protocol || 'sms'))) || all[0];
    const words = [tag?.textContent, tags.querySelector('.account-hint')?.textContent].filter(Boolean).join(' · ');
    if (words) preview.prepend(element('span', words, 'ml-service' + (tag?.classList.contains('automated') ? ' automated' : '')), ' · ');
    tags.classList.add('ml-folded');
  }
}

// Chats | Communities moves under search as a small switch, and the sample inbox notice into a slim line at the foot
// of the list (their own code still draws and runs them).
(() => {
  const sidebar = document.querySelector('.sidebar');
  if (!sidebar) return;
  const dock = sidebar.querySelector('.search-dock'), view = get('inbox-view');
  if (dock && view) dock.after(view);
  new MutationObserver(() => {
    const banner = get('sample-banner');
    if (banner && !banner.classList.contains('ml-foot')) {
      banner.classList.add('ml-foot');
      sidebar.append(banner);
    }
  }).observe(sidebar, {childList: true});
})();

// ---- The chat ----

/** The message a drawn row stands for. */
function mlMessages() {
  const map = new Map();
  for (const message of (typeof threads !== 'undefined' && threads.get(active)) || []) if (message.id) map.set(String(message.id), message);
  return map;
}

// New bubbles: the first draw of a chat marks what's there as seen; later draws animate only messages not seen yet.
const mlSeen = new Map();
const mlReactionsSeen = new Map();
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

/** Timestamps ("Today 3:30 PM" with the day bold, and the time wherever an hour went by), tapback badges on the
 * bubble's corner, quoted replies above the bubble, and each message's time for swiping left. */
function mlDecorate() {
  const conversation = get('conversation');
  if (!conversation || !active) return;
  const messages = mlMessages();
  const when = (row) => { const message = row?.dataset.id && messages.get(row.dataset.id); return message ? timeOf(message) : 0; };
  const firstChat = !mlReactionsSeen.has(active);
  const reactions = mlReactionsSeen.get(active) || new Map();
  mlReactionsSeen.set(active, reactions);
  let previous = null;
  for (const node of [...conversation.children]) {
    if (node.classList.contains('day') && !node.dataset.ml) {
      node.dataset.ml = 'day';
      let next = node.nextElementSibling;
      while (next && !next.matches('.message[data-id]') && !next.classList.contains('day')) next = next.nextElementSibling;
      const time = next?.matches('.message[data-id]') ? when(next) : 0;
      if (time) {
        const words = node.textContent;
        node.replaceChildren(element('b', words), document.createTextNode(' ' + clock(time)));
      }
    }
    if (!node.matches('.message[data-id]')) {
      if (node.classList.contains('day')) previous = null;
      continue;
    }
    const time = when(node);
    if (!node.dataset.ml) {
      node.dataset.ml = 'done';
      // An hour or more since the last message: its time, centered, and the run of bubbles starts over.
      const before = previous ? when(previous) : 0;
      if (before && time && time - before >= 3600000 && !node.previousElementSibling?.classList.contains('day')) {
        const stamp = element('p', clock(time), 'day ml-gap');
        stamp.dataset.ml = 'gap';
        node.before(stamp);
        previous.classList.remove('joins-next');
        node.classList.remove('joins-prev');
      }
      if (time) {
        const stampEl = element('span', clock(time), 'ml-time');
        stampEl.setAttribute('aria-hidden', 'true');
        node.append(stampEl);
      }
      // The reactions move onto the bubble's top corner; a new one pops.
      const chips = node.querySelector(':scope > .reaction');
      const wrap = node.querySelector('.bubble-wrap');
      if (chips && wrap) {
        chips.classList.add('ml-tapback');
        // Yours is drawn in the accent color, theirs in gray, as on the phone.
        if (messages.get(node.dataset.id)?.reactions?.has?.('me')) chips.classList.add('ml-mine');
        wrap.append(chips);
        const before = reactions.get(node.dataset.id);
        if (!firstChat && before !== chips.textContent) chips.classList.add('ml-pop');
        reactions.set(node.dataset.id, chips.textContent);
      } else reactions.delete(node.dataset.id);
      // "Replying to …" moves out of the bubble into a small faded bubble above it, joined by a line.
      const bubble = node.querySelector('.bubble');
      const quote = bubble?.firstElementChild;
      if (quote?.classList.contains('quote') && quote.querySelector('strong')?.textContent === 'Replying to') {
        const words = quote.querySelector('span')?.textContent || '';
        const replied = element('div', '', 'ml-reply');
        // Drawn with its formatting (spoilers stay hidden), and in their gray when the person you answered wrote it.
        replied.append(element('span', 'Replying to ', 'visually-hidden'), typeof formattedText === 'function' ? formattedText(words) : document.createTextNode(words));
        const original = typeof quoteOf === 'function' ? [...messages.values()].find((one) => one.type === 1 && quoteOf(one) === words) : null;
        if (original) replied.classList.add('ml-reply-them');
        const joint = element('span', '', 'ml-reply-line');
        joint.setAttribute('aria-hidden', 'true');
        const line = node.querySelector('.bubble-line');
        line.before(replied);
        line.style.position = 'relative';
        line.prepend(joint);
        quote.remove();
        node.classList.add('ml-has-reply');
      }
      // A photo or video with words: the picture fills its own rounded shape and the words follow in a bubble of
      // their own under it, as on the phone.
      const media = bubble?.querySelector(':scope > .media:is(:has(> .picture), :has(> video))');
      if (media && !bubble.querySelector(':scope > :is(.link-preview, .event-card, .quote)')) {
        const rest = [...bubble.childNodes].filter((child) => child !== media);
        if (rest.some((child) => child.textContent.trim())) {
          const caption = element('div', '', 'bubble ml-caption');
          caption.append(...rest);
          bubble.after(caption);
          node.classList.add('ml-split');
        }
      }
    }
    previous = node;
  }
  mlGroupFaces(conversation, messages);
}

/** In a group, a small photo of who wrote beside the last bubble of each of their runs, as on the phone. */
function mlGroupFaces(conversation, messages) {
  const group = typeof threadIsGroup === 'function' && active && threadIsGroup(active);
  conversation.classList.toggle('ml-group', !!group);
  if (!group) return;
  for (const row of conversation.querySelectorAll(':scope > .message[data-id]:not(.out)')) {
    const last = !row.classList.contains('joins-next');
    const face = row.querySelector(':scope > .bubble-line > .ml-face');
    if (!last) { face?.remove(); continue; }
    if (face) continue;
    const name = messages.get(row.dataset.id)?.author || row.querySelector('.author')?.textContent || '';
    if (!name) continue;
    const photo = setAvatar(element('span', '', 'avatar ml-face'), name);
    if (typeof paintAvatar === 'function') paintAvatar(photo, name);
    photo.setAttribute('aria-hidden', 'true');
    row.querySelector('.bubble-line')?.prepend(photo);
  }
}

/** "Delivered" under your last message when it's the newest in the chat and it went out (not a sample that wasn't
 * sent, a scheduled text, one still sending or waiting for the phone, or one that failed). */
function showDelivered() {
  const conversation = get('conversation');
  if (!conversation) return;
  const old = conversation.querySelector(':scope > .ml-status');
  const rows = conversation.querySelectorAll(':scope > .message');
  const last = rows[rows.length - 1];
  const message = last?.dataset.id ? mlMessages().get(last.dataset.id) : null;
  const sent = !!last && last.classList.contains('out') && !last.classList.contains('failed') && !last.querySelector('.failed-notice')
    && (!message || (message.type === 2 && !message.job))
    && !/not sent|couldn|waiting|scheduled|sending|failed|queued|sends when/i.test(last.querySelector('.message-meta')?.textContent || '');
  if (!sent) { old?.remove(); return; }
  if (old && old.previousElementSibling === last) return;
  old?.remove();
  const status = element('p', 'Delivered', 'ml-status');
  status.setAttribute('aria-hidden', 'true');
  if (last.classList.contains('ml-new')) status.classList.add('ml-new');
  last.after(status);
}

/** The send arrow takes the chat's color (texts, RCS, or the internet service), like your bubbles in it. */
const ML_SEND_COLORS = new Set(['rcs', 'matrix', 'xmpp', 'email', 'irc', 'nearby', 'telegram']);
function mlSendColor() {
  const form = get('schedule');
  if (!form) return;
  const protocol = active && typeof threadProtocol === 'function' ? threadProtocol(active) : 'sms';
  const automated = active && typeof automatedThread === 'function' && automatedThread(active);
  form.style.setProperty('--ml-send', 'var(--' + (automated ? 'automated' : ML_SEND_COLORS.has(protocol) ? protocol : 'sms') + ')');
}

(() => {
  const conversation = get('conversation');
  if (!conversation) return;
  // Its own lines coming and going don't count as a change.
  const ours = (node) => node.nodeType === 1 && (node.classList.contains('ml-status') || node.classList.contains('ml-gap'));
  new MutationObserver((records) => {
    if (records.every((record) => [...record.addedNodes, ...record.removedNodes].every(ours))) return;
    markNewBubbles();
    mlDecorate();
    showDelivered();
    // What moved or was added keeps you at the newest message if that's where you were (app.js).
    if (typeof keepAtEnd === 'function') keepAtEnd();
  }).observe(conversation, {childList: true});
  const recipient = get('recipient');
  if (recipient) new MutationObserver(mlSendColor).observe(recipient, {childList: true, characterData: true, subtree: true});
  mlSendColor();
})();

// Swipe left on a touch screen (or scroll sideways on a trackpad) to slide the chat over and see every message's time.
(() => {
  const box = get('conversation');
  if (!box) return;
  const MAX = 64;
  const begin = () => {
    const right = box.getBoundingClientRect().right;
    for (const time of box.querySelectorAll(':scope > .message > .ml-time')) time.style.left = Math.round(right - time.parentElement.getBoundingClientRect().left + 6) + 'px';
    box.classList.add('ml-revealing');
  };
  const show = (shift) => box.style.setProperty('--ml-reveal', Math.max(0, Math.min(MAX, shift)) + 'px');
  const end = () => { box.classList.remove('ml-revealing'); box.style.removeProperty('--ml-reveal'); };
  let id = null, startX = 0, startY = 0, on = false;
  box.addEventListener('pointerdown', (event) => {
    if (event.pointerType !== 'touch' || document.querySelector('.ml-veil')) return;
    id = event.pointerId; startX = event.clientX; startY = event.clientY; on = false;
  });
  box.addEventListener('pointermove', (event) => {
    if (event.pointerId !== id) return;
    const dx = event.clientX - startX, dy = event.clientY - startY;
    if (!on) {
      if (Math.abs(dy) > 12 && Math.abs(dy) > Math.abs(dx)) { id = null; return; }
      if (dx > -14 || -dx < Math.abs(dy) * 1.6) return;
      on = true;
      begin();
    }
    show(-dx - 14);
  });
  for (const name of ['pointerup', 'pointercancel']) box.addEventListener(name, (event) => { if (event.pointerId !== id) return; id = null; if (on) end(); on = false; });
  let sideways = 0, idle = 0;
  box.addEventListener('wheel', (event) => {
    if (Math.abs(event.deltaX) <= Math.abs(event.deltaY) * 1.2 || document.querySelector('.ml-veil')) return;
    if (!box.classList.contains('ml-revealing')) begin();
    sideways = Math.max(0, Math.min(MAX, sideways + event.deltaX));
    show(sideways);
    clearTimeout(idle);
    idle = setTimeout(() => { sideways = 0; end(); }, 450);
  }, {passive: true});
})();

// ---- Press and hold (or right-click, or ⋯): the chat dims and blurs, the bubble lifts, the tapback bar sits above
// it and every action of the message's menu (app.js messageActions) sits below it. ----

const ML_MENU_ICONS = [
  [/^Reply/, 'M9 14L4 9l5-5M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5V19'],
  [/^Forward/, 'M15 14l5-5-5-5M20 9H9.5A5.5 5.5 0 0 0 4 14.5V19'],
  [/^Copy/, 'M9 9h10v11H9zM5 15V4h10'],
  [/^(Edit|Edit and resend)/, 'M4 20h4L19 9l-4-4L4 16zM13.5 6.5l4 4'],
  [/^(Delete|Remove)/, 'M5 7h14M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3'],
  [/^Download/, 'M12 4v11M7 10l5 5 5-5M5 20h14'],
  [/^Message details/, 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v6M12 7.5v.5'],
  [/^Share/, 'M12 3v12M7 8l5-5 5 5M5 13v7h14v-7'],
  [/^Select text/, 'M9 4h6M9 20h6M12 4v16'],
  [/^Mark unread/, 'M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z'],
  [/^Try again/, 'M20 11a8 8 0 1 0-2.3 5.7M20 5v6h-6'],
  [/^Cancel/, 'M6 6l12 12M18 6L6 18'],
  [/^(Show as a set|Show one by one)/, 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z'],
];

function mlMenuIcons(menu) {
  for (const button of menu?.querySelectorAll(':scope > button') || []) {
    if (button.querySelector('.ml-icon')) continue;
    const label = button.textContent.trim();
    const icon = ML_MENU_ICONS.find(([pattern]) => pattern.test(label));
    if (icon) button.append(mlIcon(icon[1]));
  }
}

let mlLift = null;

function mlCloseLift() {
  const lift = mlLift;
  if (!lift) return;
  mlLift = null;
  lift.resize.disconnect();
  removeEventListener('resize', lift.place);
  lift.menu.classList.remove('ml-ios');
  lift.row.classList.remove('ml-lifted');
  lift.row.style.removeProperty('--ml-shift');
  lift.veil.classList.remove('on');
  setTimeout(() => lift.veil.remove(), mlMoving() ? 240 : 0);
}

function mlOpenLift(menu) {
  const row = menu.closest('#conversation > .message');
  const popover = menu.querySelector('.message-popover');
  const pane = document.querySelector('.thread-pane');
  if (!row || !popover || !pane) return;
  mlCloseLift();
  const veil = element('div', '', 'ml-veil');
  veil.setAttribute('aria-hidden', 'true');
  veil.addEventListener('click', () => { menu.open = false; });
  pane.append(veil);
  const more = popover.querySelector('.message-menu');
  let spacer = popover.querySelector(':scope > .ml-spacer');
  if (!spacer) {
    spacer = element('div', '', 'ml-spacer');
    if (more) more.before(spacer); else popover.append(spacer);
  }
  mlMenuIcons(more);
  menu.classList.add('ml-ios');
  row.classList.add('ml-lifted');
  const place = () => {
    if (!menu.open || !row.isConnected) return;
    const line = row.querySelector('.bubble-line').getBoundingClientRect();
    const wrap = row.querySelector('.bubble-wrap').getBoundingClientRect();
    const margin = 10, gap = 8, width = document.documentElement.clientWidth, height = innerHeight;
    const parts = [...popover.children].filter((part) => part.offsetParent !== null || part === spacer);
    const at = parts.indexOf(spacer);
    const size = (list) => list.reduce((sum, part) => sum + part.offsetHeight, 0);
    if (more) more.style.maxHeight = '';
    const above = size(parts.slice(0, at)), bubble = Math.min(line.height, height * .45);
    let below = size(parts.slice(at + 1));
    const room = height - margin * 2 - above - bubble - gap * 2;
    if (more && below > room) { more.style.maxHeight = Math.max(150, room) + 'px'; below = Math.max(150, room); }
    spacer.style.height = (bubble + gap * 2) + 'px';
    const total = above + bubble + gap * 2 + below;
    const top = Math.max(margin, Math.min(line.top - above - gap, height - margin - total));
    row.style.setProperty('--ml-shift', Math.round(top + above + gap - line.top) + 'px');
    const box = popover.offsetWidth;
    const out = row.classList.contains('out') !== (getComputedStyle(row).direction === 'rtl');
    const left = Math.max(margin, Math.min(out ? wrap.right - box : wrap.left, width - margin - box));
    popover.style.setProperty('--ml-x', Math.round(left) + 'px');
    popover.style.setProperty('--ml-y', Math.round(top) + 'px');
  };
  const resize = new ResizeObserver(() => requestAnimationFrame(place));
  resize.observe(popover);
  addEventListener('resize', place);
  mlLift = {menu, row, veil, resize, place};
  place();
  requestAnimationFrame(() => veil.classList.add('on'));
}

document.addEventListener('toggle', (event) => {
  const menu = event.target;
  if (!(menu instanceof HTMLDetailsElement) || !menu.classList.contains('message-tools') || !menu.closest('#conversation')) return;
  if (menu.open) mlOpenLift(menu);
  else if (mlLift?.menu === menu) mlCloseLift();
}, true);
// A chat redrawn under an open menu (a sync) lets it go.
new MutationObserver(() => { if (mlLift && !mlLift.menu.isConnected) mlCloseLift(); }).observe(get('conversation') || document.body, {childList: true});

// The touch-screen tip ("Swipe a message right to reply…") shows once as a small note that fades away by itself.
new MutationObserver(() => {
  const hint = document.querySelector('#conversation > .press-hint:not(.ml-hint)');
  if (!hint) return;
  hint.classList.add('ml-hint');
  setTimeout(() => {
    try { localStorage.setItem('pressHint', 'seen'); } catch (error) { /* private mode */ }
    hint.classList.add('ml-hint-out');
    setTimeout(() => hint.remove(), mlMoving() ? 400 : 0);
  }, 6000);
}).observe(get('conversation') || document.body, {childList: true});

// Send later lives in the + menu (and on right-click or touch and hold of the send arrow); choosing it opens the
// time field above the box, with × to send right away again.
(() => {
  const later = get('later'), due = get('due'), more = document.querySelector('.compose-more'), send = get('send');
  const grid = document.querySelector('#compose-menu .menu-grid');
  if (!later || !due) return;
  const open = () => {
    if (later.hidden) return;
    later.open = true;
    due.focus();
    try { due.showPicker?.(); } catch (error) { /* needs a click in some browsers */ }
  };
  const close = element('button', '×', 'icon-button small ml-later-close');
  close.type = 'button';
  close.setAttribute('aria-label', 'Send now instead');
  close.addEventListener('click', () => { due.value = ''; later.open = false; get('body').focus(); });
  later.append(close);
  if (grid && more) {
    const item = element('button', '');
    item.type = 'button';
    item.className = 'ml-later-item';
    item.append(Object.assign(element('span', '🕓', 'menu-emoji'), {ariaHidden: 'true'}), element('span', 'Send later'));
    item.addEventListener('click', () => { if (more.getAttribute('aria-expanded') === 'true') more.click(); open(); });
    grid.append(item);
    more.addEventListener('click', () => { item.hidden = later.hidden; }, true);
  }
  if (send) {
    send.addEventListener('contextmenu', (event) => { event.preventDefault(); open(); });
    let timer = 0;
    send.addEventListener('pointerdown', (event) => {
      if (event.pointerType !== 'touch') return;
      timer = setTimeout(() => { timer = -1; navigator.vibrate?.(8); open(); }, 550);
    });
    for (const name of ['pointerup', 'pointerleave', 'pointercancel']) send.addEventListener(name, () => { if (timer > 0) clearTimeout(timer); });
    send.addEventListener('click', (event) => { if (timer === -1) { event.preventDefault(); event.stopImmediatePropagation(); timer = 0; } }, true);
  }
})();

// The chat's service, connection, and lock leave the header (it shows the photo and "Name ›"); its details page says
// them under the name instead.
new MutationObserver(() => {
  const page = document.getElementById('details-page');
  const hero = page && !page.hidden ? page.querySelector('.details-body > .details-hero') : null;
  if (!hero || hero.dataset.ml || !active || hero.querySelector('h3')?.textContent !== threadTitle(active)) return;
  hero.dataset.ml = 'done';
  const service = typeof protocolName === 'function' ? protocolName(threadProtocol(active)) : '';
  const line = hero.querySelector('p.muted');
  const facts = element('p', '', 'muted ml-hero-facts');
  if (service && !(line?.textContent || '').includes(service)) facts.append(service);
  for (const mark of document.querySelectorAll('#head-connection > *, #security-badge:not([hidden]), #mute-mark')) {
    const copy = element('span', (mark.title || mark.getAttribute('aria-label') || '').replace(/\. Change or unmute$/, ''), 'ml-hero-fact');
    const icon = mark.querySelector('svg')?.cloneNode(true);
    if (icon) copy.prepend(icon);
    if (copy.textContent.trim()) facts.append(facts.childNodes.length ? ' · ' : '', copy);
  }
  if (facts.childNodes.length) (line || hero.querySelector('h3')).after(facts);
}).observe(document.querySelector('.thread-pane') || document.body, {childList: true, subtree: true, attributes: true, attributeFilter: ['hidden']});
