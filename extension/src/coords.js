// Board coordinates: Duolingo's board has no letters or numbers, so the squares named in hints
// ("the knight on f3") could not be found. This draws a–h along the bottom row and 1–8 down the
// left column, turned with the board, the way most chess sites do. Pointer events pass through.
// The same layout is drawn by app/.../BoardLabels.java, which also hides the labels from its own
// board reading; keep the boxes in step with LABEL_BOXES there.

import { mount } from './dom.js';

const SVG = 'http://www.w3.org/2000/svg';

/** Where a label sits inside its square, as fractions of a square: [x, y, width, height]. */
export const RANK_BOX = [0.05, 0.05, 0.19, 0.22];
export const FILE_BOX = [0.74, 0.68, 0.19, 0.24];

/**
 * The labels for a board on screen: {text, x, y, size} with x, y the text's left edge and
 * baseline. board: {left, top, size, whiteBottom}.
 */
export function coordinateLabels(board) {
  const cell = board.size / 8, size = cell * 0.2, labels = [];
  for (let i = 0; i < 8; i++) {
    const file = 'abcdefgh'[board.whiteBottom ? i : 7 - i];
    const rank = String(board.whiteBottom ? 8 - i : i + 1);
    labels.push({ text: file, size,
      x: board.left + (i + FILE_BOX[0] + FILE_BOX[2] * 0.2) * cell, y: board.top + (7 + FILE_BOX[1] + FILE_BOX[3] * 0.82) * cell });
    labels.push({ text: rank, size,
      x: board.left + (RANK_BOX[0] + RANK_BOX[2] * 0.2) * cell, y: board.top + (i + RANK_BOX[1] + RANK_BOX[3] * 0.82) * cell });
  }
  return labels;
}

export function createCoordinates() {
  const svg = document.createElementNS(SVG, 'svg');
  Object.assign(svg.style, {
    position: 'fixed', inset: '0', width: '100vw', height: '100vh', pointerEvents: 'none',
    zIndex: '2147483645', display: 'none',
  });
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('data-knightlingo', 'coordinates'); // found and cleared by a newer copy (instance.js)
  document.documentElement.appendChild(svg);
  let drawn = '';

  return {
    destroy() { svg.remove(); },
    /** board: {left, top, size, whiteBottom} in viewport pixels, or null to hide. */
    update(board) {
      if (!board) { svg.style.display = 'none'; drawn = ''; return; }
      const key = [board.left, board.top, board.size].map((v) => v.toFixed(1)).join() + board.whiteBottom;
      svg.style.display = '';
      if (key === drawn) return;
      drawn = key;
      mount(svg, coordinateLabels(board).map(({ text, x, y, size }) => ['text', {
        x, y, 'font-size': size, 'font-weight': 800, 'font-family': 'system-ui, -apple-system, "Segoe UI", sans-serif',
        fill: '#ffffff', stroke: 'rgba(0, 0, 0, .65)', 'stroke-width': size * 0.16, 'paint-order': 'stroke',
      }, text]));
    },
  };
}
