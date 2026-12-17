package io.github.swarnimbandekar.knightlingo;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * What the dock notes about the position on screen, worked out once per position (taken out of
 * TipService): the opening and its idea, the opponent's threat, and the loose pieces.
 */
final class PositionNotes {
    private final Supplier<Openings> loader;
    private Openings openings;
    /** The last named opening seen this game (it keeps its name after the moves leave the list). */
    private Openings.Opening gameOpening;
    private int openingGame = -1;
    private String looseFen, threatFen;
    private List<MoveReasons.Loose> loose = List.of();
    private MoveReasons.Threat threat;

    PositionNotes(Supplier<Openings> loader) { this.loader = loader; }

    /** The opening of this game so far; a new {@code game} number starts it over. */
    Openings.Opening opening(String fen, int game) {
        if (openings == null) openings = loader.get();
        if (openingGame != game) { openingGame = game; gameOpening = null; }
        Openings.Opening named = openings.at(fen);
        if (named != null) gameOpening = named;
        return gameOpening;
    }

    /** The opening named last, without looking at a new position (null before any). */
    Openings.Opening lastOpening() { return gameOpening; }

    /** The table of named openings, read on first use: the opening trainer's lines. */
    Openings openings() {
        if (openings == null) openings = loader.get();
        return openings;
    }

    /** The loose pieces of a position. */
    List<MoveReasons.Loose> loose(String fen) {
        if (!Objects.equals(looseFen, fen)) { looseFen = fen; loose = fen == null ? List.of() : MoveReasons.looseSquares(fen); }
        return loose;
    }

    /** What the opponent threatens, as a line for the hint ("" when nothing, or when {@code on} is false). */
    String threatLine(String fen, boolean on) {
        if (!on || fen == null) return "";
        if (!Objects.equals(threatFen, fen)) { threatFen = fen; threat = MoveReasons.threat(fen); }
        return threat == null ? "" : "⚠ " + threat.text() + "\n\n";
    }
}
