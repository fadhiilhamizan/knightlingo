// Loose pieces (Settings → Loose pieces): a small dot in the top-right corner of every square whose
// piece can be won where it stands. Red for the player's own pieces (protect them), yellow for the
// opponent's (a chance). The corner is the one the coordinates leave free; the Android app draws
// the same dots and hides that corner from its own board reading (BoardLabels.MARK_BOX).

import { mount } from './dom.js';

const SVG = 'http://www.w3.org/2000/svg';

/** Where a dot sits inside its square, as fractions of a square: [x, y, width, height]. */
export const MARK_BOX = [0.76, 0.05, 0.18, 0.18];
export const MINE = '#ff4b4b', THEIRS = '#ffc800';
/** The dots' colours in use; palette.js changes them for the colour-blind palette. */
export const DOT_COLORS = { mine: MINE, theirs: THEIRS };

/** The dots for a board on screen: {x, y, r, color} (centre and radius). loose: [{square, color}]. */
export function markerDots(board, loose, myColor) {
  const cell = board.size / 8;
  return loose.map(({ square, color }) => {
    const file = square.charCodeAt(0) - 97, rank = square.charCodeAt(1) - 49;
    const column = board.whiteBottom ? file : 7 - file, row = board.whiteBottom ? 7 - rank : rank;
    return {
      x: board.left + (column + MARK_BOX[0] + MARK_BOX[2] / 2) * cell,
      y: board.top + (row + MARK_BOX[1] + MARK_BOX[3] / 2) * cell,
      r: cell * MARK_BOX[2] * 0.42,
      color: color === myColor ? DOT_COLORS.mine : DOT_COLORS.theirs,
    };
  });
}

export function createMarkers() {
  const svg = document.createElementNS(SVG, 'svg');
  Object.assign(svg.style, {
    position: 'fixed', inset: '0', width: '100vw', height: '100vh', pointerEvents: 'none',
    zIndex: '2147483645', display: 'none',
  });
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('data-knightlingo', 'markers'); // found and cleared by a newer copy (instance.js)
  document.documentElement.appendChild(svg);
  let drawn = '';
  return {
    destroy() { svg.remove(); },
    /** dots from markerDots, or null to hide. */
    update(dots) {
      if (!dots || !dots.length) { svg.style.display = 'none'; drawn = ''; return; }
      const key = JSON.stringify(dots.map((d) => [d.x.toFixed(1), d.y.toFixed(1), d.color]));
      svg.style.display = '';
      if (key === drawn) return;
      drawn = key;
      mount(svg, dots.map((d) => ['circle', { cx: d.x, cy: d.y, r: d.r, fill: d.color, stroke: 'rgba(0, 0, 0, .6)', 'stroke-width': d.r * 0.3 }]));
    },
  };
}
