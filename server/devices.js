// Settings → Phone and other devices: where your messages are, Test connection for your phone, and Other servers
// with a copy as a full page of its own (mockups/linked-devices). Built to work the same with 1 server or 300:
// a summary with counts, then a searchable, filterable, sortable list with Select, Test all, and Add.

let deviceMirrors = null;      // [{id, name, address, pinned, last_ok, last_try, last_error, phone_updated}]
let deviceHere = '';
let serverDetailId = '';
const serverList = {query: '', filter: 'all', sort: 'problems', selecting: false, picked: new Set()};
const serverTests = new Map();  // id → 'wait' | {ok, steps}
let serverSweep = null;         // {done, total, bad}

async function loadMirrors() {
  const result = await api('mirrors');
  deviceMirrors = result.mirrors || [];
  deviceHere = result.here || '';
  return deviceMirrors;
}

/** ok, stale (behind or never compared), or down (the last try failed). */
function mirrorState(mirror) {
  if (mirror.last_error && mirror.last_try > mirror.last_ok) return 'down';
  if (!mirror.last_ok || Date.now() - mirror.last_ok > 3600000) return 'stale';
  return 'ok';
}

function agoWords(time) {
  const minutes = Math.max(0, Math.round((Date.now() - time) / 60000));
  if (minutes < 1) return 'just now';
  if (minutes < 60) return minutes + ' min ago';
  if (minutes < 1440) return Math.floor(minutes / 60) + ' h ago';
  return Math.floor(minutes / 1440) + ' d ago';
}

function mirrorWhen(mirror) {
  const state = mirrorState(mirror);
  if (state === 'down') return 'Can’t be reached · ' + (mirror.last_ok ? 'last copied ' + agoWords(mirror.last_ok) : 'never copied');
  if (!mirror.last_ok) return 'Not compared yet';
  return 'Copied ' + agoWords(mirror.last_ok);
}

function stateDot(state) {
  const node = element('span', '', 'state-dot ' + state);
  node.setAttribute('aria-hidden', 'true');
  return node;
}

/** One summary for any number: counts and a bar, never a chip per server. */
function devicesSummary(settings) {
  const box = element('div', '', 'devices-summary');
  const mirrors = deviceMirrors || [];
  const phone = settings.phone.paired ? 1 : 0;
  const counts = {ok: 1 + mirrors.filter((m) => mirrorState(m) === 'ok').length, stale: 0, down: 0};
  for (const mirror of mirrors) if (mirrorState(mirror) !== 'ok') counts[mirrorState(mirror)]++;
  if (phone) counts[phonePaired() ? 'ok' : 'stale']++;
  const total = counts.ok + counts.stale + counts.down;
  box.append(element('strong', 'Your messages are on ' + total + (total === 1 ? ' device' : ' devices')));
  const meter = element('div', '', 'devices-meter');
  meter.setAttribute('aria-hidden', 'true');
  for (const state of ['ok', 'stale', 'down']) {
    if (!counts[state]) continue;
    const part = element('span', '', state);
    part.style.flex = String(counts[state]);
    meter.append(part);
  }
  box.append(meter);
  const words = element('p', '', 'devices-counts');
  for (const [state, label] of [['ok', 'up to date'], ['stale', 'behind'], ['down', 'can’t be reached']]) {
    if (!counts[state]) continue;
    const chip = element('span', '', 'devices-chip');
    chip.append(stateDot(state), counts[state] + ' ' + label);
    words.append(chip);
  }
  box.append(words, element('small', 'Including ' + (phone ? 'your phone and ' : '') + 'this server' + (deviceHere ? ' (' + deviceHere + ')' : ''), 'muted'));
  return box;
}

// Test connection, step by step: each a spinner, then ✓ or ✕, with how to fix what failed.
function testSteps(steps, verdict) {
  const box = element('div', '', 'device-test');
  box.setAttribute('aria-live', 'polite');
  for (const step of steps) {
    const row = element('div', '', 'device-step ' + (step.wait ? 'wait' : step.ok ? 'ok' : 'bad'));
    row.append(element('span', step.wait ? '' : step.ok ? '✓' : '✕', 'mark'));
    const words = element('span', step.text);
    if (step.detail) words.append(element('small', step.detail));
    if (!step.ok && !step.wait && step.fix) words.append(element('small', step.fix));
    row.append(words);
    box.append(row);
  }
  if (verdict) box.append(element('p', verdict.text, 'device-verdict ' + (verdict.ok ? 'ok' : 'bad')));
  return box;
}

