package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/**
 * The dock's card area, below its buttons (taken out of TipService): the ‹ Latest › row for
 * earlier advice and the scrolling card with its blocks. Main thread only.
 */
final class DockCardArea {
    private final Context context;
    private final CardViews.Listener listener;
    private final LinearLayout navRow;
    private final TextView navBack, navText, navLatest, navForward;
    private final CappedScroll scroll;
    private final LinearLayout body;
    /** "▾ More" over the card's lower edge while there is more to scroll to. */
    private final TextView more;
    /** ⤢ Larger / ⤡ Smaller at the card's lower right corner. */
    private final TextView enlargeChip;
    private final java.util.function.Consumer<Boolean> onEnlarge;
    /** The card reaches down over the board for reading; the service pauses detection meanwhile. */
    private boolean enlarged;
    private String shownKey;
    private BoardVision.Observation fitBoard;
    private int fitScreenHeight;

    /**
     * {@code onNav} runs after a ‹ Latest › tap has moved the history; {@code onEnlarge} when the card
     * is made larger or smaller; {@code onTouch} on every touch of the card (to keep it enlarged).
     */
    DockCardArea(Context context, LinearLayout panel, InfoHistory history, CardViews.Listener listener, Runnable onNav,
                 java.util.function.Consumer<Boolean> onEnlarge, Runnable onTouch) {
        this.context = context;
        this.listener = listener;
        this.onEnlarge = onEnlarge;
        navRow = new LinearLayout(context);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);
        navRow.setVisibility(View.GONE);
        navBack = navChip("‹", Ui.TEXT, "Earlier information", () -> { history.back(); onNav.run(); });
        navText = Ui.text(context, "Latest", 11, Ui.MUTED, false);
        navText.setSingleLine(true);
        navText.setEllipsize(TextUtils.TruncateAt.END);
        navText.setGravity(Gravity.CENTER);
        navLatest = navChip("Latest", Ui.BLUE, "Back to the latest information", () -> { history.live(); onNav.run(); });
        navForward = navChip("›", Ui.TEXT, "Later information", () -> { history.forward(); onNav.run(); });
        navRow.addView(navBack);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
        textParams.leftMargin = textParams.rightMargin = Ui.dp(context, 6);
        navRow.addView(navText, textParams);
        LinearLayout.LayoutParams latestParams = new LinearLayout.LayoutParams(-2, -2);
        latestParams.rightMargin = Ui.dp(context, 6);
        navRow.addView(navLatest, latestParams);
        navRow.addView(navForward);
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(-1, -2);
        navParams.topMargin = Ui.dp(context, 8);
        panel.addView(navRow, navParams);

