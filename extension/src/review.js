// The end-of-game review card: accuracy, how the moves split over the grades, and the moves most
// worth studying with what Stockfish preferred. Opens next to the dock, never on top of it.
import { Chess } from 'chess.js';
import { GRADES, formatScore, moveWords } from './coach.js';
import { miniBoard, ARROW_COLORS } from './miniboard.js';
import { render, mount } from './dom.js';
import { evalPath } from './gamerecord.js';

const TONES = { green: '#58cc02', yellow: '#ffc800', red: '#ff4b4b' };
const KIND_COLORS = { best: '#58cc02', good: '#89e219', inaccuracy: '#ffc800', mistake: '#ff9600', blunder: '#ff4b4b' };
const WIDTH = 296;
/** "1 move", "3 moves". */
const plural = (count, one, many = one + 's') => `${count} ${count === 1 ? one : many}`;
/** The widest board that fits inside the padding and a vertical scrollbar. */
const BOARD = WIDTH - 28 - 18;

const CSS = `
:host { all: initial; }
.card {
  position: fixed; z-index: 2147483646; width: ${WIDTH}px; box-sizing: border-box; overflow: hidden auto; scrollbar-gutter: stable; padding: 14px;
  border-radius: 18px; background: rgba(19, 31, 36, .96); border: 1px solid rgba(255, 255, 255, .14);
  box-shadow: 0 10px 30px rgba(0, 0, 0, .45); color: #fff;
  font: 700 13px/1.35 "Nunito", "DIN Next Rounded", system-ui, -apple-system, "Segoe UI", sans-serif;
}
.card[hidden] { display: none; }
header { display: flex; align-items: start; gap: 8px; }
header .titles { flex: 1; }
h2 { margin: 0; font-size: 16px; }
.sub { color: #93a5ad; font-size: 12px; }
.close { all: unset; cursor: pointer; color: #93a5ad; font-size: 16px; line-height: 1; padding: 2px 4px; border-radius: 8px; }
.close:hover { color: #fff; background: rgba(255, 255, 255, .08); }
.score { display: flex; align-items: center; gap: 12px; margin: 14px 0 10px; }
.score b { font-size: 34px; line-height: 1; }
.score .what { color: #93a5ad; font-size: 12px; }
.split { display: flex; height: 8px; border-radius: 99px; overflow: hidden; background: #37464f; margin-bottom: 10px; }
.split span { height: 100%; }
.counts { display: grid; grid-template-columns: repeat(5, 1fr); gap: 4px; text-align: center; }
.counts div { padding: 6px 0; border-radius: 10px; background: rgba(255, 255, 255, .05); }
.counts b { display: block; font-size: 15px; }
.counts small { display: block; font-size: 10px; color: #93a5ad; line-height: 1.2; }
.section { color: #93a5ad; font-size: 11px; text-transform: uppercase; letter-spacing: .04em; margin: 14px 0 6px; }
.move { padding: 8px 10px; border-radius: 12px; background: rgba(255, 255, 255, .05); border-left: 3px solid; margin-bottom: 6px; }
.move summary { list-style: none; cursor: pointer; }
.move summary::-webkit-details-marker { display: none; }
.move .top { display: flex; justify-content: space-between; gap: 8px; }
.move .top .toggle { color: #93a5ad; font-size: 11px; }
.move[open] .toggle { transform: rotate(90deg); }
.move .board { margin-top: 8px; }
.legend { display: flex; gap: 12px; margin-top: 6px; font-size: 11px; color: #c4d0d6; }
.legend i { display: inline-block; width: 14px; height: 4px; border-radius: 2px; margin-right: 5px; vertical-align: middle; }
.move .better { color: #c4d0d6; font-size: 12px; margin-top: 2px; }
.move .better b { color: #58cc02; }
.opponent .top { display: flex; justify-content: space-between; gap: 8px; }
.opponent .better { color: #c4d0d6; font-size: 12px; margin-top: 2px; }
.replay .nav { display: flex; align-items: center; gap: 6px; margin: 6px 0; }
.replay .nav button, .tools button { all: unset; cursor: pointer; padding: 4px 10px; border-radius: 10px; background: rgba(255, 255, 255, .08); }
.replay .nav button:hover, .tools button:hover { background: rgba(255, 255, 255, .16); }
.replay .nav button[disabled] { opacity: .35; cursor: default; }
.replay .nav .where { flex: 1; text-align: center; font-size: 12px; }
.replay .graph { display: block; width: 100%; height: 56px; cursor: pointer; border-radius: 8px; background: rgba(255, 255, 255, .04); }
.replay .why { color: #c4d0d6; font-size: 12px; margin-top: 4px; }
.tools { display: flex; gap: 6px; margin-top: 8px; flex-wrap: wrap; }
.tools .done { color: #58cc02; font-size: 12px; align-self: center; }
.stats .better { color: #c4d0d6; font-size: 12px; margin: 2px 0 6px; }
.past summary { cursor: pointer; margin-top: 10px; }
.past .game { display: block; width: 100%; text-align: left; margin-top: 4px; padding: 6px 8px; font: inherit; font-size: 12px;
  color: #f1f7fb; background: #202f36; border: 1px solid #37464f; border-radius: 8px; cursor: pointer; }
.past .game:hover { border-color: #1cb0f6; }
.empty { color: #c4d0d6; padding: 10px; border-radius: 12px; background: rgba(255, 255, 255, .05); }
`;

