// Turns a debug capture into a web fixture:
//   npm run import-capture -- <path/to/knightlingo-...json> <fixture-name>
// The ground truth starts as what today's code read and is marked unverified: check the PNG and fix
// "placement" and "whiteBottom" by hand, then set "verified": true.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { folder } from '../test/web.js';

const [report, name] = process.argv.slice(2);
if (!report || !name || !/^[a-z0-9-]+$/.test(name)) {
  console.error('Usage: npm run import-capture -- <capture.json> <fixture-name (a-z, 0-9, -)>');
  process.exit(1);
}
const data = JSON.parse(readFileSync(report, 'utf8'));
const board = data.images && data.images.board;
if (!board) { console.error('This capture has no board frame:', (data.canvases || []).map((c) => c.error || c.image)); process.exit(1); }
mkdirSync(folder, { recursive: true });
writeFileSync(`${folder}${name}.png`, Buffer.from(board.split(',')[1], 'base64'));
const whiteBottom = data.tracker && typeof data.tracker.whiteBottom === 'boolean' ? data.tracker.whiteBottom : true;
const seen = data.vision && data.vision.observation;
const fixture = {
  placement: seen ? (whiteBottom ? seen.placementWhiteBottom : seen.placementBlackBottom) : '8/8/8/8/8/8/8/8',
  whiteBottom,
  verified: false,
  source: `${data.label} · ${data.capturedAt} · tracker ${data.tracker && data.tracker.lastEvent}`,
  known: [],
};
writeFileSync(`${folder}${name}.json`, JSON.stringify(fixture, null, 2) + '\n');
console.log(`Imported ${name}. Verify placement/whiteBottom against ${name}.png, then set "verified": true.`);
