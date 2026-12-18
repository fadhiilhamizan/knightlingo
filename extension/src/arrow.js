// Port of ArrowView.java: a source ring, a shaft and a head, plus a tinted target square.
// Pointer events pass straight through to the board.

import { mount } from './dom.js';
import { LINE_COLORS, DISC_RADIUS, discSpots } from './hintline.js';

const SVG = 'http://www.w3.org/2000/svg';

export function createArrow() {
  const svg = document.createElementNS(SVG, 'svg');
  Object.assign(svg.style, {
    position: 'fixed', inset: '0', width: '100vw', height: '100vh', pointerEvents: 'none',
    zIndex: '2147483646', opacity: '0.75', display: 'none',
  });
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('data-knightlingo', 'arrow'); // found and cleared by a newer copy (instance.js)
  document.documentElement.appendChild(svg);
  let drawn = '';

  return {
    destroy() { svg.remove(); },
    update(state) {
      if (!state) { svg.style.display = 'none'; drawn = ''; return; }
      if (state.waiting) { drawLine(state); return; }
      const { board, tip } = state;
      const ahead = state.line && state.line.length > 1 ? state.line : null; // the hint's moves ahead, numbered
      const cell = board.size / 8;
      const x = (file) => board.left + ((board.whiteBottom ? file.charCodeAt(0) - 97 : 104 - file.charCodeAt(0)) + 0.5) * cell;
      const y = (rank) => board.top + ((board.whiteBottom ? 56 - rank.charCodeAt(0) : rank.charCodeAt(0) - 49) + 0.5) * cell;
      const sx = x(tip.move[0]), sy = y(tip.move[1]), ex = x(tip.move[2]), ey = y(tip.move[3]);
      const key = [sx, sy, ex, ey, tip.capture, !!tip.fromOnly, ahead ? ahead.map((move) => move.uci).join() : '', LINE_COLORS.mine]
        .map((v) => (typeof v === 'number' ? v.toFixed(1) : v)).join();
      svg.style.display = '';
      if (key === drawn) return;
      drawn = key;
      // A step-by-step hint's first step: only the piece to move is ringed.
      if (tip.fromOnly) {
        mount(svg, [['circle', { cx: sx, cy: sy, r: cell * 0.42, fill: LINE_COLORS.mine, 'fill-opacity': 0.25, stroke: LINE_COLORS.mine, 'stroke-width': cell * 0.08 }]]);
        return;
      }
      const color = tip.capture ? LINE_COLORS.capture : LINE_COLORS.mine;
      const half = cell / 2 - cell * 0.025, radius = cell * 0.06;
      const shapes = [
        ['rect', { x: ex - half, y: ey - half, width: half * 2, height: half * 2, rx: radius,
          fill: color, 'fill-opacity': 0.35, stroke: color, 'stroke-opacity': 0.75, 'stroke-width': cell * 0.025 }],
      ];
      // Each numbered move's disc, placed in move order so that discs never cover one another.
      const segments = ahead ? ahead.map((move) => ({ sx: x(move.uci[0]), sy: y(move.uci[1]), ex: x(move.uci[2]), ey: y(move.uci[3]) })) : [];
      const discs = discSpots(segments, cell);
      // Later moves first, so the best move is drawn on top of them. The opponent's are dashed as
      // well as red, so they still stand apart for players who can't tell red from green.
      for (let i = segments.length - 1; i >= 1; i--) {
        const move = ahead[i], s = segments[i];
        const tint = move.mine ? (move.capture ? LINE_COLORS.capture : LINE_COLORS.mine) : LINE_COLORS.theirs;
        const fade = Math.max(0.55, 1 - (move.n - 1) * 0.1);
        shapes.push(...arrowShapes(s.sx, s.sy, s.ex, s.ey, cell, tint, 0.09, fade, move.n, discs[i], !move.mine));
      }
      shapes.push(['circle', { cx: sx, cy: sy, r: cell * 0.25, fill: 'none', stroke: color, 'stroke-width': cell * 0.12 }]);
      shapes.push(...arrowShapes(sx, sy, ex, ey, cell, color, 0.12, 1, ahead ? 1 : 0, discs[0], false));
      mount(svg, shapes);
    },
  };

  /**
   * While the opponent thinks: only the line ahead, every move numbered from 1 (their likely
   * reply, dashed red), with no target square or ring, so it reads as a forecast and not a hint.
   */
  function drawLine({ board, line }) {
    const cell = board.size / 8;
    const x = (file) => board.left + ((board.whiteBottom ? file.charCodeAt(0) - 97 : 104 - file.charCodeAt(0)) + 0.5) * cell;
    const y = (rank) => board.top + ((board.whiteBottom ? 56 - rank.charCodeAt(0) : rank.charCodeAt(0) - 49) + 0.5) * cell;
    const segments = line.map((move) => ({ sx: x(move.uci[0]), sy: y(move.uci[1]), ex: x(move.uci[2]), ey: y(move.uci[3]) }));
    const key = ['waiting', board.left, board.top, board.size, board.whiteBottom, line.map((move) => move.uci).join(), LINE_COLORS.mine]
      .map((v) => (typeof v === 'number' ? v.toFixed(1) : v)).join();
    svg.style.display = '';
    if (key === drawn) return;
    drawn = key;
    const discs = discSpots(segments, cell);
    const shapes = [];
    for (let i = segments.length - 1; i >= 0; i--) {
      const move = line[i], s = segments[i];
      const tint = move.mine ? (move.capture ? LINE_COLORS.capture : LINE_COLORS.mine) : LINE_COLORS.theirs;
      const fade = Math.max(0.55, 1 - (move.n - 1) * 0.1);
      shapes.push(...arrowShapes(s.sx, s.sy, s.ex, s.ey, cell, tint, i === 0 ? 0.11 : 0.09, fade, move.n, discs[i], !move.mine));
    }
    mount(svg, shapes);
  }
}

