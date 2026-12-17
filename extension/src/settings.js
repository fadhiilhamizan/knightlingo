// The player's settings, shown in the dock behind ⚙ and kept in chrome.storage.local. Every value
// is checked against its choices, so a stored value from an older version can never break the dock.
// app/.../Settings.java has the same keys, choices and defaults.

/** key → {label, help, choices: [[value, label]], fallback}. The order is the order on screen. */
export const SETTINGS = {
  hintLevel: { label: 'Hint', help: 'Step by step: first which piece, then where, then the whole move.',
    choices: [['full', 'Whole move'], ['steps', 'Step by step']], fallback: 'full' },
  hintArrows: { label: 'Arrows ahead', help: 'How many moves the hint draws, numbered in order: 1 is your best move only; more add the opponent’s best reply (red, dashed), your next move (green), and so on.',
    choices: [[1, '1'], [2, '2'], [3, '3'], [4, '4'], [6, '6']], fallback: 1 },
  engineMs: { label: 'Thinking time', help: 'Longer is stronger but slower.',
    choices: [[500, '0.5 s'], [1000, '1 s'], [2000, '2 s'], [3000, '3 s']], fallback: 1000 },
  optionLines: { label: 'Their options', help: 'How many of the opponent’s moves Hint lists while they think.',
    choices: [[0, 'Off'], [3, '3'], [5, '5']], fallback: 5 },
  avoidDraws: { label: 'Avoid draws', help: 'Stockfish sees the moves played, so when you are ahead it never repeats a position into a draw.',
    choices: [[true, 'On'], [false, 'Off']], fallback: true },
  threats: { label: 'Threats', help: 'Say what the opponent threatens on your turn.',
    choices: [[true, 'On'], [false, 'Off']], fallback: true },
  unprotected: { label: 'Loose pieces', help: 'Mark pieces on the board that are attacked and not protected.',
    choices: [[false, 'Off'], [true, 'On']], fallback: false },
  autoGoal: { label: 'Auto goal', help: 'Lose gives the game away on purpose (hangs pieces until mated), to bring your rating down.',
    choices: [['win', 'Win'], ['lose', 'Lose']], fallback: 'win' },
  gradeAuto: { label: 'Grade Auto moves', help: 'Off: the review grades only the moves you play yourself. On: Auto-play’s moves are graded too, as if you had played them.',
    choices: [[false, 'Off'], [true, 'On']], fallback: false },
  autoDelayMs: { label: 'Auto pause', help: 'Wait before Auto-play moves.',
    choices: [[0, 'None'], [1000, '1 s'], [2000, '2 s'], [4000, '4 s']], fallback: 0 },
  evalBar: { label: 'Eval bar', help: 'A bar beside the board, as Stockfish sees the game: the bigger your side of it, the better you stand.',
    choices: [[false, 'Off'], [true, 'On']], fallback: false },
  palette: { label: 'Colours', help: 'Colour-blind: blue for your moves and orange-red for the opponent’s, on the board and the small boards.',
    choices: [['standard', 'Standard'], ['colourblind', 'Colour-blind']], fallback: 'standard' },
  updateCheck: { label: 'Check for updates', help: 'On: once a day asks GitHub for the latest Knightlingo version and says when a newer one is out. Nothing about you is sent. Off: Knightlingo never goes online.',
    choices: [[false, 'Off'], [true, 'On']], fallback: false },
  historySize: { label: 'History', help: 'How many earlier cards ‹ › keeps.',
    choices: [[5, '5'], [10, '10'], [20, '20']], fallback: 10 },
  textSize: { label: 'Text size', help: '',
    choices: [[90, 'Small'], [100, 'Normal'], [115, 'Large'], [130, 'Larger']], fallback: 100 },
};

export const DEFAULTS = Object.fromEntries(Object.entries(SETTINGS).map(([key, setting]) => [key, setting.fallback]));

/** Stored values, each replaced by its default unless it is one of its choices. */
export function normalize(stored = {}) {
  const settings = {};
  for (const [key, setting] of Object.entries(SETTINGS)) {
    const value = stored[key];
    settings[key] = setting.choices.some(([choice]) => choice === value) ? value : setting.fallback;
  }
  return settings;
}

/**
 * The dock card for the settings: one row of choices per setting, then the tools. {@code extras}
 * is the number of puzzles (older callers) or {practise: the Practise button's label or null}.
 */
export function settingsCard(settings, extras = {}) {
  const practise = typeof extras === 'number' ? (extras ? `🧩 Practise your mistakes (${extras})` : null) : extras.practise;
  return {
    caption: 'Settings',
    controls: Object.entries(SETTINGS).map(([key, setting]) => ({
      key, label: setting.label, help: setting.help,
      choices: setting.choices.map(([value, label]) => ({ value: JSON.stringify(value), label, on: settings[key] === value })),
    })),
    actions: [
      ...(practise ? [{ id: 'practise', label: practise }] : []),
      { id: 'trainer-open', label: '📖 Opening trainer' },
      { id: 'elo-open', label: '🎯 Elo goal' },
      { id: 'export-data', label: '💾 Export data' },
      { id: 'import-data', label: '📂 Import data' },
      { id: 'tour', label: 'Show the tour again' }, { id: 'close-settings', label: 'Done', primary: true }],
  };
}
