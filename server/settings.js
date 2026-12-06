'use strict';
// Settings as a full page and a tab, organized like the phone's (MainActivity.settings): the same groups, names,
// and order, each category with an icon and a one-line summary, and its own page with a back arrow. Every page has
// an address (#settings, #settings/privacy), so the browser's Back works. Phone-only settings (battery, app lock,
// SIP, carrier protocols) stay on the phone and are mentioned only where it helps. The web's own private folder,
// decoy mode, and emergency erase passcode add their pages from privacy.js.
// Loaded near the end; uses the helpers in app.js, companion.js, look.js, chats.js, and media.js.

const SETTINGS_ICONS = {
  palette: 'M12 3a9 9 0 0 0 0 18c.83 0 1.5-.67 1.5-1.5 0-.39-.15-.74-.39-1.01-.23-.26-.38-.61-.38-.99 0-.83.67-1.5 1.5-1.5H16c2.76 0 5-2.24 5-5 0-4.42-4.03-8-9-8zm-5.5 9a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3-4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3 4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3z',
  sounds: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z',
  messaging: 'M20 2H4a2 2 0 0 0-2 2v18l4-4h14a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z',
  account: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z',
  ways: 'M6.99 11 3 15l3.99 4v-3H14v-2H6.99v-3zM21 9l-3.99-4v3H10v2h7.01v3L21 9z',
  calls: 'M6.62 10.79a15.05 15.05 0 0 0 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1C10.61 21 3 13.39 3 4c0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z',
  media: 'M21 19V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z',
  payments: 'M20 4H4a2 2 0 0 0-1.99 2L2 18a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 14H4v-6h16v6zm0-10H4V6h16v2z',
  privacy: 'M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46A11.8 11.8 0 0 0 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78 3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z',
  security: 'M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z',
  backups: 'M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z',
  devices: 'M4 6h18V4H4c-1.1 0-2 .9-2 2v11H0v3h14v-3H4V6zm19 2h-6c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h6c.55 0 1-.45 1-1V9c0-.55-.45-1-1-1zm-1 9h-4v-7h4v7z',
  sample: 'M19.8 18.4 14 10.67V6.5l1.35-1.69c.26-.33.03-.81-.39-.81H9.04c-.42 0-.65.48-.39.81L10 6.5v4.17L4.2 18.4c-.49.66-.02 1.6.8 1.6h14c.82 0 1.29-.94.8-1.6z',
  guide: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 17h-2v-2h2v2zm2.07-7.75-.9.92C13.45 12.9 13 13.5 13 15h-2v-.5c0-1.1.45-2.1 1.17-2.83l1.24-1.26c.37-.36.59-.86.59-1.41 0-1.1-.9-2-2-2s-2 .9-2 2H8c0-2.21 1.79-4 4-4s4 1.79 4 4c0 .88-.36 1.68-.93 2.25z',
  about: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 15h-2v-6h2v6zm0-8h-2V7h2v2z',
  reset: 'M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z',
  erase: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zm2.46-7.12 1.41-1.41L12 12.59l2.12-2.12 1.41 1.41L13.41 14l2.12 2.12-1.41 1.41L12 15.41l-2.12 2.12-1.41-1.41L10.59 14l-2.13-2.12zM15.5 4l-1-1h-5l-1 1H5v2h14V4z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  chevron: 'M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  running: 'M20.38 8.57l-1.23 1.85a8 8 0 0 1-.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-.27-10.44zm-9.79 6.84a2 2 0 0 0 2.83 0l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z',
};

function settingsIcon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  path.setAttribute('d', SETTINGS_ICONS[name]);
  path.setAttribute('fill', 'currentColor');
  svg.append(path);
  return svg;
}

// Older section names (welcome.js, the sync guide, empty states) still open the right page.
const SETTINGS_ALIASES = {'settings-accounts': 'accounts', 'settings-devices': 'devices', 'settings-appearance': 'appearance',
  'settings-chats': 'messaging', 'settings-fun': 'media', 'settings-media': 'media', 'settings-privacy': 'privacy',
  'settings-sample': 'sample', 'settings-backups': 'backups', 'settings-payments': 'payments', 'settings-help': 'about',
  'settings-reset': 'reset', 'settings-sounds': 'sounds', 'notifications': 'sounds'};

const leaveSettingsThen = (run) => () => { showSection('messages'); run(); };

// The phone's groups and categories, in its order and with its names. "FluidMessages Web" on the phone is this
// app's own "Phone and other devices"; Battery and sync is phone-only.
// Settings → Help and guides: the practice spaces and guides, on one page (the phone's helpGuides). tor.js adds What is Tor?.
const HELP_ITEMS = [
  {id: 'sample', icon: 'sample', title: 'Sample inbox', summary: 'Practice with made-up chats. Nothing is sent.', run: () => startSample()},
  {id: 'guide', icon: 'guide', title: 'Setup guide', summary: 'A quick tour of what FluidMessages can do', run: leaveSettingsThen(() => showWelcome())},
  // The page that shows once after the first IRC, Matrix, or XMPP account (welcome.js), any time.
  {id: 'communities', icon: 'messaging', title: 'Communities', summary: 'Servers with their channels and rooms, beside your chats',
    run: () => showCommunitiesIntro()},
];

function helpPage() {
  const card = settingsCard('');
  for (const item of HELP_ITEMS) card.append(settingsRow(item, {}, ''));
  return [card];
}

// Five groups, the most used first, like the phone's (MainActivity.settings), with a search box above them
// (drawSettingsList) that finds any setting by name or by everyday words (SETTINGS_WORDS).
const SETTINGS_GROUPS = [
  ['Look and sound', [
    {id: 'appearance', icon: 'palette', title: 'Themes and appearance', summary: 'Colors, wallpapers, bubbles, and motion', page: (settings) => [appearanceSection(settings)]},
    {id: 'messaging', icon: 'messaging', title: 'Messaging', summary: 'Timestamps, inbox filters, communities, sending, and gestures', page: messagingPage},
    // The phone's page of the same name. Sounds, their volume, and this browser's notifications (notify.js).
    {id: 'sounds', icon: 'sounds', title: 'Sounds and notifications', page: (settings) => soundsPage(settings),
      summary: () => typeof notifySummary === 'function' ? notifySummary() : 'Send and receive sounds, volume, notifications, and tab counts'}]],
  ['Chats and accounts', [
    {id: 'accounts', icon: 'account', title: 'Accounts', summary: 'Sign in to Matrix, XMPP, Email, IRC, or Telegram to chat there too', page: accountsPage},
    {id: 'ways', icon: 'ways', title: 'Chat services', page: waysPage,
      summary: () => gatewayEnabled.length ? 'Turn services on or off, and combine one person’s chats' : 'All off · read-only, nothing is sent'},
    {id: 'calls', icon: 'calls', title: 'Calls', summary: 'Matrix voice and video, and meeting links', page: callsPage},
    {id: 'media', icon: 'media', title: 'Media, GIFs, and fun', summary: 'GIFs, stickers, photo quality, links, effects, and games',
      page: (settings) => [...mediaSettingsSection(), ...funSections(settings)]},
    {id: 'payments', icon: 'payments', title: 'Payments', summary: () => 'Default: ' + moneyLook(defaultAsset()).title, page: paymentsPage}]],
  // Two pages instead of one long one, as on the phone: Privacy (who sees what) and Security (locks, encryption, Tor).
  ['Privacy and security', [
    {id: 'privacy', icon: 'privacy', title: 'Privacy', page: privacyPage,
      summary: 'Quick setup, private folder, decoy mode, tab icon, requests, blocked chats, disappearing messages, and links'},
    {id: 'security', icon: 'security', title: 'Security', page: securityPage, summary: () => {
      const {chats: codes, kinds} = lockCounts(webChats);
      return (codes ? codes + (codes === 1 ? ' chat code' : ' chat codes') : 'No chat codes') + (kinds ? ' · ' + kinds + (kinds === 1 ? ' kind' : ' kinds') + ' locked' : '')
        + ' · encryption, Tor, and erase';
    }}]],
  ['Phone and devices', [
    {id: 'devices', icon: 'devices', title: 'Phone and other devices', page: (settings, context) => [
      ...(typeof devicesOverview === 'function' ? [devicesOverview(settings)] : []), devicesSection(settings, context.rerender)],
      // The phone's last sync shows here, as on the phone's FluidMessages Web row, since phones have no top bar for it.
      summary: (settings) => (settings.phone.paired ? (phonePaired() ? 'Phone synced ' + clock(updated) : 'Phone connected') : 'Connect your phone')
        + ' · password and sign-ins'},
    // How much memory this page uses, how often it checks, and running in the background (sync-memory.js).
    {id: 'sync-memory', icon: 'running', title: 'Sync and memory', page: (settings, context) => syncMemoryPage(settings, context),
      summary: () => (typeof performanceNow === 'undefined' ? '' : 'Memory: ' + ({light: 'Light', balanced: 'Balanced', fast: 'Fast', custom: 'Custom'}[performanceNow.memory] || 'Light')
        + ' · checks ' + everyWords(performanceNow.check).toLowerCase())},
    {id: 'backups', icon: 'backups', title: 'Backups', summary: 'Save and restore chat settings and messages (.fmb)', page: backupsPage},
    // What this server keeps going right now (running.js), like the phone's Running now.
    {id: 'running', icon: 'running', title: 'Running on this server', page: () => runningPage(),
      summary: () => typeof runningSummaryLine === 'function' ? runningSummaryLine() : 'What this server keeps going right now'}]],
  ['Help', [
    {id: 'help', icon: 'guide', title: 'Help and guides', summary: 'Sample inbox, setup guide, communities, and Tor', page: helpPage},
    {id: 'about', icon: 'about', title: 'About and updates', summary: 'FluidMessages Web on your server', page: aboutPage},
    {id: 'reset', icon: 'reset', title: 'Reset or erase', summary: 'Start over with default settings, or remove everything', page: resetPage}]],
];