/**
 * A shaft and a head from (sx, sy) to (ex, ey), dashed when `dashed`, and the move's number in a
 * disc at `disc` when n > 0.
 */
function arrowShapes(sx, sy, ex, ey, cell, color, width, opacity, n, disc, dashed) {
  const length = Math.hypot(ex - sx, ey - sy) || 1;
  const ux = (ex - sx) / length, uy = (ey - sy) / length;
  const head = cell * (width >= 0.12 ? 0.35 : 0.3);
  const baseX = ex - ux * head, baseY = ey - uy * head;
  const shaft = { x1: sx + ux * cell * 0.25, y1: sy + uy * cell * 0.25, x2: ex - ux * head * 0.6, y2: ey - uy * head * 0.6,
    stroke: color, 'stroke-width': cell * width, 'stroke-linecap': 'round', opacity };
  if (dashed) shaft['stroke-dasharray'] = `${(cell * 0.14).toFixed(1)} ${(cell * 0.22).toFixed(1)}`;
  const shapes = [
    ['line', shaft],
    ['polygon', { fill: color, opacity, points: `${ex},${ey} ${baseX - uy * head * 0.55},${baseY + ux * head * 0.55} ${baseX + uy * head * 0.55},${baseY - ux * head * 0.55}` }],
  ];
  if (n > 0) {
    const bx = disc ? disc.x : sx + (ex - sx) * 0.38, by = disc ? disc.y : sy + (ey - sy) * 0.38;
    shapes.push(['circle', { cx: bx, cy: by, r: cell * DISC_RADIUS, fill: '#131f24', stroke: color, 'stroke-width': cell * 0.04 }]);
    shapes.push(['text', { x: bx, y: by, fill: '#fff', 'font-size': cell * 0.22, 'font-weight': 700, 'font-family': 'system-ui, sans-serif',
      'text-anchor': 'middle', 'dominant-baseline': 'central' }, String(n)]);
  }
  return shapes;
}
