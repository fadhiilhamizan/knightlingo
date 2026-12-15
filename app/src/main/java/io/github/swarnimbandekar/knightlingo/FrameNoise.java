package io.github.swarnimbandekar.knightlingo;

/**
 * Grain in the captured screen. Some phones lay a texture over the whole display (Xiaomi's
 * reading mode with its paper texture), and screen sharing records it: every pixel is off by up to
 * about ±12. The board reader expects flat squares, so a grainy frame is smoothed before reading.
 * No Android code, so it is unit tested on the PC.
 */
final class FrameNoise {
    private FrameNoise() {}

    /** Above this estimated noise (per channel) a frame is smoothed before it is read. */
    static final double SMOOTH_ABOVE = 2.5;

    /**
     * The typical difference between neighbouring pixels in flat areas, as a noise level: the
     * median of |green(x) - green(x+1)| over a grid of sample points. Edges are rare, so the median
     * ignores them; a clean frame scores about 0, a paper-textured one about 8.
     */
    static double estimate(BoardVision.Frame frame) {
        int w = frame.width(), h = frame.height();
        int[] counts = new int[256];
        int total = 0;
        for (int y = h / 20; y < h - h / 20; y += Math.max(1, h / 60)) {
            for (int x = 0; x + 1 < w; x += Math.max(1, w / 60)) {
                int a = frame.rgb(x, y) >> 8 & 255, b = frame.rgb(x + 1, y) >> 8 & 255;
                counts[Math.abs(a - b)]++;
                total++;
            }
        }
        int seen = 0;
        for (int d = 0; d < 256; d++) {
            seen += counts[d];
            if (seen * 2 >= total) return d;
        }
        return 0;
    }

    /** The frame averaged over (2r+1)×(2r+1) pixels, worked out once (running sums across, then down). */
    static BoardVision.Frame smoothed(BoardVision.Frame frame, int r) {
        int w = frame.width(), h = frame.height(), n = 2 * r + 1;
        int[][] channels = new int[3][w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = frame.rgb(x, y), at = y * w + x;
                channels[0][at] = p >> 16 & 255;
                channels[1][at] = p >> 8 & 255;
                channels[2][at] = p & 255;
            }
        }
        int[] out = new int[w * h];
        int[] across = new int[w * h];
        for (int c = 0; c < 3; c++) {
            int[] in = channels[c];
            for (int y = 0; y < h; y++) {
                int row = y * w, sum = 0;
                for (int i = -r; i <= r; i++) sum += in[row + clamp(i, w)];
                for (int x = 0; x < w; x++) {
                    across[row + x] = sum;
                    sum += in[row + clamp(x + r + 1, w)] - in[row + clamp(x - r, w)];
                }
            }
            for (int x = 0; x < w; x++) {
                int sum = 0;
                for (int i = -r; i <= r; i++) sum += across[clamp(i, h) * w + x];
                for (int y = 0; y < h; y++) {
                    out[y * w + x] |= (sum / (n * n)) << (16 - 8 * c);
                    sum += across[clamp(y + r + 1, h) * w + x] - across[clamp(y - r, h) * w + x];
                }
            }
        }
        return new BoardVision.Frame() {
            @Override public int width() { return w; }
            @Override public int height() { return h; }
            @Override public int rgb(int x, int y) { return out[y * w + x]; }
        };
    }

    private static int clamp(int value, int size) { return Math.max(0, Math.min(size - 1, value)); }
}
