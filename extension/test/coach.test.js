// Learning mode: finding the player's move, grading it, and the end-of-game review.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Chess } from 'chess.js';
import { Review, findMoves, formatScore, grade, lineOf, negate, sanOf, terminalScore, verdictText, winChance } from '../src/coach.js';

const after = (fen, ...sans) => { const b = new Chess(fen); for (const s of sans) b.move(s); return b.fen(); };
const START = new Chess().fen();

test('finds the single move between two confirmed positions', () => {
  const moves = findMoves(START, after(START, 'e4'));
  assert.equal(moves.length, 1);
  assert.deepEqual([moves[0].san, moves[0].uci, moves[0].color], ['e4', 'e2e4', 'w']);
  assert.equal(moves[0].before, START);
});

test('finds both moves when the reply arrived before a frame was read', () => {
  const moves = findMoves(START, after(START, 'Nf3', 'd5'));
  assert.deepEqual(moves.map((m) => m.san), ['Nf3', 'd5']);
  assert.equal(moves[0].after, after(START, 'Nf3'));
});

test('gives up on positions more than two moves apart', () => {
  assert.equal(findMoves(START, after(START, 'e4', 'e5', 'Nf3')), null);
});

test('winning chances are symmetric and mates are certain', () => {
  assert.equal(winChance({ cp: 0 }), 0);
  assert.ok(Math.abs(winChance({ cp: 300 }) + winChance({ cp: -300 })) < 1e-12);
  assert.equal(winChance({ mate: 3 }), 1);
  assert.equal(winChance({ mate: -1 }), -1);
  assert.deepEqual(negate({ cp: 40 }), { cp: -40 });
  assert.deepEqual(negate({ mate: 2 }), { mate: -2 });
});

test('grades by the drop in winning chances', () => {
  const g = (before, afterScore, played = 'a', best = 'b') => grade({ before, after: afterScore, played, best }).kind;
  assert.equal(g({ cp: 50 }, { cp: -500 }, 'e2e4', 'e2e4'), 'best', 'the engine move is always best');
  assert.equal(g({ cp: 50 }, { cp: 45 }), 'best');
  assert.equal(g({ cp: 50 }, { cp: 0 }), 'good');
  assert.equal(g({ cp: 50 }, { cp: -20 }), 'inaccuracy');
  assert.equal(g({ cp: 50 }, { cp: -60 }), 'mistake');
  assert.equal(g({ cp: 50 }, { cp: -400 }), 'blunder');
  assert.equal(g({ mate: 2 }, { cp: 900 }), 'good', 'a big win kept is not a blunder');
  assert.equal(g({ cp: 900 }, { cp: 700 }), 'good', 'two pawns matter little when already winning');
});

test('delivering mate is graded best', () => {
  const mate = after(START, 'f3', 'e5', 'g4', 'Qh4#');
  const score = terminalScore(mate);
  assert.equal(score.won, true);
  assert.equal(grade({ before: { mate: 1 }, after: score, played: 'd8h4', best: 'd8h4' }).kind, 'best');
  assert.deepEqual(terminalScore('7k/5Q2/6K1/8/8/8/8/8 b - - 0 1'), { cp: 0 }, 'stalemate is a draw');
});

test('accuracy is 100 for a perfect move and falls with the drop', () => {
  assert.ok(grade({ before: { cp: 20 }, after: { cp: 20 }, played: 'a', best: 'b' }).accuracy > 99.9);
  const blunder = grade({ before: { cp: 20 }, after: { cp: -600 }, played: 'a', best: 'b' }).accuracy;
  assert.ok(blunder < 20, String(blunder));
});

test('formats scores for the player', () => {
  assert.equal(formatScore({ cp: 123 }), '+1.2');
  assert.equal(formatScore({ cp: -40 }), '-0.4');
  assert.equal(formatScore({ cp: 0 }), '0.0');
  assert.equal(formatScore({ mate: 3 }), '#3');
  assert.equal(formatScore({ mate: -2 }), '#-2');
});

test('names the engine move and its line in SAN', () => {
  const fen = after(START, 'e4', 'e5', 'Nf3', 'Nc6');
  assert.equal(sanOf(fen, 'f1b5'), 'Bb5');
  assert.equal(lineOf(fen, 'f1b5 a7a6 b5a4 g8f6 e1g1'), '3. Bb5 a6 4. Ba4 Nf6');
  const black = after(fen, 'Bb5');
  assert.equal(lineOf(black, 'a7a6 b5a4'), '3… a6 4. Ba4');
  assert.equal(lineOf(black, 'zz'), '');
});

test('the verdict tells the best move when the player missed it', () => {
  const text = verdictText({ kind: 'blunder', san: 'Qh5', bestSan: 'Nf3', before: { cp: 30 }, after: { cp: -350 }, line: '2. Nf3 Nc6' });
  assert.equal(text.label, '?? Blunder · Qh5');
  assert.match(text.detail, /Terbaik: Nf3 \(\+0\.3\)/);
  assert.match(text.detail, /Setelah langkahmu: -3\.5/);
  assert.equal(text.dot, 'red');
  assert.match(verdictText({ kind: 'best', san: 'Nf3', bestSan: 'Nf3', after: { cp: 30 } }).detail, /Sama dengan pilihan Stockfish/);
});

test('the review sums up accuracy, grades and the worst moves', () => {
  const review = new Review();
  const move = (san, kind, drop, accuracy) => review.add({ san, kind, drop, accuracy, bestSan: 'x', before: { cp: 0 }, after: { cp: 0 }, moveLabel: '1.' });
  move('e4', 'best', 0, 100);
  move('Qh5', 'mistake', 0.25, 40);
  move('Bc4', 'inaccuracy', 0.12, 70);
  move('Qxf7', 'blunder', 0.6, 10);
  const summary = review.summary();
  assert.equal(summary.total, 4);
  assert.equal(summary.accuracy, 55);
  assert.deepEqual(summary.counts, { best: 1, good: 0, inaccuracy: 1, mistake: 1, blunder: 1 });
  assert.deepEqual(summary.worst.map((m) => m.san), ['Qxf7', 'Qh5', 'Bc4']);
  assert.equal(new Review().summary().accuracy, null);
});
