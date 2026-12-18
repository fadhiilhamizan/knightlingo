package io.github.swarnimbandekar.knightlingo;

import com.github.bhlangonijr.chesslib.Board;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The engine analyses of one connection and the learning-mode state built on them: which moves
 * were played, their grades (the player's and, in Learn mode, the opponent's), and the game
 * review. No Android code, so it is unit tested on the PC; kept in step with extension/src/content.js.
 * TipService calls it from its frame and engine threads, hence the synchronized methods.
 */
final class LearnSession {
    /** One engine search: the raw result and the tip built from it (null if the move was unusable). */
    /** {@code seen}: how often the position had been on the board when searched with its moves, else 0. */
    record Analysis(String fen, StockfishEngine.Result result, MoveTip.Tip tip, int seen) {}

    /** A move waiting for the analyses of the positions before and after it. */
    private record Job(Coach.Step step, boolean opponent, String moveLabel, boolean terminal) {}

    /** The finished game's reviews, kept for the Review button until the next game has graded moves. */
    record Finished(Coach.Summary mine, Coach.Summary opponent, GameRecord game, List<Coach.Entry> graded, int autoPlayed) {
        Finished(Coach.Summary mine, Coach.Summary opponent, GameRecord game, List<Coach.Entry> graded) { this(mine, opponent, game, graded, 0); }
        Finished(Coach.Summary mine, Coach.Summary opponent) { this(mine, opponent, null, List.of()); }
    }

    /** Tracker events that mean a game was (re)started rather than continued. */
    private static final Set<String> NEW_GAME_EVENTS = Set.of("start", "start+1", "midgame", "side-fixed", "manual");
    private static final int MAX_ANALYSES = 80;

