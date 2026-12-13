# Knightlingo for Chrome and Firefox

*Chess tips for Duolingo. Knightlingo is an independent project, not affiliated with Duolingo.*

The browser version of the Android app, for Chrome and Firefox: same board reading, tracking, Stockfish tips, dock and
Auto-play, running on Duolingo's web chess (`duolingo.com/chess-matches`).

| Android app | Extension |
|---|---|
| MediaProjection screen capture | Pixels read straight from Duolingo's board `<canvas>`, so the dock and arrow never get in the way |
| `BoardVision.java` + `pieces.bin` | `src/vision.js`, same algorithm and templates |
| `GameTracker.java` (chesslib) | `src/tracker.js` (chess.js) |
| `MoveTip.java`, `AutoPlay.java` | `src/movetip.js`, `src/autoplay.js` |
| Stockfish binary | Stockfish 19 lite (WASM) in a worker (`src/engine.js`), hosted by an offscreen document in Chrome and by the background page in Firefox |
| Accessibility taps | Pointer events dispatched on the board canvas |
| Floating dock, `ArrowView` | `src/dock.js`, `src/arrow.js` |

## Build and load

```bash
npm install
npm run build
```

The build writes two folders from the same sources: `dist/` for Chrome and `dist-firefox/` for
Firefox. Only the background entry (`src/background.js` / `src/background-firefox.js`) and the
manifest differ; the Firefox manifest is derived from `static/manifest.json` in `build.mjs`.

**Chrome:** open `chrome://extensions`, turn on **Developer mode**, choose **Load unpacked**, and
pick the `extension/dist` folder.

**Firefox (140 or newer):** open `about:debugging#/runtime/this-firefox`, choose **Load Temporary
Add-on…**, and pick `extension/dist-firefox/manifest.json`. A temporary add-on is removed when
Firefox closes; a permanent install needs the add-on signed by Mozilla (an unlisted AMO upload).
If the dock does not appear, open the extensions menu (puzzle icon), and allow Knightlingo
on www.duolingo.com. After a rebuild, press **Reload** on the add-on in `about:debugging`.

Open a chess match on duolingo.com; the dock appears at the top right. The toolbar icon (or a long
press on ♞) hides and shows the dock.

## Test

```bash
npm test
```

Runs the JS port against the Android test screenshots and scenarios, and against the real Duolingo
web frames in `test/fixtures/web/`.

## Debug captures

Press **Alt+Shift+D** on a Duolingo chess page to turn debug mode on (a 📷 button appears in the
dock). **Alt+Shift+S** or 📷 saves one JSON file into `Downloads/knightlingo-captures/`: what vision
and the tracker concluded, plus the board frame exactly as vision reads it and every other large
canvas on the page, as PNG data URLs. In debug mode the extension also saves a capture by itself when
the board stays unconfirmed for 3 s, a frame comes back blank, or the detected side flips.

```bash
npm run import-capture -- ~/Downloads/knightlingo-captures/<capture>.json <fixture-name>
npm run baseline   # how today's code does on every fixture
```

Imported fixtures start unverified: check the PNG, correct `placement` and `whiteBottom` in the JSON,
then set `"verified": true`.

Stockfish is GPLv3; its licence ships in `dist/stockfish/COPYING.txt`.