/** Your phone's Test connection: asks it to check in, and waits for its answer (it answers on its next sync). */
function phoneTestButton(holder) {
  const button = element('button', 'Test connection', 'primary devices-test-button');
  button.type = 'button';
  button.addEventListener('click', async () => {
    button.disabled = true;
    const synced = updated ? [{ok: Date.now() - updated < 86400000, text: 'Your phone last synced ' + agoWords(updated),
      fix: 'That’s a while ago. Open FluidMessages on your phone, and check Settings → Battery and sync there.'}] : [];
    const draw = (steps, verdict) => holder.replaceChildren(testSteps(steps, verdict));
    try {
      const {id} = await api('phone/test', {});
      const started = Date.now();
      const asking = {wait: true, text: 'Asking your phone to check in…',
        detail: 'It answers right away while FluidMessages is open on it, otherwise on its next sync (every 15 minutes or so).'};
      draw([...synced, asking]);
      // A phone with its open connection answers in a few seconds. Past 45, it isn't connecting: say so, with Retry.
      while (holder.isConnected) {
        await new Promise((resolve) => setTimeout(resolve, 2000));
        const job = (await api('jobs')).find((item) => item.id === id);
        const waited = Math.round((Date.now() - started) / 1000);
        if ((!job || job.state === 'scheduled' || job.state === 'claimed') && waited < 45) {
          asking.text = 'Asking your phone to check in… ' + waited + ' s';
          draw([...synced, asking]);
          continue;
        }
        if (!job || job.state === 'scheduled' || job.state === 'claimed') {
          draw([...synced, {ok: false, text: 'Your phone didn’t answer',
            fix: 'It isn’t connecting to this server. On the phone, open FluidMessages → Settings → FluidMessages Web and tap Test connection there; '
              + 'make sure “Send texts from the web right away” is on. If it still fails, pair it again below.'}],
          {ok: false, text: 'Your phone isn’t connecting.'});
          holder.append(retryRow(holder));
          break;
        }
        if (job.state === 'submitted') {
          await refresh().catch(() => {});
          draw([...synced, {ok: true, text: 'Your phone answered in ' + Math.max(1, Math.round((Date.now() - started) / 1000)) + ' seconds'},
            {ok: true, text: 'Texts, photos, and calls up to date', detail: 'As of ' + clock(updated)}],
          {ok: true, text: 'Everything works. Texts you write here go out from your phone.'});
        } else {
          draw([...synced, {ok: false, text: 'Your phone didn’t answer within 30 minutes',
            fix: 'Open FluidMessages on your phone. If it still doesn’t answer, check that it can reach this server: on the phone, Settings → FluidMessages Web → Test connection.'}],
          {ok: false, text: 'Your phone isn’t checking in.'});
        }
        break;
      }
    } catch (error) {
      draw([{ok: false, text: 'Couldn’t start the test', fix: error.message}]);
    } finally {
      button.disabled = false;
    }
  });
  return button;
}

/** Try again, or jump to pairing the phone again (the Your phone steps below). */
function retryRow(holder) {
  const row = element('div', '', 'button-row');
  const again = element('button', 'Try again', 'primary');
  again.type = 'button';
  again.addEventListener('click', () => holder.parentElement?.querySelector('.devices-test-button')?.click());
  const pair = element('button', 'Pair your phone again', 'quiet');
  pair.type = 'button';
  pair.addEventListener('click', () => document.getElementById('settings-devices')?.scrollIntoView({behavior: 'smooth', block: 'start'}));
  row.append(again, pair);
  return row;
}

