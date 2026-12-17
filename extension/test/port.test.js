// Runs the JS port against the same screenshots and scenarios as the Android unit tests, so both
// versions read and track boards identically.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { Chess } from 'chess.js';
import { BoardVision, Observation, frameFromPixels } from '../src/vision.js';
import { GameTracker, WAITING_FRAMES } from '../src/tracker.js';
import { AutoPlay } from '../src/autoplay.js';
import { explain } from '../src/movetip.js';

const root = fileURLToPath(new URL('../../', import.meta.url));
const E4 = 'rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR';

function vision() {
  const bytes = readFileSync(root + 'app/src/main/assets/pieces.bin');
  return new BoardVision(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.length));
}

function fixture(name) {
  const data = gunzipSync(readFileSync(`${root}app/src/test/resources/${name}.rgb.gz`));
  const width = data.readInt32BE(0), height = data.readInt32BE(4);
  return frameFromPixels(width, height, data.subarray(8), 3);
}

function observation(fen, whiteBottom, highlight = null) {
  const cells = new Array(64).fill('.');
  let index = 0;
  for (const token of fen.split(' ')[0]) {
    if (token === '/') continue;
    const count = /\d/.test(token) ? +token : 1;
    for (let j = 0; j < count; j++, index++) cells[whiteBottom ? index : 63 - index] = /\d/.test(token) ? '.' : token;
  }
  const tint = highlight === null ? -1
    : (whiteBottom ? (8 - +highlight[1]) * 8 + highlight.charCodeAt(0) - 97 : (+highlight[1] - 1) * 8 + 104 - highlight.charCodeAt(0));
  return new Observation(0, 100, 800, cells, 0, -1, new Array(64).fill(false), tint);
}

/** Feeds the same frame until the tracker confirms it (a new game waits about two seconds). */
function accept(tracker, seen) {
  for (let i = 0; i < 8; i++) if (tracker.accept(seen)) return;
  assert.fail(`tracker never confirmed the frame: ${tracker.lastEvent}`);
}

test('reads the Android black-perspective screenshot after e4', () => {
  const detector = vision();
  const result = detector.read(fixture('duo-black-e4'));
  assert.ok(result, detector.lastIssue);
  assert.equal(result.top, 1099);
  assert.equal(result.placement(false), E4);
  const tracker = new GameTracker();
  assert.equal(tracker.accept(result), false);
  accept(tracker, result);
  assert.equal(tracker.whiteBottom, false);
  assert.ok(tracker.myTurn());
});

test('reads every selected-piece screenshot like the Java version', () => {
  const fen = 'r1b1kb1r/ppp2ppp/2n2n2/3qp1N1/8/2PB4/PP1P1PPP/RNBQK2R b KQkq - 1 6';
  for (const piece of 'pnbrqk') {
    for (const suffix of ['', '-half']) {
      const detector = vision();
      const name = `duo-black-selected-${piece}${suffix}`;
      const result = detector.read(fixture(name));
      assert.ok(result, `${name} ${detector.lastIssue}`);
      assert.equal(result.placement(false), fen.split(' ')[0], name);
    }
  }
});

test('the mumu QHD board keeps its exact grid', () => {
  const detector = vision();
  const result = detector.read(fixture('duo-mumu-qhd-black-e4'));
  assert.ok(result, detector.lastIssue);
  assert.deepEqual([result.left, result.top, result.size], [9, 798, 1422]);
});

