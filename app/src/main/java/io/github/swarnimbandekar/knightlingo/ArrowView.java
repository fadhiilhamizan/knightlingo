package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

final class ArrowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private final int[] location = new int[2];
    private BoardVision.Observation board;
    private String move;
    private boolean whiteBottom;
    private boolean capture;
    /** A step-by-step hint's first step: only the piece to move is ringed. */
    private boolean fromOnly;
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private BoardVision.Observation labelBoard;
    private boolean labelWhiteBottom;
    /** Settings → Loose pieces: dots in screen coordinates; empty when off. */
    private java.util.List<BoardLabels.Dot> dots = java.util.List.of();

    ArrowView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void update(BoardVision.Observation board, MoveTip.Tip tip, boolean whiteBottom) { update(board, tip, whiteBottom, false); }

    void update(BoardVision.Observation board, MoveTip.Tip tip, boolean whiteBottom, boolean fromOnly) {
        this.fromOnly = fromOnly;
        this.board = board;
        this.move = tip == null ? null : tip.move();
        this.capture = tip != null && tip.capture();
        this.whiteBottom = whiteBottom;
        invalidate();
    }

    /** Shows a–h and 1–8 on this board (screen coordinates), or hides them with null. */
    void labels(BoardVision.Observation board, boolean whiteBottom) {
        boolean same = board == null ? labelBoard == null : labelBoard != null && labelWhiteBottom == whiteBottom
                && board.left() == labelBoard.left() && board.top() == labelBoard.top() && board.size() == labelBoard.size();
        if (same) return;
        labelBoard = board;
        labelWhiteBottom = whiteBottom;
        invalidate();
    }

    /** Shows the loose-piece dots (screen coordinates), or none with an empty list. */
    void dots(java.util.List<BoardLabels.Dot> dots) {
        if (dots.equals(this.dots)) return;
        this.dots = dots;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        getLocationOnScreen(location);
        for (BoardLabels.Dot dot : dots) {
            labelPaint.setStyle(Paint.Style.FILL);
            labelPaint.setColor(dot.mine() ? Ui.RED : Ui.YELLOW);
            canvas.drawCircle(dot.x() - location[0], dot.y() - location[1], dot.radius(), labelPaint);
            labelPaint.setStyle(Paint.Style.STROKE);
            labelPaint.setStrokeWidth(dot.radius() * .3f);
            labelPaint.setColor(0x99000000);
            canvas.drawCircle(dot.x() - location[0], dot.y() - location[1], dot.radius(), labelPaint);
        }
        if (labelBoard != null) {
            labelPaint.setTypeface(Ui.weight(800));
            labelPaint.setTextAlign(Paint.Align.LEFT);
            for (BoardLabels.Label label : BoardLabels.labels(labelBoard.left(), labelBoard.top(), labelBoard.size(), labelWhiteBottom)) {
                labelPaint.setTextSize(label.size());
                labelPaint.setStyle(Paint.Style.STROKE);
                labelPaint.setStrokeWidth(label.size() * .16f);
                labelPaint.setColor(0xa6000000);
                canvas.drawText(label.text(), label.x() - location[0], label.y() - location[1], labelPaint);
                labelPaint.setStyle(Paint.Style.FILL);
                labelPaint.setColor(0xffffffff);
                canvas.drawText(label.text(), label.x() - location[0], label.y() - location[1], labelPaint);
            }
        }
        if (board == null || move == null || move.length() < 4) return;
        float cell = board.size() / 8f;
        float startX = x(move.charAt(0), cell) - location[0];
        float startY = y(move.charAt(1), cell) - location[1];
        float endX = x(move.charAt(2), cell) - location[0];
        float endY = y(move.charAt(3), cell) - location[1];
        if (fromOnly) {
            paint.setColor(Ui.GREEN);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(64);
            canvas.drawCircle(startX, startY, cell * .42f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(cell * .08f);
            paint.setAlpha(220);
            canvas.drawCircle(startX, startY, cell * .42f, paint);
            return;
        }
        float length = (float) Math.hypot(endX - startX, endY - startY);
        if (length < 1) return;
        float ux = (endX - startX) / length;
        float uy = (endY - startY) / length;
        float head = cell * .35f;

        int color = capture ? Ui.CAPTURE : Ui.GREEN;
        float inset = cell * .025f;
        float half = cell / 2f - inset;
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(90);
        canvas.drawRoundRect(endX - half, endY - half, endX + half, endY + half,
                cell * .06f, cell * .06f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(cell * .025f);
        paint.setAlpha(190);
        canvas.drawRoundRect(endX - half, endY - half, endX + half, endY + half,
                cell * .06f, cell * .06f, paint);

        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(cell * .12f);
        canvas.drawCircle(startX, startY, cell * .25f, paint);
        canvas.drawLine(startX + ux * cell * .25f, startY + uy * cell * .25f,
                endX - ux * head * .6f, endY - uy * head * .6f, paint);
        triangle.reset();
        triangle.moveTo(endX, endY);
        triangle.lineTo(endX - ux * head - uy * head * .55f, endY - uy * head + ux * head * .55f);
        triangle.lineTo(endX - ux * head + uy * head * .55f, endY - uy * head - ux * head * .55f);
        triangle.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(triangle, paint);

    }

    private float x(char file, float cell) { return board.left() + ((whiteBottom ? file - 'a' : 'h' - file) + .5f) * cell; }
    private float y(char rank, float cell) { return board.top() + ((whiteBottom ? '8' - rank : rank - '1') + .5f) * cell; }
}
