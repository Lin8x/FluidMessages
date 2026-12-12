'use strict';
// App icon concepts: each one is a standalone SVG (100×100) with its own gradients, gloss, and shadow, so it can be
// exported as-is. The page shows them large, then small on a home screen, light and dark.

const BUBBLE = 'M50 22C68 22 82 32 82 46C82 60 68 70 50 70C46 70 42 69.5 38.5 68.6C34 72.5 28 75 22 75.5C25 72 27 68.5 27.6 64.5C21.6 59.8 18 53.3 18 46C18 32 32 22 50 22Z';
const TILE = '<rect width="100" height="100" rx="22.5"/>';

// Every icon gets the tile's own lighting: a soft sheen across the top and a faint darker edge at the bottom.
function tile(id, top, bottom) {
  return `<linearGradient id="${id}bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${top}"/><stop offset="1" stop-color="${bottom}"/></linearGradient>
    <radialGradient id="${id}sheen" cx=".5" cy="-.15" r=".9"><stop offset="0" stop-color="#fff" stop-opacity=".35"/><stop offset=".6" stop-color="#fff" stop-opacity="0"/></radialGradient>
    <clipPath id="${id}clip">${TILE}</clipPath>`;
}
function tileFill(id) {
  return `<rect width="100" height="100" rx="22.5" fill="url(#${id}bg)"/><rect width="100" height="100" rx="22.5" fill="url(#${id}sheen)"/>`;
}
function shadow(id, color, y = 2.4, blur = 2.6, opacity = .35) {
  return `<filter id="${id}" x="-30%" y="-30%" width="160%" height="170%"><feDropShadow dx="0" dy="${y}" stdDeviation="${blur}" flood-color="${color}" flood-opacity="${opacity}"/></filter>`;
}