// Everyday words Settings' search also matches, by page id (the phone's settingsSearch).
const SETTINGS_WORDS = {
  appearance: 'theme color colour dark light mode wallpaper background bubble font size motion animation',
  messaging: 'timestamps time inbox filters swipe gestures communities tabs send enter',
  sounds: 'sound tone volume notification alert chime tab counts',
  accounts: 'matrix xmpp jabber email mail irc telegram sign in login account server phone code api id hash',
  ways: 'services sms texts combine merge protocols turn off telegram',
  calls: 'call voice video meeting links jitsi zoom',
  media: 'gif sticker photo picture quality link previews effects games confetti map maps google apple openstreetmap waze location',
  payments: 'pay money monero bitcoin paypal venmo request',
  privacy: 'privacy private folder decoy fake pretend tab name icon disguise tracking links utm directory block blocked requests spam disappearing quick setup',
  security: 'security encryption encrypt chat codes lock locks passcode erase emergency wipe tor onion proxy only encrypted',
  devices: 'phone pair pairing qr code find my computer connect password sign in two step sessions',
  backups: 'backup restore export import fmb',
  'sync-memory': 'sync memory ram performance speed fast slow battery background interval minute second refresh check keep running start login startup autostart lean',
  running: 'running background status',
  help: 'help guide sample practice demo setup tour communities tor',
  about: 'about version update updates check',
  reset: 'reset defaults erase everything start over delete',
};
// Pages reached from inside another page.
const SETTINGS_SUBPAGES = [
  {id: 'erase', icon: 'erase', title: 'Erase everything on this server', parent: 'security', page: erasePage},
  // Other servers with a copy (devices.js): the full list, one server, and Add.
  {id: 'servers', icon: 'devices', title: 'Other servers with a copy', parent: 'devices', page: () => serversPage()},
  {id: 'server', icon: 'devices', title: 'Server', parent: 'servers', page: () => serverPage()},
  {id: 'server-add', icon: 'devices', title: 'Add a server', parent: 'servers', page: () => serverAddPage()},
  // Privacy's longer parts, each on a page of its own so Privacy fits at a glance.
  {id: 'tab-disguise', icon: 'privacy', title: 'Tab name and icon', parent: 'privacy', page: () => typeof disguiseSection === 'function' ? [disguiseSection()] : []},
  {id: 'blocked', icon: 'privacy', title: 'Blocked chats', parent: 'privacy', page: (settings, context) => [blockedSection(context)]},
  {id: 'payment-add', icon: 'payments', title: 'Add a way to pay', parent: 'payments', page: (settings, context) => addPaymentPage(context)},
  {id: 'chat-locks', icon: 'security', title: 'Chat locks', parent: 'security', page: () => chatLocksPage()},
  // Calls → Meeting links, and a page to save your own link for each service that needs one (meetings.js).
  {id: 'meeting-links', icon: 'calls', title: 'Meeting links', parent: 'calls', page: (settings, context) => meetingLinksPage(context)},
  ...['zoom', 'meet', 'teams'].map((id) => ({id: 'meeting-link-' + id, icon: 'calls', title: 'Your meeting link', parent: 'meeting-links',
    page: () => meetingLinkPage(id)})),
  ...LOCK_KINDS.map(([kind, label]) => ({id: 'lock-' + kind, icon: 'security', title: label, parent: 'chat-locks', page: () => kindLockPage(kind, label)})),
  {id: 'encryption', icon: 'security', title: 'Encryption', parent: 'security', page: () => encryptionPage()}];

function settingsItem(id) {
  return SETTINGS_GROUPS.flatMap(([, items]) => items).concat(SETTINGS_SUBPAGES, HELP_ITEMS).find((item) => item.id === id);
}

const settingsPane = (() => {
  const root = element('section', '', 'settings-pane');
  root.id = 'settings-pane';
  root.setAttribute('aria-label', 'Settings');
  const list = element('nav', '', 'settings-list');
  list.setAttribute('aria-label', 'Settings categories');
  const page = element('div', '', 'settings-page');
  root.append(list, page);
  document.querySelector('.thread-pane').after(root);
  return {root, list, page};
})();

let settingsShown = null;

/** Opens Settings, or one of its pages: openSettings('privacy'). Older section names work too. */
async function openSettings(target) {
  const id = SETTINGS_ALIASES[target] ?? (target || '');
  const hash = '#settings' + (id ? '/' + id : '');
  if (location.hash !== hash) {
    history.pushState({fluidSettings: true, from: section === 'settings' ? settingsShown : null}, '', hash);
  }
  await showSettings(id);
}

/** Follows the address: Back and Forward, links, and reloading the page. */
function settingsRoute() {
  const match = /^#settings(?:\/([a-z-]+))?$/.exec(location.hash);
  if (!match) {
    if (section === 'settings') showSection('messages');
    return;
  }
  if (!signedIn || get('workspace').hidden) return;
  const id = match[1] || '';
  if (section === 'settings' && settingsShown === id) return;
  showSettings(id).catch(showError);
}
addEventListener('hashchange', settingsRoute);
addEventListener('popstate', settingsRoute);

async function showSettings(id) {
  const item = settingsItem(id);
  if (!item || item.run) id = '';
  settingsShown = id;
  showSection('settings');
  const settings = await loadSettings();
  if (settingsShown !== id) return;
  settingsPane.root.dataset.page = String(!!id);
  drawSettingsList(settings, item?.parent || id);
  await drawSettingsPage(id, settings);
}

function settingsRow(item, settings, current) {
  const row = element(item.run ? 'button' : 'a', '', 'settings-row' + (item.danger ? ' danger' : ''));
  if (item.run) {
    row.type = 'button';
    row.addEventListener('click', item.run);
  } else {
    row.href = '#settings/' + item.id;
    row.addEventListener('click', (event) => { event.preventDefault(); openSettings(item.id).catch(showError); });
    if (item.id === current) row.setAttribute('aria-current', 'page');
  }
  const icon = element('span', '', 'settings-icon');
  icon.append(settingsIcon(item.icon));
  const words = element('span', '', 'settings-words');
  words.append(element('strong', item.title), element('small', typeof item.summary === 'function' ? item.summary(settings) : item.summary));
  const chevron = element('span', '', 'settings-chevron');
  chevron.append(settingsIcon('chevron'));
  row.append(icon, words, chevron);
  return row;
}

let settingsQuery = '';

/** Every page Settings' search can find: the groups' pages, their sub-pages, and Help and guides. */
function settingsSearchable() {
  return SETTINGS_GROUPS.flatMap(([, items]) => items).concat(HELP_ITEMS, SETTINGS_SUBPAGES.filter((item) => item.title));
}

