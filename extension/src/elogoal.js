// Elo goal: plays Oscar game after game, losing on purpose or winning, until the player's chess
// rating reaches the target they set. Pure logic and page lookups; content.js runs it.

/** Lowest and highest target the card accepts. */
export const ELO_MIN = 100;
export const ELO_MAX = 3000;

/** A target typed into the card: a whole number within range, or null. */
export function parseTarget(value) {
  const number = Math.round(Number(String(value).trim()));
  if (!Number.isFinite(number) || String(value).trim() === '') return null;
  return number >= ELO_MIN && number <= ELO_MAX ? number : null;
}

/** 'down' to lose towards a lower target, 'up' to win towards a higher one, null when already there. */
export function direction(elo, target) {
  if (elo === target) return null;
  return target < elo ? 'down' : 'up';
}

/** Whether the rating has reached the target from the side the goal set out from. */
export function reached(goal, elo) {
  return goal.direction === 'down' ? elo <= goal.target : elo >= goal.target;
}

/** The Auto goal a game of this Elo goal is played with. */
export function autoGoalFor(goal) {
  return goal.direction === 'down' ? 'lose' : 'win';
}

/** The signed-in user's id, from Duolingo's jwt_token cookie; null when signed out. */
export function userIdFromCookie(cookie) {
  const token = (String(cookie).match(/(?:^|;\s*)jwt_token=([^;]+)/) || [])[1];
  if (!token) return null;
  try {
    const part = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = part + '='.repeat((4 - (part.length % 4)) % 4);
    const id = JSON.parse(atob(padded)).sub;
    return /^\d+$/.test(String(id)) ? String(id) : null;
  } catch {
    return null;
  }
}

/** The chess rating in Duolingo's matches answer, or null. */
export function eloFrom(matches) {
  const elo = matches && matches.eloRating;
  return Number.isFinite(elo) ? elo : null;
}

/** What the goal wants done next on the page Duolingo shows. */
export function nextStep({ path, hasNext, hasPlay, inGame }) {
  if (hasNext) return 'continue'; // a result screen after a game: Continue until back home
  if (path.startsWith('/chess-match') && inGame) return 'play';
  if (hasPlay) return 'check-elo'; // the chess home: read the rating, then start a game or stop
  if (path.startsWith('/chess-match')) return 'wait'; // the match is loading
  return 'go-home';
}

/** The line the dock shows while the goal runs. */
export function goalLabel(goal, elo) {
  const now = elo == null ? '…' : elo;
  return `Elo goal · ${now} → ${goal.target} · ${goal.direction === 'down' ? 'losing' : 'winning'} · game ${goal.games + 1}`;
}
