package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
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
    private java.util.List<Coach.LineMove> line = java.util.List.of();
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
        update(board, tip, whiteBottom, fromOnly, java.util.List.of());
    }

    /** As above, with the hint's numbered moves ahead (Settings → Arrows ahead); one move draws no numbers. */
    void update(BoardVision.Observation board, MoveTip.Tip tip, boolean whiteBottom, boolean fromOnly, java.util.List<Coach.LineMove> line) {
        this.line = line == null ? java.util.List.of() : line;
        this.fromOnly = fromOnly;
        this.board = board;
        this.move = tip == null ? null : tip.move();
        this.capture = tip != null && tip.capture();
        this.whiteBottom = whiteBottom;
        invalidate();
    }

    /**
     * While the opponent thinks: only the line ahead, every move numbered from 1 (their likely reply
     * first, red and dashed), with no target square or ring. An empty line hides it.
     */
    void waiting(BoardVision.Observation board, boolean whiteBottom, java.util.List<Coach.LineMove> line) {
        this.line = line == null ? java.util.List.of() : line;
        this.fromOnly = false;
        this.board = line == null || line.isEmpty() ? null : board;
        this.move = null;
        this.capture = false;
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

    /** Settings → Eval bar: White's share from 0 to 1 and its words ("+1.2", "M3"), or null for none. */
    private Float evalShare;
    private String evalText;
    private BoardVision.Observation evalBoard;

    void evalBar(BoardVision.Observation board, Float whiteShare, String text) {
        if (board == evalBoard && java.util.Objects.equals(whiteShare, evalShare) && java.util.Objects.equals(text, evalText)) return;
        evalBoard = board;
        evalShare = whiteShare;
        evalText = text;
        if (whiteShare == null) shownShare = null;
        else if (shownShare == null) shownShare = whiteShare;
        invalidate();
    }
    /** The share drawn now: it slides toward evalShare rather than jumping. */
    private Float shownShare;

    /** White's share of the bar for a score from White's side: about 0.9 at +4 pawns, as Lichess draws it. */
    static float whiteShare(StockfishEngine.Score white) {
        if (white == null) return .5f;
        if (white.isMate()) return white.mate() > 0 ? 1f : white.mate() < 0 ? 0f : .5f;
        double cp = Math.max(-1000, Math.min(1000, white.cp()));
        return (float) (1 / (1 + Math.exp(-0.00368208 * cp)));
    }

    static String evalWords(StockfishEngine.Score white) {
        if (white == null) return "";
        if (white.isMate()) return "M" + Math.abs(white.mate());
        return String.format(java.util.Locale.ROOT, "%+.1f", white.cp() / 100.0);
    }

    private void drawEvalBar(Canvas canvas) {
        if (evalBoard == null || evalShare == null) return;
        float height = Math.max(Ui.dp(getContext(), 10), evalBoard.size() / 34f);
        float left = evalBoard.left() - location[0], right = left + evalBoard.size();
        float bottom = evalBoard.top() - location[1] - Ui.dp(getContext(), 3), top = bottom - height;
        if (top < 0) return; // no room above the board
        float target = evalShare, now = shownShare == null ? target : shownShare;
        // Ease about a sixth of the way each frame: a smooth slide of a few hundred milliseconds.
        now = Math.abs(target - now) < .002f ? target : now + (target - now) * .16f;
        shownShare = now;
        if (now != target) postInvalidateOnAnimation();
        float split = left + (right - left) * now;
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        paint.setColor(0xff302e2b);
        canvas.drawRect(left, top, right, bottom, paint);
        paint.setColor(0xfff0f0f0);
        canvas.drawRect(left, top, split, bottom, paint);
        if (evalText != null && !evalText.isEmpty()) {
            labelPaint.setStyle(Paint.Style.FILL);
            labelPaint.setTypeface(Ui.weight(800));
            labelPaint.setTextSize(height * .8f);
            boolean whiteAhead = now >= .5f;
            labelPaint.setTextAlign(whiteAhead ? Paint.Align.LEFT : Paint.Align.RIGHT);
            labelPaint.setColor(whiteAhead ? 0xff302e2b : 0xfff0f0f0);
            canvas.drawText(evalText, whiteAhead ? left + height * .3f : right - height * .3f, bottom - height * .2f, labelPaint);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        getLocationOnScreen(location);
        drawEvalBar(canvas);
        for (BoardLabels.Dot dot : dots) {
            labelPaint.setStyle(Paint.Style.FILL);
            labelPaint.setColor(dot.mine() ? Ui.dotMine : Ui.dotTheirs);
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
        if (board != null && move == null && !line.isEmpty()) { drawWaiting(canvas); return; }
        if (board == null || move == null || move.length() < 4) return;
        float cell = board.size() / 8f;
        float startX = x(move.charAt(0), cell) - location[0];
        float startY = y(move.charAt(1), cell) - location[1];
        float endX = x(move.charAt(2), cell) - location[0];
        float endY = y(move.charAt(3), cell) - location[1];
        if (fromOnly) {
            paint.setColor(Ui.moveMine);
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

        int color = capture ? Ui.moveCapture : Ui.moveMine;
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

        // Each numbered move's disc, placed in move order so that discs never cover one another.
        float[][] segments = new float[line.size()][];
        for (int i = 0; i < line.size(); i++) {
            String uci = line.get(i).uci();
            segments[i] = new float[]{x(uci.charAt(0), cell) - location[0], y(uci.charAt(1), cell) - location[1],
                    x(uci.charAt(2), cell) - location[0], y(uci.charAt(3), cell) - location[1]};
        }
        float[][] discs = discSpots(segments, cell);
        // The moves after the best one, last first so the best is drawn on top: green the player's,
        // red and dashed the opponent's, so they stand apart without telling red from green.
        boolean numbered = line.size() > 1;
        for (int i = line.size() - 1; i >= 1; i--) {
            Coach.LineMove next = line.get(i);
            float[] s = segments[i];
            int tint = next.mine() ? (next.capture() ? Ui.moveCapture : Ui.moveMine) : Ui.moveTheirs;
            int alpha = Math.round(255 * Math.max(.55f, 1 - (next.n() - 1) * .1f));
            drawArrow(canvas, s[0], s[1], s[2], s[3], cell, tint, .09f, alpha, next.n(), discs[i], !next.mine());
        }
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(cell * .12f);
        canvas.drawCircle(startX, startY, cell * .25f, paint);
        drawArrow(canvas, startX, startY, endX, endY, cell, color, .12f, 255, numbered ? 1 : 0, numbered ? discs[0] : null, false);
    }

    /** Where along a shaft a number disc may sit, the preferred spot first. Same as hintline.js. */
    static final float[] DISC_SPOTS = {.38f, .62f, .25f, .75f, .5f};
    /** A disc's radius, in cells. */
    static final float DISC_RADIUS = .17f;

    /**
     * The centre {x, y} of each numbered arrow's disc, in move order, for segments {sx, sy, ex, ey}.
     * Each disc takes the first spot along its shaft that clears the discs placed before it; when
     * none is clear, the one furthest from them. Same as discSpots in hintline.js.
     */
    static float[][] discSpots(float[][] segments, float cell) {
        float[][] placed = new float[segments.length][];
        float clearance = cell * (DISC_RADIUS * 2 + .04f);
        for (int i = 0; i < segments.length; i++) {
            float[] s = segments[i];
            float[] best = null;
            double bestGap = -1;
            for (float t : DISC_SPOTS) {
                float x = s[0] + (s[2] - s[0]) * t, y = s[1] + (s[3] - s[1]) * t;
                double gap = Double.POSITIVE_INFINITY;
                for (int j = 0; j < i; j++) gap = Math.min(gap, Math.hypot(placed[j][0] - x, placed[j][1] - y));
                if (gap >= clearance) { best = new float[]{x, y}; break; }
                if (gap > bestGap) { bestGap = gap; best = new float[]{x, y}; }
            }
            placed[i] = best;
        }
        return placed;
    }

    /** A shaft and a head, dashed when {@code dashed}, and the move's number in a disc at {@code disc} when n > 0. */
    private void drawArrow(Canvas canvas, float startX, float startY, float endX, float endY, float cell, int color, float width, int alpha, int n,
                           float[] disc, boolean dashed) {
        float length = (float) Math.hypot(endX - startX, endY - startY);
        if (length < 1) return;
        float ux = (endX - startX) / length;
        float uy = (endY - startY) / length;
        float head = cell * (width >= .12f ? .35f : .3f);
        paint.setColor(color);
        paint.setAlpha(alpha);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(cell * width);
        if (dashed) paint.setPathEffect(new DashPathEffect(new float[]{cell * .14f, cell * .22f}, 0));
        canvas.drawLine(startX + ux * cell * .25f, startY + uy * cell * .25f,
                endX - ux * head * .6f, endY - uy * head * .6f, paint);
        paint.setPathEffect(null);
        triangle.reset();
        triangle.moveTo(endX, endY);
        triangle.lineTo(endX - ux * head - uy * head * .55f, endY - uy * head + ux * head * .55f);
        triangle.lineTo(endX - ux * head + uy * head * .55f, endY - uy * head - ux * head * .55f);
        triangle.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(triangle, paint);
        if (n <= 0) return;
        float bx = disc != null ? disc[0] : startX + (endX - startX) * DISC_SPOTS[0];
        float by = disc != null ? disc[1] : startY + (endY - startY) * DISC_SPOTS[0];
        paint.setAlpha(255);
        paint.setColor(0xff131f24);
        canvas.drawCircle(bx, by, cell * DISC_RADIUS, paint);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(cell * .04f);
        canvas.drawCircle(bx, by, cell * DISC_RADIUS, paint);
        labelPaint.setStyle(Paint.Style.FILL);
        labelPaint.setColor(0xffffffff);
        labelPaint.setTypeface(Ui.weight(800));
        labelPaint.setTextSize(cell * .22f);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics metrics = labelPaint.getFontMetrics();
        canvas.drawText(String.valueOf(n), bx, by - (metrics.ascent + metrics.descent) / 2, labelPaint);
    }

    private void drawWaiting(Canvas canvas) {
        float cell = board.size() / 8f;
        float[][] segments = new float[line.size()][];
        for (int i = 0; i < line.size(); i++) {
            String uci = line.get(i).uci();
            segments[i] = new float[]{x(uci.charAt(0), cell) - location[0], y(uci.charAt(1), cell) - location[1],
                    x(uci.charAt(2), cell) - location[0], y(uci.charAt(3), cell) - location[1]};
        }
        float[][] discs = discSpots(segments, cell);
        for (int i = line.size() - 1; i >= 0; i--) {
            Coach.LineMove next = line.get(i);
            float[] s = segments[i];
            int tint = next.mine() ? (next.capture() ? Ui.moveCapture : Ui.moveMine) : Ui.moveTheirs;
            int alpha = Math.round(255 * Math.max(.55f, 1 - (next.n() - 1) * .1f));
            drawArrow(canvas, s[0], s[1], s[2], s[3], cell, tint, i == 0 ? .11f : .09f, alpha, next.n(), discs[i], !next.mine());
        }
    }

    private float x(char file, float cell) { return board.left() + ((whiteBottom ? file - 'a' : 'h' - file) + .5f) * cell; }
    private float y(char rank, float cell) { return board.top() + ((whiteBottom ? '8' - rank : rank - '1') + .5f) * cell; }
}
