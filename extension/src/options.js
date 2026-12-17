// The opponent's options: while the player waits for the opponent, Hint lists the moves they can
// sensibly make (every move among Stockfish's best few that is not a blunder for them) and, for
// each, the player's best answer. One MultiPV search gives both: each line starts with the
// opponent's move and goes on with the player's reply. Pure logic, so it runs in Node tests;
// app/.../OpponentOptions.java is the same and is kept in step with it.
import { grade, moveWords, formatScore, negate } from './coach.js';
import { reasonsFor } from './reasons.js';
import { Chess } from 'chess.js';
import { ARROW_COLORS } from './miniboard.js';

/** How many lines the engine is asked for, and the most options shown. */
export const OPTION_LINES = 5;

/** A reason worth showing next to a reply: the fallbacks say nothing about this move. */
const telling = (reason) => !reason.startsWith('A quiet') && !reason.startsWith('Stockfish’s top');

function after(fen, uci) {
  try {
    const board = new Chess(fen);
    board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
    return board.fen();
  } catch { return null; }
}

/**
 * The opponent's sensible moves in a position where they are to move, best first:
 * [{uci, words, kind, reply: {uci, words, reason} | null, eval}], where eval is the score after
 * the line from the player's side. lines: the engine's MultiPV lines, scores from the opponent's side.
 */
export function opponentOptions(fen, lines) {
  if (!lines || !lines.length || !lines[0].score) return [];
  const best = lines[0];
  const options = [];
  for (const line of lines.slice(0, OPTION_LINES)) {
    if (!line.score || !line.move) continue;
    const { kind } = grade({ before: best.score, after: line.score, played: line.move, best: best.move });
    if (kind === 'blunder') continue;
    const next = after(fen, line.move);
    if (!next) continue;
    const replyUci = line.variation.split(' ')[1];
    let reply = null;
    if (replyUci && after(next, replyUci)) {
      const reason = reasonsFor(next, replyUci).find(telling) || '';
      reply = { uci: replyUci, words: moveWords(next, replyUci), reason };
    }
    options.push({ uci: line.move, words: moveWords(fen, line.move), kind, reply, eval: formatScore(negate(line.score)) });
  }
  return options;
}

/**
 * The dock block for the options: one entry per move, with the player's answer under it, and a
 * board showing the picked option ({@code pick}, chosen with the numbers) as two arrows.
 */
/** Reads a 'pick-option' value: [index, fen], or a bare index (meaning the live position). */
export function parsePick(value) {
  let parsed = value;
  try { parsed = JSON.parse(value); } catch { /* a bare number */ }
  if (Array.isArray(parsed)) return { index: Number(parsed[0]) || 0, fen: typeof parsed[1] === 'string' ? parsed[1] : null };
  return { index: Number(parsed) || 0, fen: null };
}

export function optionsCard(options, fen = null, whiteBottom = true, pick = 0) {
  const note = options.map((option, i) => {
    const theirs = `${i + 1}. ${option.words}${i === 0 ? ' (their best)' : ''}`;
    if (!option.reply) return theirs + '\n   → This ends the game.';
    return `${theirs}\n   → You: ${option.reply.words}` + (option.reply.reason ? `\n     ${option.reply.reason}` : '');
  }).join('\n\n');
  const card = {
    caption: 'Opponent’s options · plan your answer',
    title: options.length === 1 ? 'They have one sensible move' : `${options.length} sensible moves for them`,
    note,
    rows: [['Eval', options.map((option, i) => `${i + 1}: ${option.eval}`).join('  ')]],
  };
  if (fen) {
    const chosen = options[Math.max(0, Math.min(options.length - 1, pick))];
    const arrows = [{ from: chosen.uci.slice(0, 2), to: chosen.uci.slice(2, 4), color: ARROW_COLORS.played }];
    if (chosen.reply) arrows.push({ from: chosen.reply.uci.slice(0, 2), to: chosen.reply.uci.slice(2, 4), color: ARROW_COLORS.better });
    card.board = { fen, whiteBottom, size: 252, arrows };
    card.legend = [['Their move', ARROW_COLORS.played], ['Your answer', ARROW_COLORS.better]];
    if (options.length > 1) {
      card.controls = [{ key: 'pick-option', label: 'Show on the board', help: '',
        // The value names its position too, so the buttons also work on a card stepped back to (‹).
        choices: options.map((_, i) => ({ value: JSON.stringify([i, fen]), label: String(i + 1), on: options[i] === chosen })) }];
      card.optionsOf = { fen, whiteBottom };
    }
  }
  return card;
}
