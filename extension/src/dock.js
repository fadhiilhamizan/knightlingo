// The dock: a small card with a fixed row of labelled buttons, a status line, and a body that shows
// the hint or the grade of the last move. Lives in a shadow root so Duolingo's CSS can't touch it.
// The buttons sit on top and never move, whatever the body shows; the status line folds the body.

import { render, mount } from './dom.js';
import { miniBoard } from './miniboard.js';

const TONES = { green: '#58cc02', blue: '#1cb0f6', yellow: '#ffc800', red: '#ff4b4b', purple: '#ce82ff', subtle: '#52656d' };
const WIDTH = 296;

const CSS = `
:host { all: initial; }
.dock {
  position: fixed; z-index: 2147483647; width: ${WIDTH}px; box-sizing: border-box; padding: 10px;
  border-radius: 18px; background: rgba(19, 31, 36, .94); border: 1px solid rgba(255, 255, 255, .14);
  box-shadow: 0 10px 30px rgba(0, 0, 0, .4); color: #fff; user-select: none; touch-action: none; cursor: grab;
  font: 700 13px/1.35 "Nunito", "DIN Next Rounded", system-ui, -apple-system, "Segoe UI", sans-serif;
}
.dock.dragging { cursor: grabbing; }
.dock[hidden] { display: none; }
.bar { display: grid; grid-template-columns: repeat(4, 1fr); gap: 6px; }
button {
  all: unset; box-sizing: border-box; cursor: pointer; border-radius: 12px; text-align: center;
  transition: filter .12s, background .12s, border-color .12s;
}
button:hover { filter: brightness(1.18); }
button:active { filter: brightness(.85); }
button:focus-visible { outline: 2px solid #1cb0f6; outline-offset: 2px; }
.bar button {
  --c: #1cb0f6; height: 50px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px;
  background: #131f24; border: 2px solid #37464f; color: var(--c);
}
.bar button .icon { font-size: 18px; line-height: 1; }
.bar button .name { font-size: 11px; color: #c4d0d6; }
.bar button.on { background: var(--c); border-color: var(--c); color: #fff; }
.bar button.on .name { color: #fff; }
.bar .tip { --c: #58cc02; }
.bar .auto { --c: #1cb0f6; }
.bar .learn { --c: #ce82ff; }
.bar .review { --c: #ffc800; }
.status { display: flex; align-items: center; gap: 7px; margin-top: 10px; padding: 0 2px; cursor: pointer; }
.dot { width: 9px; height: 9px; border-radius: 50%; flex: none; }
.label { flex: 1; min-width: 0; }
.side { flex: none; padding: 2px 8px; border-radius: 99px; border: 1px solid #37464f; background: #131f24; color: #fff; font-size: 12px; }
.side .swap { color: #93a5ad; margin-left: 4px; }
.side.manual { border-color: #1cb0f6; }
.side[hidden] { display: none; }
.coords { flex: none; padding: 2px 7px; border-radius: 99px; border: 1px solid #37464f; background: #131f24; color: #93a5ad; font-size: 11px; }
.coords.on { background: #1cb0f6; border-color: #1cb0f6; color: #fff; }
.fold, .capture { color: #93a5ad; font-size: 12px; flex: none; }
.capture { all: unset; cursor: pointer; font-size: 15px; padding: 0 2px; }
.capture[hidden] { display: none; }
.body { margin-top: 8px; padding: 10px; border-radius: 12px; background: rgba(255, 255, 255, .05); }
.body[hidden] { display: none; }
.heading { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.badge { padding: 2px 8px; border-radius: 999px; font-size: 12px; color: #131f24; }
.title { font-size: 15px; }
.caption { color: #93a5ad; font-size: 11px; text-transform: uppercase; letter-spacing: .04em; margin-bottom: 4px; }
.rows { display: grid; grid-template-columns: auto 1fr; gap: 3px 10px; margin-top: 6px; font-size: 12px; }
.rows .k { color: #93a5ad; }
.rows .v { color: #fff; overflow-wrap: anywhere; }
.board { margin-top: 8px; }
.legend { display: flex; gap: 12px; margin-top: 6px; font-size: 11px; color: #c4d0d6; }
.legend i { display: inline-block; width: 14px; height: 4px; border-radius: 2px; margin-right: 5px; vertical-align: middle; }
.debug { all: unset; cursor: pointer; flex: none; font-size: 10px; padding: 1px 6px; border-radius: 99px; background: #ffc800; color: #131f24; }
.debug[hidden] { display: none; }
.note { color: #c4d0d6; font-size: 12px; margin-top: 6px; white-space: pre-line; }
.heading + .note { margin-top: 6px; }
.body > .note:first-child { margin-top: 0; }
.extra { margin-top: 10px; padding-top: 8px; border-top: 1px solid rgba(255, 255, 255, .1); }
.body > .extra:first-child { margin-top: 0; padding-top: 0; border-top: 0; }
.debugrows { margin-top: 8px; padding-top: 6px; border-top: 1px dashed #ffc800; }
.debugrows .caption { color: #ffc800; }
.body > .debugrows:first-child { margin-top: 0; padding-top: 0; border-top: 0; }
`;

