'use strict';
// The window's shape, from the space it actually has (width and height), never from the kind of device: the one
// place every screen's layout switches (style.css reads :root[data-shape]). Approved in mockups/adaptive.
//   narrow      narrow and tall: under 600 wide, or about 9:16 under 840 · one pane, bottom tabs
//   medium      600–839 wide · side rail, list and chat side by side
//   wide        840–1599 wide · labeled sidebar, list and chat
//   very-wide   1600+ wide · more room for each pane, chat details beside the chat, text kept readable
//   short-wide  under 480 tall, 600+ wide (a phone sideways, a docked window) · side rail, slim headers
//   very-short  under 360 tall (split screen top and bottom) · extras hide first, everything still scrolls
const SHAPES = [
  {id: 'very-short', when: (w, h) => h < 360},
  {id: 'short-wide', when: (w, h) => h < 480 && w >= 600},
  {id: 'narrow', when: (w, h) => w < 600 || (h / w >= 1.6 && w < 840)},
  {id: 'medium', when: (w) => w < 840},
  {id: 'wide', when: (w) => w < 1600},
  {id: 'very-wide', when: () => true},
];

function windowShape(width = innerWidth, height = innerHeight) {
  return SHAPES.find((shape) => shape.when(width, height)).id;
}

(() => {
  const root = document.documentElement;
  let last = {width: innerWidth, height: innerHeight};
  const typing = () => {
    const field = document.activeElement;
    return !!field && (field.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(field.tagName));
  };
  const apply = () => {
    const width = innerWidth, height = innerHeight;
    // An on-screen keyboard opening makes the window shorter but not narrower: keep the layout while typing, so the
    // message box doesn't jump to another arrangement under your fingers.
    if (typing() && width === last.width && height < last.height && root.dataset.shape) return;
    last = {width, height};
    const next = windowShape(width, height);
    if (root.dataset.shape === next) return;
    // Layout changes animate gently, never on the first draw and never with Reduce motion on.
    if (root.dataset.shape) root.dataset.shapeChanging = 'true';
    root.dataset.shape = next;
    clearTimeout(apply.settle);
    apply.settle = setTimeout(() => delete root.dataset.shapeChanging, 260);
    window.dispatchEvent(new CustomEvent('fluid-shape', {detail: next}));
  };
  apply();
  addEventListener('resize', apply);
  // Folding, rotating, or a window manager snapping the window can skip the resize event in some browsers.
  screen.orientation?.addEventListener?.('change', apply);
  if (typeof ResizeObserver === 'function') new ResizeObserver(apply).observe(root);
})();
