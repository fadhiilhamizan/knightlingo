package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The opening trainer, as extension/src/trainer.js: play a named opening's moves from openings.tsv
 * on the dock's board. The player makes the moves of the side the opening belongs to (the side that
 * plays its last move); the other side's moves are played for them. Main thread only.
 */
final class OpeningTrainer {
    static final int CHOICES = 6;

    private List<Openings.Opening> choices;
    private Openings.Opening opening;
    private List<String> ucis = List.of(), sans = List.of();
    private int ply;
    private char side;
    private String selected;
    /** The wrong move tried and the line's move, or the line's move when shown; null otherwise. */
    private String wrongUci, wantUci;
    private boolean shown;

    boolean active() { return choices != null || opening != null; }

    /** The openings to offer: the ones met most in games first, then the shortest lines of three moves or more. */
    static List<Openings.Opening> choices(Openings table, Map<String, Integer> played) {
        List<Openings.Opening> all = new ArrayList<>();
        for (Openings.Opening o : table.all()) if (o.moves().split(" ").length >= 2) all.add(o);
        List<Openings.Opening> result = new ArrayList<>();
        played.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                .forEach(e -> all.stream().filter(o -> o.name().equals(e.getKey())).findFirst().ifPresent(result::add));
        List<Openings.Opening> rest = new ArrayList<>();
        for (Openings.Opening o : all) if (!result.contains(o) && o.moves().split(" ").length >= 3) rest.add(o);
        rest.sort(Comparator.comparingInt((Openings.Opening o) -> o.moves().split(" ").length).thenComparing(Openings.Opening::name));
        result.addAll(rest);
        return new ArrayList<>(result.subList(0, Math.min(CHOICES, result.size())));
    }

    void open(Openings table, Map<String, Integer> played) { choices = choices(table, played); opening = null; }
    void close() { choices = null; opening = null; }

    /** Handles a trainer button or a board tap ("square:e4"); false for any other action. */
    boolean handle(String id) {
        if (!active()) return false;
        if (id.startsWith("trainer-pick:")) {
            int index = Integer.parseInt(id.substring(13));
            if (choices != null && index < choices.size()) start(choices.get(index));
        } else if (id.equals("trainer-again")) { if (opening != null) start(opening); }
        else if (id.equals("trainer-choose")) { if (choices == null) choices = new ArrayList<>(); opening = null; }
        else if (id.equals("trainer-reveal")) reveal();
        else if (id.equals("trainer-close")) close();
        else if (id.startsWith("square:") && opening != null) onSquare(id.substring(7));
        else return false;
        return true;
    }

    private void start(Openings.Opening chosen) {
        opening = chosen;
        MoveList list = new MoveList();
        list.loadFromSan(chosen.moves());
        List<String> u = new ArrayList<>();
        for (Move move : list) u.add(move.toString().toLowerCase(java.util.Locale.ROOT));
        ucis = u;
        sans = List.of(chosen.moves().split(" "));
        side = sans.size() % 2 == 1 ? 'w' : 'b';
        ply = 0;
        selected = null; wrongUci = null; wantUci = null; shown = false;
        autoPlay();
    }

    private void autoPlay() { while (ply < ucis.size() && (ply % 2 == 0 ? 'w' : 'b') != side) ply++; }
    private boolean done() { return ply >= ucis.size(); }

    private String fen() {
        Board board = new Board();
        for (int i = 0; i < ply; i++) board.doMove(new Move(ucis.get(i), board.getSideToMove()));
        return board.getFen();
    }

    private void onSquare(String square) {
        if (done()) return;
        Board board = new Board();
        board.loadFromFen(fen());
        Piece piece = board.getPiece(com.github.bhlangonijr.chesslib.Square.valueOf(square.toUpperCase(java.util.Locale.ROOT)));
        if (piece != Piece.NONE && piece.getPieceSide() == board.getSideToMove()) { selected = square; return; }
        if (selected == null) return;
        String uci = Puzzles.move(board.getFen(), selected, square);
        selected = null;
        if (uci == null) return;
        String want = ucis.get(ply);
        if (!uci.equals(want) && !(want.length() == 5 && uci.equals(want.substring(0, 4)))) { wrongUci = uci; wantUci = want; shown = false; return; }
        ply++;
        wrongUci = null; wantUci = null; shown = false;
        autoPlay();
    }

    private void reveal() {
        if (opening == null || done()) return;
        wantUci = ucis.get(ply);
        wrongUci = null;
        shown = true;
        ply++;
        autoPlay();
    }

    /** The trainer's dock card, or null when it is closed. */
    CoachCards.Card card() {
        if (opening == null && choices != null) {
            List<CoachCards.Action> actions = new ArrayList<>();
            for (int i = 0; i < choices.size(); i++) actions.add(new CoachCards.Action("trainer-pick:" + i, choices.get(i).name(), false));
            actions.add(new CoachCards.Action("trainer-close", "Done", false));
            return new CoachCards.Card("Opening trainer", null, null, "Pick an opening to practise",
                    "You play the side the opening belongs to; the other side’s moves are made for you.", null, List.of(), List.of(), List.of(), actions);
        }
        if (opening == null) return null;
        String sideName = side == 'w' ? "White" : "Black";
        List<CoachCards.Arrow> arrows = new ArrayList<>();
        if (wrongUci != null) arrows.add(new CoachCards.Arrow(wrongUci.substring(0, 2), wrongUci.substring(2, 4), CoachCards.PLAYED));
        if (wantUci != null && !shown) arrows.add(new CoachCards.Arrow(wantUci.substring(0, 2), wantUci.substring(2, 4), CoachCards.BETTER));
        int yours = 0, made = 0;
        for (int i = 0; i < sans.size(); i++) if ((i % 2 == 0 ? 'w' : 'b') == side) { yours++; if (i < ply) made++; }
        String note = done() ? "✅ The " + opening.name() + " is on the board.\n" + opening.idea()
                : shown ? "The line goes " + sans.get(ply - 1) + " here. Your move again."
                : wrongUci != null ? "Not the " + opening.name() + ": the line plays the green move. Try it."
                : selected != null ? "Now tap where the piece on " + selected + " goes."
                : "Move " + (made + 1) + " of " + yours + " for " + sideName + ". Tap a piece, then its square.";
        List<CoachCards.Action> actions = new ArrayList<>();
        actions.add(done() ? new CoachCards.Action("trainer-again", "Again", true) : new CoachCards.Action("trainer-reveal", "Show the move", false));
        actions.add(new CoachCards.Action("trainer-choose", "Other opening", false));
        actions.add(new CoachCards.Action("trainer-close", "Done", false));
        return new CoachCards.Card("Opening trainer · " + opening.name(), null, null,
                done() ? "Line complete!" : "Play the " + opening.name() + " as " + sideName, note,
                new CoachCards.Diagram(fen(), side == 'w', arrows, done() ? null : selected, !done()), List.of(), List.of(), List.of(), actions);
    }
}
