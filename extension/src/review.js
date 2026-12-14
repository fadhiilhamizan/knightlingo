// The end-of-game review card: accuracy, how the moves split over the grades, and the moves most
// worth studying with what Stockfish preferred. Opens next to the dock, never on top of it.
import { GRADES, formatScore, moveWords } from './coach.js';
import { miniBoard, ARROW_COLORS } from './miniboard.js';
import { render, mount } from './dom.js';

const TONES = { green: '#58cc02', yellow: '#ffc800', red: '#ff4b4b' };
const KIND_COLORS = { best: '#58cc02', good: '#89e219', inaccuracy: '#ffc800', mistake: '#ff9600', blunder: '#ff4b4b' };
const WIDTH = 296;

const CSS = `
:host { all: initial; }
.card {
  position: fixed; z-index: 2147483646; width: ${WIDTH}px; box-sizing: border-box; overflow: auto; padding: 14px;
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
      ['span', `${Math.round(opponent.accuracy)}% accuracy · ${opponent.total} moves`],
      ['span', { style: `color:${slips ? KIND_COLORS.blunder : KIND_COLORS.best}` }, slips ? `${slips} mistake${slips > 1 ? 's' : ''}` : 'no mistakes']],
    worst && ['div', { class: 'better' }, 'Their biggest slip: ', ['b', { style: `color:${KIND_COLORS[worst.kind]}` }, `${worst.moveLabel} ${worst.san} ${GRADES[worst.kind].icon}`],
      ` · better ${worst.bestSan}`]];
}

export function createReviewCard({ anchor }) {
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
    card.style.left = left + 'px';
    card.style.top = top + 'px';
    card.style.maxHeight = (vh - top - 16) + 'px';
  }
  const onResize = () => { if (!card.hidden) place(); };
  window.addEventListener('resize', onResize);

  return {
    visible: () => !card.hidden,
    hide() { card.hidden = true; },
    destroy() { host.remove(); window.removeEventListener('resize', onResize); },
    /**
     * @param summary the player's graded moves (Review.summary())
     * @param opponent the opponent's, graded in Learn mode too; optional
     * @param title 'Game review' by default, 'Previous game' for the last finished one
     */
    show(summary, finished, opponent = null, title = 'Game review') {
      const header = ['header',
        ['div', { class: 'titles' }, ['h2', title],
          ['div', { class: 'sub' }, `${finished ? 'Game over' : 'So far'} · ${summary.total} of your moves graded`]],
        ['button', { class: 'close', 'aria-label': 'Close', on: { click: () => { card.hidden = true; } } }, '✕']];
      let content;
      if (summary.accuracy === null) {
        content = ['div', { class: 'empty', style: 'margin-top:12px' }, 'No moves graded yet.', ['br'], 'Turn on 🎓 Learn and play your own moves.'];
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
              ['div', { class: 'board' }, miniBoard(m.fen, { whiteBottom: m.whiteBottom !== false, size: 244, arrows: [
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
      mount(card, [header, content, opponentSection(opponent)]);
      card.hidden = false;
      place();
    },
  };
}
