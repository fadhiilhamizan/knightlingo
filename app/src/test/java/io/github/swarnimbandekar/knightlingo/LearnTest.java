package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import com.github.bhlangonijr.chesslib.Board;
import java.util.List;
import org.junit.Test;

/** Learning mode. The Coach cases mirror extension/test/coach.test.js. */
public class LearnTest {
    private static final String START = new Board().getFen();

    private static String after(String fen, String... sans) {
        Board board = new Board();
        board.loadFromFen(fen);
        for (String san : sans) board.doMove(san);
        return board.getFen();
    }

    private static StockfishEngine.Score cp(int value) { return StockfishEngine.Score.centipawns(value); }
    private static StockfishEngine.Score mate(int value) { return StockfishEngine.Score.mateIn(value); }

    // ---- Coach ---------------------------------------------------------------------------------

    @Test public void findsTheSingleMoveBetweenTwoConfirmedPositions() {
        List<Coach.Step> moves = Coach.findMoves(START, after(START, "e4"));
        assertEquals(1, moves.size());
        assertEquals("e4", moves.get(0).san());
        assertEquals("e2e4", moves.get(0).uci());
        assertEquals('w', moves.get(0).color());
        assertEquals(START, moves.get(0).before());
    }

    @Test public void findsBothMovesWhenTheReplyArrivedBeforeAFrameWasRead() {
        List<Coach.Step> moves = Coach.findMoves(START, after(START, "Nf3", "d5"));
        assertEquals("Nf3", moves.get(0).san());
        assertEquals("d5", moves.get(1).san());
        assertEquals(after(START, "Nf3").split(" ")[0], moves.get(0).after().split(" ")[0]);
    }

    @Test public void givesUpOnPositionsMoreThanTwoMovesApart() {
        assertNull(Coach.findMoves(START, after(START, "e4", "e5", "Nf3")));
    }

    @Test public void winningChancesAreSymmetricAndMatesAreCertain() {
        assertEquals(0, Coach.winChance(cp(0)), 0);
        assertEquals(0, Coach.winChance(cp(300)) + Coach.winChance(cp(-300)), 1e-12);
        assertEquals(1, Coach.winChance(mate(3)), 0);
        assertEquals(-1, Coach.winChance(mate(-1)), 0);
        assertEquals(cp(-40), Coach.negate(cp(40)));
        assertEquals(mate(-2), Coach.negate(mate(2)));
    }

    private static Coach.Kind kind(StockfishEngine.Score before, StockfishEngine.Score after) {
        return Coach.grade(before, after, "a", "b").kind();
    }

    @Test public void gradesByTheDropInWinningChances() {
        assertEquals("the engine move is always best", Coach.Kind.BEST, Coach.grade(cp(50), cp(-500), "e2e4", "e2e4").kind());
        assertEquals(Coach.Kind.BEST, kind(cp(50), cp(45)));
        assertEquals(Coach.Kind.GOOD, kind(cp(50), cp(0)));
        assertEquals(Coach.Kind.INACCURACY, kind(cp(50), cp(-20)));
        assertEquals(Coach.Kind.MISTAKE, kind(cp(50), cp(-60)));
        assertEquals(Coach.Kind.BLUNDER, kind(cp(50), cp(-400)));
        assertEquals("a big win kept is not a blunder", Coach.Kind.GOOD, kind(mate(2), cp(900)));
        assertEquals("two pawns matter little when already winning", Coach.Kind.GOOD, kind(cp(900), cp(700)));
    }

    @Test public void deliveringMateIsGradedBestAndStalemateIsADraw() {
        String mated = after(START, "f3", "e5", "g4", "Qh4#");
        assertEquals(mate(0), Coach.terminalScore(mated));
        assertEquals(Coach.Kind.BEST, Coach.grade(mate(1), Coach.terminalScore(mated), "d8h4", "a7a6").kind());
        assertEquals(cp(0), Coach.terminalScore("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1"));
    }

    @Test public void accuracyIsPerfectForAPerfectMoveAndFallsWithTheDrop() {
        assertTrue(Coach.grade(cp(20), cp(20), "a", "b").accuracy() > 99.9);
        assertTrue(Coach.grade(cp(20), cp(-600), "a", "b").accuracy() < 20);
    }

