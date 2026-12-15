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

    record Puzzle(String fen, String best, String played, String san, String bestSan, boolean whiteBottom, String kind, long added, int solved) {
        Puzzle solvedOnce() { return new Puzzle(fen, best, played, san, bestSan, whiteBottom, kind, added, solved + 1); }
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
    static List<Puzzle> practiceOrder(List<Puzzle> list) {
        List<Puzzle> order = new ArrayList<>(list);
        order.sort(Comparator.comparingInt(Puzzle::solved)); // stable: keeps newest first among equals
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
                    p.whiteBottom() ? "1" : "0", p.kind(), Long.toString(p.added()), Integer.toString(p.solved()))).append('\n');
        }
        return text.toString();
    }

    static List<Puzzle> decode(String text) {
        List<Puzzle> list = new ArrayList<>();
        if (text == null) return list;
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length != 9) continue;
            try {
                list.add(new Puzzle(f[0], f[1], f[2].isEmpty() ? null : f[2], f[3], f[4], f[5].equals("1"), f[6], Long.parseLong(f[7]), Integer.parseInt(f[8])));
            } catch (NumberFormatException ignored) { /* a damaged line is dropped */ }
        }
        return list;
    }
}
