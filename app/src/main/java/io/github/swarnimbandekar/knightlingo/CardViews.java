package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** Draws {@link CoachCards.Card}s: shared by the dock's card and the review sheet. */
final class CardViews {
    private CardViews() {}

    /** What tapping a card's choices and buttons does. */
    interface Listener {
        void onChoice(String key, String value);
        void onAction(String id);
    }

    private static final Listener NONE = new Listener() {
        public void onChoice(String key, String value) {}
        public void onAction(String id) {}
    };

    /** Settings → Text size, as a factor on every text size of the cards. Main thread only. */
    static float textScale = 1f;

    private static TextView text(Context context, String value, float size, int color, boolean heading) {
        return Ui.text(context, value, Math.round(size * textScale), color, heading);
    }

    static void show(LinearLayout parent, List<CoachCards.Card> cards, int boardDp) { show(parent, cards, boardDp, NONE); }

    /** Replaces the children of {@code parent} with the given cards, separated by thin rules. */
    static void show(LinearLayout parent, List<CoachCards.Card> cards, int boardDp, Listener listener) {
        parent.removeAllViews();
        Context context = parent.getContext();
        boolean first = true;
        for (CoachCards.Card card : cards) {
            if (!first) {
                View rule = new View(context);
                rule.setBackgroundColor(0x1affffff);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Ui.dp(context, 1));
                params.topMargin = Ui.dp(context, 10);
                params.bottomMargin = Ui.dp(context, 8);
                parent.addView(rule, params);
            }
            first = false;
            parent.addView(view(context, card, boardDp, listener), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    static View view(Context context, CoachCards.Card card, int boardDp) { return view(context, card, boardDp, NONE); }

    static View view(Context context, CoachCards.Card card, int boardDp, Listener listener) {
        LinearLayout column = Ui.column(context);
        if (card.caption() != null || card.fold() != null) {
            String label = card.caption() == null ? "" : card.caption().toUpperCase(java.util.Locale.ROOT);
            if (card.fold() != null) label = (card.fold().folded() ? "▸ " : "▾ ") + label;
            TextView caption = text(context, label, 11, Ui.MUTED, true);
            caption.setLetterSpacing(.04f);
            if (card.fold() != null) {
                caption.setPadding(0, Ui.dp(context, 2), 0, Ui.dp(context, 2));
                caption.setContentDescription(card.fold().folded() ? "Show this block" : "Fold this block to its title");
                caption.setOnClickListener(view -> listener.onAction("fold:" + card.fold().id()));
            }
            column.addView(caption);
        }
        if (card.badge() != null || card.title() != null) {
            LinearLayout heading = new LinearLayout(context);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            if (card.badge() != null) {
                heading.addView(badge(context, card.badge(), MiniBoardView.color(card.badgeTone())));
            }
            if (card.title() != null) {
                TextView title = text(context, card.title(), 15, Ui.TEXT, true);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                if (card.badge() != null) params.leftMargin = Ui.dp(context, 8);
                heading.addView(title, params);
            }
            heading.setMinimumHeight(Ui.dp(context, 22));
            Ui.add(column, heading, card.caption() == null ? 0 : 4);
        }
        if (card.note() != null && !card.note().isEmpty()) {
            boolean first = column.getChildCount() == 0;
            Ui.add(column, text(context, card.note(), 12, 0xffc4d0d6, true), first ? 0 : 6);
        }
        if (card.diagram() != null) {
            MiniBoardView board = new MiniBoardView(context);
            board.show(card.diagram());
            if (card.diagram().clickable() && listener != null) {
                board.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                board.setContentDescription("Puzzle board: tap a piece, then its square");
                board.setOnTouchListener((view, event) -> {
                    if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                        String square = board.squareAt(event.getX(), event.getY());
                        if (square != null) listener.onAction("square:" + square);
                        view.performClick();
                    }
                    return true;
                });
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.dp(context, boardDp), -2);
            params.topMargin = Ui.dp(context, 8);
            column.addView(board, params);
        }
        if (!card.legend().isEmpty()) {
            LinearLayout legend = new LinearLayout(context);
            legend.setGravity(Gravity.CENTER_VERTICAL);
            for (CoachCards.Legend item : card.legend()) {
                View swatch = new View(context);
                swatch.setBackground(Ui.background(MiniBoardView.color(item.tone()), 3, context));
                LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(Ui.dp(context, 14), Ui.dp(context, 4));
                swatchParams.leftMargin = Ui.dp(context, legend.getChildCount() == 0 ? 0 : 12);
                legend.addView(swatch, swatchParams);
                TextView name = text(context, item.name(), 11, 0xffc4d0d6, true);
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
                nameParams.leftMargin = Ui.dp(context, 5);
                legend.addView(name, nameParams);
            }
            Ui.add(column, legend, 6);
        }
        for (String[] row : card.rows()) {
            LinearLayout line = new LinearLayout(context);
            TextView key = text(context, row[0], 12, Ui.MUTED, true);
            LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(-2, -2);
            keyParams.rightMargin = Ui.dp(context, 10);
            line.addView(key, keyParams);
            line.addView(text(context, row[1], 12, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            Ui.add(column, line, row == card.rows().get(0) ? 6 : 3);
        }
        if (!card.controls().isEmpty()) {
            for (CoachCards.Control control : card.controls()) {
                Ui.add(column, text(context, control.label(), 12, Ui.TEXT, true), column.getChildCount() == 0 ? 0 : 8);
                Ui.add(column, chips(context, control.choices(), choice -> listener.onChoice(control.key(), choice.value())), 3);
                if (control.help() != null && !control.help().isEmpty()) Ui.add(column, text(context, control.help(), 11, Ui.MUTED, false), 2);
            }
        }
        if (!card.actions().isEmpty()) {
            List<CoachCards.Option> buttons = new java.util.ArrayList<>();
            for (CoachCards.Action action : card.actions()) buttons.add(new CoachCards.Option(action.id(), action.label(), action.primary()));
            Ui.add(column, chips(context, buttons, button -> listener.onAction(button.value())), column.getChildCount() == 0 ? 0 : 8);
        }
        return column;
    }

    /** A wrapping row of pill buttons; a chosen ({@code on}) one is filled blue. */
    private static View chips(Context context, List<CoachCards.Option> options, java.util.function.Consumer<CoachCards.Option> tap) {
        FlowRow row = new FlowRow(context, Ui.dp(context, 5));
        for (CoachCards.Option option : options) {
            TextView chip = text(context, option.label(), 12, option.on() ? 0xffffffff : 0xffc4d0d6, true);
            chip.setPadding(Ui.dp(context, 10), Ui.dp(context, 4), Ui.dp(context, 10), Ui.dp(context, 4));
            GradientDrawable pill = Ui.background(option.on() ? Ui.BLUE : 0x00000000, 9999, context);
            pill.setStroke(Ui.dp(context, 1), option.on() ? Ui.BLUE : Ui.LINE);
            chip.setBackground(pill);
            chip.setContentDescription(option.label() + (option.on() ? ", chosen" : ""));
            chip.setOnClickListener(view -> tap.accept(option));
            row.addView(chip);
        }
        return row;
    }

    /** Lays children out left to right and wraps them onto new lines, like CSS flex-wrap. */
    static final class FlowRow extends android.view.ViewGroup {
        private final int gap;
        FlowRow(Context context, int gap) { super(context); this.gap = gap; }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
                if (x > 0 && x + child.getMeasuredWidth() > width) { x = 0; y += line + gap; line = 0; }
                x += child.getMeasuredWidth() + gap;
                line = Math.max(line, child.getMeasuredHeight());
            }
            setMeasuredDimension(width, y + line);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l, x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (x > 0 && x + child.getMeasuredWidth() > width) { x = 0; y += line + gap; line = 0; }
                child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
                x += child.getMeasuredWidth() + gap;
                line = Math.max(line, child.getMeasuredHeight());
            }
        }
    }

    /** A small rounded grade badge in its colour. */
    static TextView badge(Context context, String text, int color) {
        TextView view = Ui.text(context, text, 12, Ui.BG, true);
        view.setPadding(Ui.dp(context, 8), Ui.dp(context, 2), Ui.dp(context, 8), Ui.dp(context, 2));
        GradientDrawable pill = Ui.background(color, 9999, context);
        view.setBackground(pill);
        return view;
    }
}
