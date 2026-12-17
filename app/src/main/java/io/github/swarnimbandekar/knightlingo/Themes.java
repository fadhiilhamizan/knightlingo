package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What kind of slip a mistake was, as extension/src/themes.js: allowing a mate, missing one,
 * leaving a piece to be taken, missing a capture, or a weaker plan. Counted across games in Stats.
 */
final class Themes {
    private Themes() {}

    /** Each theme's words by key, most serious first. */
    static final Map<String, String> LABELS = new LinkedHashMap<>();
    static {
        LABELS.put("allowed-mate", "Allowing a mate");
        LABELS.put("missed-mate", "Missing a mate");
        LABELS.put("hung-piece", "Leaving a piece to be taken");
        LABELS.put("missed-capture", "Missing a capture");
        LABELS.put("positional", "A weaker plan");
    }

    /** The theme of a graded mistake; its scores are from the mover's side. */
    static String of(Coach.Entry entry) {
        if (entry == null || entry.fen() == null || entry.uci() == null) return "positional";
        StockfishEngine.Score before = entry.before(), after = entry.after();
        if (after != null && after.isMate() && after.mate() < 0) return "allowed-mate";
        if (before != null && before.isMate() && before.mate() > 0 && !(after != null && after.isMate() && after.mate() > 0)) return "missed-mate";
        try {
            Board board = new Board();
            board.loadFromFen(entry.fen());
            Move played = find(board, entry.uci());
            if (played == null) return "positional";
            boolean playedCapture = board.getPiece(played.getTo()) != Piece.NONE;
            Move best = entry.bestUci() == null ? null : find(board, entry.bestUci());
            boolean bestCapture = best != null && board.getPiece(best.getTo()) != Piece.NONE;
            board.doMove(played);
            if (hangs(board)) return "hung-piece";
            if (bestCapture && !playedCapture) return "missed-capture";
        } catch (RuntimeException unreadable) {
            return "positional";
        }
        return "positional";
    }

    private static int value(Piece piece) {
        if (piece == null || piece == Piece.NONE) return 0;
        PieceType type = piece.getPieceType();
        return type == PieceType.PAWN ? 1 : type == PieceType.KNIGHT || type == PieceType.BISHOP ? 3
                : type == PieceType.ROOK ? 5 : type == PieceType.QUEEN ? 9 : 0;
    }

    /** Whether the side to move can take a piece worth 3 or more for free (no recapture, or a cheaper taker). */
    private static boolean hangs(Board board) {
        for (Move capture : board.legalMoves()) {
            Piece taken = board.getPiece(capture.getTo());
            if (value(taken) < 3) continue;
            if (value(board.getPiece(capture.getFrom())) < value(taken)) return true;
            board.doMove(capture);
            boolean recapture = false;
            for (Move reply : board.legalMoves()) if (reply.getTo() == capture.getTo()) { recapture = true; break; }
            board.undoMove();
            if (!recapture) return true;
        }
        return false;
    }

    private static Move find(Board board, String uci) { return Coach.parse(board, uci); }

    /** The theme that came back most often as {label, count}, or null. */
    record Top(String theme, String label, int count) {}

    static Top top(Map<String, Integer> themes) {
        Top best = null;
        for (Map.Entry<String, String> theme : LABELS.entrySet()) {
            int count = themes.getOrDefault(theme.getKey(), 0);
            if (count > 0 && (best == null || count > best.count())) best = new Top(theme.getKey(), theme.getValue(), count);
        }
        return best;
    }
}
