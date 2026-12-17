# Knightlingo privacy policy

_Last updated: 17 December 2026. Applies to the Knightlingo Android app and the Knightlingo browser
extension for Chrome and Firefox._

Knightlingo is a chess helper for Duolingo chess. It is an independent project, not affiliated with
Duolingo.

## In short

Knightlingo collects no personal data, sends nothing to its developers or to anyone else, and has no
analytics, ads or accounts. Everything it does happens on your own device. The one exception is an
update check in the extension, which is off unless you switch it on (see below).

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
  - the positions of your own mistakes, kept for the 🧩 practice puzzles (at most 60), with when
    each one is due to be practised again;
  - your last 20 games (moves, engine scores and grades), so the review can replay them.
- A running Elo goal (Android: the target and the number of games played).

This stays in the app's storage on Android, or the browser's extension storage. It is deleted when
you uninstall Knightlingo, or when you clear the app's data or the extension's storage.

## What leaves your device, and only when you ask

- **Open in Lichess** (in the game review) opens lichess.org in your browser with the moves of that
  game in the link. Lichess's own privacy policy applies to that page. Nothing is sent unless you
  tap the button.
- **Copy PGN** puts the moves of the game on your clipboard.
- **Check for updates** (Android) opens the latest release page on GitHub in your browser. The app
  has no internet permission and never goes online itself.
- **Settings → Check for updates** (extension, off by default): when you switch it on, the
  extension asks GitHub at most once a day which version is the latest
  (`https://api.github.com/repos/fadhiilhamizan/knightlingo/releases/latest`). The request carries no
  cookies and nothing about you or your games; GitHub sees an ordinary request from your browser and
  its own privacy policy applies. Switch it off and no request is made.
- **Export data** saves your settings, puzzles, stats and past games to a file where you choose
  (Android: the file picker; extension: your Downloads folder). **Import data** reads such a file
  back. The file stays on your device unless you move it yourself.
- **Debug captures** save the board picture and a report to your own Downloads folder, for bug
  reports you choose to share. Extension: only after you switch debug mode on with a key
  combination. Android: Settings → Save a debug capture, into Downloads/knightlingo-captures.

## Permissions

**Android app:**
- *Display over other apps:* draws the dock and the hint arrow over Duolingo.
- *Screen sharing (media projection):* reads the board. It is asked for every time you connect,
  and Android shows that sharing is on.
- *Foreground service:* keeps the dock running while you play.
- *Notifications:* shows that Knightlingo is connected.
- *Accessibility service* (optional, for Auto-play and the Elo goal only): taps the moves Stockfish
  suggests. It works only in the Duolingo app, where it looks at Duolingo's own window to find the
  piece buttons when a pawn is promoted and, while an Elo goal runs, to read your chess rating and
  tap Continue, Oscar and Play. Nothing it sees is stored or sent; only the rating is kept, in memory.

**Extension:**
- *duolingo.com:* the only site the extension runs on.
- *Storage:* settings, stats and puzzles.
- *Offscreen* (Chrome only): runs Stockfish in the background.
- *Scripting:* restarts Knightlingo in Duolingo tabs that were open when it was installed or updated.
- *Downloads:* saves debug captures and data exports only when you ask for them.
- *api.github.com* (no permission needed; GitHub allows the request): the opt-in update check.

## Children

Knightlingo collects no data from anyone, children included.

## Contact

Questions or problems: open an issue at
<https://github.com/fadhiilhamizan/knightlingo/issues>.
