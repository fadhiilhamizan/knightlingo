package io.github.swarnimbandekar.knightlingo;

/**
 * Full-display capture (Android 13 has no "single app" sharing) also records our own hint arrow
 * on top of the board, which would spoil the board read. While an arrow is drawn, the board is
 * not read again; instead a grid of board pixels is compared, away from the arrow, with the last
 * clean frame. Only a real change (a move, a selection) makes the arrow step aside for one clean
 * read.
 */
final class ArrowGuard {
    /** Samples per board side. */
    static final int GRID = 40;
    /** Summed RGB difference above which a sample counts as changed. */
    private static final int PIXEL_DIFF = 60;
    /** Changed samples needed to call the board changed; a moved piece changes dozens. */
    private static final int CHANGED_SAMPLES = 4;

    /** The arrow as drawn, in screen pixels (the same board ArrowView draws on). */
    record Shown(int left, int top, int size, String move, boolean whiteBottom) {
        float cell() { return size / 8f; }
        float x(char file) { return left + ((whiteBottom ? file - 'a' : 'h' - file) + .5f) * cell(); }
        float y(char rank) { return top + ((whiteBottom ? '8' - rank : rank - '1') + .5f) * cell(); }
    }

    /** Where the board lies in the frame, and how frame pixels map to screen pixels. */
    record Region(int left, int top, int size, float scale, int offset) {
        float frameX(int i) { return left + (i + .5f) * size / GRID; }
        float frameY(int j) { return top + (j + .5f) * size / GRID; }
    }

    private ArrowGuard() { }

    static int[] sample(BoardVision.Frame frame, Region region) {
        int[] samples = new int[GRID * GRID];
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                int x = Math.min(frame.width() - 1, Math.max(0, Math.round(region.frameX(i))));
                int y = Math.min(frame.height() - 1, Math.max(0, Math.round(region.frameY(j))));
                samples[j * GRID + i] = frame.rgb(x, y);
            }
        }
        return samples;
    }

    /** True when the screen point may be painted by the arrow (with a margin for anti-aliasing). */
    static boolean masked(Shown shown, float x, float y) {
        if (shown == null || shown.move() == null || shown.move().length() < 4) return false;
        String move = shown.move();
        float cell = shown.cell();
        float startX = shown.x(move.charAt(0)), startY = shown.y(move.charAt(1));
        float endX = shown.x(move.charAt(2)), endY = shown.y(move.charAt(3));
        // Target square: tinted fill, outline and arrow head.
        if (Math.abs(x - endX) <= cell * .56f && Math.abs(y - endY) <= cell * .56f) return true;
        // Ring around the moving piece.
        if (Math.hypot(x - startX, y - startY) <= cell * .40f) return true;
        // Shaft.
        return distanceToSegment(x, y, startX, startY, endX, endY) <= cell * .14f;
    }

    /** Whether the board changed since {@code clean}, ignoring everything the arrow covers. */
    static boolean changed(int[] clean, BoardVision.Frame frame, Region region, Shown shown) {
        if (clean == null || clean.length != GRID * GRID) return true;
        int[] now = sample(frame, region);
        int changed = 0;
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                float screenX = region.frameX(i) * region.scale();
                float screenY = region.frameY(j) * region.scale() + region.offset();
                if (masked(shown, screenX, screenY)) continue;
                int a = clean[j * GRID + i], b = now[j * GRID + i];
                int diff = Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
                        + Math.abs((a & 255) - (b & 255));
                if (diff > PIXEL_DIFF && ++changed >= CHANGED_SAMPLES) return true;
            }
        }
        return false;
    }

    private static double distanceToSegment(float x, float y, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float length = dx * dx + dy * dy;
        float t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / length));
        return Math.hypot(x - (ax + t * dx), y - (ay + t * dy));
    }
}
