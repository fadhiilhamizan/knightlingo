package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Duolingo's game review steps back and forth through the game just played, with squares hidden
 * under its verdict panel and arrow: the tracker goes back to those positions instead of losing the game.
 */
public class GameTrackerReviewTest {
    private static BoardVision.Observation observation(String fen, boolean whiteBottom, long uncertain) {
        char[] cells = new char[64];
        int index = 0;
        for (char token : fen.split(" ")[0].toCharArray()) {
            if (token == '/') continue;
            int count = Character.isDigit(token) ? token - '0' : 1;
            for (int j = 0; j < count; j++, index++) cells[whiteBottom ? index : 63 - index] = Character.isDigit(token) ? '.' : token;
        }
        for (int i = 0; i < 64; i++) if ((uncertain >> i & 1) != 0) cells[i] = '.';
        return new BoardVision.Observation(0, 100, 800, cells, 0, -1, uncertain, -1);
    }

    private static boolean show(GameTracker tracker, String fen, long uncertain) {
        // Until the position is taken (a new game needs about five frames), as frames come in.
        for (int i = 0; i < 6; i++) if (tracker.accept(observation(fen, false, uncertain))) return true;
        return false;
    }

    /** Positions of a scholar's mate, Black at the bottom: [start, after e4, …, after Qxf7#]. */
    private static List<String> game() {
        Board board = new Board();
        List<String> positions = new ArrayList<>();
        positions.add(board.getFen());
        for (String move : new String[]{"e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7"}) {
            board.doMove(new Move(move, board.getSideToMove()));
            positions.add(board.getFen());
        }
        return positions;
    }

    /** The bottom rank (Black's back rank) is covered, and the arrow spoils one more square. */
    private static final long COVERED = 0xFFL << 56 | 1L << 41;

    @Test public void reviewStepsBackToPositionsOfTheGame() {
        List<String> game = game();
        GameTracker tracker = new GameTracker();
        for (String fen : game) assertTrue(fen, show(tracker, fen, 0));
        assertTrue(tracker.terminal());

        // ← to the blunder (…Nf6), half covered: read as that position.
        assertTrue(show(tracker, game.get(6), COVERED));
        assertEquals("history", tracker.lastEvent);
        assertEquals(game.get(6), tracker.fen());
        // → the mate again, then further back.
        assertTrue(show(tracker, game.get(7), COVERED));
        assertEquals(game.get(7), tracker.fen());
        assertTrue(show(tracker, game.get(3), COVERED));
        assertEquals(game.get(3), tracker.fen());
        assertEquals("history", tracker.lastEvent);
    }

    @Test public void aNewGameFromTheStartIsStillANewGame() {
        List<String> game = game();
        GameTracker tracker = new GameTracker();
        for (String fen : game) show(tracker, fen, 0);
        show(tracker, game.get(0), 0);
        assertEquals("start", tracker.lastEvent);
    }

    @Test public void theRecordSkipsRevisitedPositions() {
        List<String> game = game();
        GameRecord record = new GameRecord();
        record.observe(null, game.get(0), null);
        for (int i = 1; i < game.size(); i++) record.observe(game.get(i - 1), game.get(i), Coach.findMoves(game.get(i - 1), game.get(i)));
        assertTrue(record.revisits(game.get(7), game.get(6), Coach.findMoves(game.get(7), game.get(6))));
        assertTrue(record.revisits(game.get(6), game.get(7), Coach.findMoves(game.get(6), game.get(7))));
        assertFalse(record.revisits(game.get(7), "8/8/8/8/8/8/8/K1k5 w - - 0 1", null));
        assertEquals(8, record.positions().size());
    }
}
