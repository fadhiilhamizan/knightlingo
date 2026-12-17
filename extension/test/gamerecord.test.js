// The game record behind the review's replay, graph, PGN and Lichess link.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Chess } from 'chess.js';
import { GameRecord, evalPath } from '../src/gamerecord.js';
import { findMoves } from '../src/coach.js';

function play(record, sans) {
  const board = new Chess();
  let previous = null;
  record.observe(null, board.fen(), null);
  previous = board.fen();
  for (const san of sans) {
    board.move(san);
    record.observe(previous, board.fen(), findMoves(previous, board.fen()));
    previous = board.fen();
  }
  return board;
}

test('records the moves and writes PGN and a Lichess link', () => {
  const record = new GameRecord();
  play(record, ['e4', 'e5', 'Nf3', 'Nc6']);
  assert.equal(record.movetext(), '1. e4 e5 2. Nf3 Nc6');
  assert.equal(record.pgn(), '[Event "Duolingo chess"]\n[Site "https://www.duolingo.com"]\n[Result "*"]\n\n1. e4 e5 2. Nf3 Nc6 *\n');
  assert.equal(record.lichessUrl(), 'https://lichess.org/analysis/pgn/1._e4_e5_2._Nf3_Nc6');
  assert.equal(record.positions().length, 5);
});

test('starts over from the board after a missed move, with a FEN tag', () => {
  const record = new GameRecord();
  const board = play(record, ['e4', 'e5']);
  const gap = board.fen();
  board.move('Nf3'); board.move('Nc6'); board.move('Bc4');
  record.observe(gap, board.fen(), null); // three moves at once: not followed
  const restart = board.fen();
  board.move('Bc5');
  record.observe(restart, board.fen(), findMoves(restart, board.fen()));
  assert.equal(record.start, restart);
  assert.equal(record.movetext(), '3... Bc5');
  assert.ok(record.pgn('1-0').includes(`[FEN "${restart}"]`));
  assert.ok(record.lichessUrl().startsWith('https://lichess.org/analysis/standard/'));
});

test('scores are kept from White’s side and drawn as a graph', () => {
  const record = new GameRecord();
  play(record, ['e4', 'e5']);
  const [start, afterE4, afterE5] = record.positions();
  record.setScore(start, { cp: 30 });
  record.setScore(afterE4, { cp: -40 }); // Black to move, Black is worse
  record.setScore(afterE5, { mate: 2 });
  const evals = record.evals();
  assert.ok(evals[0] > 0 && evals[1] > 0 && evals[2] === 1);
  assert.equal(evalPath([0, null, 1], 100, 40), 'M0.0 20.0 M100.0 0.0');
});

test('gives the engine the moves to a repeated position, for Avoid draws', () => {
  const record = new GameRecord();
  const board = play(record, ['e4', 'e5', 'Nf3', 'Nf6', 'Ng1', 'Ng8', 'Nf3', 'Nf6', 'Ng1', 'Ng8']);
  assert.equal(record.occurrences(board.fen()), 3);
  const line = record.line(board.fen());
  assert.equal(line.start, new Chess().fen());
  assert.deepEqual(line.moves, ['e2e4', 'e7e5', 'g1f3', 'g8f6', 'f3g1', 'f6g8', 'g1f3', 'g8f6', 'f3g1', 'f6g8']);
  assert.equal(new GameRecord().line(board.fen()), null);
});
