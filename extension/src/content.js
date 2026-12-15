// The Chrome counterpart of TipService.java: reads Duolingo's board canvas, tracks the game,
// asks the engine for a move, draws the arrow and the dock, and plays moves when Auto-play is on.
import pieces from '../../app/src/main/assets/pieces.bin';
import { BoardVision } from './vision.js';
import { GameTracker } from './tracker.js';
import { AutoPlay } from './autoplay.js';
import { explain } from './movetip.js';
import { createDock } from './dock.js';
import { createArrow } from './arrow.js';
import { createCoordinates } from './coords.js';
import { createDebug, transparentShare } from './debug.js';
import { createPixelReader, transparentFraction, uniformImage } from './pixels.js';
import { Chess } from 'chess.js';
import { Review, findMoves, grade, negate, terminalScore, sanOf, lineOf, verdictCard, opponentBlock, formatScore, moveWords } from './coach.js';
import { createReviewCard } from './review.js';
import { claimTab } from './instance.js';
import { BoardSource, cropAround } from './boardsource.js';
import { reasonsFor, problemsWith } from './reasons.js';

const TAG = '[ChessTip]';
const STALE_MS = 1500;

// Before any UI exists: become the tab's only Knightlingo and clear what older copies left behind.
const instance = claimTab();

const vision = new BoardVision(pieces.buffer.slice(pieces.byteOffset, pieces.byteOffset + pieces.byteLength));
// No game state is carried across page loads: on the web a reload starts a new match, and an old
// side or position resumed into a new game made the tip move the opponent's pieces. A tab opened
// mid-game reads the position off the board instead (GameTracker's cold start).
try { sessionStorage.removeItem('chesstip.game'); } catch { /* storage blocked */ }
const tracker = new GameTracker();
const auto = new AutoPlay();
const pixels = createPixelReader();
/** Whether this browser returns canvas pixels unchanged (Firefox's fingerprinting protection may not). */
const readback = pixels.selfTest();
if (readback.error || readback.changedPixels) console.warn(TAG, 'CANVAS_READBACK_ALTERED', readback);

let tipOn = false;
/** Board coordinates (a–h, 1–8) are off until the player turns them on; the choice is kept. */
let coordsOn = false;
let reliable = false;
let myTurn = false;
let terminal = false;
let observedFen = null;
let observedAt = 0;
let board = null; // {left, top, size, whiteBottom, selectedCell} in viewport CSS pixels
/**
 * Where the coordinates go: the board as last seen, kept while a piece is moving. Each move makes
 * the board unconfirmed for a moment (the piece slides, the position is checked), which must not
 * make the labels blink; they go only once no board has been seen for LABEL_HOLD_MS.
 */
let labelBoard = null;
let labelSeenAt = 0;
const LABEL_HOLD_MS = 2500;
/** Engine results by FEN: {result: {move, variation, depth, score}, tip}. */
const analyses = new Map();
let analyzing = false;
let engineRetryAt = 0;
// Learning mode: the player's moves are graded against Stockfish and summed up after the game.
let learnOn = false;
let review = new Review();
let jobs = []; // moves waiting for their two analyses: {before, after, san, uci, moveLabel, terminal}
let verdict = null; // the latest graded move, or {pending, san} while it is being graded
let opponentReview = new Review();
let opponentVerdict = null; // the opponent's latest graded move
/** The last finished game's reviews, for 📊 Review until the new game has graded moves. */
let previousGame = null;
let gameOver = false;
let reviewShown = false;
let lastError = null;
/** The browser handed back a plain one-colour picture instead of the board (Firefox privacy protection). */
let readBlocked = false;
/** Debug mode: how the last capture went, shown in the dock for a few seconds. */
let captureNote = null;
const BOARD_READ_ERROR = 'Can’t read this board';
let coachStatus = 'Open a chess match';
let unreadableSince = -1;
let issue = '';
let expanded = true;
let promotionFen = null;
let timer = 0;
let lastObservation = null;
let frameTransparent = 0;
let lastSignature = '';
let lastSide = null;
let troubleSince = -1;
/** Debug only: whether this page has shown a board, so the match lobby is never reported as broken. */
let boardPage = '';

