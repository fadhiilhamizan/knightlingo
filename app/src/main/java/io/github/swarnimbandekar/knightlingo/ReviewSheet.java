package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The end-of-game review card, as in extension/src/review.js: accuracy, how the moves split over the
 * grades, the moves most worth studying (tap one for its board) and how the opponent played. Opens
 * below the dock when there is room, otherwise above it, never on top of it. Main thread only.
 */
final class ReviewSheet {
    private static final int WIDTH_DP = 296;
    private static final int SOFT = 0xffc4d0d6;
    private static final int TILE = 0x0dffffff;
    private final Context context;
    private final WindowManager windows;
    private final Supplier<Rect> anchor;
    private ScrollView root;

    ReviewSheet(Context context, WindowManager windows, Supplier<Rect> anchor) {
        this.context = context;
        this.windows = windows;
        this.anchor = anchor;
    }

    boolean visible() { return root != null && root.isAttachedToWindow(); }

    void hide() {
        if (visible()) windows.removeView(root);
        root = null;
    }

    /** True when the card lies over this screen point, so Auto-play must not tap there. */
    boolean covers(int x, int y) {
        if (!visible()) return false;
        int[] location = new int[2];
        root.getLocationOnScreen(location);
        return new Rect(location[0], location[1], location[0] + root.getWidth(), location[1] + root.getHeight()).contains(x, y);
    }

