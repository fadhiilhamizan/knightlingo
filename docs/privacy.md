# Knightlingo privacy policy

_Last updated: 15 December 2026. Applies to the Knightlingo Android app and the Knightlingo browser
extension for Chrome and Firefox._

Knightlingo is a chess helper for Duolingo chess. It is an independent project, not affiliated with
Duolingo.

## In short

Knightlingo collects no personal data, sends nothing to its developers or to anyone else, and has no
analytics, ads or accounts. Everything it does happens on your own device.

## What Knightlingo reads

- **The chessboard on screen.** To find the position, Knightlingo reads the pixels of the Duolingo
  chessboard.
  - **Android app:** uses the screen sharing you approve each time you connect.
  - **Extension:** reads the board only on `https://www.duolingo.com`.

  The pictures are processed in memory and thrown away. They are never stored or sent anywhere.
- **Chess positions** are analysed by Stockfish, a chess engine that runs inside the app or the
  extension. No position is sent to an online engine.

## What Knightlingo stores, on your device only

- Your settings: buttons switched on, dock position, hint style, text size and so on.
- Your graded games:
  - stats across games (accuracy, number of mistakes, openings played);
  - the positions of your own mistakes, kept for the 🧩 practice puzzles (at most 60).

This stays in the app's storage on Android, or the browser's extension storage. It is deleted when
you uninstall Knightlingo, or when you clear the app's data or the extension's storage.

## What leaves your device, and only when you ask

- **Open in Lichess** (in the game review) opens lichess.org in your browser with the moves of that
  game in the link. Lichess's own privacy policy applies to that page. Nothing is sent unless you
  tap the button.
- **Copy PGN** puts the moves of the game on your clipboard.
- **Check for updates** (Android) opens the latest release page on GitHub in your browser. The app
  has no internet permission and never goes online itself.
- **Debug captures** (extension; only after you switch debug mode on with a key combination) save
  the board picture and a report to your own Downloads folder, for bug reports you choose to share.

## Permissions

**Android app:**
- *Display over other apps:* draws the dock and the hint arrow over Duolingo.
- *Screen sharing (media projection):* reads the board. It is asked for every time you connect,
  and Android shows that sharing is on.
- *Foreground service:* keeps the dock running while you play.
- *Notifications:* shows that Knightlingo is connected.
- *Accessibility service* (optional, for Auto-play only): taps the moves Stockfish suggests. It
  works only in the Duolingo app, where it looks at Duolingo's own window to find the piece buttons
  when a pawn is promoted. Nothing it sees is stored or sent.

**Extension:**
- *duolingo.com:* the only site the extension runs on.
- *Storage:* settings, stats and puzzles.
- *Offscreen* (Chrome only): runs Stockfish in the background.
- *Scripting:* restarts Knightlingo in Duolingo tabs that were open when it was installed or updated.
- *Downloads:* saves debug captures only when you ask for them.

## Children

Knightlingo collects no data from anyone, children included.

## Contact

Questions or problems: open an issue at
<https://github.com/fadhiilhamizan/knightlingo/issues>.