function drawSettingsList(settings, current) {
  const list = settingsPane.list;
  const heading = element('h1', 'Settings');
  heading.tabIndex = -1;
  const search = Object.assign(element('input', '', 'settings-search'), {type: 'search', placeholder: 'Search settings',
    value: settingsQuery, autocomplete: 'off'});
  search.setAttribute('aria-label', 'Search settings');
  const groups = element('div', '', 'settings-groups');
  const draw = () => {
    groups.replaceChildren();
    const words = settingsQuery.toLowerCase().split(/\s+/).filter(Boolean);
    if (words.length) {
      const found = settingsSearchable().filter((item) => {
        const text = (item.title + ' ' + (SETTINGS_WORDS[item.id] || '') + ' ' + (typeof item.summary === 'string' ? item.summary : '')).toLowerCase();
        return words.every((word) => text.includes(word));
      });
      const box = element('div', '', 'settings-group');
      box.append(element('h2', found.length ? found.length + (found.length === 1 ? ' setting' : ' settings') : 'Nothing matches “' + settingsQuery.trim() + '”',
        'settings-group-title'));
      const rows = element('div', '', 'settings-rows');
      for (const item of found) rows.append(settingsRow({...item, summary: item.summary ?? ''}, settings, current));
      box.append(rows);
      groups.append(box);
      return;
    }
    for (const [group, items] of SETTINGS_GROUPS) {
      const box = element('div', '', 'settings-group');
      box.append(element('h2', group, 'settings-group-title'));
      const rows = element('div', '', 'settings-rows');
      for (const item of items) rows.append(settingsRow(item, settings, current));
      box.append(rows);
      groups.append(box);
    }
  };
  search.addEventListener('input', () => { settingsQuery = search.value.slice(0, 60); draw(); });
  draw();
  list.replaceChildren(heading, search, groups);
  if (!current) requestAnimationFrame(() => heading.focus({preventScroll: true}));
}

function settingsBack(item) {
  const parent = item.parent || '';
  // Back in the browser when that's where you came from; otherwise straight to the page above.
  if (history.state?.fluidSettings && history.state.from === parent) { history.back(); return; }
  history.replaceState(null, '', '#settings' + (parent ? '/' + parent : ''));
  showSettings(parent).catch(showError);
}

async function drawSettingsPage(id, settings) {
  const page = settingsPane.page;
  const item = settingsItem(id);
  if (!item) {
    const empty = element('div', '', 'settings-empty');
    empty.append(settingsIcon('palette'), element('p', 'Choose a category to see its settings.', 'muted'));
    page.replaceChildren(empty);
    return;
  }
  const head = element('div', '', 'settings-page-head');
  const back = element('button', '', 'settings-back icon-button');
  back.type = 'button';
  back.setAttribute('aria-label', 'Back to ' + (item.parent ? settingsItem(item.parent).title : 'Settings'));
  back.append(settingsIcon('back'));
  back.addEventListener('click', () => settingsBack(item));
  const title = element('h2', item.title);
  title.tabIndex = -1;
  head.append(back, title);
  const body = element('div', '', 'settings-page-body');
  page.replaceChildren(head, body);
  const context = {settings, rerender: (where) => showSettings(SETTINGS_ALIASES[where] ?? (where || id))};
  try { body.append(...await item.page(settings, context)); } catch (error) { body.append(element('p', error.message, 'notice')); }
  page.scrollTop = 0;
  requestAnimationFrame(() => title.focus({preventScroll: true}));
}

function settingsCard(title, intro) {
  const card = element('section', '', 'settings-section');
  if (title) card.append(element('h3', title));
  if (intro) card.append(element('p', intro, 'muted'));
  return card;
}

/** A row in a page that opens another page, drawn like the category rows. */
function settingsLink(id, summary, danger = false) {
  const item = {...settingsItem(id), summary, danger};
  return settingsRow(item, {}, '');
}

const followingPhoneNote = () => element('p', 'Following your phone’s settings. To change this here, choose “This web app’s own” under '
  + 'Phone and other devices.', 'notice');

function lockInput(wrap, locked) {
  for (const input of wrap.querySelectorAll('input, select')) input.disabled = locked;
  return wrap;
}

// Look and feel → Messaging

function messagingPage(settings) {
  const locked = lookLocked(settings);
  const display = settingsCard('Message display');
  display.append(lockInput(checkbox('Show exact message times', !!webLook.exactTimes, (value) => saveWebLook({...webLook, exactTimes: value}, true),
    'Show the clock time in the inbox and under each message.'), locked));
  if (locked) display.append(followingPhoneNote());

  const sending = settingsCard('Sending');
  const queue = element('button', get('open-queue').hidden ? 'Scheduled messages' : get('open-queue').textContent);
  queue.type = 'button';
  queue.addEventListener('click', () => { get('queue-status').textContent = ''; get('queue').showModal(); });
  sending.append(checkbox('Enter sends', localStorage.getItem('enterSends') !== 'off', (value) => localStorage.setItem('enterSends', value ? 'on' : 'off'),
    'Shift+Enter starts a new line. Saved in this browser.'),
  element('p', 'To schedule a message, open Send later under the message box. Internet messages send from this server at their time; '
    + 'texts wait for your phone. Cancel any that haven’t gone yet here.', 'muted'), queue);

  const privacy = settingsCard('Privacy', stripDetails() ? 'Photos you send are saved again first, which removes location and camera details. '
    + 'Other files are sent as they are.' : 'Location and camera details stay in the photos you send.');
  privacy.append(settingsLink('media', 'Remove location and camera details from files you send · Photos and videos'));
  const gestures = settingsCard('Gestures');
  const list = element('dl', '', 'settings-facts');
  for (const [term, detail] of [['Swipe right to reply', 'On a touch screen, quote a message and add your reply underneath. With a mouse or keyboard, Reply is in the message’s ⋯ menu.'],
    ['Right-click or touch and hold a chat', 'Pin, archive, mute, block, or open its details.'],
    ['Right-click or touch and hold a message', 'React, reply, copy, select text, see message details, or delete it for you. With a mouse, its ⋯ shows when you point at it.'],
    ['Chat details', 'The details button at the top of a chat: disappearing timer, people, chat code, and wallpaper.']]) {
    list.append(element('dt', term), element('dd', detail));
  }
  gestures.append(list);
  const sample = element('button', 'Try in sample inbox');
  sample.type = 'button';
  sample.addEventListener('click', () => startSample());
  gestures.append(sample);
  // The inbox: its filter menu (inbox-filters.js) and where community chats show (servers.js).
  const inbox = settingsCard('Inbox');
  inbox.id = 'settings-inbox';
  if (typeof inboxFiltersPage === 'function') {
    const shown = inboxFilterMenu(inboxFilterPrefs(), new Set(INBOX_FILTERS.map((filter) => filter.service).filter(Boolean)));
    inbox.append(settingsLink('inbox-filters', shown.length + ' of ' + INBOX_FILTERS.length + ' shown in the filter menu · choose and reorder them'));
  }
  if (typeof communityChatsSwitch === 'function') inbox.append(communityChatsSwitch());
  // Counts on the Calls and Chats tabs (people.js).
  return [display, inbox, sending, privacy, gestures];
}

// Accounts and calls

function accountsPage() {
  const card = settingsCard('', 'FluidMessages stays connected to these, even when this page is closed.');
  const list = element('div', '', 'account-list');
  card.append(list);
  const draw = () => accountRows(list, draw).then(() => refresh().catch(() => {}))
    .catch((error) => list.replaceChildren(element('p', error.message, 'muted')));
  draw();
  return [card, ircCallsCard()];
}

/** Settings → Accounts → IRC: call and meeting-link buttons in IRC chats, off unless you turn them on. */
function ircCallsCard() {
  const card = settingsCard('IRC');
  const toggle = checkbox('Show call and meeting link buttons in IRC chats', prefs.ircCalls === true, async (value) => {
    prefs = {...prefs, ircCalls: value};
    updateCallButtons();
    try { companionSettings = await api('settings', {prefs: {ircCalls: value}}); } catch (error) { showError(error); }
  });
  toggle.querySelector('input').setAttribute('role', 'switch');
  card.append(toggle, element('p', 'Not recommended. Many IRC channels ban call and meeting links, and moderators may kick or ban you for '
    + 'posting them. Off by default.', 'notice irc-calls-warning'));
  return card;
}

// How chat services and battery go together, the same words as the phone's (ServiceBattery.kt): turning a service on
// costs nothing; only a signed-in account connects, and this server can hold those connections for the phone.
const SERVICE_BATTERY = {
  title: 'What about battery?',
  lines: (paired) => ['Turning a service on uses no battery by itself. Only an account you sign in to connects.',
    'To get new messages, a chat service needs a connection that stays open. On your phone, that keeps it awake.',
    paired ? 'FluidMessages Web is set up, so the computer it runs on holds those connections for you. Your phone only checks in now and then.'
      : 'FluidMessages Web can run on a computer that stays on and hold those connections for you. Then your phone only checks in now and then.'],
};

function serviceBatteryCard(paired) {
  const card = settingsCard(SERVICE_BATTERY.title);
  card.classList.add('service-battery');
  for (const line of SERVICE_BATTERY.lines(paired)) card.append(element('p', line, 'muted'));
  return card;
}

const PROTOCOL_BLURBS ={matrix: 'Chat, groups, and calls', xmpp: 'Jabber and XMPP chat', email: 'Any IMAP and SMTP mailbox', irc: 'Channels and private messages',
  telegram: 'Your Telegram cloud chats (Secret Chats are on the phone only)'};

