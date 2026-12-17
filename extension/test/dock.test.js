// The dock in a DOM (happy-dom): blocks, folding, settings, history and puzzle clicks reach the
// right callbacks. Checks structure and wiring, not looks.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { Window } from 'happy-dom';

let window, createDock, settingsCard, DEFAULTS, puzzleCard;
const NAMES = ['window', 'document', 'Node', 'Element', 'HTMLElement', 'SVGElement', 'getComputedStyle', 'requestAnimationFrame', 'chrome'];
const saved = {};

before(async () => {
  window = new Window({ width: 1280, height: 800, url: 'https://www.duolingo.com/' });
  // A closed shadow root cannot be read from outside; open it for the test.
  const attach = window.Element.prototype.attachShadow;
  window.Element.prototype.attachShadow = function attachShadow() { return attach.call(this, { mode: 'open' }); };
  for (const name of NAMES) saved[name] = globalThis[name];
  Object.assign(globalThis, {
    window, document: window.document, Node: window.Node, Element: window.Element, HTMLElement: window.HTMLElement,
    SVGElement: window.SVGElement, getComputedStyle: window.getComputedStyle.bind(window),
    requestAnimationFrame: (fn) => { fn(); return 0; },
    chrome: { storage: { local: { get: async () => ({}), set: async () => {} } } },
  });
  ({ createDock } = await import('../src/dock.js'));
  ({ settingsCard, DEFAULTS } = await import('../src/settings.js'));
  ({ puzzleCard } = await import('../src/puzzles.js'));
});

after(async () => {
  for (const name of NAMES) globalThis[name] = saved[name];
  await window.happyDOM.close();
});

function dockWith(card, extra = {}) {
  const calls = [];
  const record = (name) => (...args) => calls.push([name, ...args]);
  const callbacks = Object.fromEntries(['onTip', 'onAuto', 'onLearn', 'onReview', 'onExpand', 'onSwapSide', 'onCoords', 'onHistory',
    'onSettings', 'onSetting', 'onAction', 'onCapture', 'onDebugOff'].map((name) => [name, record(name)]));
  const dock = createDock(callbacks);
  dock.setVisible(true);
  dock.update({ label: 'Your turn', tone: 'green', card, expanded: true, tipOn: true, autoOn: false, learnOn: true, coordsOn: false, settingsOn: false, textSize: 100, ...extra });
  const root = window.document.querySelector('chess-tip-dock').shadowRoot;
  const click = (selector) => root.querySelector(selector).dispatchEvent(new window.MouseEvent('click', { bubbles: true, composed: true }));
  return { dock, root, calls, click };
}

test('every active feature keeps its own block, and the history row works', () => {
  const card = {
    caption: 'Best move', title: 'Knight g1 → f3', note: 'Why: develops a piece.', fold: { id: 'tip', folded: false },
    nav: { back: true, forward: false, text: 'Latest' },
    extras: [{ caption: 'Your last move', title: 'e4', fold: { id: 'mine', folded: true } }, { caption: 'Opening', title: 'Italian Game', note: 'Aim at f7.' }],
  };
  const { dock, root, calls, click } = dockWith(card);
  assert.equal(root.querySelectorAll('.extra').length, 2, 'both extra blocks shown');
  assert.match(root.querySelector('.body').textContent, /Knight g1 → f3[\s\S]*Your last move[\s\S]*Italian Game/);
  const heads = root.querySelectorAll('.fold-head');
  assert.equal(heads.length, 2);
  assert.equal(heads[1].getAttribute('aria-expanded'), 'false');
  click('.fold-head');
  click('.nav button[data-nav="back"]');
  assert.deepEqual(calls, [['onAction', 'fold:tip'], ['onHistory', 'back']]);
  assert.ok(root.querySelector('.nav button[data-nav="forward"]').hasAttribute('disabled'));
  dock.destroy();
});

