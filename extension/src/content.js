// The Chrome counterpart of TipService.java: reads Duolingo's board canvas, tracks the game,
// asks the engine for a move, draws the arrow and the dock, and plays moves when Auto-play is on.
import { save, forget, storageFailed, storageFailure } from './store.js';
import pieces from '../../app/src/main/assets/pieces.bin';
import { BoardVision } from './vision.js';
import { GameTracker } from './tracker.js';
import { AutoPlay } from './autoplay.js';
import { explain } from './movetip.js';
import { createDock } from './dock.js';
import { createArrow } from './arrow.js';
import { createCoordinates } from './coords.js';
import { createDebug, transparentShare } from './debug.js';
import { createPixelReader, uniformImage } from './pixels.js';
import { Chess } from 'chess.js';
import { Review, findMoves, grade, negate, terminalScore, sanOf, lineOf, verdictCard, opponentBlock, formatScore, moveWords } from './coach.js';
import { createReviewCard } from './review.js';
import { GameRecord } from './gamerecord.js';
import { puzzleFrom, addPuzzles, practiceOrder, isAnswer, puzzleCard, reviewed, practiseLabel } from './puzzles.js';
import { mistakeTheme, addTheme } from './themes.js';
import { archive, addToHistory, restore, historyLine, resultAt } from './games.js';
import { trainerChoices, startTraining, trainerSquare, trainerReveal, trainerCard, choiceCard } from './trainer.js';
import { createEvalBar } from './evalbar.js';
import { applyPalette } from './palette.js';
import { makeBackup, backupName, readBackup, downloadText, pickText } from './backup.js';
import { checkDue, compareVersions, RELEASES_PAGE } from './update.js';
import { emptyStats, addGame, statsSummary } from './stats.js';
import { claimTab } from './instance.js';
import { cropAround } from './boardsource.js';
import { createBoardPage } from './boardpage.js';
import { tap } from './pagetap.js';
import { reasonsFor, problemsWith, threatOf, looseSquares } from './reasons.js';
import { createMarkers, markerDots } from './markers.js';
import { opponentOptions, optionsCard, parsePick, OPTION_LINES } from './options.js';
import { InfoHistory } from './history.js';
import { findPromotionChoices } from './promotion.js';
import { TOUR, tourCard } from './tour.js';
import openingList from '../../app/src/main/assets/openings.tsv';
import { parseOpenings, openingAt, openingCard } from './openings.js';

const OPENINGS = parseOpenings(openingList);
/** The opening block is shown until this move number; after it the game has left the opening. */
const OPENING_UNTIL_MOVE = 15;
import { normalize, settingsCard } from './settings.js';
import { hintStep, LAST_STEP } from './hint.js';
import { lineAhead, lineRows, LINE_COLORS } from './hintline.js';
import { ELO_MIN, ELO_MAX, parseTarget, direction, reached, autoGoalFor, userIdFromCookie, eloFrom, nextStep, goalLabel } from './elogoal.js';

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
/** The page and the canvas the board is on (see boardpage.js). */
const { onChessPage, boardCanvas, source } = createBoardPage({ pixels, pieces, tag: TAG });
/** Whether this browser returns canvas pixels unchanged (Firefox's fingerprinting protection may not). */
const readback = pixels.selfTest();
/** Colour noise up to this much per channel (Chrome's ±1 rounding) is harmless to the templates. */
const READBACK_TOLERANCE = 2;
if (readback.error || readback.worstDifference > READBACK_TOLERANCE) console.warn(TAG, 'CANVAS_READBACK_ALTERED', readback);
else if (readback.changedPixels) console.info(TAG, 'CANVAS_READBACK_ROUNDED', readback);

let tipOn = false;
/** Board coordinates (a–h, 1–8) are off until the player turns them on; the choice is kept. */
let coordsOn = false;
/** The player's settings (⚙ in the dock); see settings.js. */
let settings = normalize();
let settingsOpen = false;
/** The first-run tour: the step shown, or -1 when it is not showing. */
let tourStep = -1;
/** Blocks the player folded to their title, by kind: tip, mine, options, theirs. */
let folded = {};
/** Step-by-step hints: how far the hint for the current position has been revealed. */
let hintState = { fen: null, step: 1 };
/** The opponent's option shown on the options card's board, for the position it was picked in. */
/** The option shown on the board per position (Opponent's options · 1 2 3…), live or in the history. */
const optionPicks = new Map();
/** Moves Auto-play made for the player this game: not graded, but counted in the review. */
let autoPlayed = 0;
/**
 * The moves Auto-play sent this game (position, then move): Auto may be stopped before the board
 * confirms its last move, which is still Stockfish's and not graded.
 */
const autoSent = new Set();
/** Whether this game has something to review: the player's graded moves, or the opponent's in a game Auto played. */
const hasReview = () => review.moves.length > 0 || (autoPlayed > 0 && opponentReview.moves.length > 0);
/** The last named opening seen this game (it keeps its name after the moves leave the list). */
let gameOpening = null;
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
/** Earlier dock cards, for ‹ › in the dock; a new game starts it afresh. */
const infoHistory = new InfoHistory();
let jobs = []; // moves waiting for their two analyses: {before, after, san, uci, moveLabel, terminal}
let verdict = null; // the latest graded move, or {pending, san} while it is being graded
let opponentReview = new Review();
let opponentVerdict = null; // the opponent's latest graded move
/** The last finished game's reviews, for 📊 Review until the new game has graded moves. */
let previousGame = null;
/** Every move of this game seen on the board, with the engine's scores: the review's replay and PGN. */
let record = new GameRecord();
/** Positions where the player went wrong, to solve again; and the stats across games. Both stored. */
let puzzles = [];
let stats = emptyStats();
/** True once this game is counted in the stats. */
let gameCounted = false;
/** How many moves back Duolingo's move history shows (its ‹ › buttons), or 0 for the game itself. */
let browsingBack = 0;
/** The hint last drawn on the player's turn, {fen, variation}: its line goes on while the opponent thinks. */
let lastHint = null;
/** The arrows last drawn and when, held for a moment while the board is re-read (a piece sliding). */
let lastArrows = null;
let lastArrowsAt = 0;
const ARROW_HOLD_MS = 1500;

