package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

/** Settings → Threats and Loose pieces; same positions and texts as extension/test/threats.test.js. */
public class ThreatTest {
    @Test public void theMateThreatComesFirst() {
        MoveReasons.Threat threat = MoveReasons.threat("r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3");
        assertEquals(new MoveReasons.Threat("mate", "h5f7", "Threat of checkmate: the queen on h5 takes the pawn on f7."), threat);
    }

    @Test public void theCaptureThatWinsTheMost() {
        MoveReasons.Threat threat = MoveReasons.threat("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3");
        assertEquals(new MoveReasons.Threat("material", "f6e4", "Threat: the knight on f6 takes the pawn on e4, which is unprotected."), threat);
        assertNull(MoveReasons.threat("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"));
    }

    @Test public void loosePieces() {
        List<MoveReasons.Loose> loose = MoveReasons.looseSquares("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3");
        assertEquals(List.of(new MoveReasons.Loose("e4", 'P')), loose);
    }
}
