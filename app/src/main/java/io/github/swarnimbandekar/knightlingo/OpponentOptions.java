package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;

/**
 * The opponent's options: while the player waits for the opponent, Hint lists the moves they can
 * sensibly make (every move among Stockfish's best few that is not a blunder for them) and, for
 * each, the player's best answer. One MultiPV search gives both: each line starts with the
 * opponent's move and goes on with the player's reply. Same as extension/src/options.js.
 */
final class OpponentOptions {
    private OpponentOptions() {}

    /** How many lines the engine is asked for, and the most options shown. */
    static final int LINES = 5;

    record Reply(String uci, String words, String reason) {}
    /** {@code eval} is the score after the line from the player's side; {@code reply} null ends the game. */
    record Option(String uci, String words, Coach.Kind kind, Reply reply, String eval) {}

    /** A reason worth showing next to a reply: the fallbacks say nothing about this move. */
    private static boolean telling(String reason) {
        return !reason.startsWith("A quiet") && !reason.startsWith("Stockfish’s top");
    }

    /** The opponent's sensible moves where they are to move, best first; scores are from their side. */
    static List<Option> of(String fen, List<StockfishEngine.Line> lines) {
        List<Option> options = new ArrayList<>();
        if (lines == null || lines.isEmpty() || lines.get(0).score() == null) return options;
        StockfishEngine.Line best = lines.get(0);
        for (StockfishEngine.Line line : lines.subList(0, Math.min(LINES, lines.size()))) {
            if (line.score() == null || line.move() == null || line.move().isEmpty()) continue;
            Coach.Kind kind = Coach.grade(best.score(), line.score(), line.move(), best.move()).kind();
            if (kind == Coach.Kind.BLUNDER) continue;
            String next = Coach.after(fen, line.move());
            if (next == null) continue;
            String[] moves = line.variation().split(" ");
            Reply reply = null;
            if (moves.length > 1 && Coach.after(next, moves[1]) != null) {
                String reason = "";
                for (String found : MoveReasons.reasonsFor(next, moves[1])) if (telling(found)) { reason = found; break; }
                reply = new Reply(moves[1], Coach.moveWords(next, moves[1]), reason);
            }
            options.add(new Option(line.move(), Coach.moveWords(fen, line.move()), kind, reply,
                    Coach.formatScore(Coach.negate(line.score()))));
        }
        return options;
    }

    static CoachCards.Card card(List<Option> options) { return card(options, null, true, 0); }

    /**
     * The dock block for the options: one entry per move, with the player's answer under it, and a
     * board showing the picked option ({@code pick}, chosen with the numbers) as two arrows.
     */
    /** A 'pick-option' value: the index, and the position it belongs to (null for a bare index). */
    record Pick(int index, String fen) {}

    static Pick parsePick(String value) {
        int bar = value.indexOf('|');
        try {
            return bar < 0 ? new Pick(Integer.parseInt(value), null) : new Pick(Integer.parseInt(value.substring(0, bar)), value.substring(bar + 1));
        } catch (NumberFormatException e) {
            return new Pick(0, null);
        }
    }

    /** Whether a card is an options card that can be redrawn for another pick. */
    static boolean isOptionsCard(CoachCards.Card card) {
        if (card.diagram() == null || card.controls() == null) return false;
        for (CoachCards.Control control : card.controls()) if (control.key().equals("pick-option")) return true;
        return false;
    }

    static CoachCards.Card card(List<Option> options, String fen, boolean whiteBottom, int pick) {
        StringBuilder note = new StringBuilder();
        StringBuilder evals = new StringBuilder();
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            if (i > 0) { note.append("\n\n"); evals.append("  "); }
            note.append(i + 1).append(". ").append(option.words()).append(i == 0 ? " (their best)" : "");
            if (option.reply() == null) note.append("\n   → This ends the game.");
            else {
                note.append("\n   → You: ").append(option.reply().words());
                if (!option.reply().reason().isEmpty()) note.append("\n     ").append(option.reply().reason());
            }
            evals.append(i + 1).append(": ").append(option.eval());
        }
        String title = options.size() == 1 ? "They have one sensible move" : options.size() + " sensible moves for them";
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"Eval", evals.toString()});
        if (fen == null) return new CoachCards.Card("Opponent’s options · plan your answer", null, null, title, note.toString(), null, List.of(), rows);
        Option chosen = options.get(Math.max(0, Math.min(options.size() - 1, pick)));
        List<CoachCards.Arrow> arrows = new ArrayList<>();
        arrows.add(new CoachCards.Arrow(chosen.uci().substring(0, 2), chosen.uci().substring(2, 4), CoachCards.PLAYED));
        if (chosen.reply() != null) arrows.add(new CoachCards.Arrow(chosen.reply().uci().substring(0, 2), chosen.reply().uci().substring(2, 4), CoachCards.BETTER));
        List<CoachCards.Control> controls = new ArrayList<>();
        if (options.size() > 1) {
            List<CoachCards.Option> choices = new ArrayList<>();
            // The value names its position too, so the buttons also work on a card stepped back to (‹).
            for (int i = 0; i < options.size(); i++) choices.add(new CoachCards.Option(i + "|" + fen, String.valueOf(i + 1), options.get(i) == chosen));
            controls.add(new CoachCards.Control("pick-option", "Show on the board", "", choices));
        }
        return new CoachCards.Card("Opponent’s options · plan your answer", null, null, title, note.toString(),
                new CoachCards.Diagram(fen, whiteBottom, arrows),
                List.of(new CoachCards.Legend("Their move", CoachCards.PLAYED), new CoachCards.Legend("Your answer", CoachCards.BETTER)),
                rows, controls, List.of());
    }
}
