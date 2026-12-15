package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.List;
import java.util.zip.GZIPInputStream;
import org.junit.Test;

/** Coordinate labels: where they go, and that Android 13's whole-display capture still reads through them. */
public class BoardLabelsTest {
    private static final String E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR";

    private BoardVision vision() throws Exception {
        File file = new File("src/main/assets/pieces.bin");
        if (!file.exists()) file = new File("app/src/main/assets/pieces.bin");
        return new BoardVision(new FileInputStream(file));
    }

    @Test public void labelsFollowTheBoardsTurn() {
        List<BoardLabels.Label> white = BoardLabels.labels(0, 0, 800, true);
        assertEquals("a", white.get(0).text());
        assertEquals("8", white.get(1).text());
        assertEquals("h", white.get(14).text());
        assertEquals("1", white.get(15).text());
        List<BoardLabels.Label> black = BoardLabels.labels(0, 0, 800, false);
        assertEquals("h", black.get(0).text());
        assertEquals("1", black.get(1).text());
        // The file letter sits in the bottom row, the rank number in the left column.
        assertTrue(white.get(0).y() > 700 && white.get(1).x() < 100);
    }

    @Test public void theBoardIsStillReadWithLabelsDrawnOnIt() throws Exception {
        int width, height;
        int[] pixels;
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(getClass().getResourceAsStream("/duo-black-e4.rgb.gz")))) {
            width = input.readInt();
            height = input.readInt();
            byte[] bytes = new byte[width * height * 3];
            input.readFully(bytes);
            pixels = new int[width * height];
            for (int i = 0; i < pixels.length; i++) pixels[i] = (bytes[i * 3] & 255) << 16 | (bytes[i * 3 + 1] & 255) << 8 | bytes[i * 3 + 2] & 255;
        }
        final int w = width, h = height;
        final int[] image = pixels;
        BoardVision.Frame clean = new BoardVision.Frame() {
            public int width() { return w; }
            public int height() { return h; }
            public int rgb(int x, int y) { return image[y * w + x]; }
        };
        BoardVision.Observation board = vision().read(clean);
        assertNotNull(board);
        // Paint every label box as a bold white glyph, the worst case for reading.
        int[] labelled = image.clone();
        for (BoardLabels.Box box : BoardLabels.boxes(board.left(), board.top(), board.size(), 0)) {
            for (int y = Math.round(box.top()); y < Math.round(box.bottom()); y++) {
                for (int x = Math.round(box.left()); x < Math.round(box.right()); x++) {
                    float u = (x - box.left()) / (box.right() - box.left()), v = (y - box.top()) / (box.bottom() - box.top());
                    if (u < .25f || u > .75f || v < .2f || v > .8f || Math.abs(v - .5f) < .1f) labelled[y * w + x] = 0xffffff;
                }
            }
        }
        BoardVision.Frame drawn = new BoardVision.Frame() {
            public int width() { return w; }
            public int height() { return h; }
            public int rgb(int x, int y) { return labelled[y * w + x]; }
        };
        BoardVision.Observation masked = vision().read(BoardLabels.masked(drawn, BoardLabels.boxes(board.left(), board.top(), board.size(), 2)));
        assertNotNull(masked);
        assertEquals(E4, masked.placement(false));
        assertTrue(masked.certain());
        assertEquals(board.highlight(), masked.highlight());
    }

    @Test public void theBoardIsStillReadWithLooseDotsOnEveryPiece() throws Exception {
        int width, height;
        int[] pixels;
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(getClass().getResourceAsStream("/duo-black-e4.rgb.gz")))) {
            width = input.readInt();
            height = input.readInt();
            byte[] bytes = new byte[width * height * 3];
            input.readFully(bytes);
            pixels = new int[width * height];
            for (int i = 0; i < pixels.length; i++) pixels[i] = (bytes[i * 3] & 255) << 16 | (bytes[i * 3 + 1] & 255) << 8 | bytes[i * 3 + 2] & 255;
        }
        final int w = width, h = height;
        final int[] image = pixels;
        BoardVision.Frame clean = new BoardVision.Frame() {
            public int width() { return w; }
            public int height() { return h; }
            public int rgb(int x, int y) { return image[y * w + x]; }
        };
        BoardVision.Observation board = vision().read(clean);
        // A dot on every occupied square (32), the worst case.
        java.util.List<String> squares = new java.util.ArrayList<>();
        java.util.List<Boolean> mine = new java.util.ArrayList<>();
        for (char file = 'a'; file <= 'h'; file++) for (char rank : new char[]{'1', '2', '7', '8'}) { squares.add("" + file + rank); mine.add(rank < '3'); }
        int[] dotted = image.clone();
        for (BoardLabels.Dot dot : BoardLabels.dots(board.left(), board.top(), board.size(), false, squares, mine)) {
            for (int y = (int) (dot.y() - dot.radius()); y <= dot.y() + dot.radius(); y++)
                for (int x = (int) (dot.x() - dot.radius()); x <= dot.x() + dot.radius(); x++)
                    if (Math.hypot(x - dot.x(), y - dot.y()) <= dot.radius()) dotted[y * w + x] = dot.mine() ? 0xff4b4b : 0xffc800;
        }
        BoardVision.Frame drawn = new BoardVision.Frame() {
            public int width() { return w; }
            public int height() { return h; }
            public int rgb(int x, int y) { return dotted[y * w + x]; }
        };
        BoardVision.Observation masked = vision().read(BoardLabels.masked(drawn,
                BoardLabels.markBoxes(board.left(), board.top(), board.size(), false, squares, 2)));
        assertNotNull(masked);
        assertEquals(E4, masked.placement(false));
        assertTrue(masked.certain());
        assertEquals(board.highlight(), masked.highlight());
    }
}
