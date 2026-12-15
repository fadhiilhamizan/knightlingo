// Learning mode: works out which move the player made, grades it against Stockfish, and builds the
// end-of-game review. Pure logic (chess.js only) so it runs in Node tests too.
import { Chess } from 'chess.js';
import { ARROW_COLORS } from './miniboard.js';

/** Grades, best first. Thresholds are drops in winning chances on a -1..1 scale (as Lichess). */
export const GRADES = {
  best: { label: 'Best', icon: '✓', dot: 'green' },
  good: { label: 'Good', icon: '✓', dot: 'green' },
  inaccuracy: { label: 'Inaccuracy', icon: '?!', dot: 'yellow' },
  mistake: { label: 'Mistake', icon: '?', dot: 'yellow' },
  blunder: { label: 'Blunder', icon: '??', dot: 'red' },
};

const key = (fen) => fen.split(' ').slice(0, 2).join(' ');

/**
 * The one or two moves that lead from {@code before} to {@code after} (both confirmed positions),
 * each with the position before and after it. Null when no unique path of up to two moves fits.
 */
export function findMoves(before, after) {
  const target = key(after);
  const board = new Chess(before);
  const step = (move) => ({ color: move.color, san: move.san, uci: move.from + move.to + (move.promotion || ''), before: move.before, after: move.after });
  const singles = board.moves({ verbose: true }).filter((m) => key(m.after) === target);
  if (singles.length === 1) return [step(singles[0])];
  if (singles.length > 1) return null;
  let found = null;
  for (const first of board.moves({ verbose: true })) {
    board.move(first);
    for (const second of board.moves({ verbose: true })) {
      if (key(second.after) !== target) continue;
      if (found) return null;
      found = [step(first), step(second)];
    }
    board.undo();
  }
  return found;
}

/** Winning chances in -1..1 for the side the score belongs to. */
export function winChance(score) {
  if (!score) return 0;
  if ('mate' in score) return score.mate > 0 ? 1 : score.mate < 0 ? -1 : 0;
  return 2 / (1 + Math.exp(-0.00368208 * score.cp)) - 1;
}

export const negate = (score) => (!score ? score : 'mate' in score ? { mate: -score.mate } : { cp: -score.cp });

/** A score as the player reads it: "+1.2", "-0.4", "#3" (mate for you) or "#-2" (mate against). */
export function formatScore(score) {
  if (!score) return '?';
  if ('mate' in score) return score.mate === 0 ? '#' : `#${score.mate}`;
  const pawns = score.cp / 100;
  return (pawns > 0 ? '+' : '') + pawns.toFixed(1);
}

/** The value of a finished position for the player who just moved into it. */
export function terminalScore(fen) {
  const board = new Chess(fen);
  if (board.isCheckmate()) return { mate: 0, won: true };
  return { cp: 0 };
}

/**
 * Grades one move. {@code before} is the engine score of the position the player moved from and
 * {@code after} the score of the position the move produced, both from the player's side.
 */
export function grade({ before, after, played, best }) {
  const won = after && after.won;
  const chanceBefore = winChance(before);
  const chanceAfter = won ? 1 : winChance(after);
  const drop = Math.max(0, chanceBefore - chanceAfter);
  const kind = played === best || won ? 'best'
    : drop < 0.02 ? 'best' : drop < 0.1 ? 'good' : drop < 0.2 ? 'inaccuracy' : drop < 0.3 ? 'mistake' : 'blunder';
  // Lichess-style move accuracy from the drop in win percentage.
  const percent = drop * 50;
  const accuracy = Math.max(0, Math.min(100, 103.1668 * Math.exp(-0.04354 * percent) - 3.1669));
  return { kind, drop, accuracy };
}

const PIECE_NAMES = { p: 'Pawn', n: 'Knight', b: 'Bishop', r: 'Rook', q: 'Queen', k: 'King' };

/** A move in words a beginner can follow: "Knight g1 → f3", "Bishop takes knight on c6". */
export function moveWords(fen, uci) {
  let move;
  try { move = new Chess(fen).move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }); } catch { return uci; }
  if (move.flags.includes('k')) return 'Castle kingside (King ' + move.from + ' → ' + move.to + ')';
  if (move.flags.includes('q')) return 'Castle queenside (King ' + move.from + ' → ' + move.to + ')';
  const piece = PIECE_NAMES[move.piece];
  let text = move.captured
    ? `${piece} ${move.from} takes ${PIECE_NAMES[move.captured].toLowerCase()} on ${move.to}`
    : `${piece} ${move.from} → ${move.to}`;
  if (move.promotion) text += `, becomes a ${PIECE_NAMES[move.promotion].toLowerCase()}`;
  return text;
}

