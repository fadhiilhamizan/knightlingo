// Real Duolingo web frames. Each fixture checks three things a fresh tab needs:
//   locates – the board grid is found;  reads – every square matches the ground truth;
//   tracks – a new tracker accepts the position with the right side at the bottom;
//   selects – the enlarged selected piece is recognized, and nothing is when none is selected.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { fixtures, evaluate } from './web.js';

for (const fixture of fixtures()) {
  if (!fixture.verified) {
    test(`web ${fixture.name}`, { todo: 'ground truth not verified yet' }, () => {});
    continue;
  }
  const known = new Set(fixture.known || []);
  const result = evaluate(fixture);
  test(`web ${fixture.name} · locates`, { todo: known.has('locates') && 'known failure' }, () => {
    assert.ok(result.located, result.issue);
  });
  test(`web ${fixture.name} · reads`, { todo: known.has('reads') && 'known failure' }, () => {
    assert.ok(result.located, result.issue);
    assert.deepEqual(result.wrong, []);
  });
  test(`web ${fixture.name} · selects`, { todo: known.has('selects') && 'known failure' }, () => {
    assert.equal(result.selected, fixture.selected || null, 'selected piece');
  });
  test(`web ${fixture.name} · highlight`, { todo: known.has('highlight') && 'known failure' }, () => {
    assert.equal(result.highlight, fixture.highlight || null, 'last-move square');
  });
  test(`web ${fixture.name} · tracks`, { todo: known.has('tracks') && 'known failure' }, () => {
    assert.ok(result.tracked, `tracker: ${result.event}`);
    assert.equal(result.side, fixture.whiteBottom, 'wrong side at the bottom');
  });
}