/** The puzzle being practised: {list, index, selected, tries, result}, or null. */
let practice = null;
/** The last games, newest first, for the review's list of past games (games.js); stored. */
let games = [];
/** The opening trainer: {choices} while picking, {state} while training, or null (trainer.js). */
let trainer = null;
/** A newer release found by the update check: {version, url, current}, or null; and whether it was put off. */
let updateFound = null;
let updateLater = false;
/** A short note after an export or import, shown on the settings card. */
let dataNote = '';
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
/** Auto-play's promotion: the piece wanted, where the pawn landed, when it was asked, and whether it was picked. */
let promotion = null;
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
  onHistory: (step) => {
    if (step === 'back') infoHistory.back();
    else if (step === 'forward') infoHistory.forward();
    else infoHistory.live();
    if (!expanded) expanded = true;
    render();
  },
  onCoords: () => { coordsOn = !coordsOn; save({ coordsOn }); render(); },
  onSettings: () => { settingsOpen = !settingsOpen; dataNote = ''; infoHistory.live(); expanded = true; render(); },
  onSetting: (key, value) => {
    if (key === 'pick-option') {
      const { index, fen } = parsePick(value);
      optionPicks.set(fen || observedFen, index);
      if (optionPicks.size > 40) optionPicks.delete(optionPicks.keys().next().value);
      render();
      return;
    }
    settings = normalize({ ...settings, [key]: value });
    save({ settings });
    applySettings();
    render();
  },
  onAction: (id, values = {}) => {
    const action = ACTIONS[id] || (id.startsWith('fold:') ? () => toggleFold(id.slice(5))
      : id.startsWith('trainer-pick:') ? () => pickOpening(Number(id.slice(13)))
      : id.startsWith('square:') ? () => onBoardSquare(id.slice(7)) : null);
    if (action) { action(values); render(); }
  },
  onCapture: () => debug.capture('manual'),
  onDebugOff: () => debug.setEnabled(false),
});
const arrow = createArrow();
const coordinates = createCoordinates();
const markers = createMarkers();
const evalBar = createEvalBar();
const reviewCard = createReviewCard({
  anchor: () => dock.rect(),
  extras: () => ({ stats: statsSummary(stats), puzzles: puzzles.length, practise: practiseLabel(puzzles), games: games.map(historyLine) }),
  onPractise: () => { startPractice(); render(); },
  onOpenGame: (index) => openPastGame(index),
});
chrome.storage.local.get('learnOn').then((stored) => { learnOn = stored.learnOn === true; render(); }).catch(storageFailed('get', 'learnOn'));
chrome.storage.local.get('coordsOn').then((stored) => { coordsOn = stored.coordsOn === true; render(); }).catch(storageFailed('get', 'coordsOn'));
chrome.storage.local.get(['settings', 'tourDone', 'folded', 'puzzles', 'stats', 'games', 'updateFound']).then((stored) => {
  settings = normalize(stored.settings);
  if (Array.isArray(stored.puzzles)) puzzles = stored.puzzles;
  if (Array.isArray(stored.games)) games = stored.games;
  if (stored.updateFound && compareVersions(stored.updateFound.version, chrome.runtime.getManifest().version) > 0) updateFound = stored.updateFound;
  if (stored.stats && typeof stored.stats === 'object') stats = { ...emptyStats(), ...stored.stats };
  folded = stored.folded && typeof stored.folded === 'object' ? stored.folded : {};
  if (!stored.tourDone) tourStep = 0;
  applySettings();
  render();
}).catch(storageFailed('get', 'settings'));

/** Opens the puzzles from the player's mistakes in the dock. */
function startPractice() {
  if (!puzzles.length) return;
  settingsOpen = false;
  reviewCard.hide();
  expanded = true;
  trainer = null;
  practice = { list: practiceOrder(puzzles), index: 0, selected: null, tries: 0, result: null };
}

/** Spaced repetition: stores how a practised puzzle went and when it comes back (puzzles.js). */
function notePractised(outcome) {
  const puzzle = practice.list[practice.index];
  const next = reviewed(puzzle, outcome);
  practice.list[practice.index] = next;
  puzzles = puzzles.map((p) => (p.fen === puzzle.fen ? { ...p, solved: next.solved, streak: next.streak, due: next.due } : p));
  save({ puzzles });
}

/** A click on the puzzle board: pick a piece of the side to move, then the square it goes to. */
function onPuzzleSquare(square) {
  if (!practice || practice.result === 'right' || practice.result === 'shown') return;
  const puzzle = practice.list[practice.index];
  const board = new Chess(puzzle.fen);
  const piece = board.get(square);
  if (piece && piece.color === board.turn()) { practice.selected = square; return; }
  if (!practice.selected) return;
  const move = board.moves({ square: practice.selected, verbose: true }).find((m) => m.to === square);
  if (!move) { practice.selected = null; return; }
  const uci = move.from + move.to + (move.promotion ? 'q' : '');
  practice.selected = null;
  if (isAnswer(puzzle, uci)) {
    practice.result = 'right';
    notePractised(practice.tries ? 'helped' : 'clean');
  } else {
    practice.tries += 1;
    practice.result = 'wrong';
  }
}

/** Counts a game in the stats, once, when it has graded moves of the player's. */
function countGame() {
  if (gameCounted || !review.moves.length) return;
  gameCounted = true;
  stats = addGame(stats, review.summary(), gameOpening ? gameOpening.name : null);
  save({ stats });
}

/** Folds a kind of block to its title, or unfolds it; remembered. */
function toggleFold(kind) {
  folded = { ...folded, [kind]: !folded[kind] };
  save({ folded });
}

/** A block as shown: its title row, which folds it, and the rest unless folded. */
function foldable(kind, card) {
  const isFolded = !!folded[kind];
  const head = { caption: card.caption, badge: card.badge, title: card.title, fold: { id: kind, folded: isFolded } };
  return isFolded ? head : { ...card, fold: head.fold };
}

// Keyboard shortcuts: Alt+Shift with a letter (by key position, so any keyboard layout works).
// Alt+Shift+D and S belong to debug mode (debug.js).
const SHORTCUTS = {
  KeyH: () => setTip(!tipOn), KeyA: () => toggleAuto(), KeyL: () => toggleLearn(), KeyR: () => toggleReview(),
  KeyC: () => { coordsOn = !coordsOn; save({ coordsOn }); },
  KeyG: () => { settingsOpen = !settingsOpen; infoHistory.live(); expanded = true; },
  ArrowLeft: () => { infoHistory.back(); expanded = true; }, ArrowRight: () => { infoHistory.forward(); expanded = true; },
};
function onShortcut(event) {
  if (!event.altKey || !event.shiftKey || event.ctrlKey || event.metaKey || !alive()) return;
  const target = event.target;
  if (target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName || ''))) return;
  const action = SHORTCUTS[event.code];
  if (!action) return;
  event.preventDefault();
  event.stopPropagation();
  action();
  render();
}
window.addEventListener('keydown', onShortcut, true);

/** Puts settings that live in other objects into effect. */
function applySettings() {
  applyPalette(settings.palette);
  checkForUpdate();
  infoHistory.setLimit(settings.historySize);
  auto.delay = settings.autoDelayMs;
  auto.goal = eloGoal ? autoGoalFor(eloGoal) : settings.autoGoal;
}

// ---- Past games, opening trainer, data, updates ---------------------------------------------------

/** Keeps this game in the list of past games (games.js), once it has moves. */
function archiveGame() {
  const positions = record.positions();
  const entry = archive({ record, graded: gradedMoves(), opening: gameOpening ? gameOpening.name : null,
    result: positions.length ? resultAt(positions[positions.length - 1]) : '*', autoPlayed, whiteBottom: tracker.whiteBottom });
  if (!entry) return;
  games = addToHistory(games, entry);
  save({ games });
}

