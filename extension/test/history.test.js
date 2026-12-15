// Stepping back through earlier dock cards.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { InfoHistory } from '../src/history.js';

test('keeps each new piece of information and steps back and forth through them', () => {
  const h = new InfoHistory(3);
  h.record(['tip A'], 'card1', 'move 1');
  h.record(['tip A', 'mine A'], 'card1b', 'move 1'); // grew: updates the newest entry
  assert.equal(h.entries.length, 1);
  h.record(['mine A'], 'part', 'move 1'); // part of the newest: not stored
  assert.equal(h.entries.length, 1);
  assert.equal(h.nav(), null, 'nothing earlier than what is on screen');
  h.record(['options B'], 'card2', 'move 2');
  assert.deepEqual(h.nav(), { back: true, forward: false, text: 'Latest' });
  h.back();
  assert.equal(h.viewing.card, 'card1b', 'skips the entry the live card already shows');
  assert.equal(h.nav().text, 'Earlier · move 1 · 1/2');
  assert.equal(h.nav().back, false);
  h.forward();
  assert.equal(h.viewing, null, 'forward onto the live card is live again');
  h.record([], 'status note', 'move 2'); // a status note: live card no longer the newest entry
  h.back();
  assert.equal(h.viewing.card, 'card2');
});

test('keeps at most the limit, and an entry dropped while read goes back to live', () => {
  const h = new InfoHistory(2);
  h.record(['a'], 'A', '1');
  h.record(['b'], 'B', '2');
  h.back();
  assert.equal(h.viewing.card, 'A');
  h.record(['c'], 'C', '3');
  assert.deepEqual(h.entries.map((e) => e.card), ['B', 'C']);
  assert.equal(h.viewing, null);
  h.clear();
  assert.equal(h.nav(), null);
});