export function createDock({ onTip, onAuto, onLearn, onReview, onExpand, onSwapSide, onCoords, onCapture, onDebugOff }) {
  const host = document.createElement('chess-tip-dock');
  const root = host.attachShadow({ mode: 'closed' });
  const button = (name, icon, text, title, pressed = true) => ['button', { class: name, title, 'aria-pressed': pressed ? 'false' : null },
    ['span', { class: 'icon' }, icon], ['span', { class: 'name' }, text]];
  root.append(render([
    ['style', CSS],
    ['div', { class: 'dock', hidden: true },
      ['div', { class: 'bar' },
        button('tip', '♞', 'Hint', 'Show the best move on the board · long-press to hide this panel'),
        button('auto', '▶\uFE0E', 'Auto', 'Play the best moves automatically'),
        button('learn', '🎓\uFE0E', 'Learn', 'Guess first: your moves are graded against Stockfish'),
        button('review', '📊\uFE0E', 'Review', 'Review of this game', false)],
      ['div', { class: 'status', role: 'status', title: 'Tap to fold or unfold the details' },
        ['span', { class: 'dot' }],
        ['button', { class: 'side', hidden: true, title: 'Your colour. Wrong? Click to swap sides.' }],
        ['span', { class: 'label' }, 'Open a chess match'],
        ['button', { class: 'debug', hidden: true, title: 'Debug mode saves captures to Downloads. Click to turn it off (Alt+Shift+D toggles).' }, 'DEBUG ✕'],
        ['button', { class: 'capture', hidden: true, title: 'Debug: save a capture (Alt+Shift+S)' }, '📷\uFE0E'],
        ['button', { class: 'coords', title: 'Show a–h and 1–8 on the board', 'aria-pressed': 'false' }, 'a1'],
        ['span', { class: 'fold' }, '▾']],
      ['div', { class: 'body', hidden: true }]],
  ]));
  document.documentElement.appendChild(host);
  const $ = (selector) => root.querySelector(selector);
  const dock = $('.dock'), tip = $('.tip'), auto = $('.auto'), learn = $('.learn'), review = $('.review');
  const debugChip = $('.debug'), side = $('.side'), coords = $('.coords');
  const capture = $('.capture'), status = $('.status'), dot = $('.dot'), label = $('.label'), fold = $('.fold'), body = $('.body');

  let wanted = true;
  let position = null;
  chrome.storage.local.get(['dockWanted', 'dockPosition']).then((stored) => {
    if (stored.dockWanted === false) wanted = false;
    if (stored.dockPosition) position = stored.dockPosition;
    place();
  }).catch(() => {});

  // The dock is anchored by its top-left corner, so a body that grows never moves the buttons.
  function place() {
    const height = dock.offsetHeight || 120;
    const x = position ? position.x : window.innerWidth - WIDTH - 16;
    const y = position ? position.y : 16;
    dock.style.left = Math.max(0, Math.min(window.innerWidth - WIDTH, x)) + 'px';
    dock.style.top = Math.max(0, Math.min(window.innerHeight - Math.min(height, 140), y)) + 'px';
  }
  window.addEventListener('resize', place);

  // Drag anywhere; a press that moves more than a few pixels is a drag, not a tap.
  let drag = null, suppressClick = false, holdTimer = 0;
  dock.addEventListener('pointerdown', (event) => {
    if (event.button !== 0) return;
    const rect = dock.getBoundingClientRect();
    drag = { id: event.pointerId, dx: event.clientX - rect.left, dy: event.clientY - rect.top, sx: event.clientX, sy: event.clientY, moved: false };
    suppressClick = false;
    if (tip.contains(event.composedPath()[0])) {
      holdTimer = setTimeout(() => { suppressClick = true; setWanted(false); }, 700);
    }
  });
  dock.addEventListener('pointermove', (event) => {
    if (!drag || drag.id !== event.pointerId) return;
    if (!drag.moved && Math.hypot(event.clientX - drag.sx, event.clientY - drag.sy) < 5) return;
    if (!drag.moved) { drag.moved = true; clearTimeout(holdTimer); dock.setPointerCapture(event.pointerId); dock.classList.add('dragging'); }
    position = { x: event.clientX - drag.dx, y: event.clientY - drag.dy };
    place();
  });
  const end = (event) => {
    clearTimeout(holdTimer);
    if (!drag || drag.id !== event.pointerId) return;
    if (drag.moved) {
      suppressClick = true;
      dock.classList.remove('dragging');
      chrome.storage.local.set({ dockPosition: position }).catch(() => {});
    }
    drag = null;
  };
  dock.addEventListener('pointerup', end);
  dock.addEventListener('pointercancel', end);
  const guard = (handler) => (event) => {
    event.stopPropagation();
    if (suppressClick) { suppressClick = false; event.preventDefault(); return; }
    handler();
  };
  tip.addEventListener('click', guard(onTip));
  auto.addEventListener('click', guard(onAuto));
  learn.addEventListener('click', guard(onLearn));
  review.addEventListener('click', guard(onReview));
  capture.addEventListener('click', guard(onCapture));
  debugChip.addEventListener('click', guard(onDebugOff));
  side.addEventListener('click', guard(onSwapSide));
  coords.addEventListener('click', guard(onCoords));
  status.addEventListener('click', guard(onExpand));

  function setWanted(value) {
    wanted = value;
    chrome.storage.local.set({ dockWanted: value }).catch(() => {});
    if (!value) dock.hidden = true;
  }

  const toggle = (button, on) => { button.classList.toggle('on', !!on); button.setAttribute('aria-pressed', String(!!on)); };
  let lastBody = '';

  return {
    wanted: () => wanted,
    /** Where the dock is on screen, or null while it is hidden. */
    rect: () => (dock.hidden ? null : dock.getBoundingClientRect()),
    destroy() { host.remove(); window.removeEventListener('resize', place); },
    toggleWanted: () => setWanted(!wanted),
    setDebug(on) { capture.hidden = !on; debugChip.hidden = !on; },
    setVisible(visible) {
      if (dock.hidden === !visible) return;
      dock.hidden = !visible;
      if (visible) requestAnimationFrame(place);
    },
    /**
     * view: {label, tone, card, expanded, tipOn, autoOn, learnOn}; card is null or
     * {caption?, badge?: {text, tone}, title?, note?, board?: {fen, whiteBottom, size, arrows}, legend?: [[name, color]], rows?: [[key, value]],
     * extras?: [{caption, badge, title, note}] (smaller blocks below, e.g. the opponent's last move)}.
     */
    update({ label: text, tone, side: chip, card, expanded, tipOn, autoOn, learnOn, coordsOn }) {
      toggle(coords, coordsOn);
      coords.title = coordsOn ? 'Hide the board coordinates' : 'Show a–h and 1–8 on the board';
      dot.style.background = TONES[tone] || TONES.subtle;
      side.hidden = !chip;
      const chipKey = chip ? chip.text + (chip.manual ? '!' : '') : '';
      if (side.dataset.key !== chipKey) {
        side.dataset.key = chipKey;
        if (chip) mount(side, [['span', chip.text], ['span', { class: 'swap' }, '⇄']]);
        side.classList.toggle('manual', !!(chip && chip.manual));
        side.title = chip && chip.manual ? 'Set by you. Click to swap sides again.' : 'Your colour, detected from the board. Wrong? Click to swap sides.';
      }
      if (label.textContent !== text) label.textContent = text;
      toggle(tip, tipOn);
      toggle(auto, autoOn);
      toggle(learn, learnOn);
      auto.querySelector('.icon').textContent = autoOn ? '■' : '▶︎';
      auto.querySelector('.name').textContent = autoOn ? 'Stop' : 'Auto';
      fold.hidden = !card;
      fold.textContent = expanded ? '▾' : '▸';
      // Rebuilt only when the card changes, not on every tick.
      const key = card ? JSON.stringify(card) : '';
      if (key !== lastBody) {
        lastBody = key;
        mount(body, card ? [
          card.caption && ['div', { class: 'caption' }, card.caption],
          (card.badge || card.title) && ['div', { class: 'heading' },
            card.badge && ['span', { class: 'badge', style: `background:${TONES[card.badge.tone] || TONES.subtle}` }, card.badge.text],
            card.title && ['span', { class: 'title' }, card.title]],
          card.note && ['div', { class: 'note' }, card.note],
          card.board && ['div', { class: 'board' }, miniBoard(card.board.fen, card.board)],
          card.legend && ['div', { class: 'legend' }, ...card.legend.map(([name, color]) => ['span', ['i', { style: `background:${color}` }], name])],
          card.rows && card.rows.length > 0 && ['div', { class: 'rows' }, ...card.rows.flatMap(([k, v]) => [['span', { class: 'k' }, k], ['span', { class: 'v' }, v]])],
          ...(card.extras || []).map((extra) => ['div', { class: 'extra' },
            extra.caption && ['div', { class: 'caption' }, extra.caption],
            ['div', { class: 'heading' },
              extra.badge && ['span', { class: 'badge', style: `background:${TONES[extra.badge.tone] || TONES.subtle}` }, extra.badge.text],
              extra.title && ['span', { class: 'title' }, extra.title]],
            extra.note && ['div', { class: 'note' }, extra.note]]),
          card.debug && ['div', { class: 'debugrows' }, ['div', { class: 'caption' }, 'Debug'],
            ['div', { class: 'rows' }, ...card.debug.flatMap(([k, v]) => [['span', { class: 'k' }, k], ['span', { class: 'v' }, v]])]],
        ] : null);
      }
      body.hidden = !card || !expanded;
    },
  };
}
