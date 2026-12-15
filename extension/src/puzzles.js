// Puzzles from your own mistakes (#6): every mistake or blunder of yours becomes a position to
// solve again later, with Stockfish's move as the answer. Kept in the browser's storage, newest
// first, at most PUZZLE_LIMIT. Played on the dock's board: click a piece, then its square.
// app/.../Puzzles.java is the same.
import { moveWords } from './coach.js';
import { ARROW_COLORS } from './miniboard.js';

export const PUZZLE_LIMIT = 60;

/** A puzzle from a graded move, or null when it was not a mistake of the player's. */
export function puzzleFrom(entry, when = Date.now()) {
  if (!entry || entry.opponent || !entry.fen || !entry.bestUci) return null;
  if (entry.kind !== 'mistake' && entry.kind !== 'blunder') return null;
  return { fen: entry.fen, best: entry.bestUci, played: entry.uci, san: entry.san, bestSan: entry.bestSan,
    whiteBottom: entry.whiteBottom !== false, kind: entry.kind, added: when, solved: 0 };
}

/** The list with new puzzles in front; a position already in it is not added twice. */
export function addPuzzles(list, puzzles, limit = PUZZLE_LIMIT) {
  const fresh = puzzles.filter(Boolean).filter((p, i, all) => all.findIndex((q) => q.fen === p.fen) === i);
  const kept = list.filter((p) => !fresh.some((q) => q.fen === p.fen));
  return [...fresh, ...kept].slice(0, limit);
}

/** The order to practise in: unsolved first, then the least solved, newest first among equals. */
export function practiceOrder(list) {
  return list.map((p, i) => ({ p, i })).sort((a, b) => (a.p.solved - b.p.solved) || (a.i - b.i)).map(({ p }) => p);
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
  const actions = [];
  if (!done) actions.push({ id: 'puzzle-show', label: 'Show the answer' });
  if (index < total - 1) actions.push({ id: 'puzzle-next', label: 'Next puzzle', primary: done });
  actions.push({ id: 'puzzle-close', label: 'Done', primary: done && index >= total - 1 });
  return {
    caption: `Practise your mistakes · ${index + 1} of ${total}`,
    title: result === 'right' ? 'Solved!' : `Find the best move for ${side}`,
    note,
    board: { fen: puzzle.fen, whiteBottom: puzzle.whiteBottom, size: 252, arrows, selected: done ? null : selected, clickable: !done },
    legend: done ? [['Best move', ARROW_COLORS.better], ['Your game move', ARROW_COLORS.played]] : null,
    actions,
  };
}
