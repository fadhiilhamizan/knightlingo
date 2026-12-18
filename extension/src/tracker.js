// Port of GameTracker.java: updates turn/castling/en-passant state only when a unique legal path
// matches the observed placement, and rebuilds the position if it ever loses track.
import { Chess } from 'chess.js';

const RESYNC_AFTER = 4;
/** A cold start reads a whole position off the board, so it waits for one more identical frame. */
const COLD_START_FRAMES = 3;
/** Stable frames (several seconds) after which an untinted board is taken to wait for the player. */
export const WAITING_FRAMES = 12;
/**
 * A new game is confirmed only after its first board has held still about two seconds: a PvP match
 * first draws the board White-side-down and only then turns it to the player's colour.
 */
const NEW_GAME_FRAMES = 5;
/** How much lower, in rows on average, one army must sit before it counts as the bottom side. */
const MIN_SIDE_LEAD = 1;
/**
 * Evidence against the side in use needed before it is turned round: a pawn seen stepping toward
 * the other edge counts 2 (pawns never move backwards), a piece the player picks up counts 1.
 */
const SIDE_FLIP_VOTES = 2;
/**
 * Duolingo's ‹ › buttons show earlier positions of the game. One of those on the board is not
 * followed as a move: the game stays where it is. The very first position is the exception after
 * this many stable frames (several seconds): a new game also begins from it.
 */
const BROWSE_START_FRAMES = 20;
/** Earlier positions kept for recognising them. */
const PAST_LIMIT = 400;
const START = new Chess().fen();
const placement = (fen) => fen.split(' ')[0];

export class GameTracker {
  constructor(savedFen = null, savedWhiteBottom = true) {
    this.board = null;
    this.whiteBottom = savedWhiteBottom;
    /** Why whiteBottom is trusted: 'start', 'evidence', 'manual', 'guess', or null before any game. */
    this.sideSource = savedFen ? 'guess' : null;
    /** Evidence collected against whiteBottom since the last evidence for it. */
    this.against = 0;
    /** The last stable, fully read board, in screen order: pawn steps are measured against it. */
    this.lastStable = null;
    this.lastSelected = -1;
    this.pending = null;
    this.stableCount = 0;
    this.desync = 0;
    /** How the last frame was handled, for debug captures. */
    this.lastEvent = 'none';
    /** The game's earlier positions (FEN), oldest first; and which one is on screen, or -1. */
    this.past = [];
    this.browsing = -1;
    if (savedFen) {
      try { this.board = new Chess(savedFen); } catch { this.board = null; }
    }
  }

