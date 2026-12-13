// The end-of-game review card: accuracy, how many moves fell in each grade, and the biggest
// mistakes with the move Stockfish preferred. Lives in a shadow root like the dock.
import { GRADES, formatScore } from './coach.js';

const CSS = `
:host { all: initial; }
.card {
  position: fixed; z-index: 2147483647; right: 16px; top: 84px; width: 300px; max-height: calc(100vh - 110px);
  overflow: auto; box-sizing: border-box; padding: 16px; border-radius: 16px;
  background: rgba(19, 31, 36, .94); border: 1px solid rgba(255, 255, 255, .18);
  box-shadow: 0 10px 32px rgba(0, 0, 0, .45); color: #fff;
  font: 600 13px/1.35 "Nunito", "DIN Next Rounded", system-ui, -apple-system, "Segoe UI", sans-serif;
}
.card[hidden] { display: none; }
h2 { margin: 0 0 2px; font-size: 16px; }
.sub { color: #93a5ad; font-size: 12px; margin-bottom: 12px; }
.accuracy { display: flex; align-items: baseline; gap: 6px; margin-bottom: 12px; }
.accuracy b { font-size: 30px; color: #58cc02; }
.counts { display: grid; grid-template-columns: 1fr auto; gap: 3px 12px; margin-bottom: 12px; }
.counts span:nth-child(even) { text-align: right; }
.green { color: #58cc02; } .yellow { color: #ffc800; } .red { color: #ff4b4b; }
ol { margin: 0; padding-left: 18px; }
li { margin-bottom: 8px; }
.best { color: #93a5ad; font-size: 12px; }
.empty { color: #93a5ad; }
button {
  all: unset; position: absolute; top: 10px; right: 12px; cursor: pointer; color: #93a5ad;
  font-size: 18px; line-height: 1; padding: 4px;
}
button:hover { color: #fff; }
`;

export function createReviewCard() {
  const host = document.createElement('knightlingo-review');
  const root = host.attachShadow({ mode: 'closed' });
  root.innerHTML = `<style>${CSS}</style><div class="card" hidden role="dialog" aria-label="Ulasan permainan">
    <button aria-label="Tutup">✕</button><div class="body"></div></div>`;
  document.documentElement.appendChild(host);
  const card = root.querySelector('.card');
  const body = root.querySelector('.body');
  root.querySelector('button').addEventListener('click', () => { card.hidden = true; });
  const escape = (text) => String(text).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

  return {
    visible: () => !card.hidden,
    hide() { card.hidden = true; },
    destroy() { host.remove(); },
    show(summary, finished) {
      const rows = Object.entries(GRADES).map(([kind, g]) =>
        `<span class="${g.dot}">${g.icon} ${g.label}</span><span>${summary.counts[kind]}</span>`).join('');
      const worst = summary.worst.length
        ? `<ol>${summary.worst.map((m) => `<li><span class="${GRADES[m.kind].dot}">${escape(m.moveLabel)} ${escape(m.san)} ${GRADES[m.kind].icon}</span>
            <div class="best">Terbaik: ${escape(m.bestSan)} (${formatScore(m.before)}) · setelah langkahmu ${formatScore(m.after)}</div></li>`).join('')}</ol>`
        : '<div class="empty">Tidak ada kesalahan berarti. Mantap!</div>';
      body.innerHTML = `<h2>Ulasan permainan</h2>
        <div class="sub">${finished ? 'Permainan selesai' : 'Sejauh ini'} · ${summary.total} langkahmu dinilai</div>
        ${summary.accuracy === null ? '<div class="empty">Belum ada langkah yang dinilai.</div>' : `
        <div class="accuracy"><b>${summary.accuracy.toFixed(0)}%</b><span>akurasi</span></div>
        <div class="counts">${rows}</div>
        <div class="sub">Langkah yang paling perlu dipelajari</div>${worst}`}`;
      card.hidden = false;
    },
  };
}
