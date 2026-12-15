package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;

/**
 * The first-run tour: a few cards in the dock that say what each button does. Shown once (and
 * again from Settings). Same pages as extension/src/tour.js, without its keyboard shortcuts.
 */
final class Tour {
    private Tour() {}

    record Page(String title, String note) {}

    static final List<Page> PAGES = List.of(
            new Page("Welcome to Knightlingo", "Knightlingo reads the Duolingo board and asks Stockfish, a strong chess engine, for advice. Everything runs on your own device."),
            new Page("♞ Hint", "On your turn an arrow shows the best move, with why it is good. While the opponent thinks, Hint lists their sensible moves and your best answer to each.\nPrefer to find the move yourself? Settings ⚙ → Hint → Step by step."),
            new Page("🎓 Learn and 📊 Review", "Learn grades each move as you play. Review shows the whole game: accuracy, mistakes, every move on a board and a graph of the evaluation. Your mistakes become puzzles to practise."),
            new Page("▶ Auto", "Auto-play makes the moves for you. Use it against Oscar or for practice only."),
            new Page("Around the dock", "a1 shows the board coordinates. ⇄ swaps your colour if it was read wrong. ‹ › steps back through earlier advice. ⚙ opens the settings. Tap a block’s title to fold it."));

    /** The dock card for one page of the tour. */
    static CoachCards.Card card(int step) {
        int at = Math.max(0, Math.min(PAGES.size() - 1, step));
        Page page = PAGES.get(at);
        boolean last = at == PAGES.size() - 1;
        List<CoachCards.Action> actions = new ArrayList<>();
        if (at > 0) actions.add(new CoachCards.Action("tour-back", "Back", false));
        actions.add(new CoachCards.Action(last ? "tour-done" : "tour-next", last ? "Start playing" : "Next", true));
        if (!last) actions.add(new CoachCards.Action("tour-done", "Skip", false));
        return new CoachCards.Card("Tour · " + (at + 1) + " of " + PAGES.size(), null, null, page.title(), page.note(), null,
                List.of(), List.of(), List.of(), actions);
    }
}
