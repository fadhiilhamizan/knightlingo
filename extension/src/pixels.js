// Reads the pixels of Duolingo's board canvas. Chrome copies it reliably with drawImage; Firefox can
// hand back an empty copy of a GPU-drawn canvas, so the reader also asks the canvas's own 2D context
// for its pixels, and keeps using whichever way last gave a picture. Everything it tried is kept
// in stats() for debug captures.

/** Share of fully transparent pixels in an ImageData. */
function transparent(image) {
  const data = image.data;
  let clear = 0;
  for (let i = 3; i < data.length; i += 16) if (data[i] === 0) clear++;
  return clear / (data.length / 16);
}

/**
 * True when every sampled pixel has the same colour. Firefox's fingerprinting protection can hand
 * back a plain (often white) picture instead of the canvas; a real board never looks like that.
 */
function uniform(image) {
  const d = image.data;
  let same = 0, total = 0;
  for (let i = 0; i < d.length; i += 64) {
    total++;
    if (d[i] === d[0] && d[i + 1] === d[1] && d[i + 2] === d[2] && d[i + 3] === d[3]) same++;
  }
  return d[3] > 0 && same / total > 0.98;
}

export function createPixelReader() {
  const work = new OffscreenCanvas(1, 1);
  const workContext = work.getContext('2d', { willReadFrequently: true });
  let preferred = 'draw';
  const stats = { draw: { ok: 0, blank: 0, plain: 0, error: 0, ms: 0 }, context: { ok: 0, blank: 0, plain: 0, error: 0, ms: 0 }, lastError: '', used: '', plainColor: '' };

  function size(width, height) {
    if (work.width !== width || work.height !== height) { work.width = width; work.height = height; }
  }

  /** drawImage the page canvas onto our own canvas, then read ours. */
  function viaDraw(canvas, x, y, width, height) {
    size(width, height);
    workContext.clearRect(0, 0, width, height);
    workContext.drawImage(canvas, x, y, width, height, 0, 0, width, height);
    return workContext.getImageData(0, 0, width, height);
  }

  /**
   * The page canvas's own 2D context. Its ImageData belongs to the page (in Firefox, behind an Xray
   * wrapper that makes per-pixel reads slow), so it is copied natively into our canvas first.
   * Duolingo draws its boards in 2D, so asking for a 2D context never takes over a WebGL canvas.
   */
  function viaContext(canvas, x, y, width, height) {
    const context = canvas.getContext('2d');
    if (!context) throw new Error('no 2d context');
    const image = context.getImageData(x, y, width, height);
    size(width, height);
    workContext.putImageData(image, 0, 0);
    return workContext.getImageData(0, 0, width, height);
  }

  const methods = { draw: viaDraw, context: viaContext };

  function attempt(name, canvas, x, y, width, height) {
    const started = performance.now();
    try {
      const image = methods[name](canvas, x, y, width, height);
      stats[name].ms = Math.round((performance.now() - started) * 10) / 10;
      return image;
    } catch (error) {
      stats[name].error++;
      stats.lastError = `${name}: ${error && error.message || error}`;
      return null;
    }
  }

  /**
   * Pixels of a region of the canvas (all of it by default). Tries the way that worked last, then
   * the other one when the first fails or comes back blank. Throws when neither can read it.
   */
  function read(canvas, x = 0, y = 0, width = canvas.width, height = canvas.height) {
    let fallback = null;
    for (const name of [preferred, preferred === 'draw' ? 'context' : 'draw']) {
      const image = attempt(name, canvas, x, y, width, height);
      if (!image) continue;
      if (transparent(image) > 0.9) { stats[name].blank++; fallback ??= image; continue; }
      if (width * height >= 64 * 64 && uniform(image)) {
        stats[name].plain++;
        stats.plainColor = Array.from(image.data.slice(0, 4)).join(',');
        fallback ??= image;
        continue;
      }
      stats[name].ok++;
      preferred = name;
      stats.used = name;
      return image;
    }
    if (fallback) return fallback; // a really empty canvas (PvP's stacked overlay)
    throw new Error(`Can’t read the canvas (${stats.lastError})`);
  }

  /**
   * Whether reading back pixels returns what was drawn. Firefox's fingerprinting protection can
   * add noise to (or blank out) canvas reads; this measures it on a canvas we drew ourselves.
   */
  function selfTest() {
    try {
      const canvas = new OffscreenCanvas(32, 32);
      const context = canvas.getContext('2d', { willReadFrequently: true });
      for (let i = 0; i < 4; i++) { context.fillStyle = ['#23353b', '#131f24', '#ffffff', '#56534a'][i]; context.fillRect((i % 2) * 16, (i >> 1) * 16, 16, 16); }
      const data = context.getImageData(0, 0, 32, 32).data;
      const expected = [[35, 53, 59], [19, 31, 36], [255, 255, 255], [86, 83, 73]];
      let changed = 0, worst = 0;
      for (let p = 0; p < 32 * 32; p++) {
        const x = p % 32, y = (p / 32) | 0;
        const want = expected[(x >= 16 ? 1 : 0) + (y >= 16 ? 2 : 0)];
        const diff = Math.max(...want.map((v, c) => Math.abs(v - data[p * 4 + c])));
        if (diff) { changed++; worst = Math.max(worst, diff); }
      }
      return { changedPixels: changed, worstDifference: worst };
    } catch (error) {
      return { error: String(error && error.message || error) };
    }
  }

  return { read, selfTest, stats: () => ({ preferred, ...JSON.parse(JSON.stringify(stats)) }) };
}

export { transparent as transparentFraction, uniform as uniformImage };
