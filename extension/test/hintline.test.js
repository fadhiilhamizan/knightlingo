// The hint's moves ahead (hintline.js) and their numbered arrows (arrow.js).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Window } from 'happy-dom';
import { lineAhead, lineRows, LINE_COLORS } from '../src/hintline.js';

const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

test('numbers the best line and marks whose move each is', () => {
  const moves = lineAhead(START, 'e2e4 e7e5 g1f3 b8c6 f1b5', 3);
  assert.deepEqual(moves.map((m) => [m.n, m.san, m.mine]), [[1, 'e4', true], [2, 'e5', false], [3, 'Nf3', true]]);
  assert.deepEqual(lineRows(moves), [['1 · You', 'e4'], ['2 · Opponent', 'e5'], ['3 · You', 'Nf3']]);
  // Black to move: Black's moves are the player's.
  const black = lineAhead('rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1', 'e7e5 g1f3', 4);
  assert.deepEqual(black.map((m) => m.mine), [true, false]);
});

test('stops at an illegal move, at the end of the game, and at the count', () => {
  assert.equal(lineAhead(START, 'e2e4 e2e4 g1f3', 5).length, 1);
  const mate = lineAhead('rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2', 'd8h4 a2a3', 4);
  assert.deepEqual(mate.map((m) => [m.san, m.check]), [['Qh4#', true]]);
  assert.equal(lineAhead(START, 'e2e4 e7e5', 1).length, 1);
  assert.deepEqual(lineAhead(START, '', 3), []);
});

test('the arrow draws each move ahead, numbered, in the colour of whose move it is', async () => {
  const window = new Window({ width: 800, height: 800 });
  const saved = { document: globalThis.document };
  globalThis.document = window.document;
  try {
    const { createArrow } = await import('../src/arrow.js');
    const arrow = createArrow();
    const board = { left: 0, top: 0, size: 800, whiteBottom: true };
    const line = lineAhead(START, 'e2e4 e7e5 g1f3', 3);
    arrow.update({ board, tip: { move: 'e2e4', capture: false }, line });
    const svg = window.document.querySelector('[data-knightlingo="arrow"]');
    assert.deepEqual([...svg.querySelectorAll('text')].map((t) => t.textContent).sort(), ['1', '2', '3']);
    assert.ok([...svg.querySelectorAll('polygon')].some((p) => p.getAttribute('fill') === LINE_COLORS.theirs), 'the reply is red');
    arrow.update({ board, tip: { move: 'e2e4', capture: false }, line: line.slice(0, 1) });
    assert.equal(svg.querySelectorAll('text').length, 0, 'one arrow has no number');
    assert.equal(svg.querySelectorAll('polygon').length, 1);
    arrow.destroy();
  } finally {
    globalThis.document = saved.document;
    await window.happyDOM.close();
  }
});
