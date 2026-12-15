package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.zip.GZIPInputStream;
import org.junit.Test;

/**
 * Screen size and shape: phones of other resolutions, tablets and landscape. The phone screenshot
 * is scaled (bilinear, as a display would) and centred on frames of other shapes.
 */
public class BoardVisionScaleTest {
    private static final String E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR";
    private static final int BACKGROUND = 0x131f24;

    private BoardVision vision() throws Exception {
        File file = new File("src/main/assets/pieces.bin");
        if (!file.exists()) file = new File("app/src/main/assets/pieces.bin");
        return new BoardVision(new FileInputStream(file));
    }

    private int[] load(String name, int[] size) throws Exception {
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(getClass().getResourceAsStream("/" + name + ".rgb.gz")))) {
            size[0] = input.readInt();
            size[1] = input.readInt();
            byte[] bytes = new byte[size[0] * size[1] * 3];
            input.readFully(bytes);
            int[] pixels = new int[size[0] * size[1]];
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = (bytes[i * 3] & 255) << 16 | (bytes[i * 3 + 1] & 255) << 8 | bytes[i * 3 + 2] & 255;
            }
            return pixels;
        }
    }

    /** The source scaled by {@code scale} and centred on a width × height frame of background. */
    private static BoardVision.Frame placed(int[] source, int sourceWidth, int sourceHeight, double scale, int width, int height) {
        int scaledWidth = (int) Math.round(sourceWidth * scale), scaledHeight = (int) Math.round(sourceHeight * scale);
        int left = (width - scaledWidth) / 2, top = (height - scaledHeight) / 2;
        int[] pixels = new int[width * height];
        java.util.Arrays.fill(pixels, BACKGROUND);
        for (int y = Math.max(0, top); y < Math.min(height, top + scaledHeight); y++) {
            for (int x = Math.max(0, left); x < Math.min(width, left + scaledWidth); x++) {
                double sx = (x - left + 0.5) / scale - 0.5, sy = (y - top + 0.5) / scale - 0.5;
                int x0 = Math.max(0, (int) Math.floor(sx)), y0 = Math.max(0, (int) Math.floor(sy));
                int x1 = Math.min(sourceWidth - 1, x0 + 1), y1 = Math.min(sourceHeight - 1, y0 + 1);
                double fx = Math.min(1, Math.max(0, sx - x0)), fy = Math.min(1, Math.max(0, sy - y0));
                int color = 0;
                for (int shift = 16; shift >= 0; shift -= 8) {
                    double value = (source[y0 * sourceWidth + x0] >> shift & 255) * (1 - fx) * (1 - fy)
                            + (source[y0 * sourceWidth + x1] >> shift & 255) * fx * (1 - fy)
                            + (source[y1 * sourceWidth + x0] >> shift & 255) * (1 - fx) * fy
                            + (source[y1 * sourceWidth + x1] >> shift & 255) * fx * fy;
                    color |= (int) Math.round(value) << shift;
                }
                pixels[y * width + x] = color;
            }
        }
        return new BoardVision.Frame() {
            public int width() { return width; }
            public int height() { return height; }
            public int rgb(int x, int y) { return pixels[y * width + x]; }
        };
    }

    @Test public void readsTheBoardOnOtherScreenSizesAndShapes() throws Exception {
        int[] size = new int[2];
        int[] phone = load("duo-black-e4", size);
        int width = size[0], height = size[1];
        // {scale, frame width, frame height}: a small phone, a QHD phone, a tablet, landscape.
        double[][] screens = {
            {0.67, (int) Math.round(width * 0.67), (int) Math.round(height * 0.67)},
            {1.33, (int) Math.round(width * 1.33), (int) Math.round(height * 1.33)},
            {1.0, width + 800, height},
            {0.45, height, width},
        };
        for (double[] screen : screens) {
            BoardVision.Observation seen = vision().read(placed(phone, width, height, screen[0], (int) screen[1], (int) screen[2]));
            String label = "scale " + screen[0] + " on " + (int) screen[1] + "x" + (int) screen[2];
            assertNotNull(label, seen);
            assertEquals(label, E4, seen.placement(false));
        }
    }
}
