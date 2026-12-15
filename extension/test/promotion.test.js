// Auto-play promotions: finding the page's piece choices by name.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { pieceNamed } from '../src/promotion.js';

test('labels name the four promotion pieces, in English or Indonesian', () => {
  assert.equal(pieceNamed('Queen'), 'q');
  assert.equal(pieceNamed('Promote to rook'), 'r');
  assert.equal(pieceNamed('Gajah'), 'b');
  assert.equal(pieceNamed('kuda'), 'n');
  assert.equal(pieceNamed('wQ'), 'q', 'image file names like wQ.svg');
  assert.equal(pieceNamed('Castle queenside'), null, 'whole words only');
  assert.equal(pieceNamed('King'), null);
  assert.equal(pieceNamed(''), null);
});
