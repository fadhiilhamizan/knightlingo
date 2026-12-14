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
                params.topMargin = params.bottomMargin = Ui.dp(context, 8);
                parent.addView(rule, params);
            }
            first = false;
            parent.addView(view(context, card, boardDp), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    static View view(Context context, CoachCards.Card card, int boardDp) {
        LinearLayout column = Ui.column(context);
        if (card.caption() != null) {
            TextView caption = Ui.text(context, card.caption().toUpperCase(java.util.Locale.ROOT), 10, Ui.MUTED, true);
            caption.setLetterSpacing(.08f);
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
            Ui.add(column, heading, card.caption() == null ? 0 : 4);
        }
        if (card.note() != null && !card.note().isEmpty()) {
            Ui.add(column, Ui.text(context, card.note(), 13, 0xffdde6ea, false), 4);
        }
        if (card.diagram() != null) {
            MiniBoardView board = new MiniBoardView(context);
            board.show(card.diagram());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.dp(context, boardDp), -2);
            params.topMargin = Ui.dp(context, 8);
            params.gravity = Gravity.CENTER_HORIZONTAL;
            column.addView(board, params);
        }
        if (!card.legend().isEmpty()) {
            LinearLayout legend = new LinearLayout(context);
            legend.setGravity(Gravity.CENTER);
            for (CoachCards.Legend item : card.legend()) {
                View swatch = new View(context);
                swatch.setBackground(Ui.background(MiniBoardView.color(item.tone()), 3, context));
                LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(Ui.dp(context, 14), Ui.dp(context, 4));
                swatchParams.leftMargin = Ui.dp(context, legend.getChildCount() == 0 ? 0 : 14);
                legend.addView(swatch, swatchParams);
                TextView name = Ui.text(context, item.name(), 11, Ui.MUTED, false);
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
                nameParams.leftMargin = Ui.dp(context, 5);
                legend.addView(name, nameParams);
            }
            Ui.add(column, legend, 6);
        }
        for (String[] row : card.rows()) {
            LinearLayout line = new LinearLayout(context);
            TextView key = Ui.text(context, row[0], 12, Ui.MUTED, false);
            line.addView(key, new LinearLayout.LayoutParams(Ui.dp(context, 64), -2));
            line.addView(Ui.text(context, row[1], 12, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
            Ui.add(column, line, 4);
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
