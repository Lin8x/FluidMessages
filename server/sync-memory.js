'use strict';
// Settings → Phone and devices → Sync and memory: how much memory this page may use, how often it checks for new
// messages, how often your other servers copy from this one, and (desktop app) running in the background.
// Kept for this computer only (server/performance.py); the phone sets its own schedule in its Settings.

let performanceNow = {memory: 'light', messages: 40, media: 24, lean: true, check: 0, mirrors: 180, keepRunning: false, startAtLogin: false};

/** Puts the saved choices in effect on this page: messages drawn per chat, picture memory, and the check timer. */
function applyPerformance(settings) {
  if (!settings || typeof settings !== 'object') return;
  performanceNow = settings;
  if (typeof SHOWN_AT_FIRST !== 'undefined') SHOWN_AT_FIRST = settings.messages;
  if (typeof MEDIA_MEMORY !== 'undefined') { MEDIA_MEMORY = settings.media * 1024 * 1024; if (typeof trimBlobs === 'function') trimBlobs(); }
  scheduleChecks();
}

// Checking for new messages: Instantly waits on /api/changes, which answers the moment anything is saved; otherwise
// a timer. A slow timer still catches up within a minute when you come back to the window.
let checkTimer = null, checkRound = 0, checkEvery = null;
function checkNow() {
  if (signedIn && !get('workspace').hidden) refresh().catch(() => { if (signedIn) setSyncStatus('Sync unavailable', true); });
}
function scheduleChecks() {
  const every = performanceNow.check;
  if (every === checkEvery) return;
  checkEvery = every;
  clearInterval(checkTimer);
  const round = ++checkRound;
  if (every > 0) { checkTimer = setInterval(checkNow, every * 1000); return; }
  checkTimer = setInterval(checkNow, 60000);
  (async () => {
    while (round === checkRound) {
      if (!signedIn) { await new Promise((resolve) => setTimeout(resolve, 2000)); continue; }
      try {
        const answer = await api('changes');
        if (round !== checkRound) return;
        if (answer?.changed) checkNow();
      } catch (error) {
        await new Promise((resolve) => setTimeout(resolve, 5000));
      }
    }
  })();
}
document.addEventListener('visibilitychange', () => { if (!document.hidden && performanceNow.check >= 60) checkNow(); });

const MEMORY_CHOICES = [['light', 'Light (default)', 'The newest 40 messages of a chat and up to 24 MB of pictures. Scrolling back loads more.'],
  ['balanced', 'Balanced', 'The newest 120 messages and up to 64 MB of pictures.'],
  ['fast', 'Fast', 'The newest 400 messages, and pictures kept ready. Uses the most memory.'],
  ['custom', 'Custom', 'Choose each one yourself.']];

function plainSelect(options, value) {
  const select = element('select', '');
  for (const [key, label] of options) select.append(Object.assign(element('option', label), {value: String(key)}));
  if (![...select.options].some((option) => option.value === String(value))) {
    select.append(Object.assign(element('option', String(value)), {value: String(value)}));
  }
  select.value = String(value);
  return select;
}

function everyWords(seconds) {
  if (seconds === 0) return 'Instantly';
  for (const [size, unit] of [[3600, 'hour'], [60, 'minute'], [1, 'second']]) {
    if (seconds % size === 0) { const count = seconds / size; return 'Every ' + (count === 1 ? unit : count + ' ' + unit + 's'); }
  }
  return 'Every ' + seconds + ' seconds';
}