test('a red check glow marks the king square doubtful instead of losing the board', () => {
  const source = fixture('duo-black-e4');
  const glowing = {
    width: source.width, height: source.height,
    rgb(x, y) {
      const pixel = source.rgb(x, y);
      if (x < 540 || x >= 720 || y < 1099 || y >= 1279) return pixel;
      const a = Math.max(0, 0.75 - 0.45 * Math.hypot(x - 630, y - 1189) / 127);
      const r = Math.trunc(((pixel >> 16) & 255) * (1 - a) + 235 * a);
      const g = Math.trunc(((pixel >> 8) & 255) * (1 - a) + 60 * a);
      const b = Math.trunc((pixel & 255) * (1 - a) + 60 * a);
      return (r << 16) | (g << 8) | b;
    },
  };
  const detector = vision();
  const result = detector.read(glowing);
  assert.ok(result, detector.lastIssue);
  assert.equal(result.certain(), false);
  const board = new Chess();
  board.move('e4');
  const tracker = new GameTracker(new Chess().fen(), false);
  tracker.accept(result);
  assert.ok(tracker.accept(result));
  assert.equal(tracker.fen(), board.fen());
});

test('rejects a blank frame', () => {
  assert.equal(vision().read(frameFromPixels(720, 1544, new Uint8Array(720 * 1544 * 3), 3)), null);
});

test('tracks two moves between frames and recovers from a lost position', () => {
  const board = new Chess();
  const tracker = new GameTracker();
  accept(tracker, observation(board.fen(), true));
  board.move('e4'); board.move('e5');
  accept(tracker, observation(board.fen(), true));
  assert.equal(tracker.fen(), board.fen());
  for (const san of ['Nf3', 'Nc6', 'Bb5']) board.move(san);
  const jumped = observation(board.fen(), true);
  let recovered = false;
  for (let i = 0; i < 8 && !recovered; i++) recovered = tracker.accept(jumped);
  assert.ok(recovered);
  assert.equal(tracker.fen().split(' ')[0], board.fen().split(' ')[0]);
});

test('a fresh tab starts mid-game from the board, taking the turn from the last-move tint', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  for (const whiteBottom of [true, false]) {
    const tracker = new GameTracker();
    const seen = observation(board.fen(), whiteBottom, 'c6');
    assert.equal(tracker.accept(seen), false);
    assert.equal(tracker.accept(seen), false, 'waits for a third identical frame');
    assert.ok(tracker.accept(seen));
    assert.equal(tracker.lastEvent, 'midgame');
    assert.equal(tracker.whiteBottom, whiteBottom);
    assert.equal(tracker.fen().split(' ').slice(0, 2).join(' '), board.fen().split(' ').slice(0, 2).join(' '));
    assert.equal(tracker.myTurn(), whiteBottom);
  }
});

test('a PvP board drawn White-side-down before turning to Black is not trusted too early', () => {
  const start = new Chess().fen();
  const tracker = new GameTracker();
  // Duolingo first shows the default orientation for a moment...
  for (let i = 0; i < 3; i++) assert.equal(tracker.accept(observation(start, true)), false);
  assert.equal(tracker.lastEvent, 'new-game-settling');
  // ...then turns the board to the player's colour, which is what the tracker must settle on.
  accept(tracker, observation(start, false));
  assert.equal(tracker.whiteBottom, false);
  assert.equal(tracker.myTurn(), false);
});

test('a fresh tab keeps castling rights while king and rook are home, pieces between or not', () => {
  const board = new Chess();
  for (const san of ['e4', 'c5', 'Nf3', 'Nc6', 'Bc4', 'Nf6', 'Nc3']) board.move(san);
  const tracker = new GameTracker();
  const seen = observation(board.fen(), false, 'c3');
  for (let i = 0; i < 3; i++) tracker.accept(seen);
  assert.equal(tracker.fen().split(' ')[2], 'KQkq');
});

test('a fresh tab never guesses whose turn it is without the tint', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  const tracker = new GameTracker();
  for (let i = 0; i < 6; i++) assert.equal(tracker.accept(observation(board.fen(), true)), false);
  assert.equal(tracker.fen(), null);
  assert.equal(tracker.lastEvent, 'midgame-turn-unclear');
});

