package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** Puzzles from mistakes and stats across games; same cases as extension/test/puzzles.test.js. */
public class PuzzlesTest {
    private static final String FEN = "rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3";

    private static Coach.Entry entry(Coach.Kind kind, boolean opponent) {
        return new Coach.Entry("3.", "d3", "d2d3", FEN, opponent, true, kind, .3, 40, null, null, "b1c3", "Nc3", "", List.of(), List.of());
    }

    @Test public void onlyThePlayersMistakesBecomePuzzlesOnce() {
        assertNull(Puzzles.from(entry(Coach.Kind.INACCURACY, false), 1));
        assertNull(Puzzles.from(entry(Coach.Kind.BLUNDER, true), 1));
        Puzzles.Puzzle one = Puzzles.from(entry(Coach.Kind.MISTAKE, false), 1);
        assertEquals(new Puzzles.Puzzle(FEN, "b1c3", "d2d3", "d3", "Nc3", true, "mistake", 1, 0), one);
        List<Puzzles.Puzzle> list = Puzzles.add(Puzzles.add(List.of(), List.of(one), 60), List.of(Puzzles.from(entry(Coach.Kind.BLUNDER, false), 2)), 60);
        assertEquals(1, list.size());
        assertEquals("blunder", list.get(0).kind());
        assertEquals(list, Puzzles.decode(Puzzles.encode(list)));
    }

    @Test public void answersAndTheCard() {
        Puzzles.Puzzle puzzle = Puzzles.from(entry(Coach.Kind.MISTAKE, false), 1);
        assertTrue(Puzzles.isAnswer(puzzle, "b1c3"));
        assertFalse(Puzzles.isAnswer(puzzle, "g1f3"));
        assertTrue(Puzzles.ownPiece(FEN, "b1"));
        assertFalse(Puzzles.ownPiece(FEN, "f6"));
        assertEquals("b1c3", Puzzles.move(FEN, "b1", "c3"));
        assertNull(Puzzles.move(FEN, "b1", "b3"));
        CoachCards.Card open = Puzzles.card(puzzle, new Puzzles.State(0, 2, "b1", 0, null));
        assertEquals("Find the best move for White", open.title());
        assertTrue(open.diagram().clickable());
        CoachCards.Card solved = Puzzles.card(puzzle, new Puzzles.State(0, 2, null, 0, "right"));
        assertFalse(solved.diagram().clickable());
        assertEquals(List.of("puzzle-next", "puzzle-close"), solved.actions().stream().map(CoachCards.Action::id).toList());
    }

    @Test public void statsAddUpOverGames() {
        Stats stats = new Stats();
        assertNull(stats.summary());
        for (int i = 0; i < 10; i++) {
            Map<Coach.Kind, Integer> counts = new EnumMap<>(Coach.Kind.class);
            counts.put(Coach.Kind.BEST, 10); counts.put(Coach.Kind.GOOD, 5); counts.put(Coach.Kind.INACCURACY, 3);
            counts.put(Coach.Kind.MISTAKE, 2); counts.put(Coach.Kind.BLUNDER, 0);
            stats.addGame(new Coach.Summary(20, i < 5 ? 60.0 : 80.0, counts, List.of()), i % 3 != 0 ? "Italian Game" : "Sicilian Defence");
        }
        Stats.Summary shown = Stats.decode(stats.encode()).summary();
        assertEquals(10, shown.games());
        assertEquals(70, shown.average());
        assertEquals(Integer.valueOf(20), shown.trend());
        assertEquals(2.0, shown.perGame(), 0);
        assertEquals("Italian Game", shown.favourite());
        assertEquals(10, shown.recent().size());
    }
}
