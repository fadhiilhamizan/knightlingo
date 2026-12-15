# Store listing texts

Ready-to-paste texts for the Chrome Web Store, Firefox Add-ons (AMO) and an Android store. Keep the
"not affiliated with Duolingo" line in every listing, and do not use Duolingo's logo or the Duo
owl in screenshots or icons.

**Privacy policy URL:** <https://github.com/fadhiilhamizan/knightlingo/blob/main/docs/privacy.md>

## Name and short description

- **Name:** Knightlingo – Chess Tips for Duolingo
- **Short description (132 characters max):**
  Best-move hints, move grades and a game review for Duolingo chess, powered by Stockfish on your own device.
- **Category:** Education (Chrome: Education · Firefox: Games & Entertainment)

## Full description

Knightlingo is a chess coach for Duolingo chess. It reads the board, asks Stockfish (a strong chess
engine running on your own device) and explains the game in plain words.

**On your turn:**
- ♞ **Hint:** an arrow shows the best move, with why it is good. Prefer to think first? Choose
  step-by-step hints in Settings: first which piece, then where it goes, then why.
- ⚠ **Threats:** what your opponent is threatening right now.
- Optional dots mark pieces that can be won where they stand.

**While your opponent thinks:**
- Their sensible moves, each with your best answer, shown on a small board.

**After each move:**
- 🎓 **Learn:** grades your move (Best, Good, Inaccuracy, Mistake, Blunder) and shows a better move
  when there was one.
- The opening you are playing, with its main idea.

**After the game:**
- 📊 **Review:** your accuracy, your biggest mistakes on a board, a replay of every move with an
  evaluation graph, Copy PGN and Open in Lichess.
- 🧩 **Practice:** your own mistakes become puzzles to solve again.
- Stats across games show whether you are improving.

**Also:**
- ▶ Auto-play for games against Duolingo's bot opponents.
- Board coordinates, a settings panel, text size and keyboard shortcuts (Alt+Shift+H, A, L, R…).

**Private:** everything runs on your device. No account, no tracking, nothing uploaded.

Knightlingo is an independent, open-source project (GPLv3). It is not affiliated with, endorsed by,
or connected to Duolingo. Please use Auto-play only against bots or for practice; using it against
other people isn't fair to them and may break Duolingo's terms.

## Permission justifications (Chrome Web Store form)

- **Host permission duolingo.com:** reads the chessboard on Duolingo's chess pages to show hints;
  the extension runs on no other site.
- **storage:** saves the user's settings, stats and practice puzzles locally.
- **offscreen:** runs the Stockfish chess engine (WebAssembly) in an offscreen document, since
  service workers cannot host it.
- **scripting:** re-injects the content script into Duolingo tabs that were already open when the
  extension was installed or updated.
- **downloads:** saves debug captures (a board picture and a report) to the user's Downloads
  folder, only when the user turns debug mode on and asks for one.
- **Remote code:** none. All code, including Stockfish, is bundled in the package.
- **Data use:** no user data is collected or transmitted.

## Firefox (AMO) notes

- **Data collection:** none (`data_collection_permissions: none` in the manifest).
- **Source code:** upload the source zip from `scripts/release.ps1`. Build steps for reviewers:
  `cd extension && npm ci && npm run build`, then the Firefox build is in `dist-firefox`.
- **Notes for reviewers:** Stockfish runs as WebAssembly in the background page. The board is read
  from the page's canvas and images; nothing is sent over the network.

## Screenshots to take (1280×800 for Chrome; at least one for AMO)

1. A game with the hint arrow and the dock showing the best move and why.
2. The opponent's options block with its board (Hint on, opponent's turn).
3. The game review with the replay board and evaluation graph.
4. A practice puzzle in the dock.
5. Settings in the dock.

Crop Duolingo's own branding out of screenshots where you can.
