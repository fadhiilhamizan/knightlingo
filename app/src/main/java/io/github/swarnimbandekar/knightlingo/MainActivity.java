package io.github.swarnimbandekar.knightlingo;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    /** Android 13 has no single-app sharing; it always shares the whole screen. */
    private static final boolean WHOLE_SCREEN_ONLY = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
    private String shareStep() { return getString(WHOLE_SCREEN_ONLY ? R.string.setup_share_step_whole : R.string.setup_share_step_app); }
    private String shareHint() { return getString(WHOLE_SCREEN_ONLY ? R.string.setup_share_hint_whole : R.string.setup_share_hint_app); }

    private static final int REQUEST_CAPTURE = 40, REQUEST_NOTIFICATION = 41, REQUEST_EXPORT = 42, REQUEST_IMPORT = 43;
    private enum Pending { NONE, OVERLAY, TOUCH, NOTIFICATION }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView overlayStatus, touchStatus, notificationStatus, screenStatus, setupHint, progressLabel;
    /** getString(R.string.setup_open) on each permission row that still needs the user, and the rows themselves. */
    private TextView overlayAction, touchAction, notificationAction, restrictedNote;
    private LinearLayout overlayRow, touchRow, notificationRow;
    private View progressFill;
    /** The latest release; the app checks no version online itself. */
    private static final String RELEASES = "https://github.com/fadhiilhamizan/knightlingo/releases/latest";
    private Button startButton, manualButton;
    private Pending pending = Pending.NONE;
    private boolean preparing, prepareTouch, resumed, captureRequested;
    private long connectWaitAt;
    /** When the touch service was first seen allowed but not running; 0 while it runs or is off. */
    private long touchIdleSince;
    /** Setup sent the player to restart the touch service once already; a second stall stops setup. */
    private boolean touchRestartAsked;
    /** Allowed in Accessibility but not running this long: Android (or MIUI) has stopped it. */
    private static final long TOUCH_STALLED_MS = 6000;
    /** The line under the setup button; set in onCreate, once resources can be read. */
    private String hint = "";
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            refreshStatus();
            if (preparing && pending == Pending.NONE) advanceSetup();
            handler.postDelayed(this, 800);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        hint = getString(R.string.setup_hint_start);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout content = Ui.column(this);
        scroll.addView(content);
        Ui.insets(this, content, 24, 22);
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.addView(Ui.chip(this, "KNIGHTLINGO", Ui.GREEN));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.leftMargin = Ui.dp(this, 8);
        badges.addView(Ui.chip(this, "v" + versionName(), Ui.MUTED), gap);
        Ui.add(content, badges, 0);

        LinearLayout status = Ui.column(this);
        status.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 20));
        status.setBackground(Ui.card(this));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(Ui.label(this, getString(R.string.setup_title), Ui.BLUE), new LinearLayout.LayoutParams(0, -2, 1));
        progressLabel = Ui.text(this, "", 13, Ui.MUTED, true);
        heading.addView(progressLabel);
        Ui.add(status, heading, 0);
        // Duolingo-style progress bar: a rounded track with a green fill.
        LinearLayout track = new LinearLayout(this);
        track.setBackground(Ui.background(Ui.LINE, 9999, this));
        track.setWeightSum(3);
        progressFill = new View(this);
        progressFill.setBackground(Ui.background(Ui.GREEN, 9999, this));
        track.addView(progressFill, new LinearLayout.LayoutParams(0, -1, 0));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, Ui.dp(this, 16));
        trackParams.topMargin = Ui.dp(this, 10);
        status.addView(track, trackParams);
        overlayStatus = Ui.text(this, "", 15, Ui.TEXT, false);
        touchStatus = Ui.text(this, "", 15, Ui.TEXT, false);
        notificationStatus = Ui.text(this, "", 15, Ui.MUTED, false);
        screenStatus = Ui.text(this, "", 14, Ui.MUTED, false);
        // Each permission row opens its own settings page when tapped: the setup button goes through
        // them in order, these let one be fixed on its own.
        overlayAction = actionLabel();
        touchAction = actionLabel();
        notificationAction = actionLabel();
        overlayRow = permissionRow(overlayStatus, overlayAction, this::openOverlaySettings);
        touchRow = permissionRow(touchStatus, touchAction, this::openAccessibilitySettings);
        notificationRow = permissionRow(notificationStatus, notificationAction, this::openNotificationSettings);
        Ui.add(status, overlayRow, 16);
        Ui.add(status, touchRow, 8);
        restrictedNote = Ui.text(this, getString(R.string.setup_restricted_note), 12, Ui.MUTED, false);
        restrictedNote.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        restrictedNote.setOnClickListener(view -> openAppInfo());
        Ui.add(status, restrictedNote, 4);
        Ui.add(status, notificationRow, 8);
        Ui.add(status, screenStatus, 14);
        Ui.add(content, status, 20);

        startButton = Ui.button(this, getString(R.string.setup_prepare), true);
        startButton.setOnClickListener(view -> startSetup(true));
        Ui.add(content, startButton, 20);
        setupHint = Ui.text(this, hint, 14, Ui.MUTED, false);
        setupHint.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.add(content, setupHint, 10);
        manualButton = Ui.button(this, getString(R.string.setup_tip_only), false);
        manualButton.setOnClickListener(view -> startSetup(false));
        Ui.add(content, manualButton, 14);
        Button stop = Ui.button(this, getString(R.string.setup_disconnect), false);
        Ui.setStyle(stop, Ui.BG, Ui.LINE, Ui.LINE, Ui.RED);
        stop.setOnClickListener(view -> {
            preparing = false;
            stopService(new Intent(this, TipService.class));
            refreshStatus();
        });
        Ui.add(content, stop, 12);

        LinearLayout how = Ui.column(this);
        how.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 20));
        how.setBackground(Ui.card(this));
        Ui.add(how, Ui.label(this, getString(R.string.setup_how_title), Ui.BLUE), 0);
        String[] steps = {
                shareStep(),
                getString(R.string.setup_how_switch),
                getString(R.string.setup_how_stop),
                getString(R.string.setup_how_drag)};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView number = Ui.text(this, String.valueOf(i + 1), 14, Ui.BLUE, true);
            number.setGravity(Gravity.CENTER);
            number.setIncludeFontPadding(false);
            GradientDrawable dot = Ui.background(Ui.BG, 9999, this);
            dot.setStroke(Ui.dp(this, 2), Ui.LINE);
            number.setBackground(dot);
            row.addView(number, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
            textParams.leftMargin = Ui.dp(this, 12);
            row.addView(Ui.text(this, steps[i], 15, Ui.TEXT, false), textParams);
            Ui.add(how, row, 12);
        }
        Ui.add(content, how, 24);
        TextView footer = Ui.text(this, getString(R.string.setup_footer), 13, Ui.MUTED, false);
        footer.setTypeface(Ui.weight(500));
        Ui.add(content, footer, 18);
        // Updates: the app has no internet permission, so it opens the latest release in the
        // browser, where its version can be compared with the one shown here.
        Button updates = Ui.button(this, getString(R.string.setup_check_updates), false);
        updates.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(RELEASES)));
            } catch (android.content.ActivityNotFoundException error) {
                android.widget.Toast.makeText(this, getString(R.string.toast_no_browser, RELEASES), android.widget.Toast.LENGTH_LONG).show();
            }
        });
        Ui.add(content, updates, 16);
        TextView updateNote = Ui.text(this, getString(R.string.setup_update_note, versionName()), 12, Ui.MUTED, false);
        updateNote.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.add(content, updateNote, 6);
        // Your data: one JSON file the extension reads too (Backup), saved where the player picks.
        LinearLayout data = new LinearLayout(this);
        data.setOrientation(LinearLayout.HORIZONTAL);
        Button export = Ui.button(this, getString(R.string.setup_export), false);
        export.setOnClickListener(view -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, Backup.name(System.currentTimeMillis())), REQUEST_EXPORT));
        Button importing = Ui.button(this, getString(R.string.setup_import), false);
        importing.setOnClickListener(view -> {
            if (TipService.running) { toast(getString(R.string.toast_import_stop_first)); return; }
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"}), REQUEST_IMPORT);
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        data.addView(export, half);
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1);
        second.leftMargin = Ui.dp(this, 8);
        data.addView(importing, second);
        Ui.add(content, data, 16);
        TextView dataNote = Ui.text(this, getString(R.string.setup_data_note), 12, Ui.MUTED, false);
        dataNote.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.add(content, dataNote, 6);
        setContentView(scroll);
    }

    private TextView actionLabel() {
        TextView action = Ui.text(this, getString(R.string.setup_open), 13, Ui.BLUE, true);
        action.setIncludeFontPadding(false);
        return action;
    }

    private LinearLayout permissionRow(TextView label, TextView action, Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-2, -2);
        actionParams.leftMargin = Ui.dp(this, 10);
        row.addView(action, actionParams);
        row.setOnClickListener(view -> open.run());
        return row;
    }

    /** A row that needs the user gets an outline and getString(R.string.setup_open); a ready one is plain and not tappable. */
    private void styleRow(LinearLayout row, TextView action, boolean needed) {
        GradientDrawable outline = Ui.background(Ui.BG, 12, this);
        outline.setStroke(Ui.dp(this, 1), needed ? Ui.BLUE : Ui.LINE);
        row.setBackground(outline);
        row.setClickable(needed);
        action.setVisibility(needed ? View.VISIBLE : View.GONE);
    }

    private void openSettings(Intent intent, String fallback) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException error) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } catch (android.content.ActivityNotFoundException ignored) {
                // nothing to open
            }
        }
        if (fallback != null) Toast.makeText(this, fallback, Toast.LENGTH_LONG).show();
    }

    private void openOverlaySettings() {
        openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())),
                getString(R.string.toast_overlay));
    }

    /** Android opens only the Accessibility list, never one service in it: say where to look. */
    private void openAccessibilitySettings() {
        boolean stalled = ChessTouchService.enabled(this) && ChessTouchService.current() == null;
        openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), stalled
                ? getString(R.string.toast_touch_restart)
                : getString(R.string.toast_touch_on));
    }

    private void openNotificationSettings() {
        openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()),
                getString(R.string.toast_notifications));
    }

    private void openAppInfo() {
        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())),
                getString(R.string.toast_restricted));
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException error) {
            return "?";
        }
    }

    private void startSetup(boolean requireTouch) {
        if (TipService.running || captureRequested) return;
        preparing = true;
        prepareTouch = requireTouch;
        connectWaitAt = 0;
        touchRestartAsked = false;
        pending = Pending.NONE;
        advanceSetup();
        refreshStatus();
    }

    private void advanceSetup() {
        if (!preparing || !resumed || pending != Pending.NONE || captureRequested) return;
        if (!Settings.canDrawOverlays(this)) {
            pending = Pending.OVERLAY;
            hint = getString(R.string.hint_overlay);
            refreshStatus();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (prepareTouch && !ChessTouchService.enabled(this)) {
            pending = Pending.TOUCH;
            hint = getString(R.string.hint_touch);
            refreshStatus();
            Toast.makeText(this, hint, Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        if (prepareTouch && ChessTouchService.current() == null) {
            if (connectWaitAt == 0) connectWaitAt = SystemClock.elapsedRealtime();
            hint = getString(R.string.hint_touch_waiting);
            if (SystemClock.elapsedRealtime() - connectWaitAt > TOUCH_STALLED_MS) {
                // Still listed as allowed, but not running: only turning it off and on starts it again.
                connectWaitAt = 0;
                hint = getString(R.string.setup_touch_restart);
                if (touchRestartAsked) { preparing = false; refreshStatus(); return; }
                touchRestartAsked = true;
                pending = Pending.TOUCH;
                refreshStatus();
                openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), getString(R.string.toast_touch_cycle));
                return;
            }
            refreshStatus();
            return;
        }
        // Android 13 and later ask for notifications; earlier versions allow them from the start.
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked", false)) {
            pending = Pending.NOTIFICATION;
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATION);
            return;
        }
        preparing = false;
        captureRequested = true;
        hint = shareHint();
        Log.i("ChessTip", "SETUP_READY touch=" + prepareTouch);
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_NOTIFICATION) { pending = Pending.NONE; advanceSetup(); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_EXPORT || request == REQUEST_IMPORT) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                if (request == REQUEST_EXPORT) exportTo(data.getData()); else importFrom(data.getData());
            }
            return;
        }
        if (request != REQUEST_CAPTURE) return;
        captureRequested = false;
        if (result != RESULT_OK || data == null) {
            hint = getString(R.string.hint_capture_cancelled);
            refreshStatus();
            return;
        }
        Intent service = new Intent(this, TipService.class)
                .putExtra(TipService.RESULT_CODE, result).putExtra(TipService.RESULT_DATA, data);
        startForegroundService(service);
        handler.postDelayed(this::refreshStatus, 400);
    }

    private void toast(String text) { android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show(); }

    /** Writes the backup (settings, puzzles, stats, past games) to the file the player picked. */
    private void exportTo(android.net.Uri uri) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new java.io.IOException("no file");
            android.content.SharedPreferences store = getSharedPreferences("settings", MODE_PRIVATE);
            out.write(Backup.make(store, store, versionName(), System.currentTimeMillis()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            toast(getString(R.string.toast_exported));
        } catch (java.io.IOException | org.json.JSONException | SecurityException error) {
            toast(getString(R.string.toast_export_failed, String.valueOf(error.getMessage())));
        }
    }

    /** Reads a backup file; only while the coach is stopped, so it does not write over it. */
    private void importFrom(android.net.Uri uri) {
        if (TipService.running) { toast(getString(R.string.toast_import_stop_first)); return; }
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("no file");
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > 8 * 1024 * 1024) throw new IllegalArgumentException(getString(R.string.toast_import_too_big));
            }
            android.content.SharedPreferences store = getSharedPreferences("settings", MODE_PRIVATE);
            toast(Backup.restore(bytes.toString("UTF-8"), store, store).words());
        } catch (IllegalArgumentException error) {
            toast(error.getMessage());
        } catch (java.io.IOException | SecurityException error) {
            toast(getString(R.string.toast_import_failed, String.valueOf(error.getMessage())));
        }
    }

    private void refreshStatus() {
        if (startButton == null) return;
        boolean overlay = Settings.canDrawOverlays(this);
        boolean touch = ChessTouchService.enabled(this);
        boolean connected = ChessTouchService.current() != null;
        if (!touch || connected) touchIdleSince = 0;
        else if (touchIdleSince == 0) touchIdleSince = SystemClock.elapsedRealtime();
        boolean stalled = touchIdleSince != 0 && SystemClock.elapsedRealtime() - touchIdleSince > TOUCH_STALLED_MS;
        overlayStatus.setText(overlay ? getString(R.string.status_overlay_ready) : getString(R.string.status_overlay_needed));
        overlayStatus.setTextColor(overlay ? Ui.GREEN : Ui.TEXT);
        touchStatus.setText(!touch ? getString(R.string.status_touch_needed) : connected ? getString(R.string.status_touch_ready)
                : stalled ? getString(R.string.status_touch_stalled) : getString(R.string.status_touch_connecting));
        touchStatus.setTextColor(touch && connected ? Ui.GREEN : Ui.TEXT);
        boolean notifications = android.os.Build.VERSION.SDK_INT >= 33
                ? checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                : getSystemService(android.app.NotificationManager.class).areNotificationsEnabled();
        notificationStatus.setText(notifications
                ? getString(R.string.status_notifications_on) : getString(R.string.status_notifications_off));
        styleRow(overlayRow, overlayAction, !overlay);
        styleRow(touchRow, touchAction, !touch || stalled);
        styleRow(notificationRow, notificationAction, !notifications);
        restrictedNote.setVisibility(touch ? View.GONE : View.VISIBLE);
        int ready = (overlay ? 1 : 0) + (touch && connected ? 1 : 0) + (TipService.running ? 1 : 0);
        ((LinearLayout.LayoutParams) progressFill.getLayoutParams()).weight = ready;
        progressFill.requestLayout();
        progressLabel.setText(ready + " / 3");
        progressLabel.setTextColor(ready == 3 ? Ui.GREEN : Ui.MUTED);
        screenStatus.setTextColor(TipService.running ? Ui.GREEN : Ui.MUTED);
        screenStatus.setText(TipService.running ? getString(R.string.status_screen_connected, TipService.coachStatus)
                : TipService.lastError != null ? TipService.lastError : getString(R.string.status_screen_off));
        startButton.setEnabled(!preparing && !captureRequested && !TipService.running);
        startButton.setText(TipService.running ? getString(R.string.button_connected) : preparing ? getString(R.string.button_preparing)
                : overlay && touch && connected ? getString(R.string.button_connect) : getString(R.string.setup_prepare));
        setupHint.setText(hint);
        manualButton.setVisibility(touch && connected ? View.GONE : View.VISIBLE);
        manualButton.setEnabled(!preparing && !captureRequested && !TipService.running);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (pending == Pending.OVERLAY || pending == Pending.TOUCH) {
            boolean allowed = pending == Pending.OVERLAY ? Settings.canDrawOverlays(this) : ChessTouchService.enabled(this);
            pending = Pending.NONE;
            if (!allowed) {
                preparing = false;
                hint = getString(R.string.hint_still_needed);
            }
        }
        Log.i("ChessTip", "SETUP_CHECK overlay=" + Settings.canDrawOverlays(this) + " touchEnabled="
                + ChessTouchService.enabled(this) + " touchConnected=" + (ChessTouchService.current() != null));
        handler.post(refresh);
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
