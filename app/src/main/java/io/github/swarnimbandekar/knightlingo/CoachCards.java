package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;

/**
 * What the dock's card and the review show, as plain data: built and tested without Android, then
 * drawn by TipService and ReviewSheet. Kept in step with verdictCard/opponentBlock in coach.js.
 * Tones are names (green, yellow, red, blue, purple) that the UI maps to colours.
 */
final class CoachCards {
    private CoachCards() {}

    static final String PLAYED = "red", BETTER = "green";

    record Arrow(String from, String to, String tone) {}
    /** A board; {@code selected} is tinted; when {@code clickable} each square tap is the action "square:e4". */
    record Diagram(String fen, boolean whiteBottom, List<Arrow> arrows, String selected, boolean clickable) {
        Diagram(String fen, boolean whiteBottom, List<Arrow> arrows) { this(fen, whiteBottom, arrows, null, false); }
    }
    record Legend(String name, String tone) {}

    /** A choice of a setting row; {@code on} marks the chosen one. */
    record Option(String value, String label, boolean on) {}
    /** A row of choices, e.g. a setting: the card's listener gets {@code key} and the value tapped. */
    record Control(String key, String label, String help, List<Option> choices) {}
    /** A button under the card; the card's listener gets its {@code id}. */
    record Action(String id, String label, boolean primary) {}

    /**
     * One block of the card. Any field may be null (rows, legend, controls and actions may be
     * empty). Controls and actions are tappable; the rest is text and pictures.
     */
    record Card(String caption, String badge, String badgeTone, String title, String note,
                Diagram diagram, List<Legend> legend, List<String[]> rows, List<Control> controls, List<Action> actions, Fold fold) {
        Card(String caption, String badge, String badgeTone, String title, String note,
             Diagram diagram, List<Legend> legend, List<String[]> rows) {
            this(caption, badge, badgeTone, title, note, diagram, legend, rows, List.of(), List.of(), null);
        }
        Card(String caption, String badge, String badgeTone, String title, String note,
             Diagram diagram, List<Legend> legend, List<String[]> rows, List<Control> controls, List<Action> actions) {
            this(caption, badge, badgeTone, title, note, diagram, legend, rows, controls, actions, null);
        }

        /** This block with a title row that folds it ({@code id} names its kind); only the title when folded. */
        Card foldable(String id, boolean folded) {
            Fold fold = new Fold(id, folded);
            return folded ? new Card(caption, badge, badgeTone, title, null, null, List.of(), List.of(), List.of(), List.of(), fold)
                    : new Card(caption, badge, badgeTone, title, note, diagram, legend, rows, controls, actions, fold);
        }
    }

    /** A block whose title row folds it; the listener gets the action "fold:" + id. */
    record Fold(String id, boolean folded) {}

    private static final String[] GLYPHS = {"Pawn", "♟", "Knight", "♞", "Bishop", "♝", "Rook", "♜", "Queen", "♛", "King", "♚", "Castle", "♚"};

    /** A piece glyph for the start of a move in words ("Knight g1 → f3" gets ♞). */
    static String glyph(String words) {
        for (int i = 0; i < GLYPHS.length; i += 2) if (words.startsWith(GLYPHS[i])) return GLYPHS[i + 1];
        return "";
    }

    /** The move in words with its piece glyph: "♞ Knight g1 → f3". */
    static String moveLine(String fen, String uci) {
        String words = Coach.moveWords(fen, uci);
        String glyph = glyph(words);
        return glyph.isEmpty() ? words : glyph + " " + words;
    }

    /** A titled list of reasons under a note, or nothing when there are none (as bullets() in coach.js). */
    static String bullets(String title, List<String> reasons, int limit) {
        if (reasons == null || reasons.isEmpty()) return "";
        StringBuilder text = new StringBuilder("\n\n").append(title);
        for (String reason : reasons.subList(0, Math.min(limit, reasons.size()))) text.append("\n• ").append(reason);
        return text.toString();
    }

    private static String title(Coach.Entry entry) {
        return ((entry.moveLabel() == null ? "" : entry.moveLabel() + " ") + entry.san()).trim();
    }

    private static String better(Coach.Entry entry) {
        return entry.fen() != null ? Coach.moveWords(entry.fen(), entry.bestUci()) : entry.bestSan();
    }

