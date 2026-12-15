// The first-run tour.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { TOUR, tourCard, SHORTCUTS } from '../src/tour.js';

test('the tour pages through its steps and ends with Start playing', () => {
  const first = tourCard(0);
  assert.equal(first.caption, `Tour · 1 of ${TOUR.length}`);
  assert.deepEqual(first.actions.map((a) => a.id), ['tour-next', 'tour-done']);
  const last = tourCard(TOUR.length - 1);
  assert.deepEqual(last.actions.map((a) => a.id), ['tour-back', 'tour-done']);
  assert.ok(last.note.includes(SHORTCUTS));
  assert.ok(!tourCard(TOUR.length - 1, false).note.includes(SHORTCUTS), 'Android has no keyboard shortcuts');
  assert.equal(tourCard(99).caption, `Tour · ${TOUR.length} of ${TOUR.length}`);
});
