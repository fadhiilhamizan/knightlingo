// Which page and which canvas hold the chessboard. Matches against the computer and against
// friends live under /chess, but a level played against Oscar runs inside the course path on
// another URL. There, the page is trusted only once a real board is seen on it, and only while that
// board's canvas is still there.
import { BoardVision } from './vision.js';
import { transparentFraction } from './pixels.js';
import { BoardSource } from './boardsource.js';

/**
 * {onChessPage, boardCanvas, source} for this tab: `pixels` reads canvases, `pieces` holds the
 * templates, `tag` prefixes the log lines.
 */
export function createBoardPage({ pixels, pieces, tag }) {
  let boardPath = null;

  /** Reads a whole canvas with a vision of its own, so searching never disturbs the tracked board. */
  const scout = new BoardVision(pieces.buffer.slice(pieces.byteOffset, pieces.byteOffset + pieces.byteLength));
  function showsBoard(canvas) {
    try {
      const image = pixels.read(canvas);
      const d = image.data, width = image.width;
      return !!scout.read({ width, height: image.height, rgb: (x, y) => { const i = (y * width + x) * 4; return (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; } });
    } catch {
      return false;
    }
  }

  /** True when a canvas currently holds (almost) no drawn pixels; probes the middle, where the board is. */
  function blankCanvas(canvas) {
    try {
      const side = Math.min(48, canvas.width, canvas.height);
      const image = pixels.read(canvas, (canvas.width - side) >> 1, (canvas.height - side) >> 1, side, side);
      return transparentFraction(image) > 0.95;
    } catch {
      return false; // unreadable: let readBoard report it
    }
  }

  /**
   * The canvas the board is drawn on. Its shape and size depend on the window (a PvP match also
   * stacks an empty canvas and wide overlays on it, and a character can be drawn bigger than the
   * board), so the canvas is chosen by finding a board in it: see boardsource.js.
   */
  const source = new BoardSource(showsBoard, blankCanvas);
  function boardCanvas() {
    const entries = [...document.querySelectorAll('canvas')].map((canvas) => ({ canvas, rect: canvas.getBoundingClientRect() }));
    return source.pick(entries, performance.now());
  }

  function onChessPage() {
    if (location.pathname.startsWith('/chess')) return true;
    boardCanvas();
    if (!source.verified()) return false;
    if (boardPath !== location.pathname) { boardPath = location.pathname; console.info(tag, 'BOARD_PAGE', boardPath); }
    return true;
  }

  return { onChessPage, boardCanvas, source };
}
