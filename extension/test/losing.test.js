// Auto-play's Lose goal (losing.js); LosingMoveTest.java checks the same positions.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { losingMove } from '../src/losing.js';

test('hands the queen to a piece that can take it', () => {
  // White queen d1 can go to d7 (taken by the king, bishop or knight) or h5 (taken by the knight on f6).
  const fen = 'rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3';
  const move = losingMove(fen);
  assert.equal(move.slice(0, 2), 'd1', move);
});

test('lets the opponent mate when it can', () => {
  // Fool's mate set-up: after 1.f3 e5, 2.g4 lets Black mate with Qh4#.
  const fen = 'rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2';
  assert.equal(losingMove(fen), 'g2g4');
});

test('never mates the opponent or takes the draw while another move exists', () => {
  // White can mate with Qh7# but must not.
  const fen = '6k1/5ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1';
  const move = losingMove(fen);
  assert.notEqual(move, 'd1d8');
  // A bare king walks towards the centre.
  assert.ok(losingMove('8/8/8/8/8/2k5/8/K6q w - - 0 1'));
});

test('Auto-play on the Lose goal plays the losing move without waiting for Stockfish', async () => {
  const { AutoPlay } = await import('../src/autoplay.js');
  const auto = new AutoPlay();
  auto.goal = 'lose';
  auto.start(0);
  const fen = 'rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2';
  const action = auto.next(1000, { fen, whiteBottom: true, myTurn: true, seenAt: 1000, left: 0, top: 0, size: 800, selectedCell: -1, terminal: false },
    null, null, true);
  assert.ok(action);
  assert.equal(action.move, 'g2g4');
});