/** The rows added to Phone and other devices: the summary, Test connection, and the row that opens Other servers. */
function devicesOverview(settings) {
  const part = element('div', '', 'subsection devices-overview');
  part.append(element('p', 'Loading…', 'muted'));
  loadMirrors().then(() => {
    part.replaceChildren(devicesSummary(settings));
    if (settings.phone.paired) {
      const results = element('div', '');
      const row = element('div', '', 'button-row');
      row.append(phoneTestButton(results));
      part.append(row, results);
    }
    const problems = deviceMirrors.filter((mirror) => mirrorState(mirror) !== 'ok').length;
    part.append(settingsLink('servers', deviceMirrors.length
      ? deviceMirrors.length + ' connected' + (problems ? ' · ' + problems + ' need attention' : '')
      : 'Keep a copy on another computer or in Docker, so losing one loses nothing'));
  }).catch((error) => part.replaceChildren(element('p', error.message, 'muted')));
  return part;
}

// Other servers with a copy: the full page

function shownMirrors() {
  const words = serverList.query.trim().toLowerCase();
  const rank = {down: 0, stale: 1, ok: 2};
  const rows = (deviceMirrors || []).filter((mirror) => (!words || (mirror.name + ' ' + mirror.address).toLowerCase().includes(words))
    && (serverList.filter === 'all' || (serverList.filter === 'problems' ? mirrorState(mirror) !== 'ok'
      : serverList.filter === 'internet' ? mirror.address.startsWith('https:') : mirror.address.startsWith('http:'))));
  const byName = (a, b) => a.name.localeCompare(b.name, undefined, {numeric: true});
  return rows.sort(serverList.sort === 'name' ? byName
    : serverList.sort === 'recent' ? (a, b) => (b.last_ok || 0) - (a.last_ok || 0)
    : (a, b) => rank[mirrorState(a)] - rank[mirrorState(b)] || byName(a, b));
}

/** Test all (or those picked): six at a time, one progress bar, problems counted as they come. */
async function testMirrors(list, redraw) {
  serverSweep = {done: 0, total: list.length, bad: 0};
  list.forEach((mirror) => serverTests.set(mirror.id, 'wait'));
  redraw();
  let next = 0;
  const lane = async () => {
    while (next < list.length) {
      const mirror = list[next++];
      let result;
      try { result = await api('mirrors/test', {id: mirror.id}); } catch (error) { result = {ok: false, steps: [{ok: false, text: error.message}]}; }
      serverTests.set(mirror.id, result);
      serverSweep.done++;
      if (!result.ok) serverSweep.bad++;
      redraw();
    }
  };
  await Promise.all(Array.from({length: Math.min(6, list.length)}, lane));
  await loadMirrors().catch(() => {});
  redraw();
}

function sweepCard(redraw) {
  if (!serverSweep) return null;
  const box = element('div', '', 'device-test');
  box.setAttribute('aria-live', 'polite');
  const finished = serverSweep.done >= serverSweep.total;
  box.append(element('strong', finished ? 'Tested ' + serverSweep.total : 'Testing ' + serverSweep.done + ' of ' + serverSweep.total + '…'));
  const bar = element('div', '', 'device-progress');
  const fill = element('span');
  fill.style.width = (100 * serverSweep.done / Math.max(1, serverSweep.total)) + '%';
  bar.append(fill);
  box.append(bar);
  if (finished) {
    box.append(element('p', serverSweep.bad ? (serverSweep.total - serverSweep.bad) + ' work · ' + serverSweep.bad + ' can’t be reached'
      : 'All ' + serverSweep.total + ' work.', 'device-verdict ' + (serverSweep.bad ? 'bad' : 'ok')));
    if (serverSweep.bad) {
      const show = element('button', 'Show the ' + serverSweep.bad + ' that failed');
      show.type = 'button';
      show.addEventListener('click', () => { serverList.filter = 'problems'; redraw(); });
      box.append(show);
    }
  } else if (serverSweep.bad) box.append(element('small', serverSweep.bad + (serverSweep.bad === 1 ? ' problem' : ' problems') + ' so far', 'muted'));
  return box;
}