    @Test public void formatsScoresForThePlayer() {
        assertEquals("+1.2", Coach.formatScore(cp(123)));
        assertEquals("-0.4", Coach.formatScore(cp(-40)));
        assertEquals("0.0", Coach.formatScore(cp(0)));
        assertEquals("#3", Coach.formatScore(mate(3)));
        assertEquals("#-2", Coach.formatScore(mate(-2)));
    }

    @Test public void namesTheEngineMoveAndItsLineInSan() {
        String fen = after(START, "e4", "e5", "Nf3", "Nc6");
        assertEquals("Bb5", Coach.sanOf(fen, "f1b5"));
        assertEquals("3. Bb5 a6 4. Ba4 Nf6", Coach.lineOf(fen, "f1b5 a7a6 b5a4 g8f6 e1g1", 4));
        String black = after(fen, "Bb5");
        assertEquals("3… a6 4. Ba4", Coach.lineOf(black, "a7a6 b5a4", 4));
        assertEquals("", Coach.lineOf(black, "zz", 4));
    }

    @Test public void movesAreDescribedWithPieceNames() {
        String fen = after(START, "e4", "e5", "Nf3", "Nc6", "Bc4", "Nf6");
        assertEquals("Knight f3 → g5", Coach.moveWords(fen, "f3g5"));
        assertEquals("Bishop c4 takes pawn on f7", Coach.moveWords(fen, "c4f7"));
        assertEquals("Castle kingside (King e1 → g1)", Coach.moveWords(fen, "e1g1"));
        assertEquals("Pawn a7 → a8, becomes a queen", Coach.moveWords("8/P7/8/8/8/8/8/k6K w - - 0 1", "a7a8q"));
        assertEquals("Pawn e5 takes pawn on d6", Coach.moveWords("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", "e5d6"));
    }

    @Test public void theReviewAveragesAccuracyAndListsTheWorstSlipsFirst() {
        Coach.Review review = new Coach.Review();
        assertNull(review.summary().accuracy());
        review.add(entry(Coach.Kind.BEST, 0, 100));
        review.add(entry(Coach.Kind.MISTAKE, .25, 40));
        review.add(entry(Coach.Kind.BLUNDER, .5, 10));
        Coach.Summary summary = review.summary();
        assertEquals(3, summary.total());
        assertEquals(50, summary.accuracy(), 1e-9);
        assertEquals(Integer.valueOf(1), summary.counts().get(Coach.Kind.BLUNDER));
        assertEquals(Coach.Kind.BLUNDER, summary.worst().get(0).kind());
        assertEquals(2, summary.worst().size());
    }

    private static Coach.Entry entry(Coach.Kind kind, double drop, double accuracy) {
        return new Coach.Entry("1.", "e4", "e2e4", START, false, true, kind, drop, accuracy, cp(0), cp(0), "e2e4", "e4", "");
    }

    // ---- LearnSession --------------------------------------------------------------------------

    /** Answers every analysis the session asks for with this score and best move. */
    private static void analyzeAll(LearnSession session, String observed, int cpForSideToMove, String bestMove) {
        for (int i = 0; i < 10; i++) {
            String fen = session.wanted(observed, true, true, false, true);
            if (fen == null) return;
            session.store(fen, new StockfishEngine.Result(bestMove, bestMove, 20, cp(cpForSideToMove)));
        }
        fail("the session kept asking for analyses");
    }

    @Test public void learnModeGradesThePlayersMoveAndTheOpponentsReply() {
        LearnSession session = new LearnSession();
        String start = START;
        session.onPosition(null, start, "start", true, false);
        String afterE4 = after(start, "e4");
        session.onPosition(start, afterE4, "successor", true, false);
        assertEquals("e4", session.pendingSan());
        String afterE5 = after(afterE4, "e5");
        session.onPosition(afterE4, afterE5, "successor", true, false);
        // Every position scores +0.3 for the side to move, so each move drops about 0.11 in winning chances.
        analyzeAll(session, afterE5, 30, "g1f3");
        assertNull(session.pendingSan());
        Coach.Entry mine = session.verdict(), theirs = session.opponentVerdict();
        assertEquals("e4", mine.san());
        assertFalse(mine.opponent());
        assertEquals("1.", mine.moveLabel());
        assertEquals("e5", theirs.san());
        assertTrue(theirs.opponent());
        assertEquals("1…", theirs.moveLabel());
        assertEquals(Coach.Kind.INACCURACY, mine.kind());
        assertEquals(Coach.Kind.INACCURACY, theirs.kind());
        assertEquals("Nf3", mine.bestSan());
    }

