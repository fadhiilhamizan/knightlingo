// Opening trainer (#B6): play a named opening's moves from openings.tsv on the dock's board. The
// player makes the moves of the side the opening belongs to (the side that plays its last move);
// the other side's moves are played for them. A wrong move is shown, with the right one and the
// opening's idea. app/.../OpeningTrainer.java is the same.
import { Chess } from 'chess.js';
import { ARROW_COLORS } from './miniboard.js';

/** How many openings the choice card offers. */
export const CHOICES = 6;

/**
 * The openings to offer, as [{name, moves, idea}]: the ones the player meets most (stats openings)
 * first, then the shortest lines of three moves or more, without repeats. {@code table} is parseOpenings' map.
 */
export function trainerChoices(table, playedCounts = {}, limit = CHOICES) {
  const all = [...table.values()].filter((o) => o.moves.split(' ').length >= 2);
  const byName = new Map(all.map((o) => [o.name, o]));
  const played = Object.entries(playedCounts).sort((a, b) => b[1] - a[1]).map(([name]) => byName.get(name)).filter(Boolean);
  // Then lines of at least three moves, the shortest first: easiest to remember.
  const rest = all.filter((o) => !played.includes(o) && o.moves.split(' ').length >= 3)
    .sort((a, b) => a.moves.split(' ').length - b.moves.split(' ').length || (a.name < b.name ? -1 : 1));
  return [...played, ...rest].slice(0, limit);
}

/** A new training run of an opening: {opening, sans, ply, side, selected, wrong, done}, the other side's first moves already played. */
export function startTraining(opening) {
  const sans = opening.moves.split(' ');
  const side = sans.length % 2 === 1 ? 'w' : 'b';
  return autoPlay({ opening, sans, ply: 0, side, selected: null, wrong: null, done: false });
}

/** Plays the opponent's moves until it is the player's turn or the line ends. */
function autoPlay(state) {
  let { ply } = state;
  while (ply < state.sans.length && (ply % 2 === 0 ? 'w' : 'b') !== state.side) ply++;
  return { ...state, ply, done: ply >= state.sans.length };
}

/** The position after {@code ply} moves of the line. */
export function positionAt(state, ply = state.ply) {
  const board = new Chess();
  for (const san of state.sans.slice(0, ply)) board.move(san);
  return board.fen();
}

/** The line's move at the current ply, as UCI. */
function expected(state) {
  const board = new Chess(positionAt(state));
  const move = board.move(state.sans[state.ply]);
  return move.from + move.to + (move.promotion || '');
}

/** A click on the trainer's board: pick a piece of the side to move, then where it goes. */
export function trainerSquare(state, square) {
  if (!state || state.done) return state;
  const board = new Chess(positionAt(state));
  const piece = board.get(square);
  if (piece && piece.color === board.turn()) return { ...state, selected: square };
  if (!state.selected) return state;
  const move = board.moves({ square: state.selected, verbose: true }).find((m) => m.to === square);
  if (!move) return { ...state, selected: null };
  const uci = move.from + move.to + (move.promotion ? 'q' : '');
  const want = expected(state);
  if (uci !== want && !(want.length === 5 && uci === want.slice(0, 4))) return { ...state, selected: null, wrong: { uci, want } };
  return autoPlay({ ...state, ply: state.ply + 1, selected: null, wrong: null });
}

/** Shows the expected move and plays it. */
export function trainerReveal(state) {
  if (!state || state.done) return state;
  return autoPlay({ ...state, ply: state.ply + 1, selected: null, wrong: { want: expected(state), shown: true } });
}

/** The card of the choice of openings. */
export function choiceCard(choices) {
  return {
    caption: 'Opening trainer',
    title: 'Pick an opening to practise',
    note: 'You play the side the opening belongs to; the other side’s moves are made for you.',
    actions: [...choices.map((o, i) => ({ id: `trainer-pick:${i}`, label: o.name })), { id: 'trainer-close', label: 'Done' }],
  };
}

/** The dock card while training. */
export function trainerCard(state) {
  const fen = positionAt(state);
  const sideName = state.side === 'w' ? 'White' : 'Black';
  const arrows = [];
  if (state.wrong && state.wrong.uci) arrows.push({ from: state.wrong.uci.slice(0, 2), to: state.wrong.uci.slice(2, 4), color: ARROW_COLORS.played });
  if (state.wrong && state.wrong.want && !state.wrong.shown) arrows.push({ from: state.wrong.want.slice(0, 2), to: state.wrong.want.slice(2, 4), color: ARROW_COLORS.better });
  const yours = Math.ceil(state.sans.filter((_, i) => (i % 2 === 0 ? 'w' : 'b') === state.side).length);
  const made = state.sans.slice(0, state.ply).filter((_, i) => (i % 2 === 0 ? 'w' : 'b') === state.side).length;
  const note = state.done ? `✅ The ${state.opening.name} is on the board.\n${state.opening.idea}`
    : state.wrong && state.wrong.shown ? `The line goes ${state.sans[state.ply - 1]} here. Your move again.`
    : state.wrong ? `Not the ${state.opening.name}: the line plays the green move. Try it.`
    : state.selected ? `Now click where the piece on ${state.selected} goes.`
    : `Move ${made + 1} of ${yours} for ${sideName}. Click a piece, then its square.`;
  return {
    caption: `Opening trainer · ${state.opening.name}`,
    title: state.done ? 'Line complete!' : `Play the ${state.opening.name} as ${sideName}`,
    note,
    board: { fen, whiteBottom: state.side === 'w', size: 252, arrows, selected: state.done ? null : state.selected, clickable: !state.done },
    actions: [
      ...(state.done ? [{ id: 'trainer-again', label: 'Again', primary: true }] : [{ id: 'trainer-reveal', label: 'Show the move' }]),
      { id: 'trainer-choose', label: 'Other opening' }, { id: 'trainer-close', label: 'Done' }],
  };
}