const EARLIER = [
  {
    key: 'ring', name: 'Ring and lock', line: 'A bold bubble outline, like Signal or WhatsApp, with a padlock: private on every network.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('r', '#4F9BFF', '#1449D1')}
      ${shadow('rShadow', '#0A2A80', 2, 2.4, .45)}
      <linearGradient id="rStroke" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#D6E4FF"/></linearGradient>
    </defs><g clip-path="url(#rclip)">${tileFill('r')}
      <g filter="url(#rShadow)">
        <path d="${BUBBLE}" transform="translate(50 49) scale(1.04) translate(-50 -48)" fill="none" stroke="url(#rStroke)" stroke-width="6.5" stroke-linejoin="round"/>
        <path d="M43.5 45V41.5A6.5 6.5 0 0 1 56.5 41.5V45" fill="none" stroke="url(#rStroke)" stroke-width="4" stroke-linecap="round"/>
        <rect x="39.5" y="44" width="21" height="16" rx="4" fill="url(#rStroke)"/>
      </g>
      <circle cx="50" cy="51" r="2.2" fill="#2A6AF0"/><rect x="49.1" y="51.5" width="1.8" height="4" rx=".9" fill="#2A6AF0"/>
    </g></svg>`,
  },
  {
    key: 'glass', name: 'Glass layers', line: 'A frosted glass bubble over a bright one: one conversation, every device.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('g', '#22314F', '#0A1020')}
      <linearGradient id="gBack" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5DF58A"/><stop offset="1" stop-color="#0FB848"/></linearGradient>
      <linearGradient id="gGlass" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#FFFFFF" stop-opacity=".55"/><stop offset=".55" stop-color="#BFD6FF" stop-opacity=".22"/><stop offset="1" stop-color="#9DBBFF" stop-opacity=".18"/></linearGradient>
      <linearGradient id="gRim" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".95"/><stop offset=".5" stop-color="#fff" stop-opacity=".25"/><stop offset="1" stop-color="#fff" stop-opacity=".6"/></linearGradient>
      <filter id="gBlur" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="3.2"/></filter>
      ${shadow('gShadow', '#000', 2.5, 3, .45)}
      <clipPath id="gFront"><path d="${BUBBLE}" transform="translate(-6 8) scale(.92)"/></clipPath>
    </defs><g clip-path="url(#gclip)">${tileFill('g')}
      <path d="${BUBBLE}" transform="translate(97 -2) scale(-.86 .86)" fill="url(#gBack)"/>
      <g filter="url(#gShadow)"><path d="${BUBBLE}" transform="translate(-6 8) scale(.92)" fill="#0A1020" fill-opacity=".01"/></g>
      <g clip-path="url(#gFront)"><path d="${BUBBLE}" transform="translate(97 -2) scale(-.86 .86)" fill="url(#gBack)" filter="url(#gBlur)"/></g>
      <path d="${BUBBLE}" transform="translate(-6 8) scale(.92)" fill="url(#gGlass)" stroke="url(#gRim)" stroke-width=".9"/>
    </g></svg>`,
  },
  {
    key: 'jewel', name: 'Keyhole', line: 'A glossy green bubble with a keyhole cut in, on graphite: private by default.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('j', '#3B3F47', '#121418')}
      ${shadow('jShadow', '#000', 2.6, 3, .55)}
      <linearGradient id="jBody" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#6BF58F"/><stop offset=".55" stop-color="#22C95A"/><stop offset="1" stop-color="#0E9A3F"/></linearGradient>
      <linearGradient id="jGloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".7"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
      <linearGradient id="jHole" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0B0D10"/><stop offset="1" stop-color="#2A2E35"/></linearGradient>
      <clipPath id="jBubble"><path d="${BUBBLE}" transform="translate(0 2)"/></clipPath>
    </defs><g clip-path="url(#jclip)">${tileFill('j')}
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#jBody)" filter="url(#jShadow)"/>
      <g clip-path="url(#jBubble)"><ellipse cx="50" cy="30" rx="27" ry="10" fill="url(#jGloss)"/></g>
      <circle cx="50" cy="44.5" r="6.4" fill="url(#jHole)"/><path d="M46.6 47.5H53.4L55 59.5H45Z" fill="url(#jHole)"/>
      <path d="M45 59.5H55" stroke="#8CF7A9" stroke-opacity=".7" stroke-width=".8"/>
    </g></svg>`,
  },
  {
    key: 'dots', name: 'Three colors', line: 'A dark glossy bubble on white, its dots in the green, blue, and purple of your networks.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('d', '#FFFFFF', '#E3E7EC')}
      ${shadow('dShadow', '#1B2330', 2.4, 2.8, .3)}
      <linearGradient id="dBody" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3A414C"/><stop offset="1" stop-color="#14181E"/></linearGradient>
      <linearGradient id="dGloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".28"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
      <clipPath id="dBubble"><path d="${BUBBLE}" transform="translate(0 2)"/></clipPath>
      ${[['dG', '#7CF59B', '#1FBF50'], ['dB', '#7FB6FF', '#2F6FF0'], ['dP', '#C9A2FF', '#8A4FF0']].map(([id, a, b]) =>
        `<radialGradient id="${id}" cx=".4" cy=".3" r=".75"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></radialGradient>`).join('')}
    </defs><g clip-path="url(#dclip)">${tileFill('d')}
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#dBody)" filter="url(#dShadow)"/>
      <g clip-path="url(#dBubble)"><ellipse cx="50" cy="30" rx="27" ry="9" fill="url(#dGloss)"/></g>
      <circle cx="36.5" cy="48" r="5.2" fill="url(#dG)"/><circle cx="50" cy="48" r="5.2" fill="url(#dB)"/><circle cx="63.5" cy="48" r="5.2" fill="url(#dP)"/>
    </g></svg>`,
  },
];

// The dots: green, blue, and purple, for texts, RCS, and every other network. Lit from the top left.
function dotGradients(p) {
  return [['G', '#86F7A6', '#1FBF50'], ['B', '#8CC0FF', '#2F6FF0'], ['P', '#D1AEFF', '#8A4FF0']].map(([id, a, b]) =>
    `<radialGradient id="${p}${id}" cx=".38" cy=".3" r=".8"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></radialGradient>`).join('');
}
function dots(p, r = 5.4, glow = false) {
  return [[36.5, 'G'], [50, 'B'], [63.5, 'P']].map(([x, id]) =>
    (glow ? `<circle cx="${x}" cy="48" r="${r + 1.5}" fill="url(#${p}${id})" opacity=".55" filter="url(#${p}Glow)"/>` : '') +
    `<circle cx="${x}" cy="48" r="${r}" fill="url(#${p}${id})"/><ellipse cx="${x - 1.3}" cy="${48 - r * .45}" rx="${r * .45}" ry="${r * .25}" fill="#fff" opacity=".55"/>`).join('');
}
const GRAPHITE = ['#3B3F47', '#121418'];
const gloss = (p) => `<linearGradient id="${p}Gloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
  <clipPath id="${p}Bubble"><path d="${BUBBLE}" transform="translate(0 2)"/></clipPath>`;