/** A dropdown of intervals with Custom…, which shows a number and a unit beside it. Calls [save] with seconds. */
function intervalField(label, seconds, presets, hint, save, least = 1) {
  const wrap = element('div', '', 'interval-field');
  const known = presets.some(([value]) => value === seconds);
  const select = plainSelect([...presets.map(([value]) => [value, everyWords(value) + (value === presets.find((item) => item[2])?.[0] ? ' (default)' : '')]),
    ['custom', 'Custom…']], known ? seconds : 'custom');
  const custom = element('div', '', 'interval-custom');
  const unit = plainSelect([[1, 'seconds'], [60, 'minutes'], [3600, 'hours']], seconds % 3600 === 0 && seconds ? 3600 : seconds % 60 === 0 && seconds ? 60 : 1);
  const count = Object.assign(element('input', ''), {type: 'number', min: '1', value: String(Math.max(1, Math.round(seconds / Number(unit.value)) || 1))});
  count.setAttribute('aria-label', label + ': how many');
  unit.setAttribute('aria-label', label + ': unit');
  custom.append(element('span', 'Every'), count, unit);
  custom.hidden = known;
  const fromCustom = () => Math.min(86400, Math.max(least, Math.round(Number(count.value) || 1) * Number(unit.value)));
  select.addEventListener('change', () => {
    custom.hidden = select.value !== 'custom';
    save(select.value === 'custom' ? fromCustom() : Number(select.value));
  });
  count.addEventListener('change', () => save(fromCustom()));
  unit.addEventListener('change', () => save(fromCustom()));
  wrap.append(field(label, select, hint), custom);
  return wrap;
}

function syncMemoryPage(settings, context) {
  let current = {...performanceNow, ...(settings.performance || {})};
  const save = async (change, redraw = false) => {
    current = {...current, ...change};
    try {
      const result = await api('settings', {performance: current});
      companionSettings = result;
      applyPerformance(result.performance);
      if (redraw) context.rerender();
    } catch (error) { showError(error); }
  };

  const memory = settingsCard('Memory use', 'Less memory means fewer messages drawn at once and fewer pictures kept ready. Nothing is deleted.');
  const level = plainSelect(MEMORY_CHOICES.map(([value, label]) => [value, label]), current.memory);
  level.addEventListener('change', () => save({memory: level.value}, true));
  memory.append(field('Memory use', level, MEMORY_CHOICES.find(([value]) => value === current.memory)?.[2]));
  if (current.memory === 'custom') {
    const messages = plainSelect([20, 40, 80, 120, 200, 400, 800, 1500].map((count) => [count, count + ' messages']), current.messages);
    messages.addEventListener('change', () => save({messages: Number(messages.value)}));
    const media = plainSelect([8, 16, 24, 48, 64, 128, 256, 512, 1024].map((mb) => [mb, mb >= 1024 ? '1 GB' : mb + ' MB']), current.media);
    media.addEventListener('change', () => save({media: Number(media.value)}));
    memory.append(field('Messages shown when a chat opens', messages, 'Show earlier messages at the top of a chat loads more.'),
      field('Memory for pictures and videos', media, 'Past this, pictures you scrolled away from are let go and load again when you come back.'));
    if (settings.desktop_app) {
      memory.append(checkbox('Lean window', current.lean !== false, (value) => save({lean: value}),
        'The app’s window leaves out browser extras it doesn’t need. Takes effect the next time it opens.'));
    }
  }

  const checks = settingsCard('Check for new messages');
  checks.append(
    intervalField('While this window is open', current.check, [[0, '', true], [5], [30], [60], [300]],
      'Instantly: this computer tells the window the moment something arrives.', (seconds) => save({check: seconds}), 1),
    intervalField('Copies between your servers', current.mirrors, [[60], [180, '', true], [900], [3600]],
      'How often your other servers and this one compare copies (Phone and other devices → Other servers).', (seconds) => save({mirrors: seconds}), 30),
    element('p', 'How often your phone syncs is set on the phone: Settings → FluidMessages Web → Sync schedule.', 'muted'));

  const cards = [memory, checks];
  if (settings.desktop_app) {
    const background = settingsCard('In the background');
    background.append(checkbox('Keep running when the window is closed', !!current.keepRunning, (value) => save({keepRunning: value}, true),
      'Your phone and other servers keep syncing here, and texts scheduled here still go out. Open FluidMessages Web again from your apps.'));
    if (settings.autostart) {
      background.append(checkbox('Start when you sign in to this computer', !!current.startAtLogin, (value) => save({startAtLogin: value}),
        current.keepRunning ? 'Starts in the background, without a window.' : 'Opens the window when you sign in.'));
    }
    cards.push(background);
  }
  return cards;
}

scheduleChecks();
