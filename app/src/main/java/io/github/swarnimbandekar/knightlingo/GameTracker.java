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
    /** Stable frames (several seconds) after which an untinted board is taken to wait for the player. */
    static final int WAITING_FRAMES = 12;
    /**
     * A new game is confirmed only after its first board has held still about two seconds: a PvP match
     * first draws the board White-side-down and only then turns it to the player's colour.
     */
    private static final int NEW_GAME_FRAMES = 5;
    /** How much lower, in rows on average, one army must sit before it counts as the bottom side. */
    private static final double MIN_SIDE_LEAD = 1;
    /**
     * Evidence against the side in use needed before it is turned round: a pawn seen stepping toward
     * the other edge counts 2 (pawns never move backwards), a piece the player picks up counts 1.
     */
    private static final int SIDE_FLIP_VOTES = 2;
    /** Why whiteBottom is trusted: "start", "evidence", "manual", "guess", or null before any game. */
    String sideSource;
    /** Evidence collected against whiteBottom since the last evidence for it. */
    private int against;
    /**
     * Every position of the game being followed, oldest first. Duolingo's game review steps back
     * and forth through them; a partly covered review board is matched against these.
     */
    private final List<String> history = new ArrayList<>();
    private static final int HISTORY_LIMIT = 600;
    /**
     * Whether the game being followed reached its end. Before that, an earlier position on the board
     * is Duolingo's ‹ › move history: the game stays where it is ({@link #movesBack()}). After it,
     * it is the game review, which goes back to that position.
     */
    private boolean ended;
    /** How many moves back the board shows while the move history is open, or 0. */
    private int movesBack;
    int movesBack() { return movesBack; }
    /** See {@link #accept}: the first positions count as the move history for this many stable frames. */
    private static final int BROWSE_START_FRAMES = 20;
    /** The last stable, fully read board, in screen order: pawn steps are measured against it. */
    private char[] lastStable;
    private int lastSelected = -1;

    GameTracker() {}

    GameTracker(String savedFen, boolean savedWhiteBottom) {
        if (savedFen != null) {
            try {
                Board saved = new Board();
                saved.loadFromFen(savedFen);
                board = saved;
                whiteBottom = savedWhiteBottom;
                sideSource = "guess";
            } catch (RuntimeException ignored) { board = null; }
        }
    }

    boolean accept(BoardVision.Observation observation) {
        if (observation == null) { pending = null; stableCount = 0; lastEvent = "no-observation"; return false; }
        String raw = observation.key();
        stableCount = raw.equals(pending) ? stableCount + 1 : 1;
        pending = raw;
        if (stableCount < 2) { lastEvent = "unstable"; return false; }
        String earlier = board == null ? null : earlierPosition(observation);
        if (board != null && terminal()) ended = true;
        // The game's first two positions are left out of earlierPosition, since a new game starts
        // there too; for a few seconds they are still taken as the move history.
        if (earlier == null && board != null && !ended && stableCount < BROWSE_START_FRAMES) {
            for (int i = Math.min(1, history.size() - 2); i >= 0; i--) {
                if (observation.matches(history.get(i).split(" ")[0], whiteBottom)) { earlier = history.get(i); break; }
            }
        }
        if (earlier != null && !ended && !observation.matches(placement(board), whiteBottom) && findSuccessor(board, observation, whiteBottom) == null) {
            // Duolingo's ‹ › mid-game: an earlier position is only looked at, not played.
            movesBack = Math.max(1, history.size() - 1 - history.lastIndexOf(earlier));
            desync = 0;
            lastEvent = "history-view";
            return false;
        }
        movesBack = 0;
        if (stableCount == 2 && board != null && observation.certain() && earlier == null
                && pieceCount(observation.cells()) > pieceCount(placement(board).toCharArray())) {
            // More pieces than the game being followed has left: a new game (a level may start from any
            // position, and with either colour), so nothing from the old one carries over.
            board = null; sideSource = null; against = 0;
            history.clear();
            ended = false;
        }
        if (weigh(observation, stableCount == 2)) { remember(); return true; }
        if (board != null) {
            if (observation.matches(placement(board), whiteBottom)) { desync = 0; lastEvent = "same"; return true; }
            String matched = findSuccessor(board, observation, whiteBottom);
            if (matched != null && heldOn(board, matched, observation, whiteBottom)) {
                // The moved piece is still drawn enlarged where it would land: it is held there, not
                // yet played (a tap that did not take). Keep the position as it was.
                desync = 0; lastEvent = "held"; return true;
            }
            if (matched != null) { board.loadFromFen(matched); desync = 0; lastEvent = "successor"; remember(); return true; }
            if (earlier != null) {
                // A position from earlier in this game (the game review): go back to it as it was.
                board.loadFromFen(earlier); desync = 0; lastEvent = "history";
                return true;
            }
        }
        // Starting or rebuilding a game needs every square; a partial read only follows legal moves.
        // Connecting mid-game (a puzzle, a fresh connection) has no moves to follow: once the board
        // has held still, doubtful squares are filled in from vision's two best guesses and the kings.
        if (!observation.certain()) {
            BoardVision.Observation resolved = board == null && stableCount >= COLD_START_FRAMES ? resolveUncertain(observation) : null;
            if (resolved == null) { lastEvent = "uncertain-no-start"; return false; }
            observation = resolved;
        }
        // A new game may begin with either the initial board or the opponent's first white move.
        if (stableCount < NEW_GAME_FRAMES && isOpening(observation)) { lastEvent = "new-game-settling"; return false; }
        for (boolean direction : new boolean[]{true, false}) {
            String observed = observation.placement(direction);
            Board start = new Board();
            boolean againstPlayer = "manual".equals(sideSource) && direction != whiteBottom;
            if (placement(start).equals(observed)) { startFrom(start, direction); lastEvent = "start"; return true; }
            for (Move move : againstPlayer ? List.<Move>of() : start.legalMoves()) {
                start.doMove(move);
                if (placement(start).equals(observed)) { startFrom(start, direction); lastEvent = "start+1"; return true; }
                start.undoMove();
            }
        }
        // Connecting mid-game leaves no history: read the position off the board once it has held
        // still a little longer. Mid-game the tracker can also fall behind (several moves between
        // readable frames, a transient misread, or an ambiguous path); then rebuild from the stable
        // placement, keeping the side already established.
        boolean cold = board == null;
        if (cold ? stableCount >= COLD_START_FRAMES : ++desync >= RESYNC_AFTER) {
            Boolean side = !cold || sideSource != null ? Boolean.valueOf(whiteBottom) : orientation(observation);
            Board rebuilt = side == null ? null : rebuild(observation, side, !cold);
            // A puzzle opens with no tinted move, and the board then waits for the player: a position
            // that holds still that long without one is the player's (bottom side's) turn.
            if (rebuilt == null && cold && side != null && stableCount >= WAITING_FRAMES
                    && observation.highlight() < 0) {
                rebuilt = rebuild(observation, side, true);
            }
            if (rebuilt != null) {
                if (cold) ended = false;
                if (cold && sideSource == null) { sideSource = "guess"; against = 0; }
                board = rebuilt; whiteBottom = side; desync = 0;
                lastEvent = cold ? "midgame" : "rebuild";
                if (cold) history.clear();
                remember();
                return true;
            }
            if (cold) { lastEvent = side == null ? "midgame-side-unclear" : "midgame-turn-unclear"; return false; }
        }
        lastEvent = board != null ? "desync-" + desync : "no-history";
        return false;
    }

    private void startFrom(Board start, boolean direction) {
        board = start; whiteBottom = direction; sideSource = "start"; against = 0;
        history.clear();
        ended = false;
        remember();
    }

    private void remember() {
        if (board == null) return;
        String fen = board.getFen();
        if (!history.isEmpty() && history.get(history.size() - 1).equals(fen)) return;
        history.add(fen);
        if (history.size() > HISTORY_LIMIT) history.remove(0);
    }

    /**
     * The newest earlier position of this game that the board shows, other than the current one or
     * the opening ones;
     * null when none fits or, with unconfirmed squares, when two different positions would.
     */
    private String earlierPosition(BoardVision.Observation observation) {
        String current = placement(board), found = null;
        // The game's first position and move 1 are left out: a new game (or the same level again)
        // starts there, and must still be seen as one.
        for (int i = history.size() - 1; i >= 1; i--) {
            String fen = history.get(i), placed = fen.split(" ")[0];
            if (fen.endsWith(" 1")) continue;
            if (placed.equals(current) || !observation.matches(placed, whiteBottom)) continue;
            if (found == null) { found = fen; if (observation.certain()) break; }
            else if (!found.split(" ")[0].equals(placed)) return null;
        }
        return found;
    }

    /**
     * The player says which colour is theirs. The position is rebuilt from the board now on screen
     * with that side at the bottom, and evidence can no longer turn it round until a new game.
     */
    boolean setSide(boolean side, BoardVision.Observation observation) {
        whiteBottom = side;
        sideSource = "manual";
        against = 0;
        desync = 0;
        board = observation != null && observation.certain() ? rebuild(observation, side, true) : null;
        lastEvent = "manual";
        return board != null;
    }

    /**
     * Checks a stable frame for signs of which side is at the bottom: a pawn that stepped (pawns
     * only go forward) or a piece the player picked up. Enough evidence against the side in use turns
     * it round and rebuilds the position. True when that just happened.
     */
    private boolean weigh(BoardVision.Observation observation, boolean fresh) {
        List<boolean[]> votes = new ArrayList<>(); // {whiteBottom, strong}
        if (fresh && observation.certain()) {
            Boolean pawn = pawnStep(lastStable, observation.cells());
            if (pawn != null) votes.add(new boolean[]{pawn, true});
            lastStable = observation.cells().clone();
        }
        int selected = observation.selectedCell();
        if (selected >= 0 && selected != lastSelected && (observation.uncertain() >> selected & 1) == 0) {
            char piece = observation.cells()[selected];
            if (piece != '.') votes.add(new boolean[]{Character.isUpperCase(piece), false});
        }
        lastSelected = selected;
        if ("manual".equals(sideSource)) return false;
        if (sideSource == null) {
            // No game yet: the first clear sign settles the side for the cold start.
            boolean[] strongest = null;
            for (boolean[] vote : votes) if (strongest == null || (vote[1] && !strongest[1])) strongest = vote;
            if (strongest != null) { whiteBottom = strongest[0]; sideSource = "evidence"; }
            return false;
        }
        for (boolean[] vote : votes) {
            if (vote[0] == whiteBottom) { against = 0; continue; }
            against += vote[1] ? 2 : 1;
        }
        if (against < SIDE_FLIP_VOTES) return false;
        whiteBottom = !whiteBottom;
        sideSource = "evidence";
        against = 0;
        desync = 0;
        board = observation.certain() ? rebuild(observation, whiteBottom, true) : null;
        lastEvent = "side-fixed";
        return board != null;
    }

    private static int pieceCount(char[] cells) {
        int count = 0;
        for (char c : cells) if (Character.isLetter(c)) count++;
        return count;
    }

    /**
     * Which side is at the bottom, judged from one pawn step between two screen boards: a pawn that
     * went up the screen belongs to the bottom side. Null when no single clear pawn step is seen.
     */
    static Boolean pawnStep(char[] before, char[] after) {
        if (before == null) return null;
        Boolean verdict = null;
        for (char pawn : new char[]{'P', 'p'}) {
            int left = -1, arrived = -1, lefts = 0, arrivals = 0;
            for (int i = 0; i < 64; i++) {
                if (before[i] == pawn && after[i] != pawn) { left = i; lefts++; }
                if (after[i] == pawn && before[i] != pawn) { arrived = i; arrivals++; }
            }
            if (lefts != 1 || arrivals != 1) continue;
            int rows = left / 8 - arrived / 8; // > 0: moved up the screen
            int cols = Math.abs(left % 8 - arrived % 8);
            if (cols > 1 || Math.abs(rows) < 1 || Math.abs(rows) > 2 || (cols == 1 && Math.abs(rows) != 1)) continue;
            boolean side = (rows > 0) == (pawn == 'P');
            if (verdict != null && verdict != side) return null;
            verdict = side;
        }
        return verdict;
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
     * Which side sits at the bottom, from where each army stands: pieces, and above all pawns, stay
     * mostly on their own half. Returns null when the board is too mixed to tell.
     */
    private static Boolean orientation(BoardVision.Observation observation) {
        double white = 0, whiteWeight = 0, black = 0, blackWeight = 0;
        char[] cells = observation.cells();
        for (int index = 0; index < 64; index++) {
            char piece = cells[index];
            if (piece == '.' || (observation.uncertain() >> index & 1) != 0) continue;
            char kind = Character.toLowerCase(piece);
            // Pawns only ever move forward, so they say the most; a king may walk anywhere in an endgame.
            int row = index / 8, weight = kind == 'p' ? 3 : 1;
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
    /**
     * The frame with its doubtful squares (at most three) filled in: each square takes vision's best
     * guess, its runner-up, a king that is missing from the board, or nothing. Only fillings with one
     * king a side and no pawn on an edge rank count; the one closest to vision's best guesses wins,
     * and a tie between different boards gives null. Same as resolveUncertain in tracker.js.
     */
    static BoardVision.Observation resolveUncertain(BoardVision.Observation observation) {
        int[] open = new int[Long.bitCount(observation.uncertain())];
        if (open.length == 0 || open.length > 3) return null;
        char[] cells = observation.cells().clone();
        for (int i = 0, k = 0; i < 64; i++) if ((observation.uncertain() >> i & 1) != 0) { open[k++] = i; cells[i] = '.'; }
        boolean missingWhite = true, missingBlack = true;
        for (char c : cells) { if (c == 'K') missingWhite = false; if (c == 'k') missingBlack = false; }
        List<List<int[]>> options = new ArrayList<>(); // {piece, rank}
        for (int cell : open) {
            java.util.LinkedHashMap<Character, Integer> cost = new java.util.LinkedHashMap<>();
            java.util.function.BiConsumer<Character, Integer> offer = (piece, rank) -> cost.merge(piece, rank, Math::min);
            offer.accept(observation.cells()[cell], 0);
            offer.accept(observation.second(cell), 1);
            if (missingWhite) offer.accept('K', 1);
            if (missingBlack) offer.accept('k', 1);
            offer.accept('.', 2);
            List<int[]> list = new ArrayList<>();
            cost.forEach((piece, rank) -> list.add(new int[]{piece, rank}));
            options.add(list);
        }
        Resolution best = new Resolution();
        fill(cells, open, options, 0, 0, best);
        return best.cells != null && !best.tie ? observation.resolvedWith(best.cells) : null;
    }

    private static final class Resolution { char[] cells; int cost = Integer.MAX_VALUE; boolean tie; }

    private static void fill(char[] cells, int[] open, List<List<int[]>> options, int k, int cost, Resolution best) {
        if (cost > best.cost) return;
        if (k == open.length) {
            int white = 0, black = 0;
            for (char c : cells) { if (c == 'K') white++; if (c == 'k') black++; }
            if (white != 1 || black != 1) return;
            for (int col = 0; col < 8; col++) {
                if (cells[col] == 'P' || cells[col] == 'p' || cells[56 + col] == 'P' || cells[56 + col] == 'p') return;
            }
            if (cost < best.cost) { best.cells = cells.clone(); best.cost = cost; best.tie = false; }
            else if (!java.util.Arrays.equals(best.cells, cells)) best.tie = true;
            return;
        }
        for (int[] option : options.get(k)) {
            cells[open[k]] = (char) option[0];
            fill(cells, open, options, k + 1, cost + option[1], best);
        }
        cells[open[k]] = '.';
    }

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
                // A finished game (checkmate or stalemate) has no moves left but is still a real position.
                if (!illegal && (!candidate.legalMoves().isEmpty() || candidate.isMated() || candidate.isStaleMate())) legal.add(candidate);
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

    /** Whether the observation's enlarged piece stands on a square the move to {@code matched} would fill. */
    private static boolean heldOn(Board current, String matched, BoardVision.Observation observation, boolean whiteBottom) {
        int selected = observation.selectedCell();
        if (selected < 0) return false;
        int index = whiteBottom ? selected : 63 - selected;
        char[] before = expand(placement(current)), after = expand(matched.split(" ")[0]);
        return after[index] != '.' && before[index] != after[index];
    }

    private static char[] expand(String placement) {
        StringBuilder cells = new StringBuilder();
        for (char c : placement.toCharArray()) {
            if (c == '/') continue;
            if (Character.isDigit(c)) cells.append(".".repeat(c - '0')); else cells.append(c);
        }
        return cells.toString().toCharArray();
    }
}