const glossBand = (p, opacity = 1) => `<g clip-path="url(#${p}Bubble)" opacity="${opacity}"><ellipse cx="50" cy="30" rx="27" ry="9.5" fill="url(#${p}Gloss)"/></g>`;
const glow = (p) => `<filter id="${p}Glow" x="-100%" y="-100%" width="300%" height="300%"><feGaussianBlur stdDeviation="2.4"/></filter>`;

const GRAPHITE_SET = [
  {
    key: 'pearl', name: 'Pearl', line: 'A glossy white bubble on graphite, with the three colored dots.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('a', ...GRAPHITE)}${shadow('aShadow', '#000', 2.6, 3, .55)}${dotGradients('a')}${gloss('a')}
      <linearGradient id="aBody" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#D3D9E1"/></linearGradient>
    </defs><g clip-path="url(#aclip)">${tileFill('a')}
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#aBody)" filter="url(#aShadow)"/>${dots('a')}
    </g></svg>`,
  },
  {
    key: 'smoke', name: 'Smoked glass', line: 'A dark glass bubble catching the light, its dots glowing softly.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('b', '#2E3138', '#0B0C0F')}${shadow('bShadow', '#000', 2.6, 3, .6)}${dotGradients('b')}${gloss('b')}${glow('b')}
      <linearGradient id="bBody" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#555B67"/><stop offset="1" stop-color="#22252B"/></linearGradient>
      <linearGradient id="bRim" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".75"/><stop offset=".5" stop-color="#fff" stop-opacity=".08"/><stop offset="1" stop-color="#fff" stop-opacity=".3"/></linearGradient>
    </defs><g clip-path="url(#bclip)">${tileFill('b')}
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#bBody)" stroke="url(#bRim)" stroke-width="1" filter="url(#bShadow)"/>${glossBand('b', .55)}${dots('b', 5.4, true)}
    </g></svg>`,
  },
  {
    key: 'silver', name: 'Silver ring', line: 'A bold silver outline, like Signal or WhatsApp, around the three dots.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('c', ...GRAPHITE)}${shadow('cShadow', '#000', 2, 2.4, .6)}${dotGradients('c')}${glow('c')}
      <linearGradient id="cRing" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset=".55" stop-color="#C9CED6"/><stop offset="1" stop-color="#8E959F"/></linearGradient>
    </defs><g clip-path="url(#cclip)">${tileFill('c')}
      <path d="${BUBBLE}" transform="translate(50 50) scale(.93) translate(-50 -48)" fill="none" stroke="url(#cRing)" stroke-width="6.5" stroke-linejoin="round" filter="url(#cShadow)"/>${dots('c', 5.2, true)}
    </g></svg>`,
  },
  {
    key: 'spectrum', name: 'Spectrum', line: 'The bubble itself runs green to blue to purple, with white dots.',
    svg: `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile('d2', ...GRAPHITE)}${shadow('d2Shadow', '#000', 2.6, 3, .55)}${gloss('d2')}
      <linearGradient id="d2Body" x1="0" y1="0" x2="1" y2=".35"><stop offset="0" stop-color="#2FD565"/><stop offset=".5" stop-color="#2F7BF5"/><stop offset="1" stop-color="#9255F2"/></linearGradient>
      <linearGradient id="d2Shade" x1="0" y1="0" x2="0" y2="1"><stop offset=".45" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".22"/></linearGradient>
    </defs><g clip-path="url(#d2clip)">${tileFill('d2')}
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#d2Body)" filter="url(#d2Shadow)"/>
      <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#d2Shade)"/>${glossBand('d2', .8)}
      ${[36.5, 50, 63.5].map((x) => `<circle cx="${x}" cy="48" r="4.8" fill="#fff"/>`).join('')}
    </g></svg>`,
  },
];

// One accent on black: Apple-style blue or green, as a glossy bubble, as the dots, or as a bold outline.
const ACCENTS = {
  blue: {name: 'Blue', light: '#6CB8FF', mid: '#0A84FF', dark: '#0058C9'},
  green: {name: 'Green', light: '#74F297', mid: '#30D158', dark: '#14963A'},
};
function accentBubble(p, a) {
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...GRAPHITE)}${shadow(p + 'Shadow', '#000', 2.6, 3, .55)}${gloss(p)}
    <linearGradient id="${p}Body" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a.light}"/><stop offset=".55" stop-color="${a.mid}"/><stop offset="1" stop-color="${a.dark}"/></linearGradient>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#${p}Body)" filter="url(#${p}Shadow)"/>${glossBand(p, .85)}
    ${[36.5, 50, 63.5].map((x) => `<circle cx="${x}" cy="48" r="4.8" fill="#fff"/>`).join('')}
  </g></svg>`;
}
function accentDots(p, a) {
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...GRAPHITE)}${shadow(p + 'Shadow', '#000', 2.6, 3, .55)}
    <linearGradient id="${p}Body" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset="1" stop-color="#D3D9E1"/></linearGradient>
    <radialGradient id="${p}Dot" cx=".38" cy=".3" r=".8"><stop offset="0" stop-color="${a.light}"/><stop offset="1" stop-color="${a.dark}"/></radialGradient>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="translate(0 2)" fill="url(#${p}Body)" filter="url(#${p}Shadow)"/>
    ${[36.5, 50, 63.5].map((x) => `<circle cx="${x}" cy="48" r="5.4" fill="url(#${p}Dot)"/><ellipse cx="${x - 1.3}" cy="45.6" rx="2.4" ry="1.35" fill="#fff" opacity=".55"/>`).join('')}
  </g></svg>`;
}
function accentRing(p, a) {
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...GRAPHITE)}${shadow(p + 'Shadow', '#000', 2, 2.4, .6)}
    <linearGradient id="${p}Ring" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a.light}"/><stop offset=".5" stop-color="${a.mid}"/><stop offset="1" stop-color="${a.dark}"/></linearGradient>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="translate(50 50) scale(.93) translate(-50 -48)" fill="none" stroke="url(#${p}Ring)" stroke-width="6.5" stroke-linejoin="round" filter="url(#${p}Shadow)"/>
    ${[36.5, 50, 63.5].map((x) => `<circle cx="${x}" cy="48" r="4.8" fill="#fff"/>`).join('')}
  </g></svg>`;
}
const ACCENT_SET = [
  {key: 'blue-bubble', name: 'Blue bubble', line: 'A glossy blue bubble with white dots.', svg: accentBubble('eb', ACCENTS.blue)},
  {key: 'green-bubble', name: 'Green bubble', line: 'A glossy green bubble with white dots.', svg: accentBubble('eg', ACCENTS.green)},
  {key: 'blue-dots', name: 'Blue dots', line: 'A white bubble with blue dots.', svg: accentDots('fb', ACCENTS.blue)},
  {key: 'green-dots', name: 'Green dots', line: 'A white bubble with green dots.', svg: accentDots('fg', ACCENTS.green)},
  {key: 'blue-ring', name: 'Blue ring', line: 'A bold blue outline with white dots.', svg: accentRing('hb', ACCENTS.blue)},
  {key: 'green-ring', name: 'Green ring', line: 'A bold green outline with white dots.', svg: accentRing('hg', ACCENTS.green)},
];

