// Stats across games (#13), kept in the browser's storage: games graded, average accuracy, how
// the moves split over the grades, the openings played and the last games' accuracy for a trend.
// app/.../Stats.java is the same.
import { topTheme } from './themes.js';

export const RECENT = 20;

export function emptyStats() {
  return { games: 0, moves: 0, accuracySum: 0, counts: { best: 0, good: 0, inaccuracy: 0, mistake: 0, blunder: 0 }, openings: {}, recent: [], themes: {} };
}

/** The stats with one more game: its review summary and opening name (or null). */
export function addGame(stats, summary, opening, when = Date.now()) {
  if (!summary || !summary.total || summary.accuracy === null) return stats;
  const next = { ...emptyStats(), ...stats, counts: { ...emptyStats().counts, ...(stats && stats.counts) }, openings: { ...(stats && stats.openings) } };
  next.games += 1;
  next.moves += summary.total;
  next.accuracySum += summary.accuracy;
  for (const kind of Object.keys(next.counts)) next.counts[kind] += summary.counts[kind] || 0;
  if (opening) next.openings[opening] = (next.openings[opening] || 0) + 1;
  next.recent = [{ when, accuracy: Math.round(summary.accuracy), moves: summary.total, opening: opening || null }, ...(stats && stats.recent || [])].slice(0, RECENT);
  return next;
}

/** What the review shows about all games: null before the first. */
export function statsSummary(stats) {
  if (!stats || !stats.games) return null;
  const average = stats.accuracySum / stats.games;
  const recent = stats.recent.slice(0, 5).map((g) => g.accuracy);
  const earlier = stats.recent.slice(5, 10).map((g) => g.accuracy);
  const mean = (list) => list.reduce((a, b) => a + b, 0) / list.length;
  const trend = recent.length >= 3 && earlier.length >= 3 ? Math.round(mean(recent) - mean(earlier)) : null;
  const favourite = Object.entries(stats.openings).sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : 1))[0];
  const slips = stats.counts.mistake + stats.counts.blunder;
  return {
    games: stats.games,
    average: Math.round(average),
    trend,
    perGame: Math.round((slips / stats.games) * 10) / 10,
    favourite: favourite ? favourite[0] : null,
    /** The slip that came back most often (themes.js), or null. */
    theme: topTheme(stats.themes),
    recent: stats.recent.slice(0, 10).map((g) => g.accuracy).reverse(),
  };
}
