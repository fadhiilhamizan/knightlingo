package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One of the dock's four buttons, as in extension/src/dock.js: an icon over a small name in a
 * rounded square; off it is dark with a grey rim and a coloured icon, on it is filled with its colour.
 */
final class DockButton extends LinearLayout {
    private static final int NAME = 0xffc4d0d6;
    private final TextView icon;
    private final TextView name;
    private final int color;
    private final int rim;
    private boolean on;

    /** @param rim the border while off; the Hint button keeps the probe colour there */
    DockButton(Context context, String glyph, String label, int color, int rim) {
        super(context);
        this.color = color;
        this.rim = rim;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        icon = Ui.text(context, glyph, 18, color, true);
        icon.setIncludeFontPadding(false);
        icon.setGravity(Gravity.CENTER);
        addView(icon);
        name = Ui.text(context, label, 11, NAME, true);
        name.setIncludeFontPadding(false);
        name.setGravity(Gravity.CENTER);
        LayoutParams params = new LayoutParams(-2, -2);
        params.topMargin = Ui.dp(context, 3);
        addView(name, params);
        setContentDescription(label);
        style();
    }

    void setOn(boolean value) {
        if (on == value && getBackground() != null) return;
        on = value;
        setStateDescription(value ? "On" : "Off");
        style();
    }

    void setLabel(String glyph, String label) {
        if (!icon.getText().toString().equals(glyph)) icon.setText(glyph);
        if (!name.getText().toString().equals(label)) name.setText(label);
        setContentDescription(label);
    }

    private void style() {
        Context context = getContext();
        int face = on ? color : Ui.BG;
        int border = on ? (rim == Ui.LINE ? color : rim) : rim;
        StateListDrawable states = new StateListDrawable();
        for (boolean pressed : new boolean[]{true, false}) {
            GradientDrawable box = Ui.background(pressed ? darker(face) : face, 12, context);
            box.setStroke(Ui.dp(context, 2), border);
            states.addState(pressed ? new int[]{android.R.attr.state_pressed} : new int[]{}, box);
        }
        setBackground(states);
        icon.setTextColor(on ? Ui.TEXT : color);
        name.setTextColor(on ? Ui.TEXT : NAME);
    }

    private static int darker(int color) {
        return Color.rgb(Math.round(Color.red(color) * .85f), Math.round(Color.green(color) * .85f), Math.round(Color.blue(color) * .85f));
    }
}
