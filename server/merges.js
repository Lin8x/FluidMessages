'use strict';
// Merged chats, the same as the phone's (ChatMerges): one person on several numbers, a number and a Matrix, XMPP,
// Telegram, IRC, or email address, or a chat split by mistake, shown as one chat. Kept with this web app's chat
// settings (web_chats.merges: member address → group address) and merged with the phone's. Replies go the way the
// person last wrote. Nothing is deleted; Unmerge splits them again. Approved in mockups/merge.

function chatMerges() {
  const state = typeof chatState === 'function' ? chatState() : null;
  return (state && state.merges) || {};
}
function mergeGroupOf(address) { return chatMerges()[address] || address; }
function mergeMembers(group) {
  return [group, ...Object.entries(chatMerges()).filter(([, to]) => to === group).map(([member]) => member)];
}
function isMergedGroup(address) { return Object.values(chatMerges()).includes(address); }

/** Who a merged chat replies to: the address and service of the newest message they sent. */
function mergeReplyTarget(key) {
  const messages = threads.get(key) || [];
  const newest = (list) => list.reduce((best, message) => (!best || (message.date || 0) > (best.date || 0) ? message : best), null);
  const last = newest(messages.filter((message) => message.type === 1)) || newest(messages);
  return last ? {address: last.mergedFrom || last.address, protocol: last.protocol} : null;
}

function mergePair(a, b) { return [a, b].sort().join('|'); }

function mergeChats(addresses) {
  const state = chatState();
  const merges = {...(state.merges || {})};
  const into = merges[addresses[0]] || addresses[0];
  for (const other of addresses.slice(1)) {
    const moving = merges[other] || other;
    if (moving === into) continue;
    for (const [member, group] of Object.entries(merges)) if (group === moving) merges[member] = into;
    merges[moving] = into;
  }
  delete merges[into];
  saveChats({...state, merges});
}

function unmergeChat(group) {
  const state = chatState();
  const merges = Object.fromEntries(Object.entries(state.merges || {}).filter(([, to]) => to !== group));
  saveChats({...state, merges});
}

function dismissMerge(addresses) {
  const state = chatState();
  const done = new Set(state.mergeDismissed || []);
  for (const a of addresses) for (const b of addresses) if (a < b) done.add(mergePair(a, b));
  saveChats({...state, mergeDismissed: [...done]});
}

/** Chats with the same name from your contacts that aren't merged yet and weren't dismissed: [name, addresses]. */
function mergeSuggestion() {
  const dismissed = new Set(chatState().mergeDismissed || []);
  const byName = new Map();
  for (const key of threads.keys()) {
    const address = threadAddress(key);
    if (address.startsWith('mms:') || address.startsWith('demo:') || (typeof threadIsGroup === 'function' && threadIsGroup(key))) continue;
    const name = (threadTitle(key) || '').trim();
    if (!name || name === address || !/\p{L}/u.test(name)) continue;
    const list = byName.get(name.toLowerCase()) || [];
    if (!list.some((other) => mergeGroupOf(other) === mergeGroupOf(address))) list.push(address);
    byName.set(name.toLowerCase(), list);
  }
  for (const [, addresses] of byName) {
    const open = addresses.filter((a) => addresses.some((b) => a !== b && !dismissed.has(mergePair(a, b))));
    if (open.length >= 2) {
      const key = [...threads.keys()].find((item) => threadAddress(item) === open[0]);
      return [threadTitle(key), open.slice(0, 4)];
    }
  }
  return null;
}

/** "These look like the same person", above the chat list (app.js showThreads). */
function showMergeSuggestion() {
  let card = document.getElementById('merge-suggestion');
  const found = sampleOn ? null : mergeSuggestion();
  if (!found) { card?.remove(); return; }
  if (!card) {
    card = element('section', '', 'merge-suggestion');
    card.id = 'merge-suggestion';
    card.setAttribute('aria-label', 'Suggestion');
    get('threads').before(card);
  }
  const [name, addresses] = found;
  const review = element('button', 'Review', 'primary');
  review.type = 'button';
  review.addEventListener('click', () => openMergeConfirm(addresses));
  const no = element('button', 'Not the same', 'quiet');
  no.type = 'button';
  no.addEventListener('click', () => dismissMerge(addresses));
  const row = element('div', '', 'button-row');
  row.append(review, no);
  card.replaceChildren(element('strong', 'These look like the same person'),
    element('p', addresses.length + ' chats with ' + name + ' from your contacts. Merge them into one?', 'muted'), row);
}

/** Merge into one chat?: both chats, so you check they're the same person first. */
function openMergeConfirm(addresses, back) {
  const list = element('section', '', 'settings-section');
  list.append(element('h3', 'Chats'));
  for (const address of addresses) {
    const key = [...threads.keys()].find((item) => threadAddress(item) === address) || address;
    list.append(detailRow(threadTitle(key) === address ? 'Chat address' : threadTitle(key), address));
  }
  const merge = element('button', 'Merge', 'primary');
  merge.type = 'button';
  merge.addEventListener('click', () => {
    mergeChats(addresses);
    if (typeof closeDetailsPage === 'function') closeDetailsPage();
    say('Merged into one chat.');
  });
  const no = element('button', 'They’re not the same', 'quiet');
  no.type = 'button';
  no.addEventListener('click', () => { dismissMerge(addresses); if (back) back(); else closeDetailsPage(); });
  const row = element('div', '', 'button-row');
  row.append(merge, no);
  detailsPage('Merge into one chat?', [
    element('p', 'Check these are the same person. Their messages show together in one chat. Nothing is deleted, and '
      + 'Unmerge in the chat’s details splits them again. Your replies go the way they last wrote to you.', 'muted'),
    list, row], back);
}

/** Merge with another chat…: pick the other chat for the same person. */
function openMergePick(key, back) {
  const address = threadAddress(key);
  const list = element('div', '', 'list');
  for (const other of threads.keys()) {
    const otherAddress = threadAddress(other);
    if (mergeGroupOf(otherAddress) === mergeGroupOf(address) || otherAddress.startsWith('mms:')
        || (typeof threadIsGroup === 'function' && threadIsGroup(other))) continue;
    const button = element('button', '', 'thread merge-pick');
    button.type = 'button';
    button.append(element('strong', threadTitle(other)), element('small', otherAddress));
    button.addEventListener('click', () => openMergeConfirm([address, otherAddress], () => openMergePick(key, back)));
    list.append(button);
  }
  detailsPage('Merge with…', [element('p', 'Pick the other chat for ' + threadTitle(key) + '. You’ll check both before anything merges.', 'muted'), list], back);
}

/** In a chat's details: Merge with another chat…, and Unmerge for one that's merged. */
function mergeSection(key) {
  const address = threadAddress(key);
  if (sampleOn || address.startsWith('mms:') || (typeof threadIsGroup === 'function' && threadIsGroup(key))) return null;
  const section = element('section', '', 'settings-section');
  section.append(element('h3', 'Same person'));
  const group = mergeGroupOf(address);
  if (isMergedGroup(group)) {
    for (const member of mergeMembers(group)) if (member !== address) section.append(detailRow('Also merged here', member));
    const split = element('button', 'Unmerge', 'quiet');
    split.type = 'button';
    split.addEventListener('click', () => { unmergeChat(group); closeDetailsPage(); say('Unmerged.'); });
    section.append(split);
  }
  const more = element('button', 'Merge with another chat…');
  more.type = 'button';
  more.addEventListener('click', () => openMergePick(key, () => openDetails()));
  section.append(more);
  return section;
}