function waysPage(settings) {
  const paired = settings.phone.paired;
  const texts = settingsCard('Text messages', 'RCS (preview), SMS, and MMS go through your phone. Turn them on or off in FluidMessages for Android.');
  const internetCard = settingsCard('Internet protocols');
  for (const key of ['matrix', 'xmpp', 'email', 'irc', 'telegram']) {
    internetCard.append(lockInput(checkbox(labels[key], gatewayEnabled.includes(key), async (on) => {
      const next = on ? [...new Set([...gatewayEnabled, key])] : gatewayEnabled.filter((item) => item !== key);
      try {
        const result = await api('protocols', {enabled: next});
        gatewayEnabled = result.enabled;
        refresh().catch(() => {});
      } catch (error) { showError(error); }
    }, PROTOCOL_BLURBS[key]), paired));
  }
  internetCard.append(element('p', paired ? 'Your phone turns these on or off each time it syncs. Change them in Settings → Chat services on the phone.'
    : 'Off stops sending and receiving on this server. Its chats stay readable.', 'muted'));
  const locked = lookLocked(settings);
  const conversations = settingsCard('Conversations');
  const tags = element('select', '');
  for (const [value, label] of [['auto', 'Automatic'], ['always', 'Always'], ['off', 'Off']]) tags.append(Object.assign(element('option', label), {value}));
  tags.value = webLook.tagMode || 'auto';
  tags.addEventListener('change', () => saveWebLook({...webLook, tagMode: tags.value}, true));
  // Encryption status, as on the phone (ProtocolUi DisplayRules.ENCRYPTION): Off hides the lock beside the chat name.
  const locks = element('select', '');
  for (const [value, label] of [['auto', 'Automatic'], ['always', 'Always'], ['off', 'Off']]) locks.append(Object.assign(element('option', label), {value}));
  locks.value = webLook.encryptionMode || 'auto';
  locks.addEventListener('change', () => saveWebLook({...webLook, encryptionMode: locks.value}, true));
  conversations.append(
    lockInput(checkbox('Combine linked conversations', !!webLook.combineProtocols, (value) => saveWebLook({...webLook, combineProtocols: value}, true),
      'Every way you talk to someone in one chat, with each message labeled.'), locked),
    lockInput(field('Inbox protocol tags', tags, 'Automatic shows them once you have more than one kind of conversation.'), locked),
    lockInput(field('Encryption status', locks, 'A colored lock beside the chat name: green for end-to-end, yellow for in transit only, '
      + 'red for not encrypted. Every chat’s Security section says the same.'), locked));
  if (locked) conversations.append(followingPhoneNote());
  const order = element('p', 'New chats use the account you pick in New chat. A protocol that’s turned off stays readable.', 'muted');
  return [texts, internetCard, serviceBatteryCard(paired), conversations, order];
}

// The phone's Ways to call (Calling.Method): Matrix and meeting links work from this browser, so they're switches here,
// kept for every browser on this server. Phone, XMPP, and SIP calls are made on the phone, so they're shown as facts.
function callsPage() {
  const ways = settingsCard('Ways to call · separate from messaging');
  const save = (name) => async (value) => {
    prefs = {...prefs, [name]: value};
    updateCallButtons();
    try { companionSettings = await api('settings', {prefs: {[name]: value}}); } catch (error) { showError(error); }
  };
  const matrix = chatAccounts.some((account) => account.protocol === 'matrix');
  ways.append(
    checkbox('Matrix', callWayOn('matrix'), save('callMatrix'), 'Voice and video with Matrix contacts. End-to-end encrypted.'
      + (matrix ? '' : ' Add a Matrix account in Accounts to call from here.')),
    checkbox('Meeting links', callWayOn('meeting'), save('callMeetings'), 'A link anyone can open to join, on any app. Pick Zoom, Jitsi Meet, Google Meet, or Teams when you send it.'),
    settingsLink('meeting-links', meetingSummary(meetingSettings(prefs.meetings)) + ' · services, your saved links, and the Jitsi server'),
    element('p', 'Off hides that way to call in chats, their details, and contact pages. Calls you get still show.', 'muted'));
  const phone = settingsCard('On your phone');
  const list = element('dl', '', 'settings-facts');
  for (const [term, detail] of [
    ['Phone', 'Calls with your phone number, through Android’s call screen. ' + (phonePaired()
      ? 'The Call button in a text chat asks your phone to dial.' : 'Connect your phone to call numbers through it.')],
    ['XMPP', 'Voice and video with XMPP contacts, such as people using Conversations. Placed from FluidMessages for Android.'],
    ['SIP', 'Internet phone service from a SIP provider, including regular phone numbers. Set up and made on your phone.']]) {
    list.append(element('dt', term), element('dd', detail));
  }
  phone.append(list, element('p', 'Turn these on or off, and set call recording, the phone’s own meeting links, and regular phone calls in Recents, in '
    + 'FluidMessages for Android.', 'muted'));
  const open = element('button', 'Open Calls', 'primary');
  open.type = 'button';
  open.addEventListener('click', () => showSection('calls'));
  ways.append(open);
  return [ways, phone];
}

// In chats → Payments

function paymentsPage() {
  const main = settingsCard('Requests');
  const usual = element('select', '');
  for (const name of Object.keys(allAssets())) usual.append(Object.assign(element('option', moneyLook(name).title + ' · ' + moneyLook(name).detail), {value: name}));
  usual.value = defaultAsset();
  usual.addEventListener('change', () => localStorage.setItem('money.default', usual.value));
  main.append(field('Your usual way to pay', usual, 'It sits on top in Money. Saved in this browser.'));
  const custom = settingsCard('Added by you');
  const draw = () => {
    custom.replaceChildren(element('h3', 'Added by you'));
    const own = customAssets();
    if (!own.length) custom.append(element('p', 'None yet. Add one here, or from Money in any chat.', 'muted'));
    for (const item of own) {
      const row = element('div', '', 'account-row');
      const words = element('span', '', 'account-words');
      words.append(element('strong', item.name), element('span', item.template, 'muted'));
      row.append(words, confirmButton('Remove', 'Tap again to remove', async () => {
        localStorage.setItem('money.custom', JSON.stringify(customAssets().filter((other) => other.name !== item.name)));
        draw();
      }, 'quiet'));
      custom.append(row);
    }
  };
  draw();
  const add = settingsCard('');
  add.append(settingsLink('payment-add', 'Any coin or service with a payment link'));
  const about = settingsCard('How paying works', 'FluidMessages never holds money, keys, or card numbers. A request is a standard payment link that '
    + 'opens the payer’s own app.');
  return [main, custom, add, about];
}

/** Settings → Payments → Add a way to pay: the same form as in Money. */
function addPaymentPage(context) {
  const card = settingsCard('');
  const leave = () => settingsBack(settingsItem('payment-add'));
  card.append(customPayForm({done: (name) => { say(name + ' added. It’s in Money in every chat.'); leave(); }, cancel: leave}));
  return [card];
}

// Privacy → Chat locks: lock every chat of one kind with one passcode (chats.js), as on the phone.

function chatLocksPage() {
  const how = settingsCard('How it works');
  how.append(element('strong', 'Locked chats ask you to unlock them', 'privacy-lead'), element('p', 'With this computer’s screen lock '
    + 'or a code. Their previews are hidden in the inbox and search, and they lock again when you leave them. To lock one chat, '
    + 'open its details and turn on Chat lock.', 'muted'));
  const kinds = settingsCard('Lock every chat of one kind');
  for (const [kind, label] of LOCK_KINDS) {
    kinds.append(settingsLink('lock-' + kind, !webChats.locks?.[serviceLock(kind)] ? 'Not locked'
      : deviceLock(webChats.locks[serviceLock(kind)]) ? 'Locked · with this computer’s screen lock' : 'Locked · with a passcode'));
  }
  const relock = element('button', 'Lock them again now');
  relock.type = 'button';
  relock.addEventListener('click', () => { unlockedAddress = ''; showMessages(); say('Locked chats are locked again.'); });
  kinds.append(relock);
  return [how, kinds];
}

function kindLockPage(kind, label) {
  const card = settingsCard('');
  const lower = label.charAt(0).toLowerCase() + label.slice(1);
  lockCodeForm(card, serviceLock(kind), {
    title: label,
    label: 'Lock ' + lower,
    on: 'On. ' + label + ' ask you to unlock them before they open, and their previews are hidden. A chat with its own lock asks for that one.',
    off: 'Off. Turn it on to hide their previews and ask before they open.',
    wrong: 'That isn’t the passcode.',
    saved: (added) => { unlockedAddress = ''; showMessages(true); say(added ? label + ' are locked.' : label + ' are unlocked.'); },
  });
  return [card];
}

