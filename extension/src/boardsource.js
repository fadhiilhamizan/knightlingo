// Finds the canvas that holds the chess board, whatever the window's size and shape. Duolingo's
// canvases change with the layout: on a wide or very large window the board canvas need not be
// square, and a character animation can be drawn bigger than the board. So no shape or size rule
// picks the board; every large canvas is tried, and the one the board is actually read from wins.

/** Smallest canvas side, in CSS and in canvas pixels, that can hold a readable board. */
export const MIN_SIDE = 200;
/** Reads in a row that may fail on the chosen canvas before the others are searched again. */
export const LOST_AFTER = 3;
/** Least time between two searches of every canvas, which reads each one whole. */
export const SEARCH_EVERY_MS = 1500;
/** Margin kept around the board when only its part of the canvas is read, as a share of its side. */
export const CROP_MARGIN = 0.06;
const MIN_CROP = 256;

/** Canvases large enough for a board, any shape, biggest first. entries: [{canvas, rect}]. */
export function boardCandidates(entries) {
  return entries
    .filter(({ canvas, rect }) => rect.width >= MIN_SIDE && rect.height >= MIN_SIDE && canvas.width >= MIN_SIDE && canvas.height >= MIN_SIDE)
    .sort((a, b) => b.rect.width * b.rect.height - a.rect.width * a.rect.height);
}

/**
 * Keeps the canvas the board was last read from, and searches all of them when there is none
 * or it stopped showing a board. `showsBoard(canvas)` must read the canvas without side effects.
 */
export class BoardSource {
  constructor(showsBoard, isBlank = () => false) {
    this.showsBoard = showsBoard;
    this.isBlank = isBlank;
    this.chosen = null;
    this.failures = 0;
    this.searchAt = 0;
  }

  /** The canvas a board was found on, while it is still on the page; null otherwise. */
  verified() {
    return this.chosen && this.chosen.isConnected !== false ? this.chosen : null;
  }

  /**
   * The canvas to read. A verified canvas wins until it fails LOST_AFTER reads in a row; then (at
   * most every SEARCH_EVERY_MS) every candidate is tried. Without any board found, the largest
   * drawn candidate is returned so the caller can still say what it sees.
   */
  pick(entries, now) {
    const chosen = this.verified();
    if (!chosen) this.chosen = null;
    if (chosen && this.failures < LOST_AFTER) return chosen;
    const candidates = boardCandidates(entries);
    if (now >= this.searchAt) {
      this.searchAt = now + SEARCH_EVERY_MS;
      for (const { canvas } of candidates) {
        if (canvas === chosen || this.isBlank(canvas)) continue;
        if (this.showsBoard(canvas)) { this.chosen = canvas; this.failures = 0; return canvas; }
      }
    }
    if (chosen) return chosen;
    const drawn = candidates.find(({ canvas }) => !this.isBlank(canvas));
    return (drawn || candidates[0] || {}).canvas || null;
  }

  /** Reports a read of `canvas`: whether a board was found on it. */
  report(canvas, found) {
    if (found) { this.chosen = canvas; this.failures = 0; return; }
    if (canvas === this.chosen) this.failures++;
  }
}

/**
 * The part of a canvas worth reading once the board is known: the board plus a margin, or null
 * when that saves too little to matter. bounds: {left, top, size} in canvas pixels.
 */
export function cropAround(bounds, width, height) {
  const margin = Math.round(bounds.size * CROP_MARGIN);
  const x = Math.max(0, bounds.left - margin), y = Math.max(0, bounds.top - margin);
  const right = Math.min(width, bounds.left + bounds.size + margin), bottom = Math.min(height, bounds.top + bounds.size + margin);
  const area = (right - x) * (bottom - y);
  // Vision ignores frames under 240 pixels a side; small canvases are cheap to read whole anyway.
  if (right - x < MIN_CROP || bottom - y < MIN_CROP || area > width * height * 0.75) return null;
  return { x, y, width: right - x, height: bottom - y };
}
