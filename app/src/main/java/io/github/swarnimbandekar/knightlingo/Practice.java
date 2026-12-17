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

    /** The last games, newest first, as GameHistory keeps them. */
    List<org.json.JSONObject> games() {
        if (games == null) games = GameHistory.decode(store.getString("games", ""));
        return games;
    }
    private List<org.json.JSONObject> games;

    /**
     * Takes new mistakes as puzzles (and their kind of slip into the stats), a finished game into the
     * stats, and a game that ended into the list of past games. True when a game was counted.
     */
    boolean save(LearnSession session, String opening) {
        List<Puzzles.Puzzle> fresh = new ArrayList<>();
        List<Coach.Entry> mistakes = session.takeMistakes();
        for (Coach.Entry mistake : mistakes) fresh.add(Puzzles.from(mistake, System.currentTimeMillis()));
        if (!fresh.isEmpty()) {
            puzzles = Puzzles.add(puzzles(), fresh, Puzzles.LIMIT);
            for (Coach.Entry mistake : mistakes) if (Puzzles.from(mistake, 0) != null) stats().addTheme(Themes.of(mistake));
            store.edit().putString("puzzles", Puzzles.encode(puzzles)).putString("stats", stats().encode()).apply();
        }
        LearnSession.Finished ended = session.takeGameToArchive();
        if (ended != null) {
            org.json.JSONObject entry = GameHistory.archive(ended, opening, System.currentTimeMillis());
            if (entry != null) {
                games = GameHistory.add(games(), entry, GameHistory.LIMIT);
                store.edit().putString("games", GameHistory.encode(games)).apply();
            }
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
        order = new ArrayList<>(Puzzles.practiceOrder(puzzles(), System.currentTimeMillis()));
        index = 0;
        reset();
        return true;
    }

    private void reset() { tries = 0; selected = null; result = null; }

    /** Handles a puzzle button or a board tap ("square:e4"); false for any other action. */
    boolean handle(String id) {
        switch (id) {
            case "puzzle-show" -> { if (order != null && !"right".equals(result)) { result = "shown"; practised("failed"); } }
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
            practised(tries == 0 ? "clean" : "helped");
        } else {
            tries++;
            result = "wrong";
        }
    }

    /** Spaced repetition: stores how the puzzle went and when it comes back. */
    private void practised(String outcome) {
        Puzzles.Puzzle next = order.get(index).reviewed(outcome, System.currentTimeMillis());
        order.set(index, next);
        List<Puzzles.Puzzle> updated = new ArrayList<>();
        for (Puzzles.Puzzle p : puzzles()) updated.add(p.fen().equals(next.fen()) ? next : p);
        puzzles = updated;
        store.edit().putString("puzzles", Puzzles.encode(puzzles)).apply();
    }

    /** Replaces the stored data after an import (MainActivity), so this running copy sees it. */
    void reload() { puzzles = null; stats = null; games = null; order = null; }

    /** The puzzle card for the dock, or null when not practising. */
    CoachCards.Card card() {
        return order == null ? null : Puzzles.card(order.get(index), new Puzzles.State(index, order.size(), selected, tries, result));
    }
}