/** The opponent's accuracy and their biggest slip: where the player could have won something. */
function opponentSection(opponent) {
  if (!opponent || opponent.accuracy === null) return null;
  const slips = opponent.counts.blunder + opponent.counts.mistake;
  const worst = opponent.worst[0];
  return ['div', { class: 'opponent' },
    ['div', { class: 'section' }, 'Opponent'],
    ['div', { class: 'top' },
      ['span', `${Math.round(opponent.accuracy)}% accuracy · ${plural(opponent.total, 'move')}`],
      ['span', { style: `color:${slips ? KIND_COLORS.blunder : KIND_COLORS.best}` }, slips ? `${slips} mistake${slips > 1 ? 's' : ''}` : 'no mistakes']],
    worst && ['div', { class: 'better' }, 'Their biggest slip: ', ['b', { style: `color:${KIND_COLORS[worst.kind]}` }, `${worst.moveLabel} ${worst.san} ${GRADES[worst.kind].icon}`],
      ` · better ${worst.bestSan}`]];
}

const GRAPH_W = 268, GRAPH_H = 56;

/**
 * The replay: the board after each move with the move played (red when it was a mistake) and the
 * better move (green), the evaluation graph (tap it to jump), and the PGN tools.
 * {@code game} is a GameRecord; {@code graded} the graded moves of both sides; {@code ply} the
 * move shown (0 = the start); {@code go(ply)} moves the replay; {@code copied} after Copy PGN.
 */