/** Opens a past game in the review, with its replay. */
function openPastGame(index) {
  const entry = games[index];
  const shown = entry && restore(entry);
  if (!shown) return;
  const day = new Date(entry.when).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
  reviewCard.show(shown.mine, entry.result !== '*', shown.opponent, `Game of ${day}`, shown.game, shown.graded);
}

/** The trainer's choice of opening, by its place in the list. */
function pickOpening(index) {
  const opening = trainer && trainer.choices && trainer.choices[index];
  if (opening) trainer = { ...trainer, state: startTraining(opening) };
}

/** A click on a dock board: the puzzle or the opening trainer, whichever is open. */
function onBoardSquare(square) {
  if (trainer && trainer.state) trainer = { ...trainer, state: trainerSquare(trainer.state, square) };
  else onPuzzleSquare(square);
}

function withDataNote(card) {
  return dataNote ? { ...card, note: dataNote } : card;
}

/** Settings → Export data: one JSON file in Downloads (backup.js). */
function exportData() {
  const when = Date.now();
  downloadText(backupName(when), makeBackup({ settings, puzzles, stats, games, version: chrome.runtime.getManifest().version, when }));
  dataNote = `Exported ${puzzles.length} puzzles, ${stats.games} games of stats and ${games.length} past games.`;
}

/** Settings → Import data: settings and stats replaced, puzzles and games added. */
function importData() {
  pickText((text) => {
    if (text === null) { dataNote = 'Could not read that file.'; render(); return; }
    try {
      const data = readBackup(text);
      if (data.settings) settings = normalize({ ...settings, ...data.settings });
      if (data.stats) stats = { ...emptyStats(), ...data.stats };
      if (data.puzzles) puzzles = addPuzzles(puzzles, data.puzzles);
      if (data.games) for (const game of data.games.slice().reverse()) games = addToHistory(games, game);
      save({ settings, stats, puzzles, games });
      applySettings();
      dataNote = `Imported: ${data.settings ? 'settings, ' : ''}${data.stats ? 'stats, ' : ''}${(data.puzzles || []).length} puzzles and ${(data.games || []).length} past games.`;
    } catch (error) {
      dataNote = error.message;
    }
    render();
  });
}

/** Settings → Check for updates: asks the background at most once a day (update.js). */
function checkForUpdate() {
  if (!settings.updateCheck) return;
  chrome.storage.local.get('updateCheckedAt').then(({ updateCheckedAt }) => {
    if (!checkDue(updateCheckedAt)) return;
    save({ updateCheckedAt: Date.now() });
    return chrome.runtime.sendMessage({ type: 'check-update' }).then((answer) => {
      if (!answer || answer.error || !answer.release) { if (answer && answer.error) console.info(TAG, 'UPDATE_CHECK_FAILED', answer.error); return; }
      const newer = compareVersions(answer.release.version, answer.current) > 0;
      console.info(TAG, 'UPDATE_CHECK', answer.release.version, newer ? 'newer' : 'up to date');
      updateFound = newer ? { ...answer.release, current: answer.current } : null;
      save({ updateFound });
      render();
    });
  }).catch(storageFailed('get', 'updateCheckedAt'));
}

// ---- Elo goal ------------------------------------------------------------------------------------
// Plays Oscar game after game, with Auto on the Lose or Win goal, until the chess rating reaches
// the target. It reads the rating from Duolingo's own matches answer (the one the chess home
// loads), clicks Play on the chess home, lets Auto play, and clicks Continue on the result
// screens. It keeps going after a reload, and stops at the target or when Auto is stopped.

/** The running goal {target, direction, games, startElo}, or null; kept in storage. */
let eloGoal = null;
/** The Elo goal card while it is open: {error}. */
let eloCard = null;
/** The rating last read, and when. */
let eloNow = null;
let eloReadAt = -Infinity;
let eloReading = null;
/** No page action before this time: Duolingo is still reacting to the last click. */
let goalBusyUntil = 0;
/** What the goal last did, for the card and the log. */
let goalNote = '';

chrome.storage.local.get('eloGoal').then((stored) => {
  if (stored.eloGoal && Number.isFinite(stored.eloGoal.target)) {
    eloGoal = stored.eloGoal;
    applySettings();
    console.info(TAG, 'ELO_GOAL_RESUMED', JSON.stringify(eloGoal));
  }
}).catch(storageFailed('get', 'eloGoal'));

// Firefox runs a content script's fetch as the extension; content.fetch is the page's own.
// eslint-disable-next-line no-undef
const pageFetch = typeof content !== 'undefined' && content && content.fetch ? content.fetch.bind(content) : fetch;

/** Reads the chess rating, at most every 4 s unless forced; resolves to it or null. */
function fetchElo(force = false) {
  if (eloReading) return eloReading;
  if (!force && performance.now() - eloReadAt < 4000) return Promise.resolve(eloNow);
  const user = userIdFromCookie(document.cookie);
  if (!user) { goalNote = 'Sign in to Duolingo first.'; return Promise.resolve(null); }
  eloReading = pageFetch(`/chess/1/${user}/matches?matchesLimit=0&_=${Date.now()}`, { credentials: 'include' })
    .then((response) => (response.ok ? response.json() : null))
    .then((matches) => {
      const elo = eloFrom(matches);
      if (elo != null) { eloNow = elo; eloReadAt = performance.now(); }
      return elo;
    })
    .catch(() => null)
    .finally(() => { eloReading = null; if (alive()) render(); });
  return eloReading;
}

async function startEloGoal(typed) {
  const target = parseTarget(typed);
  if (target == null) { eloCard = { error: `Type a target Elo from ${ELO_MIN} to ${ELO_MAX}.` }; return; }
  const elo = await fetchElo(true);
  if (elo == null) { eloCard = { error: 'Could not read your Elo. Open the chess home of Duolingo, signed in.' }; render(); return; }
  const way = direction(elo, target);
  if (!way) { eloCard = { error: `Your Elo is already ${elo}.` }; render(); return; }
  eloGoal = { target, direction: way, games: 0, startElo: elo };
  save({ eloGoal });
  eloCard = null;
  goalNote = '';
  applySettings();
  console.info(TAG, 'ELO_GOAL_STARTED', JSON.stringify(eloGoal));
  render();
}

function stopEloGoal(note) {
  if (!eloGoal) return;
  console.info(TAG, 'ELO_GOAL_STOPPED', note, 'elo=' + eloNow);
  eloGoal = null;
  forget('eloGoal');
  goalNote = note;
  applySettings();
  if (auto.enabled()) auto.pause(note);
  eloCard = { error: '', done: note };
  expanded = true;
}