    /**
     * The card for a graded move of the player: a coloured grade, the move, and for a missed move a
     * diagram of the position before it with the move played (red) and the better one (green).
     */
    static Card verdict(Coach.Entry entry, String caption) {
        Coach.Kind kind = entry.kind();
        String badge = kind.icon + " " + kind.label;
        if (kind == Coach.Kind.BEST) {
            String note = (entry.san().equals(entry.bestSan()) ? "Same move Stockfish picked." : "As strong as Stockfish’s pick.")
                    + bullets("Why it works:", entry.why(), 4);
            List<String[]> rows = new ArrayList<>();
            rows.add(new String[]{"Eval", Coach.formatScore(entry.after())});
            return new Card(caption, badge, kind.tone, title(entry), note, null, List.of(), rows);
        }
        Diagram diagram = null;
        List<Legend> legend = List.of();
        if (entry.fen() != null && entry.uci() != null && entry.bestUci() != null) {
            diagram = new Diagram(entry.fen(), entry.whiteBottom(), List.of(
                    new Arrow(entry.uci().substring(0, 2), entry.uci().substring(2, 4), PLAYED),
                    new Arrow(entry.bestUci().substring(0, 2), entry.bestUci().substring(2, 4), BETTER)));
            legend = List.of(new Legend(entry.opponent() ? "Their move" : "Your move", PLAYED), new Legend("Better move", BETTER));
        }
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"Eval", Coach.formatScore(entry.before()) + " → " + Coach.formatScore(entry.after())});
        if (entry.line() != null && !entry.line().isEmpty()) rows.add(new String[]{"Best line", entry.line()});
        String note = "Better: " + better(entry) + bullets("What went wrong:", entry.problems(), 4)
                + bullets("Why the better move works:", entry.why(), 3);
        return new Card(caption, badge, kind.tone, title(entry), note, diagram, legend, rows);
    }

    /**
     * A short block about the opponent's last move: its grade, what was better for them, and a nudge
     * to look for the punishment when they slipped.
     */
    static Card opponent(Coach.Entry entry) {
        Coach.Kind kind = entry.kind();
        String note;
        if (kind == Coach.Kind.BEST || kind == Coach.Kind.GOOD) note = "A solid move." + bullets("What it does:", entry.why(), 4);
        else {
            note = "Better for them: " + better(entry) + bullets("What it does:", entry.why(), 4);
            if (kind == Coach.Kind.MISTAKE || kind == Coach.Kind.BLUNDER) note += "\nThey slipped. Look for a way to punish it!";
        }
        return new Card("Opponent’s last move", kind.icon + " " + kind.label, kind.tone, title(entry), note, null, List.of(), List.of());
    }

    /** One line for the dock's second row: "?? Blunder 2. Qh5 · Better: Knight g1 → f3". */
    static String verdictLine(Coach.Entry entry) {
        String head = entry.kind().icon + " " + entry.kind().label + " " + title(entry);
        return entry.kind() == Coach.Kind.BEST ? head : head + " · Better: " + better(entry);
    }

    /** The card for Hint: the best move in words, why, and the line Stockfish expects. */
    static Card tip(String fen, MoveTip.Tip tip, StockfishEngine.Result result) { return tip(fen, tip, result, ""); }

    /** As above, with {@code before} (e.g. the opponent's threat) put ahead of the reasons. */
    static Card tip(String fen, MoveTip.Tip tip, StockfishEngine.Result result, String before) {
        return tip(fen, tip, result, before, List.of());
    }

    /** As above, with the numbered moves ahead that the arrows show (Settings → Arrows ahead). */
    static Card tip(String fen, MoveTip.Tip tip, StockfishEngine.Result result, String before, List<Coach.LineMove> ahead) {
        List<String[]> rows = new ArrayList<>();
        if (result != null && result.score() != null) rows.add(new String[]{"Eval", Coach.formatScore(result.score())});
        if (ahead.size() > 1) {
            for (Coach.LineMove move : ahead) rows.add(new String[]{move.n() + " · " + (move.mine() ? "You" : "Opponent"), move.san()});
        } else {
            String line = result == null ? "" : Coach.lineOf(fen, result.variation(), 4);
            if (!line.isEmpty()) rows.add(new String[]{"Line", line});
        }
        String why = tip.feature();
        if (tip.reasons() != null && !tip.reasons().isEmpty()) why = "• " + String.join("\n• ", tip.reasons());
        String caption = ahead.size() > 1 ? "Best line · arrows 1, 2, 3… (solid you, dashed opponent)" : "Best move · follow the arrow";
        return new Card(caption, null, null, moveLine(fen, tip.move()), before + "Why:\n" + why, null, List.of(), rows);
    }

    /** A plain card holding one note. */
    static Card note(String text) {
        return new Card(null, null, null, null, text, null, List.of(), List.of());
    }
}
