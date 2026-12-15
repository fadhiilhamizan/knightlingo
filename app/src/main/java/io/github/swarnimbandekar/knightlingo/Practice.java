package io.github.swarnimbandekar.knightlingo;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/**
 * Puzzles from the player's mistakes and stats across games, kept in the "settings"
 * SharedPreferences, and the puzzle being practised in the dock (taken out of TipService).
 * Main thread only.
 */
final class Practice {
    private final SharedPreferences store;
    private List<Puzzles.Puzzle> puzzles;
    private Stats stats;
    /** The puzzles being practised, in order, or null; and where the player is in them. */
    private List<Puzzles.Puzzle> order;
    private int index, tries;
    private String selected, result;

    Practice(SharedPreferences store) { this.store = store; }

    List<Puzzles.Puzzle> puzzles() {
        if (puzzles == null) puzzles = Puzzles.decode(store.getString("puzzles", ""));
        return puzzles;
    }

    Stats stats() {
        if (stats == null) stats = Stats.decode(store.getString("stats", ""));
        return stats;
    }

    /** Takes new mistakes as puzzles, and a finished game into the stats. True when a game was counted. */
    boolean save(LearnSession session, String opening) {
        List<Puzzles.Puzzle> fresh = new ArrayList<>();
        for (Coach.Entry mistake : session.takeMistakes()) fresh.add(Puzzles.from(mistake, System.currentTimeMillis()));
        if (!fresh.isEmpty()) {
            puzzles = Puzzles.add(puzzles(), fresh, Puzzles.LIMIT);
            store.edit().putString("puzzles", Puzzles.encode(puzzles)).apply();
        }
        Coach.Summary game = session.takeGameToCount();
        if (game == null) return false;
        stats().addGame(game, opening);
        store.edit().putString("stats", stats.encode()).apply();
        return true;
    }

    boolean active() { return order != null; }

    /** Starts practising; false when there is nothing to practise. */
    boolean start() {
        if (puzzles().isEmpty()) return false;
        order = Puzzles.practiceOrder(puzzles());
        index = 0;
        reset();
        return true;
    }

    private void reset() { tries = 0; selected = null; result = null; }

    /** Handles a puzzle button or a board tap ("square:e4"); false for any other action. */
    boolean handle(String id) {
        switch (id) {
            case "puzzle-show" -> { if (order != null) result = "shown"; }
            case "puzzle-next" -> { if (order != null && index < order.size() - 1) { index++; reset(); } }
            case "puzzle-close" -> order = null;
            default -> {
                if (!id.startsWith("square:")) return false;
                onSquare(id.substring(7));
            }
        }
        return true;
    }

    /** A tap on the puzzle board: pick a piece of the side to move, then the square it goes to. */
    private void onSquare(String square) {
        if (order == null || "right".equals(result) || "shown".equals(result)) return;
        Puzzles.Puzzle puzzle = order.get(index);
        if (Puzzles.ownPiece(puzzle.fen(), square)) { selected = square; return; }
        if (selected == null) return;
        String uci = Puzzles.move(puzzle.fen(), selected, square);
        selected = null;
        if (uci == null) return;
        if (Puzzles.isAnswer(puzzle, uci)) {
            result = "right";
            List<Puzzles.Puzzle> updated = new ArrayList<>();
            for (Puzzles.Puzzle p : puzzles()) updated.add(p.fen().equals(puzzle.fen()) ? p.solvedOnce() : p);
            puzzles = updated;
            store.edit().putString("puzzles", Puzzles.encode(puzzles)).apply();
        } else {
            tries++;
            result = "wrong";
        }
    }

    /** The puzzle card for the dock, or null when not practising. */
    CoachCards.Card card() {
        return order == null ? null : Puzzles.card(order.get(index), new Puzzles.State(index, order.size(), selected, tries, result));
    }
}
