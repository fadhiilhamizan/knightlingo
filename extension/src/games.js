// Past games (#B5): the last games kept in storage, each with its moves, the engine's scores and the
// graded moves, so the review can replay any of them later. app/.../GameHistory.java is the same.
import { Chess } from 'chess.js';
import { GameRecord } from './gamerecord.js';
import { Review } from './coach.js';

export const GAME_LIMIT = 20;
const key = (fen) => fen.split(' ').slice(0, 4).join(' ');
/** The fields of a graded move the review needs. */
const GRADED_FIELDS = ['moveLabel', 'san', 'uci', 'fen', 'opponent', 'whiteBottom', 'kind', 'drop', 'accuracy', 'before', 'after', 'bestUci', 'bestSan'];

/**
 * A finished (or abandoned) game for the history: {when, start, moves: [uci], scores: [score|null
 * per position], graded, opening, result, autoPlayed, whiteBottom}; null when it has no moves.
 */
export function archive({ record, graded, opening = null, result = '*', autoPlayed = 0, whiteBottom = true, when = Date.now() }) {
  if (!record || !record.start || !record.moves.length) return null;
  const positions = record.positions();
  return {
    when, start: record.start, moves: record.moves.map((m) => m.uci),
    scores: positions.map((fen) => record.scores.get(key(fen)) || null),
    graded: graded.map((m) => Object.fromEntries(GRADED_FIELDS.map((f) => [f, m[f]]))),
    opening, result, autoPlayed, whiteBottom,
  };
}

/** The history with a game in front, at most {@code limit}; the same game twice is kept once. */
export function addToHistory(list, game, limit = GAME_LIMIT) {
  if (!game) return list;
  const same = (a) => a.start === game.start && a.moves.join() === game.moves.join();
  return [game, ...list.filter((g) => !same(g))].slice(0, limit);
}

/**
 * A stored game back as the review shows it: {game: GameRecord, graded, mine, opponent}; null when
 * its moves no longer play (a damaged entry).
 */
export function restore(entry) {
  try {
    const record = new GameRecord();
    record.start = entry.start;
    const board = new Chess(entry.start);
    for (const uci of entry.moves) {
      const before = board.fen();
      const move = board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
      record.moves.push({ color: move.color, san: move.san, uci, before, after: board.fen() });
    }
    record.positions().forEach((fen, i) => {
      const score = entry.scores && entry.scores[i];
      if (score) record.scores.set(key(fen), score);
    });
    const mine = new Review(), opponent = new Review();
    for (const m of entry.graded || []) (m.opponent ? opponent : mine).add(m);
    return { game: record, graded: entry.graded || [], mine: { ...mine.summary(), autoPlayed: entry.autoPlayed || 0 }, opponent: opponent.summary() };
  } catch {
    return null;
  }
}

/** One line of the review's list of past games. */
export function historyLine(entry) {
  const date = new Date(entry.when);
  const day = date.toLocaleDateString(undefined, { day: 'numeric', month: 'short' });
  const mine = (entry.graded || []).filter((m) => !m.opponent);
  const accuracy = mine.length ? `${Math.round(mine.reduce((s, m) => s + m.accuracy, 0) / mine.length)}%` : 'not graded';
  const outcome = entry.result === '1-0' ? (entry.whiteBottom ? 'won' : 'lost') : entry.result === '0-1' ? (entry.whiteBottom ? 'lost' : 'won')
    : entry.result === '1/2-1/2' ? 'draw' : 'unfinished';
  return `${day} · ${outcome} · ${accuracy} · ${Math.ceil(entry.moves.length / 2)} moves${entry.opening ? ` · ${entry.opening}` : ''}`;
}

/** The PGN result of a position that ended the game, or '*'. */
export function resultAt(fen) {
  try {
    const board = new Chess(fen);
    if (board.isCheckmate()) return board.turn() === 'w' ? '0-1' : '1-0';
    if (board.isDraw() || board.isStalemate()) return '1/2-1/2';
  } catch { /* not a position chess.js can load */ }
  return '*';
}
