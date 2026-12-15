// The first-run tour: a few cards in the dock that say what each button does. Shown once (and
// again from Settings). app/.../Tour.java has the same steps; the Android one leaves out the
// keyboard shortcuts.

export const TOUR = [
  { title: 'Welcome to Knightlingo', note: 'Knightlingo reads the Duolingo board and asks Stockfish, a strong chess engine, for advice. Everything runs on your own device.' },
  { title: '♞ Hint', note: 'On your turn an arrow shows the best move, with why it is good. While the opponent thinks, Hint lists their sensible moves and your best answer to each.\nPrefer to find the move yourself? Settings ⚙ → Hint → Step by step.' },
  { title: '🎓 Learn and 📊 Review', note: 'Learn grades each move as you play. Review shows the whole game: accuracy, mistakes, every move on a board and a graph of the evaluation. Your mistakes become puzzles to practise.' },
  { title: '▶ Auto', note: 'Auto-play makes the moves for you. Use it against Oscar or for practice only.' },
  { title: 'Around the dock', note: 'a1 shows the board coordinates. ⇄ swaps your colour if it was read wrong. ‹ › steps back through earlier advice. ⚙ opens the settings. Tap a block’s title to fold it.', keys: true },
];

export const SHORTCUTS = 'Keys (Alt+Shift+): H Hint · A Auto · L Learn · R Review · C coordinates · G settings · ← → earlier advice.';

/** The dock card for one step of the tour; {@code keys} adds the keyboard shortcuts. */
export function tourCard(step, keys = true) {
  const at = Math.max(0, Math.min(TOUR.length - 1, step));
  const page = TOUR[at];
  const last = at === TOUR.length - 1;
  return {
    caption: `Tour · ${at + 1} of ${TOUR.length}`,
    title: page.title,
    note: page.note + (page.keys && keys ? '\n\n' + SHORTCUTS : ''),
    actions: [
      at > 0 && { id: 'tour-back', label: 'Back' },
      { id: last ? 'tour-done' : 'tour-next', label: last ? 'Start playing' : 'Next', primary: true },
      !last && { id: 'tour-done', label: 'Skip' },
    ].filter(Boolean),
  };
}
