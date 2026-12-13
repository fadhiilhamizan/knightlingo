// Chrome only: the offscreen document that hosts the Stockfish worker for the background script.
import { analyze } from './engine.js';

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  if (message.target !== 'offscreen' || message.type !== 'analyze') return false;
  analyze(message.fen)
    .then((result) => respond(result))
    .catch((error) => respond({ error: String(error && error.message || error) }));
  return true;
});
