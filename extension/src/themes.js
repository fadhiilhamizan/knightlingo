// What kind of slip a mistake was (#B8): allowing a mate, missing one, leaving a piece to be taken,
// missing a capture, or a weaker plan. Counted across games in the stats, so the player sees which
// slip comes back most. app/.../Themes.java is the same.
import { Chess } from 'chess.js';

const VALUE = { p: 1, n: 3, b: 3, r: 5, q: 9, k: 0 };

/** Each theme's words, most serious first. */
export const THEMES = {
  'allowed-mate': 'Allowing a mate',
  'missed-mate': 'Missing a mate',
  'hung-piece': 'Leaving a piece to be taken',
  'missed-capture': 'Missing a capture',
  positional: 'A weaker plan',
};

/**
 * The theme of a graded mistake: entry {fen, uci, bestUci, before, after}, with the scores from the
 * mover's side (as gradeJobs makes them).
 */
export function mistakeTheme(entry) {
  if (!entry || !entry.fen || !entry.uci) return 'positional';
  const { before, after } = entry;
  if (after && 'mate' in after && after.mate < 0) return 'allowed-mate';
  if (before && 'mate' in before && before.mate > 0 && !(after && 'mate' in after && after.mate > 0)) return 'missed-mate';
  let board;
  try {
    board = new Chess(entry.fen);
    board.move({ from: entry.uci.slice(0, 2), to: entry.uci.slice(2, 4), promotion: entry.uci[4] || 'q' });
  } catch {
    return 'positional';
  }
  if (hangs(board)) return 'hung-piece';
  try {
    const start = new Chess(entry.fen);
    const best = entry.bestUci && start.move({ from: entry.bestUci.slice(0, 2), to: entry.bestUci.slice(2, 4), promotion: entry.bestUci[4] || 'q' });
    const playedCapture = new Chess(entry.fen).move({ from: entry.uci.slice(0, 2), to: entry.uci.slice(2, 4), promotion: entry.uci[4] || 'q' }).captured;
    if (best && best.captured && VALUE[best.captured] >= 1 && !playedCapture) return 'missed-capture';
  } catch { /* the best move does not play: no theme from it */ }
  return 'positional';
}

/**
 * Whether the side to move (the opponent, after the mistake) can take a piece worth 3 or more for
 * free: nothing recaptures on that square, or the taker is worth less than what it takes.
 */
function hangs(board) {
  for (const capture of board.moves({ verbose: true }).filter((m) => m.captured && VALUE[m.captured] >= 3)) {
    if (VALUE[capture.piece] < VALUE[capture.captured]) return true;
    board.move(capture);
    const recapture = board.moves({ verbose: true }).some((m) => m.to === capture.to);
    board.undo();
    if (!recapture) return true;
  }
  return false;
}

/** The stats with one more slip of this theme. */
export function addTheme(stats, theme) {
  const themes = { ...(stats.themes || {}) };
  themes[theme] = (themes[theme] || 0) + 1;
  return { ...stats, themes };
}

/** The theme that came back most often, as {theme, label, count}, or null. */
export function topTheme(themes) {
  const order = Object.keys(THEMES);
  const best = Object.entries(themes || {}).filter(([key, n]) => THEMES[key] && n > 0)
    .sort((a, b) => b[1] - a[1] || order.indexOf(a[0]) - order.indexOf(b[0]))[0];
  return best ? { theme: best[0], label: THEMES[best[0]], count: best[1] } : null;
}
