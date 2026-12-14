package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.ArrayList;
import java.util.List;

/**
 * Updates turn/castling/en-passant state only when a unique legal path matches the observed placement.
 * Kept in step with extension/src/tracker.js: both are tested on the same scenarios.
 */
final class GameTracker {
    private Board board;
    private boolean whiteBottom;
    private String pending;
    private int stableCount;
    private int desync;
    /** How the last frame was handled, for logs and debug captures. */
    String lastEvent = "none";
    private static final int RESYNC_AFTER = 4;
    /** A cold start reads a whole position off the board, so it waits for one more identical frame. */
    private static final int COLD_START_FRAMES = 3;
    /**
     * A new game is confirmed only after its first board has held still about two seconds: a PvP match
     * first draws the board White-side-down and only then turns it to the player's colour.
     */
    private static final int NEW_GAME_FRAMES = 5;
    /** How much lower, in rows on average, one army must sit before it counts as the bottom side. */
    private static final double MIN_SIDE_LEAD = 1;

    GameTracker() {}

    GameTracker(String savedFen, boolean savedWhiteBottom) {
        if (savedFen != null) {
            try {
                Board saved = new Board();
                saved.loadFromFen(savedFen);
                board = saved;
                whiteBottom = savedWhiteBottom;
            } catch (RuntimeException ignored) { board = null; }
        }
    }

    boolean accept(BoardVision.Observation observation) {
        if (observation == null) { pending = null; stableCount = 0; lastEvent = "no-observation"; return false; }
        String raw = observation.key();
        stableCount = raw.equals(pending) ? stableCount + 1 : 1;
        pending = raw;
        if (stableCount < 2) { lastEvent = "unstable"; return false; }
        if (board != null) {
            if (observation.matches(placement(board), whiteBottom)) { desync = 0; lastEvent = "same"; return true; }
            String matched = findSuccessor(board, observation, whiteBottom);
            if (matched != null) { board.loadFromFen(matched); desync = 0; lastEvent = "successor"; return true; }
        }
        // Starting or rebuilding a game needs every square; a partial read only follows legal moves.
        if (!observation.certain()) { lastEvent = "uncertain-no-start"; return false; }
        // A new game may begin with either the initial board or the opponent's first white move.
        if (stableCount < NEW_GAME_FRAMES && isOpening(observation)) { lastEvent = "new-game-settling"; return false; }
        for (boolean direction : new boolean[]{true, false}) {
            String observed = observation.placement(direction);
            Board start = new Board();
            if (placement(start).equals(observed)) { board = start; whiteBottom = direction; lastEvent = "start"; return true; }
            for (Move move : start.legalMoves()) {
                start.doMove(move);
                if (placement(start).equals(observed)) { board = start; whiteBottom = direction; lastEvent = "start+1"; return true; }
                start.undoMove();
            }
        }
        // Connecting mid-game leaves no history: read the position off the board once it has held
        // still a little longer. Mid-game the tracker can also fall behind (several moves between
        // readable frames, a transient misread, or an ambiguous path); then rebuild from the stable
        // placement, keeping the side already established.
        boolean cold = board == null;
        if (cold ? stableCount >= COLD_START_FRAMES : ++desync >= RESYNC_AFTER) {
            Boolean side = cold ? orientation(observation) : Boolean.valueOf(whiteBottom);
            Board rebuilt = side == null ? null : rebuild(observation, side, !cold);
            if (rebuilt != null) {
                board = rebuilt; whiteBottom = side; desync = 0;
                lastEvent = cold ? "midgame" : "rebuild";
                return true;
            }
            if (cold) { lastEvent = side == null ? "midgame-side-unclear" : "midgame-turn-unclear"; return false; }
        }
        lastEvent = board != null ? "desync-" + desync : "no-history";
        return false;
    }

    /** True when the board shows the initial position, or it after one white move, either way up. */
    private static boolean isOpening(BoardVision.Observation observation) {
        for (boolean direction : new boolean[]{true, false}) {
            String observed = observation.placement(direction);
            Board start = new Board();
            if (placement(start).equals(observed)) return true;
            for (Move move : start.legalMoves()) {
                start.doMove(move);
                boolean hit = placement(start).equals(observed);
                start.undoMove();
                if (hit) return true;
            }
        }
        return false;
    }

    /**
     * Which side sits at the bottom, from where each army stands: pieces (and above all pawns and the
     * king) stay mostly on their own half. Returns null when the board is too mixed to tell.
     */
    private static Boolean orientation(BoardVision.Observation observation) {
        double white = 0, whiteWeight = 0, black = 0, blackWeight = 0;
        char[] cells = observation.cells();
        for (int index = 0; index < 64; index++) {
            char piece = cells[index];
            if (piece == '.' || (observation.uncertain() >> index & 1) != 0) continue;
            char kind = Character.toLowerCase(piece);
            int row = index / 8, weight = kind == 'p' || kind == 'k' ? 2 : 1;
            if (Character.isUpperCase(piece)) { white += row * weight; whiteWeight += weight; }
            else { black += row * weight; blackWeight += weight; }
        }
        if (whiteWeight == 0 || blackWeight == 0) return null;
        double lead = white / whiteWeight - black / blackWeight; // > 0: White sits lower on screen
        return lead >= MIN_SIDE_LEAD ? Boolean.TRUE : lead <= -MIN_SIDE_LEAD ? Boolean.FALSE : null;
    }

