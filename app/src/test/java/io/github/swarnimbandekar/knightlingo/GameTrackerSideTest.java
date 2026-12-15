package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import org.junit.Test;

/** Which colour the player has: same scenarios as the side tests in extension/test/port.test.js. */
public class GameTrackerSideTest {
    /** An endgame where the kings have swapped ends: the pawns, not the kings, say which side is down. */
    private static final String SWAPPED_KINGS = "4K3/8/p7/8/1P6/P7/2P5/4k3 b - - 0 1";

    private static BoardVision.Observation observation(String fen, boolean whiteBottom, String highlight, int selected) {
        char[] cells = new char[64];
        int index = 0;
        for (char token : fen.split(" ")[0].toCharArray()) {
            if (token == '/') continue;
            int count = Character.isDigit(token) ? token - '0' : 1;
            for (int j = 0; j < count; j++, index++) cells[whiteBottom ? index : 63 - index] = Character.isDigit(token) ? '.' : token;
        }
        int tint = -1;
        if (highlight != null) {
            int file = highlight.charAt(0) - 'a', rank = highlight.charAt(1) - '0';
            tint = whiteBottom ? (8 - rank) * 8 + file : (rank - 1) * 8 + 7 - file;
        }
        return new BoardVision.Observation(0, 100, 800, cells, 0, selected, 0, tint);
    }

    private static BoardVision.Observation observation(String fen, boolean whiteBottom, String highlight) {
        return observation(fen, whiteBottom, highlight, -1);
    }

    private static Board play(String fen, String... moves) {
        Board board = new Board();
        board.loadFromFen(fen);
        for (String move : moves) board.doMove(new Move(move, board.getSideToMove()));
        return board;
    }

    private static String turnAndPlacement(String fen) {
        String[] parts = fen.split(" ");
        return parts[0] + " " + parts[1];
    }

    private static final String OPENING = play(new Board().getFen(), "e2e4", "e7e5", "g1f3", "b8c6").getFen();

    @Test public void readsTheSideFromPawnsWhenKingsHaveCrossed() {
        GameTracker tracker = new GameTracker();
        for (int i = 0; i < 3; i++) tracker.accept(observation(SWAPPED_KINGS, true, "b4"));
        assertEquals("midgame", tracker.lastEvent);
        assertTrue(tracker.whiteBottom());
    }

    @Test public void turnsAWrongSideRoundAfterAPawnStepsUp() {
        GameTracker tracker = new GameTracker(OPENING, false);
        tracker.accept(observation(OPENING, true, null));
        tracker.accept(observation(OPENING, true, null));
        assertFalse(tracker.whiteBottom());
        Board after = play(OPENING, "d2d4");
        boolean fixed = false;
        for (int i = 0; i < 3 && !fixed; i++) fixed = tracker.accept(observation(after.getFen(), true, "d4"));
        assertTrue(fixed);
        assertEquals("side-fixed", tracker.lastEvent);
        assertTrue(tracker.whiteBottom());
        assertEquals(turnAndPlacement(after.getFen()), turnAndPlacement(tracker.fen()));
        assertFalse(tracker.myTurn());
    }

    @Test public void twoPiecesPickedUpFromTheOtherArmyTurnTheSideRound() {
        GameTracker tracker = new GameTracker(OPENING, false);
        // The e1 king, then the d1 queen: White pieces at the bottom.
        for (int cell : new int[]{60, 59}) {
            tracker.accept(observation(OPENING, true, null, cell));
            tracker.accept(observation(OPENING, true, null, cell));
        }
        assertTrue(tracker.whiteBottom());
        assertEquals("evidence", tracker.sideSource);
    }

    @Test public void aSideSetByThePlayerSticksUntilANewGame() {
        GameTracker tracker = new GameTracker();
        for (int i = 0; i < 3; i++) tracker.accept(observation(SWAPPED_KINGS, true, "b4"));
        tracker.setSide(false, observation(SWAPPED_KINGS, true, "b4"));
        assertFalse(tracker.whiteBottom());
        assertEquals("manual", tracker.sideSource);
        Board board = play(SWAPPED_KINGS, "a6a5", "c2c3");
        for (int i = 0; i < 6; i++) tracker.accept(observation(board.getFen(), true, "c3"));
        assertFalse("pawn evidence never overrides the player", tracker.whiteBottom());
        String fresh = new Board().getFen();
        for (int i = 0; i < 6; i++) tracker.accept(observation(fresh, true, null));
        assertTrue(tracker.whiteBottom());
        assertEquals("start", tracker.sideSource);
    }

    @Test public void aNewLevelWithMorePiecesForgetsTheOldSide() {
        GameTracker tracker = new GameTracker();
        for (int i = 0; i < 3; i++) tracker.accept(observation(SWAPPED_KINGS, true, "b4"));
        assertTrue(tracker.whiteBottom());
        boolean ok = false;
        for (int i = 0; i < 4 && !ok; i++) ok = tracker.accept(observation(OPENING, false, "c6"));
        assertTrue(ok);
        assertEquals("midgame", tracker.lastEvent);
        assertFalse(tracker.whiteBottom());
    }
}
