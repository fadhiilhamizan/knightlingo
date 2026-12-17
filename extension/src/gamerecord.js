// The game as played, for the review: every move seen on the board (yours and theirs, also during
// Auto-play), the engine's score of each position, the replay step by step, an evaluation graph,
// the PGN and a Lichess analysis link. When a move is missed (the board was hidden) the record
// starts over from the position on screen, so the moves it holds always follow on from each other.
// app/.../GameRecord.java is the same and is tested on the same game.
import { winChance, negate } from './coach.js';

const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
const key = (fen) => fen.split(' ').slice(0, 4).join(' ');

export class GameRecord {
  constructor() {
    this.start = null;
    /** [{color, san, uci, before, after}] */
    this.moves = [];
    /** Engine scores by position (first four FEN fields), from White's side. */
    this.scores = new Map();
  }

  /** A position on the board: {@code moves} are the moves from {@code previous} (findMoves), or null if unknown. */
  observe(previous, fen, moves) {
    const last = this.start && (this.moves.length ? this.moves[this.moves.length - 1].after : this.start);
    if (last && key(last) === key(fen)) return; // the same position again
    if (!(moves && previous && last && key(last) === key(previous))) {
      // A new game, or moves were missed: start over from what is known.
      this.start = moves && previous ? previous : fen;
      this.moves = [];
      if (!moves || !previous) return;
    }
    for (const move of moves) this.moves.push({ color: move.color, san: move.san, uci: move.uci, before: move.before, after: move.after });
  }

  /** The engine's score of a position, from the side to move (as Stockfish gives it). */
  setScore(fen, score) {
    if (!score) return;
    this.scores.set(key(fen), fen.split(' ')[1] === 'w' ? score : negate(score));
  }

  /**
   * The moves that led to {@code fen} (its latest time on the board), for the engine to see
   * repetitions: {start, moves: [uci]}; null when the record has no moves before it.
   */
  line(fen) {
    const positions = this.positions();
    for (let i = positions.length - 1; i >= 1; i--) {
      if (key(positions[i]) === key(fen)) return { start: this.start, moves: this.moves.slice(0, i).map((move) => move.uci) };
    }
    return null;
  }

  /** How many times {@code fen} has been on the board in this record. */
  occurrences(fen) { return this.positions().filter((seen) => key(seen) === key(fen)).length; }

  /** Every position from the start: [start, after move 1, …]. */
  positions() { return this.start ? [this.start, ...this.moves.map((move) => move.after)] : []; }

  /** White's winning chances (-1..1) at each position, null where the engine gave no score. */
  evals() {
    return this.positions().map((fen) => {
      const score = this.scores.get(key(fen));
      return score ? winChance(score) : null;
    });
  }

  /** The moves in PGN, with the tags Lichess needs; [FEN] when the record does not start at the beginning. */
  pgn(result = '*') {
    if (!this.start) return '';
    const tags = ['[Event "Duolingo chess"]', '[Site "https://www.duolingo.com"]', `[Result "${result}"]`];
    if (key(this.start) !== key(START)) tags.push('[SetUp "1"]', `[FEN "${this.start}"]`);
    return tags.join('\n') + '\n\n' + (this.movetext() + ' ' + result).trim() + '\n';
  }

  /** "1. e4 e5 2. Nf3", numbered from the starting position. */
  movetext() {
    const parts = [];
    this.moves.forEach((move, i) => {
      const number = move.before.split(' ')[5];
      if (move.color === 'w') parts.push(`${number}. ${move.san}`);
      else parts.push(i === 0 ? `${number}... ${move.san}` : move.san);
    });
    return parts.join(' ');
  }

  /**
   * A Lichess analysis board with this game: the moves from the start, or (when the record starts
   * mid-game) the last position, since a link cannot carry a starting position and moves together.
   */
  lichessUrl() {
    if (!this.start) return 'https://lichess.org/analysis';
    if (key(this.start) === key(START) && this.moves.length) {
      return 'https://lichess.org/analysis/pgn/' + encodeURIComponent(this.movetext()).replace(/%20/g, '_');
    }
    const fen = this.moves.length ? this.moves[this.moves.length - 1].after : this.start;
    return 'https://lichess.org/analysis/standard/' + fen.replace(/ /g, '_');
  }

  /** A copy that does not change any more, for the previous game's review. */
  snapshot() {
    const copy = new GameRecord();
    copy.start = this.start;
    copy.moves = this.moves.slice();
    copy.scores = new Map(this.scores);
    return copy;
  }
}

/** The points of an evaluation graph of {@code width}×{@code height}: SVG path data, gaps skipped. */
export function evalPath(evals, width, height) {
  if (evals.length < 2) return '';
  const step = width / (evals.length - 1);
  let path = '', pen = false;
  evals.forEach((value, i) => {
    if (value === null) { pen = false; return; }
    const x = (i * step).toFixed(1), y = ((1 - value) / 2 * height).toFixed(1);
    path += (pen ? 'L' : 'M') + x + ' ' + y + ' ';
    pen = true;
  });
  return path.trim();
}
