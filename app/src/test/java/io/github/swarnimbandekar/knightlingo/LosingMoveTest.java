package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Auto-play's Lose goal; extension/test/losing.test.js checks the same positions. */
public class LosingMoveTest {
    @Test public void handsTheQueenToAPieceThatCanTakeIt() {
        String move = LosingMove.choose("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3");
        assertTrue(move, move.startsWith("d1"));
    }

    @Test public void letsTheOpponentMateWhenItCan() {
        assertEquals("g2g4", LosingMove.choose("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2"));
    }

    @Test public void neverMatesTheOpponentWhileAnotherMoveExists() {
        assertNotEquals("d1d8", LosingMove.choose("6k1/5ppp/8/8/8/8/5PPP/3Q2K1 w - - 0 1"));
        assertNotNull(LosingMove.choose("8/8/8/8/8/2k5/8/K6q w - - 0 1"));
    }
}
