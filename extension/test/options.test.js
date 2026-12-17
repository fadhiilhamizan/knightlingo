// The opponent's options (Hint while they think) and the MultiPV lines they come from.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseInfo, collectLines } from '../src/engine.js';
import { opponentOptions, optionsCard, parsePick } from '../src/options.js';

test('MultiPV info lines become the best few lines, each rank at full depth', () => {
  const infos = [
    'info depth 10 seldepth 12 multipv 1 score cp 30 nodes 1 pv e7e5 g1f3',
    'info depth 10 seldepth 12 multipv 2 score cp 20 nodes 1 pv c7c5 g1f3',
    'info depth 11 seldepth 13 multipv 1 score cp 35 nodes 1 pv e7e5 g1f3 b8c6',
    'info depth 11 seldepth 13 multipv 2 score cp 15 upperbound nodes 1 pv c7c5',
    'info depth 11 seldepth 13 multipv 2 score cp 18 nodes 1 pv c7c5 g1f3 d7d6',
    'info depth 6 seldepth 6 multipv 3 score cp -400 nodes 1 pv f7f6',
    'info string NNUE evaluation',
  ].map(parseInfo);
  assert.equal(infos[3], null, 'bound lines are skipped');
  const lines = collectLines(infos);
  assert.deepEqual(lines.map((l) => l.move), ['e7e5', 'c7c5'], 'the shallow third line is dropped');
  assert.deepEqual(lines[0].score, { cp: 35 });
  assert.equal(lines[1].variation, 'c7c5 g1f3 d7d6');
  assert.equal(parseInfo('info depth 5 score mate -2 pv a1a2').rank, 1, 'no multipv field: rank 1');
});

// Black to move after 1.e4: the lines are from Black's side.
const AFTER_E4 = 'rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1';

test('lists their sensible moves with your best answer, and leaves out their blunders', () => {
  const options = opponentOptions(AFTER_E4, [
    { move: 'c7c5', variation: 'c7c5 g1f3 d7d6', score: { cp: -30 } },
    { move: 'e7e5', variation: 'e7e5 g1f3 b8c6', score: { cp: -35 } },
    { move: 'g8f6', variation: 'g8f6 e4e5 f6d5', score: { cp: -60 } },
    { move: 'f7f6', variation: 'f7f6 d2d4', score: { cp: -900 } },
  ]);
  assert.deepEqual(options.map((o) => o.uci), ['c7c5', 'e7e5', 'g8f6']);
  assert.equal(options[0].words, 'Pawn c7 → c5');
  assert.equal(options[0].reply.words, 'Knight g1 → f3');
  assert.equal(options[2].reply.words, 'Pawn e4 → e5');
  assert.match(options[2].reply.reason, /pawn on e4 out of danger/, 'the answer says what it does');
  assert.equal(options[0].eval, '+0.3', 'eval from your side');
  const card = optionsCard(options);
  assert.match(card.note, /^1\. Pawn c7 → c5 \(their best\)\n {3}→ You: Knight g1 → f3/);
  assert.equal(card.title, '3 sensible moves for them');
});

test('a move that ends the game has no answer', () => {
  // White to move: Qh5xf7 is mate (scholar's mate).
  const fen = 'r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 2 3';
  const before = 'r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4';
  const options = opponentOptions(before, [{ move: 'h5f7', variation: 'h5f7', score: { mate: 1 } }]);
  assert.equal(options.length, 1);
  assert.equal(options[0].reply, null);
  assert.match(optionsCard(options).note, /ends the game/);
  assert.ok(fen);
});

test('an option button names its position, so it works on a card from the history', () => {
  const fen = 'rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1';
  const lines = [
    { move: 'e7e5', variation: 'e7e5 g1f3', score: { cp: -20 } },
    { move: 'c7c5', variation: 'c7c5 g1f3', score: { cp: -30 } },
  ];
  const options = opponentOptions(fen, lines);
  const card = optionsCard(options, fen, true, 1);
  const second = card.controls[0].choices[1];
  assert.ok(second.on);
  assert.deepEqual(parsePick(second.value), { index: 1, fen });
  assert.deepEqual(card.optionsOf, { fen, whiteBottom: true });
  assert.deepEqual(parsePick('2'), { index: 2, fen: null });
});