    private final Map<String, Analysis> analyses = new LinkedHashMap<>(16, .75f, false) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Analysis> eldest) { return size() > MAX_ANALYSES; }
    };
    private final List<Job> jobs = new ArrayList<>();
    private Coach.Review review = new Coach.Review();
    private Coach.Review opponentReview = new Coach.Review();
    private Coach.Entry verdict;
    private String pendingSan;
    private Coach.Entry opponentVerdict;
    private Finished previousGame;
    private boolean gameOver;
    private boolean reviewShown;
    private boolean whiteBottom = true;
    private int games;
    /** Moves Auto-play made for the player this game: not graded, but counted in the review. */
    private int autoPlayed;
    /**
     * The moves Auto-play sent this game (position key, then move): Auto may be stopped before the
     * board confirms its last move, which is still Stockfish's and not graded.
     */
    private final java.util.Set<String> autoSent = new java.util.HashSet<>();

    /** Settings → Grade Auto moves: grade Auto-play's moves like the player's own. */
    volatile boolean gradeAuto;

    synchronized void autoSent(String fen, String move) { autoSent.add(GameRecord.key(fen) + " " + move); }
    /** Every move of this game seen on the board, with the engine's scores: the review's replay and PGN. */
    private GameRecord record = new GameRecord();
    /** The player's mistakes graded since the last call to takeMistakes, for the puzzles. */
    private final List<Coach.Entry> newMistakes = new ArrayList<>();
    /** A finished game not yet counted in the stats, and whether this game was counted. */
    private Coach.Summary toCount;
    private boolean counted;

    // ---- Analyses ------------------------------------------------------------------------------

    synchronized Analysis analysis(String fen) { return fen == null ? null : analyses.get(fen); }

    /**
     * The next position to send to the engine: the player's own turn first (for Hint, Learn's
     * grading and Auto-play), then the positions graded moves still need. Null when nothing is due.
     */
    synchronized String wanted(String observedFen, boolean reliable, boolean myTurn, boolean terminal, boolean wantsCurrent) {
        Request request = next(observedFen, reliable, myTurn, terminal, wantsCurrent, false);
        return request == null ? null : request.fen();
    }

    /** One engine search to run: a position, and how many lines (more than one: the opponent's options). */
    record Request(String fen, int multipv, GameRecord.Line line, int seen) {
        Request(String fen, int multipv) { this(fen, multipv, null, 0); }
    }

    /** Avoid draws: the player's turn is searched with the moves that led to it, so repetitions count. */
    volatile boolean avoidDraws = true;

    /**
     * The player's turn has its search. With Avoid draws on, a position back on the board again is
     * searched again with the moves that led to it, since repeating it once more may now draw.
     */
    private boolean turnAnalysed(String fen) {
        Analysis analysis = analyses.get(fen);
        if (analysis == null) return false;
        if (!avoidDraws) return true;
        int seen = record.occurrences(fen);
        return seen < 2 || analysis.seen() == seen;
    }

    private Request turnRequest(String fen) {
        GameRecord.Line line = avoidDraws ? record.line(fen) : null;
        return new Request(fen, 1, line, line == null ? 0 : record.occurrences(fen));
    }

    /** Whether the player's turn on screen still needs its search. */
    synchronized boolean turnNeedsSearch(String fen) { return fen != null && !turnAnalysed(fen); }

    /**
     * The next search: the player's own turn first, then the opponent's options while they think
     * (Hint on: {@code wantsOptions}), then the positions graded moves still need. Null when none is due.
     */
    synchronized Request next(String observedFen, boolean reliable, boolean myTurn, boolean terminal, boolean wantsCurrent, boolean wantsOptions) {
        return next(observedFen, reliable, myTurn, terminal, wantsCurrent, wantsOptions, false);
    }

    /** {@code wantsLine}: Hint is on, and its arrows show the best line while the opponent thinks. */
    synchronized Request next(String observedFen, boolean reliable, boolean myTurn, boolean terminal, boolean wantsCurrent, boolean wantsOptions,
                              boolean wantsLine) {
        if (reliable && myTurn && !terminal && observedFen != null && wantsCurrent && !turnAnalysed(observedFen)) return turnRequest(observedFen);
        if (wantsOptions && reliable && !myTurn && !terminal && observedFen != null) {
            Analysis analysis = analyses.get(observedFen);
            if (analysis == null || analysis.result().lines() == null) return new Request(observedFen, OpponentOptions.LINES);
        }
        // The arrows while the opponent thinks need a search of their position even without options.
        if (wantsLine && !wantsOptions && reliable && !myTurn && !terminal && observedFen != null && !analyses.containsKey(observedFen)) {
            return new Request(observedFen, 1);
        }
        for (Job job : jobs) {
            if (!analyses.containsKey(job.step().before())) return new Request(job.step().before(), 1);
            if (!job.terminal() && !analyses.containsKey(job.step().after())) return new Request(job.step().after(), 1);
        }
        return null;
    }

    private String optionsFen;
    private List<StockfishEngine.Line> optionsLines;
    private List<OpponentOptions.Option> options;

    /** The opponent's options where they are to move, once its MultiPV search is in; else null. */
    synchronized List<OpponentOptions.Option> options(String fen) {
        Analysis analysis = analysis(fen);
        if (analysis == null || analysis.result().lines() == null) return null;
        if (!fen.equals(optionsFen) || analysis.result().lines() != optionsLines) {
            optionsFen = fen;
            optionsLines = analysis.result().lines();
            options = OpponentOptions.of(fen, optionsLines);
        }
        return options;
    }

    /** Stores an engine result and grades every queued move it completes. */
    synchronized Analysis store(String fen, StockfishEngine.Result result) { return store(fen, result, 0); }

    synchronized Analysis store(String fen, StockfishEngine.Result result, int seen) {
        Analysis analysis = new Analysis(fen, result, MoveTip.explain(fen, result), seen);
        analyses.put(fen, analysis);
        record.setScore(fen, result.score());
        gradeJobs();
        return analysis;
    }

    // ---- Learning mode -------------------------------------------------------------------------

    /**
     * Called once per newly confirmed position. A new game resets the grades; the moves just played
     * (the opponent's too) are queued for grading. Every game is graded, Learn or not, so 📊 Review
     * always has the game; Learn only shows each grade as it comes. Auto-play moves are Stockfish's
     * own, so they are not graded.
     */
    synchronized void onPosition(String previous, String fen, String trackerEvent, boolean whiteBottom, boolean autoOn) {
        this.whiteBottom = whiteBottom;
        boolean newGame = previous == null || NEW_GAME_EVENTS.contains(trackerEvent);
        if (newGame) startGame();
        if (finished(fen)) gameOver = true;
        List<Coach.Step> moves = newGame ? null : Coach.findMoves(previous, fen);
        if (!newGame && ("history".equals(trackerEvent) || record.revisits(previous, fen, moves))) return; // game review
        record.observe(newGame ? null : previous, fen, moves);
        if (mated(fen)) record.setScore(fen, StockfishEngine.Score.mateIn(-1)); // the side to move is mated
        if (newGame || moves == null) return;
        char mine = whiteBottom ? 'w' : 'b';
        for (Coach.Step move : moves) {
            boolean opponent = move.color() != mine;
            // Auto-play's own moves are Stockfish's, not the player's: only the opponent's are graded.
            if (!opponent && !gradeAuto && (autoOn || autoSent.contains(GameRecord.key(move.before()) + " " + move.uci()))) { autoPlayed++; if (finished(move.after())) gameOver = true; continue; }
            String number = move.before().split(" ")[5];
            boolean ended = finished(move.after());
            jobs.add(new Job(move, opponent, number + (move.color() == 'w' ? "." : "…"), ended));
            if (!opponent) pendingSan = move.san();
            if (ended) gameOver = true;
        }
        gradeJobs();
    }

    private static boolean mated(String fen) {
        Board board = new Board();
        board.loadFromFen(fen);
        return board.isMated();
    }

    private static boolean finished(String fen) {
        Board board = new Board();
        board.loadFromFen(fen);
        return board.legalMoves().isEmpty();
    }

    /**
     * A new game. The old game's review is kept for the Review button but not shown: popping it up
     * as the new game starts (when the old game's end was missed) only got in the way.
     */
    private void startGame() {
        games++;
        if (!counted && !review.isEmpty()) toCount = review.summary();
        counted = false;
        if (!review.isEmpty() || autoPlayed > 0 && !opponentReview.isEmpty()) previousGame = finishedNow(record.snapshot());
        if (!record.moves.isEmpty()) toArchive = finishedNow(record.snapshot());
        record = new GameRecord();
        review = new Coach.Review();
        opponentReview = new Coach.Review();
        jobs.clear();
        verdict = null;
        pendingSan = null;
        opponentVerdict = null;
        autoPlayed = 0;
        autoSent.clear();
        gameOver = false;
        reviewShown = false;
    }

    /** Grades every queued move whose analyses are in, oldest first. */
    private void gradeJobs() {
        while (!jobs.isEmpty()) {
            Job job = jobs.get(0);
            Analysis pre = analyses.get(job.step().before());
            if (pre == null) break;
            StockfishEngine.Score after;
            if (job.terminal()) after = Coach.terminalScore(job.step().after());
            else {
                Analysis post = analyses.get(job.step().after());
                if (post == null) break;
                after = Coach.negate(post.result().score());
            }
            jobs.remove(0);
            StockfishEngine.Score before = pre.result().score();
            if (!job.opponent() && job.step().san().equals(pendingSan)) pendingSan = null;
            if (before == null || after == null) continue; // the engine gave no score: skip rather than guess
            String best = pre.result().move();
            Coach.Grade grade = Coach.grade(before, after, job.step().uci(), best);
            // Why: the ideas behind Stockfish's move (or the move played, when it was as good), what the
            // played move got wrong, and for the opponent's move what it threatens.
            String fen = job.step().before(), played = job.step().uci();
            List<String> why, problems = List.of();
            if (job.opponent()) {
                why = new ArrayList<>();
                for (String reason : MoveReasons.reasonsFor(fen, played)) {
                    if (!reason.startsWith("A quiet") && !reason.startsWith("Stockfish’s top") && why.size() < 2) why.add(reason);
                }
            } else if (grade.kind() == Coach.Kind.BEST) {
                why = played.equals(best) ? MoveReasons.reasonsFor(fen, played, before, pre.result().variation()) : MoveReasons.reasonsFor(fen, played);
            } else {
                why = MoveReasons.reasonsFor(fen, best, before, pre.result().variation());
                Analysis post = job.terminal() ? null : analyses.get(job.step().after());
                if (grade.kind() != Coach.Kind.GOOD) problems = MoveReasons.problemsWith(fen, played, post == null ? null : post.result().move());
            }
            Coach.Entry entry = new Coach.Entry(job.moveLabel(), job.step().san(), job.step().uci(), job.step().before(),
                    job.opponent(), whiteBottom, grade.kind(), grade.drop(), grade.accuracy(), before, after,
                    best, Coach.sanOf(job.step().before(), best), Coach.lineOf(job.step().before(), pre.result().variation(), 4),
                    why, problems);
            if (job.opponent()) { opponentReview.add(entry); opponentVerdict = entry; }
            else {
                review.add(entry);
                verdict = entry;
                if (grade.kind() == Coach.Kind.MISTAKE || grade.kind() == Coach.Kind.BLUNDER) newMistakes.add(entry);
            }
        }
    }

    /**
     * The review to pop up now, once per game: when the game is over (or Auto-play waits for the
     * next one) and every move is graded. Null otherwise.
     */
    synchronized Finished reviewDue(boolean waitingForNextGame) {
        if ((gameOver || waitingForNextGame) && jobs.isEmpty() && !review.isEmpty() && !reviewShown) {
            reviewShown = true;
            if (!counted) { counted = true; toCount = review.summary(); }
            toArchive = finishedNow(record.snapshot());
            return toArchive;
        }
        return null;
    }

    /** What the Review button shows: this game, or the last finished one before a move is graded. */
    synchronized Finished reviewNow() {
        if (review.isEmpty() && previousGame != null) return previousGame;
        return finishedNow(record.snapshot());
    }

    /** This game's review with its record and both sides' graded moves. */
    private Finished finishedNow(GameRecord game) {
        List<Coach.Entry> graded = new ArrayList<>(review.moves);
        graded.addAll(opponentReview.moves);
        return new Finished(review.summary(), opponentReview.summary(), game, graded, autoPlayed);
    }

    /** True when {@link #reviewNow()} shows the previous game. */
    /** Whether this game has graded moves of the player's, for 📊 Review. */
    synchronized boolean hasReview() { return !review.isEmpty() || autoPlayed > 0 && !opponentReview.isEmpty(); }

    synchronized boolean showsPreviousGame() { return review.isEmpty() && previousGame != null; }

    /** A game that ended (or was left for a new one) for the list of past games, once; else null. */
    private Finished toArchive;
    synchronized Finished takeGameToArchive() {
        Finished game = toArchive;
        toArchive = null;
        return game;
    }

    /** The player's mistakes graded since the last call: new puzzles. */
    synchronized List<Coach.Entry> takeMistakes() {
        List<Coach.Entry> taken = new ArrayList<>(newMistakes);
        newMistakes.clear();
        return taken;
    }

    /** A finished game to count in the stats once, or null. */
    synchronized Coach.Summary takeGameToCount() {
        Coach.Summary summary = toCount;
        toCount = null;
        return summary;
    }

    synchronized Coach.Entry verdict() { return verdict; }
    synchronized Coach.Entry opponentVerdict() { return opponentVerdict; }
    /** The player's move being graded, or null. */
    synchronized String pendingSan() { return pendingSan; }
    synchronized boolean gameOver() { return gameOver; }
    /** Counts the games started, so the dock knows when to start its history afresh. */
    synchronized int games() { return games; }
}
