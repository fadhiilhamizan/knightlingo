package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Puzzles from the player's own mistakes, as in extension/src/puzzles.js: each mistake or blunder
 * becomes a position to solve again, with Stockfish's move as the answer. Stored as text in
 * SharedPreferences, newest first, at most LIMIT. Played on the dock's board by tapping.
 */
final class Puzzles {
    private Puzzles() {}

    static final int LIMIT = 60;
    /** Spaced repetition, as puzzles.js: days until a puzzle solved at the first try comes back. */
    static final int[] INTERVAL_DAYS = {1, 3, 7, 14, 30, 60};
    private static final long DAY = 24L * 60 * 60 * 1000, SOON = 10L * 60 * 1000;

    /** {@code due}: when it is next practised (0: now); {@code streak}: first-try solves in a row. */
    record Puzzle(String fen, String best, String played, String san, String bestSan, boolean whiteBottom, String kind, long added, int solved,
                  long due, int streak) {
        Puzzle(String fen, String best, String played, String san, String bestSan, boolean whiteBottom, String kind, long added, int solved) {
            this(fen, best, played, san, bestSan, whiteBottom, kind, added, solved, added, 0);
        }
        Puzzle solvedOnce() { return new Puzzle(fen, best, played, san, bestSan, whiteBottom, kind, added, solved + 1, due, streak); }
        boolean isDue(long now) { return due <= now; }

        /** After one practice: "clean" (first try), "helped" (after a wrong try) or "failed" (answer shown). */
        Puzzle reviewed(String outcome, long now) {
            if ("clean".equals(outcome)) {
                int days = INTERVAL_DAYS[Math.min(streak, INTERVAL_DAYS.length - 1)];
                return new Puzzle(fen, best, played, san, bestSan, whiteBottom, kind, added, solved + 1, now + days * DAY, streak + 1);
            }
            if ("helped".equals(outcome)) return new Puzzle(fen, best, played, san, bestSan, whiteBottom, kind, added, solved + 1, now + DAY, 0);
            return new Puzzle(fen, best, played, san, bestSan, whiteBottom, kind, added, solved, now + SOON, 0);
        }
    }

    static int dueCount(List<Puzzle> list, long now) {
        int count = 0;
        for (Puzzle puzzle : list) if (puzzle.isDue(now)) count++;
        return count;
    }

    /** The Practise button's label: the puzzles due, or all of them when none is. */
    static String practiseLabel(List<Puzzle> list, long now) {
        int due = dueCount(list, now);
        return due > 0 ? "🧩 Practise your mistakes (" + due + " due)" : "🧩 Practise your mistakes (" + list.size() + ", none due)";
    }

    /** When a puzzle comes back, in words. */
    static String whenAgain(long due, long now) {
        long days = Math.round((due - now) / (double) DAY);
        return days <= 0 ? "in this practice again" : days == 1 ? "tomorrow" : "in " + days + " days";
    }

    /** A puzzle from a graded move, or null when it was not a mistake of the player's. */
    static Puzzle from(Coach.Entry entry, long when) {
        if (entry == null || entry.opponent() || entry.fen() == null || entry.bestUci() == null) return null;
        if (entry.kind() != Coach.Kind.MISTAKE && entry.kind() != Coach.Kind.BLUNDER) return null;
        return new Puzzle(entry.fen(), entry.bestUci(), entry.uci(), entry.san(), entry.bestSan(), entry.whiteBottom(),
                entry.kind().name().toLowerCase(java.util.Locale.ROOT), when, 0);
    }

    /** The list with new puzzles in front; a position already in it is not added twice. */
    static List<Puzzle> add(List<Puzzle> list, List<Puzzle> fresh, int limit) {
        List<Puzzle> all = new ArrayList<>();
        for (Puzzle puzzle : fresh) if (puzzle != null && all.stream().noneMatch(p -> p.fen().equals(puzzle.fen()))) all.add(puzzle);
        for (Puzzle puzzle : list) if (all.stream().noneMatch(p -> p.fen().equals(puzzle.fen()))) all.add(puzzle);
        return new ArrayList<>(all.subList(0, Math.min(limit, all.size())));
    }

    /** The order to practise in: the least solved first, newest first among equals. */
    static List<Puzzle> practiceOrder(List<Puzzle> list) { return practiceOrder(list, Long.MAX_VALUE); }

    /**
     * As puzzles.js: when some are due, only those, the longest waiting first (unsolved before
     * solved among equals); when none are, all of them, the soonest due first.
     */
    static List<Puzzle> practiceOrder(List<Puzzle> list, long now) {
        List<Puzzle> order = new ArrayList<>();
        for (Puzzle puzzle : list) if (puzzle.isDue(now)) order.add(puzzle);
        if (order.isEmpty()) order.addAll(list);
        // Stable: keeps newest first among equals.
        order.sort(Comparator.comparingLong((Puzzle p) -> now == Long.MAX_VALUE ? 0 : p.due()).thenComparingInt(Puzzle::solved));
        return order;
    }

    /** True when the answer is Stockfish's move (a pawn reaching the last rank may leave out the queen). */
    static boolean isAnswer(Puzzle puzzle, String uci) {
        return uci.equals(puzzle.best()) || (puzzle.best().length() == 5 && puzzle.best().charAt(4) == 'q' && uci.equals(puzzle.best().substring(0, 4)));
    }

