// A small SVG diagram of a position with arrows, so a suggested move can be seen instead of read
// as coordinates. Returns a view (see dom.js), so it is plain data that tests can inspect.

const GLYPHS = { k: '♚', q: '♛', r: '♜', b: '♝', n: '♞', p: '♟' };
const LIGHT = '#c9d6dd', DARK = '#7f98a4';
let serial = 0;
export const ARROW_COLORS = { better: '#58cc02', played: '#ff4b4b' };

/** Squares of a FEN placement as {square: 'K'|'q'|...}. */
function pieces(fen) {
  const out = {};
  fen.split(' ')[0].split('/').forEach((row, r) => {
    let file = 0;
    for (const c of row) {
      if (/\d/.test(c)) { file += Number(c); continue; }
      out['abcdefgh'[file] + (8 - r)] = c;
      file++;
    }
  });
  return out;
}

/**
 * @param fen the position to draw
 * @param options {whiteBottom = true, size = 240, arrows = [{from, to, color}]}
 */
export function miniBoard(fen, { whiteBottom = true, size = 240, arrows = [], selected = null, clickable = false } = {}) {
  const cell = size / 8;
  const id = `kl${++serial}`; // marker ids must be unique among the boards on the page
  const at = (square) => {
    const file = square.charCodeAt(0) - 97, rank = Number(square[1]) - 1;
    const col = whiteBottom ? file : 7 - file, row = whiteBottom ? 7 - rank : rank;
    return { x: col * cell, y: row * cell };
  };
  const parts = [];
  for (let row = 0; row < 8; row++) {
    for (let col = 0; col < 8; col++) {
      parts.push(['rect', { x: col * cell, y: row * cell, width: cell, height: cell, fill: (row + col) % 2 ? DARK : LIGHT }]);
    }
  }
  // The squares a move starts from are tinted in its arrow's colour.
  for (const arrow of arrows) {
    const { x, y } = at(arrow.from);
    parts.push(['rect', { x, y, width: cell, height: cell, fill: arrow.color, opacity: 0.35 }]);
  }
  if (selected) {
    const { x, y } = at(selected);
    parts.push(['rect', { x, y, width: cell, height: cell, fill: '#1cb0f6', opacity: 0.55 }]);
  }
  // Coordinates along the edges, small, for players who want to learn them.
  for (let i = 0; i < 8; i++) {
    const file = 'abcdefgh'[whiteBottom ? i : 7 - i], rank = whiteBottom ? 8 - i : i + 1;
    const ink = (light) => (light ? DARK : LIGHT);
    parts.push(['text', { x: i * cell + cell - 2, y: size - 2, 'font-size': cell * 0.24, 'text-anchor': 'end', fill: ink((7 + i) % 2 === 0) }, file]);
    parts.push(['text', { x: 2, y: i * cell + cell * 0.28, 'font-size': cell * 0.24, fill: ink(i % 2 === 0) }, String(rank)]);
  }
  for (const [square, piece] of Object.entries(pieces(fen))) {
    const { x, y } = at(square);
    const white = piece === piece.toUpperCase();
    parts.push(['text', {
      x: x + cell / 2, y: y + cell * 0.8, 'font-size': cell * 0.82, 'text-anchor': 'middle',
      fill: white ? '#ffffff' : '#1b2a31', stroke: white ? '#1b2a31' : '#ffffff', 'stroke-width': white ? cell * 0.04 : cell * 0.02,
      'paint-order': 'stroke', 'font-family': "'Segoe UI Symbol','DejaVu Sans','Noto Sans Symbols2',sans-serif",
    }, GLYPHS[piece.toLowerCase()] + '︎']);
  }
  arrows.forEach((arrow, i) => {
    const a = at(arrow.from), b = at(arrow.to);
    const x1 = a.x + cell / 2, y1 = a.y + cell / 2, x2 = b.x + cell / 2, y2 = b.y + cell / 2;
    const length = Math.hypot(x2 - x1, y2 - y1) || 1;
    const head = cell * 0.42;
    const ex = x2 - ((x2 - x1) / length) * head * 0.9, ey = y2 - ((y2 - y1) / length) * head * 0.9;
    parts.push(['marker', { id: `${id}h${i}`, viewBox: '0 0 10 10', refX: 5, refY: 5, markerWidth: 3, markerHeight: 3, orient: 'auto-start-reverse' },
      ['path', { d: 'M0,0 L10,5 L0,10 z', fill: arrow.color }]]);
    parts.push(['line', { x1, y1, x2: ex, y2: ey, stroke: arrow.color, 'stroke-width': cell * 0.2,
      'stroke-linecap': 'round', opacity: 0.9, 'marker-end': `url(#${id}h${i})` }]);
  });
  // A puzzle board: every square answers a click with the action "square:e4" (dock.js handles it).
  if (clickable) {
    for (let file = 0; file < 8; file++) {
      for (let rank = 1; rank <= 8; rank++) {
        const square = 'abcdefgh'[file] + rank, { x, y } = at(square);
        parts.push(['rect', { x, y, width: cell, height: cell, fill: 'transparent', style: 'cursor:pointer', 'data-action': 'square:' + square,
          role: 'button', 'aria-label': square }]);
      }
    }
  }
  return ['svg', { xmlns: 'http://www.w3.org/2000/svg', viewBox: `0 0 ${size} ${size}`, width: size, height: size,
    style: 'display:block;border-radius:8px;font-family:Nunito,system-ui,sans-serif;font-weight:700' }, ...parts];
}
