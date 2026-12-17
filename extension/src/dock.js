// The dock: a small card with a fixed row of labelled buttons, a status line, and a body that shows
// the hint or the grade of the last move. Lives in a shadow root so Duolingo's CSS can't touch it.
// The buttons sit on top and never move, whatever the body shows; the status line folds the body.

import { render, mount } from './dom.js';
import { miniBoard } from './miniboard.js';
import { save, storageFailed } from './store.js';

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
.bar button .icon { font-size: calc(18px * var(--k, 1)); line-height: 1; }
.bar button .name { font-size: calc(11px * var(--k, 1)); color: #c4d0d6; }
.bar button.on { background: var(--c); border-color: var(--c); color: #fff; }
.bar button.on .name { color: #fff; }
.bar .tip { --c: #58cc02; }
.bar .auto { --c: #1cb0f6; }
.bar .learn { --c: #ce82ff; }
.bar .review { --c: #ffc800; }
.status { display: flex; align-items: center; gap: 7px; margin-top: 10px; padding: 0 2px; cursor: pointer; }
.dot { width: 9px; height: 9px; border-radius: 50%; flex: none; }
.label { flex: 1; min-width: 0; }
.side { flex: none; padding: 2px 8px; border-radius: 99px; border: 1px solid #37464f; background: #131f24; color: #fff; font-size: calc(12px * var(--k, 1)); }
.side .swap { color: #93a5ad; margin-left: 4px; }
.side.manual { border-color: #1cb0f6; }
.side[hidden] { display: none; }
.coords { flex: none; padding: 2px 7px; border-radius: 99px; border: 1px solid #37464f; background: #131f24; color: #93a5ad; font-size: calc(11px * var(--k, 1)); }
.coords.on { background: #1cb0f6; border-color: #1cb0f6; color: #fff; }
.fold, .capture { color: #93a5ad; font-size: calc(12px * var(--k, 1)); flex: none; }
.capture { all: unset; cursor: pointer; font-size: calc(15px * var(--k, 1)); padding: 0 2px; }
.capture[hidden] { display: none; }
.body { margin-top: 8px; padding: 10px; border-radius: 12px; background: rgba(255, 255, 255, .05);
  overflow-y: auto; overscroll-behavior: contain; scrollbar-width: thin; }
.body[hidden] { display: none; }
.heading { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.badge { padding: 2px 8px; border-radius: 999px; font-size: calc(12px * var(--k, 1)); color: #131f24; }
.title { font-size: calc(15px * var(--k, 1)); }
.caption { color: #93a5ad; font-size: calc(11px * var(--k, 1)); text-transform: uppercase; letter-spacing: .04em; margin-bottom: 4px; }
.rows { display: grid; grid-template-columns: auto 1fr; gap: 3px 10px; margin-top: 6px; font-size: calc(12px * var(--k, 1)); }
.rows .k { color: #93a5ad; }
.rows .v { color: #fff; overflow-wrap: anywhere; }
.board { margin-top: 8px; }
.legend { display: flex; gap: 12px; margin-top: 6px; font-size: calc(11px * var(--k, 1)); color: #c4d0d6; }
.legend i { display: inline-block; width: 14px; height: 4px; border-radius: 2px; margin-right: 5px; vertical-align: middle; }
.debug { all: unset; cursor: pointer; flex: none; font-size: calc(10px * var(--k, 1)); padding: 1px 6px; border-radius: 99px; background: #ffc800; color: #131f24; }
.debug[hidden] { display: none; }
.note { color: #c4d0d6; font-size: calc(12px * var(--k, 1)); margin-top: 6px; white-space: pre-line; }
.heading + .note { margin-top: 6px; }
.body > .note:first-child { margin-top: 0; }
.extra { margin-top: 10px; padding-top: 8px; border-top: 1px solid rgba(255, 255, 255, .1); }
.body > .extra:first-child { margin-top: 0; padding-top: 0; border-top: 0; }
.nav { display: flex; align-items: center; gap: 6px; margin: -2px 0 8px; font-size: calc(11px * var(--k, 1)); color: #93a5ad; }
.nav .text { flex: 1; min-width: 0; text-align: center; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.nav button { all: unset; cursor: pointer; padding: 1px 8px; border-radius: 99px; border: 1px solid #37464f; color: #fff; font-size: calc(12px * var(--k, 1)); }
.nav button[disabled] { opacity: .35; cursor: default; }
.nav .latest { font-size: calc(11px * var(--k, 1)); color: #1cb0f6; border-color: #1cb0f6; }
.body.past { box-shadow: inset 0 0 0 1px #ffc800; }
.fold-head { all: unset; display: block; cursor: pointer; color: #93a5ad; font-size: calc(11px * var(--k, 1)); text-transform: uppercase; letter-spacing: .04em; margin-bottom: 4px; }
.gear { all: unset; cursor: pointer; flex: none; color: #93a5ad; font-size: calc(14px * var(--k, 1)); padding: 0 2px; }
.gear.on { color: #1cb0f6; }
.controls { display: grid; gap: 8px; margin-top: 4px; }
.clabel { font-size: calc(12px * var(--k, 1)); color: #fff; margin-bottom: 3px; }
.choices { display: flex; flex-wrap: wrap; gap: 4px; }
.choice, .action { all: unset; cursor: pointer; padding: 2px 9px; border-radius: 99px; border: 1px solid #37464f; color: #c4d0d6; font-size: calc(12px * var(--k, 1)); }
.choice.on { background: #1cb0f6; border-color: #1cb0f6; color: #fff; }
.help { font-size: calc(11px * var(--k, 1)); color: #93a5ad; margin-top: 2px; }
.number { box-sizing: border-box; width: 100%; padding: 4px 8px; border-radius: 10px; border: 1px solid #37464f; background: #131f24;
  color: #fff; font: inherit; font-size: calc(14px * var(--k, 1)); }
.number:focus { outline: none; border-color: #1cb0f6; }
.actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.action { color: #fff; border-color: #1cb0f6; }
.action.primary { background: #1cb0f6; }
.debugrows { margin-top: 8px; padding-top: 6px; border-top: 1px dashed #ffc800; }
.debugrows .caption { color: #ffc800; }
.body > .debugrows:first-child { margin-top: 0; padding-top: 0; border-top: 0; }
`;

export function createDock({ onTip, onAuto, onLearn, onReview, onExpand, onSwapSide, onCoords, onHistory, onSettings, onSetting, onAction, onCapture, onDebugOff }) {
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
        ['button', { class: 'gear', title: 'Settings', 'aria-pressed': 'false' }, '⚙\uFE0E'],
        ['span', { class: 'fold' }, '▾']],
      ['div', { class: 'body', hidden: true }]],
  ]));
  document.documentElement.appendChild(host);
  const $ = (selector) => root.querySelector(selector);
  const dock = $('.dock'), tip = $('.tip'), auto = $('.auto'), learn = $('.learn'), review = $('.review');
  const debugChip = $('.debug'), side = $('.side'), coords = $('.coords'), gear = $('.gear');
  const capture = $('.capture'), status = $('.status'), dot = $('.dot'), label = $('.label'), fold = $('.fold'), body = $('.body');

  let wanted = true;
  let position = null;
  chrome.storage.local.get(['dockWanted', 'dockPosition']).then((stored) => {
    if (stored.dockWanted === false) wanted = false;
    if (stored.dockPosition) position = stored.dockPosition;
    place();
  }).catch(storageFailed('get', ['dockWanted', 'dockPosition']));

  // The dock is anchored by its top-left corner, so a body that grows never moves the buttons.
  function place() {
    const height = dock.offsetHeight || 120;
    const x = position ? position.x : window.innerWidth - WIDTH - 16;
    const y = position ? position.y : 16;
    dock.style.left = Math.max(0, Math.min(window.innerWidth - WIDTH, x)) + 'px';
    dock.style.top = Math.max(0, Math.min(window.innerHeight - Math.min(height, 140), y)) + 'px';
    fitBody();
  }
  window.addEventListener('resize', place);

  // The card never runs past the bottom of the window: it scrolls instead (big text, long settings).
  function fitBody() {
    if (body.hidden) return;
    const room = window.innerHeight - body.getBoundingClientRect().top - 12;
    body.style.maxHeight = Math.max(120, Math.floor(room)) + 'px';
  }

  // Drag anywhere; a press that moves more than a few pixels is a drag, not a tap.
  let drag = null, suppressClick = false, holdTimer = 0;
  dock.addEventListener('pointerdown', (event) => {
    if (event.button !== 0) return;
    // In a card that scrolls, a press there is for scrolling (scrollbar, touch), not for dragging.
    if (body.contains(event.composedPath()[0]) && body.scrollHeight > body.clientHeight) return;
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
      save({ dockPosition: position });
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
  gear.addEventListener('click', guard(onSettings));
  status.addEventListener('click', guard(onExpand));
  // Buttons inside the card: ‹ › and Latest (earlier cards), setting choices and card actions.
  body.addEventListener('click', (event) => {
    const target = event.composedPath().find((node) => node.dataset && (node.dataset.nav || node.dataset.setting || node.dataset.action));
    if (!target || target.hasAttribute('disabled')) return;
    const { nav, setting, value, action } = target.dataset;
    guard(() => (nav ? onHistory(nav) : setting ? onSetting(setting, JSON.parse(value)) : sendAction(action)))(event);
  });
  // Enter in a number field presses the card's main button.
  body.addEventListener('keydown', (event) => {
    event.stopPropagation(); // typing here is not for Duolingo's or our own shortcuts
    if (event.key !== 'Enter') return;
    const field = event.composedPath().find((node) => node.dataset && node.dataset.input);
    const primary = field && body.querySelector('.action.primary');
    if (primary) guard(() => sendAction(primary.dataset.action))(event);
  });
  /** A card button; a card with number fields sends their values along. */
  function sendAction(action) {
    const values = inputValues();
    if (Object.keys(values).length) onAction(action, values); else onAction(action);
  }
  /** The number fields of the card, by id. */
  function inputValues() {
    return Object.fromEntries([...body.querySelectorAll('input[data-input]')].map((input) => [input.dataset.input, input.value]));
  }

  function setWanted(value) {
    wanted = value;
    save({ dockWanted: value });
    if (!value) dock.hidden = true;
  }

  /** One block of the card: caption, badge and title, note, diagram, legend and rows. */
  const section = (card) => [
    card.fold ? ['button', { class: 'caption fold-head', 'data-action': 'fold:' + card.fold.id, 'aria-expanded': String(!card.fold.folded),
      title: card.fold.folded ? 'Show this block' : 'Fold this block to its title' }, (card.fold.folded ? '▸ ' : '▾ ') + (card.caption || '')]
      : card.caption && ['div', { class: 'caption' }, card.caption],
    (card.badge || card.title) && ['div', { class: 'heading' },
      card.badge && ['span', { class: 'badge', style: `background:${TONES[card.badge.tone] || TONES.subtle}` }, card.badge.text],
      card.title && ['span', { class: 'title' }, card.title]],
    card.note && ['div', { class: 'note' }, card.note],
    card.board && ['div', { class: 'board' }, miniBoard(card.board.fen, card.board)],
    card.legend && ['div', { class: 'legend' }, ...card.legend.map(([name, color]) => ['span', ['i', { style: `background:${color}` }], name])],
    card.rows && card.rows.length > 0 && ['div', { class: 'rows' }, ...card.rows.flatMap(([k, v]) => [['span', { class: 'k' }, k], ['span', { class: 'v' }, v]])],
    card.controls && ['div', { class: 'controls' }, ...card.controls.map((control) => ['div', { class: 'control' },
      ['div', { class: 'clabel' }, control.label],
      ['div', { class: 'choices' }, ...control.choices.map((choice) => ['button', {
        class: 'choice' + (choice.on ? ' on' : ''), 'data-setting': control.key, 'data-value': choice.value, 'aria-pressed': String(!!choice.on) }, choice.label])],
      control.help && ['div', { class: 'help' }, control.help]])],
    card.inputs && ['div', { class: 'controls' }, ...card.inputs.map((input) => ['label', { class: 'control' },
      ['div', { class: 'clabel' }, input.label],
      ['input', { class: 'number', type: 'number', inputmode: 'numeric', 'data-input': input.id, value: input.value ?? '',
        min: input.min, max: input.max, step: input.step || 1, placeholder: input.placeholder || '' }],
      input.help && ['div', { class: 'help' }, input.help]])],
    card.actions && card.actions.length > 0 && ['div', { class: 'actions' }, ...card.actions.map((action) =>
      ['button', { class: 'action' + (action.primary ? ' primary' : ''), 'data-action': action.id }, action.label])],
  ];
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
     * extras?: [card] (more blocks below, one per active feature: the opponent's options, your last move…),
     * nav?: {back, forward, text, past} (stepping through earlier cards)}.
     */
    update({ label: text, tone, side: chip, card, expanded, tipOn, autoOn, learnOn, coordsOn, settingsOn, textSize }) {
      dock.style.setProperty('--k', String((textSize || 100) / 100));
      toggle(gear, settingsOn);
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
        const nav = card && card.nav;
        body.classList.toggle('past', !!(nav && nav.past));
        mount(body, card ? [
          nav && ['div', { class: 'nav' },
            ['button', { 'data-nav': 'back', disabled: !nav.back, title: 'Earlier information' }, '‹'],
            ['span', { class: 'text' }, nav.text],
            nav.past && ['button', { class: 'latest', 'data-nav': 'live', title: 'Back to the latest information' }, 'Latest'],
            ['button', { 'data-nav': 'forward', disabled: !nav.forward, title: 'Later information' }, '›']],
          ...section(card),
          ...(card.extras || []).map((extra) => ['div', { class: 'extra' }, ...section(extra)]),
          card.debug && ['div', { class: 'debugrows' }, ['div', { class: 'caption' }, 'Debug'],
            ['div', { class: 'rows' }, ...card.debug.flatMap(([k, v]) => [['span', { class: 'k' }, k], ['span', { class: 'v' }, v]])]],
        ] : null);
      }
      body.hidden = !card || !expanded;
      fitBody();
    },
  };
}