test('an untinted board that waits long is the player\'s turn (a daily puzzle)', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  const tracker = new GameTracker();
  let started = false;
  for (let i = 0; i < WAITING_FRAMES && !started; i++) started = tracker.accept(observation(board.fen(), true));
  assert.ok(started);
  assert.equal(tracker.fen().split(' ')[1], 'w');
});

test('a fresh tab takes the en passant square from a tinted double pawn step', () => {
  const board = new Chess('4k3/8/8/8/5p2/8/4P3/4K3 w - - 0 1');
  board.move('e4');
  const tracker = new GameTracker();
  const seen = observation(board.fen(), true, 'e4');
  for (let i = 0; i < 3; i++) tracker.accept(seen);
  assert.equal(tracker.fen().split(' ')[3], 'e3');
});

// An endgame where the kings have swapped ends: the pawns, not the kings, say which side is down.
const SWAPPED_KINGS = '4K3/8/p7/8/1P6/P7/2P5/4k3 b - - 0 1';

test('a fresh tab reads the side from the pawns when the kings have crossed the board', () => {
  const tracker = new GameTracker();
  const seen = observation(SWAPPED_KINGS, true, 'b4');
  for (let i = 0; i < 3; i++) tracker.accept(seen);
  assert.equal(tracker.lastEvent, 'midgame');
  assert.equal(tracker.whiteBottom, true);
});

test('a wrong side is turned round once a pawn is seen stepping up the screen', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  const tracker = new GameTracker(board.fen(), false); // guessed Black, but White is at the bottom
  const before = observation(board.fen(), true);
  tracker.accept(before); tracker.accept(before);
  assert.equal(tracker.whiteBottom, false);
  board.move('d4');
  const after = observation(board.fen(), true, 'd4');
  let fixed = false;
  for (let i = 0; i < 3 && !fixed; i++) fixed = tracker.accept(after);
  assert.ok(fixed);
  assert.equal(tracker.lastEvent, 'side-fixed');
  assert.equal(tracker.whiteBottom, true);
  assert.equal(tracker.fen().split(' ').slice(0, 2).join(' '), board.fen().split(' ').slice(0, 2).join(' '));
  assert.equal(tracker.myTurn(), false);
});

test('two pieces picked up from the other army turn the side round too', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  const tracker = new GameTracker(board.fen(), false);
  const screen = observation(board.fen(), true);
  const pick = (cell) => Object.assign(Object.create(Object.getPrototypeOf(screen)), screen, { selectedCell: cell });
  // The e1 king (row 7, col 4), then the d1 queen (row 7, col 3): White pieces at the bottom.
  for (const cell of [60, 59]) { tracker.accept(pick(cell)); tracker.accept(pick(cell)); }
  assert.equal(tracker.whiteBottom, true);
  assert.equal(tracker.sideSource, 'evidence');
});

test('a side set by the player sticks until a new game', () => {
  const tracker = new GameTracker();
  for (let i = 0; i < 3; i++) tracker.accept(observation(SWAPPED_KINGS, true, 'b4'));
  assert.equal(tracker.whiteBottom, true);
  tracker.setSide(false, observation(SWAPPED_KINGS, true, 'b4'));
  assert.equal(tracker.whiteBottom, false);
  assert.equal(tracker.sideSource, 'manual');
  // A White pawn steps up the screen, which would normally turn the side round.
  const board = new Chess(SWAPPED_KINGS);
  board.move('a6a5'); board.move('c2c3');
  for (let i = 0; i < 6; i++) tracker.accept(observation(board.fen(), true, 'c3'));
  assert.equal(tracker.whiteBottom, false, 'pawn evidence never overrides the player');
  // A fresh game from the initial position is settled from the board again.
  const fresh = new Chess().fen();
  for (let i = 0; i < 6; i++) tracker.accept(observation(fresh, true));
  assert.equal(tracker.whiteBottom, true);
  assert.equal(tracker.sideSource, 'start');
});

