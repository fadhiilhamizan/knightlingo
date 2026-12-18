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
import android.view.View;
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
    /** How many moves back Duolingo's move history shows (its ‹ › buttons), or 0 for the game itself. */
    private volatile int browsingBack;
    /** The hint last drawn on the player's turn, as {fen, variation}: its line goes on while the opponent thinks. */
    private String[] lastHint;
    /** When an arrow was last drawn, so a re-read (a piece sliding) keeps it rather than blinking. */
    private long arrowDrawnAt = -1;
    private static final long ARROW_HOLD_MS = 1500;
    /** The board the coordinate labels are drawn on, {left, top, size} on screen, or null when hidden. */
    private volatile float[] labelsShown;
    /** The loose-piece dots drawn: board {left, top, size}, its turn, and the squares; null when none. */
    private record DotsShown(float left, float top, float size, boolean whiteBottom, List<String> squares) {}
    private volatile DotsShown dotsShown;
    /** Board coordinates (a–h, 1–8) are off until the player turns them on; the choice is kept. */
    private boolean coordsOn;
    private static final long LABEL_HOLD_MS = 2500;
    private TextView coordsChip, gearChip;
    /** The player's settings (⚙ in the dock); main thread. The engine thread reads its own copies below. */
    private UserSettings settings = new UserSettings();
    private volatile int engineMs = 1000, optionLines = OpponentOptions.LINES;
    private boolean settingsOpen;
    /** The first-run tour: the page shown, or -1 when it is not showing. */
    private int tourStep = -1;
    /** Blocks the player folded to their title, by kind: tip, mine, options, theirs. */
    private final java.util.Set<String> folded = new java.util.HashSet<>();
    /** Step-by-step hints: how far the hint for the current position has been revealed. */
    private String hintFen;
    private int hintStep = 1;
    /** The opponent's option shown on the options card's board, for the position it was picked in. */
    /** The option shown on the board per position (Opponent's options · 1 2 3…), live or in the history. */
    private final java.util.LinkedHashMap<String, Integer> optionPicks = new java.util.LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Integer> eldest) { return size() > 40; }
    };
    /** Earlier dock cards, for ‹ › above the card; a new game starts it afresh. */
    private final InfoHistory history = new InfoHistory();
    private int historyGame = -1;
    private TextView foldLabel;
    /** The dock's second layer, below the buttons: ‹ Latest › and the full card when the status is tapped. */
    private DockCardArea cardArea;
    private ReviewSheet reviewSheet;
    private TextView frameLabel;
    private ArrowView arrow;
    /** Places the dock on screen and drags it; null while the dock is not shown. */
    private DockWindow dockWindow;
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
    /** The position being searched, and whether that search was stopped for a more urgent one. */
    private volatile String searchingFen;
    private volatile boolean searchStopped;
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
    private final Runnable autoLoop = new Runnable() {
        @Override public void run() {
            if (!running || releasing) return;
            runEloGoal();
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
        NotificationChannel channel = new NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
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
        Intent captureData = android.os.Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(RESULT_DATA, Intent.class) : legacyExtra(intent);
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
            settings = UserSettings.load(getSharedPreferences("settings", MODE_PRIVATE));
            loadEloGoal();
            applySettings();
            android.content.SharedPreferences stored = getSharedPreferences("settings", MODE_PRIVATE);
            tourStep = stored.getBoolean("tourDone", false) ? -1 : 0;
            folded.clear();
            for (String kind : stored.getString("folded", "").split(",")) if (!kind.isEmpty()) folded.add(kind);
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
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, getString(R.string.notification_stop), stop).build())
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
            // Battery: with the screen off, or Duolingo not in front, nothing is read; look again
            // now and then (the frames are still delivered, so the capture itself keeps running).
            boolean idle = !screenOn() || !capturedVisible;
            if (idle) interval = IDLE_FRAME_MS;
            imageHandler.removeCallbacks(heartbeat);
            if (now - lastFrameCheck < interval) {
                imageHandler.postDelayed(heartbeat, interval - (now - lastFrameCheck));
                return;
            }
            lastFrameCheck = now;
            if (idle) { imageHandler.postDelayed(heartbeat, interval); return; }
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

    /** Logged once per connection when frames are grainy and get smoothed. */
    private boolean grainLogged;

    /** How often an idle capture is looked at (screen off, Duolingo not in front). */
    private static final long IDLE_FRAME_MS = 3000;

    private boolean screenOn() {
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        return power == null || power.isInteractive();
    }

    private void readBoard(Image image) {
        if (!capturedVisible || cardEnlarged) return;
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
        // A texture over the whole display (Xiaomi's reading mode, "paper") makes every pixel
        // grainy and the board unreadable: smooth such frames first.
        double noise = FrameNoise.estimate(frame);
        if (noise > FrameNoise.SMOOTH_ABOVE) {
            frame = FrameNoise.smoothed(frame, 2);
            if (!grainLogged) { grainLogged = true; Log.i(TAG, "FRAME_GRAIN noise=" + noise + " smoothing"); }
        }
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
        DotsShown marked = dotsShown;
        if (fullDisplay && marked != null) {
            // And the loose-piece dots: each dot's corner is read from the square's edge beside it.
            frame = BoardLabels.masked(frame, BoardLabels.markBoxes(marked.left() / scale, (marked.top() - offset) / scale,
                    marked.size() / scale, marked.whiteBottom(), marked.squares(), 2));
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
            if (captureRequested) { captureRequested = false; writeDebugCapture(frame, observation); }
            failedReadMillis = observation == null ? readMillis : 0;
            if (observation != null) {
                if (fullDisplay) {
                    cleanRegion = new ArrowGuard.Region(observation.left(), observation.top(), observation.size(), scale, offset);
                    cleanSamples = ArrowGuard.sample(frame, cleanRegion);
                }
                observation = new BoardVision.Observation(Math.round(observation.left() * scale),
                        Math.round(observation.top() * scale) + offset, Math.round(observation.size() * scale),
                        observation.cells(), observation.error(), observation.selectedCell(), observation.uncertain(),
                        observation.highlight(), observation.seconds());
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
        int back = reliable ? 0 : tracker.movesBack();
        if (back != browsingBack) Log.i(TAG, "MOVE_HISTORY " + (back > 0 ? back + " back" : "live"));
        browsingBack = back;
        if (back > 0) {
            // Duolingo's ‹ › show an earlier position: nothing is read from it, and the game stays as it was.
            unreadableSince = -1;
            autoPosition = null;
            main.post(this::showCurrentTip);
            return;
        }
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
        if (!running || SystemClock.elapsedRealtime() < engineRetryAt || !screenOn()) return;
        cancelStaleSearch();
        LearnSession.Request request = session.next(observedFen, reliable, myTurn, observedTerminal, tipOn || learnOn || autoPlaying, tipOn && optionLines > 0, tipOn && !fullDisplay);
        if (request == null || !analyzing.compareAndSet(false, true)) return;
        String fen = request.fen();
        engineWorker.execute(() -> {
            try {
                if (engine == null) engine = new StockfishEngine(new File(getApplicationInfo().nativeLibraryDir, "libstockfish.so"));
                if (releasing) return;
                int lines = request.multipv() > 1 ? Math.min(request.multipv(), Math.max(1, optionLines)) : 1;
                searchStopped = false;
                searchingFen = fen;
                StockfishEngine.Result result;
                GameRecord.Line line = request.line();
                try {
                    result = line == null ? engine.analyze(fen, lines, engineMs)
                            : engine.analyze(fen, lines, engineMs, line.start(), line.moves());
                } finally { searchingFen = null; }
                if (releasing) return;
                // Stopped early: too shallow to keep; the position is searched again when it is due.
                if (searchStopped) { Log.i(TAG, "ENGINE_STOPPED " + fen); return; }
                LearnSession.Analysis analysis = session.store(fen, result, request.seen());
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

    /**
     * Stops a search that is not for the position on screen when the player's own turn needs one:
     * the hint (or Auto-play) then waits for no grading or option search to finish first.
     */
    private void cancelStaleSearch() {
        String searching = searchingFen;
        StockfishEngine running = engine;
        if (searching == null || running == null || searchStopped || searching.equals(observedFen)) return;
        boolean turnNeedsSearch = reliable && myTurn && !observedTerminal && observedFen != null
                && (tipOn || learnOn || autoPlaying) && session.turnNeedsSearch(observedFen);
        if (!turnNeedsSearch) return;
        searchStopped = true;
        running.stop();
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
        boolean ready = tipOn && reliable && fresh && myTurn && inputWait.isEmpty() && analysis != null && !cardEnlarged;
        boolean waiting = auto.enabled() && (!inputWait.isEmpty() || auto.waitingForBoard() || auto.waitingForMove());
        AutoPlay.Position position = autoPosition;
        ChessTouchService touch = ChessTouchService.current();
        long windowAt = touch == null ? 0 : touch.windowChangedAt();
        if (statusWindowAt != windowAt || !capturedVisible || wholeScreenDetected || !inputWait.isEmpty()) {
            panelStatus.reset();
            statusWindowAt = windowAt;
        }
        updateSideChip(now);
        boolean learning = learnOn && !auto.enabled() && reliable && !observedTerminal && !ready;
        String pending = learning ? session.pendingSan() : null;
        DockStatus.Shown statusLine = DockStatus.of(new DockStatus.State(
                ready, waiting, learning, pending, tipOn, learnOn, myTurn, reliable, observedTerminal,
                auto.enabled(), auto.lose, auto.waitingForNextGame(), auto.promotionPending(),
                auto.waitingForBoard(), auto.waitingForMove(), auto.note(),
                inputWait, lastError, coachStatus, coachDetail, auto.waitingForBoard() || !reliable ? boardHint(now) : "",
                wholeScreenDetected, session.hasReview(), cardEnlarged));
        if (browsingBack > 0) {
            statusLine = new DockStatus.Shown("Viewing an earlier move (" + browsingBack + " back)",
                    "Knightlingo keeps following the game and carries on when you go forward to the latest move"
                            + (auto.enabled() ? "; Auto-play waits until then." : "."), Ui.BLUE);
        }
        PanelStatus.Text shown = panelStatus.update(now, new PanelStatus.Text(statusLine.label(), statusLine.detail()), waiting || !reliable || !fresh);
        int dot = statusLine.dot();
        ((android.graphics.drawable.GradientDrawable) dotView.getBackground()).setColor(dot);
        if (!android.text.TextUtils.equals(frameLabel.getText(), shown.label())) {
            frameLabel.setText(shown.label());
            Log.i(TAG, "PANEL_STATUS " + shown.label().replace('\n', '|'));
        }
        // Every button that is on adds its own block, so one never hides another's. Blocks with a key
        // are information worth keeping in the history; the others are passing status notes.
        List<CoachCards.Card> cards = new java.util.ArrayList<>();
        List<String> keys = new java.util.ArrayList<>();
        if (reliable && !observedTerminal && !auto.waitingForNextGame()) {
            boolean grading = learnOn && !auto.enabled();
            // While Auto plays, the player's moves are Stockfish's and are not graded; the opponent's still are.
            Coach.Entry verdict = grading ? session.verdict() : null, theirs = learnOn ? session.opponentVerdict() : null;
            String gradingSan = grading ? session.pendingSan() : null;
            HintSteps.Step step = ready ? currentHintStep(analysis) : null;
            Block tipBlock = !ready ? null : block("tip " + analysis.fen(), step == null
                    ? CoachCards.tip(analysis.fen(), analysis.tip(), analysis.result(), threatLine(), lineAhead(analysis))
                    : new CoachCards.Card("Hint · step " + step.step() + " of " + HintSteps.LAST, null, null, step.title(), threatLine() + step.note(), null,
                            List.of(), List.of(), List.of(), List.of(new CoachCards.Action("hint-more", step.step() == 1 ? "Show where it goes" : "Show why", true))));
            Block mineBlock = gradingSan != null
                    ? block(null, new CoachCards.Card("Your last move", null, null, "Grading " + gradingSan + "…", "Comparing your move with Stockfish.", null, List.of(), List.of()))
                    : verdict != null ? block("mine " + verdict.fen() + " " + verdict.uci(), CoachCards.verdict(verdict, "Your last move")) : null;
            Block optionsBlock = null;
            if (tipOn && !myTurn && observedFen != null && optionLines > 0) {
                List<OpponentOptions.Option> options = session.options(observedFen);
                int pick = optionPicks.getOrDefault(observedFen, 0);
                optionsBlock = options != null && !options.isEmpty() ? block("options " + observedFen, OpponentOptions.card(options, observedFen, observedWhiteBottom, pick))
                        : block(null, CoachCards.note(options == null ? "Looking at what they can play…" : "No sensible move found for them."));
            }
            // Learn also grades the opponent's last move.
            Block theirsBlock = theirs != null ? block("theirs " + theirs.fen() + " " + theirs.uci(), CoachCards.opponent(theirs)) : null;
            // On your turn the hint comes first; while they think, the grade of your move just played.
            Block[] order = myTurn ? new Block[]{tipBlock, mineBlock, theirsBlock} : new Block[]{mineBlock, optionsBlock, theirsBlock};
            for (Block one : order) {
                if (one == null) continue;
                if (one.key() != null) keys.add(one.key());
                cards.add(one.card());
            }
            if (grading && myTurn && verdict == null && tipBlock == null && gradingSan == null)
                cards.add(CoachCards.note("Play your move; Stockfish will grade it.\nStuck? Tap ♞ Hint."));
            // Before a new game clears the opening, which the stats record.
            Openings.Opening last = notes.lastOpening();
            if (practice().save(session, last == null ? null : last.name())) Log.i(TAG, "STATS_GAME games=" + practice().stats().games);
            Openings.Opening gameOpening = notes.opening(observedFen, session.games());
            if (gameOpening != null && (tipOn || learnOn) && Openings.moveNumber(observedFen) <= Openings.UNTIL_MOVE)
                cards.add(block("opening", Openings.card(gameOpening)).card());
        }
        if (cards.isEmpty() && !shown.detail().isEmpty()) cards.add(CoachCards.note(shown.detail()));
        if (historyGame != session.games()) { historyGame = session.games(); history.clear(); }
        history.record(keys, cards, "move " + (observedFen == null ? "?" : observedFen.split(" ")[observedFen.split(" ").length - 1]));
        // Stepping back shows an earlier card in place of the live one; the status line stays live.
        InfoHistory.Entry earlier = history.viewing();
        List<CoachCards.Card> showing = earlier != null ? withPicks(earlier.cards) : cards;
        foldLabel.setVisibility(showing.isEmpty() ? View.GONE : View.VISIBLE);
        foldLabel.setText(expanded ? "▾" : "▸");
        if (settingsOpen) {
            CoachCards.Card card = settings.card(practice().puzzles().isEmpty() ? null : Puzzles.practiseLabel(practice().puzzles(), System.currentTimeMillis()));
            if (!captureNote.isEmpty()) card = new CoachCards.Card(card.caption(), null, null, null, captureNote, null, List.of(), List.of(), card.controls(), card.actions());
            showing = List.of(card);
        }
        if (trainer.active() && trainer.card() != null) showing = List.of(trainer.card());
        if (eloPicker != null) showing = List.of(eloCard());
        else if (eloGoal != null && !settingsOpen) {
            List<CoachCards.Card> withGoal = new java.util.ArrayList<>();
            withGoal.add(new CoachCards.Card("Elo goal", null, null, eloGoal.label(eloNow), eloNote.isEmpty() ? null : eloNote, null, List.of(), List.of(),
                    List.of(), List.of(new CoachCards.Action("elo-stop", "Stop the goal", false))));
            withGoal.addAll(showing);
            showing = withGoal;
        }
        if (practice().active()) showing = List.of(practice().card());
        if (tourStep >= 0) showing = List.of(Tour.card(tourStep));
        if (cardArea != null) {
            cardArea.showNav(expanded && !settingsOpen && !practice().active() && !trainer.active() && tourStep < 0 ? history.nav() : null);
            fitCard();
            cardArea.showCards(expanded ? showing : List.of());
        }
        // a–h and 1–8 on the board, which Duolingo leaves out, so the squares named in hints can be found.
        // Each move leaves the board unconfirmed for a moment (the piece slides, the position is
        // checked); keep the labels on the board as last confirmed until no board has been seen
        // for LABEL_HOLD_MS, so they do not blink with every move.
        boolean boardInView = boardSeenAt >= 0 && now - boardSeenAt < LABEL_HOLD_MS && !cardEnlarged;
        BoardVision.Observation labelBoard = coordsOn && boardInView && capturedVisible && !wholeScreenDetected ? observedBoard : null;
        if (labelBoard != null) ensureArrow();
        if (arrow != null) arrow.labels(labelBoard, observedWhiteBottom);
        labelsShown = labelBoard == null || arrow == null ? null : new float[]{labelBoard.left(), labelBoard.top(), labelBoard.size()};
        // Settings → Loose pieces: dots on the pieces that can be won where they stand.
        BoardVision.Observation dotBoard = settings.on("unprotected") && boardInView && capturedVisible && !wholeScreenDetected
                && observedFen != null && !observedTerminal ? observedBoard : null;
        List<String> squares = new java.util.ArrayList<>();
        List<Boolean> mine = new java.util.ArrayList<>();
        if (dotBoard != null) {
            char me = observedWhiteBottom ? 'w' : 'b';
            for (MoveReasons.Loose loose : notes.loose(observedFen)) {
                squares.add(loose.square());
                mine.add((Character.isUpperCase(loose.piece()) ? 'w' : 'b') == me);
            }
        }
        if (!squares.isEmpty()) ensureArrow();
        if (arrow != null) arrow.dots(squares.isEmpty() ? List.of() : BoardLabels.dots(dotBoard.left(), dotBoard.top(), dotBoard.size(), observedWhiteBottom, squares, mine));
        dotsShown = squares.isEmpty() || arrow == null ? null : new DotsShown(dotBoard.left(), dotBoard.top(), dotBoard.size(), observedWhiteBottom, squares);
        // Settings → Eval bar: Stockfish's view of the game above the board, held while the next position is searched.
        LearnSession.Analysis scored = session.analysis(observedFen);
        if (scored != null && scored.result() != null && scored.result().score() != null) lastScored = scored;
        // Held through re-reads (a piece sliding) and Duolingo's move history, so it slides rather than blinks.
        BoardVision.Observation evalBoard = settings.on("evalBar") && boardInView && capturedVisible && !wholeScreenDetected
                && lastScored != null ? observedBoard : null;
        if (evalBoard != null) ensureArrow();
        if (arrow != null) {
            StockfishEngine.Score white = evalBoard == null ? null : lastScored.fen().split(" ")[1].equals("w")
                    ? lastScored.result().score() : Coach.negate(lastScored.result().score());
            arrow.evalBar(evalBoard, evalBoard == null ? null : ArrowView.whiteShare(white), evalBoard == null ? null : ArrowView.evalWords(white));
        }
        ArrowGuard.Shown drawn = null;
        List<Coach.LineMove> forecast = !fullDisplay && tipOn && reliable && fresh && !myTurn && !observedTerminal && browsingBack == 0
                ? waitingLine() : List.of();
        if (ready && !(fullDisplay && arrowSuppressed)) {
            ensureArrow();
            BoardVision.Observation board = observedBoard;
            if (arrow != null && board != null) {
                HintSteps.Step step = currentHintStep(analysis);
                arrow.update(board, analysis.tip(), observedWhiteBottom, step != null && !step.showArrow(),
                        step != null ? List.of() : lineAhead(analysis));
                drawn = new ArrowGuard.Shown(board.left(), board.top(), board.size(), analysis.tip().move(), observedWhiteBottom);
                if (step == null && analysis.result() != null && analysis.result().variation() != null) lastHint = new String[]{analysis.fen(), analysis.result().variation()};
                arrowDrawnAt = now;
            }
        } else if (!forecast.isEmpty() && observedBoard != null) {
            // While the opponent thinks (single-app sharing only, where our arrows are not in the
            // captured picture): the best line from here, their likely reply first.
            ensureArrow();
            if (arrow != null) { arrow.waiting(observedBoard, observedWhiteBottom, forecast); arrowDrawnAt = now; }
        } else if (arrow != null && !(tipOn && !reliable && !fullDisplay && browsingBack == 0 && arrowDrawnAt >= 0 && now - arrowDrawnAt < ARROW_HOLD_MS)) {
            // Hidden, unless the board is only being re-read (a piece sliding): then held a moment.
            arrow.update(null, null, true);
            arrowDrawnAt = -1;
        }
        if (!java.util.Objects.equals(drawn, arrowShown)) {
            arrowShown = drawn;
            arrowChangedAt = SystemClock.elapsedRealtime();
        }
        updateAutoButton();
    }

    /**
     * On the opponent's turn, the best line from the position on screen, marked from the player's
     * side: the engine's own search of it when there is one, else the rest of the hint just played.
     */
    private List<Coach.LineMove> waitingLine() {
        int count;
        try { count = Math.max(2, Integer.parseInt(settings.get("hintArrows"))); } catch (NumberFormatException e) { count = 2; }
        LearnSession.Analysis own = session.analysis(observedFen);
        String fen = observedFen, variation = null;
        if (own != null && own.result() != null && own.result().variation() != null) variation = own.result().variation();
        else if (lastHint != null) {
            String[] moves = lastHint[1].trim().split(" ");
            String after = Coach.after(lastHint[0], moves[0]);
            // Only when the player made the hinted move: otherwise the line no longer applies.
            if (after != null && GameRecord.key(after).equals(GameRecord.key(fen))) variation = String.join(" ", java.util.Arrays.copyOfRange(moves, 1, moves.length));
        }
        if (variation == null || variation.isBlank()) return List.of();
        String key = fen + "|" + count + "|" + variation;
        if (!key.equals(waitingKey)) {
            waitingKey = key;
            List<Coach.LineMove> flipped = new java.util.ArrayList<>();
            for (Coach.LineMove move : Coach.lineAhead(fen, variation, count)) flipped.add(new Coach.LineMove(move.n(), move.uci(), move.san(), !move.mine(), move.capture()));
            waitingMoves = flipped;
        }
        return waitingMoves;
    }
    private String waitingKey = "";
    private List<Coach.LineMove> waitingMoves = List.of();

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
        if (!running || releasing || !auto.enabled() || panelInteracting()) return;
        long now = SystemClock.elapsedRealtime();
        if (!capturedVisible || wholeScreenDetected) {
            waitForInput(wholeScreenDetected ? "Reconnect the screen with\n‘Single app → Duolingo’." : "Waiting for the game screen.\nWe’ll continue when you return.", now);
            return;
        }
        ChessTouchService touch = ChessTouchService.current();
        if (touch == null) {
            waitForInput(ChessTouchService.enabled(this) ? "Auto-play touch is not running.\nIn Accessibility, turn Knightlingo\nAuto-play off, then on again."
                    : "Enable Auto-play touch permission\nin the app.", now);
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
            if (panelInteracting() || cardEnlarged || !capturedVisible || wholeScreenDetected || panelCovers(action.toX(), action.toY())) {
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
        if (success && pending) { session.autoSent(action.fen(), action.move()); Log.i(TAG, "AUTO_MOVE_SENT " + action.move()); }
        else if (pending) Log.i(TAG, "AUTO_TOUCH_WAIT " + action.move());
        showCurrentTip();
    }

    private void waitForInput(String message, long now) {
        auto.waitForInput(now);
        if (inputWaitAt < 0) { inputWaitAt = now; Log.i(TAG, "AUTO_WAIT_INPUT " + message); }
        inputWait = message;
    }

    private void toggleAuto() {
        if (auto.enabled()) {
            if (eloGoal != null) stopEloGoal("Elo goal stopped with Auto.");
            pauseAuto("Auto-play stopped · You can play manually");
            return;
        }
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
        // Wider on a phone than the 296dp of old: fewer lines per card, so more of it fits above the
        // board; the left edge still leaves Duolingo's ✕ (top left) free.
        int width = Math.min(Ui.dp(this, 340), windows.getMaximumWindowMetrics().getBounds().width() - Ui.dp(this, 16));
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
        gearChip = Ui.text(this, "⚙", 16, Ui.MUTED, true);
        gearChip.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 2), 0);
        gearChip.setOnClickListener(view -> { settingsOpen = !settingsOpen; history.live(); expanded = true; styleGearChip(); showCurrentTip(); });
        status.addView(gearChip, new LinearLayout.LayoutParams(-2, -2));
        styleGearChip();
        styleCoordsChip();
        status.addView(foldLabel, foldParams);
        status.setOnClickListener(view -> { expanded = !expanded; panelStatus.reset(); showCurrentTip(); });

        cardArea = new DockCardArea(this, panel, history, cardListener, () -> { expanded = true; showCurrentTip(); },
                this::onCardEnlarged, this::keepCardEnlarged);
        reviewSheet = new ReviewSheet(this, windows, this::dockRect, () -> practice().stats().summary(), () -> practice().puzzles().size(),
                () -> { startPractice(); showCurrentTip(); });
        reviewSheet.extras(() -> Puzzles.practiseLabel(practice().puzzles(), System.currentTimeMillis()),
                () -> { List<String> lines = new java.util.ArrayList<>(); for (org.json.JSONObject game : practice().games()) lines.add(GameHistory.line(game)); return lines; },
                this::openPastGame);

        dockWindow = new DockWindow(this, windows, panel, width, this::updateProbe);
        toggle.setOnClickListener(view -> setTip(!tipOn));
        toggle.setOnLongClickListener(view -> {
            stopSelf();
            return true;
        });
        View.OnTouchListener drag = dockWindow.dragListener();
        // Drag from anywhere but the card, which scrolls; a short press stays a tap.
        panel.setClickable(true);
        for (View surface : new View[]{panel, status, toggle, autoButton, learnButton, reviewButton}) surface.setOnTouchListener(drag);
        panel.addOnLayoutChangeListener((view, a, b, c, d, e, f, g, h) -> { keepPanelOnScreen(); updateProbe(); });
        panel.post(this::updateProbe);
        Log.i(TAG, "OVERLAY_VISIBLE");
    }

    /** Where the dock is on screen, for the review card to open next to it. */
    private Rect dockRect() { return panel == null || dockWindow == null ? null : dockWindow.rect(); }

    /** Never let the dock slide past an edge (see {@link DockWindow#keepOnScreen()}). */
    private void keepPanelOnScreen() { if (panel != null && dockWindow != null) dockWindow.keepOnScreen(); }

    /** A finger is on the dock: Auto-play waits meanwhile. */
    private boolean panelInteracting() { DockWindow window = dockWindow; return window != null && window.interacting(); }

    /** Puts settings that live in other objects into effect. */
    private void applySettings() {
        Ui.palette(settings.get("palette"));
        history.setLimit(settings.number("historySize"));
        auto.delay = settings.number("autoDelayMs");
        auto.lose = eloGoal != null ? eloGoal.losing() : "lose".equals(settings.get("autoGoal"));
        session.gradeAuto = "true".equals(settings.get("gradeAuto"));
        engineMs = settings.number("engineMs");
        optionLines = settings.number("optionLines");
        session.avoidDraws = settings.on("avoidDraws");
        CardViews.textScale = settings.number("textSize") / 100f;
        if (cardArea != null) cardArea.redraw(); // redraw the card at the new text size
    }

    /** Taps on the card's setting choices and buttons. */
    private final CardViews.Listener cardListener = new CardViews.Listener() {
        @Override public void onChoice(String key, String value) {
            if (key.equals("pick-option")) {
                OpponentOptions.Pick pick = OpponentOptions.parsePick(value);
                optionPicks.put(pick.fen() != null ? pick.fen() : observedFen, pick.index());
                showCurrentTip();
                return;
            }
            settings.set(key, value);
            settings.save(getSharedPreferences("settings", MODE_PRIVATE));
            applySettings();
            showCurrentTip();
        }
        @Override public void onAction(String id) {
            switch (id) {
                case "close-settings" -> { settingsOpen = false; captureNote = ""; styleGearChip(); }
                case "tour" -> { settingsOpen = false; styleGearChip(); tourStep = 0; expanded = true; }
                case "tour-next" -> tourStep = Math.min(Tour.PAGES.size() - 1, tourStep + 1);
                case "tour-back" -> tourStep = Math.max(0, tourStep - 1);
                case "tour-done" -> { tourStep = -1; getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("tourDone", true).apply(); }
                case "practise" -> startPractice();
                case "trainer-open" -> {
                    settingsOpen = false;
                    styleGearChip();
                    if (practice().active()) practice().handle("puzzle-close");
                    trainer.open(notes.openings(), practice().stats().openings);
                    expanded = true;
                }
                case "capture" -> saveDebugCapture();
                case "elo-open" -> { settingsOpen = false; styleGearChip(); eloNote = ""; eloPicker = eloNow != null ? eloNow : 500; readEloNow(); expanded = true; }
                case "elo-down100" -> { if (eloPicker != null) eloPicker = EloGoal.clamp(eloPicker - 100); }
                case "elo-down10" -> { if (eloPicker != null) eloPicker = EloGoal.clamp(eloPicker - 10); }
                case "elo-up10" -> { if (eloPicker != null) eloPicker = EloGoal.clamp(eloPicker + 10); }
                case "elo-up100" -> { if (eloPicker != null) eloPicker = EloGoal.clamp(eloPicker + 100); }
                case "elo-start" -> startEloGoal();
                case "elo-stop" -> stopEloGoal("Elo goal stopped.");
                case "elo-close" -> eloPicker = null;
                case "hint-more" -> { if (java.util.Objects.equals(hintFen, observedFen)) hintStep = Math.min(HintSteps.LAST, hintStep + 1); }
                default -> {
                    if (trainer.handle(id)) break;
                    if (practice().handle(id)) break;
                    if (id.startsWith("fold:")) {
                        String kind = id.substring(5);
                        if (!folded.remove(kind)) folded.add(kind);
                        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("folded", String.join(",", folded)).apply();
                    } else {
                        Runnable action = cardActions.get(id);
                        if (action != null) action.run();
                    }
                }
            }
            showCurrentTip();
        }
    };
    /** More card buttons, added by the features that show them. */
    private final java.util.Map<String, Runnable> cardActions = new java.util.HashMap<>();
    /** The last position with an engine score, for the eval bar. */
    private LearnSession.Analysis lastScored;

    /** Puzzles from mistakes and the stats across games, and the puzzle being practised. */
    private Practice practice;
    private final PositionNotes notes = new PositionNotes(this::loadOpenings);

    private Practice practice() {
        if (practice == null) practice = new Practice(getSharedPreferences("settings", MODE_PRIVATE));
        return practice;
    }

    @SuppressWarnings("deprecation")
    private static Intent legacyExtra(Intent intent) { return intent.getParcelableExtra(RESULT_DATA); }

    private Openings loadOpenings() {
        try (java.io.InputStream in = getAssets().open("openings.tsv")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            Openings loaded = new Openings(bytes.toString("UTF-8"));
            for (String name : loaded.skipped) Log.w(TAG, "OPENING_BAD_LINE " + name);
            return loaded;
        } catch (java.io.IOException error) {
            Log.w(TAG, "OPENINGS_UNREADABLE", error);
            return new Openings("");
        }
    }

    // ---- Elo goal (EloGoal) --------------------------------------------------------------------

    /** The running goal (stored, so it survives a restart), the rating last read, and the open picker's target. */
    private EloGoal eloGoal;
    private Integer eloNow, eloPicker;
    private String eloNote = "";
    private long eloBusyUntil;
    private int eloUnread;

    private void loadEloGoal() {
        eloGoal = EloGoal.decode(getSharedPreferences("settings", MODE_PRIVATE).getString("eloGoal", ""));
        if (eloGoal != null) Log.i(TAG, "ELO_GOAL_RESUMED " + eloGoal.encode());
    }

    private void saveEloGoal() {
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("eloGoal", eloGoal == null ? "" : eloGoal.encode()).apply();
    }

    /** Reads the rating from Duolingo's screen, if it shows one. */
    private Integer readEloNow() {
        ChessTouchService touch = ChessTouchService.current();
        Integer elo = touch == null ? null : EloGoal.eloFrom(touch.screenTexts());
        if (elo != null) eloNow = elo;
        return elo;
    }

    private void startEloGoal() {
        if (eloPicker == null) return;
        if (ChessTouchService.current() == null) { eloNote = "Turn on Knightlingo's accessibility service first: the goal taps Duolingo's buttons."; return; }
        Integer elo = readEloNow();
        if (elo == null) { eloNote = "Could not read your Elo. Open Duolingo's chess home (with Play and your rating), then Start."; return; }
        String way = EloGoal.direction(elo, eloPicker);
        if (way == null) { eloNote = "Your Elo is already " + elo + "."; return; }
        eloGoal = new EloGoal(eloPicker, way, 0, elo);
        saveEloGoal();
        eloPicker = null;
        eloNote = "";
        eloUnread = 0;
        applySettings();
        Log.i(TAG, "ELO_GOAL_STARTED " + eloGoal.encode());
    }

    private void stopEloGoal(String note) {
        if (eloGoal == null) return;
        Log.i(TAG, "ELO_GOAL_STOPPED " + note + " elo=" + eloNow);
        eloGoal = null;
        saveEloGoal();
        applySettings();
        if (auto.enabled()) pauseAuto(note);
        eloNote = note;
        eloPicker = eloNow != null ? eloNow : 500;
        expanded = true;
    }

    /** One step of the goal on whatever screen Duolingo shows. Runs from the auto loop. */
    private void runEloGoal() {
        if (eloGoal == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now < eloBusyUntil) return;
        ChessTouchService touch = ChessTouchService.current();
        if (touch == null) { eloNote = "Waiting for Knightlingo's accessibility service."; return; }
        boolean inMatch = touch.inMatch();
        if (inMatch && (observedTerminal || auto.waitingForNextGame() || session.gameOver())) {
            // The game ended: Continue through Duolingo's result screens.
            if (touch.clickText(EloGoal::isContinue)) eloBusyUntil = now + 1500;
            return;
        }
        List<EloGoal.Text> texts = inMatch ? List.of() : touch.screenTexts();
        switch (EloGoal.next(inMatch, texts)) {
            case CONTINUE -> { if (touch.clickText(EloGoal::isContinue)) eloBusyUntil = now + 1500; }
            case PLAY -> {
                auto.lose = eloGoal.losing();
                if (!auto.enabled()) { toggleAuto(); Log.i(TAG, "AUTO_STARTED elo-goal " + (auto.lose ? "lose" : "win")); }
                eloNote = "";
            }
            case CHECK_ELO -> {
                eloBusyUntil = now + 2500;
                Integer elo = EloGoal.eloFrom(texts);
                if (elo == null) {
                    // Without the rating the goal cannot know when to stop: give up after a few looks.
                    if (++eloUnread >= 4) stopEloGoal("Stopped: Knightlingo could not read your Elo on Duolingo's chess home.");
                    else eloNote = "Looking for your Elo on the screen…";
                    return;
                }
                eloUnread = 0;
                eloNow = elo;
                if (eloGoal.reached(elo)) {
                    stopEloGoal("Target reached: Elo " + elo + " after " + eloGoal.games + (eloGoal.games == 1 ? " game." : " games."));
                    return;
                }
                touch.clickText(EloGoal::isOscar);
                main.postDelayed(() -> {
                    ChessTouchService again = ChessTouchService.current();
                    if (eloGoal == null || again == null) return;
                    if (again.clickText(EloGoal::isPlay)) {
                        eloGoal.games++;
                        saveEloGoal();
                        Log.i(TAG, "ELO_GOAL_GAME " + eloGoal.games + " elo=" + eloNow + " goal=" + (eloGoal.losing() ? "lose" : "win"));
                        eloBusyUntil = SystemClock.elapsedRealtime() + 6000;
                    }
                }, 700);
            }
            case WAIT -> eloNote = "Open Duolingo's chess home; the goal goes on from there.";
        }
    }

    /** The goal's picker: the rating, a target set with buttons, Start. */
    private CoachCards.Card eloCard() {
        String elo = eloNow == null ? "not read yet" : String.valueOf(eloNow);
        String note = (eloNote.isEmpty() ? "" : eloNote + "\n\n")
                + "Plays Oscar again and again with Auto until your Elo reaches the target: losing on purpose to go down, winning to go up. "
                + "Each game moves your Elo by about 10–25. Start it on Duolingo's chess home, where your rating shows. "
                + "It reads the rating from the screen and taps Duolingo's buttons, so it may stop if Duolingo's screens change.";
        return new CoachCards.Card("Elo goal", null, null, "Your Elo: " + elo + " · target " + eloPicker, note, null, List.of(), List.of(), List.of(),
                List.of(new CoachCards.Action("elo-down100", "−100", false), new CoachCards.Action("elo-down10", "−10", false),
                        new CoachCards.Action("elo-up10", "+10", false), new CoachCards.Action("elo-up100", "+100", false),
                        new CoachCards.Action("elo-start", "Start", true), new CoachCards.Action("elo-close", "Close", false)));
    }

    /** Settings → Save a debug capture: the next frame read is saved (on the capture thread). */
    private volatile boolean captureRequested;
    private String captureNote = "";

    private void saveDebugCapture() {
        captureRequested = true;
        captureNote = "Saving the next frame…";
        Log.i(TAG, "DEBUG_CAPTURE requested");
    }

    private void writeDebugCapture(BoardVision.Frame frame, BoardVision.Observation observation) {
        long when = System.currentTimeMillis();
        String note;
        try {
            android.graphics.Bitmap image = DebugCapture.crop(frame, observation);
            String version;
            try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (android.content.pm.PackageManager.NameNotFoundException e) { version = "?"; }
            org.json.JSONObject report = DebugCapture.report(image, observation, vision.lastIssue, tracker.whiteBottom(), tracker.sideSource,
                    tracker.lastEvent, observedFen, version, when);
            String name = DebugCapture.save(getContentResolver(), image, report, when);
            image.recycle();
            note = "📷 Saved " + name + " (and its .png) in Downloads/knightlingo-captures.";
            Log.i(TAG, "DEBUG_CAPTURE saved " + name);
        } catch (java.io.IOException | org.json.JSONException | RuntimeException error) {
            note = "Could not save the capture: " + error.getMessage();
            Log.w(TAG, "DEBUG_CAPTURE_FAILED", error);
        }
        String shown = note;
        main.post(() -> { captureNote = shown; showCurrentTip(); });
    }

    /** Opens a past game in the review, with its replay. */
    private void openPastGame(int index) {
        List<org.json.JSONObject> games = practice().games();
        if (index < 0 || index >= games.size() || reviewSheet == null) return;
        LearnSession.Finished game = GameHistory.restore(games.get(index));
        if (game == null) return;
        String day = new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(new java.util.Date(games.get(index).optLong("when")));
        reviewSheet.show(game, !"*".equals(games.get(index).optString("result", "*")), "Game of " + day);
    }

    /** Settings → Opening trainer: play a named opening's moves on the dock's board. */
    private final OpeningTrainer trainer = new OpeningTrainer();

    private void startPractice() {
        trainer.close();
        if (!practice().start()) return;
        settingsOpen = false;
        styleGearChip();
        if (reviewSheet != null) reviewSheet.hide();
        expanded = true;
    }

    private String threatLine() { return notes.threatLine(observedFen, settings.on("threats")); }

    /** Settings → Arrows ahead: the best line from the hinted position, numbered; empty for one arrow. */
    private List<Coach.LineMove> lineAhead(LearnSession.Analysis analysis) {
        int count;
        try { count = Integer.parseInt(settings.get("hintArrows")); } catch (NumberFormatException e) { count = 1; }
        if (count <= 1 || analysis == null || analysis.result() == null) return List.of();
        String key = analysis.fen() + "|" + count + "|" + analysis.result().variation();
        if (!key.equals(lineKey)) { lineKey = key; lineMoves = Coach.lineAhead(analysis.fen(), analysis.result().variation(), count); }
        return lineMoves;
    }
    private String lineKey = "";
    private List<Coach.LineMove> lineMoves = List.of();

    /** How far the hint for the current position is revealed: null for a whole-move hint. */
    private HintSteps.Step currentHintStep(LearnSession.Analysis analysis) {
        if (!settings.stepHints() || analysis == null || analysis.tip() == null) return null;
        if (!java.util.Objects.equals(hintFen, analysis.fen())) { hintFen = analysis.fen(); hintStep = 1; }
        return HintSteps.at(analysis.fen(), analysis.tip().move(), hintStep);
    }

    private void styleGearChip() {
        if (gearChip == null) return;
        gearChip.setTextColor(settingsOpen ? Ui.BLUE : Ui.MUTED);
        gearChip.setContentDescription(settingsOpen ? "Close settings" : "Settings");
    }

    /** A block of the card: its history key (null for a passing note) and the card. */
    private record Block(String key, CoachCards.Card card) {}
    /**
     * A stored history entry with its options card redrawn for the option now picked: the entry
     * keeps the cards as they were shown, and a pick made while reading it changes only the arrows.
     */
    private List<CoachCards.Card> withPicks(List<CoachCards.Card> stored) {
        List<CoachCards.Card> result = new java.util.ArrayList<>(stored.size());
        for (CoachCards.Card card : stored) {
            if (OpponentOptions.isOptionsCard(card)) {
                String fen = card.diagram().fen();
                List<OpponentOptions.Option> options = session.options(fen);
                if (options != null && !options.isEmpty()) {
                    card = block("options " + fen, OpponentOptions.card(options, fen, card.diagram().whiteBottom(), optionPicks.getOrDefault(fen, 0))).card();
                }
            }
            result.add(card);
        }
        return result;
    }

    private Block block(String key, CoachCards.Card card) {
        // Blocks with a key are the foldable kinds: the key starts with the kind.
        return new Block(key, key == null ? card : card.foldable(key.split(" ")[0], folded.contains(key.split(" ")[0])));
    }

    /**
     * The card was made larger (it may now cover the board) or smaller. While larger the board is
     * not read: what the capture shows under it is our own card, not the game.
     */
    private void onCardEnlarged(boolean on) {
        cardEnlarged = on;
        Log.i(TAG, "CARD_ENLARGED " + on);
        main.removeCallbacks(shrinkCard);
        if (on) main.postDelayed(shrinkCard, CARD_ENLARGED_MS);
        else { reliable = false; observedAt = SystemClock.elapsedRealtime(); } // read afresh
        showCurrentTip();
    }

    /** Each touch of an enlarged card keeps it enlarged a while longer. */
    private void keepCardEnlarged() {
        if (!cardEnlarged) return;
        main.removeCallbacks(shrinkCard);
        main.postDelayed(shrinkCard, CARD_ENLARGED_MS);
    }

    private final Runnable shrinkCard = () -> { if (cardArea != null) cardArea.setEnlarged(false); };
    /** An enlarged card goes back to its size after this long untouched, and reading resumes. */
    private static final long CARD_ENLARGED_MS = 20_000;
    private volatile boolean cardEnlarged;

    /** ‹ › and Latest above the card, for stepping through what the dock showed before. */
    private void fitCard() {
        if (panel != null && cardArea != null) cardArea.fit(panel, observedBoard, windows.getMaximumWindowMetrics().getBounds().height());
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
            // Android 12 and later let touches through an overlay only below this opacity.
            if (android.os.Build.VERSION.SDK_INT >= 31) params.alpha = Math.min(params.alpha, getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch());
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
            dockWindow = null;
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
