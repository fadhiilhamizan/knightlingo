// Step-by-step hints (Settings → Hint → Step by step): the player is first told only which piece
// to move, then where it goes, then why, so they can try to find the move themselves.
// app/.../HintSteps.java is the same.
import { Chess } from 'chess.js';

const NAMES = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' };

/** The last step: the whole move with its reasons. */
export const LAST_STEP = 3;

/**
 * What a hint shows at a step: {step, piece: 'knight', from: 'g1', title, note, showArrow,
 * showFrom}. Step 1 names the piece and marks its square; step 2 adds where it goes (the arrow);
 * step 3 (and every step of a whole-move hint) is the full tip.
 */
export function hintStep(fen, uci, step) {
  let move;
  try { move = new Chess(fen).move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }); } catch { return null; }
  const piece = NAMES[move.piece];
  if (step <= 1) {
    return { step: 1, piece, from: move.from, showArrow: false, showFrom: true,
      title: `Move your ${piece}`, note: `Stockfish’s move starts with your ${piece} on ${move.from} (marked on the board). Where should it go?` };
  }
  if (step === 2) {
    return { step: 2, piece, from: move.from, showArrow: true, showFrom: true,
      title: `${piece[0].toUpperCase() + piece.slice(1)} ${move.from} → ${move.to}`, note: 'Can you see why this move is good?' };
  }
  return { step: LAST_STEP, piece, from: move.from, showArrow: true, showFrom: true };
}