const dock = createDock({
  onTip: () => setTip(!tipOn),
  onAuto: () => toggleAuto(),
  onLearn: () => toggleLearn(),
  onReview: () => toggleReview(),
  onExpand: () => { expanded = !expanded; render(); },
  onSwapSide: () => swapSide(),
  onCoords: () => { coordsOn = !coordsOn; chrome.storage.local.set({ coordsOn }).catch(() => {}); render(); },
  onCapture: () => debug.capture('manual'),
  onDebugOff: () => debug.setEnabled(false),
});
const arrow = createArrow();
const coordinates = createCoordinates();
const reviewCard = createReviewCard({ anchor: () => dock.rect() });
chrome.storage.local.get('learnOn').then((stored) => { learnOn = stored.learnOn === true; render(); }).catch(() => {});
chrome.storage.local.get('coordsOn').then((stored) => { coordsOn = stored.coordsOn === true; render(); }).catch(() => {});
const debug = createDebug({
  boardCanvas: () => boardCanvas(),
  read: (canvas) => pixels.read(canvas),
  onCaptured: (result) => {
    captureNote = { at: performance.now(), text: result.pending ? 'Saving capture…' : result.error ? `Capture failed: ${result.error}` : `Saved ${result.name}.json to Downloads/knightlingo-captures` };
    render();
  },
  onChange: (on) => { dock.setDebug(on); render(); },
  state: () => ({
    vision: {
      lastIssue: vision.lastIssue,
      bounds: vision.previousBounds,
      observation: lastObservation && {
        left: lastObservation.left, top: lastObservation.top, size: lastObservation.size,
        error: lastObservation.error, selectedCell: lastObservation.selectedCell,
        rows: Array.from({ length: 8 }, (_, r) => lastObservation.cells.slice(r * 8, r * 8 + 8).join('')),
        uncertain: lastObservation.uncertain.flatMap((u, i) => (u ? [i] : [])),
        placementWhiteBottom: lastObservation.placement(true),
        placementBlackBottom: lastObservation.placement(false),
      },
      frameTransparent,
      pixels: pixels.stats(),
      readback,
      browser: navigator.userAgent,
    },
    tracker: {
      fen: tracker.fen(), whiteBottom: tracker.whiteBottom, myTurn: tracker.myTurn(),
      lastEvent: tracker.lastEvent, desync: tracker.desync, stableCount: tracker.stableCount,
    },
    content: { reliable, coachStatus, issue, observedFen, tipOn, autoOn: auto.enabled(), learnOn, gradedMoves: review.moves.length, pendingGrades: jobs.length },
  }),
});

// Matches against the computer and against friends live under /chess, but a level played against
// Oscar runs inside the course path on another URL. There, trust the page only once a real board
// is seen on it, and only while that board's canvas is still there.
let boardPath = null;

function onChessPage() {
  if (location.pathname.startsWith('/chess')) return true;
  boardCanvas();
  if (!source.verified()) return false;
  if (boardPath !== location.pathname) { boardPath = location.pathname; console.info(TAG, 'BOARD_PAGE', boardPath); }
  return true;
}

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

/** Once the board is found, only its part of the canvas is read: a 4K or ultrawide canvas is huge. */
let crop = null;

