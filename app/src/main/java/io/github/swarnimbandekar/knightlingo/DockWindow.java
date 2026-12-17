package io.github.swarnimbandekar.knightlingo;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/**
 * The dock's overlay window: where it sits on screen, keeping it there as it resizes or the screen
 * turns, and dragging it about. TipService builds the dock's views; this places them.
 */
final class DockWindow {
    private static final String TAG = "ChessTip";

    private final Context context;
    private final WindowManager windows;
    private final View panel;
    private final WindowManager.LayoutParams params;
    /** Called after each drag step, so the views that follow the dock can catch up. */
    private final Runnable onMoved;
    /** A finger is on the dock: Auto-play waits, and the dock is not moved under it. */
    private volatile boolean interacting;

    /** Adds {@code panel} as an overlay {@code width} wide, near the top right of the screen. */
    DockWindow(Context context, WindowManager windows, View panel, int width, Runnable onMoved) {
        this.context = context;
        this.windows = windows;
        this.panel = panel;
        this.onMoved = onMoved;
        params = new WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | Ui.hiddenFromCapture(), PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = Math.max(0, windows.getMaximumWindowMetrics().getBounds().width() - width - Ui.dp(context, 8));
        params.y = Ui.dp(context, 12);
        windows.addView(panel, params);
    }

    /** Whether a finger is on the dock right now. */
    boolean interacting() { return interacting; }

    /** Where the dock is on screen, for the review card to open next to it; null when it is not shown. */
    Rect rect() {
        if (!panel.isAttachedToWindow()) return null;
        int[] at = new int[2];
        panel.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + panel.getWidth(), at[1] + panel.getHeight());
    }

    /**
     * The dock's width follows its content, and the screen turns between portrait and landscape:
     * never let the dock slide past an edge.
     */
    void keepOnScreen() {
        if (!panel.isAttachedToWindow()) return;
        Rect bounds = windows.getMaximumWindowMetrics().getBounds();
        int x = Math.max(0, Math.min(params.x, bounds.width() - panel.getWidth()));
        int y = Math.max(0, Math.min(params.y, bounds.height() - Ui.dp(context, 120)));
        if (x == params.x && y == params.y) return;
        params.x = x;
        params.y = y;
        windows.updateViewLayout(panel, params);
    }

    /** A touch listener that drags the dock; a short press stays a tap on whatever view it is set on. */
    View.OnTouchListener dragListener() { return new Drag(); }

    private final class Drag implements View.OnTouchListener {
        private float startX, startY;
        private int originalX, originalY;
        private boolean moved;

        @Override public boolean onTouch(View view, MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                interacting = true;
                startX = event.getRawX();
                startY = event.getRawY();
                originalX = params.x;
                originalY = params.y;
                moved = false;
                return false;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getRawX() - startX;
                float dy = event.getRawY() - startY;
                if (Math.hypot(dx, dy) > ViewConfiguration.get(context).getScaledTouchSlop()) {
                    moved = true;
                    view.cancelLongPress();
                }
                if (moved) {
                    android.view.WindowMetrics metrics = windows.getMaximumWindowMetrics();
                    Rect bounds = metrics.getBounds();
                    android.graphics.Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    params.x = Math.max(0, Math.min(bounds.width() - panel.getWidth(), originalX + (int) dx));
                    params.y = Math.max(0, Math.min(bounds.height() - insets.top - insets.bottom - panel.getHeight(), originalY + (int) dy));
                    windows.updateViewLayout(panel, params);
                    panel.post(onMoved);
                    return true;
                }
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                interacting = false;
                if (moved) {
                    view.setPressed(false);
                    Log.i(TAG, "PANEL_MOVED x=" + params.x + " y=" + params.y);
                    return true;
                }
            }
            return false;
        }
    }
}
