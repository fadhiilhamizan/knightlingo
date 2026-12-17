// Auto-play's "Lose" goal: a move that gives the game away, to bring a rating down after games
// won with help. Pure logic; app/.../LosingMove.java is the same.
//
// Each legal move is scored by what it hands the opponent: a mate in one for them scores most,
// then the most valuable piece they can take straight after. A capture of ours counts against
// a move (it wins material back), and a move that ends the game in our favour or in a draw is
// never chosen while another exists. Ties go to the first move in chess.js order.
import { Chess } from 'chess.js';

export const PIECE_VALUES = { p: 1, n: 3, b: 3, r: 5, q: 9, k: 0 };

const MATE_FOR_THEM = 1000;
const DRAW = -500;
const WE_WIN = -10000;

/** The worst move for the side to move in {@code fen}, as UCI; null when there is none. */
export function losingMove(fen) {
  const board = new Chess(fen);
  let best = null, bestScore = -Infinity;
  for (const move of board.moves({ verbose: true })) {
    if (move.promotion && move.promotion !== 'q') continue;
    const score = giveaway(fen, move);
    if (score > bestScore) { best = move; bestScore = score; }
  }
  return best ? best.from + best.to + (best.promotion || '') : null;
}

/** How much a move hands the opponent (higher is a better way to lose). */
export function giveaway(fen, move) {
  const board = new Chess(fen);
  board.move(move);
  if (board.isCheckmate()) return WE_WIN;
  if (board.isDraw()) return DRAW;
  let score = -(move.captured ? PIECE_VALUES[move.captured] : 0) * 2;
  let gain = 0;
  for (const reply of board.moves({ verbose: true })) {
    board.move(reply);
    const mated = board.isCheckmate();
    board.undo();
    if (mated) return MATE_FOR_THEM + score;
    if (reply.captured) gain = Math.max(gain, PIECE_VALUES[reply.captured]);
  }
  // With nothing left to give, walk the king towards the middle, where it is easiest to mate.
  const to = move.piece === 'k' ? move.to : null;
  const centre = to ? -(Math.abs(to.charCodeAt(0) - 100.5) + Math.abs(Number(to[1]) - 4.5)) / 100 : 0;
  return score + gain + centre;
}