// Privacy → Encryption: what the lock colors mean, like the phone's page.

function encryptionPage() {
  const legend = settingsCard('What the lock colors mean');
  for (const [tone, title, detail] of [
    ['green', 'Green lock', 'End-to-end encrypted, or encrypted with FluidMessages. Only you and the people in the chat can read it.'],
    ['yellow', 'Yellow lock', 'Protected on its way to the server, but the service can read it.'],
    ['red', 'Red open lock', 'Not encrypted. Regular texts work this way; your carrier can read them.']]) {
    const row = element('div', '', 'detail-row');
    const words = element('span', '', 'detail-words');
    words.append(element('strong', title), element('small', detail));
    row.append(lockBadge(tone, title, 'large'), words);
    legend.append(row);
  }
  legend.append(element('p', 'Each chat shows its lock beside its name, and its details say what it means there. Settings → Chat services → '
    + 'Encryption status can hide the lock.', 'muted'));
  const fluid = settingsCard('Encrypt with FluidMessages', 'You and the other person enter the same encryption key, and messages are scrambled '
    + 'before they leave your phone. Both of you need FluidMessages. A chat’s own setting, in its details on the phone, always wins. Turn it on '
    + 'in FluidMessages for Android: the key stays on your phone, so messages sent from this browser aren’t encrypted that way.');
  return [legend, fluid];
}

// Privacy → Privacy and security

function threadTitleFor(address) {
  const key = [...threads.keys()].find((item) => threadAddress(item) === address);
  return key ? threadTitle(key) : address;
}

function blockedSection(context) {
  const card = settingsCard('Blocked chats');
  const blocked = chatFolders().blocked;
  const own = chatState().blocked || [];
  if (!blocked.length) card.append(element('p', 'No blocked chats. Block one from its details, or right-click it in the inbox.', 'muted'));
  for (const address of blocked) {
    const row = element('div', '', 'account-row');
    const words = element('span', '', 'account-words');
    words.append(element('strong', threadTitleFor(address)), element('span', own.includes(address) ? 'Blocked here' : 'Blocked on your phone', 'muted'));
    row.append(words);
    if (own.includes(address)) {
      const unblock = element('button', 'Unblock');
      unblock.type = 'button';
      unblock.setAttribute('aria-label', 'Unblock ' + threadTitleFor(address));
      unblock.addEventListener('click', () => { toggleChat(address, 'blocked'); context.rerender(); });
      row.append(unblock);
    }
    card.append(row);
  }
  card.append(element('p', 'Blocking moves a chat to Blocked and stops its chime. It doesn’t stop delivery.', 'muted'));
  return card;
}

function disappearingSection(settings) {
  const card = settingsCard('Messages');
  const timer = timerSelect(settings.disappearing.default, false);
  timer.addEventListener('change', () => api('settings', {disappearing: {...settings.disappearing, default: Number(timer.value)}})
    .then(loadSettings).catch(showError));
  card.append(field('Disappearing messages', timer, 'The default for every chat; each chat’s details can change it. Your own Matrix and XMPP '
    + 'messages are taken back for everyone; texts, email, and IRC stay on the other person’s device.'
    + (settings.follow_phone && settings.phone.paired ? (typeof mergeActive === 'function' && mergeActive()
      ? ' Your phone gets this on its next sync; if it changed this too, you choose which to keep.'
      : ' Your phone’s timers replace this when it syncs.') : '')));
  if (typeof CARRIER_COPY_NOTE === 'string') card.append(element('p', CARRIER_COPY_NOTE, 'muted carrier-note'));
  // Sends “⏱️ Disappearing messages are on…” in the chat when you change its timer, like the phone.
  const locked = lookLocked(settings);
  card.append(lockInput(checkbox('Announce chat setting changes', resolvedAppearance().announceSettings !== false,
    (value) => saveWebLook({...webLook, announceSettings: value}, true),
    'When you change a chat’s disappearing timer, send a short note so the other person knows. Off: the setting still changes, nothing is sent.'), locked));
  if (locked) card.append(followingPhoneNote());
  return card;
}

/** Settings → Privacy: who sees your chats. Locks, encryption, Tor, and erase are on Security (securityPage). */
async function privacyPage(settings, context) {
  // Keep things private: the private folder and decoy mode (privacy.js), hidden in decoy mode.
  const keep = typeof privacySections === 'function' ? await privacySections('keep') : [];
  const who = settingsCard('Who sees your chats');
  if (typeof disguiseSection === 'function') {
    const choice = typeof disguiseChoice === 'function' ? disguiseChoice() : null;
    who.append(settingsLink('tab-disguise', choice ? 'On · this tab looks like an everyday app' : 'FluidMessages · look like an everyday app instead'));
  }
  // Requests and spam: unknown senders and automated messages (requests.js).
  if (typeof requestSettings === 'function' && settingsItem('requests')) {
    const asks = requestSettings();
    who.append(settingsLink('requests', 'Unknown texts ' + (asks.requestTexts ? 'filtered' : 'in the inbox') + ' · chat services '
      + (asks.requestChats ? 'filtered' : 'in the inbox') + ' · automated senders'));
  }
  const blocked = chatFolders().blocked.length;
  who.append(settingsLink('blocked', blocked ? blocked + (blocked === 1 ? ' blocked chat' : ' blocked chats') : 'No blocked chats'));
  return [...keep, who, disappearingSection(settings), linksPrivacySection(), privateNoteSection()];
}

/** Settings → Security: what keeps the app and your messages locked, and erasing everything. */
async function securityPage(settings, context) {
  // Protect the app: the emergency erase passcode (privacy.js).
  const protect = typeof privacySections === 'function' ? await privacySections('protect') : [];
  const encryption = settingsCard('Encryption');
  encryption.append(settingsLink('encryption', 'What the green, yellow, and red locks mean'),
    checkbox('Only send encrypted messages', prefs.encryptedOnly === true, async (value) => {
      try {
        companionSettings = await api('settings', {prefs: {encryptedOnly: value}});
        prefs = {...prefs, encryptedOnly: value};
        if (typeof updateCallButtons === 'function') updateCallButtons();
      } catch (error) { showError(error); }
    }, 'Sending is off in chats that can’t be encrypted right now, like IRC, Email, or texts from this browser. You can still read everything.'));
  // Network: Connect through Tor (tor.js).
  const tor = typeof torSettingsLink === 'function' ? [await torSettingsLink()] : [];
  const erase = settingsCard('Erase');
  erase.append(settingsLink('erase', 'Removes all accounts, messages, keys, and settings from this server', true));
  return [...protect, chatCodesSection(), encryption, ...tor, erase];
}

/** Privacy → Links: Remove tracking from links, Server directory searches, and what blends in. */
function linksPrivacySection() {
  const card = settingsCard('Links');
  const save = (key) => async (value) => {
    prefs = {...prefs, [key]: value};
    try { companionSettings = await api('settings', {prefs: {[key]: value}}); } catch (error) { showError(error); }
  };
  card.append(
    checkbox('Remove tracking from links', !!prefs.cleanLinks, save('cleanLinks'),
      'Links you send lose the parts that only track who clicked, like utm_source or fbclid. The page they open stays the same.'),
    checkbox('Server directory searches', prefs.directorySearch !== false, save('directorySearch'),
      'Browse on an IRC, Matrix, or XMPP server asks it for its public rooms. Off: nothing is asked, and you join by name.'),
    element('p', 'Blending in: every connection this server makes looks like an ordinary browser, with no app name or language, '
      + 'and unsent drafts stay in this browser only.', 'hint'));
  return card;
}

// Storage and devices → Backups: the phone's .fmb format (BackupFormat.kt). A web backup holds this server's
// conversation settings (pinned, archived, blocked, muted, exact times) and internet messages, always with a password.
// Written as FMB2: gzip (browsers can't write xz), AES-256-GCM over it with the header as associated data, and an
// Argon2id key (256 MiB, 3 passes, 1 lane, or 64 MiB where the browser can't spare that) from the vendored hash-wasm, or PBKDF2 (600 000 rounds) without WebAssembly.
// Read: FMB1, and FMB2 with gzip or xz (the vendored xz-decompress), PBKDF2 or Argon2id, encrypted or plain.

