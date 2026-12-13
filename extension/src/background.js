// Relays analysis requests from the Duolingo tab to the offscreen engine host and toggles the dock.
let creating = null;

async function ensureEngineHost() {
  const contexts = await chrome.runtime.getContexts({ contextTypes: ['OFFSCREEN_DOCUMENT'] });
  if (contexts.length) return;
  creating ??= chrome.offscreen.createDocument({
    url: 'offscreen.html',
    reasons: ['WORKERS'],
    justification: 'Runs the Stockfish chess engine in a web worker.',
  }).finally(() => { creating = null; });
  await creating;
}

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type !== 'analyze' || message.target) return false;
  ensureEngineHost()
    .then(() => chrome.runtime.sendMessage({ target: 'offscreen', type: 'analyze', fen: message.fen }))
    .then((result) => respond(result || { error: 'No engine response' }))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});

// Debug captures: saves a frame or report the content script produced into Downloads.
chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type !== 'debug-save' || message.target) return false;
  if (!/^knightlingo-captures\/[\w.-]+$/.test(message.filename) || !/^data:application\/json;base64,/.test(message.url)) {
    respond({ error: 'Rejected debug file' });
    return false;
  }
  chrome.downloads.download({ url: message.url, filename: message.filename, conflictAction: 'uniquify', saveAs: false })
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
    chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['content.js'] }).catch(() => {});
  }
});

chrome.action.onClicked.addListener((tab) => {
  if (tab.id != null) chrome.tabs.sendMessage(tab.id, { type: 'toggle-dock' }).catch(() => {});
});