/**
 * The dock card for a graded move: a coloured grade badge, the move, and for a missed move a
 * diagram of the position before it with the player's move (red) and the better one (green).
 */
/** A titled list of reasons under a note, or nothing when there are none. */
function bullets(title, reasons, limit = 4) {
  return reasons && reasons.length ? `\n\n${title}\n${reasons.slice(0, limit).map((reason) => '• ' + reason).join('\n')}` : '';
}

export function verdictCard(entry, caption, whiteBottom = true, playedLabel = 'Your move') {
  const g = GRADES[entry.kind];
  const card = { caption, badge: { text: `${g.icon} ${g.label}`, tone: g.dot }, title: `${entry.moveLabel || ''} ${entry.san}`.trim() };
  if (entry.kind === 'best') {
    card.note = (entry.san === entry.bestSan ? 'Same move Stockfish picked.' : 'As strong as Stockfish’s pick.') + bullets('Why it works:', entry.why);
    card.rows = [['Eval', formatScore(entry.after)]];
    return card;
  }
  card.note = `Better: ${entry.fen ? moveWords(entry.fen, entry.bestUci) : entry.bestSan}`
    + bullets('What went wrong:', entry.problems) + bullets('Why the better move works:', entry.why, 3);
  if (entry.fen && entry.uci && entry.bestUci) {
    card.board = { fen: entry.fen, whiteBottom, size: 252, arrows: [
      { from: entry.uci.slice(0, 2), to: entry.uci.slice(2, 4), color: ARROW_COLORS.played },
      { from: entry.bestUci.slice(0, 2), to: entry.bestUci.slice(2, 4), color: ARROW_COLORS.better },
    ] };
    card.legend = [[playedLabel, ARROW_COLORS.played], ['Better move', ARROW_COLORS.better]];
  }
  card.rows = [['Eval', `${formatScore(entry.before)} → ${formatScore(entry.after)}`]];
  if (entry.line) card.rows.push(['Best line', entry.line]);
  return card;
}

/**
 * A short block about the opponent's last move: its grade, what was better for them, and a nudge
 * to look for the punishment when they slipped.
 */
export function opponentBlock(entry) {
  const g = GRADES[entry.kind];
  const block = { caption: 'Opponent’s last move', badge: { text: `${g.icon} ${g.label}`, tone: g.dot }, title: `${entry.moveLabel || ''} ${entry.san}`.trim() };
  if (entry.kind === 'best' || entry.kind === 'good') block.note = 'A solid move.' + bullets('What it does:', entry.why);
  else {
    block.note = `Better for them: ${entry.fen ? moveWords(entry.fen, entry.bestUci) : entry.bestSan}`;
    block.note += bullets('What it does:', entry.why);
    if (entry.kind === 'mistake' || entry.kind === 'blunder') block.note += '\nThey slipped. Look for a way to punish it!';
  }
  return block;
}

/** The moves graded in one game, and their summary. */
export class Review {
  constructor() { this.moves = []; }

  add(entry) { this.moves.push(entry); }

  summary() {
    const counts = Object.fromEntries(Object.keys(GRADES).map((k) => [k, 0]));
    for (const move of this.moves) counts[move.kind]++;
    const accuracy = this.moves.length
      ? this.moves.reduce((sum, move) => sum + move.accuracy, 0) / this.moves.length : null;
    const worst = this.moves.filter((m) => m.kind === 'inaccuracy' || m.kind === 'mistake' || m.kind === 'blunder')
      .sort((a, b) => b.drop - a.drop).slice(0, 5);
    return { total: this.moves.length, accuracy, counts, worst };
  }
}

/** The engine's best move in SAN for a position, or the UCI text if it cannot be played. */
export function sanOf(fen, uci) {
  try {
    const board = new Chess(fen);
    return board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }).san;
  } catch {
    return uci;
  }
}

/** The engine's principal variation as numbered SAN, at most {@code limit} plies. */
export function lineOf(fen, variation, limit = 4) {
  const board = new Chess(fen);
  const parts = [];
  for (const uci of (variation || '').split(' ').filter(Boolean).slice(0, limit)) {
    let move;
    try { move = board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] }); } catch { break; }
    const number = board.moveNumber() - (move.color === 'b' ? 1 : 0);
    parts.push(move.color === 'w' ? `${number}. ${move.san}` : parts.length ? move.san : `${number}… ${move.san}`);
  }
  return parts.join(' ');
}
