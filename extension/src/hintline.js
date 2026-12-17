// The hint's moves ahead: Stockfish's best line from the position on screen, cut to the number of
// arrows the player chose, each move numbered and marked as theirs or the opponent's.
import { Chess } from 'chess.js';

/** Arrow colours: the player's moves, the opponent's, and any capture of the player's. */
export const LINE_COLORS = { mine: '#58cc02', capture: '#ffc800', theirs: '#ff4b4b' };

/**
 * The first `count` legal moves of `variation` (space-separated UCI) played from `fen`:
 * [{n, uci, san, mine, capture, check}]. `mine` is true for the side to move in `fen`.
 */
export function lineAhead(fen, variation, count) {
  if (!fen || count < 1) return [];
  const board = new Chess(fen);
  const mover = board.turn();
  const moves = [];
  for (const uci of String(variation || '').split(' ').filter(Boolean)) {
    if (moves.length >= count) break;
    let move;
    try { move = board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }); } catch { break; }
    moves.push({ n: moves.length + 1, uci, san: move.san, mine: move.color === mover, capture: !!move.captured, check: board.inCheck() });
    if (board.isGameOver()) break;
  }
  return moves;
}

/** Where along a shaft a number disc may sit, the preferred spot first. */
export const DISC_SPOTS = [0.38, 0.62, 0.25, 0.75, 0.5];
/** A disc's radius, in cells. */
export const DISC_RADIUS = 0.17;

/**
 * The centre of each numbered arrow's disc, in move order: [{x, y}] for `segments` [{sx, sy, ex, ey}].
 * Each disc takes the first spot along its shaft that clears the discs placed before it, so earlier
 * moves keep the preferred spot; when no spot is clear it keeps the one furthest from the others.
 * Same as ArrowView.discSpots.
 */
export function discSpots(segments, cell) {
  const placed = [];
  const clearance = cell * (DISC_RADIUS * 2 + 0.04);
  for (const { sx, sy, ex, ey } of segments) {
    let best = null, bestGap = -1;
    for (const t of DISC_SPOTS) {
      const x = sx + (ex - sx) * t, y = sy + (ey - sy) * t;
      const gap = placed.reduce((min, spot) => Math.min(min, Math.hypot(spot.x - x, spot.y - y)), Infinity);
      if (gap >= clearance) { best = { x, y }; break; }
      if (gap > bestGap) { bestGap = gap; best = { x, y }; }
    }
    placed.push(best);
  }
  return placed;
}

/** The card rows that name each numbered move: ["1 · You", "Nf3"], ["2 · Opponent", "e5"], … */
export function lineRows(moves) {
  return moves.map((move) => [`${move.n} · ${move.mine ? 'You' : 'Opponent'}`, move.san]);
}