  accept(observation) {
    if (!observation) { this.pending = null; this.stableCount = 0; this.lastEvent = 'no-observation'; return false; }
    const raw = observation.key();
    this.stableCount = raw === this.pending ? this.stableCount + 1 : 1;
    this.pending = raw;
    if (this.stableCount < 2) { this.lastEvent = 'unstable'; return false; }
    if (this.browsingPast(observation)) return false;
    this.browsing = -1;
    if (this.stableCount === 2) {
      if (this.board && observation.certain() && pieceCount(observation.cells) > pieceCount(placementCells(this.board))) {
        // More pieces than the game being followed has left: a new game (a level may start from any
        // position, and with either colour), so nothing from the old one carries over.
        this.board = null; this.sideSource = null; this.against = 0; this.past = [];
      }
    }
    if (this.weigh(observation, this.stableCount === 2)) return true;
    if (this.board) {
      if (observation.matches(placement(this.board.fen()), this.whiteBottom)) { this.desync = 0; this.lastEvent = 'same'; return true; }
      const matched = findSuccessor(this.board, observation, this.whiteBottom);
      if (matched && heldOn(this.board, matched, observation, this.whiteBottom)) {
        // The moved piece is still drawn enlarged where it would land: it is held there, not yet
        // played (Duolingo shows it so after a tap it did not take). Keep the position as it was.
        this.desync = 0; this.lastEvent = 'held'; return true;
      }
      if (matched) { this.remember(); this.board = new Chess(matched); this.desync = 0; this.lastEvent = 'successor'; return true; }
    }
    // Starting or rebuilding a game needs every square; a partial read only follows legal moves.
    // Connecting mid-game (a puzzle, a reloaded tab) has no moves to follow: once the board has
    // held still, doubtful squares are filled in from vision's two best guesses and the kings.
    if (!observation.certain()) {
      const resolved = !this.board && this.stableCount >= COLD_START_FRAMES ? resolveUncertain(observation) : null;
      if (!resolved) { this.lastEvent = 'uncertain-no-start'; return false; }
      observation = resolved;
    }
    // A new game may begin with either the initial board or the opponent's first white move.
    if (this.stableCount < NEW_GAME_FRAMES && isOpening(observation)) { this.lastEvent = 'new-game-settling'; return false; }
    for (const direction of [true, false]) {
      const observed = observation.placement(direction);
      const start = new Chess();
      const againstPlayer = this.sideSource === 'manual' && direction !== this.whiteBottom;
      if (placement(start.fen()) === observed) { this.startFrom(start, direction); this.lastEvent = 'start'; return true; }
      for (const move of againstPlayer ? [] : start.moves({ verbose: true })) {
        start.move(move);
        if (placement(start.fen()) === observed) { this.startFrom(start, direction); this.lastEvent = 'start+1'; return true; }
        start.undo();
      }
    }
    // A tab opened (or a script reloaded) mid-game has no history: read the position off the board
    // once it has held still a little longer. Mid-game the tracker can also fall behind (several
    // moves between readable frames, a transient misread, or an ambiguous path); then rebuild from
    // the stable placement, keeping the side already established.
    const cold = !this.board;
    if (cold ? this.stableCount >= COLD_START_FRAMES : ++this.desync >= RESYNC_AFTER) {
      const whiteBottom = !cold || this.sideSource ? this.whiteBottom : orientation(observation);
      let rebuilt = whiteBottom === null ? null : rebuild(observation, whiteBottom, !cold);
      // A puzzle opens with no tinted move, and the board then waits for the player: a position
      // that holds still that long without one is the player's (bottom side's) turn.
      if (!rebuilt && cold && whiteBottom !== null && this.stableCount >= WAITING_FRAMES && observation.highlight < 0) {
        rebuilt = rebuild(observation, whiteBottom, true);
      }
      if (rebuilt) {
        if (cold && !this.sideSource) { this.sideSource = 'guess'; this.against = 0; }
        if (cold) this.past = []; else this.remember();
        this.board = rebuilt; this.whiteBottom = whiteBottom; this.desync = 0;
        this.lastEvent = cold ? 'midgame' : 'rebuild';
        return true;
      }
      if (cold) { this.lastEvent = whiteBottom === null ? 'midgame-side-unclear' : 'midgame-turn-unclear'; return false; }
    }
    this.lastEvent = this.board ? `desync-${this.desync}` : 'no-history';
    return false;
  }

  startFrom(board, whiteBottom) {
    this.board = board; this.whiteBottom = whiteBottom; this.sideSource = 'start'; this.against = 0;
    this.past = board.history().length ? [START] : [];
  }

  /** Keeps the position being left among the game's earlier positions. */
  remember() {
    if (!this.board) return;
    this.past.push(this.board.fen());
    if (this.past.length > PAST_LIMIT) this.past.shift();
  }

  /**
   * True when the board shows one of this game's earlier positions (Duolingo's ‹ › move history)
   * rather than the position being followed or a move from it: the game is kept as it is.
   */
  browsingPast(observation) {
    if (!this.board || !this.past.length) return false;
    if (observation.matches(placement(this.board.fen()), this.whiteBottom)) return false;
    let index = -1;
    for (let i = this.past.length - 1; i >= 0; i--) {
      if (observation.matches(placement(this.past[i]), this.whiteBottom)) { index = i; break; }
    }
    if (index < 0 || findSuccessor(this.board, observation, this.whiteBottom)) return false;
    if (index === 0 && placement(this.past[0]) === placement(START) && this.stableCount >= BROWSE_START_FRAMES) return false;
    this.browsing = index;
    this.desync = 0;
    this.lastEvent = 'history';
    return true;
  }