    /**
     * @param finished true when the game is over, false for a game still being played
     * @param title "Game review", or "Previous game" for the last finished one
     */
    void show(LearnSession.Finished review, boolean finished, String title) {
        hide();
        LinearLayout content = Ui.column(context);
        int pad = Ui.dp(context, 14);
        content.setPadding(pad, pad, pad, pad);
        content.addView(header(title, (finished ? "Game over" : "So far") + " · " + review.mine().total() + " of your moves graded"));
        Coach.Summary mine = review.mine();
        if (mine.accuracy() == null) {
            Ui.add(content, empty("No moves graded yet.\nTurn on 🎓 Learn and play your own moves."), 12);
        } else {
            addSummary(content, mine);
            Ui.add(content, section("Moves to learn from · tap to see the board"), 14);
            if (mine.worst().isEmpty()) Ui.add(content, empty("No real mistakes. Nicely played!"), 6);
            for (int i = 0; i < mine.worst().size(); i++) Ui.add(content, worstMove(mine.worst().get(i), i == 0), i == 0 ? 6 : 6);
        }
        addOpponent(content, review.opponent());

        Rect screen = windows.getMaximumWindowMetrics().getBounds();
        int width = Math.min(Ui.dp(context, WIDTH_DP), screen.width() - Ui.dp(context, 16));
        int margin = Ui.dp(context, 12), edge = Ui.dp(context, 8);
        int x = screen.width() - width - Ui.dp(context, 16), y = Ui.dp(context, 16), maxHeight = screen.height() - Ui.dp(context, 64);
        Rect dock = anchor.get();
        if (dock != null) {
            int below = screen.height() - dock.bottom - margin - Ui.dp(context, 48);
            int above = dock.top - margin - Ui.dp(context, 32);
            x = dock.left;
            if (below >= Ui.dp(context, 260) || below >= above) { y = dock.bottom + margin; maxHeight = below; }
            else { maxHeight = above; y = -1; }
        }
        x = Math.max(edge, Math.min(screen.width() - width - edge, x));

        root = new CappedScrollView(context, Math.max(Ui.dp(context, 160), maxHeight));
        GradientDrawable card = Ui.background(0xf5131f24, 18, context);
        card.setStroke(Ui.dp(context, 1), 0x24ffffff);
        root.setBackground(card);
        root.setClipToOutline(true);
        root.setVerticalScrollBarEnabled(false);
        root.addView(content);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | Ui.hiddenFromCapture(), PixelFormat.TRANSLUCENT);
        params.x = x;
        if (y >= 0) {
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.y = y;
        } else {
            // Above the dock: anchor the card's bottom edge just over it.
            params.gravity = Gravity.BOTTOM | Gravity.LEFT;
            params.y = screen.height() - dock.top + margin;
        }
        windows.addView(root, params);
    }

    private View header(String title, String subtitle) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.TOP);
        LinearLayout titles = Ui.column(context);
        titles.addView(Ui.text(context, title, 16, Ui.TEXT, true));
        titles.addView(Ui.text(context, subtitle, 12, Ui.MUTED, true));
        row.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = Ui.text(context, "✕", 16, Ui.MUTED, true);
        close.setPadding(Ui.dp(context, 10), Ui.dp(context, 2), Ui.dp(context, 4), Ui.dp(context, 6));
        close.setContentDescription("Close review");
        close.setOnClickListener(view -> hide());
        row.addView(close);
        return row;
    }

    private TextView section(String text) {
        TextView label = Ui.text(context, text.toUpperCase(Locale.ROOT), 11, Ui.MUTED, true);
        label.setLetterSpacing(.04f);
        return label;
    }

    private TextView empty(String text) {
        TextView view = Ui.text(context, text, 13, SOFT, true);
        int pad = Ui.dp(context, 10);
        view.setPadding(pad, pad, pad, pad);
        view.setBackground(Ui.background(TILE, 12, context));
        return view;
    }

    private static int color(Coach.Kind kind) {
        return switch (kind) {
            case BEST -> Ui.GREEN;
            case GOOD -> 0xff89e219;
            case INACCURACY -> Ui.YELLOW;
            case MISTAKE -> 0xffff9600;
            case BLUNDER -> Ui.RED;
        };
    }

    private void addSummary(LinearLayout content, Coach.Summary summary) {
        int accuracy = (int) Math.round(summary.accuracy());
        int tone = accuracy >= 80 ? Ui.GREEN : accuracy >= 60 ? Ui.YELLOW : Ui.RED;
        LinearLayout score = new LinearLayout(context);
        score.setGravity(Gravity.CENTER_VERTICAL);
        TextView big = Ui.text(context, accuracy + "%", 34, tone, true);
        big.setIncludeFontPadding(false);
        score.addView(big);
        TextView what = Ui.text(context, "accuracy\nagainst Stockfish", 12, Ui.MUTED, true);
        what.setLineSpacing(0, 1f);
        LinearLayout.LayoutParams whatParams = new LinearLayout.LayoutParams(-2, -2);
        whatParams.leftMargin = Ui.dp(context, 12);
        score.addView(what, whatParams);
        Ui.add(content, score, 14);

        LinearLayout split = new LinearLayout(context);
        split.setBackground(Ui.background(Ui.LINE, 99, context));
        split.setClipToOutline(true);
        for (Coach.Kind kind : Coach.Kind.values()) {
            int count = summary.counts().get(kind);
            if (count == 0) continue;
            View part = new View(context);
            part.setBackgroundColor(color(kind));
            split.addView(part, new LinearLayout.LayoutParams(0, -1, count));
        }
        LinearLayout.LayoutParams splitParams = new LinearLayout.LayoutParams(-1, Ui.dp(context, 8));
        splitParams.topMargin = Ui.dp(context, 10);
        content.addView(split, splitParams);

        LinearLayout counts = new LinearLayout(context);
        Coach.Kind[] kinds = Coach.Kind.values();
        for (int i = 0; i < kinds.length; i++) {
            LinearLayout cell = Ui.column(context);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6));
            cell.setBackground(Ui.background(TILE, 10, context));
            TextView value = Ui.text(context, String.valueOf(summary.counts().get(kinds[i])), 15, color(kinds[i]), true);
            value.setIncludeFontPadding(false);
            cell.addView(value);
            TextView name = Ui.text(context, kinds[i].label, 10, Ui.MUTED, true);
            name.setLineSpacing(0, 1f);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(name);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) params.leftMargin = Ui.dp(context, 4);
            counts.addView(cell, params);
        }
        Ui.add(content, counts, 10);
    }

    /** A dark tile with a coloured strip along its left edge, like the extension's move rows. */
    private Drawable stripTile(int strip) {
        GradientDrawable base = Ui.background(strip, 12, context);
        GradientDrawable face = Ui.background(0xff1a272d, 12, context);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{base, face});
        layers.setLayerInset(1, Ui.dp(context, 3), 0, 0, 0);
        return layers;
    }

    /** One of the worst moves; tapping it shows or hides its board. */
    private View worstMove(Coach.Entry move, boolean open) {
        LinearLayout box = Ui.column(context);
        int pad = Ui.dp(context, 10);
        box.setPadding(pad + Ui.dp(context, 3), Ui.dp(context, 8), pad, Ui.dp(context, 8));
        box.setBackground(stripTile(color(move.kind())));

        LinearLayout top = new LinearLayout(context);
        TextView name = Ui.text(context, (open ? "▾ " : "▸ ") + move.moveLabel() + " " + move.san(), 13, Ui.TEXT, true);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.text(context, move.kind().icon + " " + move.kind().label, 13, color(move.kind()), true));
        box.addView(top);
        String better = move.fen() != null ? Coach.moveWords(move.fen(), move.bestUci()) : move.bestSan();
        SpannableStringBuilder line = new SpannableStringBuilder("Better: ");
        int start = line.length();
        line.append(better);
        line.setSpan(new ForegroundColorSpan(Ui.GREEN), start, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.append(" · ").append(Coach.formatScore(move.before())).append(" → ").append(Coach.formatScore(move.after()));
        TextView betterView = Ui.text(context, "", 12, SOFT, true);
        betterView.setText(line);
        Ui.add(box, betterView, 2);

        CoachCards.Card card = CoachCards.verdict(move, null);
        LinearLayout detail = Ui.column(context);
        if (card.diagram() != null) {
            CardViews.show(detail, List.of(new CoachCards.Card(null, null, null, null, null, card.diagram(), card.legend(), List.of())), 236);
        }
        detail.setVisibility(open ? View.VISIBLE : View.GONE);
        box.addView(detail);
        box.setOnClickListener(view -> {
            boolean show = detail.getVisibility() != View.VISIBLE;
            detail.setVisibility(show ? View.VISIBLE : View.GONE);
            name.setText((show ? "▾ " : "▸ ") + move.moveLabel() + " " + move.san());
        });
        return box;
    }

    /** The opponent's accuracy and their biggest slip: where the player could have won something. */
    private void addOpponent(LinearLayout content, Coach.Summary opponent) {
        if (opponent == null || opponent.accuracy() == null) return;
        Ui.add(content, section("Opponent"), 14);
        int slips = opponent.counts().get(Coach.Kind.BLUNDER) + opponent.counts().get(Coach.Kind.MISTAKE);
        LinearLayout top = new LinearLayout(context);
        top.addView(Ui.text(context, Math.round(opponent.accuracy()) + "% accuracy · " + opponent.total() + " moves", 13, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.text(context, slips == 0 ? "no mistakes" : slips + (slips > 1 ? " mistakes" : " mistake"), 13,
                slips == 0 ? Ui.GREEN : Ui.RED, true));
        Ui.add(content, top, 0);
        if (!opponent.worst().isEmpty()) {
            Coach.Entry worst = opponent.worst().get(0);
            SpannableStringBuilder line = new SpannableStringBuilder("Their biggest slip: ");
            int start = line.length();
            line.append(worst.moveLabel()).append(' ').append(worst.san()).append(' ').append(worst.kind().icon);
            line.setSpan(new ForegroundColorSpan(color(worst.kind())), start, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            line.append(" · better ").append(worst.bestSan());
            TextView view = Ui.text(context, "", 12, SOFT, true);
            view.setText(line);
            Ui.add(content, view, 2);
        }
    }

    /** Never taller than the room next to the dock; scrolls beyond that. */
    private static final class CappedScrollView extends ScrollView {
        private final int cap;

        CappedScrollView(Context context, int cap) {
            super(context);
            this.cap = cap;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
        }
    }
}