// No dots or rings: one plain bubble, the way the best messaging icons do it. Dark mode is a black tile with the
// bubble in the color; light mode flips it, a color tile with the bubble in black or white.
const SINGLE = 'translate(0 2)';
// Two bubbles, a conversation: the back one turned the other way, up and to the right.
const BACK = 'translate(100 -1) scale(-.8 .8)', FRONT = 'translate(-5 15) scale(.86)';
function bodyGradient(id, a) {
  return `<linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a.light}"/><stop offset=".55" stop-color="${a.mid}"/><stop offset="1" stop-color="${a.dark}"/></linearGradient>`;
}
const INK = {light: '#4A505A', mid: '#22262C', dark: '#0E1013'}, PAPER = {light: '#FFFFFF', mid: '#F4F6F8', dark: '#D5DBE3'};
function plain(p, tileColors, bubble, glossOpacity = .85) {
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...tileColors)}${shadow(p + 'Shadow', '#000', 2.6, 3, .5)}${gloss(p)}${bodyGradient(p + 'Body', bubble)}
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="${SINGLE}" fill="url(#${p}Body)" filter="url(#${p}Shadow)"/>${glossBand(p, glossOpacity)}
  </g></svg>`;
}
function pair(p, tileColors, back, front) {
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...tileColors)}${shadow(p + 'Shadow', '#000', 2.2, 2.6, .5)}${bodyGradient(p + 'Back', back)}${bodyGradient(p + 'Front', front)}
    <linearGradient id="${p}Gloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".5"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
    <clipPath id="${p}FrontClip"><path d="${BUBBLE}" transform="${FRONT}"/></clipPath><clipPath id="${p}BackClip"><path d="${BUBBLE}" transform="${BACK}"/></clipPath>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="${BACK}" fill="url(#${p}Back)" filter="url(#${p}Shadow)"/>
    <g clip-path="url(#${p}BackClip)"><ellipse cx="57" cy="22" rx="22" ry="7.5" fill="url(#${p}Gloss)" opacity=".7"/></g>
    <path d="${BUBBLE}" transform="${FRONT}" fill="url(#${p}Front)" filter="url(#${p}Shadow)"/>
    <g clip-path="url(#${p}FrontClip)"><ellipse cx="38" cy="38" rx="23" ry="8" fill="url(#${p}Gloss)" opacity=".8"/></g>
  </g></svg>`;
}
const BLUE_TILE = ['#3E9BFF', '#0060D6'], GREEN_TILE = ['#4CE37A', '#12A23F'];
const SPECTRUM_BUBBLE = {light: '#4FE38A', mid: '#1AA7E8', dark: '#0A6BF0'};

