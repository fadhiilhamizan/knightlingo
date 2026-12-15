package io.github.swarnimbandekar.knightlingo;

/**
 * Step-by-step hints (Settings → Hint → Step by step): the player is first told only which piece
 * to move, then where it goes, then why, so they can try to find the move themselves. Same as
 * extension/src/hint.js.
 */
final class HintSteps {
    private HintSteps() {}

    /** The last step: the whole move with its reasons. */
    static final int LAST = 3;

    /** What a hint shows at a step before the last; {@code showArrow} false rings only the piece. */
    record Step(int step, String piece, String from, String title, String note, boolean showArrow) {}

    /** Null for the last step, or when the move cannot be played. */
    static Step at(String fen, String uci, int step) {
        String words = Coach.moveWords(fen, uci);
        if (words.equals(uci) || step >= LAST) return null;
        String piece = words.startsWith("Castle") ? "king" : words.split(" ")[0].toLowerCase(java.util.Locale.ROOT);
        String from = uci.substring(0, 2), to = uci.substring(2, 4);
        if (step <= 1) return new Step(1, piece, from, "Move your " + piece,
                "Stockfish’s move starts with your " + piece + " on " + from + " (marked on the board). Where should it go?", false);
        return new Step(2, piece, from, Character.toUpperCase(piece.charAt(0)) + piece.substring(1) + " " + from + " → " + to,
                "Can you see why this move is good?", true);
    }
}