async function serversPage() {
  const page = element('div', '', 'servers-page');
  await loadMirrors();
  const head = element('div', '', 'servers-head');
  const search = Object.assign(element('input', ''), {type: 'search', placeholder: '', value: serverList.query, autocomplete: 'off'});
  search.setAttribute('aria-label', 'Search servers');
  const chips = element('div', '', 'servers-chips');
  const tools = element('div', '', 'servers-tools');
  const count = element('span', '', 'muted');
  const sort = element('select', '');
  sort.setAttribute('aria-label', 'Sort');
  for (const [key, label] of [['problems', 'Problems first'], ['recent', 'Last copied'], ['name', 'Name']]) {
    sort.append(Object.assign(element('option', label), {value: key, selected: serverList.sort === key}));
  }
  const select = element('button', '', 'quiet');
  select.type = 'button';
  tools.append(count, sort, select);
  head.append(search, chips, tools);
  const sweep = element('div', '');
  const list = element('div', '', 'servers-list');
  const dock = element('div', '', 'servers-dock');
  page.append(element('p', 'This server and these copy your phone’s texts, photos, calls, and contacts from each other every few minutes. If your phone can only reach one of them, the rest still catch up, and if this computer dies, they still have everything. A text written on any of them goes out once, from your phone.', 'muted'),
    head, sweep, list, dock);

  const draw = () => {
    const all = deviceMirrors || [];
    const problems = all.filter((mirror) => mirrorState(mirror) !== 'ok').length;
    search.placeholder = 'Search ' + all.length + ' by name or address';
    chips.replaceChildren();
    for (const [key, label] of [['all', 'All ' + all.length], ['problems', 'Problems ' + problems], ['internet', 'https://'], ['home', 'Home network']]) {
      const chip = element('button', label, 'servers-chip' + (serverList.filter === key ? ' on' : ''));
      chip.type = 'button';
      chip.setAttribute('aria-pressed', String(serverList.filter === key));
      chip.addEventListener('click', () => { serverList.filter = key; draw(); });
      chips.append(chip);
    }
    const rows = shownMirrors();
    count.textContent = rows.length + ' shown';
    select.textContent = serverList.selecting ? 'Done' : 'Select';
    sweep.replaceChildren(...[sweepCard(draw)].filter(Boolean));
    list.replaceChildren();
    if (!all.length) list.append(element('p', 'No other servers yet. Add one: another computer with FluidMessages Web, or one in Docker.', 'placeholder'));
    else if (!rows.length) list.append(element('p', serverList.query.trim() ? 'No matches for “' + excerpt(serverList.query.trim(), 40) + '”' : 'None here', 'placeholder'));
    for (const mirror of rows) {
      const picked = serverList.picked.has(mirror.id);
      const row = element('button', '', 'server-row' + (picked ? ' picked' : ''));
      row.type = 'button';
      if (serverList.selecting) {
        row.setAttribute('aria-pressed', String(picked));
        row.append(element('span', picked ? '✓' : '', 'server-check'));
      }
      const test = serverTests.get(mirror.id);
      row.append(stateDot(test === 'wait' ? 'wait' : mirrorState(mirror)));
      const words = element('span', '', 'server-words');
      words.append(element('strong', mirror.name), element('small', mirror.address + ' · ' + mirrorWhen(mirror)));
      row.append(words);
      if (test && test !== 'wait') row.append(element('span', test.ok ? '✓' : '✕', 'server-result ' + (test.ok ? 'ok' : 'bad')));
      else if (!serverList.selecting) row.append(element('span', '›', 'chevron'));
      row.addEventListener('click', () => {
        if (serverList.selecting) { picked ? serverList.picked.delete(mirror.id) : serverList.picked.add(mirror.id); draw(); }
        else { serverDetailId = mirror.id; openSettings('server').catch(showError); }
      });
      list.append(row);
    }
    // Selecting acts on the ones picked; otherwise Test all and Add stay at the bottom, however long the list.
    dock.replaceChildren();
    const action = (label, className, run) => {
      const button = element('button', label, className);
      button.type = 'button';
      button.addEventListener('click', run);
      dock.append(button);
      return button;
    };
    if (serverList.selecting) {
      const chosen = all.filter((mirror) => serverList.picked.has(mirror.id));
      dock.append(element('span', chosen.length + ' selected', 'muted servers-count'));
      action('All shown', '', () => { rows.forEach((mirror) => serverList.picked.add(mirror.id)); draw(); });
      action('Test', 'primary', () => {
        if (!chosen.length) return;
        serverList.selecting = false;
        serverList.picked.clear();
        testMirrors(chosen, draw);
      });
      dock.append(confirmButton('Remove', 'Tap again to remove ' + chosen.length, async () => {
        if (!chosen.length) return;
        await api('mirrors/remove', {ids: chosen.map((mirror) => mirror.id)});
        serverList.picked.clear();
        serverList.selecting = false;
        await loadMirrors();
        draw();
      }, 'quiet'));
    } else {
      if (all.length) action('Test all', '', () => testMirrors(all.slice(), draw));
      action('+ Add a server', 'primary', () => openSettings('server-add').catch(showError));
    }
  };
  search.addEventListener('input', () => { serverList.query = search.value; draw(); });
  sort.addEventListener('change', () => { serverList.sort = sort.value; draw(); });
  select.addEventListener('click', () => { serverList.selecting = !serverList.selecting; serverList.picked.clear(); draw(); });
  draw();
  return [page];
}