function replaySection(game, graded, ply, go, copied, onCopy, onLichess) {
  const positions = game.positions();
  if (positions.length < 2) return null;
  const last = positions.length - 1;
  const move = ply > 0 ? game.moves[ply - 1] : null;
  const entry = move && graded.find((m) => m.fen === move.before && m.uci === move.uci);
  const arrows = [];
  if (move) arrows.push({ from: move.uci.slice(0, 2), to: move.uci.slice(2, 4), color: entry && entry.kind !== 'best' && entry.kind !== 'good' ? ARROW_COLORS.played : '#1cb0f6' });
  if (entry && entry.bestUci && entry.bestUci !== move.uci && entry.kind !== 'best') arrows.push({ from: entry.bestUci.slice(0, 2), to: entry.bestUci.slice(2, 4), color: ARROW_COLORS.better });
  const whiteBottom = graded.length ? graded[0].whiteBottom !== false : true;
  const evals = game.evals();
  const x = last ? (ply / last) * GRAPH_W : 0;
  const label = move ? `${move.before.split(' ')[5]}${move.color === 'w' ? '.' : '…'} ${move.san}` : 'Start';
  const jump = (event) => {
    const box = event.currentTarget.getBoundingClientRect();
    go(Math.round(((event.clientX - box.left) / box.width) * last));
  };
  return ['div', { class: 'replay' },
    ['div', { class: 'section' }, 'Replay · every move'],
    ['svg', { class: 'graph', viewBox: `0 0 ${GRAPH_W} ${GRAPH_H}`, preserveAspectRatio: 'none', role: 'img',
      'aria-label': 'Evaluation graph: up is good for White. Tap to jump to a move.', on: { click: jump } },
      ['rect', { x: 0, y: 0, width: GRAPH_W, height: GRAPH_H / 2, fill: 'rgba(255,255,255,.06)' }],
      ['line', { x1: 0, y1: GRAPH_H / 2, x2: GRAPH_W, y2: GRAPH_H / 2, stroke: '#52656d', 'stroke-width': 1 }],
      ['path', { d: evalPath(evals, GRAPH_W, GRAPH_H), fill: 'none', stroke: '#fff', 'stroke-width': 2, 'vector-effect': 'non-scaling-stroke' }],
      ...graded.filter((m) => m.kind === 'mistake' || m.kind === 'blunder').map((m) => {
        const index = game.moves.findIndex((g) => g.before === m.fen && g.uci === m.uci);
        return index >= 0 && ['circle', { cx: ((index + 1) / last) * GRAPH_W, cy: 5, r: 3.5, fill: KIND_COLORS[m.kind] }];
      }),
      ['line', { x1: x, y1: 0, x2: x, y2: GRAPH_H, stroke: '#1cb0f6', 'stroke-width': 2, 'vector-effect': 'non-scaling-stroke' }]],
    ['div', { class: 'nav' },
      ['button', { 'aria-label': 'First move', disabled: ply === 0, on: { click: () => go(0) } }, '⏮'],
      ['button', { 'aria-label': 'Previous move', disabled: ply === 0, on: { click: () => go(ply - 1) } }, '‹'],
      ['span', { class: 'where' }, label, entry ? ['span', { style: `color:${KIND_COLORS[entry.kind]}` }, ` ${GRADES[entry.kind].icon} ${GRADES[entry.kind].label}`] : '',
        ['br'], ['small', { style: 'color:#93a5ad' }, `${ply} / ${last}`]],
      ['button', { 'aria-label': 'Next move', disabled: ply === last, on: { click: () => go(ply + 1) } }, '›'],
      ['button', { 'aria-label': 'Last move', disabled: ply === last, on: { click: () => go(last) } }, '⏭']],
    ['div', { class: 'board' }, miniBoard(move ? move.before : positions[0], { whiteBottom, size: BOARD, arrows })],
    entry && entry.kind !== 'best' && entry.kind !== 'good' && entry.bestUci
      ? ['div', { class: 'why' }, 'Better: ', ['b', { style: 'color:#58cc02' }, moveWords(entry.fen, entry.bestUci)]] : null,
    ['div', { class: 'tools' },
      ['button', { on: { click: onCopy } }, '📋 Copy PGN'],
      ['button', { on: { click: onLichess } }, '🔍 Open in Lichess'],
      copied ? ['span', { class: 'done' }, copied] : null]];
}

/** Across games: the average, the trend, a sparkline of the last games, and the practice button. */
function statsSection(extras, onPractise, onOpenGame) {
  const { stats, puzzles, practise, games } = extras || {};
  if (!stats && !puzzles && !(games && games.length)) return null;
  const parts = [['div', { class: 'section' }, 'All your games']];
  if (stats) {
    const trend = stats.trend === null ? '' : stats.trend > 0 ? ` · ▲ ${stats.trend}% lately` : stats.trend < 0 ? ` · ▼ ${-stats.trend}% lately` : ' · steady lately';
    parts.push(['div', `${stats.games} game${stats.games > 1 ? 's' : ''} · ${stats.average}% average${trend}`]);
    parts.push(['div', { class: 'better' }, `${stats.perGame} mistakes a finished game` + (stats.favourite ? ` · most played: ${stats.favourite}` : '')]);
    if (stats.theme) parts.push(['div', { class: 'better' }, `Most common slip: ${stats.theme.label.toLowerCase()} (${stats.theme.count}×)`]);
    if (stats.recent.length >= 2) {
      const w = 268, h = 28, step = w / (stats.recent.length - 1);
      const points = stats.recent.map((a, i) => `${(i * step).toFixed(1)},${(h - (a / 100) * h).toFixed(1)}`).join(' ');
      parts.push(['svg', { viewBox: `0 0 ${w} ${h}`, width: '100%', height: h, preserveAspectRatio: 'none', role: 'img',
        'aria-label': `Accuracy of your last ${stats.recent.length} games` },
        ['polyline', { points, fill: 'none', stroke: '#58cc02', 'stroke-width': 2, 'vector-effect': 'non-scaling-stroke' }]]);
    }
  }
  if (puzzles) parts.push(['div', { class: 'tools' }, ['button', { on: { click: onPractise } }, practise || `🧩 Practise your mistakes (${puzzles})`]]);
  // Past games (games.js): tap one to replay it here.
  if (games && games.length) {
    parts.push(['details', { class: 'past' }, ['summary', { class: 'section' }, `Past games (${games.length}) · tap to replay`],
      ...games.map((line, i) => ['button', { class: 'game', on: { click: () => onOpenGame(i) } }, line])]);
  }
  return ['div', { class: 'stats' }, ...parts];
}

