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

    /** Replaces the children of {@code parent} with the given cards, separated by thin rules. */
    static void show(LinearLayout parent, List<CoachCards.Card> cards, int boardDp) {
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
            parent.addView(view(context, card, boardDp), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    static View view(Context context, CoachCards.Card card, int boardDp) {
        LinearLayout column = Ui.column(context);
        if (card.caption() != null) {
            TextView caption = Ui.text(context, card.caption().toUpperCase(java.util.Locale.ROOT), 11, Ui.MUTED, true);
            caption.setLetterSpacing(.04f);
            column.addView(caption);
        }
        if (card.badge() != null || card.title() != null) {
            LinearLayout heading = new LinearLayout(context);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            if (card.badge() != null) {
                heading.addView(badge(context, card.badge(), MiniBoardView.color(card.badgeTone())));
            }
            if (card.title() != null) {
                TextView title = Ui.text(context, card.title(), 15, Ui.TEXT, true);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                if (card.badge() != null) params.leftMargin = Ui.dp(context, 8);
                heading.addView(title, params);
            }
            heading.setMinimumHeight(Ui.dp(context, 22));
            Ui.add(column, heading, card.caption() == null ? 0 : 4);
        }
        if (card.note() != null && !card.note().isEmpty()) {
            boolean first = column.getChildCount() == 0;
            Ui.add(column, Ui.text(context, card.note(), 12, 0xffc4d0d6, true), first ? 0 : 6);
        }
        if (card.diagram() != null) {
            MiniBoardView board = new MiniBoardView(context);
            board.show(card.diagram());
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
                TextView name = Ui.text(context, item.name(), 11, 0xffc4d0d6, true);
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
                nameParams.leftMargin = Ui.dp(context, 5);
                legend.addView(name, nameParams);
            }
            Ui.add(column, legend, 6);
        }
        for (String[] row : card.rows()) {
            LinearLayout line = new LinearLayout(context);
            TextView key = Ui.text(context, row[0], 12, Ui.MUTED, true);
            LinearLayout.LayoutParams keyParams = new LinearLayout.LayoutParams(-2, -2);
            keyParams.rightMargin = Ui.dp(context, 10);
            line.addView(key, keyParams);
            line.addView(Ui.text(context, row[1], 12, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            Ui.add(column, line, row == card.rows().get(0) ? 6 : 3);
        }
        return column;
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