  /** How many moves back from the game's position the board shows, or 0 when it shows the game. */
  movesBack() { return this.browsing < 0 ? 0 : this.past.length - this.browsing; }

  /**
   * The player says which colour is theirs. The position is rebuilt from the board now on screen
   * with that side at the bottom, and evidence can no longer turn it round until a new game.
   */
  setSide(whiteBottom, observation) {
    this.whiteBottom = whiteBottom;
    this.sideSource = 'manual';
    this.against = 0;
    this.desync = 0;
    this.board = observation && observation.certain() ? rebuild(observation, whiteBottom, true) : null;
    this.past = [];
    this.browsing = -1;
    this.lastEvent = 'manual';
    return !!this.board;
  }

  /**
   * Checks a newly stable frame for signs of which side is at the bottom: a pawn that stepped
   * (pawns only go forward) or a piece the player picked up. Enough evidence against the side in
   * use turns it round and rebuilds the position. True when that just happened.
   */
  weigh(observation, fresh) {
    const votes = [];
    if (fresh && observation.certain()) {
      const pawn = pawnStep(this.lastStable, observation.cells);
      if (pawn !== null) votes.push([pawn, 2]);
      this.lastStable = observation.cells.slice();
    }
    const selected = observation.selectedCell;
    if (selected >= 0 && selected !== this.lastSelected && !observation.uncertain[selected]) {
      const piece = observation.cells[selected];
      if (piece !== '.') votes.push([piece === piece.toUpperCase(), 1]);
    }
    this.lastSelected = selected;
    if (this.sideSource === 'manual') return false;
    if (!this.sideSource) {
      // No game yet: the first clear sign settles the side for the cold start.
      const [strongest] = votes.sort((a, b) => b[1] - a[1]);
      if (strongest) { this.whiteBottom = strongest[0]; this.sideSource = 'evidence'; }
      return false;
    }
    for (const [whiteBottom, weight] of votes) {
      if (whiteBottom === this.whiteBottom) { this.against = 0; continue; }
      this.against += weight;
    }
    if (this.against < SIDE_FLIP_VOTES) return false;
    this.whiteBottom = !this.whiteBottom;
    this.sideSource = 'evidence';
    this.against = 0;
    this.desync = 0;
    this.board = observation.certain() ? rebuild(observation, this.whiteBottom, true) : null;
    this.past = [];
    this.lastEvent = 'side-fixed';
    return !!this.board;
  }

  fen() { return this.board ? this.board.fen() : null; }
  terminal() { return !!this.board && this.board.moves().length === 0; }
  myTurn() { return !!this.board && this.board.turn() === (this.whiteBottom ? 'w' : 'b'); }
  sideName() { return this.whiteBottom ? 'White' : 'Black'; }
}

/** True when the board shows the initial position, or it after one white move, either way up. */
function isOpening(observation) {
  for (const direction of [true, false]) {
    const observed = observation.placement(direction);
    const start = new Chess();
    if (placement(start.fen()) === observed) return true;
    for (const move of start.moves({ verbose: true })) {
      start.move(move);
      const hit = placement(start.fen()) === observed;
      start.undo();
      if (hit) return true;
    }
  }
  return false;
}

/**
 * Which side sits at the bottom, from where each army stands: pieces, and above all pawns, stay
 * mostly on their own half. Returns null when the board is too mixed to tell.
 */
function orientation(observation) {
  // Pawns only ever move forward, so they say the most; a king may walk anywhere in an endgame.
  const weight = { p: 3 };
  let white = 0, whiteWeight = 0, black = 0, blackWeight = 0;
  observation.cells.forEach((piece, index) => {
    if (piece === '.' || observation.uncertain[index]) return;
    const row = Math.trunc(index / 8), w = weight[piece.toLowerCase()] || 1;
    if (piece === piece.toUpperCase()) { white += row * w; whiteWeight += w; } else { black += row * w; blackWeight += w; }
  });
  if (!whiteWeight || !blackWeight) return null;
  const lead = white / whiteWeight - black / blackWeight; // > 0: White sits lower on screen
  return lead >= MIN_SIDE_LEAD ? true : lead <= -MIN_SIDE_LEAD ? false : null;
}

