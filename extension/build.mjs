// Builds the unpacked extension into dist/: bundles the scripts, copies Stockfish and its GPL
// licence, and renders the toolbar icons from the shared logo.
import { build } from 'esbuild';
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { Resvg } from '@resvg/resvg-js';

// One build per browser from the same sources. Firefox gets its own background entry (no offscreen
// documents there) and a manifest derived from Chrome's, so versions and permissions never drift.
const TARGETS = [
  { out: 'dist', browser: 'chrome', esbuild: 'chrome116', background: 'src/background.js', offscreen: true },
  { out: 'dist-firefox', browser: 'firefox', esbuild: 'firefox140', background: 'src/background-firefox.js', offscreen: false },
];

/** Firefox MV3: an event page instead of a service worker, no offscreen permission, a gecko id. */
function firefoxManifest(chrome) {
  const manifest = structuredClone(chrome);
  delete manifest.minimum_chrome_version;
  manifest.background = { scripts: ['background.js'] };
  manifest.permissions = manifest.permissions.filter((permission) => permission !== 'offscreen');
  manifest.browser_specific_settings = {
    gecko: {
      id: 'knightlingo@fadhiilhamizan.github.io',
      // 140 is the first desktop release that knows data_collection_permissions (and an ESR).
      strict_min_version: '140.0',
      // Everything runs locally; nothing is sent anywhere.
      data_collection_permissions: { required: ['none'] },
    },
    gecko_android: { strict_min_version: '142.0' },
  };
  return manifest;
}

const logo = readFileSync('../branding/logo.svg');
const icons = [16, 32, 48, 128].map((size) => [size, new Resvg(logo, { fitTo: { mode: 'width', value: size } }).render().asPng()]);
const chromeManifest = JSON.parse(readFileSync('static/manifest.json', 'utf8'));

for (const target of TARGETS) {
  const out = target.out;
  rmSync(out, { recursive: true, force: true });
  mkdirSync(`${out}/stockfish`, { recursive: true });
  mkdirSync(`${out}/icons`, { recursive: true });

  const entryPoints = { content: 'src/content.js', pageclock: 'src/pageclock.js', background: target.background };
  if (target.offscreen) entryPoints.offscreen = 'src/offscreen.js';
  await build({
    entryPoints,
    outdir: out,
    bundle: true,
    format: 'iife',
    target: target.esbuild,
    loader: { '.bin': 'binary', '.tsv': 'text' },
    legalComments: 'none',
  });

  cpSync('static', out, { recursive: true, filter: (path) => target.offscreen || !path.endsWith('offscreen.html') });
  const manifest = target.browser === 'firefox' ? firefoxManifest(chromeManifest) : chromeManifest;
  writeFileSync(`${out}/manifest.json`, JSON.stringify(manifest, null, 2) + '\n');
  for (const file of ['stockfish-19-lite-single.js', 'stockfish-19-lite-single.wasm']) {
    cpSync(`node_modules/stockfish/bin/${file}`, `${out}/stockfish/${file}`);
  }
  cpSync('node_modules/stockfish/Copying.txt', `${out}/stockfish/COPYING.txt`);
  // Toolbar and store icons, rendered from the shared logo (branding/logo.svg).
  for (const [size, png] of icons) writeFileSync(`${out}/icons/${size}.png`, png);
  console.log('Built', target.browser, 'extension into', out);
}
