package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;

/**
 * Board coordinates: Duolingo's board has no letters or numbers, so the squares named in hints
 * ("the knight on f3") could not be found. a–h go along the bottom row and 1–8 down the left
 * column, turned with the board. Same layout as extension/src/coords.js (RANK_BOX, FILE_BOX).
 *
 * <p>On Android 13 the capture holds the whole display, labels included, and labels inside the
 * squares spoil the board reading. {@link #masked} hides them from vision: each label box reads as
 * the pixels just beside it in the same square, which is that square's own colour (or its tint).
 */
final class BoardLabels {
    private BoardLabels() {}

    /** Where a label sits inside its square, as fractions of a square: {x, y, width, height}. */
    static final float[] RANK_BOX = {0.05f, 0.05f, 0.19f, 0.22f};
    static final float[] FILE_BOX = {0.74f, 0.68f, 0.19f, 0.24f};
    /** Settings → Loose pieces: the dot in a square's top-right corner (extension/src/markers.js MARK_BOX). */
    static final float[] MARK_BOX = {0.76f, 0.05f, 0.18f, 0.18f};
    /** Where, across the square, a masked box takes its colour from: beside the box, in the same square. */
    private static final float RANK_FILL_X = 0.025f, FILE_FILL_X = 0.965f;

    record Label(String text, float x, float y, float size) {}

    /** A rectangle, and the x its pixels are read from instead. */
    record Box(float left, float top, float right, float bottom, float fillX) {}

    /** The labels for a board on screen: text, its left edge and baseline, and its size. */
    static List<Label> labels(float left, float top, float size, boolean whiteBottom) {
        float cell = size / 8f, text = cell * 0.2f;
        List<Label> labels = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String file = String.valueOf("abcdefgh".charAt(whiteBottom ? i : 7 - i));
            String rank = String.valueOf(whiteBottom ? 8 - i : i + 1);
            labels.add(new Label(file, left + (i + FILE_BOX[0] + FILE_BOX[2] * 0.2f) * cell, top + (7 + FILE_BOX[1] + FILE_BOX[3] * 0.82f) * cell, text));
            labels.add(new Label(rank, left + (RANK_BOX[0] + RANK_BOX[2] * 0.2f) * cell, top + (i + RANK_BOX[1] + RANK_BOX[3] * 0.82f) * cell, text));
        }
        return labels;
    }

    /** The 16 label boxes of a board, in the same coordinates as the board, with a margin for anti-aliasing. */
    static List<Box> boxes(float left, float top, float size, float margin) {
        float cell = size / 8f;
        List<Box> boxes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            float fx = left + (i + FILE_BOX[0]) * cell, fy = top + (7 + FILE_BOX[1]) * cell;
            boxes.add(new Box(fx - margin, fy - margin, fx + FILE_BOX[2] * cell + margin, fy + FILE_BOX[3] * cell + margin, left + (i + FILE_FILL_X) * cell));
            float rx = left + RANK_BOX[0] * cell, ry = top + (i + RANK_BOX[1]) * cell;
            boxes.add(new Box(rx - margin, ry - margin, rx + RANK_BOX[2] * cell + margin, ry + RANK_BOX[3] * cell + margin, left + RANK_FILL_X * cell));
        }
        return boxes;
    }

    /** A loose-piece dot to draw: its centre and radius in the board's coordinates, and whether it is the player's piece. */
    record Dot(float x, float y, float radius, boolean mine) {}

    /** The dots for the given squares ("e4") of a board; {@code mine} tells the player's pieces apart. */
    static List<Dot> dots(float left, float top, float size, boolean whiteBottom, List<String> squares, List<Boolean> mine) {
        float cell = size / 8f;
        List<Dot> dots = new ArrayList<>();
        for (int i = 0; i < squares.size(); i++) {
            int file = squares.get(i).charAt(0) - 'a', rank = squares.get(i).charAt(1) - '1';
            int column = whiteBottom ? file : 7 - file, row = whiteBottom ? 7 - rank : rank;
            dots.add(new Dot(left + (column + MARK_BOX[0] + MARK_BOX[2] / 2) * cell, top + (row + MARK_BOX[1] + MARK_BOX[3] / 2) * cell,
                    cell * MARK_BOX[2] * .42f, mine.get(i)));
        }
        return dots;
    }

    /** The dot boxes of the given squares, with a margin, read from the square's right edge. */
    static List<Box> markBoxes(float left, float top, float size, boolean whiteBottom, List<String> squares, float margin) {
        float cell = size / 8f;
        List<Box> boxes = new ArrayList<>();
        for (String square : squares) {
            int file = square.charAt(0) - 'a', rank = square.charAt(1) - '1';
            int column = whiteBottom ? file : 7 - file, row = whiteBottom ? 7 - rank : rank;
            float x = left + (column + MARK_BOX[0]) * cell, y = top + (row + MARK_BOX[1]) * cell;
            boxes.add(new Box(x - margin, y - margin, x + MARK_BOX[2] * cell + margin, y + MARK_BOX[3] * cell + margin, left + (column + FILE_FILL_X) * cell));
        }
        return boxes;
    }

    /** The frame with every box read from beside it, so the labels drawn there are not seen. */
    static BoardVision.Frame masked(BoardVision.Frame frame, List<Box> boxes) {
        if (boxes == null || boxes.isEmpty()) return frame;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -1, maxY = -1;
        for (Box box : boxes) {
            minX = Math.min(minX, box.left()); minY = Math.min(minY, box.top());
            maxX = Math.max(maxX, box.right()); maxY = Math.max(maxY, box.bottom());
        }
        final float x0 = minX, y0 = minY, x1 = maxX, y1 = maxY;
        return new BoardVision.Frame() {
            public int width() { return frame.width(); }
            public int height() { return frame.height(); }
            public int rgb(int x, int y) {
                if (x >= x0 && x <= x1 && y >= y0 && y <= y1) {
                    for (Box box : boxes) {
                        if (x >= box.left() && x <= box.right() && y >= box.top() && y <= box.bottom()) {
                            int fill = Math.max(0, Math.min(frame.width() - 1, Math.round(box.fillX())));
                            return frame.rgb(fill, y);
                        }
                    }
                }
                return frame.rgb(x, y);
            }
        };
    }
}