test('a new level with more pieces on the board forgets the old game and its side', () => {
  const tracker = new GameTracker();
  for (let i = 0; i < 3; i++) tracker.accept(observation(SWAPPED_KINGS, true, 'b4'));
  assert.equal(tracker.whiteBottom, true);
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6']) board.move(san);
  let ok = false;
  for (let i = 0; i < 4 && !ok; i++) ok = tracker.accept(observation(board.fen(), false, 'c6'));
  assert.ok(ok);
  assert.equal(tracker.lastEvent, 'midgame');
  assert.equal(tracker.whiteBottom, false);
});

test('tips classify captures, castling and promotions', () => {
  const cases = [
    [new Chess().fen(), 'e2e4', false],
    ['4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1', 'e4d5', true],
    ['4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1', 'e5d6', true],
    ['4k3/P7/8/8/8/8/8/4K3 w - - 0 1', 'a7a8q', false],
    ['r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1', 'e1g1', false],
  ];
  for (const [fen, move, capture] of cases) {
    const tip = explain(fen, { move, variation: '', depth: 20 });
    assert.ok(tip, move);
    assert.equal(tip.capture, capture, move);
  }
  assert.equal(explain(new Chess().fen(), { move: 'e2e5', variation: '', depth: 20 }), null);
});

test('auto-play taps rotated squares and reports its own checkmate', () => {
  const fen = 'r3kb1r/ppp2pp1/2n5/4p2P/P7/7b/1PPPPP2/R1BQK1Nq b kq - 1 10';
  const auto = new AutoPlay();
  auto.start(0);
  const position = { fen, whiteBottom: false, myTurn: true, seenAt: 0, left: 0, top: 100, size: 800, selectedCell: -1, terminal: false };
  const action = auto.next(0, position, fen, explain(fen, { move: 'h1g1', variation: '', depth: 20 }), true);
  assert.ok(action);
  assert.deepEqual([action.fromX, action.fromY, action.toX, action.toY], [50, 150, 150, 150]); // Black at the bottom: rank 1 is the top row
  auto.complete(action, true, 100);
  assert.equal(auto.next(2000, null, fen, null, true), null);
  assert.ok(auto.waitingForNextGame());
});


test('a mid-game board with a doubtful square starts from the best legal filling', () => {
  // The king in check glows and reads as a doubtful pawn: the missing king fills the square.
  const board = new Chess('rnbqkbnr/ppp2ppp/8/3pp2Q/4P3/8/PPPP1PPP/RNB1KBNR b KQkq - 1 3');
  const seen = observation(board.fen(), true);
  seen.uncertain[4] = true; seen.cells[4] = 'p'; seen.seconds = new Array(64).fill('.'); seen.seconds[4] = 'n';
  const tracker = new GameTracker();
  let started = false;
  for (let i = 0; i < WAITING_FRAMES && !started; i++) started = tracker.accept(seen);
  assert.ok(started, tracker.lastEvent);
  assert.equal(tracker.fen().split(' ')[0], board.fen().split(' ')[0]);
});

test('a moved piece still held enlarged over its square is not taken as played', () => {
  const board = new Chess('rnbqkbnr/ppp2ppp/8/8/3p4/2N2N2/PPP2PPP/R1BQKB1R w KQkq - 0 6');
  const tracker = new GameTracker();
  accept(tracker, observation(board.fen(), true, 'd4'));
  const before = tracker.fen();
  board.move('Qxd4');
  const held = observation(board.fen(), true);
  held.selectedCell = 4 * 8 + 3; // d4, drawn enlarged
  tracker.accept(held);
  tracker.accept(held);
  assert.equal(tracker.lastEvent, 'held');
  assert.equal(tracker.fen(), before);
  const landed = observation(board.fen(), true);
  tracker.accept(landed);
  tracker.accept(landed);
  assert.equal(tracker.fen().split(' ')[0], board.fen().split(' ')[0]);
});
