// Puzzles from your own mistakes (#6): every mistake or blunder of yours becomes a position to
// solve again later, with Stockfish's move as the answer. Kept in the browser's storage, newest
// first, at most PUZZLE_LIMIT. Played on the dock's board: click a piece, then its square.
// app/.../Puzzles.java is the same.
import { moveWords } from './coach.js';
import { ARROW_COLORS } from './miniboard.js';

export const PUZZLE_LIMIT = 60;
/**
 * Spaced repetition: a puzzle solved at the first try comes back after the next of these many
 * days (1, then 3, 7…); one solved after a wrong try comes back the next day; one whose answer was
 * shown comes back in ten minutes, that is in the next practice.
 */
export const INTERVAL_DAYS = [1, 3, 7, 14, 30, 60];
const DAY = 24 * 60 * 60 * 1000;
const SOON = 10 * 60 * 1000;

/** A puzzle from a graded move, or null when it was not a mistake of the player's. */
export function puzzleFrom(entry, when = Date.now()) {
  if (!entry || entry.opponent || !entry.fen || !entry.bestUci) return null;
  if (entry.kind !== 'mistake' && entry.kind !== 'blunder') return null;
  return { fen: entry.fen, best: entry.bestUci, played: entry.uci, san: entry.san, bestSan: entry.bestSan,
    whiteBottom: entry.whiteBottom !== false, kind: entry.kind, added: when, solved: 0, due: when, streak: 0 };
}

/** The list with new puzzles in front; a position already in it is not added twice. */
export function addPuzzles(list, puzzles, limit = PUZZLE_LIMIT) {
  const fresh = puzzles.filter(Boolean).filter((p, i, all) => all.findIndex((q) => q.fen === p.fen) === i);
  const kept = list.filter((p) => !fresh.some((q) => q.fen === p.fen));
  return [...fresh, ...kept].slice(0, limit);
}

/** Whether a puzzle is due for practice (one saved before spaced repetition always is). */
export function isDue(puzzle, now = Date.now()) {
  return !(Number.isFinite(puzzle.due) && puzzle.due > now);
}

/** How many puzzles are due now. */
export function dueCount(list, now = Date.now()) {
  return list.filter((p) => isDue(p, now)).length;
}

/**
 * The order to practise in: when some are due, only those, the longest waiting first (unsolved
 * before solved among equals); when none are, all of them, the soonest due first.
 */
export function practiceOrder(list, now = Date.now()) {
  const due = list.filter((p) => isDue(p, now));
  const pool = due.length ? due : list.slice();
  const at = (p) => (Number.isFinite(p.due) ? p.due : 0);
  return pool.map((p, i) => ({ p, i }))
    .sort((a, b) => (at(a.p) - at(b.p)) || ((a.p.solved || 0) - (b.p.solved || 0)) || (a.i - b.i)).map(({ p }) => p);
}

/**
 * The puzzle after one practice: 'clean' (solved at the first try), 'helped' (solved after a wrong
 * try) or 'failed' (the answer was shown). Sets when it is due again.
 */
export function reviewed(puzzle, outcome, now = Date.now()) {
  const streak = puzzle.streak || 0;
  if (outcome === 'clean') {
    const days = INTERVAL_DAYS[Math.min(streak, INTERVAL_DAYS.length - 1)];
    return { ...puzzle, solved: (puzzle.solved || 0) + 1, streak: streak + 1, due: now + days * DAY };
  }
  if (outcome === 'helped') return { ...puzzle, solved: (puzzle.solved || 0) + 1, streak: 0, due: now + DAY };
  return { ...puzzle, streak: 0, due: now + SOON };
}

/** The Practise button's label: the puzzles due, or all of them when none is. */
export function practiseLabel(list, now = Date.now()) {
  const due = dueCount(list, now);
  return due ? `🧩 Practise your mistakes (${due} due)` : `🧩 Practise your mistakes (${list.length}, none due)`;
}

/** True when the answer is Stockfish's move (a pawn reaching the last rank may leave out the queen). */
export function isAnswer(puzzle, uci) {
  return uci === puzzle.best || (puzzle.best.length === 5 && puzzle.best[4] === 'q' && uci === puzzle.best.slice(0, 4));
}

/**
 * The dock card for a puzzle. state: {index, total, selected, tries, result: null | 'right' | 'wrong' | 'shown'}.
 * The board answers clicks while the puzzle is open.
 */
export function puzzleCard(puzzle, state) {
  const { index, total, selected, tries, result } = state;
  const side = puzzle.fen.split(' ')[1] === 'w' ? 'White' : 'Black';
  const done = result === 'right' || result === 'shown';
  const arrows = [];
  if (done) arrows.push({ from: puzzle.best.slice(0, 2), to: puzzle.best.slice(2, 4), color: ARROW_COLORS.better });
  if (done && puzzle.played) arrows.push({ from: puzzle.played.slice(0, 2), to: puzzle.played.slice(2, 4), color: ARROW_COLORS.played });
  const note = result === 'right' ? `✅ Right: ${moveWords(puzzle.fen, puzzle.best)}.`
    : result === 'shown' ? `The answer: ${moveWords(puzzle.fen, puzzle.best)}.\nIn the game you played ${puzzle.san} (red).`
    : result === 'wrong' ? `Not that one${tries > 1 ? ` (${tries} tries)` : ''}. Try again, or show the answer.`
    : selected ? `Now click where the piece on ${selected} goes.` : `${side} to move. You went wrong here in a game: find the best move. Click a piece, then its square.`;
  const next = done && puzzle.due && result === 'right' ? `\nComes back ${whenAgain(puzzle.due)}.` : '';
  const actions = [];
  if (!done) actions.push({ id: 'puzzle-show', label: 'Show the answer' });
  if (index < total - 1) actions.push({ id: 'puzzle-next', label: 'Next puzzle', primary: done });
  actions.push({ id: 'puzzle-close', label: 'Done', primary: done && index >= total - 1 });
  return {
    caption: `Practise your mistakes · ${index + 1} of ${total}`,
    title: result === 'right' ? 'Solved!' : `Find the best move for ${side}`,
    note: note + next,
    board: { fen: puzzle.fen, whiteBottom: puzzle.whiteBottom, size: 252, arrows, selected: done ? null : selected, clickable: !done },
    legend: done ? [['Best move', ARROW_COLORS.better], ['Your game move', ARROW_COLORS.played]] : null,
    actions,
  };
}

/** When a puzzle comes back, in words: "tomorrow", "in 3 days". */
export function whenAgain(due, now = Date.now()) {
  const days = Math.round((due - now) / DAY);
  return days <= 0 ? 'in this practice again' : days === 1 ? 'tomorrow' : `in ${days} days`;
}