test('settings choices send their value, and the text size scales the dock', () => {
  const { dock, root, calls, click } = dockWith(settingsCard(DEFAULTS, 3), { textSize: 130, settingsOn: true });
  assert.equal(root.querySelector('.dock').style.getPropertyValue('--k'), '1.3');
  assert.equal(root.querySelector('.body').style.maxHeight, '788px', 'the card ends above the bottom of the window and scrolls');
  assert.equal(root.querySelector('.gear').getAttribute('aria-pressed'), 'true');
  click('button[data-setting="hintLevel"][aria-pressed="false"]');
  click('button[data-action="practise"]');
  assert.deepEqual(calls, [['onSetting', 'hintLevel', 'steps'], ['onAction', 'practise']]);
  dock.destroy();
});

test('a puzzle board answers clicks on its squares', () => {
  const puzzle = { fen: 'rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3', best: 'b1c3', played: 'd2d3', san: 'd3', whiteBottom: true };
  const { dock, root, calls, click } = dockWith(puzzleCard(puzzle, { index: 0, total: 1, selected: null, tries: 0, result: null }));
  assert.equal(root.querySelectorAll('[data-action^="square:"]').length, 64);
  click('[data-action="square:b1"]');
  assert.deepEqual(calls, [['onAction', 'square:b1']]);
  dock.destroy();
});

test('the review replays the game move by move and copies the PGN', async () => {
  const { createReviewCard } = await import('../src/review.js');
  const { GameRecord } = await import('../src/gamerecord.js');
  const { findMoves } = await import('../src/coach.js');
  const { Chess } = await import('chess.js');
  const record = new GameRecord();
  const board = new Chess();
  record.observe(null, board.fen(), null);
  for (const san of ['e4', 'e5', 'Nf3']) {
    const before = board.fen();
    board.move(san);
    record.observe(before, board.fen(), findMoves(before, board.fen()));
  }
  let copied = null;
  // review.js uses the global navigator (Node's own here).
  Object.defineProperty(globalThis.navigator, 'clipboard', { configurable: true, value: { writeText: async (text) => { copied = text; } } });
  let practised = 0;
  const card = createReviewCard({ anchor: () => null, extras: () => ({ stats: null, puzzles: 2 }), onPractise: () => { practised++; } });
  const summary = { total: 0, accuracy: null, counts: {}, worst: [] };
  card.show(summary, false, null, 'Game review', record, []);
  const root = window.document.querySelector('knightlingo-review').shadowRoot;
  const where = () => root.querySelector('.replay .where').textContent;
  const press = (label) => root.querySelector(`.replay button[aria-label="${label}"]`).dispatchEvent(new window.MouseEvent('click', { bubbles: true }));
  assert.match(where(), /^2\. Nf3/, 'opens at the last move');
  press('Previous move');
  assert.match(where(), /^1… e5/);
  press('First move');
  assert.match(where(), /^Start/);
  const buttons = [...root.querySelectorAll('.tools button')];
  buttons.find((b) => b.textContent.includes('Copy PGN')).dispatchEvent(new window.MouseEvent('click', { bubbles: true }));
  await new Promise((resolve) => setTimeout(resolve, 0));
  assert.match(copied, /1\. e4 e5 2\. Nf3 \*/);
  buttons.find((b) => b.textContent.includes('Practise')).dispatchEvent(new window.MouseEvent('click', { bubbles: true }));
  assert.equal(practised, 1);
  card.destroy();
});

test('a number field sends its value with the card button, and Enter presses the main one', () => {
  const card = { caption: 'Elo goal', inputs: [{ id: 'target', label: 'Target Elo', value: '' }],
    actions: [{ id: 'elo-start', label: 'Start', primary: true }, { id: 'elo-close', label: 'Cancel' }] };
  const { dock, root, calls, click } = dockWith(card);
  const input = root.querySelector('input[data-input="target"]');
  input.value = '500';
  click('button[data-action="elo-start"]');
  input.value = '480';
  input.dispatchEvent(new window.KeyboardEvent('keydown', { key: 'Enter', bubbles: true, composed: true }));
  assert.deepEqual(calls, [['onAction', 'elo-start', { target: '500' }], ['onAction', 'elo-start', { target: '480' }]]);
  dock.destroy();
});
