// The checks that tell a real board picture from what a browser returns when it blocks canvas reads.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { transparentFraction, uniformImage } from '../src/pixels.js';

const image = (width, height, pixel) => {
  const data = new Uint8ClampedArray(width * height * 4);
  for (let i = 0; i < width * height; i++) data.set(pixel(i % width, (i / width) | 0), i * 4);
  return { width, height, data };
};

test('a plain white picture counts as blocked, a board does not', () => {
  assert.equal(uniformImage(image(64, 64, () => [255, 255, 255, 255])), true);
  const board = image(64, 64, (x, y) => (((x >> 3) + (y >> 3)) % 2 ? [35, 53, 59, 255] : [19, 31, 36, 255]));
  assert.equal(uniformImage(board), false);
  assert.equal(uniformImage(image(64, 64, () => [0, 0, 0, 0])), false, 'transparent is "empty", not "blocked"');
});

test('measures how much of a picture is transparent', () => {
  assert.equal(transparentFraction(image(32, 32, () => [0, 0, 0, 0])), 1);
  assert.equal(transparentFraction(image(32, 32, () => [9, 9, 9, 255])), 0);
});
