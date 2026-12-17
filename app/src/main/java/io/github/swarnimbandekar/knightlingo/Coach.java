package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Learning mode: works out which moves were played, grades them against Stockfish, and builds the
 * end-of-game review. Pure logic (chesslib only), kept in step with extension/src/coach.js.
 */
final class Coach {
    private Coach() {}

    /** Grades, best first. Thresholds are drops in winning chances on a -1..1 scale (as Lichess). */
    enum Kind {
        BEST("Best", "✓", "green"), GOOD("Good", "✓", "green"), INACCURACY("Inaccuracy", "?!", "yellow"),
        MISTAKE("Mistake", "?", "yellow"), BLUNDER("Blunder", "??", "red");
        /** {@code tone} names the dock colour (green, yellow, red); the UI maps it to a colour. */
        final String label, icon, tone;
        Kind(String label, String icon, String tone) { this.label = label; this.icon = icon; this.tone = tone; }
        boolean slip() { return this == INACCURACY || this == MISTAKE || this == BLUNDER; }
    }

    /** One move between two confirmed positions; {@code color} is 'w' or 'b'. */
    record Step(char color, String san, String uci, String before, String after) {}

    record Grade(Kind kind, double drop, double accuracy) {}

    /**
     * A graded move. {@code before}/{@code after} are scores from the mover's side; {@code fen} is
     * the position it was played in (for the diagram), {@code line} the engine's line from there.
     */
    record Entry(String moveLabel, String san, String uci, String fen, boolean opponent, boolean whiteBottom,
                 Kind kind, double drop, double accuracy, StockfishEngine.Score before, StockfishEngine.Score after,
                 String bestUci, String bestSan, String line, List<String> why, List<String> problems) {
        Entry(String moveLabel, String san, String uci, String fen, boolean opponent, boolean whiteBottom,
              Kind kind, double drop, double accuracy, StockfishEngine.Score before, StockfishEngine.Score after,
              String bestUci, String bestSan, String line) {
            this(moveLabel, san, uci, fen, opponent, whiteBottom, kind, drop, accuracy, before, after, bestUci, bestSan, line, List.of(), List.of());
        }
    }

    private static String key(String fen) {
        String[] parts = fen.split(" ");
        return parts[0] + " " + parts[1];
    }

    private static Board board(String fen) {
        Board board = new Board();
        board.loadFromFen(fen);
        return board;
    }

    /**
     * The one or two moves that lead from {@code before} to {@code after} (both confirmed positions),
     * each with the position before and after it. Null when no unique path of up to two moves fits.
     */
    static List<Step> findMoves(String before, String after) {
        String target = key(after);
        Board board = board(before);
        List<Step> singles = new ArrayList<>();
        for (Move move : board.legalMoves()) {
            Step step = step(board, move);
            if (key(step.after()).equals(target)) singles.add(step);
        }
        if (singles.size() == 1) return singles;
        if (singles.size() > 1) return null;
        List<Step> found = null;
        for (Move first : board.legalMoves()) {
            Step one = step(board, first);
            Board next = board(one.after());
            for (Move second : next.legalMoves()) {
                Step two = step(next, second);
                if (!key(two.after()).equals(target)) continue;
                if (found != null) return null;
                found = List.of(one, two);
            }
        }
        return found;
    }

    private static Step step(Board board, Move move) {
        String before = board.getFen();
        char color = board.getSideToMove() == Side.WHITE ? 'w' : 'b';
        String san = san(before, move);
        board.doMove(move);
        String after = board.getFen();
        board.undoMove();
        return new Step(color, san, uci(move), before, after);
    }

    static String uci(Move move) {
        String text = move.getFrom().value().toLowerCase() + move.getTo().value().toLowerCase();
        Piece promotion = move.getPromotion();
        if (promotion != null && promotion != Piece.NONE) text += Character.toLowerCase(promotion.getFenSymbol().charAt(0));
        return text;
    }

    private static String san(String fen, Move move) {
        MoveList list = new MoveList(fen);
        list.add(move);
        return list.toSanArray()[0];
    }

