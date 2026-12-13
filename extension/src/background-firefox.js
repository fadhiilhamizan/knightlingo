// Firefox background (an event page, so a document): runs Stockfish here directly. Firefox has no
// offscreen documents, and does not need them.
import './background-shared.js';
import { analyze } from './engine.js';

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.type !== 'analyze' || message.target) return false;
  analyze(message.fen)
    .then((result) => respond(result || { error: 'No engine response' }))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});