    /** The legal move from one square to another in the puzzle, as UCI (promoting to a queen), or null. */
    static String move(String fen, String from, String to) {
        Board board = new Board();
        board.loadFromFen(fen);
        for (Move move : board.legalMoves()) {
            if (move.getFrom().value().equalsIgnoreCase(from) && move.getTo().value().equalsIgnoreCase(to)) {
                return from + to + (move.getPromotion() != null && move.getPromotion() != com.github.bhlangonijr.chesslib.Piece.NONE ? "q" : "");
            }
        }
        return null;
    }

    /** True when a piece of the side to move stands on the square. */
    static boolean ownPiece(String fen, String square) {
        Board board = new Board();
        board.loadFromFen(fen);
        com.github.bhlangonijr.chesslib.Piece piece = board.getPiece(com.github.bhlangonijr.chesslib.Square.valueOf(square.toUpperCase(java.util.Locale.ROOT)));
        return piece != com.github.bhlangonijr.chesslib.Piece.NONE && piece.getPieceSide() == board.getSideToMove();
    }

    /** Where a puzzle is: the selected square, tries, and the result (null, right, wrong, shown). */
    record State(int index, int total, String selected, int tries, String result) {}

    /** The dock card for a puzzle; the board answers taps while it is open. */
    static CoachCards.Card card(Puzzle puzzle, State state) {
        String side = puzzle.fen().split(" ")[1].equals("w") ? "White" : "Black";
        boolean done = "right".equals(state.result()) || "shown".equals(state.result());
        List<CoachCards.Arrow> arrows = new ArrayList<>();
        if (done) arrows.add(new CoachCards.Arrow(puzzle.best().substring(0, 2), puzzle.best().substring(2, 4), CoachCards.BETTER));
        if (done && puzzle.played() != null) arrows.add(new CoachCards.Arrow(puzzle.played().substring(0, 2), puzzle.played().substring(2, 4), CoachCards.PLAYED));
        String note = "right".equals(state.result()) ? "✅ Right: " + Coach.moveWords(puzzle.fen(), puzzle.best()) + "."
                + (puzzle.due() > System.currentTimeMillis() ? "\nComes back " + whenAgain(puzzle.due(), System.currentTimeMillis()) + "." : "")
                : "shown".equals(state.result()) ? "The answer: " + Coach.moveWords(puzzle.fen(), puzzle.best()) + ".\nIn the game you played " + puzzle.san() + " (red)."
                : "wrong".equals(state.result()) ? "Not that one" + (state.tries() > 1 ? " (" + state.tries() + " tries)" : "") + ". Try again, or show the answer."
                : state.selected() != null ? "Now tap where the piece on " + state.selected() + " goes."
                : side + " to move. You went wrong here in a game: find the best move. Tap a piece, then its square.";
        List<CoachCards.Action> actions = new ArrayList<>();
        if (!done) actions.add(new CoachCards.Action("puzzle-show", "Show the answer", false));
        if (state.index() < state.total() - 1) actions.add(new CoachCards.Action("puzzle-next", "Next puzzle", done));
        actions.add(new CoachCards.Action("puzzle-close", "Done", done && state.index() >= state.total() - 1));
        List<CoachCards.Legend> legend = done ? List.of(new CoachCards.Legend("Best move", CoachCards.BETTER), new CoachCards.Legend("Your game move", CoachCards.PLAYED)) : List.of();
        return new CoachCards.Card("Practise your mistakes · " + (state.index() + 1) + " of " + state.total(), null, null,
                "right".equals(state.result()) ? "Solved!" : "Find the best move for " + side, note,
                new CoachCards.Diagram(puzzle.fen(), puzzle.whiteBottom(), arrows, done ? null : state.selected(), !done),
                legend, List.of(), List.of(), actions);
    }

    // ---- Storage: one puzzle a line, fields split by tabs ---------------------------------------

    static String encode(List<Puzzle> list) {
        StringBuilder text = new StringBuilder();
        for (Puzzle p : list) {
            text.append(String.join("\t", p.fen(), p.best(), p.played() == null ? "" : p.played(), p.san(), p.bestSan(),
                    p.whiteBottom() ? "1" : "0", p.kind(), Long.toString(p.added()), Integer.toString(p.solved()),
                    Long.toString(p.due()), Integer.toString(p.streak()))).append('\n');
        }
        return text.toString();
    }

    static List<Puzzle> decode(String text) {
        List<Puzzle> list = new ArrayList<>();
        if (text == null) return list;
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            // Nine fields before spaced repetition; eleven with when it is due and the streak.
            if (f.length != 9 && f.length != 11) continue;
            try {
                long due = f.length == 11 ? Long.parseLong(f[9]) : 0;
                int streak = f.length == 11 ? Integer.parseInt(f[10]) : 0;
                list.add(new Puzzle(f[0], f[1], f[2].isEmpty() ? null : f[2], f[3], f[4], f[5].equals("1"), f[6], Long.parseLong(f[7]), Integer.parseInt(f[8]), due, streak));
            } catch (NumberFormatException ignored) { /* a damaged line is dropped */ }
        }
        return list;
    }
}
