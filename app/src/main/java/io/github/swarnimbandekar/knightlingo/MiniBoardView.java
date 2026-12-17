package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * A small diagram of a position with arrows, so a better move can be seen instead of read as
 * coordinates. Same look as extension/src/miniboard.js: the squares a move starts from are tinted in
 * its arrow's colour, and the coordinates sit along the edges.
 */
final class MiniBoardView extends View {
    private static final int LIGHT = Color.parseColor("#c9d6dd"), DARK = Color.parseColor("#7f98a4");
    private static final int INK = Color.parseColor("#1b2a31");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private CoachCards.Diagram diagram;
    private char[] squares; // index = rank * 8 + file from a1, '.' when empty

    MiniBoardView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(CoachCards.Diagram diagram) {
        this.diagram = diagram;
        squares = new char[64];
        java.util.Arrays.fill(squares, '.');
        String[] ranks = diagram.fen().split(" ")[0].split("/");
        for (int r = 0; r < 8; r++) {
            int file = 0;
            for (char c : ranks[r].toCharArray()) {
                if (Character.isDigit(c)) { file += c - '0'; continue; }
                squares[(7 - r) * 8 + file++] = c;
            }
        }
        invalidate();
    }

    /** The square under a point of this view ("e4"), for a puzzle board. */
    String squareAt(float px, float py) {
        if (diagram == null || getWidth() == 0) return null;
        float cell = getWidth() / 8f;
        int col = (int) (px / cell), row = (int) (py / cell);
        if (col < 0 || col > 7 || row < 0 || row > 7) return null;
        int file = diagram.whiteBottom() ? col : 7 - col, rank = diagram.whiteBottom() ? 7 - row : row;
        return "" + (char) ('a' + file) + (char) ('1' + rank);
    }

    static int color(String tone) {
        return switch (tone == null ? "" : tone) {
            case "green" -> Ui.moveMine;
            case "yellow" -> Ui.YELLOW;
            case "red" -> Ui.moveTheirs;
            case "blue" -> Ui.BLUE;
            case "purple" -> Ui.PURPLE;
            default -> Ui.SUBTLE;
        };
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(size, size); // always square, as wide as its slot
    }

    private float x(String square, float cell) {
        int file = square.charAt(0) - 'a';
        return (diagram.whiteBottom() ? file : 7 - file) * cell;
    }

    private float y(String square, float cell) {
        int rank = square.charAt(1) - '1';
        return (diagram.whiteBottom() ? 7 - rank : rank) * cell;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (diagram == null) return;
        float size = getWidth(), cell = size / 8f;
        canvas.save();
        path.reset();
        rect.set(0, 0, size, size);
        path.addRoundRect(rect, cell * .25f, cell * .25f, Path.Direction.CW);
        canvas.clipPath(path);
        paint.setStyle(Paint.Style.FILL);
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                paint.setColor((row + col) % 2 == 1 ? DARK : LIGHT);
                canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, paint);
            }
        }
        for (CoachCards.Arrow arrow : diagram.arrows()) {
            paint.setColor(color(arrow.tone()));
            paint.setAlpha(90);
            float left = x(arrow.from(), cell), top = y(arrow.from(), cell);
            canvas.drawRect(left, top, left + cell, top + cell, paint);
        }
        paint.setAlpha(255);
        if (diagram.selected() != null) {
            paint.setColor(Ui.BLUE);
            paint.setAlpha(140);
            float left = x(diagram.selected(), cell), top = y(diagram.selected(), cell);
            canvas.drawRect(left, top, left + cell, top + cell, paint);
            paint.setAlpha(255);
        }
        // Coordinates along the edges, small, for players who want to learn them.
        paint.setTypeface(Ui.weight(700));
        paint.setTextSize(cell * .24f);
        for (int i = 0; i < 8; i++) {
            char file = (char) (diagram.whiteBottom() ? 'a' + i : 'h' - i);
            int rank = diagram.whiteBottom() ? 8 - i : i + 1;
            paint.setColor((7 + i) % 2 == 0 ? DARK : LIGHT);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(String.valueOf(file), i * cell + cell - 2, size - 3, paint);
            paint.setColor(i % 2 == 0 ? DARK : LIGHT);
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(String.valueOf(rank), 2, i * cell + cell * .28f, paint);
        }
        paint.setTypeface(null);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(cell * .82f);
        for (int index = 0; index < 64; index++) {
            char piece = squares[index];
            if (piece == '.') continue;
            String square = "" + (char) ('a' + index % 8) + (char) ('1' + index / 8);
            float cx = x(square, cell) + cell / 2, base = y(square, cell) + cell * .8f;
            String glyph = glyph(piece) + "︎"; // text, never emoji, presentation
            boolean white = Character.isUpperCase(piece);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(cell * (white ? .08f : .05f));
            paint.setColor(white ? INK : Color.WHITE);
            canvas.drawText(glyph, cx, base, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(white ? Color.WHITE : INK);
            canvas.drawText(glyph, cx, base, paint);
        }
        for (CoachCards.Arrow arrow : diagram.arrows()) drawArrow(canvas, arrow, cell);
        canvas.restore();
    }

    private void drawArrow(Canvas canvas, CoachCards.Arrow arrow, float cell) {
        float x1 = x(arrow.from(), cell) + cell / 2, y1 = y(arrow.from(), cell) + cell / 2;
        float x2 = x(arrow.to(), cell) + cell / 2, y2 = y(arrow.to(), cell) + cell / 2;
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        if (length < 1) return;
        float ux = (x2 - x1) / length, uy = (y2 - y1) / length, head = cell * .42f;
        paint.setColor(color(arrow.tone()));
        paint.setAlpha(230);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(cell * .2f);
        canvas.drawLine(x1, y1, x2 - ux * head * .8f, y2 - uy * head * .8f, paint);
        path.reset();
        path.moveTo(x2, y2);
        path.lineTo(x2 - ux * head - uy * head * .55f, y2 - uy * head + ux * head * .55f);
        path.lineTo(x2 - ux * head + uy * head * .55f, y2 - uy * head - ux * head * .55f);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(path, paint);
        paint.setAlpha(255);
    }

    private static String glyph(char piece) {
        return switch (Character.toLowerCase(piece)) {
            case 'k' -> "♚";
            case 'q' -> "♛";
            case 'r' -> "♜";
            case 'b' -> "♝";
            case 'n' -> "♞";
            default -> "♟";
        };
    }
}
