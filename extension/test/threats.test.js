// Settings → Threats and Loose pieces.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { threatOf, looseSquares } from '../src/reasons.js';
import { markerDots } from '../src/markers.js';

test('names the opponent’s mate threat first', () => {
  // Black to move; White threatens Qxf7# (scholar's mate).
  const threat = threatOf('r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3');
  assert.deepEqual(threat, { kind: 'mate', uci: 'h5f7', text: 'Threat of checkmate: the queen on h5 takes the pawn on f7.' });
});

test('names the capture that wins the most, saying when the piece is unprotected', () => {
  // White to move; Black's knight on f6 attacks the unprotected pawn on e4.
  const fen = 'rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3';
  const threat = threatOf(fen);
  assert.equal(threat.kind, 'material');
  assert.equal(threat.uci, 'f6e4');
  assert.equal(threat.text, 'Threat: the knight on f6 takes the pawn on e4, which is unprotected.');
  assert.equal(threatOf('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1'), null, 'nothing at the start');
});

test('loose pieces of both sides, with dots in the top-right corner of their squares', () => {
  const fen = 'rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3';
  const loose = looseSquares(fen);
  assert.deepEqual(loose.map((l) => l.square), ['e4']);
  const [dot] = markerDots({ left: 0, top: 0, size: 800, whiteBottom: true }, loose, 'w');
  assert.equal(dot.color, '#ff4b4b', 'the player’s own piece is red');
  assert.ok(dot.x > 400 && dot.x < 500 && dot.y > 400 && dot.y < 430, 'e4: top-right of its square');
});