const FMB_MAX = 64 * 1024 * 1024;
const FMB_ARGON2 = {memory: 262144, time: 3, parallel: 1};
const FMB_ARGON2_SMALL = {memory: 65536, time: 3, parallel: 1};
// Readers refuse more than this, so a crafted file can't use up the browser's memory or time.
const FMB_LIMITS = {memory: 1024 * 1024, time: 20, parallel: 8, rounds: 10000000};
const FMB_WORDS = {
  notBackup: 'This is not a FluidMessages backup.',
  newer: 'This backup is from a newer version of FluidMessages.',
  unsafe: 'This backup asks for more memory or time to unlock than FluidMessages allows, so it wasn’t opened. The file may be damaged.',
  damaged: 'This file is damaged.',
  password: 'That password isn’t right, or the file is damaged.',
  needsPassword: 'This backup has a password. Enter it to open the backup.',
  tooLarge: 'This backup is too large.',
  noWasm: 'This browser can’t open this backup: it needs WebAssembly, which is turned off or blocked here.',
};
const FMB_LIBRARIES = {hashwasm: '/vendor/hash-wasm-argon2.js', 'xz-decompress': '/vendor/xz-decompress.js'};

// The two vendored libraries load only when a backup needs them (server/vendor/README.md).
function fmbLibrary(name) {
  if (globalThis[name]) return Promise.resolve(globalThis[name]);
  return new Promise((resolve, reject) => {
    const script = Object.assign(document.createElement('script'), {src: FMB_LIBRARIES[name], async: true});
    const failed = () => { script.remove(); reject(new Error('Couldn’t load what opens this kind of backup. Reload the page and try again.')); };
    script.onload = () => globalThis[name] ? resolve(globalThis[name]) : failed();
    script.onerror = failed;
    document.head.append(script);
  });
}

async function fmbKey(password, salt, uses, kdf = {kind: 1, rounds: 600000}) {
  if (!crypto.subtle) throw new Error('Backups need FluidMessages Web opened over HTTPS (or at localhost).');
  if (kdf.kind === 2) {
    const hashwasm = await fmbLibrary('hashwasm');
    const raw = await hashwasm.argon2id({password: new TextEncoder().encode(password), salt, parallelism: kdf.parallel,
      iterations: kdf.time, memorySize: kdf.memory, hashLength: 32, outputType: 'binary'});
    try { return await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, uses); } finally { raw.fill(0); }
  }
  const base = await crypto.subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({name: 'PBKDF2', hash: 'SHA-256', salt, iterations: kdf.rounds}, base, {name: 'AES-GCM', length: 256}, false, uses);
}

// The FMB2 header: "FMB2", version 2, compression (1 gzip, 2 xz), encryption (1 AES-256-GCM), key derivation
// (1 PBKDF2, 2 Argon2id), memory in KiB or PBKDF2 rounds, Argon2id passes and lanes, 2 reserved bytes, salt, nonce.
function fmbHeader(compression, kdf, salt, nonce) {
  const header = new Uint8Array(44);
  const view = new DataView(header.buffer);
  header.set([0x46, 0x4d, 0x42, 0x32, 2, compression, 1, kdf.kind]);
  view.setUint32(8, kdf.kind === 2 ? kdf.memory : kdf.rounds);
  if (kdf.kind === 2) header.set([kdf.time, kdf.parallel], 12);
  header.set(salt, 16);
  header.set(nonce, 32);
  return header;
}

// `choice` is for tests: {kdf: 'pbkdf2'} or Argon2id settings like {memory, time, parallel}.
async function fmbWrite(archive, password, choice = {}) {
  const json = new TextEncoder().encode(JSON.stringify(archive));
  if (json.length > FMB_MAX) throw new Error('This backup would be too large.');
  const packed = new Uint8Array(await new Response(new Blob([json]).stream().pipeThrough(new CompressionStream('gzip'))).arrayBuffer());
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const nonce = crypto.getRandomValues(new Uint8Array(12));
  let kdf = {kind: 1, rounds: 600000};
  let key = null;
  if (choice.kdf !== 'pbkdf2') {
    try {
      kdf = {kind: 2, ...FMB_ARGON2, ...choice};
      try {
        key = await fmbKey(password, salt, ['encrypt'], kdf);
      } catch (error) {
        // A phone browser that can't give 256 MiB to WebAssembly uses 64 MiB; the header says which.
        if (/HTTPS/.test(error.message) || choice.memory) throw error;
        kdf = {kind: 2, ...FMB_ARGON2_SMALL};
        key = await fmbKey(password, salt, ['encrypt'], kdf);
      }
    } catch (error) {
      if (/HTTPS/.test(error.message)) throw error;
      // No WebAssembly here (or it's blocked): PBKDF2, which every reader opens too.
      kdf = {kind: 1, rounds: 600000};
    }
  }
  if (!key) key = await fmbKey(password, salt, ['encrypt'], kdf);
  const header = fmbHeader(1, kdf, salt, nonce);
  const sealed = await crypto.subtle.encrypt({name: 'AES-GCM', iv: nonce, additionalData: header}, key, packed);
  return new Blob([header, sealed], {type: 'application/octet-stream'});
}

// Reads a decompressed stream, stopping once it passes the size limit.
async function fmbCollect(stream, wasm = false) {
  const reader = stream.getReader();
  const parts = [];
  let size = 0;
  try {
    for (;;) {
      const {done, value} = await reader.read();
      if (done) break;
      size += value.length;
      if (size > FMB_MAX) { reader.cancel().catch(() => {}); throw new Error(FMB_WORDS.tooLarge); }
      parts.push(value);
    }
  } catch (error) {
    if (error.message === FMB_WORDS.tooLarge) throw error;
    // xz needs WebAssembly; without it (or with it blocked) the file isn't damaged, this browser just can't read it.
    if (wasm && (!globalThis.WebAssembly || error instanceof WebAssembly.CompileError)) throw new Error(FMB_WORDS.noWasm);
    throw new Error(FMB_WORDS.damaged);
  }
  const out = new Uint8Array(size);
  let offset = 0;
  for (const part of parts) { out.set(part, offset); offset += part.length; }
  return out;
}

async function fmbInflate(packed, compression) {
  const source = new Blob([packed]).stream();
  if (compression === 1) return fmbCollect(source.pipeThrough(new DecompressionStream('gzip')));
  const library = await fmbLibrary('xz-decompress');
  return fmbCollect(new library.XzReadableStream(source), true);
}

async function fmbOpen(password, salt, nonce, body, kdf, additionalData) {
  if (!password) throw new Error(FMB_WORDS.needsPassword);
  let key;
  try {
    key = await fmbKey(password, salt, ['decrypt'], kdf);
  } catch (error) {
    if (/HTTPS|load/.test(error.message)) throw error;
    throw new Error(kdf && kdf.kind === 2 ? FMB_WORDS.noWasm : FMB_WORDS.password);
  }
  try {
    return new Uint8Array(await crypto.subtle.decrypt({name: 'AES-GCM', iv: nonce, ...(additionalData ? {additionalData} : {})}, key, body));
  } catch (error) {
    throw new Error(FMB_WORDS.password);
  }
}

// FMB2's header, refusing unknown values and unsafe key settings before any work is done.
function fmbParseHeader(bytes) {
  if (bytes.length < 16) throw new Error(FMB_WORDS.damaged);
  const view = new DataView(bytes.buffer, bytes.byteOffset, 16);
  const [version, compression, encryption, kind] = bytes.slice(4, 8);
  const memory = view.getUint32(8);
  const time = bytes[12];
  const parallel = bytes[13];
  if (version !== 2 || ![1, 2].includes(compression) || encryption > 1 || kind > 2 || view.getUint16(14)) throw new Error(FMB_WORDS.newer);
  if (!encryption) {
    if (kind || memory || time || parallel) throw new Error(FMB_WORDS.damaged);
    return {compression, encryption};
  }
  if (kind === 2) {
    if (memory > FMB_LIMITS.memory || time > FMB_LIMITS.time || parallel > FMB_LIMITS.parallel) throw new Error(FMB_WORDS.unsafe);
    if (time < 1 || parallel < 1 || memory < 8 * parallel) throw new Error(FMB_WORDS.damaged);
    return {compression, encryption, kdf: {kind, memory, time, parallel}};
  }
  if (kind === 1) {
    if (memory > FMB_LIMITS.rounds) throw new Error(FMB_WORDS.unsafe);
    if (memory < 1 || time || parallel) throw new Error(FMB_WORDS.damaged);
    return {compression, encryption, kdf: {kind, rounds: memory}};
  }
  throw new Error(FMB_WORDS.damaged);
}