        scroll = new CappedScroll(context);
        scroll.setVisibility(View.GONE);
        scroll.setBackground(Ui.background(0x0dffffff, 12, context));
        scroll.setClipToOutline(true);
        // A scroll bar that stays, and a fade at the cut edge: the card visibly continues.
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(context, 24));
        body = Ui.column(context);
        int pad = Ui.dp(context, 10);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        android.widget.FrameLayout holder = new android.widget.FrameLayout(context);
        holder.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -2));
        more = Ui.text(context, "▾ More", 11, Ui.TEXT, true);
        more.setIncludeFontPadding(false);
        more.setPadding(Ui.dp(context, 10), Ui.dp(context, 4), Ui.dp(context, 10), Ui.dp(context, 4));
        GradientDrawable pill = Ui.background(0xee131f24, 99, context);
        pill.setStroke(Ui.dp(context, 1), Ui.LINE);
        more.setBackground(pill);
        more.setContentDescription("Scroll down for more");
        more.setVisibility(View.GONE);
        more.setOnClickListener(view -> scroll.smoothScrollBy(0, scroll.getHeight() * 2 / 3));
        android.widget.FrameLayout.LayoutParams moreParams = new android.widget.FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        moreParams.bottomMargin = Ui.dp(context, 6);
        holder.addView(more, moreParams);
        enlargeChip = Ui.text(context, "⤢ Larger", 11, Ui.BLUE, true);
        enlargeChip.setIncludeFontPadding(false);
        enlargeChip.setPadding(Ui.dp(context, 10), Ui.dp(context, 4), Ui.dp(context, 10), Ui.dp(context, 4));
        GradientDrawable enlargePill = Ui.background(0xee131f24, 99, context);
        enlargePill.setStroke(Ui.dp(context, 1), Ui.BLUE);
        enlargeChip.setBackground(enlargePill);
        enlargeChip.setVisibility(View.GONE);
        enlargeChip.setOnClickListener(view -> setEnlarged(!enlarged));
        android.widget.FrameLayout.LayoutParams enlargeParams = new android.widget.FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.END);
        enlargeParams.bottomMargin = enlargeParams.rightMargin = Ui.dp(context, 6);
        holder.addView(enlargeChip, enlargeParams);
        scroll.onTouch = onTouch;
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, -2);
        scrollParams.topMargin = Ui.dp(context, 8);
        panel.addView(holder, scrollParams);
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateMore());
        // The cap is worked out from where the card really is once laid out: measured earlier, a
        // ‹ Latest › row or new card appearing pushed the card down onto the board, the board went
        // unreadable, the card changed, and the two took turns covering each other.
        scroll.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, orr, ob) -> { applyFit(); updateMore(); });
    }

    private void updateMore() {
        boolean shown = scroll.getVisibility() == View.VISIBLE;
        boolean below = shown && scroll.canScrollVertically(1);
        int visibility = below ? View.VISIBLE : View.GONE;
        if (more.getVisibility() != visibility) more.setVisibility(visibility);
        // Offered only when the card is cut short; while enlarged it always offers the way back.
        boolean cut = shown && (scroll.canScrollVertically(1) || scroll.canScrollVertically(-1));
        int chip = enlarged || cut ? View.VISIBLE : View.GONE;
        if (enlargeChip.getVisibility() != chip) enlargeChip.setVisibility(chip);
    }

    boolean enlarged() { return enlarged; }

    /** Larger: the card may cover the board (detection pauses); smaller: it stops above the board again. */
    void setEnlarged(boolean value) {
        if (enlarged == value) return;
        enlarged = value;
        enlargeChip.setText(value ? "⤡ Smaller" : "⤢ Larger");
        enlargeChip.setContentDescription(value ? "Make the card smaller and resume reading the board"
                : "Make the card larger; reading the board pauses meanwhile");
        applyFit();
        updateMore();
        onEnlarge.accept(value);
    }

    private TextView navChip(String text, int color, String description, Runnable action) {
        TextView chip = Ui.text(context, text, 13, color, true);
        chip.setSingleLine(true);
        chip.setIncludeFontPadding(false);
        chip.setPadding(Ui.dp(context, 10), Ui.dp(context, 5), Ui.dp(context, 10), Ui.dp(context, 5));
        GradientDrawable pill = Ui.background(0xff131f24, 99, context);
        pill.setStroke(Ui.dp(context, 1), color == Ui.BLUE ? Ui.BLUE : Ui.LINE);
        chip.setBackground(pill);
        chip.setContentDescription(description);
        chip.setOnClickListener(view -> action.run());
        return chip;
    }

    /** The ‹ Latest › row, or none; an earlier card gets a yellow edge. */
    void showNav(InfoHistory.Nav nav) {
        navRow.setVisibility(nav == null ? View.GONE : View.VISIBLE);
        if (nav == null) return;
        navBack.setEnabled(nav.back());
        navBack.setAlpha(nav.back() ? 1f : .35f);
        navForward.setEnabled(nav.forward());
        navForward.setAlpha(nav.forward() ? 1f : .35f);
        navLatest.setVisibility(nav.past() ? View.VISIBLE : View.GONE);
        if (!TextUtils.equals(navText.getText(), nav.text())) navText.setText(nav.text());
        GradientDrawable background = Ui.background(0x0dffffff, 12, context);
        if (nav.past()) background.setStroke(Ui.dp(context, 1), Ui.YELLOW);
        scroll.setBackground(background);
    }

    /** Shows the blocks; rebuilt only when they change. */
    void showCards(List<CoachCards.Card> cards) {
        StringBuilder key = new StringBuilder();
        for (CoachCards.Card card : cards) {
            key.append(card.caption()).append('|').append(card.badge()).append('|').append(card.title()).append('|')
                    .append(card.note()).append('|').append(card.diagram()).append('|');
            for (String[] row : card.rows()) key.append(String.join("=", row)).append(';');
            for (CoachCards.Control control : card.controls()) key.append(control.key()).append(control.choices()).append(';');
            for (CoachCards.Action action : card.actions()) key.append(action.id()).append(';');
            key.append(card.fold()).append(';');
            key.append('\n');
        }
        String value = key.toString();
        if (value.equals(shownKey)) return;
        shownKey = value;
        if (cards.isEmpty()) { body.removeAllViews(); scroll.setVisibility(View.GONE); setEnlarged(false); updateMore(); return; }
        CardViews.show(body, cards, 236, listener);
        scroll.setVisibility(View.VISIBLE);
        scroll.scrollTo(0, 0);
    }

    /** Draws the card again next time, e.g. at a new text size. */
    void redraw() { shownKey = null; }

    /**
     * On a phone the card would soon reach the chessboard; it scrolls instead, ending above the
     * board (or above the bottom of the screen when the dock sits below the board).
     */
    void fit(View panel, BoardVision.Observation board, int screenHeight) {
        fitBoard = board;
        fitScreenHeight = screenHeight;
        applyFit();
    }

    private void applyFit() {
        if (fitScreenHeight <= 0 || !scroll.isAttachedToWindow() || scroll.getVisibility() != View.VISIBLE) return;
        BoardVision.Observation board = fitBoard;
        int[] at = new int[2];
        scroll.getLocationOnScreen(at);
        int top = at[1];
        // Stop above the board only when the dock sits over it; in landscape or on a tablet the
        // board is usually beside the dock, and the card may use the full height.
        boolean overBoard = board != null && at[0] < board.left() + board.size() && at[0] + scroll.getWidth() > board.left();
        int bottom = !enlarged && overBoard && board.top() > top ? board.top() - Ui.dp(context, 8) : fitScreenHeight - Ui.dp(context, 56);
        int cap = Math.max(Ui.dp(context, 96), bottom - top - Ui.dp(context, 2));
        // From inside the board, keep one fixed size: a card that grew and shrank with what it said
        // would again take turns with the board under it.
        if (!enlarged && overBoard && board.top() <= top && top < board.top() + board.size()) cap = Ui.dp(context, 96);
        // Changed from inside a layout pass: let that pass finish first.
        int finalCap = cap;
        if (cap != scroll.maxHeight) scroll.post(() -> scroll.setMaxHeight(finalCap));
    }

    /** A scroll view with an adjustable maximum height. */
    private static final class CappedScroll extends ScrollView {
        int maxHeight = Integer.MAX_VALUE;
        /** Told of every touch, before the scroll view handles it. */
        Runnable onTouch;

        CappedScroll(Context context) { super(context); }

        void setMaxHeight(int value) {
            if (value == maxHeight) return;
            maxHeight = value;
            requestLayout();
        }

        @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
            if (onTouch != null && event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) onTouch.run();
            return super.dispatchTouchEvent(event);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
        }
    }
}