/**
 * Places the observed pieces on a fresh board. The side to move comes from the last-move tint: the
 * piece standing on it just moved. Without a tint, a cold start accepts only a position legal for
 * one side; a resync of a known game falls back to the player's turn, as a wrong guess there only
 * costs an ignored tap until the opponent's next move is followed.
 */
/**
 * The frame with its doubtful squares (at most three) filled in: each square takes vision's best
 * guess, its runner-up, a king that is missing from the board, or nothing. Only fillings with one
 * king a side and no pawn on an edge rank count; the one closest to vision's best guesses wins,
 * and a tie between different boards gives null.
 */
export function resolveUncertain(observation) {
  const open = [];
  observation.uncertain.forEach((doubtful, i) => { if (doubtful) open.push(i); });
  if (!open.length || open.length > 3) return null;
  const sure = observation.cells.map((cell, i) => (observation.uncertain[i] ? '.' : cell));
  const missingWhite = !sure.includes('K'), missingBlack = !sure.includes('k');
  const options = open.map((i) => {
    const list = [[observation.cells[i], 0], [observation.seconds ? observation.seconds[i] : '.', 1]];
    if (missingWhite) list.push(['K', 1]);
    if (missingBlack) list.push(['k', 1]);
    list.push(['.', 2]);
    const cost = new Map();
    for (const [piece, rank] of list) if (!cost.has(piece) || cost.get(piece) > rank) cost.set(piece, rank);
    return [...cost];
  });
  let best = null, bestCost = Infinity, tie = false;
  const cells = sure.slice();
  const visit = (k, cost) => {
    if (cost > bestCost) return;
    if (k === open.length) {
      const kings = cells.filter((c) => c === 'K').length, blackKings = cells.filter((c) => c === 'k').length;
      if (kings !== 1 || blackKings !== 1) return;
      for (let col = 0; col < 8; col++) if ('Pp'.includes(cells[col]) || 'Pp'.includes(cells[56 + col])) return;
      if (cost < bestCost) { best = cells.slice(); bestCost = cost; tie = false; }
      else if (best.join('') !== cells.join('')) tie = true;
      return;
    }
    for (const [piece, rank] of options[k]) { cells[open[k]] = piece; visit(k + 1, cost + rank); }
    cells[open[k]] = '.';
  };
  visit(0, 0);
  return best && !tie ? observation.resolvedWith(best) : null;
}

function rebuild(observation, whiteBottom, preferMine) {
  const observed = observation.placement(whiteBottom);
  // Castling stays possible while king and rook stand on their home squares, whatever is between.
  const ranks = observed.split('/').map((rank) => rank.replace(/\d/g, (d) => '.'.repeat(+d)));
  let rights = '';
  if (ranks[7][4] === 'K' && ranks[7][7] === 'R') rights += 'K';
  if (ranks[7][4] === 'K' && ranks[7][0] === 'R') rights += 'Q';
  if (ranks[0][4] === 'k' && ranks[0][7] === 'r') rights += 'k';
  if (ranks[0][4] === 'k' && ranks[0][0] === 'r') rights += 'q';
  const moved = observation.highlight >= 0 ? observation.cells[observation.highlight] : '.';
  const mine = whiteBottom ? 'w' : 'b';
  const sides = moved !== '.' ? [moved === moved.toUpperCase() ? 'b' : 'w'] : [mine, mine === 'w' ? 'b' : 'w'];
  const legal = [];
  for (const side of sides) {
    try {
      // The side that just moved can never be left in check.
      const previous = new Chess(`${observed} ${side === 'w' ? 'b' : 'w'} - - 0 1`, { skipValidation: true });
      if (previous.inCheck()) continue;
      const candidate = new Chess(`${observed} ${side} ${rights || '-'} ${passant(observation, whiteBottom, moved)} 0 1`);
      // A finished game (checkmate or stalemate) has no moves left but is still a real position.
      if (candidate.moves().length || candidate.isCheckmate() || candidate.isStalemate()) legal.push(candidate);
    } catch { /* not a legal position with this side to move */ }
  }
  if (legal.length === 1 || (legal.length && preferMine && moved === '.')) return legal[0];
  return null;
}

