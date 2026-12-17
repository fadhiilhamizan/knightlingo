// Debug mode for collecting real Duolingo web frames. Off by default; Alt+Shift+D toggles it.
// A capture is one JSON file in Downloads/knightlingo-captures/: what vision and the tracker
// concluded, plus the exact board frame vision reads and every other large canvas, as PNG data URLs
// (one file per capture keeps Chrome's download prompts to a minimum).
// Nothing is uploaded: files go straight to the local Downloads folder.

import { save, storageFailed } from './store.js';

const TAG = '[Knightlingo:debug]';
const LOG_SIZE = 300;
const AUTO_GAP_MS = 8000;
const AUTO_LIMIT = 30;

const pad = (n) => String(n).padStart(2, '0');
function stamp(date = new Date()) {
  return `${date.getFullYear()}${pad(date.getMonth() + 1)}${pad(date.getDate())}-`
    + `${pad(date.getHours())}${pad(date.getMinutes())}${pad(date.getSeconds())}-${String(date.getMilliseconds()).padStart(3, '0')}`;
}
const slug = (text) => String(text || 'manual').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 40) || 'manual';

function toDataUrl(blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
}

/** Share of sampled pixels that are fully transparent; near 1 means the copy came back blank. */
export function transparentShare(image) {
  const { data, width, height } = image;
  let blank = 0, total = 0;
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const i = ((Math.trunc((y + 0.5) * height / 16) * width) + Math.trunc((x + 0.5) * width / 16)) * 4;
      total++;
      if (data[i + 3] === 0) blank++;
    }
  }
  return blank / total;
}

/**
 * Copies a canvas's current pixels with {@code read} (the content script's pixel reader, so the
 * capture sees what detection saw); returns null for an empty canvas, an error when unreadable.
 */
function snapshotCanvas(canvas, read) {
  if (!canvas.width || !canvas.height) return null;
  const copy = new OffscreenCanvas(canvas.width, canvas.height);
  const context = copy.getContext('2d', { willReadFrequently: true });
  try {
    const image = read(canvas);
    context.putImageData(image, 0, 0);
    return { copy, transparent: transparentShare(image) };
  } catch (error) {
    return { copy: null, error: String(error && error.message || error) };
  }
}

/**
 * @param {{state: () => object, boardCanvas: () => HTMLCanvasElement|null, read: (canvas) => ImageData, onChange: (on: boolean) => void}} hooks
 */
export function createDebug(hooks) {
  let enabled = false;
  let autoCount = 0;
  let lastAuto = -Infinity;
  let lastAutoReason = '';
  const events = [];

  chrome.storage.local.get('debug').then((stored) => {
    enabled = stored.debug === true;
    if (enabled) console.info(TAG, 'debug mode on · Alt+Shift+S captures a frame');
    hooks.onChange(enabled);
  }).catch(storageFailed('get', 'debug'));

  function setEnabled(value) {
    enabled = value;
    save({ debug: value });
    console.info(TAG, value ? 'debug mode on · Alt+Shift+S captures a frame' : 'debug mode off');
    hooks.onChange(value);
  }

  function log(event, data) {
    if (!enabled) return;
    events.push({ t: Math.round(performance.now()), event, ...(data || {}) });
    if (events.length > LOG_SIZE) events.splice(0, events.length - LOG_SIZE);
  }

  function save(filename, url) {
    return chrome.runtime.sendMessage({ type: 'debug-save', filename: `knightlingo-captures/${filename}`, url });
  }

  async function capture(label = 'manual') {
    const name = `knightlingo-${stamp()}-${slug(label)}`;
    const board = hooks.boardCanvas();
    const canvases = [];
    const images = [];
    const all = [...document.querySelectorAll('canvas')];
    for (let index = 0; index < all.length; index++) {
      const canvas = all[index];
      const rect = canvas.getBoundingClientRect();
      const entry = {
        index, chosen: canvas === board, width: canvas.width, height: canvas.height,
        rect: { left: rect.left, top: rect.top, width: rect.width, height: rect.height },
        className: typeof canvas.className === 'string' ? canvas.className.slice(0, 80) : '',
      };
      canvases.push(entry);
      if (canvas.width < 100 || canvas.height < 100) continue;
      const shot = snapshotCanvas(canvas, hooks.read);
      if (!shot) continue;
      if (shot.error) { entry.error = shot.error; continue; }
      entry.transparent = shot.transparent;
      entry.image = canvas === board ? 'board' : `canvas${index}`;
      images.push(shot.copy.convertToBlob({ type: 'image/png' }).then(toDataUrl).then((url) => [entry.image, url]));
    }
    const report = {
      label, capturedAt: new Date().toISOString(), version: chrome.runtime.getManifest().version,
      page: {
        path: location.pathname, devicePixelRatio: window.devicePixelRatio,
        viewport: { width: window.innerWidth, height: window.innerHeight },
        darkScheme: window.matchMedia('(prefers-color-scheme: dark)').matches,
        visibility: document.visibilityState,
      },
      canvases,
      ...hooks.state(),
      events: events.slice(-120),
      images: Object.fromEntries(await Promise.all(images)),
    };
    const json = await toDataUrl(new Blob([JSON.stringify(report, null, 2)], { type: 'application/json' }));
    const result = await save(`${name}.json`, json);
    const error = !result ? 'no answer from the background script' : result.error || '';
    console.info(TAG, 'CAPTURED', name, error ? 'FAILED ' + error : 'saved');
    log('capture', { name, label, error });
    return { name, error };
  }

  /** Saves a capture and tells the content script how it went (shown in the dock). */
  function run(label) {
    hooks.onCaptured({ pending: true });
    return capture(label).then(hooks.onCaptured, (error) => {
      console.warn(TAG, 'capture failed', error);
      hooks.onCaptured({ error: String(error && error.message || error) });
    });
  }

  /** Called every tick; saves a capture on its own when something looks wrong. */
  function watch(reason) {
    if (!enabled || !reason) { if (!reason) lastAutoReason = ''; return; }
    const now = performance.now();
    if (reason === lastAutoReason || autoCount >= AUTO_LIMIT || now - lastAuto < AUTO_GAP_MS) return;
    lastAuto = now; lastAutoReason = reason; autoCount++;
    run('auto-' + reason);
  }

  // Kept as named functions so destroy() can remove them: a second live copy in the tab would
  // otherwise toggle debug mode back off on the same key press.
  const onKey = (event) => {
    if (!event.altKey || !event.shiftKey || event.ctrlKey || event.metaKey) return;
    if (event.code === 'KeyD') { event.preventDefault(); setEnabled(!enabled); }
    else if (event.code === 'KeyS' && enabled) { event.preventDefault(); run('manual'); }
  };
  window.addEventListener('keydown', onKey, true);

  // Lets a tester trigger a labelled capture from the page console:
  //   window.postMessage({ knightlingo: 'capture', label: 'oscar-white-start' }, '*')
  const onPageMessage = (event) => {
    if (event.source !== window || !event.data || event.data.knightlingo !== 'capture' || !enabled) return;
    run(event.data.label || 'manual');
  };
  window.addEventListener('message', onPageMessage);

  function destroy() {
    enabled = false;
    window.removeEventListener('keydown', onKey, true);
    window.removeEventListener('message', onPageMessage);
  }

  return { enabled: () => enabled, setEnabled, log, capture: run, watch, destroy };
}
