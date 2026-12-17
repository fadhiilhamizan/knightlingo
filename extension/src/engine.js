// Stockfish (WASM, lite single-threaded) in a worker. Port of StockfishEngine.java: one search at
// a time, 1 s per move, and a fresh engine after any timeout so stale output is never reused.
// Chrome runs this in the offscreen document; Firefox in its background page.
const ENGINE = 'stockfish/stockfish-19-lite-single.js';
let engine = null;
let listeners = [];
let queue = Promise.resolve();

function start() {
  engine = new Worker(ENGINE);
  engine.onmessage = (event) => { for (const listener of [...listeners]) listener(String(event.data)); };
  return command('uci', 'uciok', 12000).then(() => {
    engine.postMessage('setoption name Hash value 32');
    engine.postMessage('setoption name Skill Level value 20');
    return command('isready', 'readyok', 12000);
  });
}

function command(line, token, timeout) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { remove(); reject(new Error(`Stockfish timed out waiting for ${token}`)); }, timeout);
    const listener = (text) => { if (text.startsWith(token)) { remove(); resolve(text); } };
    const remove = () => { clearTimeout(timer); listeners = listeners.filter((l) => l !== listener); };
    listeners.push(listener);
    engine.postMessage(line);
  });
}

function reset() {
  if (engine) engine.terminate();
  engine = null;
  listeners = [];
}

/**
 * Reads one principal-variation info line: {depth, rank, variation, score}, or null for other
 * lines. Bound lines are partial results of an aborted window; the next exact line replaces them.
 * The score is from the side to move: centipawns, or mate in N moves (negative: being mated).
 */
export function parseInfo(text) {
  if (!text.startsWith('info depth ') || !text.includes(' pv ')) return null;
  if (/ (upper|lower)bound /.test(text)) return null;
  const found = / score (cp|mate) (-?\d+)/.exec(text);
  const rank = / multipv (\d+)/.exec(text);
  return {
    depth: Number(text.split(' ')[2]),
    rank: rank ? Number(rank[1]) : 1,
    variation: text.slice(text.indexOf(' pv ') + 4).trim(),
    score: found ? (found[1] === 'cp' ? { cp: Number(found[2]) } : { mate: Number(found[2]) }) : null,
  };
}

/**
 * The lines of a MultiPV search, best first, from its info lines: each rank's last exact line,
 * keeping only ranks searched to (nearly) the full depth, so a shallow line never sits beside deep ones.
 */
export function collectLines(infos) {
  const byRank = new Map();
  for (const info of infos) if (info) byRank.set(info.rank, info);
  const deepest = Math.max(0, ...[...byRank.values()].map((line) => line.depth));
  return [...byRank.values()].filter((line) => line.depth >= deepest - 1 && line.variation)
    .sort((a, b) => a.rank - b.rank)
    .map(({ variation, score, depth }) => ({ move: variation.split(' ')[0], variation, score, depth }));
}

/** The search in progress: {fen, stopped}. */
let current = null;

async function search(fen, multipv, movetime, line) {
  if (!engine) await start();
  current = { fen, stopped: false };
  const mine = current;
  const infos = [];
  const info = (text) => { const line = parseInfo(text); if (line) infos.push(line); };
  listeners.push(info);
  try {
    engine.postMessage(`setoption name MultiPV value ${multipv}`);
    // With the moves that led here the engine knows which positions repeat (a draw).
    engine.postMessage(line ? `position fen ${line.start} moves ${line.moves.join(' ')}` : `position fen ${fen}`);
    // Several lines share the time, so a MultiPV search gets half as long again.
    const ms = Math.round(multipv > 1 ? movetime * 1.5 : movetime);
    const best = await command(`go movetime ${ms}`, 'bestmove ', ms + 8000);
    const lines = collectLines(infos);
    const top = lines[0] || { variation: '', depth: 0, score: null };
    const result = { move: best.split(' ')[1], variation: top.variation, depth: top.depth, score: top.score };
    if (multipv > 1) result.lines = lines;
    if (mine.stopped) result.stopped = true;
    return result;
  } finally {
    listeners = listeners.filter((l) => l !== info);
    if (current === mine) current = null;
  }
}

/**
 * Ends the search of {@code fen} early, if it is the one running: Stockfish answers at once with
 * its best move so far, marked {stopped: true} as too shallow to keep.
 */
export function cancel(fen) {
  if (!engine || !current || current.fen !== fen || current.stopped) return false;
  current.stopped = true;
  engine.postMessage('stop');
  return true;
}

/** A {start, moves} line from a message, or null when it is not one. */
function validLine(line) {
  if (!line || typeof line.start !== 'string' || !Array.isArray(line.moves) || !line.moves.length) return null;
  if (!/^[\w/]+ [wb] [-KQkq]+ [-a-h1-8]+( \d+ \d+)?$/.test(line.start)) return null;
  if (!line.moves.every((move) => typeof move === 'string' && /^[a-h][1-8][a-h][1-8][qrbn]?$/.test(move))) return null;
  return { start: line.start, moves: line.moves.slice(-400) };
}

/**
 * Analyses one position; searches queue up and run one at a time. Rejects on engine failure.
 * multipv > 1 also returns {lines: [{move, variation, score, depth}]}, the best few moves.
 * line, {start, moves: [uci]}, gives the moves that led to fen.
 */
export function analyze(fen, multipv = 1, movetime = 1000, line = null) {
  const run = queue.then(() => search(fen, multipv, movetime, validLine(line)));
  queue = run.catch(() => { reset(); });
  return run;
}
