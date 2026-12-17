// Update check (Settings → Check for updates, off by default, #B3): once a day the background asks
// GitHub's public API for the latest release and the dock says when it is newer. The request carries
// nothing about the player; with the setting off, Knightlingo never goes online.

export const RELEASES_API = 'https://api.github.com/repos/fadhiilhamizan/knightlingo/releases/latest';
export const RELEASES_PAGE = 'https://github.com/fadhiilhamizan/knightlingo/releases/latest';
export const CHECK_EVERY_MS = 24 * 60 * 60 * 1000;

/** -1, 0 or 1 as version {@code a} is older than, the same as or newer than {@code b} ("v1.2.10" style). */
export function compareVersions(a, b) {
  const parts = (v) => String(v || '').replace(/^v/i, '').split(/[.-]/).map((p) => parseInt(p, 10) || 0);
  const x = parts(a), y = parts(b);
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) < (y[i] || 0) ? -1 : 1;
  }
  return 0;
}

/** Whether a check is due: never checked, or the last one is a day old. */
export function checkDue(lastAt, now = Date.now()) {
  return !Number.isFinite(lastAt) || now - lastAt >= CHECK_EVERY_MS || now < lastAt;
}

/** From GitHub's release answer: {version, url}, or null. */
export function releaseFrom(json) {
  if (!json || typeof json.tag_name !== 'string') return null;
  const url = typeof json.html_url === 'string' && json.html_url.startsWith('https://github.com/') ? json.html_url : RELEASES_PAGE;
  return { version: json.tag_name.replace(/^v/i, ''), url };
}
