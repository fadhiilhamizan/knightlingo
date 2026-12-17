// Background work both browsers share: debug downloads, re-injecting the content script after an
// update, and the toolbar button. Each browser's background entry imports this and adds the engine.

/**
 * Firefox refuses data: URLs in downloads.download, so its background page (which has a DOM) turns
 * the data into a blob: URL. Chrome's service worker cannot make blob URLs and accepts data: URLs.
 */
async function downloadUrl(dataUrl) {
  if (typeof URL.createObjectURL !== 'function') return dataUrl;
  const blob = await (await fetch(dataUrl)).blob();
  const url = URL.createObjectURL(blob);
  setTimeout(() => URL.revokeObjectURL(url), 120000);
  return url;
}

// Debug captures: saves a frame or report the content script produced into Downloads.
chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type !== 'debug-save' || message.target) return false;
  if (!/^knightlingo-captures\/[\w.-]+$/.test(message.filename) || !/^data:application\/json;base64,/.test(message.url)) {
    respond({ error: 'Rejected debug file' });
    return false;
  }
  downloadUrl(message.url)
    .then((url) => chrome.downloads.download({ url, filename: message.filename, conflictAction: 'uniquify', saveAs: false }))
    .then((id) => respond({ id }))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});

// Chrome does not re-run content scripts in tabs that were already open when the extension was
// installed, updated or reloaded; their old script is cut off. Inject the new one so a match in
// progress keeps working (the tracker picks the game up mid-way).
chrome.runtime.onInstalled.addListener(async ({ reason }) => {
  // A browser update leaves content scripts running; only a new extension version cuts them off.
  if (reason !== 'install' && reason !== 'update') return;
  const tabs = await chrome.tabs.query({ url: 'https://www.duolingo.com/*' }).catch(() => []);
  for (const tab of tabs) {
    if (tab.id == null || tab.discarded) continue;
    // The page clock first (it keeps the game running in a hidden tab during Auto-play; it skips
    // itself when a copy is already there), then the content script.
    chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['pageclock.js'], world: 'MAIN' }).catch(() => {});
    chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['content.js'] }).catch(() => {});
  }
});

chrome.action.onClicked.addListener((tab) => {
  if (tab.id != null) chrome.tabs.sendMessage(tab.id, { type: 'toggle-dock' }).catch(() => {});
});
