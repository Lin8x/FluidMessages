'use strict';
// Settings → Privacy → Tab name and icon: this browser's tab can show an everyday name and icon, the same
// ones the phone offers for its app list (disguise-icons.js, Disguises.kt), or any name and picture. Kept in this
// browser only. The installed web app's own name is fixed when it's installed, so this changes the tab.
// FluidMessages' own Keyhole icon comes light (the default) or dark ({own: 'dark'}), the same choice as the phone's.
const DISGUISE_KEY = 'fluid-disguise';
const ORIGINAL_TITLE = document.title;
const ICON_LINKS = [...document.querySelectorAll('link[rel="icon"]')];
const ORIGINAL_ICONS = ICON_LINKS.map((link) => link.href);
const ORIGINAL_ICON = ORIGINAL_ICONS.at(-1) || '/icon.webp';
const DARK_TAB_ICON = '/icons/favicon-dark-32.png', DARK_PICTURE = '/icons/icon-dark-192.png';

function disguiseChoice() {
  try { return JSON.parse(localStorage.getItem(DISGUISE_KEY) || 'null'); } catch (error) { return null; }
}

function disguiseSvg(app, style) {
  const [light, dark] = DISGUISE_SHADES[app.id];
  const fill = style === 'plain' ? app.color : '#ffffff';
  const background = style === 'plain' ? '<rect width="24" height="24" rx="5.5" fill="#ffffff"/>'
    : style === 'solid' ? `<rect width="24" height="24" rx="5.5" fill="${app.color}"/>`
      : `<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${light}"/><stop offset="1" stop-color="${dark}"/></linearGradient></defs><rect width="24" height="24" rx="5.5" fill="url(#g)"/>`;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">${background}<g transform="translate(4.2 4.2) scale(.65)"><path fill="${fill}" d="${app.path}"/></g></svg>`;
}

function applyDisguise() {
  const choice = disguiseChoice();
  const app = choice && DISGUISE_APPS.find((item) => item.id === choice.app);
  // Every icon link changes together, so the browser can't pick the real one by size.
  const icon = (href) => ICON_LINKS.forEach((link, index) => { link.href = href || ORIGINAL_ICONS[index]; });
  if (choice?.own === 'dark') {
    document.title = ORIGINAL_TITLE;
    icon(DARK_TAB_ICON);
  } else if (choice?.custom) {
    document.title = choice.custom.name;
    icon(choice.custom.picture || null);
  } else if (app && DISGUISE_STYLES.includes(choice.style)) {
    document.title = app.label;
    icon('data:image/svg+xml,' + encodeURIComponent(disguiseSvg(app, choice.style)));
  } else {
    document.title = ORIGINAL_TITLE;
    icon(null);
  }
}

function saveDisguise(choice) {
  try { if (choice) localStorage.setItem(DISGUISE_KEY, JSON.stringify(choice)); else localStorage.removeItem(DISGUISE_KEY); }
  catch (error) { showError(new Error('This browser couldn’t save it. The picture may be too large.')); return; }
  applyDisguise();
}

/** Privacy and security → Tab name and icon. */
function disguiseSection() {
  const card = settingsCard('Tab name and icon', 'FluidMessages’ own icon, light or dark, or show this tab as an everyday app. '
    + 'Only the tab changes; it’s still FluidMessages. Kept in this browser only.');
  const choice = disguiseChoice() || {};
  let style = DISGUISE_STYLES.includes(choice.style) ? choice.style : 'solid';
  const styles = element('div', '', 'button-row disguise-styles');
  const grid = element('div', '', 'disguise-grid');
  const draw = () => {
    styles.replaceChildren(...DISGUISE_STYLES.map((name) => {
      const button = element('button', name[0].toUpperCase() + name.slice(1), style === name ? 'primary' : '');
      button.type = 'button';
      button.setAttribute('aria-pressed', String(style === name));
      button.addEventListener('click', () => { style = name; draw(); });
      return button;
    }));
    const current = disguiseChoice() || {};
    const tile = (label, src, picked, run) => {
      const button = element('button', '', 'disguise-tile');
      button.type = 'button';
      button.setAttribute('aria-pressed', String(picked));
      button.append(Object.assign(element('img', ''), {src, alt: ''}), element('span', label));
      button.addEventListener('click', () => { run(); draw(); });
      return button;
    };
    grid.replaceChildren(tile('FluidMessages', '/icon.webp', !current.app && !current.custom && !current.own, () => saveDisguise(null)),
      tile('FluidMessages, dark', DARK_PICTURE, current.own === 'dark', () => saveDisguise({own: 'dark'})),
      ...DISGUISE_APPS.map((app) => tile(app.label, 'data:image/svg+xml,' + encodeURIComponent(disguiseSvg(app, style)),
        current.app === app.id && current.style === style, () => saveDisguise({app: app.id, style}))));
  };
  draw();
  const name = Object.assign(element('input', ''), {type: 'text', maxLength: 40, placeholder: 'Recipes', value: choice.custom?.name || ''});
  const picture = Object.assign(element('input', ''), {type: 'file', accept: 'image/*'});
  const use = element('button', 'Use this name and picture');
  use.type = 'button';
  use.addEventListener('click', async () => {
    const typed = name.value.trim();
    if (!typed) { name.focus(); return; }
    let src = choice.custom?.picture || '';
    const file = picture.files[0];
    if (file) {
      // A small square copy, so it fits in this browser's storage.
      const bitmap = await createImageBitmap(file).catch(() => null);
      if (!bitmap) { showError(new Error('That picture couldn’t be used.')); return; }
      const canvas = Object.assign(document.createElement('canvas'), {width: 96, height: 96});
      const side = Math.min(bitmap.width, bitmap.height);
      canvas.getContext('2d').drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, 96, 96);
      src = canvas.toDataURL('image/png');
    }
    saveDisguise({custom: {name: typed, picture: src}});
    draw();
  });
  const custom = element('details', '', 'more');
  custom.append(element('summary', 'Any name and picture'), field('Name', name), field('Picture (optional)', picture), use);
  card.append(styles, grid, custom);
  return card;
}

applyDisguise();