    /** The legal move a UCI string names in this position, or null. */
    static Move parse(Board board, String uci) {
        if (uci == null || uci.length() < 4) return null;
        try {
            Move move = new Move(uci, board.getSideToMove());
            return board.legalMoves().contains(move) ? move : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** The position after a legal UCI move, or null when the move cannot be played. */
    static String after(String fen, String uci) {
        Board board;
        try { board = board(fen); } catch (RuntimeException error) { return null; }
        Move move = parse(board, uci);
        if (move == null) return null;
        board.doMove(move);
        return board.getFen();
    }

    /** Winning chances in -1..1 for the side the score belongs to. */
    static double winChance(StockfishEngine.Score score) {
        if (score == null) return 0;
        if (score.isMate()) return Integer.signum(score.mate());
        return 2 / (1 + Math.exp(-0.00368208 * score.cp())) - 1;
    }

    static StockfishEngine.Score negate(StockfishEngine.Score score) {
        if (score == null) return null;
        return score.isMate() ? StockfishEngine.Score.mateIn(-score.mate()) : StockfishEngine.Score.centipawns(-score.cp());
    }

    /** A score as the player reads it: "+1.2", "-0.4", "#3" (mate for you) or "#-2" (mate against). */
    static String formatScore(StockfishEngine.Score score) {
        if (score == null) return "?";
        if (score.isMate()) return score.mate() == 0 ? "#" : "#" + score.mate();
        double pawns = score.cp() / 100.0;
        // Rounded like JavaScript's toFixed (half up on the exact binary value: -35 cp is "-0.3"),
        // so the app and the extension show the same numbers.
        String digits = new java.math.BigDecimal(Math.abs(pawns)).setScale(1, java.math.RoundingMode.HALF_UP).toPlainString();
        return (pawns > 0 ? "+" : pawns < 0 ? "-" : "") + digits;
    }

    /**
     * The value of a finished position for the player who just moved into it: "mate 0" for a
     * checkmate they delivered (only this method produces it), a draw otherwise.
     */
    static StockfishEngine.Score terminalScore(String fen) {
        return board(fen).isMated() ? StockfishEngine.Score.mateIn(0) : StockfishEngine.Score.centipawns(0);
    }

    /**
     * Grades one move. {@code before} is the engine score of the position the player moved from and
     * {@code after} the score of the position the move produced, both from the player's side.
     */
    static Grade grade(StockfishEngine.Score before, StockfishEngine.Score after, String played, String best) {
        boolean won = after != null && after.isMate() && after.mate() == 0;
        double chanceAfter = won ? 1 : winChance(after);
        double drop = Math.max(0, winChance(before) - chanceAfter);
        Kind kind = played.equals(best) || won || drop < .02 ? Kind.BEST
                : drop < .1 ? Kind.GOOD : drop < .2 ? Kind.INACCURACY : drop < .3 ? Kind.MISTAKE : Kind.BLUNDER;
        // Lichess-style move accuracy from the drop in win percentage.
        double percent = drop * 50;
        double accuracy = Math.max(0, Math.min(100, 103.1668 * Math.exp(-0.04354 * percent) - 3.1669));
        return new Grade(kind, drop, accuracy);
    }

    private static String pieceName(PieceType type) {
        return switch (type) {
            case PAWN -> "Pawn";
            case KNIGHT -> "Knight";
            case BISHOP -> "Bishop";
            case ROOK -> "Rook";
            case QUEEN -> "Queen";
            case KING -> "King";
            default -> "Piece";
        };
    }

    /** A move in words a beginner can follow: "Knight g1 → f3", "Bishop c4 takes pawn on f7". */
    static String moveWords(String fen, String uci) {
        Board board;
        try { board = board(fen); } catch (RuntimeException error) { return uci; }
        Move move = parse(board, uci);
        if (move == null) return uci;
        String from = uci.substring(0, 2), to = uci.substring(2, 4);
        Piece piece = board.getPiece(move.getFrom());
        PieceType type = piece.getPieceType();
        if (type == PieceType.KING && Math.abs(from.charAt(0) - to.charAt(0)) == 2)
            return (to.charAt(0) == 'g' ? "Castle kingside" : "Castle queenside") + " (King " + from + " → " + to + ")";
        Piece captured = board.getPiece(move.getTo());
        PieceType capturedType = captured != Piece.NONE ? captured.getPieceType()
                : type == PieceType.PAWN && from.charAt(0) != to.charAt(0) ? PieceType.PAWN : null; // en passant
        String text = capturedType != null
                ? pieceName(type) + " " + from + " takes " + pieceName(capturedType).toLowerCase() + " on " + to
                : pieceName(type) + " " + from + " → " + to;
        if (uci.length() == 5) {
            PieceType promoted = Piece.fromFenSymbol(String.valueOf(uci.charAt(4))).getPieceType();
            text += ", becomes a " + pieceName(promoted).toLowerCase();
        }
        return text;
    }

    /** The engine's best move in SAN for a position, or the UCI text if it cannot be played. */
    static String sanOf(String fen, String uci) {
        try {
            Board board = board(fen);
            Move move = parse(board, uci);
            return move == null ? uci : san(fen, move);
        } catch (RuntimeException error) {
            return uci;
        }
    }

    /** One move of the hint's line ahead: its number, whether it is the player's, and how it reads. */
    record LineMove(int n, String uci, String san, boolean mine, boolean capture) {}

    /**
     * Settings → Arrows ahead: the first {@code count} legal moves of {@code variation} from {@code fen},
     * numbered from 1; {@code mine} is true for the side to move in {@code fen}. Same as hintline.js.
     */
    static List<LineMove> lineAhead(String fen, String variation, int count) {
        List<LineMove> moves = new ArrayList<>();
        if (fen == null || variation == null || count < 1) return moves;
        Board board = board(fen);
        Side mover = board.getSideToMove();
        for (String uci : variation.trim().split("\\s+")) {
            if (uci.isEmpty() || moves.size() >= count) break;
            Move move = parse(board, uci);
            if (move == null) break;
            boolean capture = board.getPiece(move.getTo()) != com.github.bhlangonijr.chesslib.Piece.NONE
                    || board.getEnPassantTarget() == move.getTo() && board.getPiece(move.getFrom()).getPieceType() == com.github.bhlangonijr.chesslib.PieceType.PAWN;
            boolean mine = board.getSideToMove() == mover;
            String san = san(board.getFen(), move);
            board.doMove(move);
            moves.add(new LineMove(moves.size() + 1, uci, san, mine, capture));
            if (board.isMated() || board.isDraw() || board.isStaleMate()) break;
        }
        return moves;
    }

    /** The engine's principal variation as numbered SAN, at most {@code limit} plies. */
    static String lineOf(String fen, String variation, int limit) {
        Board board = board(fen);
        List<String> parts = new ArrayList<>();
        if (variation == null) return "";
        for (String uci : variation.trim().split("\\s+")) {
            if (uci.isEmpty() || parts.size() >= limit) break;
            Move move = parse(board, uci);
            if (move == null) break;
            boolean white = board.getSideToMove() == Side.WHITE;
            int number = Integer.parseInt(board.getFen().split(" ")[5]);
            String san = san(board.getFen(), move);
            board.doMove(move);
            parts.add(white ? number + ". " + san : parts.isEmpty() ? number + "… " + san : san);
        }
        return String.join(" ", parts);
    }

    /** The moves graded in one game, and their summary. */
    static final class Review {
        final List<Entry> moves = new ArrayList<>();

        void add(Entry entry) { moves.add(entry); }
        boolean isEmpty() { return moves.isEmpty(); }

        Summary summary() {
            Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
            for (Kind kind : Kind.values()) counts.put(kind, 0);
            double sum = 0;
            for (Entry move : moves) { counts.merge(move.kind(), 1, Integer::sum); sum += move.accuracy(); }
            Double accuracy = moves.isEmpty() ? null : sum / moves.size();
            List<Entry> worst = moves.stream().filter(m -> m.kind().slip())
                    .sorted(Comparator.comparingDouble(Entry::drop).reversed()).limit(5).collect(Collectors.collectingAndThen(Collectors.toList(), java.util.Collections::unmodifiableList));
            return new Summary(moves.size(), accuracy, counts, worst);
        }
    }

    /** {@code accuracy} is null when no move was graded. */
    record Summary(int total, Double accuracy, Map<Kind, Integer> counts, List<Entry> worst) {}
}