const PLAIN_SET = [
  {key: 'blue-dark', name: 'Blue, dark', line: 'A blue bubble on black, like Apple’s dark mode icons.', svg: plain('ka', GRAPHITE, ACCENTS.blue)},
  {key: 'green-dark', name: 'Green, dark', line: 'A green bubble on black.', svg: plain('kb', GRAPHITE, ACCENTS.green)},
  {key: 'pair-dark', name: 'Green and blue, dark', line: 'Two bubbles, your texts and RCS, in conversation.', svg: pair('kc', GRAPHITE, ACCENTS.green, ACCENTS.blue)},
  {key: 'fade-dark', name: 'Green to blue, dark', line: 'One bubble that turns from green to blue.', svg: plain('kd', GRAPHITE, SPECTRUM_BUBBLE)},
  {key: 'blue-ink', name: 'Black on blue', line: 'Flipped: a black bubble on a blue tile.', svg: plain('la', BLUE_TILE, INK, .35)},
  {key: 'green-ink', name: 'Black on green', line: 'Flipped: a black bubble on a green tile.', svg: plain('lb', GREEN_TILE, INK, .35)},
  {key: 'blue-paper', name: 'White on blue', line: 'The light-mode partner of Blue, dark.', svg: plain('lc', BLUE_TILE, PAPER, 0)},
  {key: 'pair-paper', name: 'Ink and paper, on blue', line: 'The two bubbles flipped: black behind, white in front.', svg: pair('ld', BLUE_TILE, INK, PAPER)},
];

