// Window size and shape: the board must be found and read whatever the monitor, from a small
// laptop to a 4K or 32:9 ultrawide, and whichever canvas Duolingo draws it on.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { PNG } from 'pngjs';
import { frameFromPixels } from '../src/vision.js';
import { BoardSource, boardCandidates, cropAround, LOST_AFTER } from '../src/boardsource.js';
import { vision, fixtures, folder } from './web.js';

const board = (name) => PNG.sync.read(readFileSync(`${folder}${name}.png`));

/** Bilinear resize, as a browser scales a canvas for zoom or display density. */
function resize(src, width, height) {
  const out = new Uint8Array(width * height * 4);
  for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
    const sx = (x + 0.5) * src.width / width - 0.5, sy = (y + 0.5) * src.height / height - 0.5;
    const x0 = Math.max(0, Math.floor(sx)), y0 = Math.max(0, Math.floor(sy));
    const x1 = Math.min(src.width - 1, x0 + 1), y1 = Math.min(src.height - 1, y0 + 1);
    const fx = Math.min(1, Math.max(0, sx - x0)), fy = Math.min(1, Math.max(0, sy - y0));
    for (let c = 0; c < 4; c++) {
      const at = (xx, yy) => src.data[(yy * src.width + xx) * 4 + c];
      out[(y * width + x) * 4 + c] = Math.round(at(x0, y0) * (1 - fx) * (1 - fy) + at(x1, y0) * fx * (1 - fy)
        + at(x0, y1) * (1 - fx) * fy + at(x1, y1) * fx * fy);
    }
  }
  return { width, height, data: out };
}

/** The image centred on a larger canvas filled with one colour. */
function place(image, width, height, rgba, left = (width - image.width) >> 1, top = (height - image.height) >> 1) {
  const out = new Uint8Array(width * height * 4);
  for (let i = 0; i < width * height; i++) out.set(rgba, i * 4);
  for (let y = 0; y < image.height; y++) out.set(image.data.subarray(y * image.width * 4, (y + 1) * image.width * 4), ((y + top) * width + left) * 4);
  return { width, height, data: out };
}

const frame = (image) => frameFromPixels(image.width, image.height, image.data, 4);
const CLEAR = [0, 0, 0, 0], DARK = [19, 31, 36, 255];
// Clean boards only: the checkmate frame draws the mated king mid-animation, which a resize blurs.
const SAMPLES = fixtures().filter((f) => !f.known.length && !f.name.startsWith('firefox-dark-oscar') && !f.name.includes('checkmate')).slice(0, 4);

for (const size of [260, 1100]) {
  for (const [shape, ratio, height, fill] of [['21:9', 21 / 9, 1, CLEAR], ['32:9', 32 / 9, 1, DARK], ['tall', 1, 1.6, CLEAR]]) {
    test(`reads a ${size}px board on a ${shape} canvas`, () => {
      for (const sample of SAMPLES) {
        const canvas = place(resize(board(sample.name), size, size), Math.round(size * ratio), Math.round(size * height), fill);
        const seen = vision().read(frame(canvas));
        assert.ok(seen, `${sample.name}: no board`);
        assert.equal(seen.placement(sample.whiteBottom), sample.placement, sample.name);
      }
    });
  }
}

/** A fake page canvas: what boardsource needs, plus the pixels for the test's reader. */
const canvasOf = (image, cssScale = 1) => ({
  canvas: { width: image.width, height: image.height, isConnected: true, image },
  rect: { width: image.width * cssScale, height: image.height * cssScale },
});

function noise(width, height) {
  const data = new Uint8Array(width * height * 4);
  let seed = 7;
  for (let i = 0; i < data.length; i += 4) {
    seed = (seed * 1103515245 + 12345) & 0x7fffffff;
    data.set([seed & 255, (seed >> 8) & 255, (seed >> 16) & 255, 255], i);
  }
  return { width, height, data };
}

test('picks the wide board canvas over a bigger square character canvas', () => {
  const sample = SAMPLES[0];
  const decoy = canvasOf(noise(1000, 1000));
  const wide = canvasOf(place(resize(board(sample.name), 600, 600), 1400, 600, CLEAR));
  const tiny = canvasOf(noise(120, 120));
  assert.deepEqual(boardCandidates([tiny, wide, decoy]).map((e) => e.canvas), [decoy.canvas, wide.canvas]);
  const reads = [];
  const source = new BoardSource((canvas) => { reads.push(canvas); return !!vision().read(frame(canvas.image)); });
  assert.equal(source.pick([decoy, wide, tiny], 0), wide.canvas);
  assert.equal(source.verified(), wide.canvas);
  // Once found, the board canvas is used without searching again.
  reads.length = 0;
  assert.equal(source.pick([decoy, wide], 10), wide.canvas);
  assert.equal(reads.length, 0);
});

test('searches again only after the chosen canvas keeps failing, and not too often', () => {
  const sample = SAMPLES[0];
  const first = canvasOf(resize(board(sample.name), 500, 500));
  const second = canvasOf(place(resize(board(sample.name), 500, 500), 900, 500, DARK));
  const source = new BoardSource((canvas) => !!vision().read(frame(canvas.image)));
  assert.equal(source.pick([first], 0), first.canvas);
  for (let i = 0; i < LOST_AFTER - 1; i++) source.report(first.canvas, false);
  assert.equal(source.pick([first, second], 100), first.canvas, 'a few failed reads keep the canvas');
  source.report(first.canvas, false);
  assert.equal(source.pick([first, second], 200), first.canvas, 'searches wait for the interval');
  assert.equal(source.pick([first, second], 2000), second.canvas);
  // A canvas taken off the page is never returned.
  second.canvas.isConnected = false;
  assert.equal(source.verified(), null);
});

test('reading only the board part of a huge canvas gives the same board', () => {
  const sample = SAMPLES[1];
  const canvas = place(resize(board(sample.name), 1400, 1400), 3600, 1600, DARK, 1700, 120);
  const whole = vision().read(frame(canvas));
  assert.ok(whole);
  const region = cropAround(whole, canvas.width, canvas.height);
  assert.ok(region, 'a board on a much larger canvas is worth cropping');
  const rows = [];
  for (let y = region.y; y < region.y + region.height; y++) {
    rows.push(canvas.data.subarray((y * canvas.width + region.x) * 4, (y * canvas.width + region.x + region.width) * 4));
  }
  const part = { width: region.width, height: region.height, data: Uint8Array.from(rows.flatMap((r) => [...r])) };
  const cropped = vision().read(frame(part));
  assert.ok(cropped);
  assert.equal(cropped.placement(sample.whiteBottom), sample.placement);
  assert.ok(Math.abs(cropped.left + region.x - whole.left) <= 1);
  assert.ok(Math.abs(cropped.top + region.y - whole.top) <= 1);
  assert.equal(cropAround({ left: 0, top: 0, size: 600 }, 620, 620), null, 'a canvas that is mostly board is read whole');
});
