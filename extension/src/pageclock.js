// Runs in the page's own world (manifest: "world": "MAIN"), before Duolingo's scripts.
//
// Duolingo moves its chess game forward in animation frames: the piece slides, the move is
// committed, the opponent answers and the board is drawn, all from requestAnimationFrame. A
// browser runs no animation frames in a hidden tab, so the game itself stops there, and
// Auto-play with it. While Auto-play is on (the content script sets data-knightlingo-auto on
// <html>) and the tab is hidden, this script runs the page's frame callbacks from a worker's
// clock instead: a worker's timers are not slowed down in a background tab the way the page's are.
// Each beat also fires a "knightlingo-tick" event, which wakes the content script to read the
// board and play. Duolingo also pauses the game when it learns the tab is hidden, so while
// Auto-play is on the page is told it is still visible: document.hidden, visibilityState and
// hasFocus() answer as for a shown tab, and visibilitychange and blur do not reach it. The page's
// short timers (the opponent's thinking pause, say) are run on the beat too, once due: Chrome holds
// a background tab's timers back to once a second, and after five minutes to once a minute. A
// visible tab, or Auto-play off, leaves all of this to the browser.
(() => {
  if (window.__knightlingoClock) return;
  window.__knightlingoClock = true;

  const BEAT_MS = 50;
  const realRequest = window.requestAnimationFrame.bind(window);
  const realCancel = window.cancelAnimationFrame.bind(window);
  const root = document.documentElement;
  const wanted = () => root.dataset.knightlingoAuto === '1';
  const proto = Object.getPrototypeOf(Object.getPrototypeOf(document)); // Document.prototype
  const realHidden = Object.getOwnPropertyDescriptor(proto, 'hidden').get;
  const realState = Object.getOwnPropertyDescriptor(proto, 'visibilityState').get;
  const realFocus = proto.hasFocus;
  // knightlingoTestHidden: lets a test act as if the tab were hidden while it is shown.
  const hidden = () => realHidden.call(document) || root.dataset.knightlingoTestHidden === '1';
  const driving = () => hidden() && wanted();

  // What the page is told while Auto-play is on: a tab that is shown and focused.
  Object.defineProperty(proto, 'hidden', {
    configurable: true, enumerable: true,
    get() { return wanted() ? false : realHidden.call(this); },
  });
  Object.defineProperty(proto, 'visibilityState', {
    configurable: true, enumerable: true,
    get() { return wanted() ? 'visible' : realState.call(this); },
  });
  proto.hasFocus = function hasFocus() { return wanted() ? true : realFocus.call(this); };
  // Registered first, on the window in the capture phase, so no page listener sees these events.
  window.addEventListener('visibilitychange', (event) => {
    onVisibility();
    if (wanted()) event.stopImmediatePropagation();
  }, true);
  window.addEventListener('blur', (event) => { if (wanted() && event.target === window) event.stopImmediatePropagation(); }, true);

  // Frame callbacks handed to the browser and not yet run: moved to our own queue when the tab
  // hides, or they would wait there until it is shown again.
  const atBrowser = new Map(); // browser id → {ours, callback}
  const queued = new Map(); // our id → callback
  let nextId = 1;
  const ids = new Map(); // our id → browser id, while handed to the browser

  function handToBrowser(id, callback) {
    const real = realRequest((time) => {
      atBrowser.delete(real);
      ids.delete(id);
      callback(time);
    });
    atBrowser.set(real, { id, callback });
    ids.set(id, real);
  }

  // Timers set while the clock drives: the beat runs each once it is due, if the browser has not.
  const LONGEST_TIMER_MS = 60000;
  const realSetTimeout = window.setTimeout.bind(window);
  const realClearTimeout = window.clearTimeout.bind(window);
  const timers = new Map(); // browser id → {run, due}
  window.setTimeout = function setTimeout(handler, ms, ...args) {
    if (typeof handler !== 'function') return realSetTimeout(handler, ms, ...args);
    const wait = Math.max(0, Number(ms) || 0);
    let id = 0;
    const run = () => { timers.delete(id); handler.apply(window, args); };
    id = realSetTimeout(run, wait);
    if (driving() && wait <= LONGEST_TIMER_MS) timers.set(id, { run, due: performance.now() + wait });
    return id;
  };
  window.clearTimeout = function clearTimeout(id) {
    timers.delete(id);
    return realClearTimeout(id);
  };
  function dueTimers() {
    const now = performance.now();
    for (const [id, timer] of [...timers]) {
      if (timer.due > now || !timers.has(id)) continue;
      realClearTimeout(id);
      try { timer.run(); } catch (error) { realSetTimeout(() => { throw error; }); }
    }
  }

  window.requestAnimationFrame = function requestAnimationFrame(callback) {
    const id = nextId++;
    if (driving()) queued.set(id, callback);
    else handToBrowser(id, callback);
    return id;
  };
  window.cancelAnimationFrame = function cancelAnimationFrame(id) {
    queued.delete(id);
    const real = ids.get(id);
    if (real !== undefined) { realCancel(real); atBrowser.delete(real); ids.delete(id); }
  };

  /** One frame: every queued callback, with the same timestamp, as a browser frame would. */
  function frame() {
    if (!queued.size) return;
    const callbacks = [...queued.values()];
    queued.clear();
    const now = performance.now();
    for (const callback of callbacks) {
      try { callback(now); } catch (error) { setTimeout(() => { throw error; }); }
    }
  }

  function beat() {
    if (!driving()) { if (queued.size) onVisibility(); timers.clear(); return; }
    dueTimers();
    // Take over what the browser holds back for a hidden tab.
    for (const [real, { id, callback }] of atBrowser) {
      realCancel(real);
      ids.delete(id);
      queued.set(id, callback);
    }
    atBrowser.clear();
    frame();
    document.dispatchEvent(new Event('knightlingo-tick'));
  }

  // Shown again: the browser runs the frames from here on.
  function onVisibility() {
    if (hidden()) return;
    const pending = [...queued.entries()];
    queued.clear();
    for (const [id, callback] of pending) handToBrowser(id, callback);
  }

  let worker = null;
  function startClock() {
    if (worker) return;
    try {
      const source = `setInterval(() => postMessage(0), ${BEAT_MS});`;
      worker = new Worker(URL.createObjectURL(new Blob([source], { type: 'text/javascript' })));
      worker.onmessage = beat;
    } catch {
      // No worker allowed: a page timer is slower in the background, but still better than none.
      setInterval(beat, BEAT_MS);
      worker = true;
    }
  }
  // The clock only starts once Auto-play is turned on, and costs nothing while the tab is shown.
  new MutationObserver(() => { if (wanted()) startClock(); })
    .observe(root, { attributes: true, attributeFilter: ['data-knightlingo-auto', 'data-knightlingo-test-hidden'] });
  if (wanted()) startClock();
})();
