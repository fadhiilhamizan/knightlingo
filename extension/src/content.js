// The Chrome counterpart of TipService.java: reads Duolingo's board canvas, tracks the game,
// asks the engine for a move, draws the arrow and the dock, and plays moves when Auto-play is on.
import pieces from '../../app/src/main/assets/pieces.bin';
import { BoardVision } from './vision.js';
import { GameTracker } from './tracker.js';
import { AutoPlay } from './autoplay.js';
import { explain } from './movetip.js';
import { createDock } from './dock.js';
import { createArrow } from './arrow.js';
import { createDebug, transparentShare } from './debug.js';
import { Chess } from 'chess.js';
import { Review, findMoves, grade, negate, terminalScore, sanOf, lineOf, verdictText } from './coach.js';
import { createReviewCard } from './review.js';

const TAG = '[ChessTip]';
const STALE_MS = 1500;

const vision = new BoardVision(pieces.buffer.slice(pieces.byteOffset, pieces.byteOffset + pieces.byteLength));
// No game state is carried across page loads: on the web a reload starts a new match, and an old
// side or position resumed into a new game made the tip move the opponent's pieces. A tab opened
// mid-game reads the position off the board instead (GameTracker's cold start).
try { sessionStorage.removeItem('chesstip.game'); } catch { /* storage blocked */ }
const tracker = new GameTracker();
const auto = new AutoPlay();
const work = new OffscreenCanvas(1, 1);
const workContext = work.getContext('2d', { willReadFrequently: true });

let tipOn = false;
let reliable = false;
let myTurn = false;
let terminal = false;
let observedFen = null;
let observedAt = 0;
let board = null; // {left, top, size, whiteBottom, selectedCell} in viewport CSS pixels
/** Engine results by FEN: {result: {move, variation, depth, score}, tip}. */
const analyses = new Map();
let analyzing = false;
let engineRetryAt = 0;
// Learning mode: the player's moves are graded against Stockfish and summed up after the game.
let learnOn = false;
let review = new Review();
let jobs = []; // moves waiting for their two analyses: {before, after, san, uci, moveLabel, terminal}
let verdict = null; // the latest graded move, or {pending, san} while it is being graded
let gameOver = false;
let reviewShown = false;
let lastError = null;
let coachStatus = 'Open a chess match';
let unreadableSince = -1;
let issue = '';
let expanded = false;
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
  onCapture: () => debug.capture('manual'),
});
const arrow = createArrow();
const reviewCard = createReviewCard();
chrome.storage.local.get('learnOn').then((stored) => { learnOn = stored.learnOn === true; render(); }).catch(() => {});
const debug = createDebug({
  boardCanvas: () => boardCanvas(),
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
    },
    tracker: {
      fen: tracker.fen(), whiteBottom: tracker.whiteBottom, myTurn: tracker.myTurn(),
      lastEvent: tracker.lastEvent, desync: tracker.desync, stableCount: tracker.stableCount,
    },
    content: { reliable, coachStatus, issue, observedFen, tipOn, autoOn: auto.enabled(), learnOn, gradedMoves: review.moves.length, pendingGrades: jobs.length },
  }),
});

function onChessPage() { return location.pathname.startsWith('/chess'); }

const probe = new OffscreenCanvas(24, 24);
const probeContext = probe.getContext('2d', { willReadFrequently: true });

/** True when a canvas currently holds (almost) no drawn pixels. */
function blankCanvas(canvas) {
  try {
    probeContext.clearRect(0, 0, 24, 24);
    probeContext.drawImage(canvas, 0, 0, 24, 24);
    const alpha = probeContext.getImageData(0, 0, 24, 24).data;
    let drawn = 0;
    for (let i = 3; i < alpha.length; i += 4) if (alpha[i] > 0) drawn++;
    return drawn < 24 * 24 * 0.05;
  } catch {
    return false; // unreadable: let readBoard report it
  }
}

