// Puzzles from the player's mistakes, and the stats across games.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { puzzleFrom, addPuzzles, practiceOrder, isAnswer, puzzleCard } from '../src/puzzles.js';
import { emptyStats, addGame, statsSummary } from '../src/stats.js';

const FEN = 'rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3';
const entry = (kind, fen = FEN, opponent = false) => ({ kind, fen, opponent, uci: 'd2d3', san: 'd3', bestUci: 'b1c3', bestSan: 'Nc3', whiteBottom: true });

test('only the player’s mistakes and blunders become puzzles, once each', () => {
  assert.equal(puzzleFrom(entry('inaccuracy')), null);
  assert.equal(puzzleFrom(entry('blunder', FEN, true)), null);
  const one = puzzleFrom(entry('mistake'), 1);
  assert.deepEqual(one, { fen: FEN, best: 'b1c3', played: 'd2d3', san: 'd3', bestSan: 'Nc3', whiteBottom: true, kind: 'mistake', added: 1, solved: 0, due: 1, streak: 0 });
  const list = addPuzzles(addPuzzles([], [one]), [puzzleFrom(entry('blunder'), 2)]);
  assert.equal(list.length, 1);
  assert.equal(list[0].kind, 'blunder');
  assert.equal(addPuzzles([], Array.from({ length: 5 }, (_, i) => ({ ...one, fen: FEN + i })), 3).length, 3);
});

test('practice starts with the least solved; answers and the card', () => {
  const list = [{ fen: 'a', solved: 2 }, { fen: 'b', solved: 0 }, { fen: 'c', solved: 0 }];
  assert.deepEqual(practiceOrder(list).map((p) => p.fen), ['b', 'c', 'a']);
  const puzzle = puzzleFrom(entry('mistake'));
  assert.ok(isAnswer(puzzle, 'b1c3') && !isAnswer(puzzle, 'g1f3'));
  assert.ok(isAnswer({ best: 'e7e8q' }, 'e7e8'));
  const open = puzzleCard(puzzle, { index: 0, total: 2, selected: 'b1', tries: 0, result: null });
  assert.equal(open.title, 'Find the best move for White');
  assert.equal(open.board.clickable, true);
  assert.equal(open.board.selected, 'b1');
  const solved = puzzleCard(puzzle, { index: 0, total: 2, selected: null, tries: 0, result: 'right' });
  assert.equal(solved.board.clickable, false);
  assert.deepEqual(solved.actions.map((a) => a.id), ['puzzle-next', 'puzzle-close']);
});

test('stats add up over games', () => {
  const summary = (accuracy, mistakes) => ({ total: 20, accuracy, counts: { best: 10, good: 5, inaccuracy: 3, mistake: mistakes, blunder: 0 } });
  let stats = emptyStats();
  assert.equal(statsSummary(stats), null);
  for (let i = 0; i < 10; i++) stats = addGame(stats, summary(i < 5 ? 60 : 80, 2), i % 3 ? 'Italian Game' : 'Sicilian Defence', i);
  stats = addGame(stats, { total: 0, accuracy: null, counts: {} }, null);
  const shown = statsSummary(stats);
  assert.equal(shown.games, 10);
  assert.equal(shown.average, 70);
  assert.equal(shown.trend, 20, 'the last five games against the five before');
  assert.equal(shown.perGame, 2);
  assert.equal(shown.favourite, 'Italian Game');
  assert.equal(shown.recent.length, 10);
});
