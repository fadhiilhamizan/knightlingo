// chrome.storage.local with failures reported instead of swallowed: a settings, stats or puzzle
// write that fails is logged once per kind and kept for the debug panel, so lost data leaves a trace.

const TAG = '[ChessTip]';
/** The last storage failure: {action, keys, message, at}, or null. */
let lastFailure = null;
const reported = new Set();

/** Whether an error only means this copy of the extension was reloaded or removed (nothing to report). */
function contextGone(error) {
  return /context invalidated|extension context/i.test(String(error && error.message || error));
}

/** A .catch handler for a storage call: logs the failure and remembers it. */
export function storageFailed(action, keys) {
  return (error) => {
    if (contextGone(error)) return;
    const message = String(error && error.message || error);
    lastFailure = { action, keys: [].concat(keys || []).join(','), message, at: Date.now() };
    const kind = `${action}:${lastFailure.keys}`;
    if (reported.has(kind)) return;
    reported.add(kind);
    console.warn(TAG, 'STORAGE_FAILED', lastFailure);
  };
}

/** Writes `values` to chrome.storage.local; a failure is reported, not thrown. */
export function save(values) {
  try {
    return chrome.storage.local.set(values).catch(storageFailed('set', Object.keys(values)));
  } catch (error) {
    storageFailed('set', Object.keys(values))(error);
    return Promise.resolve();
  }
}

/** Removes `keys` from chrome.storage.local; a failure is reported, not thrown. */
export function forget(keys) {
  try {
    return chrome.storage.local.remove(keys).catch(storageFailed('remove', keys));
  } catch (error) {
    storageFailed('remove', keys)(error);
    return Promise.resolve();
  }
}

/** The last storage failure for the debug panel, or null. */
export function storageFailure() { return lastFailure; }
