package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.HashMap;
import java.util.Map;

/**
 * Opening names: the name and main idea of the opening on the board, from the shared list
 * assets/openings.tsv. Each line is replayed once to the position it reaches, so an opening
 * reached in another move order is still named. Same as extension/src/openings.js.
 */
final class Openings {
    /** The opening block is shown until this move number; after it the game has left the opening. */
    static final int UNTIL_MOVE = 15;

    record Opening(String name, String moves, String idea) {}

    private final Map<String, Opening> table = new HashMap<>();
    /** Every opening in the file's order, for the opening trainer. */
    private final java.util.List<Opening> all = new java.util.ArrayList<>();
    java.util.List<Opening> all() { return all; }
    /** Names of lines that could not be played (logged by the caller). */
    final java.util.List<String> skipped = new java.util.ArrayList<>();

    private static String key(String fen) {
        String[] parts = fen.split(" ");
        return parts[0] + " " + (parts.length > 1 ? parts[1] : "w");
    }

    Openings(String text) {
        for (String line : text.split("\\r?\\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length < 3) continue;
            try {
                MoveList moves = new MoveList();
                moves.loadFromSan(parts[1]);
                Board board = new Board();
                for (var move : moves) board.doMove(move);
                Opening opening = new Opening(parts[0], parts[1], parts[2]);
                table.put(key(board.getFen()), opening);
                all.add(opening);
            } catch (RuntimeException error) {
                skipped.add(parts[0]);
            }
        }
    }

    /** The opening of a position, or null. */
    Opening at(String fen) { return fen == null ? null : table.get(key(fen)); }

    int size() { return table.size(); }

    static int moveNumber(String fen) {
        String[] parts = fen == null ? new String[0] : fen.split(" ");
        try { return parts.length > 5 ? Integer.parseInt(parts[5]) : 1; } catch (NumberFormatException error) { return 1; }
    }

    /** The dock block for the opening. */
    static CoachCards.Card card(Opening opening) {
        return new CoachCards.Card("Opening", null, null, opening.name(), opening.idea(), null, java.util.List.of(), java.util.List.of());
    }
}
