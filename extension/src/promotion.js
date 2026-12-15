// Auto-play promotions: after a pawn reaches the last rank, Duolingo asks which piece it becomes.
// The Android app picks it through accessibility labels ("Queen", "Rook"…); here the page's own
// elements are searched the same way: buttons and pictures named after the four pieces, in
// English or Indonesian, by text, aria-label, title, alt or image file name.

const NAMES = {
  q: ['queen', 'ratu', 'menteri', 'wq', 'bq'],
  r: ['rook', 'benteng', 'wr', 'br'],
  b: ['bishop', 'gajah', 'peluncur', 'wb', 'bb'],
  n: ['knight', 'kuda', 'wn', 'bn'],
};

/** The piece ('q', 'r', 'b', 'n') a label names, or null. Whole words only: "queenside" is not a queen. */
export function pieceNamed(label) {
  const words = String(label || '').toLowerCase().split(/[^a-z]+/).filter(Boolean);
  for (const [piece, names] of Object.entries(NAMES)) if (words.some((word) => names.includes(word))) return piece;
  return null;
}

function labelOf(element) {
  const image = element.tagName === 'IMG' ? element : element.querySelector('img');
  const file = image && image.getAttribute('src') ? image.getAttribute('src').split('/').pop().split('.')[0] : '';
  return [element.getAttribute('aria-label'), element.getAttribute('title'), image && image.getAttribute('alt'),
    element.getAttribute('data-test'), element.textContent, file].filter(Boolean).join(' ');
}

/**
 * The page's promotion choices: {q, r, b, n} → the element to click, only when exactly one
 * visible element names each of the four pieces (anything else is not the promotion dialog).
 */
export function findPromotionChoices(root = document) {
  const found = {};
  for (const element of root.querySelectorAll('button, [role="button"], [role="option"], [role="menuitem"], img')) {
    if (element.closest('[data-knightlingo], chess-tip-dock, knightlingo-review')) continue;
    const rect = element.getBoundingClientRect();
    if (rect.width < 8 || rect.height < 8) continue;
    const piece = pieceNamed(labelOf(element));
    if (!piece) continue;
    const target = element.tagName === 'IMG' ? element.closest('button, [role="button"], [role="option"], [role="menuitem"]') || element : element;
    if (found[piece] && found[piece] !== target) return null;
    found[piece] = target;
  }
  return Object.keys(found).length === 4 ? found : null;
}
