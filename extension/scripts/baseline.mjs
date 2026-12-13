// Prints how today's code does on every web fixture: npm run baseline
import { fixtures, evaluate } from '../test/web.js';

const rows = fixtures();
if (!rows.length) { console.log('No fixtures in test/fixtures/web/. Import captures with npm run import-capture.'); process.exit(0); }
let located = 0, read = 0, tracked = 0, verified = 0;
for (const fixture of rows) {
  if (!fixture.verified) { console.log(`?  ${fixture.name}  (ground truth not verified)`); continue; }
  verified++;
  const r = evaluate(fixture);
  const ok = (flag) => (flag ? '✔' : '✘');
  const readsOk = r.located && !r.wrong.length;
  const tracksOk = r.tracked && r.side === fixture.whiteBottom;
  located += r.located; read += readsOk; tracked += tracksOk;
  const notes = !r.located ? r.issue
    : [r.wrong.length ? `${r.wrong.length} wrong: ${r.wrong.slice(0, 6).join(' ')}` : '',
      r.uncertain ? `${r.uncertain} unclear` : '',
      (r.selected || null) !== (fixture.selected || null) ? `selected ${r.selected || 'none'} (expected ${fixture.selected || 'none'})` : '',
      (r.highlight || null) !== (fixture.highlight || null) ? `highlight ${r.highlight || 'none'} (expected ${fixture.highlight || 'none'})` : '',
      `tracker=${r.event}`, r.tracked ? `side=${r.side ? 'white' : 'black'}-bottom` : ''].filter(Boolean).join(' · ');
  console.log(`${ok(r.located)} ${ok(readsOk)} ${ok(tracksOk)}  ${fixture.name}  ${notes}`);
}
console.log(`\nlocates ${located}/${verified} · reads ${read}/${verified} · tracks ${tracked}/${verified}`);
