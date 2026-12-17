// Shared helpers for the Duolingo web fixtures in test/fixtures/web/.
// Each fixture is <name>.png (the board canvas exactly as the extension copied it) plus <name>.json:
//   { "placement": "<FEN placement, rank 8 first>", "whiteBottom": true|false,
//     "selected": "e1" (optional: the square drawn enlarged as selected),
//     "highlight": "c5" (optional: the last-move square Duolingo tints),
//     "verified": true, "source": "...", "known": ["reads", ...] }
// "known" lists checks that fail today; they run as todo so the suite reports them without failing.
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { PNG } from 'pngjs';
import { BoardVision, frameFromPixels } from '../src/vision.js';
import { GameTracker, WAITING_FRAMES } from '../src/tracker.js';

export const root = fileURLToPath(new URL('../../', import.meta.url));
export const folder = `${root}extension/test/fixtures/web/`;

export function vision() {
  const bytes = readFileSync(root + 'app/src/main/assets/pieces.bin');
  return new BoardVision(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.length));
}

export function fixtures() {
  if (!existsSync(folder)) return [];
  return readdirSync(folder).filter((f) => f.endsWith('.json')).sort().map((file) => {
    const name = file.slice(0, -5);
    return { name, ...JSON.parse(readFileSync(folder + file, 'utf8')) };
  });
}

export function frame(name) {
  const png = PNG.sync.read(readFileSync(`${folder}${name}.png`));
  return frameFromPixels(png.width, png.height, png.data, 4);
}

/** Squares that differ between two placements, as algebraic names. */
export function wrongSquares(expected, actual) {
  const expand = (fen) => fen.split('/').map((rank) => rank.replace(/\d/g, (d) => '.'.repeat(+d)));
  const a = expand(expected), b = expand(actual);
  const wrong = [];
  for (let r = 0; r < 8; r++) for (let f = 0; f < 8; f++) {
    if (a[r][f] !== b[r][f]) wrong.push(`${'abcdefgh'[f]}${8 - r}:${a[r][f]}→${b[r][f]}`);
  }
  return wrong;
}

/** Runs one fixture through vision and a fresh tracker, the way a newly opened tab would. */
export function evaluate(fixture) {
  const detector = vision();
  const observation = detector.read(frame(fixture.name));
  const result = { located: !!observation, issue: detector.lastIssue, wrong: [], uncertain: 0, tracked: false, side: null, selected: null };
  if (!observation) return result;
  // Squares vision itself marks unclear (check glow, animations) are left to the tracker, not counted as misreads.
  const unclear = new Set(observation.uncertain.flatMap((u, i) => {
    if (!u) return [];
    const row = Math.trunc(i / 8), col = i % 8;
    return [fixture.whiteBottom ? 'abcdefgh'[col] + (8 - row) : 'hgfedcba'[col] + (row + 1)];
  }));
  result.wrong = wrongSquares(fixture.placement, observation.placement(fixture.whiteBottom)).filter((w) => !unclear.has(w.split(':')[0]));
  result.uncertain = unclear.size;
  const square = (i) => (i < 0 ? null : fixture.whiteBottom
    ? 'abcdefgh'[i % 8] + (8 - Math.trunc(i / 8)) : 'hgfedcba'[i % 8] + (Math.trunc(i / 8) + 1));
  result.selected = square(observation.selectedCell);
  result.highlight = square(observation.highlight);
  const tracker = new GameTracker();
  // A board with no tinted last move (a puzzle) waits WAITING_FRAMES before it is taken as the player's turn.
  for (let i = 0; i < WAITING_FRAMES && !result.tracked; i++) result.tracked = tracker.accept(observation);
  result.event = tracker.lastEvent;
  if (result.tracked) result.side = tracker.whiteBottom;
  return result;
}