/**
 * Duolingo draws the whole board on one square canvas. A PvP match also stacks an empty canvas of
 * the same size on top of it and wide overlay canvases, so pick the largest square one that
 * actually has pixels.
 */
function boardCanvas() {
  const squares = [...document.querySelectorAll('canvas')].map((canvas) => ({ canvas, rect: canvas.getBoundingClientRect() }))
    .filter(({ canvas, rect }) => rect.width >= 200 && rect.height >= 200 && canvas.width >= 200
      && Math.abs(rect.width - rect.height) <= rect.width * 0.1)
    .sort((a, b) => b.rect.width * b.rect.height - a.rect.width * a.rect.height);
  const drawn = squares.find(({ canvas }) => !blankCanvas(canvas));
  return (drawn || squares[0] || {}).canvas || null;
}

function readBoard() {
  const canvas = boardCanvas();
  if (!canvas) { reliable = false; board = null; coachStatus = 'Open a chess match'; return; }
  if (work.width !== canvas.width || work.height !== canvas.height) { work.width = canvas.width; work.height = canvas.height; }
  workContext.clearRect(0, 0, work.width, work.height);
  workContext.drawImage(canvas, 0, 0);
  let observation;
  try {
    const image = workContext.getImageData(0, 0, work.width, work.height);
    frameTransparent = transparentShare(image);
    observation = vision.read({
      width: image.width, height: image.height,
      rgb: (x, y) => { const i = (y * image.width + x) * 4; const d = image.data; return (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; },
    });
  } catch (error) {
    // A tainted canvas would throw here; report it rather than failing silently.
    lastError = 'Can’t read this board';
    console.warn(TAG, 'BOARD_READ_ERROR', error);
    return;
  }
  const now = performance.now();
  observedAt = now;
  lastObservation = observation;
  reliable = tracker.accept(observation);
  diagnose(observation, now);
  if (!reliable) {
    if (unreadableSince < 0) unreadableSince = now;
    board = null;
    issue = observation ? 'The moves on screen don’t match yet.' : vision.lastIssue;
    coachStatus = observation ? 'Confirming moves' : 'Reading the board';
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

const NEW_GAME_EVENTS = new Set(['start', 'start+1', 'midgame']);

/** Called once per newly confirmed position: queues the player's own moves for grading. */
function onNewPosition(previous, fen) {
  if (!previous || NEW_GAME_EVENTS.has(tracker.lastEvent)) startGame();
  if (terminal) gameOver = true;
  if (!previous || NEW_GAME_EVENTS.has(tracker.lastEvent) || !learnOn || auto.enabled()) { finishIfReady(); return; }
  const moves = findMoves(previous, fen);
  if (!moves) return;
  const mine = tracker.whiteBottom ? 'w' : 'b';
  for (const move of moves) {
    if (move.color !== mine) continue;
    const [, , , , , number] = move.before.split(' ');
    const ended = new Chess(move.after).isGameOver();
    jobs.push({ ...move, moveLabel: `${number}${move.color === 'w' ? '.' : '…'}`, terminal: ended });
    verdict = { pending: true, san: move.san };
    if (ended) gameOver = true;
  }
  gradeJobs();
}

/** A new game: the finished one's review is shown first, if it was not yet. */
function startGame() {
  if (review.moves.length && !reviewShown) reviewCard.show(review.summary(), true);
  review = new Review();
  jobs = [];
  verdict = null;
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
    const entry = { ...job, ...graded, before, after, bestSan: sanOf(job.before, pre.result.move), line: lineOf(job.before, pre.result.variation) };
    review.add(entry);
    verdict = entry;
    console.info(TAG, 'GRADED', job.san, graded.kind, 'best=' + entry.bestSan, 'drop=' + graded.drop.toFixed(3));
  }
  finishIfReady();
}

function finishIfReady() {
  if ((gameOver || auto.waitingForNextGame()) && !jobs.length && review.moves.length && !reviewShown) {
    reviewShown = true;
    reviewCard.show(review.summary(), true);
  }
}

function toggleLearn() {
  learnOn = !learnOn;
  // Guess first: the arrow stays hidden until the move is played (♞ still gives a hint).
  if (learnOn) tipOn = false;
  chrome.storage.local.set({ learnOn }).catch(() => {});
  console.info(TAG, learnOn ? 'LEARN_ON' : 'LEARN_OFF');
  pump();
  render();
}

function toggleReview() {
  if (reviewCard.visible()) reviewCard.hide();
  else reviewCard.show(review.summary(), gameOver);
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
  else if (reliable && lastSide !== null && lastSide !== tracker.whiteBottom) reason = 'side-changed';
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
  if (analyzing || performance.now() < engineRetryAt) return;
  const fen = wantedAnalysis();
  if (!fen) return;
  analyzing = true;
  chrome.runtime.sendMessage({ type: 'analyze', fen }).then((result) => {
    if (!result || result.error) throw new Error(result ? result.error : 'No engine response');
    const tip = explain(fen, result);
    analyses.set(fen, { result, tip });
    if (analyses.size > 80) analyses.delete(analyses.keys().next().value);
    lastError = null;
    if (tip) console.info(TAG, 'ENGINE_BESTMOVE', result.move, 'depth=' + result.depth);
    else console.warn(TAG, 'ENGINE_NO_TIP', result.move, fen);
  }).catch((error) => {
    lastError = 'Engine hiccup · Retrying';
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

/** Synthesizes the pointer sequence of a real tap on the board canvas. */
function tap(canvas, x, y) {
  const base = { bubbles: true, cancelable: true, composed: true, clientX: x, clientY: y, screenX: x, screenY: y, view: window };
  const pointer = { ...base, pointerId: 1, pointerType: 'mouse', isPrimary: true, width: 1, height: 1 };
  canvas.dispatchEvent(new PointerEvent('pointerover', pointer));
  canvas.dispatchEvent(new PointerEvent('pointerenter', { ...pointer, bubbles: false }));
  canvas.dispatchEvent(new MouseEvent('mousemove', base));
  canvas.dispatchEvent(new PointerEvent('pointermove', pointer));
  canvas.dispatchEvent(new PointerEvent('pointerdown', { ...pointer, button: 0, buttons: 1, pressure: 0.5 }));
  canvas.dispatchEvent(new MouseEvent('mousedown', { ...base, button: 0, buttons: 1 }));
  canvas.dispatchEvent(new PointerEvent('pointerup', { ...pointer, button: 0, buttons: 0 }));
  canvas.dispatchEvent(new MouseEvent('mouseup', { ...base, button: 0, buttons: 0 }));
  canvas.dispatchEvent(new MouseEvent('click', { ...base, button: 0, buttons: 0 }));
}

function runAuto() {
  if (!auto.enabled()) return;
  const now = performance.now();
  const foreground = document.visibilityState === 'visible' && onChessPage() && !!boardCanvas();
  const analysis = analyses.get(observedFen);
  const action = auto.next(now, position(), analysis && observedFen, analysis && analysis.tip, foreground);
  if (!action) return;
  const canvas = board.canvas;
  console.info(TAG, 'AUTO_TAP_MOVE', action.move, 'attempt=' + action.attempt);
  const destination = () => {
    if (!auto.pending(action)) return;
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
    auto.pause('Auto-play stopped · You can play manually');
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

function setTip(enabled) {
  tipOn = enabled;
  if (enabled) pump();
  console.info(TAG, enabled ? 'TIP_ON' : 'TIP_OFF');
  render();
}

// ---- Presentation ----------------------------------------------------------------------------

function render() {
  const now = performance.now();
  const analysis = analyses.get(observedFen);
  const fresh = now - observedAt < STALE_MS;
  const ready = tipOn && reliable && fresh && myTurn && !!analysis && !!analysis.tip && !!board;
  const waiting = auto.enabled() && (auto.waitingForBoard() || auto.waitingForMove());
  const side = board ? (board.whiteBottom ? '♔ ' : '♚ ') : '';
  const label = side + (auto.waitingForNextGame() ? 'Next game' : waiting ? 'Confirming' : coachStatus);
  const unreadable = unreadableSince >= 0 && now - unreadableSince > 4000 && issue
    ? '\n' + (issue.startsWith('cell=') ? 'Some squares are unclear.' : issue) : '';
  const detail = auto.promotionPending() && promotionFen ? 'Choose the promotion piece on the board.'
    : auto.waitingForNextGame() ? 'The game is over.\nOpen a new game to continue.'
    : auto.waitingForBoard() ? 'Re-reading the board.\nAuto-play continues when it is confirmed.' + unreadable
    : auto.waitingForMove() ? 'Checking that the move was applied.\nRetrying if needed.'
    : ready ? `${analysis.tip.glyphTitle}\n${analysis.tip.feature}\n${analysis.tip.continuation}`
    : lastError ? lastError
    : !auto.enabled() && auto.note ? auto.note
    : !tipOn ? (auto.enabled() ? 'Auto-play in progress' : 'Turn on Tip for a suggestion')
    : reliable && myTurn ? 'Calculating…'
    : !reliable && onChessPage() ? 'Keep the board visible' + unreadable : '';
  const dot = lastError ? 'red' : ready ? 'green' : waiting || (tipOn && !reliable) ? 'yellow'
    : auto.enabled() ? 'blue' : tipOn ? 'green' : 'subtle';
  const learning = learnOn && !auto.enabled() && onChessPage() ? learnText(side, ready) : null;
  dock.update({
    label: learning ? learning.label : label, detail: learning ? learning.detail : detail,
    expanded, dot: learning ? learning.dot : dot, tipOn, autoOn: auto.enabled(), learnOn, emphasize: ready || !!learning,
  });
  arrow.update(ready ? { board, tip: analysis.tip } : null);
}

/** Dock text in learning mode, or null to fall back to the usual text. */
function learnText(side, hinted) {
  const hint = '\n♞ = petunjuk · tekan lama 🎓 = ulasan';
  if (gameOver || terminal) return { label: side + 'Permainan selesai', detail: 'Tekan lama 🎓 untuk ulasan.', dot: 'green' };
  if (verdict && verdict.pending) return { label: `⏳ Menilai ${verdict.san}`, detail: 'Membandingkan langkahmu dengan Stockfish…', dot: 'yellow' };
  if (!reliable) return null;
  if (myTurn && !hinted) {
    const before = verdict ? `\nSebelumnya: ${verdictText(verdict).label}` : '';
    return { label: side + 'Giliranmu · tebak!', detail: 'Cari langkah terbaik, lalu mainkan.' + before + hint, dot: 'blue' };
  }
  if (!myTurn && verdict) return verdictText(verdict);
  return null;
}

/** True once this script's extension was reloaded or removed; chrome.* calls then throw. */
function orphaned() {
  try { return !chrome.runtime || !chrome.runtime.id; } catch { return true; }
}

let retired = false;
/** An orphaned copy removes its own dock and arrow and stops; the new copy takes over. */
function retire() {
  if (retired) return;
  retired = true;
  clearTimeout(timer);
  dock.destroy();
  arrow.destroy();
  reviewCard.destroy();
  console.info(TAG, 'RETIRED · extension was updated or reloaded');
}

function tick() {
  clearTimeout(timer);
  if (retired) return;
  if (orphaned()) { retire(); return; }
  const active = onChessPage();
  dock.setVisible(active && dock.wanted());
  if (active && document.visibilityState === 'visible') {
    readBoard();
    runAuto();
  } else {
    arrow.update(null);
  }
  if (active) render();
  timer = setTimeout(tick, auto.enabled() ? 250 : 400);
}

chrome.runtime.onMessage.addListener((message) => {
  if (message.type === 'toggle-dock') { dock.toggleWanted(); tick(); }
});
document.addEventListener('visibilitychange', tick);
window.addEventListener('resize', () => render());
window.addEventListener('scroll', () => { board = null; arrow.update(null); }, true);
tick();
