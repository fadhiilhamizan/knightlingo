// One Knightlingo per tab. A tab can end up with two copies of the content script: the browser
// re-runs the declared script after an extension reload or update while the background also
// injects one, and Firefox kills an old copy's code but leaves its dock in the page. The newest
// copy claims the tab, clears every Knightlingo element already in the page, and older live copies
// see they no longer own the tab and stop.

const OWNER = 'data-knightlingo-owner';
/** Every element Knightlingo adds to a page is one of these. */
export const UI_SELECTOR = 'chess-tip-dock, knightlingo-review, [data-knightlingo]';

/** Claims the tab for this copy; call before creating any UI. */
export function claimTab(root = document.documentElement) {
  const id = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  root.setAttribute(OWNER, id);
  for (const stale of root.querySelectorAll(UI_SELECTOR)) stale.remove();
  return {
    id,
    /** False once a newer copy has claimed the tab. */
    owns: () => root.getAttribute(OWNER) === id,
  };
}
