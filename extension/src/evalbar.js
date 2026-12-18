// The eval bar (Settings → Eval bar, #B7): a thin bar beside the board, split where Stockfish puts
// the game: the player's colour fills from their end of the board. Pointer events pass through.
import { winChance } from './coach.js';

export function createEvalBar() {
  const host = document.createElement('div');
  host.setAttribute('data-knightlingo', 'evalbar'); // found and cleared by a newer copy (instance.js)
  host.setAttribute('aria-hidden', 'true');
  Object.assign(host.style, { position: 'fixed', pointerEvents: 'none', zIndex: '2147483645', display: 'none',
    background: '#131f24', border: '1px solid #37464f', borderRadius: '4px', overflow: 'hidden', boxSizing: 'border-box' });
  const white = document.createElement('div');
  Object.assign(white.style, { position: 'absolute', left: '0', right: '0', background: '#f1f1f1', transition: 'height .45s ease, top .45s ease, width .45s ease, left .45s ease' });
  host.append(white);
  document.documentElement.appendChild(host);
  return {
    destroy() { host.remove(); },
    /** board {left, top, size, whiteBottom} and {score, turn} (score from the side to move), or null to hide. */
    update(board, evaluation) {
      if (!board || !evaluation || !evaluation.score) { host.style.display = 'none'; return; }
      const width = Math.max(8, Math.round(board.size / 40));
      const room = board.left >= width + 6;
      Object.assign(host.style, room
        ? { display: '', left: `${board.left - width - 4}px`, top: `${board.top}px`, width: `${width}px`, height: `${board.size}px` }
        : { display: '', left: `${board.left}px`, top: `${Math.max(0, board.top - width - 4)}px`, width: `${board.size}px`, height: `${width}px` });
      const forWhite = evaluation.turn === 'w' ? winChance(evaluation.score) : -winChance(evaluation.score);
      const share = Math.round(((forWhite + 1) / 2) * 1000) / 10; // White's part, in %
      if (room) {
        // White's part sits at White's end of the board.
        Object.assign(white.style, { left: '0', right: '0', width: '', height: `${share}%`, top: board.whiteBottom ? `${100 - share}%` : '0' });
      } else {
        Object.assign(white.style, { top: '0', height: '100%', right: '', width: `${share}%`, left: board.whiteBottom ? '0' : `${100 - share}%` });
      }
    },
  };
}