// White on blue (light) and Blue, dark (dark), each made our own with one change to the bubble's outline.
// Light: blue tile, white bubble, black accent. Dark: black tile, blue bubble, white accent.
const MODES = {
  light: {tile: BLUE_TILE, body: PAPER, accent: INK, gloss: 0},
  dark: {tile: GRAPHITE, body: ACCENTS.blue, accent: PAPER, gloss: .85},
};
// A squarer bubble with its tail on the right.
const SQUARE = 'M33 24H67A15 15 0 0 1 82 39V51A15 15 0 0 1 71.5 65.3L77 75.5L60.5 66H33A15 15 0 0 1 18 51V39A15 15 0 0 1 33 24Z';
function shaped(p, mode, {path = BUBBLE, transform = SINGLE, peek = false, bite = false}) {
  const m = MODES[mode];
  const bodyFill = bite ? `url(#${p}Body)` : `url(#${p}Body)`;
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...m.tile)}${shadow(p + 'Shadow', '#000', 2.4, 2.8, .45)}${bodyGradient(p + 'Body', m.body)}${bodyGradient(p + 'Accent', m.accent)}
    <linearGradient id="${p}Gloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
    <clipPath id="${p}Bubble"><path d="${path}" transform="${transform}"/></clipPath>
    <mask id="${p}Bite" maskUnits="userSpaceOnUse" x="0" y="0" width="100" height="100"><rect width="100" height="100" fill="#fff"/><circle cx="77" cy="27" r="15.5" fill="#000"/></mask>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    ${peek ? `<path d="${BUBBLE}" transform="translate(98 1) scale(-.5 .5)" fill="url(#${p}Accent)" filter="url(#${p}Shadow)"/>` : ''}
    <g ${bite ? `mask="url(#${p}Bite)"` : ''}>
      <path d="${path}" transform="${transform}" fill="${bodyFill}" filter="url(#${p}Shadow)"/>
      <g clip-path="url(#${p}Bubble)" opacity="${m.gloss}"><ellipse cx="48" cy="${peek ? 38 : 30}" rx="27" ry="9.5" fill="url(#${p}Gloss)"/></g>
    </g>
    ${bite ? `<circle cx="77" cy="27" r="9" fill="url(#${p}Accent)" filter="url(#${p}Shadow)"/>` : ''}
  </g></svg>`;
}
const PEEK = {transform: 'translate(-4 12) scale(.9)', peek: true};
const DISTINCT_SET = [
  {key: 'peek-light', name: 'Peek, light', line: 'A small black bubble peeks out from behind the white one.', svg: shaped('ma', 'light', PEEK)},
  {key: 'square-light', name: 'Squarer, light', line: 'A rounded-square bubble, tail on the right.', svg: shaped('mb', 'light', {path: SQUARE})},
  {key: 'bite-light', name: 'Bite, light', line: 'A small round reply tucked into a bite of the bubble.', svg: shaped('mc', 'light', {bite: true})},
  {key: 'peek-dark', name: 'Peek, dark', line: 'The same, for dark mode: blue in front, white behind.', svg: shaped('md', 'dark', PEEK)},
  {key: 'square-dark', name: 'Squarer, dark', line: 'The squarer bubble in blue on black.', svg: shaped('me', 'dark', {path: SQUARE})},
  {key: 'bite-dark', name: 'Bite, dark', line: 'The bite in blue, with a white reply.', svg: shaped('mf', 'dark', {bite: true})},
];

// A symbol cut into the bubble, the way WhatsApp puts a phone in its: privacy, openness, or every network.
// The cut shows the tile's color: blue in light mode, black in dark mode.
const CUT = {light: '#1673EC', dark: '#16181C'};
const SYMBOLS = {
  keyhole: (c) => `<circle cx="50" cy="43.5" r="6.6" fill="${c}"/><path d="M46.4 46.5H53.6L55.4 58.5H44.6Z" fill="${c}"/>`,
  shield: (c, body) => `<path d="M50 33.5L61.5 37.6V46.2C61.5 53.2 56.6 57.8 50 60.5C43.4 57.8 38.5 53.2 38.5 46.2V37.6Z" fill="${c}"/>
    <path d="M44.6 47.2L48.6 51.1L55.8 43.4" fill="none" stroke="${body}" stroke-width="2.9" stroke-linecap="round" stroke-linejoin="round"/>`,
  network: (c) => `<path d="M50 37.5L40 55M50 37.5L60 55M40 55H60" stroke="${c}" stroke-width="2.9" stroke-linecap="round"/>
    <circle cx="50" cy="37.5" r="5" fill="${c}"/><circle cx="40" cy="55" r="5" fill="${c}"/><circle cx="60" cy="55" r="5" fill="${c}"/>`,
  globe: (c) => `<g fill="none" stroke="${c}" stroke-width="2.8"><circle cx="50" cy="47" r="11.5"/><ellipse cx="50" cy="47" rx="5" ry="11.5"/><path d="M38.5 47H61.5M40.5 40.5H59.5M40.5 53.5H59.5"/></g>`,
};
function symbol(p, mode, name) {
  const m = MODES[mode];
  const body = mode === 'light' ? '#FFFFFF' : '#0A84FF';
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...m.tile)}${shadow(p + 'Shadow', '#000', 2.4, 2.8, .45)}${bodyGradient(p + 'Body', m.body)}
    <linearGradient id="${p}Gloss" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
    <clipPath id="${p}Bubble"><path d="${BUBBLE}" transform="${SINGLE}"/></clipPath>
  </defs><g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="${SINGLE}" fill="url(#${p}Body)" filter="url(#${p}Shadow)"/>
    <g clip-path="url(#${p}Bubble)" opacity="${m.gloss}"><ellipse cx="48" cy="30" rx="27" ry="9.5" fill="url(#${p}Gloss)"/></g>
    ${SYMBOLS[name](CUT[mode], body)}
  </g></svg>`;
}
// Simpler marks, the way open-source and security apps draw theirs: one plain shape, thick lines, no fine detail.
Object.assign(SYMBOLS, {
  rings: (c) => `<g fill="none" stroke="${c}" stroke-width="3.6"><circle cx="44" cy="47" r="8.5"/><circle cx="56" cy="47" r="8.5"/></g>`,
  asterisk: (c) => `<g stroke="${c}" stroke-width="4.4" stroke-linecap="round"><path d="M50 36V58"/><path d="M40.5 41.5L59.5 52.5"/><path d="M40.5 52.5L59.5 41.5"/></g>`,
  eyeoff: (c, body) => `<path d="M37 47.5Q50 34.5 63 47.5Q50 60.5 37 47.5Z" fill="none" stroke="${c}" stroke-width="3.4" stroke-linejoin="round"/>
    <circle cx="50" cy="47.5" r="4.4" fill="${c}"/><path d="M39.5 37L60.5 58" stroke="${body}" stroke-width="7.5" stroke-linecap="round"/>
    <path d="M39.5 37L60.5 58" stroke="${c}" stroke-width="3.4" stroke-linecap="round"/>`,
});
const SIMPLE_SET = [
  {key: 'keyhole-light', name: 'Keyhole', line: 'Private: your messages are yours.', svg: symbol('pa', 'light', 'keyhole')},
  {key: 'rings-light', name: 'Two rings', line: 'Works with others: every network, overlapping.', svg: symbol('pb', 'light', 'rings')},
  {key: 'asterisk-light', name: 'Asterisk', line: 'Open: any network, like a wildcard.', svg: symbol('pc', 'light', 'asterisk')},
  {key: 'eyeoff-light', name: 'Unseen', line: 'Private: no one else is watching.', svg: symbol('pd', 'light', 'eyeoff')},
  {key: 'keyhole-dark', name: 'Keyhole, dark', line: 'Dark mode.', svg: symbol('pe', 'dark', 'keyhole')},
  {key: 'rings-dark', name: 'Two rings, dark', line: 'Dark mode.', svg: symbol('pf', 'dark', 'rings')},
  {key: 'asterisk-dark', name: 'Asterisk, dark', line: 'Dark mode.', svg: symbol('pg', 'dark', 'asterisk')},
  {key: 'eyeoff-dark', name: 'Unseen, dark', line: 'Dark mode.', svg: symbol('ph', 'dark', 'eyeoff')},
];

