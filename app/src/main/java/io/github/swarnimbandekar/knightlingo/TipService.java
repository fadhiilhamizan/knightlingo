package io.github.swarnimbandekar.knightlingo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.input.InputManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TipService extends Service {
    static final String RESULT_CODE = "capture.resultCode";
    static final String RESULT_DATA = "capture.data";
    private static final String STOP = "io.github.swarnimbandekar.knightlingo.STOP";
    private static final String TAG = "ChessTip";
    private static final String CHANNEL = "chesstip_capture";
    static volatile boolean running;
    static volatile boolean tipOn;
    /** Learn mode: grades the player's moves and the opponent's; remembered between connections. */
    static volatile boolean learnOn;
    static volatile boolean autoPlaying;
    static volatile long frames;
    static volatile int frameWidth;
    static volatile int frameHeight;
    static volatile boolean frameHasContent;
    static volatile String lastError;
    static volatile String coachStatus = "Before game screen connection";
    private volatile String coachDetail = "";

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread imageThread;
    private Handler imageHandler;
    private WindowManager windows;
    private LinearLayout panel;
    private DockButton toggle;
    private DockButton autoButton;
    private DockButton learnButton;
    private DockButton reviewButton;
    private View dotView;
    /** The colour chip in the status row: shows the detected side, and swaps it when tapped. */
    private TextView sideChip;
    private String sideChipKey = "";
    /** Set on the main thread when the player swaps sides; the vision thread applies it. */
    private volatile boolean swapSideRequested;
    private volatile long boardSeenAt = -1;
    /** The board the coordinate labels are drawn on, {left, top, size} on screen, or null when hidden. */
    private volatile float[] labelsShown;
    /** Board coordinates (a–h, 1–8) are off until the player turns them on; the choice is kept. */
    private boolean coordsOn;
    private static final long LABEL_HOLD_MS = 2500;
    private TextView coordsChip;
    private TextView foldLabel;
    private CappedScroll cardScroll;
    /** The dock's second layer, below the buttons: the full card when the status is tapped. */
    private LinearLayout cardBody;
    private Object cardKey;
    private ReviewSheet reviewSheet;
    private TextView frameLabel;
    private ArrowView arrow;
    private WindowManager.LayoutParams panelParams;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private long lastFrameCheck;
    private final Object frameLock = new Object();
    private Image held;
    private final Runnable heartbeat = this::processHeld;
    private volatile boolean releasing;
    private BoardVision vision;
    private GameTracker tracker;
    private volatile BoardVision.Observation observedBoard;
    private volatile String observedFen;
    private volatile boolean observedWhiteBottom;
    private volatile boolean reliable;
    private volatile long observedAt;
    private volatile boolean myTurn;
    private final ExecutorService engineWorker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean analyzing = new AtomicBoolean();
    private volatile StockfishEngine engine;
    /** Engine analyses and the learning-mode state (grades, review) for this connection. */
    private final LearnSession session = new LearnSession();
    /** A finished game's review waiting to be shown; shown by the dock in Learn mode. */
    volatile LearnSession.Finished reviewToShow;
    private volatile long engineRetryAt;
    /** The card under the status line is open, as in the extension; tapping the status folds it. */
    private boolean expanded = true;
    private volatile boolean capturedVisible = true;
    private volatile int probeX = -1, probeY = -1;
    private volatile boolean wholeScreenDetected;
    /**
     * Android 13 can only share the whole display, which includes our own overlays. The dock and
     * the review are then kept out of the capture, and the hint arrow steps aside for clean reads.
     */
    private final boolean fullDisplay = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
    /** Frames can lag the screen by a few vsyncs; reads right after the arrow changes are skipped. */
    private static final long ARROW_SETTLE_MS = 160;
    private volatile ArrowGuard.Shown arrowShown;
    private volatile long arrowChangedAt;
    private volatile boolean arrowSuppressed;
    private int[] cleanSamples;
    /** Reused copy of the frame's pixels (image thread only). */
    private byte[] pixelCopy;
    private ArrowGuard.Region cleanRegion;
    private BoardVision.Observation cleanObservation;
    private final AutoPlay auto = new AutoPlay();
    private final PanelStatus panelStatus = new PanelStatus();
    private long statusWindowAt = -1;
    private volatile AutoPlay.Position autoPosition;
    private boolean observedTerminal;
    private boolean autoButtonActive;
    private String promotionHandledFen;
    private String inputWait = "";
    private long inputWaitAt = -1;
    private volatile String visionIssue = "";
    private volatile long unreadableSince = -1;
    private long failedReadMillis;
    private long lastVisionIssueAt;
    private long boardReads;
    private boolean panelInteracting;
    private final Runnable autoLoop = new Runnable() {
        @Override public void run() {
            if (!running || releasing) return;
            runAuto();
            showCurrentTip();
            main.postDelayed(this, auto.enabled() ? 100 : 250);
        }
    };

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() {
            Log.i(TAG, "CAPTURE_STOPPED_BY_SYSTEM");
            stopSelf();
        }

        @Override public void onCapturedContentResize(int width, int height) {
            if (imageHandler != null) imageHandler.post(() -> resizeCapture(width, height));
        }

        @Override public void onCapturedContentVisibilityChanged(boolean visible) {
            capturedVisible = visible;
            Log.i(TAG, "CAPTURE_VISIBILITY " + visible);
            if (!visible) {
                reliable = false;
                autoPosition = null;
                if (auto.enabled()) waitForInput("Waiting for the game screen.\nWe’ll continue when you return.", SystemClock.elapsedRealtime());
                coachStatus = "Return to the Duolingo screen";
                coachDetail = "";
                showCurrentTip();
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        windows = getSystemService(WindowManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Screen connection status", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        if (!Settings.canDrawOverlays(this)) {
            fail("Display-over-other-apps permission is required. Allow it in the app and try again.", null);
            return START_NOT_STICKY;
        }
        Intent captureData = intent.getParcelableExtra(RESULT_DATA, Intent.class);
        if (captureData == null) {
            fail("Please restart the screen connection.", null);
            return START_NOT_STICKY;
        }
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(
                    intent.getIntExtra(RESULT_CODE, 0), captureData);
            projection.registerCallback(projectionCallback, main);
            frames = 0;
            frameWidth = 0;
            frameHeight = 0;
            frameHasContent = false;
            tipOn = false;
            learnOn = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("learnOn", false);
            coordsOn = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("coordsOn", false);
            autoPlaying = false;
            lastError = null;
            coachStatus = "Waiting for the first screen";
            coachDetail = "";
            vision = new BoardVision(getAssets().open("pieces.bin"));
            android.content.SharedPreferences saved = getSharedPreferences("game", MODE_PRIVATE);
            tracker = new GameTracker(saved.getString("fen", null), saved.getBoolean("whiteBottom", true));
            releasing = false;
            imageThread = new HandlerThread("ChessTip-Frames");
            imageThread.start();
            imageHandler = new Handler(imageThread.getLooper());
            Rect bounds = windows.getMaximumWindowMetrics().getBounds();
            reader = newReader(bounds.width(), bounds.height());
            display = projection.createVirtualDisplay("ChessTip-ConnectionTest", bounds.width(), bounds.height(),
                    getResources().getDisplayMetrics().densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, imageHandler);
            running = true;
            showPanel();
            main.postDelayed(autoLoop, 200);
            Log.i(TAG, "CAPTURE_STARTED");
        } catch (RuntimeException | IOException error) {
            fail("Screen connection failed. Please restart the connection.", error);
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, TipService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Knightlingo · Chess coach")
                .setContentText("Receiving screen · Long-press the Tip button to stop")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private ImageReader newReader(int width, int height) {
        ImageReader result = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        result.setOnImageAvailableListener(source -> {
            try {
                Image latest = source.acquireLatestImage();
                if (latest == null) return;
                // Keep the newest frame. The screen stops producing frames once it is still, so the
                // last frame of a move must stay available for the heartbeat to read again.
                synchronized (frameLock) { closeHeld(); held = latest; }
                processHeld();
            } catch (IllegalStateException error) {
                if (!releasing) Log.w(TAG, "Frame reader closed while resizing", error);
            }
        }, imageHandler);
        return result;
    }

    private void closeHeld() {
        if (held == null) return;
        try { held.close(); } catch (RuntimeException ignored) { }
        held = null;
    }

    private void processHeld() {
        if (releasing) return;
        synchronized (frameLock) {
            if (held == null) return;
            long now = SystemClock.elapsedRealtime();
            // A full-screen board search costs ~2 s; while no board is visible (result screen,
            // menus) back off so the phone is not kept at full CPU.
            long interval = Math.max(autoPlaying ? 250 : 500, Math.min(3000, failedReadMillis * 2));
            imageHandler.removeCallbacks(heartbeat);
            if (now - lastFrameCheck < interval) {
                imageHandler.postDelayed(heartbeat, interval - (now - lastFrameCheck));
                return;
            }
            lastFrameCheck = now;
            try {
                Image image = held;
                frameWidth = image.getWidth();
                frameHeight = image.getHeight();
                frameHasContent = hasVisiblePixels(image);
                frames++;
                if (frames == 1) Log.i(TAG, "FRAME_READY " + frameWidth + "x" + frameHeight + " content=" + frameHasContent);
                readBoard(image);
            } catch (IllegalStateException error) {
                if (!releasing) Log.w(TAG, "Frame invalid while reading", error);
                held = null;
            } catch (RuntimeException error) {
                Log.e(TAG, "BOARD_READ_ERROR", error);
            }
            // A still screen sends no new frames; keep re-reading the last one so the board stays
            // confirmed and the tip never goes stale in the middle of a game.
            imageHandler.postDelayed(heartbeat, interval);
        }
    }

    private void readBoard(Image image) {
        if (!capturedVisible) return;
        // One bulk copy per read: the vision samples hundreds of thousands of pixels, and reading
        // each through the direct buffer and Image.Plane getters took about a second per frame.
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer source = plane.getBuffer().duplicate();
        source.rewind();
        int length = source.remaining();
        if (pixelCopy == null || pixelCopy.length < length) pixelCopy = new byte[length];
        source.get(pixelCopy, 0, length);
        byte[] pixels = pixelCopy;
        int stride = plane.getRowStride(), step = plane.getPixelStride();
        int width = image.getWidth(), height = image.getHeight();
        BoardVision.Frame frame = new BoardVision.Frame() {
            @Override public int width() { return width; }
            @Override public int height() { return height; }
            @Override public int rgb(int x, int y) {
                int offset = y * stride + x * step;
                return (pixels[offset] & 255) << 16 | (pixels[offset + 1] & 255) << 8 | pixels[offset + 2] & 255;
            }
        };
        // Only the selected Duolingo task may be captured. A full-display capture includes our
        // mint button, then our arrows, creating a recognition feedback loop. Fail with a stable
        // instruction instead of repeatedly hiding and repainting a move.
        if (!fullDisplay && tipOn && probeX >= 0 && probeX < frame.width() && probeY >= 0 && probeY < frame.height()) {
            int pixel = frame.rgb(probeX, probeY);
            if (Math.abs(((pixel >> 16) & 255) - android.graphics.Color.red(Ui.PROBE)) < 8
                    && Math.abs(((pixel >> 8) & 255) - android.graphics.Color.green(Ui.PROBE)) < 8
                    && Math.abs((pixel & 255) - android.graphics.Color.blue(Ui.PROBE)) < 8) {
                wholeScreenDetected = true;
            }
        }
        if (wholeScreenDetected) {
            reliable = false;
            autoPosition = null;
            coachStatus = "Full-screen sharing was selected";
            main.post(this::showCurrentTip);
            return;
        }
        android.view.WindowMetrics metrics = windows.getMaximumWindowMetrics();
        Rect screen = metrics.getBounds();
        android.graphics.Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
        float scale = screen.width() / (float) image.getWidth();
        int captureHeight = Math.round(image.getHeight() * scale);
        int offset = Math.abs(captureHeight - (screen.height() - insets.top - insets.bottom)) <= 3
                || Math.abs(captureHeight - (screen.height() - insets.top)) <= 3 ? insets.top : 0;
        float[] labelled = labelsShown;
        if (fullDisplay && labelled != null) {
            // Our own a–h / 1–8 labels are in this frame too: read each label box from beside it.
            frame = BoardLabels.masked(frame, BoardLabels.boxes(labelled[0] / scale, (labelled[1] - offset) / scale,
                    labelled[2] / scale, 2));
        }
        ArrowGuard.Shown shown = arrowShown;
        if (fullDisplay) {
            // Our own arrow is in this frame: never read pieces through it.
            if (SystemClock.elapsedRealtime() - arrowChangedAt < ARROW_SETTLE_MS) return;
            if (shown != null && (cleanObservation == null || ArrowGuard.changed(cleanSamples, frame, cleanRegion, shown))) {
                main.post(() -> { arrowSuppressed = true; showCurrentTip(); });
                return;
            }
        }
        long readStarted = SystemClock.elapsedRealtime();
        BoardVision.Observation observation;
        long readMillis = 0;
        if (fullDisplay && shown != null) {
            observation = cleanObservation; // unchanged around the arrow: still the clean read
            failedReadMillis = 0;
        } else {
            boardReads++;
            observation = vision.read(frame);
            readMillis = SystemClock.elapsedRealtime() - readStarted;
            failedReadMillis = observation == null ? readMillis : 0;
            if (observation != null) {
                if (fullDisplay) {
                    cleanRegion = new ArrowGuard.Region(observation.left(), observation.top(), observation.size(), scale, offset);
                    cleanSamples = ArrowGuard.sample(frame, cleanRegion);
                }
                observation = new BoardVision.Observation(Math.round(observation.left() * scale),
                        Math.round(observation.top() * scale) + offset, Math.round(observation.size() * scale),
                        observation.cells(), observation.error(), observation.selectedCell(), observation.uncertain(),
                        observation.highlight());
            }
            if (fullDisplay) {
                cleanObservation = observation;
                if (arrowSuppressed) main.post(() -> { arrowSuppressed = false; showCurrentTip(); });
            }
        }
        observedAt = SystemClock.elapsedRealtime();
        if (observation != null) boardSeenAt = observedAt;
        if (swapSideRequested) {
            swapSideRequested = false;
            boolean side = !tracker.whiteBottom();
            tracker.setSide(side, observation);
            observedFen = null; // the next confirmed position starts the game's review over
            Log.i(TAG, "SIDE_SET_BY_PLAYER " + (side ? "White" : "Black"));
        }
        reliable = tracker.accept(observation);
        if (!reliable) {
            if (unreadableSince < 0) unreadableSince = observedAt;
            autoPosition = null;
            coachStatus = observation == null ? "Reading the board" : "Confirming the move sequence";
            coachDetail = observation == null ? "Close anything covering\nthe board" : "Connect from the first screen\nof a new game";
            String issue = observation == null ? vision.lastIssue : "Stabilizing the board or confirming legal moves (" + tracker.lastEvent + ")";
            long now = SystemClock.elapsedRealtime();
            if (!issue.equals(visionIssue) || now - lastVisionIssueAt > 5000) {
                Log.i(TAG, "BOARD_WAIT " + issue + " reads=" + boardReads + " readMs=" + readMillis);
                lastVisionIssueAt = now;
            }
            visionIssue = issue;
            main.post(this::showCurrentTip);
            return;
        }
        unreadableSince = -1;
        if (!visionIssue.isEmpty()) { Log.i(TAG, "BOARD_RECOVERED reads=" + boardReads + " readMs=" + readMillis); visionIssue = ""; }
        observedBoard = observation;
        observedWhiteBottom = tracker.whiteBottom();
        myTurn = tracker.myTurn();
        String fen = tracker.fen();
        if (!fen.equals(observedFen)) {
            String previous = observedFen;
            observedFen = fen;
            observedTerminal = tracker.terminal();
            getSharedPreferences("game", MODE_PRIVATE).edit().putString("fen", fen).putBoolean("whiteBottom", observedWhiteBottom).apply();
            Log.i(TAG, "BOARD_CONFIRMED " + tracker.sideName() + " " + fen + " event=" + tracker.lastEvent);
            session.onPosition(previous, fen, tracker.lastEvent, observedWhiteBottom, autoPlaying);
            checkReview();
        }
        coachStatus = observedTerminal ? "Game over" : myTurn ? "Your turn" : "Opponent’s turn";
        coachDetail = "";
        autoPosition = new AutoPlay.Position(fen, observedWhiteBottom, myTurn, observedAt,
                observation.left(), observation.top(), observation.size(), observation.selectedCell(), observedTerminal);
        main.post(this::showCurrentTip);
        requestAnalysis();
    }

    /** The analysis of the confirmed position, if the engine has finished it. */
    private LearnSession.Analysis current() {
        LearnSession.Analysis analysis = session.analysis(observedFen);
        return analysis == null || analysis.tip() == null ? null : analysis;
    }

    /**
     * Sends the next due position to the engine, one at a time: the player's turn first (for Hint,
     * Learn and Auto-play), then the positions Learn mode still needs to grade moves.
     */
    private void requestAnalysis() {
        if (!running || SystemClock.elapsedRealtime() < engineRetryAt) return;
        String fen = session.wanted(observedFen, reliable, myTurn, observedTerminal, tipOn || learnOn || autoPlaying);
        if (fen == null || !analyzing.compareAndSet(false, true)) return;
        engineWorker.execute(() -> {
            try {
                if (engine == null) engine = new StockfishEngine(new File(getApplicationInfo().nativeLibraryDir, "libstockfish.so"));
                if (releasing) return;
                StockfishEngine.Result result = engine.analyze(fen);
                if (releasing) return;
                LearnSession.Analysis analysis = session.store(fen, result);
                lastError = null;
                if (analysis.tip() != null) Log.i(TAG, "ENGINE_BESTMOVE " + result.move() + " depth=" + result.depth()
                        + " score=" + Coach.formatScore(result.score()));
                else Log.w(TAG, "ENGINE_NO_TIP move=" + result.move() + " fen=" + fen);
                logGrades();
            } catch (IOException | InterruptedException | RuntimeException error) {
                if (!releasing) {
                    lastError = "Engine hiccup · Retrying";
                    engineRetryAt = SystemClock.elapsedRealtime() + 1500;
                    Log.e(TAG, "ENGINE_ERROR", error);
                    // A timed-out or crashed engine may still emit stale output; start a clean one next time.
                    if (engine != null) { engine.close(); engine = null; }
                }
            } finally {
                analyzing.set(false);
                if (releasing && engine != null) engine.close();
                main.post(() -> { checkReview(); runAuto(); showCurrentTip(); requestAnalysis(); });
            }
        });
    }

    private Coach.Entry loggedVerdict, loggedOpponentVerdict;

    /** Logs each new grade once (the dock shows them from Phase 3 on). */
    private void logGrades() {
        Coach.Entry mine = session.verdict(), theirs = session.opponentVerdict();
        if (mine != null && mine != loggedVerdict) {
            loggedVerdict = mine;
            Log.i(TAG, "GRADED " + mine.moveLabel() + " " + mine.san() + " " + mine.kind() + " best=" + mine.bestSan()
                    + " drop=" + String.format(java.util.Locale.ROOT, "%.3f", mine.drop()));
        }
        if (theirs != null && theirs != loggedOpponentVerdict) {
            loggedOpponentVerdict = theirs;
            Log.i(TAG, "GRADED_OPPONENT " + theirs.moveLabel() + " " + theirs.san() + " " + theirs.kind() + " best=" + theirs.bestSan());
        }
    }

    /** Takes the finished game's review once it is complete, for the dock to show. */
    private void checkReview() {
        LearnSession.Finished due = session.reviewDue(auto.waitingForNextGame());
        if (due == null) return;
        reviewToShow = due;
        main.post(() -> {
            LearnSession.Finished review = reviewToShow;
            reviewToShow = null;
            if (review != null && reviewSheet != null && running && !releasing) reviewSheet.show(review, true, "Game review");
        });
        Log.i(TAG, "REVIEW_READY moves=" + due.mine().total() + " accuracy=" + due.mine().accuracy()
                + " opponentAccuracy=" + due.opponent().accuracy());
    }

    /** Learn mode on or off; Hint is left as it is, so both can run together. */
    private void setLearn(boolean enabled) {
        learnOn = enabled;
        panelStatus.reset();
        styleLearnButton();
        getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("learnOn", enabled).apply();
        Log.i(TAG, enabled ? "LEARN_ON" : "LEARN_OFF");
        requestAnalysis();
        showCurrentTip();
    }

    private void showCurrentTip() {
        if (!running || releasing || frameLabel == null) return;
        long now = SystemClock.elapsedRealtime();
        LearnSession.Analysis analysis = current();
        boolean fresh = now - observedAt < 1500;
        boolean ready = tipOn && reliable && fresh && myTurn && inputWait.isEmpty() && analysis != null;
        boolean waiting = auto.enabled() && (!inputWait.isEmpty() || auto.waitingForBoard() || auto.waitingForMove());
        AutoPlay.Position position = autoPosition;
        ChessTouchService touch = ChessTouchService.current();
        long windowAt = touch == null ? 0 : touch.windowChangedAt();
        if (statusWindowAt != windowAt || !capturedVisible || wholeScreenDetected || !inputWait.isEmpty()) {
            panelStatus.reset();
            statusWindowAt = windowAt;
        }
        String side = ""; // the colour has its own chip in the status row
        updateSideChip(now);
        boolean learning = learnOn && !auto.enabled() && reliable && !observedTerminal && !ready;
        String pending = learning ? session.pendingSan() : null;
        String label = auto.waitingForNextGame() ? "Game over"
                : auto.promotionPending() ? side + "Choose a promotion"
                : waiting ? side + (auto.waitingForMove() ? "Checking the move…" : !inputWait.isEmpty() ? "Waiting" : "Re-reading the board…")
                : pending != null ? "Grading " + pending + "…"
                : learning ? side + (myTurn ? (tipOn ? "Your turn · finding a hint…" : "Your turn · guess!") : "Opponent’s turn")
                : ready ? side + "Your turn"
                : auto.enabled() && reliable && !observedTerminal ? side + (myTurn ? "Auto is thinking…" : "Auto · opponent’s turn")
                : tipOn && reliable && myTurn && !observedTerminal && lastError == null ? side + "Thinking…"
                : (reliable ? side : "") + coachStatus;
        String detail = wholeScreenDetected ? "Disconnect, then reconnect with ‘Single app → Duolingo’."
                : !inputWait.isEmpty() ? inputWait : auto.promotionPending() ? "Pick the promotion piece on the board."
                : auto.waitingForNextGame() ? "Open a new game to continue."
                : auto.waitingForBoard() ? boardHint(now).trim()
                : auto.waitingForMove() || ready || learning || auto.enabled() ? ""
                : lastError != null ? lastError : !auto.note().isEmpty() ? auto.note()
                : !reliable ? (coachDetail.isEmpty() ? "Keep the whole board visible on screen." : coachDetail.replace('\n', ' ')) + boardHint(now)
                : observedTerminal ? (session.hasReview() ? "Tap 📊 Review to see how you did." : "")
                : !tipOn && myTurn ? "Tap ♞ Hint for the best move, or 🎓 Learn to practise guessing it." : "";
        PanelStatus.Text shown = panelStatus.update(now, new PanelStatus.Text(label, detail), waiting || !reliable || !fresh);
        int dot = wholeScreenDetected || lastError != null ? Ui.RED : ready ? Ui.GREEN
                : waiting || (tipOn || learnOn) && !reliable || tipOn && myTurn && !observedTerminal ? Ui.YELLOW
                : auto.enabled() || auto.waitingForNextGame() ? Ui.BLUE : pending != null || learning && myTurn ? Ui.PURPLE
                : observedTerminal && reliable ? Ui.GREEN : tipOn ? Ui.GREEN : Ui.SUBTLE;
        ((android.graphics.drawable.GradientDrawable) dotView.getBackground()).setColor(dot);
        if (!android.text.TextUtils.equals(frameLabel.getText(), shown.label())) {
            frameLabel.setText(shown.label());
            Log.i(TAG, "PANEL_STATUS " + shown.label().replace('\n', '|'));
        }
        List<CoachCards.Card> cards = new java.util.ArrayList<>();
        Coach.Entry theirs = learnOn && !auto.enabled() && reliable ? session.opponentVerdict() : null;
        if (ready) {
            cards.add(CoachCards.tip(analysis.fen(), analysis.tip(), analysis.result()));
            if (theirs != null) cards.add(CoachCards.opponent(theirs));
        } else if (pending != null) {
            cards.add(CoachCards.note("Comparing your move with Stockfish."));
        } else if (learning) {
            Coach.Entry verdict = session.verdict();
            if (verdict != null) cards.add(CoachCards.verdict(verdict, "Your last move"));
            else if (myTurn) cards.add(CoachCards.note("Play your move; Stockfish will grade it.\nStuck? Tap ♞ Hint."));
            if (theirs != null) cards.add(CoachCards.opponent(theirs));
        } else if (!shown.detail().isEmpty()) {
            cards.add(CoachCards.note(shown.detail()));
        }
        foldLabel.setVisibility(cards.isEmpty() ? View.GONE : View.VISIBLE);
        foldLabel.setText(expanded ? "▾" : "▸");
        showCards(expanded ? cards : List.of());
        // a–h and 1–8 on the board, which Duolingo leaves out, so the squares named in hints can be found.
        // Each move leaves the board unconfirmed for a moment (the piece slides, the position is
        // checked); keep the labels on the board as last confirmed until no board has been seen
        // for LABEL_HOLD_MS, so they do not blink with every move.
        boolean boardInView = boardSeenAt >= 0 && now - boardSeenAt < LABEL_HOLD_MS;
        BoardVision.Observation labelBoard = coordsOn && boardInView && capturedVisible && !wholeScreenDetected ? observedBoard : null;
        if (labelBoard != null) ensureArrow();
        if (arrow != null) arrow.labels(labelBoard, observedWhiteBottom);
        labelsShown = labelBoard == null || arrow == null ? null : new float[]{labelBoard.left(), labelBoard.top(), labelBoard.size()};
        ArrowGuard.Shown drawn = null;
        if (ready && !(fullDisplay && arrowSuppressed)) {
            ensureArrow();
            BoardVision.Observation board = observedBoard;
            if (arrow != null && board != null) {
                arrow.update(board, analysis.tip(), observedWhiteBottom);
                drawn = new ArrowGuard.Shown(board.left(), board.top(), board.size(), analysis.tip().move(), observedWhiteBottom);
            }
        } else if (arrow != null) arrow.update(null, null, true);
        if (!java.util.Objects.equals(drawn, arrowShown)) {
            arrowShown = drawn;
            arrowChangedAt = SystemClock.elapsedRealtime();
        }
        updateAutoButton();
    }

    /** After a few seconds without a readable board, say why so a stall is never silent. */
    private String boardHint(long now) {
        long since = unreadableSince;
        String issue = visionIssue;
        if (since < 0 || now - since < 4000 || issue.isEmpty()) return "";
        if (issue.startsWith("cell=")) {
            String[] cell = issue.substring(5, issue.indexOf(' ')).split(",");
            int row = Integer.parseInt(cell[0]), col = Integer.parseInt(cell[1]);
            char file = (char) (observedWhiteBottom ? 'a' + col : 'h' - col);
            char rank = (char) (observedWhiteBottom ? '8' - row : '1' + row);
            return "\nToo many unclear squares, e.g. " + file + rank + ".";
        }
        if (issue.startsWith("Stabilizing")) return "\nThe moves on screen don’t match yet.";
        return "\n" + issue + ".";
    }

    private void runAuto() {
        if (!running || releasing || !auto.enabled() || panelInteracting) return;
        long now = SystemClock.elapsedRealtime();
        if (!capturedVisible || wholeScreenDetected) {
            waitForInput(wholeScreenDetected ? "Reconnect the screen with\n‘Single app → Duolingo’." : "Waiting for the game screen.\nWe’ll continue when you return.", now);
            return;
        }
        ChessTouchService touch = ChessTouchService.current();
        if (touch == null) {
            waitForInput(ChessTouchService.enabled(this) ? "Reconnecting the touch service…" : "Enable Auto-play touch permission\nin the app.", now);
            return;
        }
        ChessTouchService.Foreground state = touch.foreground();
        if (state != ChessTouchService.Foreground.MATCH && !(auto.promotionPending() && state == ChessTouchService.Foreground.PROMOTION)) {
            waitForInput("Waiting for the chess game screen.\nAuto-play will continue when it opens.", now);
            return;
        }
        AutoPlay.Position position = autoPosition;
        if (position != null && position.seenAt() <= touch.windowChangedAt()) {
            waitForInput("Re-checking the board\non the new game screen.", now);
            return;
        }
        if (!inputWait.isEmpty()) Log.i(TAG, "AUTO_INPUT_READY " + state);
        inputWait = "";
        inputWaitAt = -1;
        if (auto.promotionPending() && !java.util.Objects.equals(promotionHandledFen, auto.pendingFen())
                && touch.choosePromotion(auto.promotionPiece())) promotionHandledFen = auto.pendingFen();
        LearnSession.Analysis analysis = current();
        AutoPlay.Action action = auto.next(now, position,
                analysis == null ? null : analysis.fen(), analysis == null ? null : analysis.tip(), true);
        autoPlaying = auto.enabled();
        if (action == null) return;
        if (panelCovers(action.fromX(), action.fromY()) || panelCovers(action.toX(), action.toY())) {
            auto.defer(action, now);
            waitForInput("Move the panel off the board\n(or close the review) to continue.", now);
            return;
        }
        Log.i(TAG, "AUTO_TAP_MOVE " + action.move() + " selected=" + action.sourceSelected() + " attempt=" + action.attempt());
        Runnable destination = () -> {
            if (!auto.pending(action) || releasing) return;
            if (panelInteracting || !capturedVisible || wholeScreenDetected || panelCovers(action.toX(), action.toY())) {
                finishMove(action, false);
                return;
            }
            touch.tap(action.toX(), action.toY(), success -> finishMove(action, success));
        };
        if (action.sourceSelected()) destination.run();
        else touch.tap(action.fromX(), action.fromY(), success -> {
            if (!auto.pending(action)) return;
            if (!success) finishMove(action, false);
            else main.postDelayed(destination, 300);
        });
    }

    /** True when the dock (with its card) or the review sheet lies over this screen point. */
    private boolean panelCovers(int x, int y) {
        if (reviewSheet != null && reviewSheet.covers(x, y)) return true;
        int[] location = new int[2];
        panel.getLocationOnScreen(location);
        return new Rect(location[0], location[1], location[0] + panel.getWidth(), location[1] + panel.getHeight()).contains(x, y);
    }

    private void finishMove(AutoPlay.Action action, boolean success) {
        boolean pending = auto.pending(action);
        auto.complete(action, success, SystemClock.elapsedRealtime());
        autoPlaying = auto.enabled();
        if (success && pending) Log.i(TAG, "AUTO_MOVE_SENT " + action.move());
        else if (pending) Log.i(TAG, "AUTO_TOUCH_WAIT " + action.move());
        showCurrentTip();
    }

    private void waitForInput(String message, long now) {
        auto.waitForInput(now);
        if (inputWaitAt < 0) { inputWaitAt = now; Log.i(TAG, "AUTO_WAIT_INPUT " + message); }
        inputWait = message;
    }

    private void toggleAuto() {
        if (auto.enabled()) { pauseAuto("Auto-play stopped · You can play manually"); return; }
        auto.start(SystemClock.elapsedRealtime());
        panelStatus.reset();
        autoPlaying = true;
        inputWait = "";
        inputWaitAt = -1;
        promotionHandledFen = null;
        requestAnalysis();
        Log.i(TAG, "AUTO_STARTED");
        runAuto();
        showCurrentTip();
    }

    /** The a1 chip: blue when the board coordinates are shown. */
    private void styleCoordsChip() {
        if (coordsChip == null) return;
        android.graphics.drawable.GradientDrawable pill = Ui.background(coordsOn ? Ui.BLUE : 0xff131f24, 99, this);
        pill.setStroke(Ui.dp(this, 1), coordsOn ? Ui.BLUE : Ui.LINE);
        coordsChip.setBackground(pill);
        coordsChip.setTextColor(coordsOn ? 0xffffffff : Ui.MUTED);
        coordsChip.setContentDescription(coordsOn ? "Board coordinates shown. Tap to hide." : "Show board coordinates a to h and 1 to 8.");
    }

    /** The player says the detected colour is wrong: read the board again with the other side down. */
    private void swapSide() {
        if (auto.enabled()) pauseAuto("Colour changed · tap Auto to play on");
        swapSideRequested = true;
        sideChipKey = "";
        showCurrentTip();
    }

    /** Shows the side chip once a board has been seen lately, so a wrong side can be fixed even while it blocks reading. */
    private void updateSideChip(long now) {
        if (sideChip == null || tracker == null) return;
        boolean seen = boardSeenAt >= 0 && now - boardSeenAt < 3000 && capturedVisible && !wholeScreenDetected;
        boolean white = swapSideRequested != tracker.whiteBottom();
        boolean manual = swapSideRequested || "manual".equals(tracker.sideSource);
        String key = seen ? (white ? "w" : "b") + (manual ? "!" : "") : "";
        if (key.equals(sideChipKey)) return;
        sideChipKey = key;
        sideChip.setVisibility(seen ? View.VISIBLE : View.GONE);
        if (!seen) return;
        sideChip.setText((white ? "♔ White" : "♚ Black") + "  ⇄");
        android.graphics.drawable.GradientDrawable pill = Ui.background(0xff131f24, 99, this);
        pill.setStroke(Ui.dp(this, 1), manual ? Ui.BLUE : Ui.LINE);
        sideChip.setBackground(pill);
        sideChip.setContentDescription((white ? "White" : "Black") + ". Tap to swap sides.");
    }

    private void pauseAuto(String message) {
        if (!auto.enabled()) return;
        auto.pause(message);
        panelStatus.reset();
        autoPlaying = false;
        inputWait = "";
        inputWaitAt = -1;
        Log.i(TAG, "AUTO_PAUSED " + message);
        showCurrentTip();
    }

    private void updateAutoButton() {
        if (autoButton == null) return;
        if (autoButtonActive != auto.enabled()) {
            autoButtonActive = auto.enabled();
            styleAutoButton();
        }
    }

    private void styleAutoButton() {
        autoButton.setLabel(autoButtonActive ? "■" : "▶︎", autoButtonActive ? "Stop" : "Auto");
        autoButton.setOn(autoButtonActive);
    }

    /** The Hint button always keeps its PROBE rim; see {@link #updateProbe()}. */
    private void styleToggle(boolean on) {
        toggle.setOn(on);
    }

    private static boolean hasVisiblePixels(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer();
        int stride = plane.getRowStride();
        int step = plane.getPixelStride();
        for (int row = 1; row <= 8; row++) {
            for (int column = 1; column <= 8; column++) {
                int offset = (image.getHeight() * row / 9) * stride + (image.getWidth() * column / 9) * step;
                if (offset + 2 < pixels.limit()
                        && ((pixels.get(offset) & 255) > 20 || (pixels.get(offset + 1) & 255) > 20 || (pixels.get(offset + 2) & 255) > 20)) {
                    return true;
                }
            }
        }
        return false;
    }

    private synchronized void resizeCapture(int width, int height) {
        if (releasing || display == null || width <= 0 || height <= 0) return;
        if (reader != null && reader.getWidth() == width && reader.getHeight() == height) return;
        autoPosition = null;
        main.post(() -> { if (auto.enabled()) waitForInput("The screen size changed.\nRe-checking the board.", SystemClock.elapsedRealtime()); });
        ImageReader previous = reader;
        synchronized (frameLock) { closeHeld(); }
        reader = newReader(width, height);
        display.resize(width, height, getResources().getDisplayMetrics().densityDpi);
        display.setSurface(reader.getSurface());
        if (previous != null) previous.close();
        Log.i(TAG, "CAPTURE_RESIZED " + width + "x" + height);
        main.post(() -> { keepPanelOnScreen(); fitCard(); });
    }

    /**
     * The dock, as in extension/src/dock.js: four labelled buttons (Hint, Auto, Learn, Review), a
     * status line with a coloured dot, and a card below it that tapping the status folds.
     */
    private void showPanel() {
        int width = Math.min(Ui.dp(this, 296), windows.getMaximumWindowMetrics().getBounds().width() - Ui.dp(this, 16));
        panel = Ui.column(this);
        int pad = Ui.dp(this, 10);
        panel.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable glass = Ui.background(0xf0131f24, 18, this);
        glass.setStroke(Ui.dp(this, 1), 0x24ffffff);
        panel.setBackground(glass);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));
        toggle = new DockButton(this, "♞", "Hint", Ui.GREEN, Ui.PROBE);
        autoButton = new DockButton(this, "▶︎", "Auto", Ui.BLUE, Ui.LINE);
        learnButton = new DockButton(this, "🎓", "Learn", Ui.PURPLE, Ui.LINE);
        reviewButton = new DockButton(this, "📊", "Review", Ui.YELLOW, Ui.LINE);
        DockButton[] buttons = {toggle, autoButton, learnButton, reviewButton};
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) params.leftMargin = Ui.dp(this, 6);
            bar.addView(buttons[i], params);
        }
        styleToggle(false);
        styleAutoButton();
        styleLearnButton();
        autoButton.setOnClickListener(view -> toggleAuto());
        learnButton.setOnClickListener(view -> setLearn(!learnOn));
        reviewButton.setOnClickListener(view -> toggleReview());

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = Ui.dp(this, 8);
        panel.addView(status, statusParams);
        dotView = new View(this);
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(Ui.SUBTLE);
        dotView.setBackground(dot);
        status.addView(dotView, new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9)));
        sideChip = Ui.text(this, "", 12, Ui.TEXT, true);
        sideChip.setSingleLine(true);
        sideChip.setIncludeFontPadding(false);
        sideChip.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        sideChip.setVisibility(View.GONE);
        sideChip.setOnClickListener(view -> swapSide());
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
        chipParams.leftMargin = Ui.dp(this, 7);
        status.addView(sideChip, chipParams);
        frameLabel = Ui.text(this, "Waiting for the first screen", 13, Ui.TEXT, true);
        frameLabel.setSingleLine(true);
        frameLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        frameLabel.setIncludeFontPadding(false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.leftMargin = Ui.dp(this, 7);
        status.addView(frameLabel, labelParams);
        foldLabel = Ui.text(this, "▾", 12, Ui.MUTED, true);
        foldLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams foldParams = new LinearLayout.LayoutParams(-2, -2);
        foldParams.leftMargin = Ui.dp(this, 7);
        coordsChip = Ui.text(this, "a1", 11, Ui.MUTED, true);
        coordsChip.setSingleLine(true);
        coordsChip.setIncludeFontPadding(false);
        coordsChip.setPadding(Ui.dp(this, 7), Ui.dp(this, 4), Ui.dp(this, 7), Ui.dp(this, 4));
        coordsChip.setOnClickListener(view -> {
            coordsOn = !coordsOn;
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("coordsOn", coordsOn).apply();
            Log.i(TAG, "COORDINATES " + (coordsOn ? "on" : "off"));
            styleCoordsChip();
            showCurrentTip();
        });
        LinearLayout.LayoutParams coordsParams = new LinearLayout.LayoutParams(-2, -2);
        coordsParams.leftMargin = Ui.dp(this, 7);
        status.addView(coordsChip, coordsParams);
        styleCoordsChip();
        status.addView(foldLabel, foldParams);
        status.setOnClickListener(view -> { expanded = !expanded; panelStatus.reset(); showCurrentTip(); });

        cardScroll = new CappedScroll(this);
        cardScroll.setVisibility(View.GONE);
        cardScroll.setBackground(Ui.background(0x0dffffff, 12, this));
        cardScroll.setClipToOutline(true);
        cardScroll.setVerticalScrollBarEnabled(false);
        cardBody = Ui.column(this);
        cardBody.setPadding(pad, pad, pad, pad);
        cardScroll.addView(cardBody, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, -2);
        scrollParams.topMargin = Ui.dp(this, 8);
        panel.addView(cardScroll, scrollParams);
        reviewSheet = new ReviewSheet(this, windows, this::dockRect);

        panelParams = new WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | Ui.hiddenFromCapture(), PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.LEFT;
        panelParams.x = Math.max(0, windows.getMaximumWindowMetrics().getBounds().width() - width - Ui.dp(this, 8));
        panelParams.y = Ui.dp(this, 12);
        windows.addView(panel, panelParams);
        toggle.setOnClickListener(view -> setTip(!tipOn));
        toggle.setOnLongClickListener(view -> {
            stopSelf();
            return true;
        });
        DragListener drag = new DragListener();
        // Drag from anywhere but the card, which scrolls; a short press stays a tap.
        panel.setClickable(true);
        for (View surface : new View[]{panel, status, toggle, autoButton, learnButton, reviewButton}) surface.setOnTouchListener(drag);
        panel.addOnLayoutChangeListener((view, a, b, c, d, e, f, g, h) -> { keepPanelOnScreen(); updateProbe(); });
        panel.post(this::updateProbe);
        Log.i(TAG, "OVERLAY_VISIBLE");
    }

    /** Where the dock is on screen, for the review card to open next to it. */
    private Rect dockRect() {
        if (panel == null || !panel.isAttachedToWindow()) return null;
        int[] at = new int[2];
        panel.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + panel.getWidth(), at[1] + panel.getHeight());
    }

    /** A scroll view with an adjustable maximum height. */
    private static final class CappedScroll extends android.widget.ScrollView {
        private int maxHeight = Integer.MAX_VALUE;

        CappedScroll(android.content.Context context) { super(context); }

        void setMaxHeight(int value) {
            if (value == maxHeight) return;
            maxHeight = value;
            requestLayout();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
        }
    }

    /**
     * The dock's width follows its content, and the screen turns between portrait and landscape:
     * never let the dock slide past an edge.
     */
    private void keepPanelOnScreen() {
        if (panel == null || !panel.isAttachedToWindow()) return;
        Rect bounds = windows.getMaximumWindowMetrics().getBounds();
        int x = Math.max(0, Math.min(panelParams.x, bounds.width() - panel.getWidth()));
        int y = Math.max(0, Math.min(panelParams.y, bounds.height() - Ui.dp(this, 120)));
        if (x == panelParams.x && y == panelParams.y) return;
        panelParams.x = x;
        panelParams.y = y;
        windows.updateViewLayout(panel, panelParams);
    }

    private final class DragListener implements android.view.View.OnTouchListener {
        private float startX, startY;
        private int originalX, originalY;
        private boolean moved;

        @Override public boolean onTouch(android.view.View view, MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                panelInteracting = true;
                startX = event.getRawX();
                startY = event.getRawY();
                originalX = panelParams.x;
                originalY = panelParams.y;
                moved = false;
                return false;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getRawX() - startX;
                float dy = event.getRawY() - startY;
                if (Math.hypot(dx, dy) > ViewConfiguration.get(TipService.this).getScaledTouchSlop()) {
                    moved = true;
                    view.cancelLongPress();
                }
                if (moved) {
                    android.view.WindowMetrics metrics = windows.getMaximumWindowMetrics();
                    Rect bounds = metrics.getBounds();
                    android.graphics.Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    panelParams.x = Math.max(0, Math.min(bounds.width() - panel.getWidth(), originalX + (int) dx));
                    panelParams.y = Math.max(0, Math.min(bounds.height() - insets.top - insets.bottom - panel.getHeight(), originalY + (int) dy));
                    windows.updateViewLayout(panel, panelParams);
                    panel.post(TipService.this::updateProbe);
                    return true;
                }
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                panelInteracting = false;
                if (moved) {
                    view.setPressed(false);
                    Log.i(TAG, "PANEL_MOVED x=" + panelParams.x + " y=" + panelParams.y);
                    return true;
                }
            }
            return false;
        }
    }

    /** Rebuilds the dock's card only when what it shows changed, and keeps it off the board. */
    private void showCards(List<CoachCards.Card> cards) {
        fitCard();
        StringBuilder key = new StringBuilder();
        for (CoachCards.Card card : cards) {
            key.append(card.caption()).append('|').append(card.badge()).append('|').append(card.title()).append('|')
                    .append(card.note()).append('|').append(card.diagram()).append('|');
            for (String[] row : card.rows()) key.append(String.join("=", row)).append(';');
            key.append('\n');
        }
        String value = key.toString();
        if (value.equals(cardKey)) return;
        cardKey = value;
        if (cards.isEmpty()) { cardBody.removeAllViews(); cardScroll.setVisibility(View.GONE); return; }
        CardViews.show(cardBody, cards, 236);
        cardScroll.setVisibility(View.VISIBLE);
        cardScroll.scrollTo(0, 0);
    }

    /**
     * On a phone the card would soon reach the chessboard; it scrolls instead, ending above the
     * board (or above the bottom of the screen when the dock sits below the board).
     */
    private void fitCard() {
        if (panel == null || cardScroll == null || !panel.isAttachedToWindow()) return;
        int[] at = new int[2];
        panel.getLocationOnScreen(at);
        int top = at[1] + cardScroll.getTop();
        int screen = windows.getMaximumWindowMetrics().getBounds().height();
        BoardVision.Observation board = observedBoard;
        // Stop above the board only when the dock sits over it; in landscape or on a tablet the
        // board is usually beside the dock, and the card may use the full height.
        boolean overBoard = board != null && at[0] < board.left() + board.size() && at[0] + panel.getWidth() > board.left();
        int bottom = overBoard && board.top() > top ? board.top() - Ui.dp(this, 8) : screen - Ui.dp(this, 56);
        cardScroll.setMaxHeight(Math.max(Ui.dp(this, 96), bottom - top - Ui.dp(this, 10)));
    }

    private void styleLearnButton() {
        if (learnButton == null) return;
        learnButton.setOn(learnOn);
    }

    /** 📊: this game's review so far, or the last finished game's before a move is graded here. */
    private void toggleReview() {
        if (reviewSheet.visible()) { reviewSheet.hide(); return; }
        boolean previous = session.showsPreviousGame();
        reviewSheet.show(session.reviewNow(), previous || session.gameOver(), previous ? "Previous game" : "Game review");
        Log.i(TAG, "REVIEW_OPENED previous=" + previous);
    }

    private void setTip(boolean enabled) {
        panelStatus.reset();
        tipOn = enabled;
        styleToggle(enabled);
        if (enabled) requestAnalysis();
        if (!enabled && arrow != null) {
            if (arrow.isAttachedToWindow()) windows.removeView(arrow);
            arrow = null;
        }
        showCurrentTip();
        Log.i(TAG, "TIP_" + (enabled ? "ON" : "OFF"));
    }

    private void updateProbe() {
        if (toggle == null || !toggle.isAttachedToWindow()) return;
        int[] point = new int[2];
        toggle.getLocationOnScreen(point);
        // The opaque PROBE rim sits on the circle's left edge, level with its centre.
        probeX = point[0] + Math.max(1, Ui.dp(this, .5f));
        probeY = point[1] + toggle.getHeight() / 2;
    }

    private void ensureArrow() {
        if (arrow == null) {
            arrow = new ArrowView(this);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.alpha = .7f;
            params.alpha = Math.min(params.alpha, getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch());
            try {
                windows.addView(arrow, params);
            } catch (RuntimeException error) {
                fail("Please check the display-over-other-apps permission again.", error);
                return;
            }
        }
    }

    private void fail(String message, Throwable error) {
        lastError = message;
        Log.e(TAG, message, error);
        stopSelf();
    }

    @Override public synchronized void onDestroy() {
        releasing = true;
        auto.pause("");
        autoPlaying = false;
        running = false;
        tipOn = false;
        reliable = false;
        engineWorker.shutdownNow();
        if (engine != null) engine.close();
        if (arrow != null) {
            if (arrow.isAttachedToWindow()) windows.removeViewImmediate(arrow);
            arrow = null;
        }
        if (panel != null) {
            if (panel.isAttachedToWindow()) windows.removeViewImmediate(panel);
            if (reviewSheet != null) reviewSheet.hide();
            panel = null;
        }
        if (projection != null) projection.unregisterCallback(projectionCallback);
        if (display != null) display.release();
        if (imageHandler != null) imageHandler.removeCallbacksAndMessages(null);
        synchronized (frameLock) { closeHeld(); }
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (imageThread != null) imageThread.quitSafely();
        main.removeCallbacksAndMessages(null);
        frameLabel = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "SERVICE_STOPPED");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
