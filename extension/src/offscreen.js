// Chrome only: the offscreen document that hosts the Stockfish worker for the background script.
import { analyze, cancel } from './engine.js';

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.target === 'offscreen' && message.type === 'cancel') { respond({ cancelled: cancel(message.fen) }); return false; }
  if (message.target !== 'offscreen' || message.type !== 'analyze') return false;
  analyze(message.fen, Math.max(1, Math.min(5, Number(message.multipv) || 1)), Math.max(200, Math.min(5000, Number(message.movetime) || 1000)), message.line)
    .then((result) => respond(result))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});
