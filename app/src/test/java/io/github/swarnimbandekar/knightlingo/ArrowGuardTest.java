package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArrowGuardTest {
    private static final int LEFT = 0, TOP = 800, SIZE = 1080;
    private static final ArrowGuard.Region REGION = new ArrowGuard.Region(LEFT, TOP, SIZE, 1f, 0);
    /** Knight g1 → f3 with White at the bottom. */
    private static final ArrowGuard.Shown ARROW = new ArrowGuard.Shown(LEFT, TOP, SIZE, "g1f3", true);

    /** A plain board, with optional paint over a predicate's pixels. */
    private interface Paint { Integer at(int x, int y); }

    private static BoardVision.Frame board(Paint paint) {
        return new BoardVision.Frame() {
            public int width() { return 1080; }
            public int height() { return 2400; }
            public int rgb(int x, int y) {
                Integer painted = paint == null ? null : paint.at(x, y);
                if (painted != null) return painted;
                if (y < TOP || y >= TOP + SIZE) return 0x131f24;
                int col = (x - LEFT) * 8 / SIZE, row = (y - TOP) * 8 / SIZE;
                return (col + row) % 2 == 0 ? 0x223139 : 0x182429;
            }
        };
    }

    private static float cx(char file) { return ARROW.x(file); }
    private static float cy(char rank) { return ARROW.y(rank); }

    @Test public void masksTheArrowButNotTheRestOfTheBoard() {
        assertTrue(ArrowGuard.masked(ARROW, cx('g'), cy('1')));
        assertTrue(ArrowGuard.masked(ARROW, cx('f'), cy('3')));
        assertTrue(ArrowGuard.masked(ARROW, (cx('g') + cx('f')) / 2, (cy('1') + cy('3')) / 2));
        assertFalse(ArrowGuard.masked(ARROW, cx('e'), cy('4')));
        assertFalse(ArrowGuard.masked(ARROW, cx('a'), cy('8')));
        // The corners of the moving piece's square stay visible, so lifting the piece is noticed.
        float cell = SIZE / 8f;
        assertFalse(ArrowGuard.masked(ARROW, cx('g') + cell * .45f, cy('1') + cell * .45f));
        assertFalse(ArrowGuard.masked(null, cx('g'), cy('1')));
    }

    @Test public void arrowAloneIsNotAChange() {
        int[] clean = ArrowGuard.sample(board(null), REGION);
        assertFalse(ArrowGuard.changed(clean, board(null), REGION, ARROW));
        // Our own arrow painted on top of the board.
        BoardVision.Frame withArrow = board((x, y) -> ArrowGuard.masked(ARROW, x, y) ? 0x58cc02 : null);
        assertFalse(ArrowGuard.changed(clean, withArrow, REGION, ARROW));
    }

    @Test public void aMoveElsewhereIsAChange() {
        int[] clean = ArrowGuard.sample(board(null), REGION);
        float cell = SIZE / 8f;
        float ex = cx('e'), ey = cy('5');
        BoardVision.Frame moved = board((x, y) -> Math.abs(x - ex) < cell * .35f && Math.abs(y - ey) < cell * .35f ? 0xdde6ea : null);
        assertTrue(ArrowGuard.changed(clean, moved, REGION, ARROW));
        // Lifting the knight off g1 shows beyond the ring around it.
        BoardVision.Frame lifted = board((x, y) -> Math.abs(x - cx('g')) < cell * .48f && Math.abs(y - cy('1')) < cell * .48f
                && Math.hypot(x - cx('g'), y - cy('1')) > cell * .42f ? 0xdde6ea : null);
        assertTrue(ArrowGuard.changed(clean, lifted, REGION, ARROW));
        assertTrue(ArrowGuard.changed(null, board(null), REGION, ARROW));
    }
}
