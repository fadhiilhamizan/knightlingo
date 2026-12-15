package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Why a move is good (or what a move gets wrong), in plain words: mates and checks, winning
 * material, forks, pins, skewers, discovered attacks, threats made and parried, and the strategic
 * ideas (castling, development, centre, open files, the 7th rank, passed pawns, outposts, king
 * activity, connected rooks, pawn breaks, piece activity). Texts name pieces by square, so they
 * read right for either side. Kept in step with extension/src/reasons.js: same tests, same words.
 */
final class MoveReasons {
    private MoveReasons() {}

    /** At most this many reasons are shown; the most important come first. */
    static final int MAX_REASONS = 4;
    private static final String FILES = "abcdefgh";
    private static final int[][] DIAGONALS = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] STRAIGHTS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] KING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final String[] CENTRE = {"d4", "e4", "d5", "e5"};

    // ---- A plain board: index = file + 8 * (rank - 1), '.' for empty, FEN letters for pieces ----

    private static final class Pos {
        final char[] at = new char[64];
        final String fen;
        Pos(String fen) {
            this.fen = fen;
            java.util.Arrays.fill(at, '.');
            String[] ranks = fen.split(" ")[0].split("/");
            for (int i = 0; i < 8; i++) {
                int file = 0, rank = 8 - i;
                for (char c : ranks[i].toCharArray()) {
                    if (Character.isDigit(c)) file += c - '0';
                    else at[file++ + 8 * (rank - 1)] = c;
                }
            }
        }
        char get(int index) { return index < 0 ? '.' : at[index]; }
        int moveNumber() { String[] parts = fen.split(" "); return parts.length > 5 ? Integer.parseInt(parts[5]) : 1; }
        int find(char piece) { for (int i = 0; i < 64; i++) if (at[i] == piece) return i; return -1; }
    }

    private record Weighted(int weight, String text) {}

    private static int index(int file, int rank) { return file >= 0 && file < 8 && rank >= 1 && rank <= 8 ? file + 8 * (rank - 1) : -1; }
    private static int index(String square) { return index(FILES.indexOf(square.charAt(0)), square.charAt(1) - '0'); }
    private static String square(int index) { return "" + FILES.charAt(index % 8) + (index / 8 + 1); }
    private static int file(int index) { return index % 8; }
    private static int rank(int index) { return index / 8 + 1; }
    /** File-major order (a1, a2 … h8), as the extension walks the board. */
    private static int[] order() {
        int[] all = new int[64];
        int n = 0;
        for (int f = 0; f < 8; f++) for (int r = 1; r <= 8; r++) all[n++] = index(f, r);
        return all;
    }
    private static final int[] ALL = order();

    private static boolean isWhite(char piece) { return Character.isUpperCase(piece); }
    private static char type(char piece) { return Character.toLowerCase(piece); }
    private static int value(char piece) {
        return switch (type(piece)) { case 'p' -> 1; case 'n', 'b' -> 3; case 'r' -> 5; case 'q' -> 9; case 'k' -> 100; default -> 0; };
    }
    private static String name(char piece) {
        return switch (type(piece)) { case 'p' -> "pawn"; case 'n' -> "knight"; case 'b' -> "bishop"; case 'r' -> "rook"; case 'q' -> "queen"; default -> "king"; };
    }
    private static String the(char piece, int at) { return "the " + name(piece) + " on " + square(at); }
    private static int relRank(int at, boolean white) { return white ? rank(at) : 9 - rank(at); }
    private static String join(List<String> list) {
        if (list.size() <= 1) return String.join("", list);
        return String.join(", ", list.subList(0, list.size() - 1)) + " and " + list.get(list.size() - 1);
    }

    /** Squares of the pieces of one side that attack {@code target} (pins ignored, like chess.js). */
    private static List<Integer> attackers(Pos pos, int target, boolean white) {
        List<Integer> found = new ArrayList<>();
        int f = file(target), r = rank(target);
        int pawnRank = white ? r - 1 : r + 1;
        for (int df : new int[]{-1, 1}) {
            int at = index(f + df, pawnRank);
            if (at >= 0 && pos.at[at] == (white ? 'P' : 'p')) found.add(at);
        }
        for (int[] d : KNIGHT) { int at = index(f + d[0], r + d[1]); if (at >= 0 && pos.at[at] == (white ? 'N' : 'n')) found.add(at); }
        for (int[] d : KING) { int at = index(f + d[0], r + d[1]); if (at >= 0 && pos.at[at] == (white ? 'K' : 'k')) found.add(at); }
        for (int pass = 0; pass < 2; pass++) {
            int[][] lines = pass == 0 ? DIAGONALS : STRAIGHTS;
            char slider = pass == 0 ? 'b' : 'r';
            for (int[] d : lines) {
                for (int ff = f + d[0], rr = r + d[1]; index(ff, rr) >= 0; ff += d[0], rr += d[1]) {
                    char p = pos.at[index(ff, rr)];
                    if (p == '.') continue;
                    if (isWhite(p) == white && (type(p) == slider || type(p) == 'q')) found.add(index(ff, rr));
                    break;
                }
            }
        }
        return found;
    }

    /** True when the piece on {@code at} can be won: attacked and undefended, or attacked by something worth less. */
    private static boolean loose(Pos pos, int at) {
        char piece = pos.get(at);
        if (piece == '.' || type(piece) == 'k') return false;
        List<Integer> by = attackers(pos, at, !isWhite(piece));
        if (by.isEmpty()) return false;
        if (attackers(pos, at, isWhite(piece)).isEmpty()) return true;
        int least = Integer.MAX_VALUE;
        for (int a : by) least = Math.min(least, value(pos.at[a]));
        return least < value(piece);
    }

    /** Enemy pieces the piece on {@code from} attacks, in board order. */
    private static List<Integer> targetsOf(Pos pos, int from) {
        char piece = pos.get(from);
        List<Integer> out = new ArrayList<>();
        if (piece == '.') return out;
        for (int at : ALL) {
            char p = pos.at[at];
            if (p != '.' && isWhite(p) != isWhite(piece) && attackers(pos, at, isWhite(piece)).contains(from)) out.add(at);
        }
        return out;
    }

    private static int material(Pos pos, boolean white) {
        int sum = 0;
        for (char p : pos.at) if (p != '.' && isWhite(p) == white && type(p) != 'k') sum += value(p);
        return sum;
    }

    private static int pieceCount(Pos pos) {
        int count = 0;
        for (char p : pos.at) if (p != '.' && type(p) != 'k' && type(p) != 'p') count++;
        return count;
    }

    /** A pawn with no enemy pawn ahead of it on its own or a neighbouring file. */
    private static boolean passed(Pos pos, int at, boolean white) {
        int step = white ? 1 : -1;
        for (int df = -1; df <= 1; df++) {
            for (int r = rank(at) + step; r >= 1 && r <= 8; r += step) {
                int s = index(file(at) + df, r);
                if (s >= 0 && pos.at[s] == (white ? 'p' : 'P')) return false;
            }
        }
        return true;
    }

    // ---- Legal moves, through chesslib ------------------------------------------------------

    private static Board board(String fen) {
        try { Board board = new Board(); board.loadFromFen(fen); return board; } catch (RuntimeException error) { return null; }
    }

    private static Move parse(Board board, String uci) {
        if (board == null || uci == null || uci.length() < 4) return null;
        try {
            Move move = new Move(uci, board.getSideToMove());
            return board.legalMoves().contains(move) ? move : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static String san(String fen, Move move) {
        MoveList list = new MoveList(fen);
        list.add(move);
        return list.toSanArray()[0];
    }

    /** The same position with the other side to move: what a side threatens if it could move again. */
    private static Board passTurn(Board board) {
        if (board == null || board.isKingAttacked()) return null;
        String[] parts = board.getFen().split(" ");
        parts[1] = parts[1].equals("w") ? "b" : "w";
        parts[3] = "-";
        return board(String.join(" ", parts));
    }

    private static String uci(Move move) {
        String text = move.getFrom().value().toLowerCase() + move.getTo().value().toLowerCase();
        if (move.getPromotion() != null && move.getPromotion() != com.github.bhlangonijr.chesslib.Piece.NONE) {
            text += Character.toLowerCase(move.getPromotion().getFenSymbol().charAt(0));
        }
        return text;
    }

    /**
     * A move in everyday words instead of chess notation: "the rook on a1 takes the pawn on a6",
     * "the pawn on d7 goes to d8 and becomes a queen", "the king castles kingside".
     */
    static String describe(String fen, String uci) {
        Pos pos = new Pos(fen);
        int from = index(uci.substring(0, 2)), to = index(uci.substring(2, 4));
        char piece = pos.at[from];
        if (type(piece) == 'k' && Math.abs(file(from) - file(to)) == 2) return "the king castles " + (file(to) > file(from) ? "kingside" : "queenside");
        String text = "the " + name(piece) + " on " + square(from) + " ";
        if (type(piece) == 'p' && file(from) != file(to) && pos.at[to] == '.') {
            text += "takes the pawn on " + FILES.charAt(file(to)) + rank(from) + " (en passant), landing on " + square(to);
        } else text += pos.at[to] != '.' ? "takes the " + name(pos.at[to]) + " on " + square(to) : "goes to " + square(to);
        if (uci.length() == 5) text += " and becomes a " + name(uci.charAt(4));
        return text;
    }

    /** The first move of the side to move that mates at once, in everyday words, or null. */
    private static String mateInOne(Board board) {
        if (board == null) return null;
        String fen = board.getFen();
        for (Move move : board.legalMoves()) {
            board.doMove(move);
            boolean mate = board.isMated();
            board.undoMove();
            if (mate) return describe(fen, uci(move));
        }
        return null;
    }

    private static int mobility(Board board, boolean white) {
        Board view = (board.getSideToMove() == com.github.bhlangonijr.chesslib.Side.WHITE) == white ? board : passTurn(board);
        return view == null ? 0 : view.legalMoves().size();
    }

    // ---- Reasons -----------------------------------------------------------------------------

    /**
     * Reasons for playing {@code uci} in {@code fen}, most important first. {@code score} and
     * {@code variation} are Stockfish's view of {@code fen} when {@code uci} is its move (or null).
     */
    static List<String> reasonsFor(String fen, String uci, StockfishEngine.Score score, String variation) {
        Board board = board(fen);
        Move move = parse(board, uci);
        if (move == null) return List.of();
        Pos before = new Pos(fen);
        int from = index(uci.substring(0, 2)), to = index(uci.substring(2, 4));
        char piece = before.at[from];
        boolean me = isWhite(piece), them = !me;
        char promotion = uci.length() == 5 ? (me ? Character.toUpperCase(uci.charAt(4)) : uci.charAt(4)) : '.';
        char moverPiece = promotion != '.' ? promotion : piece;
        boolean passant = type(piece) == 'p' && file(from) != file(to) && before.at[to] == '.';
        char captured = passant ? (me ? 'p' : 'P') : before.at[to];
        boolean castle = type(piece) == 'k' && Math.abs(file(from) - file(to)) == 2;
        boolean checkBefore = board.isKingAttacked();
        board.doMove(move);
        Pos after = new Pos(board.getFen());
        List<Weighted> found = new ArrayList<>();
        java.util.function.BiConsumer<Integer, String> add = (weight, text) -> {
            for (Weighted w : found) if (w.text().equals(text)) return;
            found.add(new Weighted(weight, text));
        };

        // The game ends
        if (board.isMated()) return List.of("Checkmate: the opponent’s king has no escape.");
        if (board.isStaleMate()) return List.of("Stalemate: the opponent has no legal move, so the game is a draw. That is the best result left here.");
        if (board.isInsufficientMaterial()) add.accept(90, "Leaves too little material to mate: the game is drawn.");
        if (score != null && score.isMate() && score.mate() > 0) {
            add.accept(95, score.mate() == 1 ? "Forced mate next move." : "Starts a forced mate in " + score.mate() + ": every reply loses.");
        }

        // Answering the opponent
        if (checkBefore) {
            List<Integer> checkers = attackers(before, before.find(me ? 'K' : 'k'), them);
            if (captured != '.' && checkers.contains(to)) add.accept(88, "Gets out of check by taking the checking " + name(captured) + ".");
            else if (type(piece) == 'k') add.accept(88, "Gets the king out of check to a safe square.");
            else add.accept(88, "Gets out of check by blocking the line of attack.");
        }
        Board beforeBoard = board(fen);
        String threatBefore = checkBefore ? null : mateInOne(passTurn(beforeBoard));
        if (threatBefore != null && mateInOne(board) == null) add.accept(92, "Stops a checkmate threat (" + threatBefore + ", mate).");

        // Material
        if (passant) add.accept(70, "Takes the pawn en passant, the special capture right after a two-square pawn push.");
        else if (captured != '.') {
            int gain = value(captured), cost = value(piece);
            String victim = the(captured, to);
            boolean defended = !attackers(before, to, them).isEmpty();
            if (!defended) add.accept(85, "Wins " + victim + " for free: nothing defends it.");
            else if (gain > cost) add.accept(84, "Wins material: the " + name(piece) + " (" + cost + ") takes " + victim + " (" + gain + ").");
            else if (gain == cost) {
                int ahead = material(before, me) - material(before, them);
                String trade = type(piece) == type(captured) ? "Trades " + name(captured) + "s" : "Trades the " + name(piece) + " for " + victim;
                add.accept(ahead >= 2 ? 60 : 45, ahead >= 2 ? trade + ": trading pieces when you are ahead makes the win easier."
                        : trade + ", keeping the material even.");
            } else add.accept(50, "Gives the " + name(piece) + " for " + victim + ": Stockfish sees that it pays off later.");
            for (int sq : ALL) {
                char p = before.at[sq];
                if (p != '.' && isWhite(p) == them && sq != to && !loose(before, sq) && loose(after, sq)) {
                    add.accept(75, "It also removes a defender: " + the(after.at[sq], sq) + " is left unprotected.");
                    break;
                }
            }
        }
        if (promotion != '.') add.accept(87, "Promotes the pawn to a " + name(promotion) + ".");

        // Checks and tactics
        int theirKing = after.find(them ? 'K' : 'k');
        if (board.isKingAttacked()) {
            List<Integer> checkers = attackers(after, theirKing, me);
            if (checkers.size() > 1) add.accept(83, "Double check: two pieces give check at once, so only a king move helps.");
            else if (!checkers.isEmpty() && !checkers.contains(to)) add.accept(80, "Discovered check: moving away opens the line for " + the(after.at[checkers.get(0)], checkers.get(0)) + ".");
            else add.accept(55, "Gives check, so the opponent must answer it before anything else.");
        }

        List<Integer> targets = targetsOf(after, to);
        boolean moverSafe = !loose(after, to);
        java.util.function.IntPredicate worth = sq -> { char p = after.at[sq]; return type(p) == 'k' || loose(after, sq) || value(p) > value(moverPiece); };
        List<Integer> forked = new ArrayList<>();
        for (int sq : targets) if (worth.test(sq)) forked.add(sq);
        boolean kingForked = forked.stream().anyMatch(sq -> type(after.at[sq]) == 'k');
        if (forked.size() >= 2 && (moverSafe || kingForked)) {
            forked.sort(Comparator.comparingInt((Integer sq) -> value(after.at[sq])).reversed());
            List<String> names = new ArrayList<>();
            for (int sq : forked.subList(0, Math.min(3, forked.size()))) names.add(the(after.at[sq], sq));
            add.accept(86, "Fork: attacks " + join(names) + " at once, and they cannot all be saved.");
        }

        char slide = type(moverPiece);
        if (slide == 'b' || slide == 'r' || slide == 'q') {
            List<int[]> lines = new ArrayList<>();
            if (slide != 'r') lines.addAll(List.of(DIAGONALS));
            if (slide != 'b') lines.addAll(List.of(STRAIGHTS));
            for (int[] d : lines) {
                int first = -1, second = -1;
                for (int f = file(to) + d[0], r = rank(to) + d[1]; index(f, r) >= 0; f += d[0], r += d[1]) {
                    if (after.at[index(f, r)] == '.') continue;
                    if (first < 0) first = index(f, r); else { second = index(f, r); break; }
                }
                if (second < 0) continue;
                char a = after.at[first], b = after.at[second];
                if (isWhite(a) != them || isWhite(b) != them) continue;
                if (type(a) == 'k') add.accept(82, "Skewer: the king must step aside, and then " + the(b, second) + " behind it falls.");
                else if (type(b) == 'k') add.accept(type(a) == 'p' ? 40 : 78, "Pins " + the(a, first) + " to the king: it is not allowed to move.");
                else if (type(a) != 'p' && value(b) > value(a)) add.accept(70, "Pins " + the(a, first) + ": if it moves, " + the(b, second) + " behind it is lost.");
                else if (value(a) > value(b) && value(a) > value(moverPiece)) add.accept(72, "Skewer: " + the(a, first) + " must move away, exposing " + the(b, second) + " behind it.");
            }
        }

        for (int sq : ALL) {
            char p = after.at[sq];
            if (p == '.' || isWhite(p) != them || type(p) == 'k') continue;
            List<Integer> was = attackers(before, sq, me);
            Integer opened = null;
            for (int a : attackers(after, sq, me)) if (a != to && !was.contains(a)) { opened = a; break; }
            if (opened != null && (loose(after, sq) || value(p) >= 5)) {
                add.accept(74, "Discovered attack: the move uncovers " + the(after.at[opened], opened) + " against " + the(p, sq) + ".");
                break;
            }
        }

        if (forked.size() < 2) {
            List<Integer> threatened = new ArrayList<>();
            for (int sq : targets) if (type(after.at[sq]) != 'k' && worth.test(sq)) threatened.add(sq);
            threatened.sort(Comparator.comparingInt((Integer sq) -> value(after.at[sq])).reversed());
            if (!threatened.isEmpty() && moverSafe) {
                int sq = threatened.get(0);
                add.accept(65, loose(after, sq) ? "Attacks " + the(after.at[sq], sq) + ", which is not defended well enough."
                        : "Attacks " + the(after.at[sq], sq) + " with a less valuable piece, so it has to move.");
            }
        }

        String mateThreat = board.isKingAttacked() ? null : mateInOne(passTurn(board));
        if (mateThreat != null) add.accept(81, "Threatens checkmate next move (" + mateThreat + ", mate).");

        // Safety of your own pieces
        if (type(piece) != 'k' && loose(before, from) && moverSafe) add.accept(68, "Moves " + the(piece, from) + " out of danger.");
        for (int sq : ALL) {
            char p = before.at[sq];
            if (p != '.' && isWhite(p) == me && sq != from && loose(before, sq) && after.at[sq] != '.' && !loose(after, sq)) {
                add.accept(66, "Protects " + the(after.at[sq], sq) + ", which was under attack.");
                break;
            }
        }

        // Strategy
        if (castle) add.accept(62, "Castles: the king gets to safety and the rook comes into play.");
        boolean opening = before.moveNumber() <= 12;
        if (opening && (type(piece) == 'n' || type(piece) == 'b') && relRank(from, me) == 1) {
            add.accept(52, "Develops the " + name(piece) + ": bringing pieces off the back rank early gets them into the game.");
        }
        boolean toCentre = false;
        for (String c : CENTRE) if (index(c) == to) toCentre = true;
        if (type(piece) == 'p' && toCentre) add.accept(48, "Takes space in the centre, where pieces have the most room.");
        else if (type(piece) != 'k' && type(piece) != 'p') {
            int watched = 0;
            for (String c : CENTRE) if (attackers(after, index(c), me).contains(to)) watched++;
            if (watched >= 2 && opening) add.accept(40, "Puts the " + name(piece) + " where it controls the centre.");
        }
        if (type(piece) == 'r') {
            int mine = 0, theirs = 0;
            for (int r = 1; r <= 8; r++) {
                char p = after.at[index(file(to), r)];
                if (type(p) == 'p') { if (isWhite(p) == me) mine++; else theirs++; }
            }
            char letter = FILES.charAt(file(to));
            if (mine == 0 && theirs == 0 && file(to) != file(from)) add.accept(50, "Puts the rook on the open " + letter + "-file, with no pawns in its way.");
            else if (mine == 0 && file(to) != file(from)) add.accept(44, "Puts the rook on the half-open " + letter + "-file, pressing on the pawn there.");
            if (relRank(to, me) == 7 && relRank(from, me) != 7) add.accept(53, "Rook on the 7th rank: it attacks pawns and boxes in the enemy king.");
        }
        int backRank = me ? 1 : 8;
        char myRook = me ? 'R' : 'r';
        List<Integer> rooks = new ArrayList<>(), rooksBefore = new ArrayList<>();
        for (int f = 0; f < 8; f++) {
            if (after.at[index(f, backRank)] == myRook) rooks.add(f);
            if (before.at[index(f, backRank)] == myRook) rooksBefore.add(f);
        }
        if (rooks.size() == 2) {
            int a = rooks.get(0), b = rooks.get(1);
            java.util.function.Predicate<Pos> clear = pos -> { for (int f = a + 1; f < b; f++) if (pos.at[index(f, backRank)] != '.') return false; return true; };
            if (clear.test(after) && !(rooksBefore.size() == 2 && clear.test(before))) add.accept(42, "Connects the rooks, so they defend each other.");
        }
        if (type(piece) == 'p') {
            if (passed(after, to, me)) {
                int left = 8 - relRank(to, me);
                add.accept(relRank(to, me) >= 6 ? 76 : 54, "Pushes the passed pawn: nothing can stop it with a pawn, and it is " + left + " square" + (left == 1 ? "" : "s") + " from promoting.");
            }
            if (captured == '.') {
                for (int sq : targetsOf(after, to)) if (type(after.at[sq]) == 'p') { add.accept(46, "Challenges the pawn on " + square(sq) + ": a pawn break that opens lines."); break; }
            }
            int king = after.find(me ? 'K' : 'k');
            if (relRank(king, me) == 1 && "fgh".indexOf(FILES.charAt(file(to))) >= 0 && "gh".indexOf(FILES.charAt(file(king))) >= 0
                    && relRank(to, me) == 3 && found.isEmpty()) {
                add.accept(38, "Makes an escape square for the king (luft), so it cannot be mated on the back rank.");
            }
        }
        if (captured != '.' && type(piece) != 'p') {
            for (int sq : ALL) {
                if (after.at[sq] == (me ? 'P' : 'p') && passed(after, sq, me) && !passed(before, sq, me)) {
                    add.accept(58, "Creates a passed pawn on " + square(sq) + ".");
                    break;
                }
            }
        }
        if ((type(piece) == 'n' || type(piece) == 'b') && relRank(to, me) >= 4 && relRank(to, me) <= 6) {
            int step = me ? -1 : 1;
            boolean supported = false, chased = false;
            for (int df : new int[]{-1, 1}) {
                int s = index(file(to) + df, rank(to) + step);
                if (s >= 0 && after.at[s] == (me ? 'P' : 'p')) supported = true;
                for (int r = rank(to) - step; r >= 1 && r <= 8; r -= step) {
                    int t = index(file(to) + df, r);
                    if (t >= 0 && after.at[t] == (me ? 'p' : 'P')) chased = true;
                }
            }
            if (supported && !chased) add.accept(56, "Outpost: the " + name(piece) + " is protected by a pawn and no enemy pawn can chase it away.");
        }
        if (type(piece) == 'k' && pieceCount(before) <= 4 && !checkBefore) {
            java.util.function.IntToDoubleFunction distance = sq -> Math.max(Math.abs(file(sq) - 3.5), Math.abs(rank(sq) - 4.5));
            if (distance.applyAsDouble(to) < distance.applyAsDouble(from)) add.accept(50, "Activates the king: in the endgame the king is a strong fighting piece.");
        }
        if (found.isEmpty() || found.stream().allMatch(w -> w.weight() < 45)) {
            int gained = mobility(board, me) - mobility(beforeBoard, me);
            if (gained >= 5) add.accept(36, "Improves the " + name(moverPiece) + ": your pieces get " + gained + " more squares to use.");
        }

        // What it prepares, from Stockfish's line
        String[] line = variation == null ? new String[0] : variation.trim().split("\\s+");
        if (line.length >= 3 && line[0].equals(uci)) {
            Board replay = board(fen);
            Move first = parse(replay, line[0]);
            if (first != null) {
                replay.doMove(first);
                String replyFen = replay.getFen();
                Move reply = parse(replay, line[1]);
                if (reply != null) {
                    String replyWords = describe(replyFen, line[1]);
                    replay.doMove(reply);
                    String nextFen = replay.getFen();
                    Move next = parse(replay, line[2]);
                    if (next != null) {
                        Pos nextPos = new Pos(nextFen);
                        int nf = index(line[2].substring(0, 2)), nt = index(line[2].substring(2, 4));
                        boolean takes = nextPos.at[nt] != '.' || (type(nextPos.at[nf]) == 'p' && file(nf) != file(nt));
                        String nextSan = san(nextFen, next);
                        if (takes || nextSan.contains("+") || nextSan.contains("#") || line[2].length() == 5) {
                            String check = nextSan.contains("+") ? ", giving check" : "";
                            add.accept(takes ? 64 : found.isEmpty() ? 60 : 34, "Sets up the next move: after " + replyWords + ", " + describe(nextFen, line[2]) + check + ".");
                        }
                    }
                }
            }
        }

        if (found.isEmpty()) {
            if (score != null && !score.isMate()) add.accept(10, "A quiet improving move: nothing is forced, but it makes your position a little better than the alternatives.");
            else add.accept(10, "Stockfish’s top move in this position.");
        }
        found.sort(Comparator.comparingInt(Weighted::weight).reversed());
        List<String> out = new ArrayList<>();
        for (Weighted w : found.subList(0, Math.min(MAX_REASONS, found.size()))) out.add(w.text());
        return out;
    }

    static List<String> reasonsFor(String fen, String uci) { return reasonsFor(fen, uci, null, null); }

    /**
     * What a played move gets wrong: mates it allows, pieces it leaves loose, and what the
     * opponent's best reply ({@code reply}, Stockfish's first move after it; may be null) does.
     */
    static List<String> problemsWith(String fen, String uci, String reply) {
        Board board = board(fen);
        Move move = parse(board, uci);
        if (move == null) return List.of();
        Pos before = new Pos(fen);
        int from = index(uci.substring(0, 2)), to = index(uci.substring(2, 4));
        boolean me = isWhite(before.at[from]);
        board.doMove(move);
        Pos after = new Pos(board.getFen());
        List<String> problems = new ArrayList<>();
        String mate = mateInOne(board);
        if (mate != null) problems.add("Allows checkmate: " + mate + ", mate.");
        List<Integer> loosened = new ArrayList<>();
        for (int sq : ALL) {
            char p = after.at[sq];
            if (p != '.' && isWhite(p) == me && loose(after, sq) && !(sq != to && loose(before, sq))) loosened.add(sq);
        }
        loosened.sort(Comparator.comparingInt((Integer sq) -> value(after.at[sq])).reversed());
        if (!loosened.isEmpty()) {
            int sq = loosened.get(0);
            problems.add(sq == to ? "Puts " + the(after.at[sq], sq) + " where it can be taken." : "Leaves " + the(after.at[sq], sq) + " unprotected.");
        }
        for (int sq : ALL) {
            char p = before.at[sq];
            if (p != '.' && isWhite(p) == me && sq != from && loose(before, sq) && after.at[sq] != '.' && loose(after, sq)) {
                if (!loosened.contains(sq)) problems.add("Does not deal with the attack on " + the(after.at[sq], sq) + ".");
                break;
            }
        }
        if (reply != null && !reply.isEmpty() && mate == null) {
            String afterFen = board.getFen();
            Move answer = parse(board, reply);
            if (answer != null) {
                for (String why : reasonsFor(afterFen, reply)) {
                    if (why.startsWith("A quiet") || why.startsWith("Stockfish’s top")) continue;
                    problems.add("Their best answer: " + describe(afterFen, reply) + ". " + why);
                    break;
                }
            }
        }
        return problems.size() > 3 ? problems.subList(0, 3) : problems;
    }

    // ---- What the board shows the player (Settings → Threats, Loose pieces) --------------------

    /** A piece that can be won where it stands: its square, and its FEN letter. */
    record Loose(String square, char piece) {}

    /** Pieces of both sides that are attacked and not protected (or attacked by something worth less), file by file from a1. */
    static List<Loose> looseSquares(String fen) {
        Pos pos = new Pos(fen);
        List<Loose> found = new ArrayList<>();
        for (int at : ALL) if (loose(pos, at)) found.add(new Loose(square(at), pos.at[at]));
        return found;
    }

    /** What the side not to move threatens: kind "mate" or "material", the move, and a sentence. */
    record Threat(String kind, String uci, String text) {}

    /** Same as threatOf in reasons.js: a mate in one first, then the capture that wins the most. */
    static Threat threat(String fen) {
        Board board;
        try { board = board(fen); } catch (RuntimeException error) { return null; }
        Board passed = passTurn(board);
        if (passed == null) return null;
        Pos pos = new Pos(fen);
        boolean meWhite = board.getSideToMove() == com.github.bhlangonijr.chesslib.Side.WHITE;
        String passedFen = passed.getFen();
        List<Move> moves = new ArrayList<>(passed.legalMoves());
        moves.sort(java.util.Comparator.comparing(MoveReasons::uci));
        for (Move move : moves) {
            passed.doMove(move);
            boolean mate = passed.isMated();
            passed.undoMove();
            if (mate) return new Threat("mate", uci(move), "Threat of checkmate: " + describe(passedFen, uci(move)) + ".");
        }
        Move best = null;
        int bestGain = 0;
        boolean bestDefended = false;
        for (Move move : moves) {
            String uci = uci(move);
            int from = index(uci.substring(0, 2)), to = index(uci.substring(2, 4));
            char captured = pos.at[to];
            if (captured == '.') continue;
            boolean defended = !attackers(pos, to, meWhite).isEmpty();
            int gain = defended ? value(captured) - value(pos.at[from]) : value(captured);
            if (gain < 1) continue;
            if (best == null || gain > bestGain || (gain == bestGain && value(captured) > value(pos.at[index(uci(best).substring(2, 4))]))) {
                best = move; bestGain = gain; bestDefended = defended;
            }
        }
        if (best == null) return null;
        return new Threat("material", uci(best), "Threat: " + describe(passedFen, uci(best))
                + (bestDefended ? ", winning material" : ", which is unprotected") + ".");
    }
}
