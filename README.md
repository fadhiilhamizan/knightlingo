<p align="center"><img src="docs/images/logo.png" width="96" alt="Knightlingo logo: a white knight on a green disc"></p>

<h1 align="center">Knightlingo</h1>

<p align="center"><b>Chess tips for Duolingo</b> · best-move arrows and Auto-play, powered by Stockfish<br>
Android app + Chrome and Firefox extension · everything runs on your own device</p>

<p align="center"><a href="../../releases/latest"><b>⬇ Download the latest release</b></a></p>

> Knightlingo is an independent project. It is **not affiliated with, endorsed by, or connected to Duolingo**.

## What it does

- **Tip:** reads the Duolingo chessboard, asks Stockfish for the best move, and draws an arrow on the board.
- **Auto-play:** plays the suggested move for you, then waits for the opponent's reply.
- **The dock:** a small translucent pill you can drag anywhere. ♞ turns Tip on and off, ▶ starts or stops Auto-play, and the coloured dot shows the state at a glance (green: tip ready, blue: Auto-play running, yellow: reading or confirming, red: error). Tap the text for the full explanation.
- **While the opponent thinks:** Hint lists their sensible moves, each with your best answer, on a small board.
- **Learn and Review:** grades every move, names the opening, warns about threats and (optionally) marks pieces that can be won. After the game: a replay of every move with an evaluation graph, Copy PGN, Open in Lichess, and stats across games.
- **Practice:** your own mistakes become puzzles to solve again, spaced out over days (1, 3, 7, 14, 30, 60) the more often you solve them at the first try. The stats say which kind of slip comes back most (allowing a mate, leaving a piece to be taken, missing a capture…).
- **Past games:** the last 20 games are kept; open any of them from 📊 Review to replay it.
- **Opening trainer:** play a named opening's moves on the dock's board until you know them.
- **Elo goal:** Auto plays Oscar game after game, winning or losing on purpose, until your rating reaches a target.
- **Export and import:** settings, puzzles, stats and past games in one file that the app and the extension both read.
- **Settings (⚙):** step-by-step hints, engine strength, how many opponent options, threats, loose pieces, an eval bar, colour-blind safe colours, Auto-play delay, history length and text size.
- **Private:** the board is read from pixels on your device; nothing is uploaded and no images are stored. See the [privacy policy](docs/privacy.md).

| Android: home | Android: in a game |
|---|---|
| <img src="docs/images/android-home.png" width="260" alt="Knightlingo setup screen with the progress bar and Connect button"> | <img src="docs/images/android-dock.png" width="260" alt="The Knightlingo dock above a Duolingo chess game while Auto-play runs"> |

## Downloads

Every [release](../../releases) has:

| File | For |
|---|---|
| `Knightlingo-<version>-arm64-v8a.apk` | Android 11 or newer, 64-bit ARM phones |
| `Knightlingo-Extension-<version>.zip` | Chrome, Edge, Brave or another Chromium browser (version 116+) |
| `Knightlingo-Firefox-<version>.zip` | Firefox 140+ (unsigned build; see [Firefox add-on](#firefox-add-on)) |
| `SHA256SUMS.txt` | Checksums to verify the downloads |

## Android app

### Install

1. Download `Knightlingo-<version>-arm64-v8a.apk` from the [latest release](../../releases/latest) on your phone.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**, then tap **Install**.
3. Open **Knightlingo**.

### Set up (once)

1. Tap **Prepare and connect**. Knightlingo walks you through each permission and skips any you have already granted:
   - **Display over other apps:** for the dock and the arrow.
   - **Accessibility → Installed apps → Knightlingo Auto-play → On:** only needed for Auto-play, which taps the board for you. To use tips only, tap **Connect Tip only** instead.
   - **Notifications (optional):** shows that the screen connection is running.
2. When Android asks what to share, choose **Single app → Duolingo**. Don't share the entire screen. Android 11–13 have no such choice and share the whole screen; Knightlingo then keeps its own dock and arrow out of what it reads.

### Use

1. Open a chess match in Duolingo. The dock appears at the top of the screen.
2. Tap **♞** to turn Tip on. On your turn an arrow shows the best move, and the dock shows it as text, e.g. `♞ b8 → c6`.
3. Tap the text to see **why** the move is good, in plain words. Turn on **Learn** to have each of your moves graded and explained.
4. Tap **a1** to show the board coordinates (a–h, 1–8), which Duolingo leaves out. Tap **⇄** next to your colour if it was detected wrong.
5. Tap **⚙** for the settings. Tap a block's title to fold it; ‹ › steps through earlier advice. **📊 Review** has the replay, the PGN tools, your stats and **🧩 Practise your mistakes**.
6. Tap **▶** to start Auto-play, or **■** to stop it and play by hand.
7. Drag the dock off the board if it is in the way. Long-press **♞** to disconnect.

Screen sharing has to be approved again each time you connect; the other permissions are remembered. **Check for updates** on the home screen opens the latest release in your browser; the app itself has no internet permission. **Export data** / **Import data** on the home screen save and read a backup file (import only while the coach is stopped).

**Elo goal** (⚙ → 🎯 Elo goal) needs the accessibility service: it reads your rating on Duolingo's chess home and taps Continue, Oscar and Play. Start it on the chess home. It depends on Duolingo's screens, so watch the first game or two.

## Chrome extension

### Install

1. Download `Knightlingo-Extension-<version>.zip` from the [latest release](../../releases/latest) and unzip it to a folder you'll keep.
2. Open `chrome://extensions` and turn on **Developer mode** (top right).
3. Click **Load unpacked** and select the unzipped folder (the one containing `manifest.json`).
4. Optional: pin Knightlingo from the puzzle-piece menu so its icon is always in the toolbar.

To update, unzip the new version over the same folder and click the reload **↻** on the extension's card.

### Use

1. Sign in at [duolingo.com](https://www.duolingo.com) and open a chess match (`duolingo.com/chess-matches`).
2. The dock appears at the top right of the page and works exactly like the Android one: **♞** for tips, **▶** for Auto-play, drag to move it, tap the text for details.
3. Click the toolbar icon, or long-press **♞**, to hide or show the dock.
4. ⚙ Settings also has **Check for updates** (off by default; asks GitHub once a day), the opening trainer, the Elo goal and **Export / Import data**.
5. Keyboard shortcuts (Alt+Shift+): **H** Hint · **A** Auto · **L** Learn · **R** Review · **C** coordinates · **G** settings · **← →** earlier advice.

The first suggestion takes a moment while the engine loads. When a pawn promotes during Auto-play, Knightlingo picks the piece Stockfish wants; if Duolingo's picker is not recognised, it promotes to a queen or asks you to pick.

## Firefox add-on

Install the signed add-on from Mozilla when it is listed there; Firefox only keeps signed add-ons
installed. To try the unsigned build, open `about:debugging#/runtime/this-firefox`, choose **Load
Temporary Add-on…** and pick the zip; it is removed when Firefox closes. It works like the Chrome
version. If the dock doesn't appear, allow Knightlingo on www.duolingo.com from the extensions
(puzzle-piece) menu.

## Fair play

Use Auto-play against Oscar or for practice. Using it in games against other people may break Duolingo's terms and isn't fair to your opponent.

## Build from source

**Android** (JDK 17 or newer; CI and releases build with JDK 21, Android SDK 36):

```bash
./gradlew testDebugUnitTest assembleDebug
```

Release: `scripts/release.ps1 -KeyStore <your.jks> -PasswordFile <password-file>` builds the signed APK, the Chrome and Firefox zips, the source zip for addons.mozilla.org and `SHA256SUMS.txt` into `artifacts/release-<version>/`. The app (`app/build.gradle.kts`) and the extension (`extension/static/manifest.json`, `extension/package.json`) must carry the same version.

**Extension** (Node 20+):

```bash
cd extension
npm install
npm test
npm run build   # unpacked extension in extension/dist
```

See [extension/README.md](extension/README.md) for how the extension maps onto the Android code. The opponent's options and the advice history are checked for JS/Java parity on shared fixtures: after a deliberate change, regenerate them with `node scripts/parity.mjs` (in `extension/`).

**CI:** `.github/workflows/ci.yml` runs both test suites on every push and pull request. `.github/workflows/release.yml` builds a draft release when a `v*` tag is pushed, signed with the `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD` and (optionally) `KEY_ALIAS` repository secrets you add. Store texts are in [docs/store-listing.md](docs/store-listing.md).

## Credits

- Based on the original Android assistant by [cozdx1](https://github.com/cozdx1/duolingo-chess-helper).
- [Stockfish](https://stockfishchess.org) (GPLv3): native build on Android, [stockfish.js](https://github.com/nmrugg/stockfish.js) in the extension. Licence and source notes in [third_party/stockfish](third_party/stockfish).
- [chesslib](https://github.com/bhlangonijr/chesslib) (Android) and [chess.js](https://github.com/jhlywa/chess.js) (extension) for move rules.

## License

Knightlingo is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License v3.0](LICENSE) or (at your option) any later version. Copyright © 2026
Swarnim Bandekar and contributors.

Duolingo is a trademark of Duolingo, Inc. Knightlingo is not affiliated with Duolingo.