/** The en passant square when the tinted piece is a pawn that may just have advanced two squares. */
function passant(observation, whiteBottom, moved) {
  if (moved !== 'P' && moved !== 'p') return '-';
  const row = Math.trunc(observation.highlight / 8), col = observation.highlight % 8;
  const file = 'abcdefgh'[whiteBottom ? col : 7 - col];
  const rank = whiteBottom ? 8 - row : row + 1;
  const at = (r) => observation.cells[whiteBottom ? (8 - r) * 8 + col : (r - 1) * 8 + 7 - col];
  if (moved === 'P' && rank === 4 && at(3) === '.' && at(2) === '.') return file + '3';
  if (moved === 'p' && rank === 5 && at(6) === '.' && at(7) === '.') return file + '6';
  return '-';
}

const isPiece = (piece) => piece !== '.';
const pieceCount = (cells) => cells.filter(isPiece).length;
/** Whether the observation's enlarged piece stands on a square the move to {@code matched} would fill. */
function heldOn(current, matched, observation, whiteBottom) {
  const selected = observation.selectedCell;
  if (selected < 0) return false;
  const index = whiteBottom ? selected : 63 - selected;
  const before = placementCells(current), after = placementCells(new Chess(matched));
  return after[index] !== '.' && before[index] !== after[index];
}

function placementCells(board) {
  return placement(board.fen()).replace(/\d/g, (d) => '.'.repeat(+d)).replace(/\//g, '').split('');
}

/**
 * Which side is at the bottom, judged from one pawn step between two screen boards: a pawn that
 * went up the screen belongs to the bottom side. Null when no single clear pawn step is seen.
 */
function pawnStep(before, after) {
  if (!before) return null;
  let verdict = null;
  for (const pawn of ['P', 'p']) {
    const left = [], arrived = [];
    for (let i = 0; i < 64; i++) {
      if (before[i] === pawn && after[i] !== pawn) left.push(i);
      if (after[i] === pawn && before[i] !== pawn) arrived.push(i);
    }
    if (left.length !== 1 || arrived.length !== 1) continue;
    const rows = Math.trunc(left[0] / 8) - Math.trunc(arrived[0] / 8); // > 0: moved up the screen
    const cols = Math.abs(left[0] % 8 - arrived[0] % 8);
    if (cols > 1 || Math.abs(rows) < 1 || Math.abs(rows) > 2 || (cols === 1 && Math.abs(rows) !== 1)) continue;
    const whiteBottom = (rows > 0) === (pawn === 'P');
    if (verdict !== null && verdict !== whiteBottom) return null;
    verdict = whiteBottom;
  }
  return verdict;
}

function findSuccessor(current, observed, whiteBottom) {
  const board = new Chess(current.fen());
  // A single move is preferred. With doubtful squares more than one may fit; then wait.
  let single = null;
  for (const first of board.moves({ verbose: true })) {
    board.move(first);
    if (observed.matches(placement(board.fen()), whiteBottom)) {
      const fen = board.fen();
      if (single && single !== fen) return null;
      single = fen;
    }
    board.undo();
  }
  if (single) return single;
  let match = null;
  for (const first of board.moves({ verbose: true })) {
    board.move(first);
    for (const second of board.moves({ verbose: true })) {
      board.move(second);
      if (observed.matches(placement(board.fen()), whiteBottom)) {
        const fen = board.fen();
        if (match && match !== fen) return null;
        match = fen;
      }
      board.undo();
    }
    board.undo();
  }
  return match;
}

export { START };