export function createReviewCard({ anchor, extras = () => null, onPractise = () => {}, onOpenGame = () => {} }) {
  const host = document.createElement('knightlingo-review');
  const root = host.attachShadow({ mode: 'closed' });
  root.append(render([['style', CSS], ['div', { class: 'card', hidden: true, role: 'dialog', 'aria-label': 'Game review' }]]));
  document.documentElement.appendChild(host);
  const card = root.querySelector('.card');

  /** Below the dock when there is room, otherwise beside it; top right without a dock. */
  function place() {
    const dock = anchor();
    const margin = 12, vw = window.innerWidth, vh = window.innerHeight;
    let left = vw - WIDTH - 16, top = 16;
    if (dock) {
      const below = vh - dock.bottom - margin - 16;
      if (below >= 260) { left = dock.left; top = dock.bottom + margin; }
      else {
        left = dock.left - WIDTH - margin >= 0 ? dock.left - WIDTH - margin : dock.right + margin;
        top = dock.top;
      }
    }
    left = Math.max(8, Math.min(vw - WIDTH - 8, left));
    top = Math.max(8, Math.min(vh - 200, top));
    // Never over Duolingo's own buttons, such as Continue on the result bar after a game: the card
    // ends above them, or moves to the other side of the dock when that leaves too little room.
    let bottom = lowestFree(left, top, vh);
    if (dock && bottom - top < 200) {
      const other = left >= dock.left ? Math.max(8, dock.left - WIDTH - margin) : Math.min(vw - WIDTH - 8, dock.right + margin);
      const otherBottom = lowestFree(other, dock.top, vh);
      if (otherBottom - dock.top > bottom - top) { left = other; top = dock.top; bottom = otherBottom; }
    }
    card.style.left = left + 'px';
    card.style.top = top + 'px';
    card.style.maxHeight = Math.max(160, bottom - top) + 'px';
  }

  /** How far down a card at (left, top) may reach before it would cover one of the page's buttons. */
  function lowestFree(left, top, vh) {
    let bottom = vh - 16;
    for (const button of document.querySelectorAll('button, a[role="button"]')) {
      const box = button.getBoundingClientRect();
      if (!box.width || !box.height || box.top <= top + 40 || box.top >= bottom) continue;
      if (box.right <= left || box.left >= left + WIDTH) continue;
      bottom = box.top - 8;
    }
    return bottom;
  }
  // Duolingo's result bar slides in after the game ends: keep checking while the card is open.
  let watcher = 0;
  const onResize = () => { if (!card.hidden) place(); };
  let shown = null, ply = 0, copied = '';
  window.addEventListener('resize', onResize);

  return {
    visible: () => !card.hidden,
    hide() { card.hidden = true; clearInterval(watcher); },
    destroy() { host.remove(); clearInterval(watcher); window.removeEventListener('resize', onResize); },
    /**
     * @param summary the player's graded moves (Review.summary())
     * @param opponent the opponent's, graded in Learn mode too; optional
     * @param title 'Game review' by default, 'Previous game' for the last finished one
     * @param game the GameRecord, for the replay, graph and PGN; optional
     * @param graded both sides' graded moves, for the replay's grades
     */
    show(summary, finished, opponent = null, title = 'Game review', game = null, graded = []) {
      shown = { summary, finished, opponent, title, game, graded };
      ply = game ? game.moves.length : 0;
      copied = '';
      draw();
      card.hidden = false;
      place();
      clearInterval(watcher);
      watcher = setInterval(onResize, 1000);
    },
  };

  function draw() {
    const { summary, finished, opponent, title, game, graded } = shown;
    {
      const header = ['header',
        ['div', { class: 'titles' }, ['h2', title],
          ['div', { class: 'sub' }, `${finished ? 'Game over' : 'So far'} · ${plural(summary.total, 'of your moves', 'of your moves')} graded`
            + (summary.autoPlayed ? ` · ${plural(summary.autoPlayed, 'move')} by Auto-play, not graded` : '')]],
        ['button', { class: 'close', 'aria-label': 'Close', on: { click: () => { card.hidden = true; clearInterval(watcher); } } }, '✕']];
      let content;
      if (summary.accuracy === null) {
        content = ['div', { class: 'empty', style: 'margin-top:12px' }, 'No moves graded yet.', ['br'],
          summary.autoPlayed ? 'Auto-play made your moves; play your own to have them graded.' : 'Turn on 🎓 Learn and play your own moves.'];
      } else {
        const accuracy = Math.round(summary.accuracy);
        const tone = accuracy >= 80 ? TONES.green : accuracy >= 60 ? TONES.yellow : TONES.red;
        const kinds = Object.keys(GRADES);
        const split = kinds.filter((k) => summary.counts[k])
          .map((k) => ['span', { style: `width:${(100 * summary.counts[k]) / summary.total}%;background:${KIND_COLORS[k]}` }]);
        const counts = kinds.map((k) => ['div', ['b', { style: `color:${KIND_COLORS[k]}` }, summary.counts[k]], ['small', GRADES[k].label]]);
        const worst = summary.worst.length
          ? summary.worst.map((m, i) => ['details', { class: 'move', style: `border-color:${KIND_COLORS[m.kind]}`, open: i === 0 },
            ['summary',
              ['div', { class: 'top' },
                ['span', ['span', { class: 'toggle' }, '▸'], ` ${m.moveLabel} ${m.san}`],
                ['span', { style: `color:${KIND_COLORS[m.kind]}` }, `${GRADES[m.kind].icon} ${GRADES[m.kind].label}`]],
              ['div', { class: 'better' }, 'Better: ', ['b', m.fen ? moveWords(m.fen, m.bestUci) : m.bestSan],
                ` · ${formatScore(m.before)} → ${formatScore(m.after)}`]],
            m.fen && m.uci && m.bestUci && [
              ['div', { class: 'board' }, miniBoard(m.fen, { whiteBottom: m.whiteBottom !== false, size: BOARD - 8, arrows: [
                { from: m.uci.slice(0, 2), to: m.uci.slice(2, 4), color: ARROW_COLORS.played },
                { from: m.bestUci.slice(0, 2), to: m.bestUci.slice(2, 4), color: ARROW_COLORS.better }] })],
              ['div', { class: 'legend' },
                ['span', ['i', { style: `background:${ARROW_COLORS.played}` }], 'Your move'],
                ['span', ['i', { style: `background:${ARROW_COLORS.better}` }], 'Better move']]]])
          : ['div', { class: 'empty' }, 'No real mistakes. Nicely played!'];
        content = [
          ['div', { class: 'score' }, ['b', { style: `color:${tone}` }, `${accuracy}%`], ['div', { class: 'what' }, 'accuracy', ['br'], 'against Stockfish']],
          ['div', { class: 'split' }, ...split], ['div', { class: 'counts' }, ...counts],
          ['div', { class: 'section' }, 'Moves to learn from · tap to see the board'], worst];
      }
      const replay = game && replaySection(game, graded, ply, (next) => { ply = Math.max(0, Math.min(game.moves.length, next)); draw(); }, copied,
        () => {
          navigator.clipboard.writeText(game.pgn(finished ? resultOf(game) : '*'))
            .then(() => { copied = 'Copied'; draw(); }, () => { copied = 'Copy failed'; draw(); });
        },
        () => { window.open(game.lichessUrl(), '_blank', 'noopener'); });
      mount(card, [header, content, replay, opponentSection(opponent), statsSection(extras(), onPractise, onOpenGame)]);
    }
  }
}

/** The PGN result of a finished game, from its last position. */
function resultOf(game) {
  const last = game.positions().pop();
  if (!last) return '*';
  try {
    const board = new Chess(last);
    if (board.isCheckmate()) return board.turn() === 'w' ? '0-1' : '1-0';
    if (board.isDraw() || board.isStalemate()) return '1/2-1/2';
  } catch { /* not a position chess.js can load */ }
  return '*';
}
