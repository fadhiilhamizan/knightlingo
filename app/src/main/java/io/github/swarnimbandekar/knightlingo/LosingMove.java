package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Auto-play's "Lose" goal: a move that gives the game away, to bring a rating down after games won
 * with help. Same as extension/src/losing.js.
 *
 * Each legal move is scored by what it hands the opponent: a mate in one for them scores most,
 * then the most valuable piece they can take straight after. A capture of ours counts against a
 * move (it wins material back), and a move that ends the game in our favour or in a draw is never
 * chosen while another exists. Ties go to the first move in move-generation order.
 */
final class LosingMove {
    private static final double MATE_FOR_THEM = 1000, DRAW = -500, WE_WIN = -10000;

    private LosingMove() {}

    static int value(Piece piece) {
        if (piece == null || piece == Piece.NONE) return 0;
        PieceType type = piece.getPieceType();
        if (type == PieceType.PAWN) return 1;
        if (type == PieceType.KNIGHT || type == PieceType.BISHOP) return 3;
        if (type == PieceType.ROOK) return 5;
        if (type == PieceType.QUEEN) return 9;
        return 0;
    }

    /** The worst move for the side to move in {@code fen}, as UCI; null when there is none. */
    static String choose(String fen) {
        Board board = new Board();
        board.loadFromFen(fen);
        Move best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Move move : board.legalMoves()) {
            Piece promotion = move.getPromotion();
            if (promotion != null && promotion != Piece.NONE && promotion.getPieceType() != PieceType.QUEEN) continue;
            double score = giveaway(board, move);
            if (score > bestScore) { best = move; bestScore = score; }
        }
        return best == null ? null : uci(best);
    }

    private static double giveaway(Board board, Move move) {
        Piece moved = board.getPiece(move.getFrom());
        int captured = value(board.getPiece(move.getTo()));
        board.doMove(move);
        try {
            if (board.isMated()) return WE_WIN;
            if (board.isDraw()) return DRAW;
            double score = -captured * 2;
            int gain = 0;
            for (Move reply : board.legalMoves()) {
                int taken = value(board.getPiece(reply.getTo()));
                board.doMove(reply);
                boolean mated = board.isMated();
                board.undoMove();
                if (mated) return MATE_FOR_THEM + score;
                gain = Math.max(gain, taken);
            }
            // With nothing left to give, walk the king towards the middle, where it is easiest to mate.
            double centre = 0;
            if (moved.getPieceType() == PieceType.KING) {
                Square to = move.getTo();
                int file = to.getFile().ordinal(), rank = to.getRank().ordinal();
                centre = -(Math.abs(file - 3.5) + Math.abs(rank - 3.5)) / 100;
            }
            return score + gain + centre;
        } finally {
            board.undoMove();
        }
    }

    private static String uci(Move move) {
        String text = move.getFrom().value().toLowerCase(java.util.Locale.ROOT) + move.getTo().value().toLowerCase(java.util.Locale.ROOT);
        Piece promotion = move.getPromotion();
        return promotion == null || promotion == Piece.NONE ? text : text + "q";
    }
}
