// Firefox background (an event page, so a document): runs Stockfish here directly. Firefox has no
// offscreen documents, and does not need them.
import './background-shared.js';
import { analyze, cancel } from './engine.js';

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type === 'cancel' && !message.target) { respond({ cancelled: cancel(message.fen) }); return false; }
  if (message.type !== 'analyze' || message.target) return false;
  analyze(message.fen, Math.max(1, Math.min(5, Number(message.multipv) || 1)), Math.max(200, Math.min(5000, Number(message.movetime) || 1000)), message.line)
    .then((result) => respond(result || { error: 'No engine response' }))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});
