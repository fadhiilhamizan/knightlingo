package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/**
 * The game review as a sheet along the bottom of the screen, over Duolingo: accuracy, a split of the
 * grades, the worst moves (tap one for its diagram) and how the opponent played. Same content as
 * extension/src/review.js. Main thread only.
 */
final class ReviewSheet {
    private final Context context;
    private final WindowManager windows;
    private ScrollView root;

    ReviewSheet(Context context, WindowManager windows) {
        this.context = context;
        this.windows = windows;
    }

    boolean visible() { return root != null && root.isAttachedToWindow(); }

    void hide() {
        if (visible()) windows.removeView(root);
        root = null;
    }

    /** True when the sheet lies over this screen point, so Auto-play must not tap there. */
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
        int pad = Ui.dp(context, 16);
        content.setPadding(pad, Ui.dp(context, 14), pad, pad);
        content.addView(header(title, (finished ? "Game over" : "So far") + " · " + review.mine().total() + " of your moves graded"));
        Coach.Summary mine = review.mine();
        if (mine.accuracy() == null) {
            Ui.add(content, Ui.text(context, "No moves graded yet.\nTurn on 🎓 Learn and play your own moves.", 13, Ui.MUTED, false), 12);
        } else {
            addSummary(content, mine);
            if (!mine.worst().isEmpty()) {
                Ui.add(content, section("Moves to learn from"), 14);
                for (int i = 0; i < mine.worst().size(); i++) Ui.add(content, worstMove(mine.worst().get(i), i == 0), 8);
            }
        }
        addOpponent(content, review.opponent());

        root = new CappedScrollView(context);
        GradientDrawable sheet = Ui.background((Ui.BG & 0xffffff) | 0xf2000000, 22, context);
        sheet.setStroke(Ui.dp(context, 1), 0x2effffff);
        root.setBackground(sheet);
        root.setClipToOutline(true);
        root.addView(content);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        params.horizontalMargin = 0;
        params.y = Ui.dp(context, 8);
        windows.addView(root, params);
    }

    private View header(String title, String subtitle) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = Ui.column(context);
        titles.addView(Ui.text(context, title, 18, Ui.TEXT, true));
        titles.addView(Ui.text(context, subtitle, 12, Ui.MUTED, false));
        row.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = Ui.text(context, "✕", 18, Ui.MUTED, true);
        close.setPadding(Ui.dp(context, 12), Ui.dp(context, 6), Ui.dp(context, 4), Ui.dp(context, 6));
        close.setContentDescription("Close review");
        close.setOnClickListener(view -> hide());
        row.addView(close);
        return row;
    }

    private TextView section(String text) {
        TextView label = Ui.text(context, text.toUpperCase(Locale.ROOT), 11, Ui.MUTED, true);
        label.setLetterSpacing(.08f);
        return label;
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
        LinearLayout big = new LinearLayout(context);
        big.setGravity(Gravity.BOTTOM);
        big.addView(Ui.text(context, accuracy + "%", 34, tone, true));
        TextView word = Ui.text(context, "accuracy", 13, Ui.MUTED, false);
        LinearLayout.LayoutParams wordParams = new LinearLayout.LayoutParams(-2, -2);
        wordParams.leftMargin = Ui.dp(context, 8);
        wordParams.bottomMargin = Ui.dp(context, 8);
        big.addView(word, wordParams);
        Ui.add(content, big, 10);

        LinearLayout split = new LinearLayout(context);
        split.setBackground(Ui.background(0x22ffffff, 4, context));
        split.setClipToOutline(true);
        for (Coach.Kind kind : Coach.Kind.values()) {
            int count = summary.counts().get(kind);
            if (count == 0) continue;
            View part = new View(context);
            part.setBackgroundColor(color(kind));
            split.addView(part, new LinearLayout.LayoutParams(0, -1, count));
        }
        LinearLayout.LayoutParams splitParams = new LinearLayout.LayoutParams(-1, Ui.dp(context, 8));
        splitParams.topMargin = Ui.dp(context, 4);
        content.addView(split, splitParams);

        LinearLayout counts = new LinearLayout(context);
        for (Coach.Kind kind : Coach.Kind.values()) {
            LinearLayout cell = Ui.column(context);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.addView(Ui.text(context, String.valueOf(summary.counts().get(kind)), 16, color(kind), true));
            cell.addView(Ui.text(context, kind.label, 10, Ui.MUTED, false));
            counts.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        Ui.add(content, counts, 8);
    }

    /** One of the worst moves; tapping it shows or hides its diagram. */
    private View worstMove(Coach.Entry move, boolean open) {
        LinearLayout box = Ui.column(context);
        int pad = Ui.dp(context, 10);
        box.setPadding(pad, Ui.dp(context, 8), pad, Ui.dp(context, 8));
        GradientDrawable frame = Ui.background(0x14ffffff, 12, context);
        frame.setStroke(Ui.dp(context, 1), (color(move.kind()) & 0xffffff) | 0x99000000);
        box.setBackground(frame);

        LinearLayout top = new LinearLayout(context);
        TextView name = Ui.text(context, (open ? "▾ " : "▸ ") + move.moveLabel() + " " + move.san(), 14, Ui.TEXT, true);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.text(context, move.kind().icon + " " + move.kind().label, 13, color(move.kind()), true));
        box.addView(top);
        String better = move.fen() != null ? Coach.moveWords(move.fen(), move.bestUci()) : move.bestSan();
        Ui.add(box, Ui.text(context, "Better: " + better + " · " + Coach.formatScore(move.before())
                + " → " + Coach.formatScore(move.after()), 12, 0xffc4d0d6, false), 2);

        CoachCards.Card card = CoachCards.verdict(move, null);
        LinearLayout detail = Ui.column(context);
        if (card.diagram() != null) {
            CardViews.show(detail, List.of(new CoachCards.Card(null, null, null, null, null, card.diagram(), card.legend(), List.of())), 240);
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
        Ui.add(content, section("Opponent"), 16);
        int slips = opponent.counts().get(Coach.Kind.BLUNDER) + opponent.counts().get(Coach.Kind.MISTAKE);
        LinearLayout top = new LinearLayout(context);
        top.addView(Ui.text(context, Math.round(opponent.accuracy()) + "% accuracy · " + opponent.total() + " moves", 13, Ui.TEXT, false),
                new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.text(context, slips == 0 ? "no mistakes" : slips + (slips > 1 ? " mistakes" : " mistake"), 13,
                slips == 0 ? Ui.GREEN : Ui.RED, true));
        Ui.add(content, top, 4);
        if (!opponent.worst().isEmpty()) {
            Coach.Entry worst = opponent.worst().get(0);
            Ui.add(content, Ui.text(context, "Their biggest slip: " + worst.moveLabel() + " " + worst.san() + " "
                    + worst.kind().icon + " · better " + worst.bestSan(), 12, 0xffc4d0d6, false), 2);
        }
    }

    /** Never taller than about two thirds of the screen; scrolls beyond that. */
    private static final class CappedScrollView extends ScrollView {
        CappedScrollView(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int cap = (int) (getResources().getDisplayMetrics().heightPixels * .66f);
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
        }
    }
}
