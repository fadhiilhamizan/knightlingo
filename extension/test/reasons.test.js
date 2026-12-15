// Why a move is played: each classic idea is checked on a small position where it is the point.
// The same positions are checked in app/src/test/.../MoveReasonsTest.java.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { reasonsFor, problemsWith, MAX_REASONS } from '../src/reasons.js';

const has = (list, text) => assert.ok(list.some((t) => t.includes(text)), `expected "${text}" in:\n  ${list.join('\n  ')}`);

const CASES = [
  ['checkmate', '6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1', 'a1a8', 'Checkmate'],
  ['knight fork with check', 'r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1', 'b5c7', 'Fork'],
  ['free piece', '4k3/8/8/8/3n4/8/8/3QK3 w - - 0 1', 'd1d4', 'Wins the knight on d4 for free'],
  ['winning material', '4k3/8/8/3q4/4P3/8/8/4K3 w - - 0 1', 'e4d5', 'Wins'],
  ['pin to the king', '4k3/8/2n5/8/8/8/8/4KB2 w - - 0 1', 'f1b5', 'Pins the knight on c6 to the king'],
  ['skewer', '4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1', 'a1e1', 'Skewer'],
  ['stops a mate threat', '4r1k1/5ppp/8/8/8/8/5PPP/6K1 w - - 0 1', 'h2h3', 'Stops a checkmate threat (the rook on e8 goes to e1, mate)'],
  ['threatens mate', '6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1', 'g1f1', 'Threatens checkmate next move (the rook on d1 goes to d8, mate)'],
  ['castling', 'r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4', 'e1g1', 'Castles'],
  ['development', 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1', 'g1f3', 'Develops the knight'],
  ['centre', 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1', 'e2e4', 'centre'],
  ['passed pawn', '4k3/8/8/3P4/8/8/8/4K3 w - - 0 1', 'd5d6', 'passed pawn'],
  ['promotion', '8/3P2k1/8/8/8/8/8/4K3 w - - 0 1', 'd7d8q', 'Promotes the pawn to a queen'],
  ['escape from attack', '4k3/8/8/4p3/3N4/8/8/4K3 w - - 0 1', 'd4f3', 'out of danger'],
  ['open file', '4k3/pp4pp/8/8/8/8/PP4PP/R5K1 w - - 0 1', 'a1d1', 'open d-file'],
  ['rook to the 7th', '6k1/pp3ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1', 'd1d7', '7th rank'],
  ['out of check', '4k3/8/8/8/8/8/3q4/4K3 w - - 0 1', 'e1d2', 'out of check'],
  ['discovered check', '4k3/8/8/8/8/4N3/8/4R1K1 w - - 0 1', 'e3d5', 'Discovered check'],
  ['king activity', '8/8/8/3k4/8/8/2p5/6K1 w - - 0 1', 'g1f2', 'king'],
];

for (const [name, fen, uci, expected] of CASES) {
  test(`why: ${name}`, () => {
    const reasons = reasonsFor(fen, uci);
    has(reasons, expected);
    assert.ok(reasons.length >= 1 && reasons.length <= MAX_REASONS);
  });
}

test('a forced mate from the engine is named', () => {
  has(reasonsFor('6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1', 'a1a7', { score: { mate: 3 } }), 'forced mate in 3');
});

test('what Stockfish expects next is named when it wins something', () => {
  // 1.e4 e5 2.Nf3 Nc6 3.Bb5 a6: the line Bxc6 dxc6 Nxe5 wins the pawn on e5.
  const fen = 'r1bqkbnr/1ppp1ppp/p1n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4';
  has(reasonsFor(fen, 'b5c6', { variation: 'b5c6 d7c6 f3e5' }), 'Sets up the next move: after the pawn on d7 takes the bishop on c6, the knight on f3 takes the pawn on e5');
});

test('every move gets at least one reason', () => {
  const reasons = reasonsFor('4k3/8/8/8/8/8/8/4K3 w - - 0 1', 'e1d1', { score: { cp: 0 } });
  assert.equal(reasons.length, 1);
});

test('what a weak move gets wrong', () => {
  has(problemsWith('4k3/8/4p3/8/8/2N5/8/4K3 w - - 0 1', 'c3d5'), 'Puts the knight on d5 where it can be taken');
  has(problemsWith('1r4k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1', 'a1a5'), 'Allows checkmate: the rook on b8 goes to b1, mate');
  has(problemsWith('4k3/8/4p3/8/8/2N5/8/4K3 w - - 0 1', 'c3d5', 'e6d5'), 'Their best answer: the pawn on e6 takes the knight on d5. Wins the knight on d5 for free');
});
