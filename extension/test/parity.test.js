// The JS/Java parity fixtures still match what the extension does (the Java tests read the same files).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { optionsFile, historyFile } from '../scripts/parity.mjs';

const read = (name) => readFileSync(new URL(`../../app/src/test/resources/parity/${name}`, import.meta.url), 'utf8').replace(/\r\n/g, '\n');

test('parity fixtures match the extension (run node scripts/parity.mjs after a deliberate change)', () => {
  assert.equal(read('options.tsv'), optionsFile());
  assert.equal(read('history.tsv'), historyFile());
});
