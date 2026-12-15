package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.zip.GZIPInputStream;
import org.junit.Test;

/**
 * A frame from a Xiaomi phone with reading mode's paper texture on (the grain covers the whole
 * capture): the board is only found once the frame is smoothed.
 */
public class FrameNoiseTest {
    private static BoardVision vision() throws Exception {
        File file = new File("src/main/assets/pieces.bin");
        if (!file.exists()) file = new File("app/src/main/assets/pieces.bin");
        return new BoardVision(new FileInputStream(file));
    }

    private static BoardVision.Frame load(String name) throws Exception {
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(FrameNoiseTest.class.getResourceAsStream("/" + name)))) {
            int w = input.readInt(), h = input.readInt();
            byte[] bytes = new byte[w * h * 3];
            input.readFully(bytes);
            int[] pixels = new int[w * h];
            for (int i = 0; i < pixels.length; i++) pixels[i] = (bytes[i * 3] & 255) << 16 | (bytes[i * 3 + 1] & 255) << 8 | bytes[i * 3 + 2] & 255;
            return new BoardVision.Frame() {
                public int width() { return w; }
                public int height() { return h; }
                public int rgb(int x, int y) { return pixels[y * w + x]; }
            };
        }
    }

    @Test public void paperTextureIsSmoothedAway() throws Exception {
        BoardVision.Frame grainy = load("duo-paper-texture.rgb.gz");
        double noise = FrameNoise.estimate(grainy);
        System.out.println("noise=" + noise);
        assertTrue("noise " + noise, noise > FrameNoise.SMOOTH_ABOVE);
        BoardVision vision = vision();
        System.out.println("raw=" + vision.read(grainy) + " issue=" + vision.lastIssue);
        long started = System.nanoTime();
        BoardVision.Frame smooth = FrameNoise.smoothed(grainy, 2);
        System.out.println("smoothMs=" + (System.nanoTime() - started) / 1_000_000 + " noiseAfter=" + FrameNoise.estimate(smooth));
        BoardVision.Observation board = vision.read(smooth);
        assertNotNull(vision.lastIssue, board);
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR", board.placement(true));
    }

    /**
     * Duolingo's game review: the verdict panel covers half of the bottom rank and a red arrow
     * crosses the board. Black is at the bottom (Qh5 and Bc4 against ...Nf6, the blunder).
     */
    @Test public void reviewWithCoveredBottomRankIsRead() throws Exception {
        BoardVision vision = vision();
        BoardVision.Observation board = vision.read(load("duo-review-clipped.rgb.gz"));
        assertNotNull(vision.lastIssue, board);
        System.out.println("review top=" + board.top() + " size=" + board.size() + " uncertain=" + Long.bitCount(board.uncertain())
                + " issue=" + vision.lastIssue + " " + board.placement(false));
        assertTrue(board.matches("r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR", false));
        assertEquals(870, board.top(), 4);
        assertEquals(1080, board.size(), 4);
    }

    @Test public void cleanFramesAreLeftAlone() throws Exception {
        assertTrue(FrameNoise.estimate(load("duo-black-e4.rgb.gz")) <= FrameNoise.SMOOTH_ABOVE);
    }
}
