// Board coordinates drawn over Duolingo's board, which has none.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { coordinateLabels } from '../src/coords.js';

test('labels a–h along the bottom and 1–8 down the left, turned with the board', () => {
  const white = coordinateLabels({ left: 0, top: 0, size: 800, whiteBottom: true });
  assert.deepEqual(white.filter((_, i) => i % 2 === 0).map((l) => l.text).join(''), 'abcdefgh');
  assert.deepEqual(white.filter((_, i) => i % 2 === 1).map((l) => l.text).join(''), '87654321');
  const black = coordinateLabels({ left: 0, top: 0, size: 800, whiteBottom: false });
  assert.deepEqual(black.filter((_, i) => i % 2 === 0).map((l) => l.text).join(''), 'hgfedcba');
  assert.deepEqual(black.filter((_, i) => i % 2 === 1).map((l) => l.text).join(''), '12345678');
  // Files sit in the bottom row, ranks in the left column; same boxes as BoardLabels.java.
  assert.ok(white[0].y > 700 && white[0].y < 800 && white[1].x < 100);
});