/** One step of the goal on whatever page Duolingo shows. Runs from tick(). */
function runEloGoal() {
  if (!eloGoal || retired) return;
  const now = performance.now();
  if (now < goalBusyUntil) return;
  const visible = (element) => !!element && element.getClientRects().length > 0 && !element.disabled;
  const next = document.querySelector('[data-test="player-next"]');
  const play = document.querySelector('[data-test="chess-match-play-button"]');
  const step = nextStep({
    path: location.pathname, hasNext: visible(next), hasPlay: visible(play), inGame: !!boardCanvas(),
  });
  if (step === 'continue') {
    goalBusyUntil = now + 1500;
    next.click();
    return;
  }
  if (step === 'play') {
    auto.goal = autoGoalFor(eloGoal);
    if (!auto.enabled()) {
      auto.start(now);
      promotionFen = null;
      promotion = null;
      verdict = null;
      console.info(TAG, 'AUTO_STARTED', 'elo-goal', auto.goal);
    }
    return;
  }
  if (step === 'check-elo') {
    goalBusyUntil = now + 2500;
    fetchElo(true).then((elo) => {
      if (!eloGoal || elo == null) return;
      if (reached(eloGoal, elo)) { stopEloGoal(`Target reached: Elo ${elo} after ${eloGoal.games} game${eloGoal.games === 1 ? '' : 's'}.`); render(); return; }
      const oscar = document.querySelector('[data-test="chess-match-button-oscar"]');
      if (oscar) oscar.click();
      later(() => {
        const button = document.querySelector('[data-test="chess-match-play-button"]');
        if (!eloGoal || !button || !/oscar/i.test(button.textContent)) return;
        eloGoal.games += 1;
        save({ eloGoal });
        console.info(TAG, 'ELO_GOAL_GAME', eloGoal.games, 'elo=' + elo, 'goal=' + autoGoalFor(eloGoal));
        goalBusyUntil = performance.now() + 6000;
        button.click();
      }, 600);
    });
    return;
  }
  if (step === 'go-home') {
    goalBusyUntil = now + 4000;
    const home = document.querySelector('[data-test="home-nav"]');
    if (visible(home)) home.click();
    else location.assign('/learn');
  }
}

/** The Elo goal card: the rating, a target field, and Start or Stop. */
function eloGoalCard() {
  const elo = eloNow == null ? 'reading…' : eloNow;
  if (eloGoal) {
    return {
      caption: 'Elo goal', title: `Elo ${elo} → ${eloGoal.target}`,
      note: `${eloGoal.direction === 'down' ? 'Losing' : 'Winning'} against Oscar, game ${eloGoal.games + 1}. `
        + 'It keeps going in a background tab; stopping Auto stops it.',
      actions: [{ id: 'elo-stop', label: 'Stop' }, { id: 'elo-close', label: 'Close', primary: true }],
    };
  }
  return {
    caption: 'Elo goal', title: `Your Elo: ${elo}`,
    note: (eloCard.done ? eloCard.done + '\n\n' : '')
      + 'Plays Oscar again and again with Auto until your Elo reaches the target: on purpose losing to go down, '
      + 'winning to go up. Each game moves your Elo by about 10–25.'
      + (eloCard.error ? '\n\n⚠ ' + eloCard.error : ''),
    inputs: [{ id: 'target', label: 'Target Elo', value: eloCard.typed ?? '', min: ELO_MIN, max: ELO_MAX, step: 10, placeholder: 'e.g. 500' }],
    actions: [{ id: 'elo-start', label: 'Start', primary: true }, { id: 'elo-close', label: 'Cancel' }],
  };
}

/** What the buttons inside dock cards do, by their action id. */
const ACTIONS = {
  'close-settings': () => { settingsOpen = false; },
  tour: () => { settingsOpen = false; tourStep = 0; expanded = true; },
  practise: () => startPractice(),
  'puzzle-show': () => { if (practice && practice.result !== 'right') { practice.result = 'shown'; notePractised('failed'); } },
  'puzzle-next': () => { if (practice) Object.assign(practice, { index: practice.index + 1, selected: null, tries: 0, result: null }); },
  'puzzle-close': () => { practice = null; },
  'tour-next': () => { tourStep = Math.min(TOUR.length - 1, tourStep + 1); },
  'tour-back': () => { tourStep = Math.max(0, tourStep - 1); },
  'tour-done': () => { tourStep = -1; save({ tourDone: true }); },
  'hint-more': () => { if (hintState.fen === observedFen) hintState.step = Math.min(LAST_STEP, hintState.step + 1); },
  'trainer-open': () => { settingsOpen = false; practice = null; expanded = true; trainer = { choices: trainerChoices(OPENINGS, stats.openings) }; },
  'trainer-choose': () => { trainer = { choices: trainerChoices(OPENINGS, stats.openings) }; },
  'trainer-again': () => { if (trainer && trainer.state) trainer = { ...trainer, state: startTraining(trainer.state.opening) }; },
  'trainer-reveal': () => { if (trainer && trainer.state) trainer = { ...trainer, state: trainerReveal(trainer.state) }; },
  'trainer-close': () => { trainer = null; },
  'export-data': () => exportData(),
  'import-data': () => importData(),
  'open-update': () => { if (updateFound) window.open(updateFound.url || RELEASES_PAGE, '_blank', 'noopener'); updateLater = true; },
  'dismiss-update': () => { updateLater = true; },
  'elo-open': () => { settingsOpen = false; eloCard = { error: '' }; expanded = true; fetchElo(true); },
  'elo-close': () => { eloCard = null; },
  'elo-start': (values) => startEloGoal(values.target),
  'elo-stop': () => stopEloGoal('Elo goal stopped.'),
};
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
  const wasBrowsing = browsingBack;
  browsingBack = !reliable && tracker.lastEvent === 'history' ? tracker.movesBack() : 0;
  if (browsingBack !== wasBrowsing) console.info(TAG, 'MOVE_HISTORY', browsingBack ? browsingBack + ' back' : 'live');
  if (browsingBack) {
    // Duolingo's ‹ › show an earlier position: nothing is read from it, and the game stays as it was.
    unreadableSince = -1;
    board = null;
    issue = '';
    coachStatus = 'Viewing an earlier move';
    return;
  }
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
  const newGame = !previous || NEW_GAME_EVENTS.has(tracker.lastEvent);
  if (newGame) startGame();
  if (terminal) gameOver = true;
  const moves = newGame ? null : findMoves(previous, fen);
  record.observe(newGame ? null : previous, fen, moves);
  if (new Chess(fen).isCheckmate()) record.setScore(fen, { mate: -1 }); // the side to move is mated
  if (newGame) { finishIfReady(); return; }
  if (!moves) { if (auto.enabled()) finishIfReady(); return; }
  const mine = tracker.whiteBottom ? 'w' : 'b';
  for (const move of moves) {
    const opponent = move.color !== mine;
    // Auto-play's own moves are Stockfish's, not the player's: only the opponent's are graded.
    // Settings → Grade Auto moves grades them anyway.
    if (!opponent && !settings.gradeAuto && (auto.enabled() || autoSent.has(move.before.split(' ').slice(0, 4).join(' ') + ' ' + move.uci))) { autoPlayed++; if (new Chess(move.after).isGameOver()) gameOver = true; continue; }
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
  countGame();
  archiveGame();
  gameCounted = false;
  if (hasReview()) {
    previousGame = { mine: { ...review.summary(), autoPlayed }, opponent: opponentReview.summary(), game: record.snapshot(), graded: gradedMoves() };
  }
  record = new GameRecord();
  reviewCard.hide();
  infoHistory.clear();
  gameOpening = null;
  review = new Review();
  opponentReview = new Review();
  jobs = [];
  verdict = null;
  opponentVerdict = null;
  autoPlayed = 0;
  autoSent.clear();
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
    const puzzle = puzzleFrom(entry);
    if (puzzle) {
      puzzles = addPuzzles(puzzles, [puzzle]);
      // What kind of slip it was, counted across games (themes.js).
      stats = addTheme(stats, mistakeTheme(entry));
      save({ puzzles, stats });
    }
    console.info(TAG, job.opponent ? 'GRADED_OPPONENT' : 'GRADED', job.san, graded.kind, 'best=' + entry.bestSan, 'drop=' + graded.drop.toFixed(3));
  }
  finishIfReady();
}

