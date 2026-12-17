package io.github.swarnimbandekar.knightlingo;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The game as played, for the review: every move seen on the board (also during Auto-play), the
 * engine's score of each position, the PGN and a Lichess analysis link. When a move is missed the
 * record starts over from the position on screen, so its moves always follow on from each other.
 * Same as extension/src/gamerecord.js and tested on the same game. Not thread-safe: LearnSession
 * guards it.
 */
final class GameRecord {
    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    String start;
    final List<Coach.Step> moves = new ArrayList<>();
    /** Engine scores by position (first four FEN fields), from White's side. */
    private final Map<String, StockfishEngine.Score> scores = new HashMap<>();

    static String key(String fen) {
        String[] parts = java.util.Arrays.copyOf(fen.split(" "), 4);
        // chesslib names the en passant square after every double step; chess.js (and the rules on
        // repetition) only when a pawn can take there.
        if (parts[3] != null && !parts[3].equals("-") && !passantPossible(parts[0], parts[1], parts[3])) parts[3] = "-";
        StringBuilder key = new StringBuilder();
        for (String part : parts) { if (part == null) break; if (key.length() > 0) key.append(' '); key.append(part); }
        return key.toString();
    }

    /** Whether a pawn of the side to move stands beside the en passant square's double-stepped pawn. */
    private static boolean passantPossible(String placement, String side, String square) {
        if (square.length() != 2) return true;
        String[] ranks = placement.split("/");
        boolean white = "w".equals(side);
        int file = square.charAt(0) - 'a', row = white ? 3 : 4; // rank 5 or 4, from the top
        if (ranks.length != 8 || file < 0 || file > 7) return true;
        StringBuilder expanded = new StringBuilder();
        for (char c : ranks[row].toCharArray()) {
            if (Character.isDigit(c)) expanded.append(".".repeat(c - '0')); else expanded.append(c);
        }
        char pawn = white ? 'P' : 'p';
        return (file > 0 && expanded.charAt(file - 1) == pawn) || (file < 7 && expanded.length() > file + 1 && expanded.charAt(file + 1) == pawn);
    }

    private String last() { return start == null ? null : moves.isEmpty() ? start : moves.get(moves.size() - 1).after(); }

    /**
     * True when {@code fen} is a position this game already went through and not a move played
     * now: the game review stepping back and forth. Such positions are neither recorded nor graded.
     */
    boolean revisits(String previous, String fen, List<Coach.Step> steps) {
        String last = last();
        if (last == null) return false;
        boolean known = false;
        for (String position : positions()) if (key(position).equals(key(fen))) { known = true; break; }
        if (!known) return false;
        return !(steps != null && previous != null && key(last).equals(key(previous)));
    }

    /** A position on the board: {@code steps} are the moves from {@code previous} (Coach.findMoves), or null if unknown. */
    void observe(String previous, String fen, List<Coach.Step> steps) {
        String last = last();
        if (last != null && key(last).equals(key(fen))) return; // the same position again
        if (!(steps != null && previous != null && last != null && key(last).equals(key(previous)))) {
            // A new game, or moves were missed: start over from what is known.
            start = steps != null && previous != null ? previous : fen;
            moves.clear();
            if (steps == null || previous == null) return;
        }
        moves.addAll(steps);
    }

    /** The engine's score of a position, from the side to move (as Stockfish gives it). */
    void setScore(String fen, StockfishEngine.Score score) {
        if (score == null) return;
        scores.put(key(fen), fen.split(" ")[1].equals("w") ? score : Coach.negate(score));
    }

    /** The score kept for a position, from White's side, or null. */
    StockfishEngine.Score whiteScore(String fen) { return scores.get(key(fen)); }

    /** Stores a score already from White's side (a game read back from storage). */
    void setWhiteScore(String fen, StockfishEngine.Score score) { if (score != null) scores.put(key(fen), score); }

    /** The moves that led to a position, for the engine to see repetitions. */
    record Line(String start, List<String> moves) {}

    /** The moves to {@code fen} (its latest time on the board); null when the record has none before it. */
    Line line(String fen) {
        List<String> positions = positions();
        for (int i = positions.size() - 1; i >= 1; i--) {
            if (!key(positions.get(i)).equals(key(fen))) continue;
            List<String> ucis = new ArrayList<>();
            for (Coach.Step move : moves.subList(0, i)) ucis.add(move.uci());
            return new Line(start, ucis);
        }
        return null;
    }

    /** How many times {@code fen} has been on the board in this record. */
    int occurrences(String fen) {
        int count = 0;
        for (String position : positions()) if (key(position).equals(key(fen))) count++;
        return count;
    }

    /** Every position from the start: [start, after move 1, …]. */
    List<String> positions() {
        List<String> all = new ArrayList<>();
        if (start == null) return all;
        all.add(start);
        for (Coach.Step move : moves) all.add(move.after());
        return all;
    }

    /** White's winning chances (-1..1) at each position, null where the engine gave no score. */
    List<Double> evals() {
        List<Double> values = new ArrayList<>();
        for (String fen : positions()) {
            StockfishEngine.Score score = scores.get(key(fen));
            values.add(score == null ? null : Coach.winChance(score));
        }
        return values;
    }

    /** "1. e4 e5 2. Nf3", numbered from the starting position. */
    String movetext() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < moves.size(); i++) {
            Coach.Step move = moves.get(i);
            String number = move.before().split(" ")[5];
            if (text.length() > 0) text.append(' ');
            if (move.color() == 'w') text.append(number).append(". ").append(move.san());
            else text.append(i == 0 ? number + "... " : "").append(move.san());
        }
        return text.toString();
    }

    /** The moves in PGN, with the tags Lichess needs; [FEN] when the record does not start at the beginning. */
    String pgn(String result) {
        if (start == null) return "";
        StringBuilder tags = new StringBuilder("[Event \"Duolingo chess\"]\n[Site \"https://www.duolingo.com\"]\n[Result \"" + result + "\"]");
        if (!key(start).equals(key(START))) tags.append("\n[SetUp \"1\"]\n[FEN \"").append(start).append("\"]");
        return tags + "\n\n" + (movetext() + " " + result).trim() + "\n";
    }

    /** URL-encodes as UTF-8 (the Charset overload needs Android 13). */
    private static String encode(String text) {
        try { return URLEncoder.encode(text, StandardCharsets.UTF_8.name()); } catch (java.io.UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }

    /** A Lichess analysis board with this game, or (when it starts mid-game) with its last position. */
    String lichessUrl() {
        if (start == null) return "https://lichess.org/analysis";
        if (key(start).equals(key(START)) && !moves.isEmpty()) {
            return "https://lichess.org/analysis/pgn/" + encode(movetext()).replace("+", "_");
        }
        return "https://lichess.org/analysis/standard/" + last().replace(' ', '_');
    }

    /** The PGN result of the last position: 1-0, 0-1, 1/2-1/2 or * while it goes on. */
    String result() {
        String last = last();
        if (last == null) return "*";
        com.github.bhlangonijr.chesslib.Board board = new com.github.bhlangonijr.chesslib.Board();
        board.loadFromFen(last);
        if (board.isMated()) return board.getSideToMove() == com.github.bhlangonijr.chesslib.Side.WHITE ? "0-1" : "1-0";
        if (board.isDraw() || board.isStaleMate()) return "1/2-1/2";
        return "*";
    }

    /** A copy that does not change any more, for the previous game's review. */
    GameRecord snapshot() {
        GameRecord copy = new GameRecord();
        copy.start = start;
        copy.moves.addAll(moves);
        copy.scores.putAll(scores);
        return copy;
    }
}
