// Settings (⚙) and step-by-step hints.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { normalize, DEFAULTS, settingsCard } from '../src/settings.js';
import { hintStep } from '../src/hint.js';
import { AutoPlay } from '../src/autoplay.js';

test('stored settings keep only known choices', () => {
  assert.deepEqual(normalize(undefined), DEFAULTS);
  const s = normalize({ engineMs: 2000, optionLines: 7, hintLevel: 'steps', textSize: '115', extra: 1 });
  assert.equal(s.engineMs, 2000);
  assert.equal(s.optionLines, 5, 'not a choice: default');
  assert.equal(s.hintLevel, 'steps');
  assert.equal(s.textSize, 100, 'a string is not the number 115');
  assert.equal('extra' in s, false);
  const card = settingsCard(s);
  const engine = card.controls.find((c) => c.key === 'engineMs');
  assert.deepEqual(engine.choices.filter((c) => c.on).map((c) => c.value), ['2000']);
});

test('a step-by-step hint names the piece, then the square, then everything', () => {
  const start = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
  const one = hintStep(start, 'g1f3', 1);
  assert.equal(one.title, 'Move your knight');
  assert.equal(one.showArrow, false);
  assert.match(one.note, /knight on g1/);
  const two = hintStep(start, 'g1f3', 2);
  assert.equal(two.title, 'Knight g1 → f3');
  assert.equal(two.showArrow, true);
  assert.equal(hintStep(start, 'g1f3', 3).step, 3);
  assert.equal(hintStep(start, 'e2e5', 1), null, 'an illegal move gives no hint');
});

test('Auto pause waits before a ready move is played', () => {
  const auto = new AutoPlay();
  auto.start(0);
  auto.delay = 1000;
  const fen = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
  const position = (seenAt) => ({ fen, whiteBottom: true, myTurn: true, seenAt, left: 0, top: 0, size: 800, selectedCell: -1, terminal: false });
  const tip = { move: 'e2e4' };
  assert.equal(auto.next(100, position(100), fen, tip, true), null, 'ready, but the pause starts');
  assert.equal(auto.next(800, position(800), fen, tip, true), null);
  assert.ok(auto.next(1200, position(1200), fen, tip, true), 'played once the pause is over');
});
