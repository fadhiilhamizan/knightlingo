// Port of GameTracker.java: updates turn/castling/en-passant state only when a unique legal path
// matches the observed placement, and rebuilds the position if it ever loses track.
import { Chess } from 'chess.js';

const RESYNC_AFTER = 4;
/** A cold start reads a whole position off the board, so it waits for one more identical frame. */
const COLD_START_FRAMES = 3;
/**
 * A new game is confirmed only after its first board has held still about two seconds: a PvP match
 * first draws the board White-side-down and only then turns it to the player's colour.
 */
const NEW_GAME_FRAMES = 5;
/** How much lower, in rows on average, one army must sit before it counts as the bottom side. */
const MIN_SIDE_LEAD = 1;
const START = new Chess().fen();
const placement = (fen) => fen.split(' ')[0];

export class GameTracker {
  constructor(savedFen = null, savedWhiteBottom = true) {
    this.board = null;
    this.whiteBottom = savedWhiteBottom;
    this.pending = null;
    this.stableCount = 0;
    this.desync = 0;
    /** How the last frame was handled, for debug captures. */
    this.lastEvent = 'none';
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
    if (this.board) {
      if (observation.matches(placement(this.board.fen()), this.whiteBottom)) { this.desync = 0; this.lastEvent = 'same'; return true; }
      const matched = findSuccessor(this.board, observation, this.whiteBottom);
      if (matched) { this.board = new Chess(matched); this.desync = 0; this.lastEvent = 'successor'; return true; }
    }
    // Starting or rebuilding a game needs every square; a partial read only follows legal moves.
    if (!observation.certain()) { this.lastEvent = 'uncertain-no-start'; return false; }
    // A new game may begin with either the initial board or the opponent's first white move.
    if (this.stableCount < NEW_GAME_FRAMES && isOpening(observation)) { this.lastEvent = 'new-game-settling'; return false; }
    for (const direction of [true, false]) {
      const observed = observation.placement(direction);
      const start = new Chess();
      if (placement(start.fen()) === observed) { this.board = start; this.whiteBottom = direction; this.lastEvent = 'start'; return true; }
      for (const move of start.moves({ verbose: true })) {
        start.move(move);
        if (placement(start.fen()) === observed) { this.board = start; this.whiteBottom = direction; this.lastEvent = 'start+1'; return true; }
        start.undo();
      }
    }
    // A tab opened (or a script reloaded) mid-game has no history: read the position off the board
    // once it has held still a little longer. Mid-game the tracker can also fall behind (several
    // moves between readable frames, a transient misread, or an ambiguous path); then rebuild from
    // the stable placement, keeping the side already established.
    const cold = !this.board;
    if (cold ? this.stableCount >= COLD_START_FRAMES : ++this.desync >= RESYNC_AFTER) {
      const whiteBottom = cold ? orientation(observation) : this.whiteBottom;
      const rebuilt = whiteBottom === null ? null : rebuild(observation, whiteBottom, !cold);
      if (rebuilt) {
        this.board = rebuilt; this.whiteBottom = whiteBottom; this.desync = 0;
        this.lastEvent = cold ? 'midgame' : 'rebuild';
        return true;
      }
      if (cold) { this.lastEvent = whiteBottom === null ? 'midgame-side-unclear' : 'midgame-turn-unclear'; return false; }
    }
    this.lastEvent = this.board ? `desync-${this.desync}` : 'no-history';
    return false;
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
 * Which side sits at the bottom, from where each army stands: pieces (and above all pawns and the
 * king) stay mostly on their own half. Returns null when the board is too mixed to tell.
 */
function orientation(observation) {
  const weight = { p: 2, k: 2 };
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
      if (candidate.moves().length) legal.push(candidate);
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
