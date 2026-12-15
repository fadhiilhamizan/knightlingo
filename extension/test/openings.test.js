// Opening names from the shared list.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { Chess } from 'chess.js';
import { parseOpenings, openingAt } from '../src/openings.js';

const text = readFileSync(new URL('../../app/src/main/assets/openings.tsv', import.meta.url), 'utf8');
const table = parseOpenings(text);

test('every line of the list can be played', () => {
  const lines = text.split(/\r?\n/).filter((l) => l.trim() && !l.startsWith('#'));
  const names = new Set(lines.map((l) => l.split('\t')[0]));
  assert.equal(new Set([...table.values()].map((o) => o.name)).size, names.size);
  assert.ok(lines.every((l) => l.split('\t').length === 3), 'name, moves and idea on every line');
});

test('names an opening, also when reached in another move order', () => {
  const board = new Chess();
  for (const san of ['e4', 'e5', 'Nf3', 'Nc6', 'Bc4']) board.move(san);
  assert.equal(openingAt(table, board.fen()).name, 'Italian Game');
  const other = new Chess();
  for (const san of ['e4', 'e5', 'Bc4', 'Nc6', 'Nf3']) other.move(san);
  assert.equal(openingAt(table, other.fen()).name, 'Italian Game', 'transposition');
  assert.equal(openingAt(table, new Chess().fen()), null);
});
