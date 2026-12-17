// Export and import (#B1): settings, puzzles, stats and past games in one JSON file, the same format
// the Android app writes (Backup.java), so they move between browsers and phones. An import replaces
// the settings and stats and adds the puzzles and games to those already here.

export const BACKUP_FORMAT = 'knightlingo-backup';
export const BACKUP_VERSION = 1;

/** The backup file's text. */
export function makeBackup({ settings, puzzles, stats, games, version = '', when = Date.now() }) {
  return JSON.stringify({ format: BACKUP_FORMAT, version: BACKUP_VERSION, app: version, source: 'extension', exported: when,
    settings, puzzles, stats, games }, null, 1);
}

/** A file name for a backup made at {@code when}: knightlingo-backup-2026-12-17.json. */
export function backupName(when = Date.now()) {
  return `knightlingo-backup-${new Date(when).toISOString().slice(0, 10)}.json`;
}

const isObject = (v) => v && typeof v === 'object' && !Array.isArray(v);

/**
 * The parts of a backup file, checked: {settings, puzzles, stats, games}, each null when missing.
 * Throws an Error with words for the player when the file is not a Knightlingo backup.
 */
export function readBackup(text) {
  let data;
  try { data = JSON.parse(text); } catch { throw new Error('This file is not a Knightlingo backup (not JSON).'); }
  if (!isObject(data) || data.format !== BACKUP_FORMAT) throw new Error('This file is not a Knightlingo backup.');
  if (data.version > BACKUP_VERSION) throw new Error('This backup comes from a newer Knightlingo. Update Knightlingo first.');
  // The Android app keeps every setting as text: "1000", "true". Turn them back into values.
  const settings = isObject(data.settings) ? Object.fromEntries(Object.entries(data.settings).map(([k, v]) => {
    if (typeof v !== 'string') return [k, v];
    try { return [k, JSON.parse(v)]; } catch { return [k, v]; }
  })) : null;
  const puzzles = Array.isArray(data.puzzles)
    ? data.puzzles.filter((p) => isObject(p) && typeof p.fen === 'string' && typeof p.best === 'string') : null;
  let stats = null;
  if (isObject(data.stats) && Number.isFinite(data.stats.games)) {
    stats = { ...data.stats };
    // Android keeps only the accuracy of the last games.
    stats.recent = (Array.isArray(stats.recent) ? stats.recent : []).map((g) => (typeof g === 'number' ? { when: 0, accuracy: g, moves: 0, opening: null } : g));
    stats.counts = isObject(stats.counts) ? stats.counts : {};
    stats.openings = isObject(stats.openings) ? stats.openings : {};
    stats.themes = isObject(stats.themes) ? stats.themes : {};
  }
  const games = Array.isArray(data.games)
    ? data.games.filter((g) => isObject(g) && typeof g.start === 'string' && Array.isArray(g.moves)) : null;
  return { settings, puzzles, stats, games };
}

/** In the page: saves {@code text} as a download named {@code name}. */
export function downloadText(name, text) {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.style.display = 'none';
  document.documentElement.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

/** In the page: asks for a .json file and hands its text to {@code onText}; must run inside a click. */
export function pickText(onText) {
  const input = document.createElement('input');
  input.type = 'file';
  input.accept = 'application/json,.json';
  input.style.display = 'none';
  input.addEventListener('change', () => {
    const file = input.files && input.files[0];
    input.remove();
    if (file) file.text().then(onText, () => onText(null));
  });
  document.documentElement.appendChild(input);
  input.click();
}