    @Test public void theCurrentPositionIsAnalyzedBeforeGradingJobs() {
        LearnSession session = new LearnSession();
        session.onPosition(null, START, "start", true, false);
        String afterE4 = after(START, "e4"), afterE5 = after(afterE4, "e5");
        session.onPosition(START, afterE4, "successor", true, false);
        session.onPosition(afterE4, afterE5, "successor", true, false);
        assertEquals(afterE5, session.wanted(afterE5, true, true, false, true));
        assertEquals("the grading jobs come next", START, session.wanted(afterE5, true, true, false, false));
    }

    @Test public void movesAreGradedWithLearnOffButNotDuringAutoPlay() {
        LearnSession session = new LearnSession();
        session.onPosition(null, START, "start", true, false);
        String afterE4 = after(START, "e4");
        // Learn is off: the move is still queued, so 📊 Review has the whole game.
        session.onPosition(START, afterE4, "successor", true, false);
        assertEquals(START, session.wanted(afterE4, true, false, false, false));
        LearnSession auto = new LearnSession();
        auto.onPosition(null, START, "start", true, false);
        auto.onPosition(START, afterE4, "successor", true, true);
        assertNull(auto.wanted(afterE4, true, false, false, false));
    }

    @Test public void gradeAutoMovesGradesAutoPlaysMovesToo() {
        String afterE4 = after(START, "e4");
        LearnSession auto = new LearnSession();
        auto.gradeAuto = true;
        auto.onPosition(null, START, "start", true, false);
        auto.onPosition(START, afterE4, "successor", true, true);
        assertEquals("Settings → Grade Auto moves queues the Auto move", START, auto.wanted(afterE4, true, false, false, false));
    }

    @Test public void theHintsLineAheadIsNumberedAndSaysWhoseMoveEachIs() {
        List<Coach.LineMove> moves = Coach.lineAhead(START, "e2e4 e7e5 g1f3 b8c6", 3);
        assertEquals(3, moves.size());
        assertEquals("e4", moves.get(0).san());
        assertTrue(moves.get(0).mine());
        assertFalse(moves.get(1).mine());
        assertEquals(3, moves.get(2).n());
        assertEquals("stops at an illegal move", 1, Coach.lineAhead(START, "e2e4 e2e4", 5).size());
        List<Coach.LineMove> mate = Coach.lineAhead("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2", "d8h4 a2a3", 4);
        assertEquals("stops at mate", 1, mate.size());
        assertTrue(Coach.lineAhead("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", "e4d5", 1).get(0).capture());
    }

    @Test public void theFinishedGamesReviewIsKeptButNotShownWhenTheNextGameStarts() {
        LearnSession session = new LearnSession();
        session.onPosition(null, START, "start", true, false);
        String afterE4 = after(START, "e4");
        session.onPosition(START, afterE4, "successor", true, false);
        analyzeAll(session, afterE4, 20, "e2e4");
        assertEquals(1, session.reviewNow().mine().total());
        // The end of that game was missed; a new one starts.
        session.onPosition(afterE4, START, "start", false, false);
        assertNull("no pop-up for the old game", session.reviewDue(false));
        assertTrue(session.showsPreviousGame());
        assertEquals(1, session.reviewNow().mine().total());
        assertNull(session.verdict());
    }

