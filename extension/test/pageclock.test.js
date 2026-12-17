// pageclock.js: runs the page's animation frames from a worker's beat while a hidden tab plays.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function page() {
  const pageTimers = new Map(); // what the browser holds back
  let timerId = 0;
  const clock = { now: 1234 };
  const browserFrames = new Map();
  let browserId = 0;
  const listeners = {};
  const windowListeners = {};
  const workers = [];
  // Like a real document: hidden and visibilityState are getters on Document.prototype.
  class BaseDocument {
    get hidden() { return this._hidden; }
    get visibilityState() { return this._hidden ? 'hidden' : 'visible'; }
    hasFocus() { return !this._hidden; }
  }
  class FakeDocument extends BaseDocument {}
  const document = new FakeDocument();
  Object.assign(document, {
    _hidden: false,
    documentElement: { dataset: {} },
    addEventListener: (type, fn) => { (listeners[type] ||= []).push(fn); },
    dispatchEvent: (event) => {
      let stopped = false;
      const shared = { ...event, target: document, stopImmediatePropagation: () => { stopped = true; } };
      for (const fn of windowListeners[event.type] || []) { fn(shared); if (stopped) return; }
      for (const fn of listeners[event.type] || []) fn(shared);
    },
  });
  let observer = null;
  const window = {
    requestAnimationFrame: (cb) => { browserFrames.set(++browserId, cb); return browserId; },
    cancelAnimationFrame: (id) => { browserFrames.delete(id); },
    addEventListener: (type, fn) => { (windowListeners[type] ||= []).push(fn); },
    setTimeout: (fn, ms) => { pageTimers.set(++timerId, { fn, ms }); return timerId; },
    clearTimeout: (id) => { pageTimers.delete(id); },
  };
  const context = {
    window, document, performance: { now: () => clock.now },
    Worker: class { constructor() { workers.push(this); } },
    Blob: class {}, URL: { createObjectURL: () => 'blob:clock' },
    Event: class { constructor(type) { this.type = type; } },
    MutationObserver: class { constructor(fn) { observer = fn; } observe() {} },
    setTimeout, setInterval,
  };
  vm.runInNewContext(readFileSync(new URL('../src/pageclock.js', import.meta.url), 'utf8'), context);
  return {
    window, document, browserFrames, listeners, pageTimers, clock,
    hide(on = true) { document._hidden = on; document.dispatchEvent({ type: 'visibilitychange' }); },
    setAuto(on) { if (on) document.documentElement.dataset.knightlingoAuto = '1'; else delete document.documentElement.dataset.knightlingoAuto; observer(); },
    beat() { for (const worker of workers) worker.onmessage(); },
    runBrowserFrames() { const frames = [...browserFrames.values()]; browserFrames.clear(); frames.forEach((cb) => cb(99)); },
    workers,
  };
}

test('a visible tab leaves the frames to the browser', () => {
  const p = page();
  let ran = 0;
  p.setAuto(true);
  p.window.requestAnimationFrame(() => ran++);
  p.beat();
  assert.equal(ran, 0);
  p.runBrowserFrames();
  assert.equal(ran, 1);
});

test('a hidden tab with Auto-play on runs the frames, held ones too, on each beat', () => {
  const p = page();
  const times = [];
  p.window.requestAnimationFrame((t) => times.push(['held', t]));
  p.setAuto(true);
  assert.equal(p.workers.length, 1, 'the clock starts with Auto-play');
  p.document._hidden = true;
  let ticks = 0;
  p.document.addEventListener('knightlingo-tick', () => ticks++);
  p.beat();
  assert.deepEqual(times, [['held', 1234]], 'the frame the browser held back runs on the beat');
  assert.equal(p.browserFrames.size, 0);
  p.window.requestAnimationFrame((t) => times.push(['next', t]));
  p.beat();
  assert.deepEqual(times.at(-1), ['next', 1234]);
  assert.equal(ticks, 2, 'each beat wakes the content script');
});

test('cancelled frames do not run, and showing the tab hands the rest back', () => {
  const p = page();
  p.setAuto(true);
  p.document._hidden = true;
  let ran = 0;
  const id = p.window.requestAnimationFrame(() => ran++);
  p.window.cancelAnimationFrame(id);
  p.beat();
  assert.equal(ran, 0);
  p.window.requestAnimationFrame(() => ran++);
  p.document._hidden = false;
  p.document.dispatchEvent({ type: 'visibilitychange' });
  p.beat();
  assert.equal(ran, 0, 'a visible tab waits for the browser');
  p.runBrowserFrames();
  assert.equal(ran, 1);
});

test('Auto-play off leaves a hidden tab alone', () => {
  const p = page();
  p.setAuto(true);
  p.setAuto(false);
  p.document._hidden = true;
  let ran = 0;
  p.window.requestAnimationFrame(() => ran++);
  p.beat();
  assert.equal(ran, 0);
});

test('while Auto-play is on the page is told it is shown, and does not hear it hide', () => {
  const p = page();
  let heard = 0;
  p.document.addEventListener('visibilitychange', () => heard++);
  p.hide(true);
  assert.equal(p.document.hidden, true, 'Auto-play off: the truth');
  assert.equal(heard, 1);
  p.setAuto(true);
  assert.equal(p.document.hidden, false);
  assert.equal(p.document.visibilityState, 'visible');
  assert.equal(p.document.hasFocus(), true);
  p.hide(false);
  p.hide(true);
  assert.equal(heard, 1, 'no visibilitychange reaches the page');
  let ran = 0;
  p.window.requestAnimationFrame(() => ran++);
  p.beat();
  assert.equal(ran, 1, 'and the clock still knows the tab is hidden');
});

test("the page's short timers run on the beat once due, while the clock drives", () => {
  const p = page();
  p.setAuto(true);
  p.hide(true);
  const ran = [];
  p.window.setTimeout((word) => ran.push(word), 800, 'reply');
  const dropped = p.window.setTimeout(() => ran.push('cleared'), 100);
  p.window.clearTimeout(dropped);
  p.beat();
  assert.deepEqual(ran, [], 'not yet due');
  p.clock.now += 900;
  p.beat();
  assert.deepEqual(ran, ['reply']);
  assert.equal(p.pageTimers.size, 0, "the browser's copy is cancelled");
  p.clock.now += 5000;
  p.beat();
  assert.deepEqual(ran, ['reply'], 'runs once');
  p.hide(false);
  p.window.setTimeout(() => ran.push('shown'), 10);
  p.clock.now += 100;
  p.beat();
  assert.deepEqual(ran, ['reply'], 'a shown tab leaves timers to the browser');
});