async function fmbRead(file, password) {
  if (file.size > FMB_MAX + 64) throw new Error(FMB_WORDS.tooLarge);
  const bytes = new Uint8Array(await file.arrayBuffer());
  const magic = String.fromCharCode(...bytes.slice(0, 4));
  let json;
  if (magic === 'FMB1') {
    if (bytes.length < 5) throw new Error(FMB_WORDS.damaged);
    let body = bytes.slice(5);
    if (bytes[4]) {
      if (body.length < 28 + 16) throw new Error(FMB_WORDS.damaged);
      if (!password) throw new Error(FMB_WORDS.needsPassword);
      body = await fmbOpen(password, body.slice(0, 16), body.slice(16, 28), body.slice(28));
    }
    json = await fmbInflate(body, 1);
  } else if (magic === 'FMB2') {
    const header = fmbParseHeader(bytes);
    if (!header.encryption) {
      if (bytes.length < 16 + 32) throw new Error(FMB_WORDS.damaged);
      if (!crypto.subtle) throw new Error('Backups need FluidMessages Web opened over HTTPS (or at localhost).');
      const check = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes.slice(0, -32)));
      if (check.some((value, index) => value !== bytes[bytes.length - 32 + index])) throw new Error(FMB_WORDS.damaged);
      json = await fmbInflate(bytes.slice(16, -32), header.compression);
    } else {
      if (bytes.length < 44 + 16) throw new Error(FMB_WORDS.damaged);
      const packed = await fmbOpen(password, bytes.slice(16, 32), bytes.slice(32, 44), bytes.slice(44), header.kdf, bytes.slice(0, 44));
      json = await fmbInflate(packed, header.compression);
    }
  } else if (/^FMB[3-9]$/.test(magic)) {
    throw new Error(FMB_WORDS.newer);
  } else {
    throw new Error(FMB_WORDS.notBackup);
  }
  let archive;
  try { archive = JSON.parse(new TextDecoder('utf-8', {fatal: true}).decode(json)); } catch (error) { throw new Error(FMB_WORDS.damaged); }
  if (!archive || archive.version !== 1) throw new Error(FMB_WORDS.newer);
  return archive;
}

const FOLDER_KEYS = ['pinned', 'archived', 'blocked', 'muted'];

function addressList(value) {
  try {
    const list = JSON.parse(value);
    return Array.isArray(list) ? list.filter((item) => typeof item === 'string' && item.length <= 300) : [];
  } catch (error) { return []; }
}

function backupExportSection() {
  const card = settingsCard('Save a backup', 'A .fmb file, the same kind the phone makes. FluidMessages for Android can restore it too.');
  const chats = Object.assign(element('input', ''), {type: 'checkbox', checked: true});
  const messages = Object.assign(element('input', ''), {type: 'checkbox', checked: true});
  const what = element('fieldset', '', 'stack');
  what.append(element('legend', 'What to include'));
  for (const [input, title, hint] of [[chats, 'Conversation settings', 'Pinned, archived, blocked, and muted chats, and exact times.'],
    [messages, 'Internet messages', 'Matrix, XMPP, Email, IRC, and Telegram messages on this server, without attachments.']]) {
    const wrap = element('label', '', 'check');
    const words = element('span', '');
    words.append(element('span', title), element('small', hint, 'hint'));
    wrap.append(input, words);
    what.append(wrap);
  }
  const form = element('form', '', 'stack');
  const password = Object.assign(element('input', ''), {type: 'password', autocomplete: 'new-password', required: true, minLength: 8, maxLength: 1024});
  const again = Object.assign(element('input', ''), {type: 'password', autocomplete: 'new-password', required: true, minLength: 8, maxLength: 1024});
  const status = element('p', '', 'muted');
  status.setAttribute('role', 'status');
  const save = element('button', 'Save backup', 'primary');
  form.append(Object.assign(element('input', ''), {type: 'text', name: 'username', autocomplete: 'username', value: 'FluidMessages backup', hidden: true}),
    what, field('Backup password', password, 'At least 8 characters. You need it to restore; it can’t be recovered.'), ...(typeof strengthMeter === 'function' ? [strengthMeter(password)] : []), field('Type it again', again), save, status);
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    if (password.value !== again.value) { status.textContent = 'The two passwords don’t match.'; return; }
    if (!chats.checked && !messages.checked) { status.textContent = 'Choose something to include.'; return; }
    save.disabled = true;
    status.textContent = 'Saving…';
    try {
      const archive = {version: 1, categories: 0};
      if (chats.checked) {
        archive.settings = Object.fromEntries(FOLDER_KEYS.map((key) => [key, JSON.stringify(webChats[key] || [])]));
        archive.settings.exactTimes = !!webLook.exactTimes;
      }
      if (messages.checked) {
        const snapshot = await api('inbox');
        const rows = snapshot.messages.filter((row) => internet(row.protocol) && /^[A-Za-z0-9_-]{1,100}$/.test(row.id || ''));
        archive.categories = 64;
        archive.protocols = {messages: rows, files: {}, settings: {}};
      }
      const stamp = new Date().toISOString().slice(0, 10);
      saveBlob(await fmbWrite(archive, password.value), 'FluidMessages_Web_' + stamp + '.fmb');
      form.reset();
      chats.checked = messages.checked = true;
      status.textContent = 'Saved. Keep the file and its password somewhere safe.';
    } catch (error) { status.textContent = error.message; }
    finally { save.disabled = false; }
  });
  card.append(form);
  return card;
}

function backupImportSection() {
  const card = settingsCard('Restore a backup', 'Open a .fmb from this web app or from your phone. Conversation settings restore here; '
    + 'texts, themes, and phone settings restore on your phone.');
  const form = element('form', '', 'stack');
  const file = Object.assign(element('input', ''), {type: 'file', accept: '.fmb,application/octet-stream', required: true});
  const password = Object.assign(element('input', ''), {type: 'password', autocomplete: 'current-password', maxLength: 1024});
  const status = element('p', '', 'error');
  status.setAttribute('role', 'alert');
  const open = element('button', 'Open backup', 'primary');
  const result = element('div', '', 'stack');
  form.append(field('Backup file', file), field('Backup password', password, 'Leave it empty if the backup has none.'), open, status);
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    open.disabled = true;
    status.textContent = '';
    result.replaceChildren();
    try {
      const archive = await fmbRead(file.files[0], password.value);
      const settings = archive.settings && typeof archive.settings === 'object' ? archive.settings : {};
      const here = FOLDER_KEYS.some((key) => typeof settings[key] === 'string') || typeof settings.exactTimes === 'boolean';
      const inside = element('ul', '', 'erase-list');
      const add = (text) => inside.append(element('li', text));
      if (here) add('Conversation settings · restores here');
      if (Array.isArray(archive.sms)) add(archive.sms.length + ' text messages · restore on your phone');
      if (archive.theme) add('Theme, sounds, and layout from the phone · restore on your phone');
      if (Array.isArray(archive.protocols?.messages)) add(archive.protocols.messages.length + ' MMS and internet messages · restore on your phone');
      if (archive.wallpaperPhotos) add('Wallpaper photos · restore on your phone');
      result.append(element('h4', 'In this backup'), inside);
      if (here) {
        const restore = element('button', 'Restore conversation settings here', 'primary');
        restore.type = 'button';
        restore.addEventListener('click', () => {
          // Added to what's here, so restoring twice changes nothing more.
          const next = {...webChats};
          for (const key of FOLDER_KEYS) next[key] = [...new Set([...(webChats[key] || []), ...addressList(settings[key])])].slice(0, 5000);
          saveChats(next);
          if (typeof settings.exactTimes === 'boolean') saveWebLook({...webLook, exactTimes: settings.exactTimes}, true);
          restore.disabled = true;
          restore.textContent = 'Restored';
        });
        result.append(restore);
      } else result.append(element('p', 'Nothing in it restores here.', 'muted'));
    } catch (error) { status.textContent = error instanceof SyntaxError ? 'This backup is damaged.' : error.message; }
    finally { open.disabled = false; }
  });
  card.append(form, result);
  return card;
}

function backupsPage() {
  return [backupExportSection(), backupImportSection(), cloudBackupsSection()];
}

// Help

const FLUID_REPOSITORY = 'https://github.com/Lin8x/FluidMessages';

function aboutPage() {
  const about = settingsCard('FluidMessages Web', 'Your chats in a browser, running on your own server. Matrix, XMPP, Email, IRC, and Telegram work on their '
    + 'own; FluidMessages for Android adds your texts.');
  const updates = updatesCard();
  const links = settingsCard('Links');
  for (const [label, url] of [['GitHub', FLUID_REPOSITORY], ['Releases', FLUID_REPOSITORY + '/releases/latest'], ['Self-hosting guide', FLUID_REPOSITORY + '#lan-web-companion']]) {
    const link = element('a', label, 'settings-link');
    link.href = url;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    links.append(link);
  }
  return [about, updates, links];
}

/**
 * About and updates → Updates (server/updates.py): this copy's version, and Check for updates, which asks GitHub only
 * when clicked. Copies that can replace themselves get Update now, then restart and reload this page; others get the
 * one command or the installer that updates them. Your chats and settings stay either way.
 */