// Directions from what popular messaging, privacy, and open-source apps do.
Object.assign(SYMBOLS, {
  // A letter as the mark (Mastodon, Session, Wire): the F of FluidMessages.
  monogram: (c) => `<path d="M43.5 34.5H59Q60.5 34.5 60.5 36V39.5Q60.5 41 59 41H50.5V44.5H56.5Q58 44.5 58 46V49Q58 50.5 56.5 50.5H50.5V58Q50.5 59.5 49 59.5H45Q43.5 59.5 43.5 58V36Q43.5 34.5 45 34.5Z" fill="${c}"/>`,
});
// Two bubbles talking (WeChat, Delta Chat), see-through where they overlap.
function overlap(p, mode) {
  const m = MODES[mode];
  const back = mode === 'light' ? PAPER : ACCENTS.green, front = mode === 'light' ? PAPER : ACCENTS.blue;
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...m.tile)}${shadow(p + 'Shadow', '#000', 2.2, 2.6, .4)}${bodyGradient(p + 'Back', back)}${bodyGradient(p + 'Front', front)}</defs>
  <g clip-path="url(#${p}clip)">${tileFill(p)}
    <path d="${BUBBLE}" transform="${BACK}" fill="url(#${p}Back)" opacity="${mode === 'light' ? .55 : 1}" filter="url(#${p}Shadow)"/>
    <path d="${BUBBLE}" transform="${FRONT}" fill="url(#${p}Front)" opacity=".86" filter="url(#${p}Shadow)"/>
  </g></svg>`;
}
// A mark built from colored pieces (Slack, Element): the bubble in three bands, one per kind of network.
function pieces(p, mode) {
  const tileColors = mode === 'light' ? ['#FFFFFF', '#E4E8EE'] : GRAPHITE;
  const gap = mode === 'light' ? '#F2F4F7' : '#1E2126';
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...tileColors)}${shadow(p + 'Shadow', '#000', 2.4, 2.8, mode === 'light' ? .25 : .5)}
    ${bodyGradient(p + 'G', ACCENTS.green)}${bodyGradient(p + 'B', ACCENTS.blue)}${bodyGradient(p + 'P', {light: '#C59BFF', mid: '#9B5CF6', dark: '#6D2FD6'})}
    <clipPath id="${p}Bubble"><path d="${BUBBLE}" transform="${SINGLE}"/></clipPath></defs>
  <g clip-path="url(#${p}clip)">${tileFill(p)}
    <g filter="url(#${p}Shadow)"><g clip-path="url(#${p}Bubble)">
      <rect x="0" y="0" width="40" height="100" fill="url(#${p}G)"/><rect x="40" y="0" width="21" height="100" fill="url(#${p}B)"/><rect x="61" y="0" width="40" height="100" fill="url(#${p}P)"/>
      <path d="M40 0V100M61 0V100" stroke="${gap}" stroke-width="2.6"/>
    </g></g>
  </g></svg>`;
}
// An object instead of a bubble (Telegram, Tor, Bitwarden): a key whose bow is a speech bubble.
function bubbleKey(p, mode) {
  const m = MODES[mode];
  const hole = CUT[mode];
  return `<svg viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg"><defs>${tile(p, ...m.tile)}${shadow(p + 'Shadow', '#000', 2.4, 2.8, .45)}${bodyGradient(p + 'Body', m.body)}</defs>
  <g clip-path="url(#${p}clip)">${tileFill(p)}
    <g fill="url(#${p}Body)" filter="url(#${p}Shadow)">
      <path d="${BUBBLE}" transform="translate(10.5 12) scale(.62)"/>
      <path d="M45.5 49.5L49.5 45.5L74.5 70.5Q76 72 74.5 73.5L73.5 74.5Q72 76 70.5 74.5Z"/>
      <path d="M62 58L66.5 53.5L71 58L66.5 62.5Z"/><path d="M68.5 64.5L73 60L76 63L71.5 67.5Z"/>
    </g>
    <circle cx="41.5" cy="40.5" r="4.6" fill="${hole}"/>
  </g></svg>`;
}
const IDEAS_SET = [
  {key: 'keyhole-ref', name: 'Keyhole', line: 'For comparison: a glyph in the bubble, like WhatsApp’s phone.', svg: symbol('qa', 'light', 'keyhole')},
  {key: 'monogram-light', name: 'F in a bubble', line: 'A letter as the mark, like Mastodon or Session: the F of FluidMessages.', svg: symbol('qb', 'light', 'monogram')},
  {key: 'overlap-light', name: 'Two bubbles', line: 'Two bubbles talking, like WeChat or Delta Chat.', svg: overlap('qc', 'light')},
  {key: 'key-light', name: 'Bubble key', line: 'An object instead of a bubble, like Telegram’s plane: a key with a bubble for a handle.', svg: bubbleKey('qd', 'light')},
  {key: 'pieces-light', name: 'Three pieces', line: 'Built from colored pieces, like Slack or Element: one band per kind of network.', svg: pieces('qe', 'light')},
  {key: 'monogram-dark', name: 'F in a bubble, dark', line: 'Dark mode.', svg: symbol('qf', 'dark', 'monogram')},
  {key: 'overlap-dark', name: 'Two bubbles, dark', line: 'Dark mode: green behind, blue in front.', svg: overlap('qg', 'dark')},
  {key: 'key-dark', name: 'Bubble key, dark', line: 'Dark mode.', svg: bubbleKey('qh', 'dark')},
];