/** Both sides' graded moves, for the review's replay. */
function gradedMoves() { return [...review.moves, ...opponentReview.moves]; }

function finishIfReady() {
  if ((gameOver || auto.waitingForNextGame()) && !jobs.length && hasReview() && !reviewShown) {
    reviewShown = true;
    countGame();
    archiveGame();
    reviewCard.show({ ...review.summary(), autoPlayed }, true, opponentReview.summary(), 'Game review', record, gradedMoves());
  }
}

function toggleLearn() {
  learnOn = !learnOn;
  save({ learnOn });
  console.info(TAG, learnOn ? 'LEARN_ON' : 'LEARN_OFF');
  pump();
  render();
}

function toggleReview() {
  if (reviewCard.visible()) reviewCard.hide();
  else if (!hasReview() && previousGame) {
    reviewCard.show(previousGame.mine, true, previousGame.opponent, 'Previous game', previousGame.game, previousGame.graded);
  } else reviewCard.show({ ...review.summary(), autoPlayed }, gameOver, opponentReview.summary(), 'Game review', record, gradedMoves());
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

/** Hint is on and the opponent is to move: their options (a MultiPV search) are wanted. */
function wantsOptions() {
  if (!tipOn || !settings.optionLines || !reliable || myTurn || terminal || !observedFen) return false;
  const analysis = analyses.get(observedFen);
  return !analysis || !analysis.result.lines;
}

/**
 * The next search the engine should run, {fen, multipv}: the player's current turn first, then
 * the opponent's options while they think, then grading.
 */
function wantedAnalysis() {
  if (reliable && myTurn && !terminal && observedFen && (tipOn || learnOn || auto.enabled()) && !turnAnalysed()) return { fen: observedFen, multipv: 1, turn: true };
  if (wantsOptions()) return { fen: observedFen, multipv: Math.min(OPTION_LINES, settings.optionLines) };
  // The arrows while the opponent thinks need a search of their position even without options.
  if (tipOn && reliable && !myTurn && !terminal && observedFen && !analyses.has(observedFen)) return { fen: observedFen, multipv: 1 };
  for (const job of jobs) {
    if (!analyses.has(job.before)) return { fen: job.before, multipv: 1 };
    if (!job.terminal && !analyses.has(job.after)) return { fen: job.after, multipv: 1 };
  }
  return null;
}

let analyzingFen = null;
let cancelSent = false;

/**
 * Stops a search that is not for the position on screen when the player's own turn needs one:
 * the hint (or Auto-play) then waits for no grading or option search to finish first.
 */
function cancelStaleSearch() {
  if (!analyzing || cancelSent || analyzingFen === observedFen) return;
  const turnNeedsSearch = reliable && myTurn && !terminal && observedFen && (tipOn || learnOn || auto.enabled()) && !turnAnalysed();
  if (!turnNeedsSearch) return;
  cancelSent = true;
  chrome.runtime.sendMessage({ type: 'cancel', fen: analyzingFen }).catch(() => {});
}

/**
 * The player's turn has its search. With Avoid draws on, a position back on the board again is
 * searched again with the moves that led to it, since repeating it once more may now draw.
 */
function turnAnalysed() {
  const analysis = analyses.get(observedFen);
  if (!analysis) return false;
  if (!settings.avoidDraws) return true;
  const seen = record.occurrences(observedFen);
  return seen < 2 || analysis.seen === seen;
}

/** Runs one engine search at a time; called every tick and after each result. */
function pump() {
  if (retired) return;
  cancelStaleSearch();
  if (analyzing || performance.now() < engineRetryAt) return;
  const wanted = wantedAnalysis();
  if (!wanted) return;
  const { fen, multipv } = wanted;
  const line = wanted.turn && settings.avoidDraws ? record.line(fen) : null;
  const seen = line ? record.occurrences(fen) : undefined;
  analyzing = true;
  analyzingFen = fen;
  cancelSent = false;
  chrome.runtime.sendMessage({ type: 'analyze', fen, multipv, movetime: settings.engineMs, line }).then((result) => {
    if (!result || result.error) throw new Error(result ? result.error : 'No engine response');
    // Stopped early for a more urgent search: too shallow to keep; it is searched again when due.
    if (result.stopped) { console.info(TAG, 'ENGINE_STOPPED', fen); return; }
    const tip = explain(fen, result);
    if (tip) tip.reasons = reasonsFor(fen, result.move, result);
    analyses.set(fen, { result, tip, seen });
    record.setScore(fen, result.score);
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
 * Picks the promotion piece Auto-play's move asks for. Duolingo's choices are looked for among the
 * page's elements (as the Android app does through accessibility); if none are found and the
 * piece is a queen, the promotion square is tapped once, which picks the queen on boards that
 * offer it there.
 */
function choosePromotion() {
  if (!promotion || promotion.done || !auto.promotionPending() || promotionFen !== promotion.fen) return;
  const choices = findPromotionChoices();
  if (choices) {
    const target = choices[promotion.piece];
    const rect = target.getBoundingClientRect();
    tap(target, rect.left + rect.width / 2, rect.top + rect.height / 2);
    target.click();
    promotion.done = true;
    console.info(TAG, 'AUTO_PROMOTION', promotion.piece, 'page choice');
  } else if (promotion.piece === 'q' && performance.now() - promotion.at > 1200) {
    tap(promotion.canvas, promotion.x, promotion.y);
    promotion.done = true;
    console.info(TAG, 'AUTO_PROMOTION', 'q', 'square tapped');
  }
}

function runAuto() {
  if (!alive()) return;
  if (!auto.enabled()) return;
  choosePromotion();
  const now = performance.now();
  // A hidden tab plays on: pageclock.js keeps Duolingo's game running there while Auto is on.
  const foreground = onChessPage() && !!boardCanvas();
  const analysis = analyses.get(observedFen);
  const action = auto.next(now, position(), analysis && observedFen, analysis && analysis.tip, foreground);
  if (!action) return;
  const canvas = board.canvas;
  console.info(TAG, 'AUTO_TAP_MOVE', action.move, 'attempt=' + action.attempt);
  const destination = () => {
    if (!alive() || !auto.pending(action)) return;
    tap(canvas, action.toX, action.toY);
    auto.complete(action, true, performance.now());
    autoSent.add(action.fen.split(' ').slice(0, 4).join(' ') + ' ' + action.move);
    if (action.move.length === 5) {
      promotionFen = action.fen;
      promotion = { fen: action.fen, piece: action.move[4], x: action.toX, y: action.toY, canvas, at: performance.now(), done: false };
    }
    console.info(TAG, 'AUTO_MOVE_SENT', action.move);
    render();
  };
  if (action.sourceSelected) destination();
  else { tap(canvas, action.fromX, action.fromY); later(destination, 300); }
}

function toggleAuto() {
  if (auto.enabled() && eloGoal) stopEloGoal('Elo goal stopped with Auto.');
  if (auto.enabled()) {
    auto.pause('Auto-play stopped · you can play yourself');
    console.info(TAG, 'AUTO_PAUSED');
  } else {
    auto.start(performance.now());
    promotionFen = null;
    promotion = null;
    verdict = null; // the player's last graded move: Auto plays the next ones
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
  const live = viewFor(now, analysis, ready);
  infoHistory.record(live.keys || [], live.card, 'move ' + (observedFen ? observedFen.split(' ')[5] : '?'));
  // Stepping back shows an earlier card in place of the live one; the status line stays live.
  const nav = infoHistory.nav();
  const shown = infoHistory.viewing ? withPicks(infoHistory.viewing.card) : live.card;
  const updateCard = updateFound && !updateLater ? { caption: 'Update', title: `Knightlingo ${updateFound.version} is out`,
    note: `You have ${updateFound.current}. The release page has the new files and what changed.`,
    actions: [{ id: 'open-update', label: 'Open the release', primary: true }, { id: 'dismiss-update', label: 'Later' }] } : null;
  const card = eloCard ? eloGoalCard()
    : tourStep >= 0 ? tourCard(tourStep)
    : practice ? puzzleCard(practice.list[practice.index], { ...practice, total: practice.list.length })
    : trainer ? (trainer.state ? trainerCard(trainer.state) : choiceCard(trainer.choices))
    : settingsOpen ? withDataNote(settingsCard(settings, { practise: puzzles.length ? practiseLabel(puzzles) : null }))
    : updateCard && !shown ? updateCard
    : shown && nav ? { ...shown, nav: { ...nav, past: !!infoHistory.viewing } } : shown;
  const view = withDebug({ ...live, card }, now);
  // The colour chip shows once a board is seen, so a wrong side can be fixed even while it blocks reading.
  const sideChip = lastObservation && onChessPage()
    ? { text: tracker.whiteBottom ? '♔ White' : '♚ Black', manual: tracker.sideSource === 'manual' } : null;
  dock.update({ ...view, side: sideChip, expanded, tipOn: hinted, autoOn: auto.enabled(), learnOn, coordsOn,
    settingsOn: settingsOpen, textSize: settings.textSize });
  // A step-by-step hint's first step rings only the piece to move.
  const step = ready ? currentHintStep(analysis) : null;
  let arrows = null;
  if (ready) {
    arrows = { board, tip: step && !step.showArrow ? { ...analysis.tip, fromOnly: true } : analysis.tip, line: step ? null : hintLine(analysis) };
    if (!step && analysis.result.variation) lastHint = { fen: observedFen, variation: analysis.result.variation };
  } else if (hinted && reliable && fresh && board && !myTurn && !terminal && !gameOver && !browsingBack) {
    // While the opponent thinks: the best line from here, their likely reply first (dashed).
    const line = waitingLine();
    if (line.length) arrows = { board, line, waiting: true };
  }
  if (arrows) { lastArrows = arrows; lastArrowsAt = now; }
  else if (lastArrows && hinted && !reliable && !browsingBack && now - lastArrowsAt < ARROW_HOLD_MS && labelBoard) {
    // The board is being re-read (a piece is sliding): keep the arrows rather than blink.
    arrows = { ...lastArrows, board: { ...lastArrows.board, ...labelBoard } };
  } else lastArrows = null;
  arrow.update(arrows);
  // a–h and 1–8 on the board, which Duolingo leaves out, so the squares named in hints can be found.
  const boardInView = labelBoard && now - labelSeenAt < LABEL_HOLD_MS && dock.rect();
  coordinates.update(coordsOn && boardInView ? labelBoard : null);
  // Settings → Loose pieces: dots on the pieces that can be won where they stand.
  markers.update(settings.unprotected && boardInView && observedFen && !terminal
    ? markerDots(labelBoard, memo('loose', observedFen, looseSquares), tracker.whiteBottom ? 'w' : 'b') : null);
  // Settings → Eval bar: Stockfish's view of the game beside the board.
  const scored = analysis && analysis.result && analysis.result.score ? analysis : lastScored;
  if (analysis && analysis.result && analysis.result.score) lastScored = { result: analysis.result, fen: observedFen };
  // Held through re-reads (a piece sliding) and earlier positions from Duolingo's move history, so it
  // moves rather than blinks.
  evalBar.update(settings.evalBar && boardInView && scored ? labelBoard : null,
    scored ? { score: scored.result.score, turn: (scored.fen || observedFen).split(' ')[1] } : null);
}

/** The last position with a score, so the eval bar holds still while the next one is searched. */
let lastScored = null;

/** What the dock shows: a status line with a coloured dot, and an optional card below it. */
/** Duolingo's chess home, with its Play button: the dock shows there too, for the Elo goal. */
function onChessHome() {
  const play = document.querySelector('[data-test="chess-match-play-button"]');
  return !!play && play.getClientRects().length > 0;
}

function viewFor(now, analysis, ready) {
  if (!onChessPage()) {
    return {
      label: eloGoal ? goalLabel(eloGoal, eloNow) : 'Chess home', tone: eloGoal ? (eloGoal.direction === 'down' ? 'red' : 'blue') : 'subtle',
      card: eloGoal ? { caption: 'Elo goal', note: goalNote || 'Starting the next game against Oscar…' }
        : { caption: 'Elo goal', note: 'Let Auto play Oscar until your Elo reaches a target you set.', actions: [{ id: 'elo-open', label: '🎯 Elo goal' }] },
    };
  }
  if (eloGoal) {
    const view = viewForGame(now, analysis, ready);
    return { ...view, label: goalLabel(eloGoal, eloNow), tone: eloGoal.direction === 'down' ? 'red' : 'blue' };
  }
  return viewForGame(now, analysis, ready);
}

function viewForGame(now, analysis, ready) {
  const side = '';
  const unclear = unreadableSince >= 0 && now - unreadableSince > 4000 && issue
    ? (issue.startsWith('cell=') ? 'Some squares are unclear.' : issue) : '';
  const note = (text, tone = 'subtle') => ({ note: text, tone });

  // Auto-play states first: they say what the extension is doing on the board.
  if (auto.enabled() || auto.waitingForNextGame()) {
    if (auto.promotionPending() && promotionFen) {
      return { label: side + (promotion && promotion.done ? 'Promoting…' : 'Choosing a promotion…'), tone: 'yellow',
        card: note('Auto-play picks the piece Stockfish wants. If nothing happens, pick it yourself.') };
    }
    if (auto.waitingForNextGame()) return { label: 'Game over', tone: 'blue', card: note('Open a new game to continue.') };
    if (auto.waitingForBoard()) return { label: side + 'Re-reading the board…', tone: 'yellow', card: unclear ? note(unclear) : null };
    if (auto.waitingForMove()) return { label: side + 'Checking the move…', tone: 'yellow', card: null };
  }
  if (browsingBack) {
    return { label: `Viewing an earlier move (${browsingBack} back)`, tone: 'blue',
      card: note('Duolingo is showing an earlier position. Knightlingo keeps following the game and carries on '
        + 'when you go forward to the latest move' + (auto.enabled() ? '; Auto-play waits until then.' : '.')) };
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
      card: hasReview() ? note('Tap 📊 Review to see how you did.') : null };
  }

  // Every button that is on adds its own block, so one never hides another's. Blocks with a key
  // are information worth keeping in the history; the others are passing status notes.
  const tipBlock = ready ? { key: 'tip ' + observedFen, card: foldable('tip', tipCard(analysis)) } : null;
  let optionsBlock = null;
  if (tipOn && !myTurn && settings.optionLines) {
    const options = optionsFor(observedFen);
    const pick = optionPicks.get(observedFen) || 0;
    optionsBlock = options && options.length ? { key: 'options ' + observedFen, card: foldable('options', optionsCard(options, observedFen, tracker.whiteBottom, pick)) }
      : { card: note(options ? 'No sensible move found for them.' : 'Looking at what they can play…') };
  }
  let mineBlock = null;
  if (learnOn && verdict) {
    mineBlock = verdict.pending
      ? { card: { caption: 'Your last move', title: `Grading ${verdict.san}…`, note: 'Comparing your move with Stockfish.' } }
      : { key: 'mine ' + verdict.fen + ' ' + verdict.uci, card: foldable('mine', verdictCard(verdict, 'Your last move', tracker.whiteBottom)) };
  }
  // Learn also grades the opponent's last move.
  const theirsBlock = learnOn && opponentVerdict ? { key: 'theirs ' + opponentVerdict.fen + ' ' + opponentVerdict.uci, card: foldable('theirs', opponentBlock(opponentVerdict)) } : null;
  // On your turn the hint comes first; while they think, the grade of your move just played.
  const blocks = (myTurn ? [tipBlock, mineBlock, theirsBlock] : [mineBlock, optionsBlock, theirsBlock]).filter(Boolean);
  const named = openingAt(OPENINGS, observedFen);
  if (named) gameOpening = named;
  if (gameOpening && (tipOn || learnOn) && moveNumber(observedFen) <= OPENING_UNTIL_MOVE) blocks.push({ card: foldable('opening', openingCard(gameOpening)) });
  if (learnOn && myTurn && !verdict && !tipBlock) blocks.push({ card: note('Play your move; Stockfish will grade it.\nStuck? Tap ♞ Hint.') });
  const composed = blocks.length ? { ...blocks[0].card, extras: blocks.slice(1).map((block) => block.card) } : null;
  const keys = blocks.filter((block) => block.key).map((block) => block.key);
  const view = (label, tone, card = composed) => ({ label, tone, card, keys });

  if (learnOn && verdict && verdict.pending) return view(`Grading ${verdict.san}…`, 'purple');
  if (ready) return view(side + 'Your turn', 'green');
  if (auto.enabled()) {
    const label = auto.goal === 'lose' ? (myTurn ? 'Auto · losing on purpose' : 'Auto (Lose) · opponent’s turn')
      : myTurn ? 'Auto is thinking…' : 'Auto · opponent’s turn';
    return view(side + label, auto.goal === 'lose' ? 'red' : 'blue');
  }
  if (learnOn) return view(side + (!myTurn ? 'Opponent’s turn' : tipOn ? 'Your turn · finding a hint…' : 'Your turn · guess!'), myTurn ? 'purple' : 'subtle');
  if (tipOn && myTurn) return view(side + 'Thinking…', 'yellow');
  if (tipOn) return view(side + 'Opponent’s turn', 'green');
  if (!auto.enabled() && auto.note) return view(side + coachStatus, 'subtle', note(auto.note));
  return view(side + coachStatus, 'subtle', myTurn ? note('Tap ♞ Hint for the best move, or 🎓 Learn to practise guessing it.') : null);
}

/**
 * A stored history card with its options block redrawn for the option now picked: the entry keeps
 * the card as it was shown, and a pick made while reading it changes only the arrows.
 */
function withPicks(card) {
  if (!card) return card;
  const redraw = (block) => {
    if (!block || !block.optionsOf || block.fold?.folded) return block;
    const { fen, whiteBottom } = block.optionsOf;
    const options = optionsFor(fen);
    return options && options.length ? foldable('options', optionsCard(options, fen, whiteBottom, optionPicks.get(fen) || 0)) : block;
  };
  const main = redraw(card);
  return main === card && !card.extras ? card : { ...main, extras: card.extras && card.extras.map(redraw) };
}

/** The opponent's options in a position they are to move in, once its MultiPV search is in. */
let optionsMemo = { fen: null, lines: null, options: null };
function optionsFor(fen) {
  const analysis = analyses.get(fen);
  if (!analysis || !analysis.result.lines) return null;
  if (optionsMemo.fen !== fen || optionsMemo.lines !== analysis.result.lines) {
    optionsMemo = { fen, lines: analysis.result.lines, options: opponentOptions(fen, analysis.result.lines) };
  }
  return optionsMemo.options;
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
  const storage = storageFailure();
  if (storage) rows.push(['Storage', `${storage.action} ${storage.keys} failed: ${storage.message}`]);
  if (captureNote && (now - captureNote.at < 8000 || captureNote.text.startsWith('Capture failed'))) rows.push(['Capture', captureNote.text]);
  return { ...view, card: { ...(view.card || {}), debug: rows } };
}

/** The hint card: which piece goes where in words (the arrow shows it on the board), and why. */
function moveNumber(fen) { return Number((fen || '').split(' ')[5]) || 1; }

/** One cached result per kind of work, for the position on screen (so it is not redone every tick). */
const memos = {};
function memo(kind, fen, work) {
  if (!memos[kind] || memos[kind].fen !== fen) memos[kind] = { fen, value: work(fen) };
  return memos[kind].value;
}

/** Settings → Threats: what the opponent threatens in the position on screen, as a line for the hint. */
function threatLine() {
  if (!settings.threats || !observedFen) return '';
  const threat = memo('threat', observedFen, threatOf);
  return threat ? '⚠ ' + threat.text + '\n\n' : '';
}

/** How far the hint for the current position is revealed: null for a whole-move hint. */
function currentHintStep(analysis) {
  if (settings.hintLevel !== 'steps' || !analysis || !analysis.tip) return null;
  if (hintState.fen !== observedFen) hintState = { fen: observedFen, step: 1 };
  if (hintState.step >= LAST_STEP) return null;
  return hintStep(observedFen, analysis.result.move, hintState.step);
}

/** Settings → Arrows ahead: the best line from the position on screen, numbered move by move. */
/**
 * On the opponent's turn, the best line from the position on screen, marked from the player's side:
 * the engine's own search of it when there is one, else the rest of the hint just played.
 */
function waitingLine() {
  const count = Math.max(2, settings.hintArrows);
  const fromPlayer = (moves) => moves.map((move) => ({ ...move, mine: !move.mine }));
  const own = analyses.get(observedFen);
  if (own && own.result && own.result.variation) {
    return memo('waiting', observedFen + '|' + count + '|' + own.result.variation,
      () => fromPlayer(lineAhead(observedFen, own.result.variation, count)));
  }
  if (!lastHint) return [];
  return memo('waiting-hint', observedFen + '|' + count + '|' + lastHint.fen + '|' + lastHint.variation, () => {
    const [first, ...rest] = lastHint.variation.split(' ').filter(Boolean);
    let after;
    try {
      const board = new Chess(lastHint.fen);
      board.move({ from: first.slice(0, 2), to: first.slice(2, 4), promotion: first[4] });
      after = board.fen();
    } catch { return []; }
    // Only when the player made the hinted move: otherwise the line no longer applies.
    if (after.split(' ').slice(0, 4).join(' ') !== observedFen.split(' ').slice(0, 4).join(' ')) return [];
    return fromPlayer(lineAhead(observedFen, rest.join(' '), count));
  });
}

function hintLine(analysis) {
  if (!analysis || !analysis.result || settings.hintArrows <= 1) return [];
  return memo('line', observedFen + '|' + settings.hintArrows + '|' + analysis.result.variation,
    () => lineAhead(observedFen, analysis.result.variation, settings.hintArrows));
}

function tipCard(analysis) {
  const step = currentHintStep(analysis);
  if (step) {
    return { caption: `Hint · step ${step.step} of ${LAST_STEP}`, title: step.title, note: threatLine() + step.note,
      actions: [{ id: 'hint-more', label: step.step === 1 ? 'Show where it goes' : 'Show why', primary: true }] };
  }
  const { result, tip } = analysis;
  const rows = [];
  if (result.score) rows.push(['Eval', formatScore(result.score)]);
  const ahead = hintLine(analysis);
  if (ahead.length > 1) rows.push(...lineRows(ahead));
  else {
    const line = lineOf(observedFen, result.variation, 4);
    if (line) rows.push(['Line', line]);
  }
  const why = tip.reasons && tip.reasons.length ? tip.reasons.map((reason) => '• ' + reason).join('\n') : tip.feature;
  return { caption: ahead.length > 1 ? 'Best line · follow the arrows 1, 2, 3…' : 'Best move · follow the arrow',
    title: `${tip.glyphTitle.split(' ')[0]} ${moveWords(observedFen, result.move)}`,
    legend: ahead.length > 1 ? [['Your moves', LINE_COLORS.mine], ['Opponent’s best replies', LINE_COLORS.theirs]] : undefined,
    note: threatLine() + 'Why:\n' + why, rows };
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
  markers.destroy();
  evalBar.destroy();
  reviewCard.destroy();
  debug.destroy();
  document.removeEventListener('visibilitychange', tick);
  document.removeEventListener('knightlingo-tick', onPageBeat);
  setPageClock(false);
  window.removeEventListener('resize', render);
  window.removeEventListener('keydown', onShortcut, true);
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
  const home = !active && onChessHome();
  dock.setVisible((active || home || !!eloGoal || !!eloCard) && dock.wanted());
  runEloGoal();
  const hidden = document.visibilityState !== 'visible';
  setPageClock((active && auto.enabled()) || !!eloGoal);
  if (active && (!hidden || auto.enabled())) {
    readBoard();
    runAuto();
  } else {
    arrow.update(null);
    coordinates.update(null);
    markers.update(null);
    evalBar.update(null);
  }
  if (active || home || eloGoal || eloCard) render();
  // A hidden tab reads nothing; look in on it rarely (visibilitychange wakes it at once anyway).
  // While Auto plays there, pageclock.js's beat ("knightlingo-tick") wakes it instead: the page's
  // own timers run only once a second, or once a minute after a while, in a background tab.
  const playing = auto.enabled() || !!eloGoal;
  timer = setTimeout(tick, hidden && !playing ? 3000 : playing ? 250 : 400);
}

/** Tells pageclock.js (in the page's world) whether to keep the game running in a hidden tab. */
function setPageClock(on) {
  const root = document.documentElement;
  if (on && root.dataset.knightlingoAuto !== '1') root.dataset.knightlingoAuto = '1';
  else if (!on && root.dataset.knightlingoAuto) delete root.dataset.knightlingoAuto;
}

/**
 * Runs fn after ms. A hidden tab's timers fire a second late or worse, longer than Auto-play
 * waits for its second tap, so there the next beats of pageclock.js run it on time instead.
 */
const beatJobs = [];
function later(fn, ms) {
  if (document.visibilityState === 'visible') { setTimeout(fn, ms); return; }
  const job = { at: performance.now() + ms, fn, done: false };
  beatJobs.push(job);
  // Shown again before a beat came: the timer takes over.
  setTimeout(() => runJob(job), ms);
}
function runJob(job) {
  if (job.done) return;
  job.done = true;
  beatJobs.splice(beatJobs.indexOf(job), 1);
  job.fn();
}

let lastBeat = 0;
/** A beat of pageclock.js's worker clock: plays on in a hidden tab, at most every 250 ms. */
function onPageBeat() {
  for (const job of beatJobs.filter((j) => performance.now() >= j.at)) runJob(job);
  if (document.visibilityState === 'visible' || !(auto.enabled() || eloGoal)) return;
  const now = performance.now();
  if (now - lastBeat < 250) return;
  lastBeat = now;
  tick();
}

function onMessage(message) {
  if (message.type === 'toggle-dock' && alive()) { dock.toggleWanted(); tick(); }
}
function onScroll() { board = null; labelBoard = null; arrow.update(null); coordinates.update(null); markers.update(null); evalBar.update(null); }
chrome.runtime.onMessage.addListener(onMessage);
document.addEventListener('visibilitychange', tick);
document.addEventListener('knightlingo-tick', onPageBeat);
window.addEventListener('resize', render);
window.addEventListener('scroll', onScroll, true);
tick();