function updatesCard() {
  const card = settingsCard('Updates', 'FluidMessages Web updates only when you choose to. Your chats and settings stay.');
  const version = element('p', 'Version …', 'settings-version');
  const result = element('div', '', 'stack');
  result.setAttribute('role', 'status');
  const check = element('button', 'Check for updates', 'primary');
  check.type = 'button';
  const row = element('div', '', 'button-row');
  row.append(check);
  card.append(version, row, result);
  api('update').then((info) => { version.textContent = 'Version ' + info.current + ' · installed from ' + info.installed; })
    .catch(() => { version.textContent = ''; });
  const releaseLink = (label, url) => Object.assign(element('a', label, 'settings-link'), {href: url, target: '_blank', rel: 'noopener noreferrer'});
  // After Update now: waits for the restarted server, then reloads onto the new version.
  const waitForRestart = (status) => {
    let tries = 0;
    const id = setInterval(async () => {
      tries += 1;
      try {
        const response = await fetch('/manifest.webmanifest', {cache: 'no-store'});
        if (response.ok && tries > 2) { clearInterval(id); location.reload(); }
      } catch (error) { /* still restarting */ }
      if (tries > 90) { clearInterval(id); status.textContent = 'It’s taking a while to restart. Reload this page in a moment.'; }
    }, 1000);
  };
  check.addEventListener('click', async () => {
    check.disabled = true;
    check.textContent = 'Checking…';
    result.replaceChildren();
    let plan;
    try { plan = await api('update?check=1'); } catch (error) {
      result.append(element('p', error.message, 'error'));
      check.disabled = false;
      check.textContent = 'Check for updates';
      return;
    }
    check.disabled = false;
    check.textContent = 'Check again';
    version.textContent = 'Version ' + plan.current + ' · installed from ' + plan.installed;
    if (!plan.available) {
      result.append(element('p', 'You have the newest version' + (plan.latest ? ' (' + plan.latest + ')' : '') + '.', 'notice'));
      return;
    }
    result.append(element('p', 'Version ' + plan.latest + ' is out.', 'notice'), releaseLink('What’s new in ' + plan.latest, plan.page));
    if (plan.update === 'button') {
      const status = element('p', '', 'hint');
      const go = element('button', 'Update now', 'primary');
      go.type = 'button';
      go.addEventListener('click', async () => {
        go.disabled = true;
        check.disabled = true;
        status.className = 'hint';
        status.textContent = plan.kind === 'deb' || plan.kind === 'rpm'
          ? 'Downloading… Your computer will ask for your password to install it.' : 'Downloading and checking the update…';
        try {
          await api('update', {});
          status.textContent = 'Updated. Restarting on ' + plan.latest + '…';
          waitForRestart(status);
        } catch (error) {
          status.className = 'error';
          status.textContent = error.message;
          go.disabled = false;
          check.disabled = false;
        }
      });
      result.append(go, status);
    } else if (plan.update === 'command') {
      result.append(element('p', 'Installed from ' + plan.installed + ', so it updates there. Run this on the computer it’s on:', 'hint'),
        copyBlock('Command', plan.command, true));
    } else if (plan.update === 'download') {
      const get = releaseLink('Download ' + plan.latest, plan.download);
      get.classList.add('primary');
      result.append(get, element('p', 'Open it to install over this version.', 'hint'));
    }
  });
  return card;
}

function resetPage(settings, context) {
  const reset = settingsCard('Settings');
  reset.append(element('p', 'Themes, wallpapers, fun and effects, and disappearing defaults go back to how they start. Your messages, accounts, '
    + 'phone pairing, chat folders, chat codes, and password stay.', 'muted'),
  confirmButton('Reset settings to defaults', 'Tap again to reset', async () => {
    try { await api('settings', {reset: true}); } catch (error) { showError(error); return; }
    await refresh().catch(() => {});
    context.rerender();
  }));
  const everything = settingsCard('Everything');
  everything.append(settingsLink('erase', 'Removes all accounts, messages, keys, and settings from this server', true));
  return [reset, everything];
}

// Privacy and security → Erase everything on this server

/** Everything this origin keeps in the browser: saved choices, stickers, the app's cached files, and its worker. */
async function clearBrowserData() {
  try { localStorage.clear(); } catch (error) { /* not available */ }
  try { sessionStorage.clear(); } catch (error) { /* not available */ }
  try {
    const listed = indexedDB.databases ? await indexedDB.databases() : [];
    const names = new Set(['fluid-stickers', ...listed.map((item) => item.name).filter(Boolean)]);
    await Promise.all([...names].map((name) => new Promise((done) => {
      const request = indexedDB.deleteDatabase(name);
      request.onsuccess = request.onerror = request.onblocked = () => done();
    })));
  } catch (error) { /* not available */ }
  try { for (const key of await caches.keys()) await caches.delete(key); } catch (error) { /* not available */ }
  try { for (const registration of (await navigator.serviceWorker?.getRegistrations?.()) || []) await registration.unregister(); }
  catch (error) { /* not available */ }
}

async function erasePage() {
  const security = await api('auth/security');
  const intro = settingsCard('', 'This deletes every account, message, chat, key, and setting from FluidMessages Web on this server, and signs out '
    + 'every browser. It can’t be undone. Make a backup first if you might want anything back.');
  const backup = element('button', 'Make a backup first');
  backup.type = 'button';
  backup.addEventListener('click', () => openSettings('backups').catch(showError));
  intro.append(backup);
  const list = (items) => {
    const node = element('ul', '', 'erase-list');
    for (const item of items) node.append(element('li', item));
    return node;
  };
  const deleted = settingsCard('What’s deleted');
  deleted.append(list([
    'Messages and chats kept on this server: internet messages, its copy of your texts, attachments, and scheduled messages, including texts still waiting for your phone',
    'Chat accounts (Matrix, XMPP, Email, IRC, Telegram) with their saved passwords, tokens, and sessions, and Matrix encryption keys',
    'Settings: theme, colors, fun and effects, chat folders, chat codes, and disappearing timers',
    'The private folder and its passcode, decoy mode and its pretend chats, and the emergency erase passcode',
    'Stickers, your wallpaper photo, and everything else this browser saved for FluidMessages Web',
    'Your phone’s pairing token. The phone stops syncing until you connect it again',
    'Every browser sign-in' + (security.owner ? ', and the web password' : '')]));
  const kept = settingsCard('What stays');
  kept.append(list([
    'Your phone and everything on it: its texts, its FluidMessages chats and settings, and its backups',
    'Messages on the Matrix, XMPP, email, IRC, and Telegram servers. Other people keep their copies',
    'What the server’s admin set up outside the app: FLUID_TOKEN, accounts in Docker Compose, and cloud backup destinations (rclone)']));
  const confirm = settingsCard('Erase now', 'Afterward FluidMessages Web starts over like a new install. On the server’s own computer it opens to the '
    + 'welcome; other devices need the new setup code from the server’s log.');
  const form = element('form', '', 'stack');
  const word = Object.assign(element('input', ''), {required: true, autocomplete: 'off', spellcheck: false, autocapitalize: 'characters', maxLength: 10});
  const password = Object.assign(element('input', ''), {type: 'password', autocomplete: 'current-password', required: true, maxLength: 1024});
  const status = element('p', '', 'error');
  status.setAttribute('role', 'alert');
  const go = element('button', 'Erase everything', 'danger-button');
  go.disabled = true;
  form.append(field('Type ERASE to confirm', word));
  if (security.owner) {
    form.append(Object.assign(element('input', ''), {type: 'text', name: 'username', autocomplete: 'username', value: 'FluidMessages Web', hidden: true}),
      field('Your FluidMessages Web password', password));
  }
  form.append(go, status);
  const ready = () => { go.disabled = word.value.trim() !== 'ERASE' || (security.owner && !password.value); };
  word.addEventListener('input', ready);
  password.addEventListener('input', ready);
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    if (word.value.trim() !== 'ERASE') { status.textContent = 'Type ERASE to confirm.'; return; }
    go.disabled = true;
    status.textContent = '';
    go.textContent = 'Erasing…';
    try {
      const response = await fetch('/api/erase', {method: 'POST', credentials: 'same-origin',
        headers: {...REQUEST_HEADERS, 'Content-Type': 'application/json'},
        body: JSON.stringify({confirm: 'ERASE', password: security.owner ? password.value : ''})});
      let result = {};
      try { result = await response.json(); } catch (error) { /* not JSON */ }
      if (!response.ok) throw new Error(result.error || 'Couldn’t erase. Try again.');
      // Signed out everywhere: stop syncing, forget this browser's copy, and start over.
      signedIn = false;
      await clearBrowserData();
      history.replaceState(null, '', location.pathname + '#erased');
      location.reload();
    } catch (error) {
      status.textContent = error.message;
      go.textContent = 'Erase everything';
      ready();
    }
  });
  confirm.append(form);
  return [intro, deleted, kept, confirm];
}
