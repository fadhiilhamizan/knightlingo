// Chrome background (service worker): relays analysis requests from the Duolingo tab to the
// offscreen document that hosts Stockfish, since service workers cannot start the engine's worker.
import './background-shared.js';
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
  if (message.type === 'cancel' && !message.target) {
    chrome.runtime.sendMessage({ target: 'offscreen', type: 'cancel', fen: message.fen }).then(respond, () => respond({ cancelled: false }));
    return true;
  }
  if (message.type !== 'analyze' || message.target) return false;
  ensureEngineHost()
    .then(() => chrome.runtime.sendMessage({ target: 'offscreen', type: 'analyze', fen: message.fen, multipv: message.multipv, movetime: message.movetime, line: message.line }))
    .then((result) => respond(result || { error: 'No engine response' }))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});
