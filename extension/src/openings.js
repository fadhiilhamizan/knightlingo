// Opening names (#12): the name and main idea of the opening on the board, from the shared list
// app/src/main/assets/openings.tsv. Each line is replayed once to the position it reaches, so an
// opening reached in another move order is still named. app/.../Openings.java is the same.
import { Chess } from 'chess.js';

const key = (fen) => fen.split(' ').slice(0, 2).join(' ');

/** The list as {position key → {name, moves, idea}}; a line that cannot be played is reported and skipped. */
export function parseOpenings(text) {
  const table = new Map();
  for (const line of text.split(/\r?\n/)) {
    if (!line.trim() || line.startsWith('#')) continue;
    const [name, moves, idea] = line.split('\t');
    const board = new Chess();
    try { for (const san of moves.split(' ')) board.move(san); } catch {
      console.warn('[Knightlingo] OPENING_BAD_LINE', name);
      continue;
    }
    table.set(key(board.fen()), { name, moves, idea });
  }
  return table;
}

/** The opening of a position, or null. */
export function openingAt(table, fen) {
  return (fen && table.get(key(fen))) || null;
}

/** The dock block for the opening. */
export function openingCard(opening) {
  return { caption: 'Opening', title: opening.name, note: opening.idea };
}