    @Test public void theReviewPopsUpOnceWhenTheGameEnds() {
        LearnSession session = new LearnSession();
        String fen = after(START, "f3", "e5", "g4");
        session.onPosition(null, fen, "midgame", false, false);
        String mated = after(fen, "Qh4#");
        session.onPosition(fen, mated, "successor", false, false);
        assertNull("not before the move is graded", session.reviewDue(false));
        analyzeAll(session, mated, 5000, "d8h4");
        assertTrue(session.gameOver());
        LearnSession.Finished review = session.reviewDue(false);
        assertNotNull(review);
        assertEquals(Integer.valueOf(1), review.mine().counts().get(Coach.Kind.BEST));
        assertNull("only once", session.reviewDue(false));
    }

    // ---- CoachCards (mirrors verdictCard/opponentBlock tests in coach.test.js) -----------------

    private static Coach.Entry graded(Coach.Kind kind, boolean opponent) {
        String fen = after(START, "e4", "e5");
        return new Coach.Entry("2.", "Qh5", "d1h5", fen, opponent, true, kind, .4, 10, cp(30), cp(-350),
                "g1f3", "Nf3", "2. Nf3 Nc6");
    }

    @Test public void theVerdictShowsTheBetterMoveInWordsAndOnADiagram() {
        CoachCards.Card card = CoachCards.verdict(graded(Coach.Kind.BLUNDER, false), "Your last move");
        assertEquals("?? Blunder", card.badge());
        assertEquals("red", card.badgeTone());
        assertEquals("2. Qh5", card.title());
        assertEquals("Better: Knight g1 → f3", card.note());
        assertEquals(after(START, "e4", "e5"), card.diagram().fen());
        assertEquals("your move, then the better one", "d1h5 g1f3",
                card.diagram().arrows().get(0).from() + card.diagram().arrows().get(0).to() + " "
                        + card.diagram().arrows().get(1).from() + card.diagram().arrows().get(1).to());
        assertEquals("Your move", card.legend().get(0).name());
        assertArrayEquals(new String[]{"Eval", "+0.3 → -3.5"}, card.rows().get(0));
        assertArrayEquals(new String[]{"Best line", "2. Nf3 Nc6"}, card.rows().get(1));
        assertEquals("?? Blunder 2. Qh5 · Better: Knight g1 → f3", CoachCards.verdictLine(graded(Coach.Kind.BLUNDER, false)));
    }

    @Test public void aBestMoveNeedsNoDiagram() {
        Coach.Entry best = new Coach.Entry("1.", "Nf3", "g1f3", START, false, true, Coach.Kind.BEST, 0, 100,
                cp(30), cp(30), "g1f3", "Nf3", "");
        CoachCards.Card card = CoachCards.verdict(best, "Your last move");
        assertEquals("Same move Stockfish picked.", card.note());
        assertNull(card.diagram());
        assertEquals("✓ Best 1. Nf3", CoachCards.verdictLine(best));
    }

    @Test public void theOpponentBlockSaysWhatWasBetterForThemAndWhenToPunish() {
        CoachCards.Card slip = CoachCards.opponent(graded(Coach.Kind.BLUNDER, true));
        assertEquals("?? Blunder", slip.badge());
        assertTrue(slip.note().startsWith("Better for them: Knight g1 → f3\nThey slipped"));
        assertEquals("A solid move.", CoachCards.opponent(graded(Coach.Kind.GOOD, true)).note());
        assertFalse(CoachCards.opponent(graded(Coach.Kind.INACCURACY, true)).note().contains("punish"));
        assertEquals("Their move", CoachCards.verdict(graded(Coach.Kind.MISTAKE, true), "x").legend().get(0).name());
    }

    @Test public void theHintNamesThePieceAndItsLine() {
        String fen = after(START, "e4", "e5");
        StockfishEngine.Result result = new StockfishEngine.Result("g1f3", "g1f3 b8c6 f1b5", 20, cp(34));
        CoachCards.Card card = CoachCards.tip(fen, MoveTip.explain(fen, result), result);
        assertEquals("♞ Knight g1 → f3", card.title());
        assertArrayEquals(new String[]{"Eval", "+0.3"}, card.rows().get(0));
        assertArrayEquals(new String[]{"Line", "2. Nf3 Nc6 3. Bb5"}, card.rows().get(1));
        assertEquals("♚ Castle kingside (King e1 → g1)", CoachCards.moveLine("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", "e1g1"));
    }
}