    /**
     * Places the observed pieces on a fresh board. The side to move comes from the last-move tint: the
     * piece standing on it just moved. Without a tint, a cold start accepts only a position legal for
     * one side; a resync of a known game falls back to the player's turn, as a wrong guess there only
     * costs an ignored tap until the opponent's next move is followed.
     */
    private static Board rebuild(BoardVision.Observation observation, boolean whiteBottom, boolean preferMine) {
        String observed = observation.placement(whiteBottom);
        // Castling stays possible while king and rook stand on their home squares, whatever is between.
        String[] ranks = observed.split("/");
        for (int i = 0; i < ranks.length; i++) {
            StringBuilder expanded = new StringBuilder();
            for (char c : ranks[i].toCharArray()) {
                if (Character.isDigit(c)) expanded.append(".".repeat(c - '0')); else expanded.append(c);
            }
            ranks[i] = expanded.toString();
        }
        StringBuilder rights = new StringBuilder();
        if (ranks[7].charAt(4) == 'K' && ranks[7].charAt(7) == 'R') rights.append('K');
        if (ranks[7].charAt(4) == 'K' && ranks[7].charAt(0) == 'R') rights.append('Q');
        if (ranks[0].charAt(4) == 'k' && ranks[0].charAt(7) == 'r') rights.append('k');
        if (ranks[0].charAt(4) == 'k' && ranks[0].charAt(0) == 'r') rights.append('q');
        if (rights.length() == 0) rights.append('-');
        int highlight = observation.highlight();
        char moved = highlight >= 0 ? observation.cells()[highlight] : '.';
        String mine = whiteBottom ? "w" : "b";
        String[] sides = moved != '.' ? new String[]{Character.isUpperCase(moved) ? "b" : "w"}
                : new String[]{mine, mine.equals("w") ? "b" : "w"};
        List<Board> legal = new ArrayList<>();
        for (String side : sides) {
            try {
                Board candidate = new Board();
                candidate.loadFromFen(observed + " " + side + " " + rights + " " + passant(observation, whiteBottom, moved) + " 0 1");
                // The side that just moved can never be left in check.
                candidate.setSideToMove(candidate.getSideToMove().flip());
                boolean illegal = candidate.isKingAttacked();
                candidate.setSideToMove(candidate.getSideToMove().flip());
                if (!illegal && !candidate.legalMoves().isEmpty()) legal.add(candidate);
            } catch (RuntimeException ignored) { /* not a legal position with this side to move */ }
        }
        if (legal.size() == 1 || (!legal.isEmpty() && preferMine && moved == '.')) return legal.get(0);
        return null;
    }

    /** The en passant square when the tinted piece is a pawn that may just have advanced two squares. */
    private static String passant(BoardVision.Observation observation, boolean whiteBottom, char moved) {
        if (moved != 'P' && moved != 'p') return "-";
        int row = observation.highlight() / 8, col = observation.highlight() % 8;
        char file = "abcdefgh".charAt(whiteBottom ? col : 7 - col);
        int rank = whiteBottom ? 8 - row : row + 1;
        char[] cells = observation.cells();
        java.util.function.IntUnaryOperator at = r -> cells[whiteBottom ? (8 - r) * 8 + col : (r - 1) * 8 + 7 - col];
        if (moved == 'P' && rank == 4 && at.applyAsInt(3) == '.' && at.applyAsInt(2) == '.') return file + "3";
        if (moved == 'p' && rank == 5 && at.applyAsInt(6) == '.' && at.applyAsInt(7) == '.') return file + "6";
        return "-";
    }

    private static String findSuccessor(Board current, BoardVision.Observation observed, boolean whiteBottom) {
        // A single move is preferred. With doubtful squares more than one may fit; then wait.
        String single = null;
        for (Move first : current.legalMoves()) {
            current.doMove(first);
            if (observed.matches(placement(current), whiteBottom)) {
                String fen = current.getFen();
                if (single != null && !single.equals(fen)) { current.undoMove(); return null; }
                single = fen;
            }
            current.undoMove();
        }
        if (single != null) return single;
        String match = null;
        for (Move first : current.legalMoves()) {
            current.doMove(first);
            for (Move second : current.legalMoves()) {
                current.doMove(second);
                if (observed.matches(placement(current), whiteBottom)) {
                    String fen = current.getFen();
                    if (match != null && !match.equals(fen)) {
                        current.undoMove(); current.undoMove(); return null;
                    }
                    match = fen;
                }
                current.undoMove();
            }
            current.undoMove();
        }
        return match;
    }

    String fen() { return board == null ? null : board.getFen(); }
    boolean terminal() { return board != null && board.legalMoves().isEmpty(); }
    boolean whiteBottom() { return whiteBottom; }
    boolean myTurn() { return board != null && board.getSideToMove() == (whiteBottom ? Side.WHITE : Side.BLACK); }
    String sideName() { return whiteBottom ? "White" : "Black"; }
    private static String placement(Board position) { return position.getFen().split(" ")[0]; }
}