// Approved: Keyhole, white on blue, with its dark-mode partner. art/app-icon holds the masters.
const ICONS = [
  {key: 'keyhole', name: 'Keyhole', line: 'The app icon: a white bubble with a keyhole, on blue.', svg: symbol('za', 'light', 'keyhole')},
  {key: 'keyhole-dark', name: 'Keyhole, dark', line: 'Its dark-mode partner: a blue bubble on black.', svg: symbol('zb', 'dark', 'keyhole')},
];

// Fictional neighbours for the home screen, plain colored tiles so the concepts are what stands out.
const NEIGHBOURS = [['Notes', '#FFD54A'], ['Maps', '#5AC8FA'], ['Photos', '#FF7AA2'], ['Clock', '#2C2C2E'], ['Files', '#4A90E2'], ['Music', '#FF3B5C']];

function card(icon) {
  const item = document.createElement('figure');
  item.className = 'concept';
  item.innerHTML = `<div class="big">${icon.svg}</div><figcaption><strong>${icon.name}</strong><span>${icon.line}</span></figcaption>`;
  return item;
}

function homeScreen(dark) {
  const screen = document.createElement('div');
  screen.className = 'home ' + (dark ? 'dark' : 'light');
  const apps = [...ICONS.map((icon) => [icon.name, icon.svg]), ...NEIGHBOURS.map(([name, color]) =>
    [name, `<svg viewBox="0 0 100 100"><rect width="100" height="100" rx="22.5" fill="${color}"/></svg>`])];
  for (const [name, svg] of apps) {
    const app = document.createElement('div');
    app.className = 'app';
    app.innerHTML = svg + `<span>${name}</span>`;
    screen.append(app);
  }
  return screen;
}

document.getElementById('concepts').append(...ICONS.map(card));
const homes = document.getElementById('homes');
homes.append(homeScreen(false), homeScreen(true));