function readBoard() {
  const canvas = boardCanvas();
  if (!canvas) { reliable = false; board = null; coachStatus = 'Open a chess match'; return; }
  let observation;
  if (crop && (crop.canvas !== canvas || crop.x + crop.width > canvas.width || crop.y + crop.height > canvas.height)) crop = null;
  const region = crop || { x: 0, y: 0, width: canvas.width, height: canvas.height };
  try {
    const image = pixels.read(canvas, region.x, region.y, region.width, region.height);
    readBlocked = uniformImage(image);
    frameTransparent = transparentShare(image);
    observation = vision.read({
      width: image.width, height: image.height,
      rgb: (x, y) => { const i = (y * image.width + x) * 4; const d = image.data; return (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; },
    });
  } catch (error) {
    // A tainted canvas would throw here; report it rather than failing silently.
    lastError = BOARD_READ_ERROR;
    reliable = false;
    console.warn(TAG, 'BOARD_READ_ERROR', error);
    return;
  }
  if (lastError === BOARD_READ_ERROR) lastError = null;
  source.report(canvas, !!observation);
  if (observation) {
    // Back to whole-canvas pixels, then aim the next read at the board alone.
    observation.left += region.x;
    observation.top += region.y;
    const next = cropAround(observation, canvas.width, canvas.height);
    crop = next && { canvas, ...next };
  } else {
    crop = null;
  }
  const now = performance.now();
  observedAt = now;
  lastObservation = observation;
  reliable = tracker.accept(observation);
  if (observation && tracker.fen()) {
    const rect = canvas.getBoundingClientRect();
    const sx = rect.width / canvas.width, sy = rect.height / canvas.height;
    labelBoard = { left: rect.left + observation.left * sx, top: rect.top + observation.top * sy, size: observation.size * sx, whiteBottom: tracker.whiteBottom };
    labelSeenAt = now;
  }
  diagnose(observation, now);
  if (!reliable) {
    if (unreadableSince < 0) unreadableSince = now;
    board = null;
    issue = observation ? 'The moves on screen don’t match yet.' : vision.lastIssue;
    coachStatus = observation ? 'Confirming the position…' : 'Reading the board…';
    return;
  }
  unreadableSince = -1;
  issue = '';
  // Canvas pixels → viewport CSS pixels; the canvas may be scaled for the display density.
  const rect = canvas.getBoundingClientRect();
  const scaleX = rect.width / canvas.width, scaleY = rect.height / canvas.height;
  board = {
    left: rect.left + observation.left * scaleX,
    top: rect.top + observation.top * scaleY,
    size: observation.size * scaleX,
    whiteBottom: tracker.whiteBottom,
    selectedCell: observation.selectedCell,
    canvas,
  };
  myTurn = tracker.myTurn();
  const fen = tracker.fen();
  if (fen !== observedFen) {
    const previous = observedFen;
    observedFen = fen;
    terminal = tracker.terminal();
    console.info(TAG, 'BOARD_CONFIRMED', tracker.sideName(), fen);
    onNewPosition(previous, fen);
  }
  coachStatus = terminal ? 'Game over' : myTurn ? 'Your turn' : 'Opponent’s turn';
  pump();
}

// ---- Learning mode ---------------------------------------------------------------------------

const NEW_GAME_EVENTS = new Set(['start', 'start+1', 'midgame', 'side-fixed', 'manual']);

/**
 * The player says the detected colour is wrong: the board now on screen is read again with the
 * other side at the bottom. Moves graded so far were graded for the wrong side, so the game's
 * review starts over.
 */
function swapSide() {
  if (!alive()) return;
  const whiteBottom = !tracker.whiteBottom;
  console.info(TAG, 'SIDE_SET_BY_PLAYER', whiteBottom ? 'White' : 'Black');
  if (auto.enabled()) auto.pause('Colour changed · tap Auto to play on');
  tracker.setSide(whiteBottom, lastObservation);
  observedFen = null;
  board = null;
  reliable = false;
  startGame();
  tick();
}

/**
 * Called once per newly confirmed position: queues the moves just played for grading (the
 * opponent's too). Every game is graded, Learn or not, so 📊 Review always has the game; Learn only
 * shows each grade as it comes. Moves Auto-play makes are Stockfish's own, so they are not graded.
 */
function onNewPosition(previous, fen) {
  if (!previous || NEW_GAME_EVENTS.has(tracker.lastEvent)) startGame();
  if (terminal) gameOver = true;
  if (!previous || NEW_GAME_EVENTS.has(tracker.lastEvent) || auto.enabled()) { finishIfReady(); return; }
  const moves = findMoves(previous, fen);
  if (!moves) return;
  const mine = tracker.whiteBottom ? 'w' : 'b';
  for (const move of moves) {
    const opponent = move.color !== mine;
    const [, , , , , number] = move.before.split(' ');
    const ended = new Chess(move.after).isGameOver();
    jobs.push({ ...move, opponent, moveLabel: `${number}${move.color === 'w' ? '.' : '…'}`, terminal: ended });
    if (!opponent) verdict = { pending: true, san: move.san };
    if (ended) gameOver = true;
  }
  gradeJobs();
}

/**
 * A new game. The old game's review is kept for 📊 Review but not shown: popping it up as the new
 * game starts (when the old game's end was missed) only got in the way.
 */
function startGame() {
  if (review.moves.length) previousGame = { mine: review.summary(), opponent: opponentReview.summary() };
  reviewCard.hide();
  review = new Review();
  opponentReview = new Review();
  jobs = [];
  verdict = null;
  opponentVerdict = null;
  gameOver = false;
  reviewShown = false;
}

/** Grades every queued move whose analyses are in, oldest first. */
function gradeJobs() {
  while (jobs.length) {
    const job = jobs[0];
    const pre = analyses.get(job.before);
    if (!pre) break;
    let after;
    if (job.terminal) after = terminalScore(job.after);
    else {
      const post = analyses.get(job.after);
      if (!post) break;
      after = negate(post.result.score);
    }
    jobs.shift();
    const before = pre.result.score;
    if (!before || !after) continue; // the engine gave no score: skip rather than guess
    const graded = grade({ before, after, played: job.uci, best: pre.result.move });
    const entry = { ...job, ...graded, fen: job.before, bestUci: pre.result.move, whiteBottom: tracker.whiteBottom, before, after, bestSan: sanOf(job.before, pre.result.move), line: lineOf(job.before, pre.result.variation) };
    // Why: the ideas behind Stockfish's move (or the move played, when it was as good), what the
    // played move got wrong, and for the opponent's move what it threatens.
    const reply = !job.terminal && analyses.get(job.after) ? analyses.get(job.after).result.move : '';
    if (job.opponent) entry.why = reasonsFor(job.before, job.uci).filter((t) => !t.startsWith('A quiet') && !t.startsWith('Stockfish’s top')).slice(0, 2);
    else {
      entry.why = graded.kind === 'best' ? reasonsFor(job.before, job.uci, job.uci === pre.result.move ? pre.result : {}) : reasonsFor(job.before, pre.result.move, pre.result);
      entry.problems = graded.kind === 'best' || graded.kind === 'good' ? [] : problemsWith(job.before, job.uci, reply);
    }
    if (job.opponent) { opponentReview.add(entry); opponentVerdict = entry; }
    else { review.add(entry); verdict = entry; }
    console.info(TAG, job.opponent ? 'GRADED_OPPONENT' : 'GRADED', job.san, graded.kind, 'best=' + entry.bestSan, 'drop=' + graded.drop.toFixed(3));
  }
  finishIfReady();
}

function finishIfReady() {
  if ((gameOver || auto.waitingForNextGame()) && !jobs.length && review.moves.length && !reviewShown) {
    reviewShown = true;
    reviewCard.show(review.summary(), true, opponentReview.summary());
  }
}

function toggleLearn() {
  learnOn = !learnOn;
  chrome.storage.local.set({ learnOn }).catch(() => {});
  console.info(TAG, learnOn ? 'LEARN_ON' : 'LEARN_OFF');
  pump();
  render();
}

function toggleReview() {
  if (reviewCard.visible()) reviewCard.hide();
  else if (!review.moves.length && previousGame) reviewCard.show(previousGame.mine, true, previousGame.opponent, 'Previous game');
  else reviewCard.show(review.summary(), gameOver, opponentReview.summary());
}

/** Debug mode only: logs state changes and saves a capture when the board stays unconfirmed. */
function diagnose(observation, now) {
  if (!debug.enabled()) return;
  const signature = [reliable, tracker.lastEvent, tracker.whiteBottom, observation ? 'seen' : vision.lastIssue].join('|');
  if (signature !== lastSignature) {
    lastSignature = signature;
    debug.log('state', { reliable, event: tracker.lastEvent, whiteBottom: tracker.whiteBottom,
      fen: tracker.fen(), issue: observation ? '' : vision.lastIssue, transparent: +frameTransparent.toFixed(2) });
  }
  if (observation) boardPage = location.pathname;
  if (boardPage !== location.pathname) { troubleSince = -1; return; }
  let reason = '';
  if (frameTransparent > 0.9) reason = 'blank-frame';
  // A side that changes as a new game starts is PvP drawing the board White-side-down first.
  else if (reliable && lastSide !== null && lastSide !== tracker.whiteBottom && !NEW_GAME_EVENTS.has(tracker.lastEvent)) reason = 'side-changed';
  if (reliable) lastSide = tracker.whiteBottom;
  if (reliable) troubleSince = -1;
  else if (troubleSince < 0) troubleSince = now;
  if (!reason && troubleSince >= 0 && now - troubleSince > 3000) reason = observation ? 'not-confirmed-' + tracker.lastEvent : 'no-board';
  debug.watch(reason);
}

/** The next position the engine should look at: the player's current turn first, then grading. */
function wantedAnalysis() {
  if (reliable && myTurn && !terminal && observedFen && (tipOn || learnOn || auto.enabled()) && !analyses.has(observedFen)) return observedFen;
  for (const job of jobs) {
    if (!analyses.has(job.before)) return job.before;
    if (!job.terminal && !analyses.has(job.after)) return job.after;
  }
  return null;
}

/** Runs one engine search at a time; called every tick and after each result. */
function pump() {
  if (retired) return;
  if (analyzing || performance.now() < engineRetryAt) return;
  const fen = wantedAnalysis();
  if (!fen) return;
  analyzing = true;
  chrome.runtime.sendMessage({ type: 'analyze', fen }).then((result) => {
    if (!result || result.error) throw new Error(result ? result.error : 'No engine response');
    const tip = explain(fen, result);
    if (tip) tip.reasons = reasonsFor(fen, result.move, result);
    analyses.set(fen, { result, tip });
    if (analyses.size > 80) analyses.delete(analyses.keys().next().value);
    lastError = null;
    if (tip) console.info(TAG, 'ENGINE_BESTMOVE', result.move, 'depth=' + result.depth);
    else console.warn(TAG, 'ENGINE_NO_TIP', result.move, fen);
  }).catch((error) => {
    lastError = 'Engine hiccup · retrying';
    engineRetryAt = performance.now() + 1500;
    console.warn(TAG, 'ENGINE_ERROR', error);
  }).finally(() => {
    analyzing = false;
    gradeJobs();
    runAuto();
    render();
    pump();
  });
}

// ---- Auto-play -------------------------------------------------------------------------------

function position() {
  if (!board || !reliable) return null;
  return { fen: observedFen, whiteBottom: board.whiteBottom, myTurn, seenAt: observedAt,
    left: board.left, top: board.top, size: board.size, selectedCell: board.selectedCell, terminal };
}

/**
 * Firefox runs content scripts behind Xray wrappers: an event built from the script's own
 * constructors can reach the page with fields it cannot read. There, the page's constructors and
 * cloneInto() build page-native events; Chrome uses the script's constructors directly.
 */
const pageWindow = typeof window.wrappedJSObject === 'object' && typeof cloneInto === 'function' ? window.wrappedJSObject : null;
function pageEvent(type, kind, init) {
  if (!pageWindow) return new (kind === 'pointer' ? PointerEvent : MouseEvent)(type, { ...init, view: window });
  const Ctor = kind === 'pointer' ? pageWindow.PointerEvent : pageWindow.MouseEvent;
  // No 'view' here: cloneInto cannot copy a window object and would throw, cancelling every tap.
  return new Ctor(type, cloneInto(init, pageWindow));
}

/** Synthesizes the pointer sequence of a real tap on the board canvas. */
function tap(canvas, x, y) {
  const base = { bubbles: true, cancelable: true, composed: true, clientX: x, clientY: y, screenX: x, screenY: y };
  const pointer = { ...base, pointerId: 1, pointerType: 'mouse', isPrimary: true, width: 1, height: 1 };
  const send = (type, kind, init) => canvas.dispatchEvent(pageEvent(type, kind, init));
  send('pointerover', 'pointer', pointer);
  send('pointerenter', 'pointer', { ...pointer, bubbles: false });
  send('mousemove', 'mouse', base);
  send('pointermove', 'pointer', pointer);
  send('pointerdown', 'pointer', { ...pointer, button: 0, buttons: 1, pressure: 0.5 });
  send('mousedown', 'mouse', { ...base, button: 0, buttons: 1 });
  send('pointerup', 'pointer', { ...pointer, button: 0, buttons: 0 });
  send('mouseup', 'mouse', { ...base, button: 0, buttons: 0 });
  send('click', 'mouse', { ...base, button: 0, buttons: 0 });
}

function runAuto() {
  if (!alive()) return;
  if (!auto.enabled()) return;
  const now = performance.now();
  const foreground = document.visibilityState === 'visible' && onChessPage() && !!boardCanvas();
  const analysis = analyses.get(observedFen);
  const action = auto.next(now, position(), analysis && observedFen, analysis && analysis.tip, foreground);
  if (!action) return;
  const canvas = board.canvas;
  console.info(TAG, 'AUTO_TAP_MOVE', action.move, 'attempt=' + action.attempt);
  const destination = () => {
    if (!alive() || !auto.pending(action)) return;
    tap(canvas, action.toX, action.toY);
    auto.complete(action, true, performance.now());
    if (action.move.length === 5) promotionFen = action.fen;
    console.info(TAG, 'AUTO_MOVE_SENT', action.move);
    render();
  };
  if (action.sourceSelected) destination();
  else { tap(canvas, action.fromX, action.fromY); setTimeout(destination, 300); }
}

function toggleAuto() {
  if (auto.enabled()) {
    auto.pause('Auto-play stopped · you can play yourself');
    console.info(TAG, 'AUTO_PAUSED');
  } else {
    auto.start(performance.now());
    promotionFen = null;
    console.info(TAG, 'AUTO_STARTED');
    pump();
    runAuto();
  }
  render();
}

/** Hint stays on until it is turned off, in Learn mode too, and suggests a move on every turn. */
function setTip(enabled) {
  tipOn = enabled;
  if (enabled) pump();
  console.info(TAG, enabled ? 'TIP_ON' : 'TIP_OFF');
  render();
}

// ---- Presentation ----------------------------------------------------------------------------

function render() {
  if (retired) return;
  const now = performance.now();
  const analysis = analyses.get(observedFen);
  const fresh = now - observedAt < STALE_MS;
  const hinted = tipOn;
  const ready = hinted && reliable && fresh && myTurn && !!analysis && !!analysis.tip && !!board;
  const view = withDebug(viewFor(now, analysis, ready), now);
  // The colour chip shows once a board is seen, so a wrong side can be fixed even while it blocks reading.
  const sideChip = lastObservation && onChessPage()
    ? { text: tracker.whiteBottom ? '♔ White' : '♚ Black', manual: tracker.sideSource === 'manual' } : null;
  dock.update({ ...view, side: sideChip, expanded, tipOn: hinted, autoOn: auto.enabled(), learnOn, coordsOn });
  arrow.update(ready ? { board, tip: analysis.tip } : null);
  // a–h and 1–8 on the board, which Duolingo leaves out, so the squares named in hints can be found.
  coordinates.update(coordsOn && labelBoard && now - labelSeenAt < LABEL_HOLD_MS && dock.rect() ? labelBoard : null);
}

/** What the dock shows: a status line with a coloured dot, and an optional card below it. */
function viewFor(now, analysis, ready) {
  const side = '';
  const unclear = unreadableSince >= 0 && now - unreadableSince > 4000 && issue
    ? (issue.startsWith('cell=') ? 'Some squares are unclear.' : issue) : '';
  const note = (text, tone = 'subtle') => ({ note: text, tone });

  // Auto-play states first: they say what the extension is doing on the board.
  if (auto.enabled() || auto.waitingForNextGame()) {
    if (auto.promotionPending() && promotionFen) return { label: side + 'Choose a promotion', tone: 'yellow', card: note('Pick the promotion piece on the board.') };
    if (auto.waitingForNextGame()) return { label: 'Game over', tone: 'blue', card: note('Open a new game to continue.') };
    if (auto.waitingForBoard()) return { label: side + 'Re-reading the board…', tone: 'yellow', card: unclear ? note(unclear) : null };
    if (auto.waitingForMove()) return { label: side + 'Checking the move…', tone: 'yellow', card: null };
  }
  if (lastError) return { label: side + coachStatus, tone: 'red', card: note(lastError) };
  if (!reliable && readBlocked) {
    return { label: 'Board blocked by the browser', tone: 'red', card: note('The browser returned a blank picture of the board, which usually means '
      + 'Firefox’s tracking protection is blocking canvas reads.\nClick the shield icon in the address bar and turn off '
      + 'Enhanced Tracking Protection for duolingo.com, then reload the page.') };
  }
  if (!reliable) {
    const card = onChessPage() ? note('Keep the whole board visible on screen.' + (unclear ? '\n' + unclear : '')) : null;
    return { label: coachStatus, tone: tipOn || learnOn ? 'yellow' : 'subtle', card };
  }
  if (gameOver || terminal) {
    return { label: 'Game over', tone: 'green',
      card: review.moves.length ? note('Tap 📊 Review to see how you did.') : null };
  }
  if (learnOn && verdict && verdict.pending) {
    return { label: `Grading ${verdict.san}…`, tone: 'purple', card: note('Comparing your move with Stockfish.') };
  }
  // Learn mode also grades the opponent; their last move is shown under whatever else is up.
  const theirs = learnOn && opponentVerdict ? [opponentBlock(opponentVerdict)] : null;
  if (ready) return { label: side + 'Your turn', tone: 'green', card: { ...tipCard(analysis), extras: theirs } };
  if (auto.enabled()) return { label: side + (myTurn ? 'Auto is thinking…' : 'Auto · opponent’s turn'), tone: 'blue', card: null };
  // Learning mode: the grade of the last move stays up until the player moves again, since the
  // opponent usually replies before it could be read.
  if (learnOn) {
    const label = side + (!myTurn ? 'Opponent’s turn' : tipOn ? 'Your turn · finding a hint…' : 'Your turn · guess!');
    const tone = myTurn ? 'purple' : 'subtle';
    if (verdict) return { label, tone, card: { ...verdictCard(verdict, 'Your last move', board.whiteBottom), extras: theirs } };
    if (myTurn) return { label, tone, card: { ...note('Play your move; Stockfish will grade it.\nStuck? Tap ♞ Hint.'), extras: theirs } };
    return { label, tone, card: theirs ? { extras: theirs } : null };
  }
  if (tipOn && myTurn) return { label: side + 'Thinking…', tone: 'yellow', card: null };
  if (!tipOn && !auto.enabled() && auto.note) return { label: side + coachStatus, tone: 'subtle', card: note(auto.note) };
  return { label: side + coachStatus, tone: tipOn ? 'green' : 'subtle',
    card: !tipOn && myTurn ? note('Tap ♞ Hint for the best move, or 🎓 Learn to practise guessing it.') : null };
}

/** Debug mode: adds what detection sees to the dock, so a screenshot of it says what went wrong. */
function withDebug(view, now) {
  if (!debug.enabled()) return view;
  const stats = pixels.stats();
  const count = (m) => `${m.ok}✓ ${m.blank}∅ ${m.plain}▢ ${m.error}✗ ${m.ms}ms`;
  const rows = [
    ['Event', `${tracker.lastEvent} · stable ${tracker.stableCount}`],
    ['Vision', vision.lastIssue || (lastObservation ? 'read ok' : '—')],
    ['Read', `${stats.used || stats.preferred}`],
    ['draw', count(stats.draw)],
    ['context', count(stats.context)],
    ['Readback', readback.error ? `error: ${readback.error}` : readback.changedPixels ? `altered ${readback.changedPixels}px (±${readback.worstDifference})` : 'exact'],
  ];
  if (stats.plainColor) rows.push(['Plain', stats.plainColor]);
  if (stats.lastError) rows.push(['Error', stats.lastError]);
  if (captureNote && (now - captureNote.at < 8000 || captureNote.text.startsWith('Capture failed'))) rows.push(['Capture', captureNote.text]);
  return { ...view, card: { ...(view.card || {}), debug: rows } };
}

/** The hint card: which piece goes where in words (the arrow shows it on the board), and why. */
function tipCard(analysis) {
  const { result, tip } = analysis;
  const rows = [];
  if (result.score) rows.push(['Eval', formatScore(result.score)]);
  const line = lineOf(observedFen, result.variation, 4);
  if (line) rows.push(['Line', line]);
  const why = tip.reasons && tip.reasons.length ? tip.reasons.map((reason) => '• ' + reason).join('\n') : tip.feature;
  return { caption: 'Best move · follow the arrow', title: `${tip.glyphTitle.split(' ')[0]} ${moveWords(observedFen, result.move)}`,
    note: 'Why:\n' + why, rows };
}

/** True once this script's extension was reloaded or removed; chrome.* calls then throw. */
function orphaned() {
  try { return !chrome.runtime || !chrome.runtime.id; } catch { return true; }
}

let retired = false;
/**
 * A copy that was orphaned (extension reloaded) or replaced by a newer copy in this tab removes its
 * own UI and listeners and stops; the newer copy takes over.
 */
function retire(reason) {
  if (retired) return;
  retired = true;
  clearTimeout(timer);
  auto.pause('');
  dock.destroy();
  arrow.destroy();
  coordinates.destroy();
  reviewCard.destroy();
  debug.destroy();
  document.removeEventListener('visibilitychange', tick);
  window.removeEventListener('resize', render);
  window.removeEventListener('scroll', onScroll, true);
  try { chrome.runtime.onMessage.removeListener(onMessage); } catch { /* extension context gone */ }
  console.info(TAG, 'RETIRED ·', reason);
}

/** Checked before anything acts on the page; retires this copy when it should no longer run. */
function alive() {
  if (retired) return false;
  if (orphaned()) retire('extension was updated or reloaded');
  else if (!instance.owns()) retire('a newer copy took over this tab');
  return !retired;
}

function tick() {
  clearTimeout(timer);
  if (!alive()) return;
  const active = onChessPage();
  dock.setVisible(active && dock.wanted());
  if (active && document.visibilityState === 'visible') {
    readBoard();
    runAuto();
  } else {
    arrow.update(null);
    coordinates.update(null);
  }
  if (active) render();
  timer = setTimeout(tick, auto.enabled() ? 250 : 400);
}

function onMessage(message) {
  if (message.type === 'toggle-dock' && alive()) { dock.toggleWanted(); tick(); }
}
function onScroll() { board = null; labelBoard = null; arrow.update(null); coordinates.update(null); }
chrome.runtime.onMessage.addListener(onMessage);
document.addEventListener('visibilitychange', tick);
window.addEventListener('resize', render);
window.addEventListener('scroll', onScroll, true);
tick();