async function serverPage() {
  await loadMirrors();
  const mirror = deviceMirrors.find((item) => item.id === serverDetailId);
  if (!mirror) return [element('p', 'This server isn’t here anymore.', 'muted'), settingsLink('servers', 'Back to the list')];
  const card = settingsCard(mirror.name);
  const status = element('p', '', 'server-status');
  status.append(stateDot(mirrorState(mirror)), mirrorWhen(mirror));
  card.append(status, element('p', mirror.address + (mirror.pinned ? ' · certificate pinned' : ''), 'muted'));
  if (mirror.last_error && mirrorState(mirror) === 'down') card.append(element('p', mirror.last_error, 'notice'));
  const results = element('div', '');
  const test = element('button', 'Test connection', 'primary');
  test.type = 'button';
  test.addEventListener('click', async () => {
    test.disabled = true;
    results.replaceChildren(testSteps([{wait: true, text: 'Reaching ' + mirror.address + '…'}]));
    try {
      const result = await api('mirrors/test', {id: mirror.id});
      serverTests.set(mirror.id, result);
      results.replaceChildren(testSteps(result.steps, {ok: result.ok, text: result.ok
        ? 'Everything works. Each keeps a full copy of the other.' : 'This server keeps everything it already has and tries again every few minutes.'}));
      await loadMirrors();
    } catch (error) {
      results.replaceChildren(testSteps([{ok: false, text: error.message}]));
    } finally { test.disabled = false; }
  });
  const row = element('div', '', 'button-row');
  row.append(test, confirmButton('Remove ' + mirror.name, 'Tap again to remove it', async () => {
    await api('mirrors/remove', {ids: [mirror.id]});
    await openSettings('servers');
  }, 'quiet'));
  card.append(row, results);
  return [card];
}

function serverAddPage() {
  const card = settingsCard('', 'On the other server, open Settings → Phone and other devices → Connect your phone, and copy its address and link code. There’s no limit to how many you add.');
  const form = element('form', '', 'stack');
  const address = Object.assign(element('input', ''), {type: 'url', placeholder: 'https://messages.example.net', required: true, autocomplete: 'off'});
  const token = Object.assign(element('input', ''), {type: 'password', placeholder: 'Link code', required: true, autocomplete: 'off'});
  const pin = Object.assign(element('input', ''), {type: 'text', placeholder: 'Optional', autocomplete: 'off'});
  const status = element('p', '', 'error');
  status.setAttribute('role', 'alert');
  const connect = element('button', 'Connect', 'primary');
  form.append(field('Address', address), field('Link code', token),
    field('Certificate fingerprint', pin, 'Only for an https:// address with its own certificate. It’s shown under the link code there.'), connect, status);
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    connect.disabled = true;
    status.textContent = 'Checking…';
    try {
      const {mirror} = await api('mirrors/add', {address: address.value, token: token.value, pin: pin.value});
      token.value = '';
      serverList.filter = 'all';
      serverDetailId = mirror.id;
      await openSettings('servers');
    } catch (error) {
      status.textContent = error.message;
    } finally { connect.disabled = false; }
  });
  card.append(form);
  return [card];
}
