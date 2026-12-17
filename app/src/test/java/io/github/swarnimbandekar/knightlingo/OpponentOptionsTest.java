package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** The opponent's options (Hint while they think), the MultiPV lines they come from, and the dock history. Mirrors extension/test/options.test.js and history.test.js. */
public class OpponentOptionsTest {
    private static StockfishEngine.Line line(String variation, int cp) {
        return new StockfishEngine.Line(variation.split(" ")[0], variation, StockfishEngine.Score.centipawns(cp), 12);
    }

    @Test public void multipvInfoLinesBecomeTheBestFewLines() {
        List<StockfishEngine.Info> infos = new ArrayList<>();
        for (String text : new String[]{
                "info depth 10 seldepth 12 multipv 1 score cp 30 nodes 1 pv e7e5 g1f3",
                "info depth 10 seldepth 12 multipv 2 score cp 20 nodes 1 pv c7c5 g1f3",
                "info depth 11 seldepth 13 multipv 1 score cp 35 nodes 1 pv e7e5 g1f3 b8c6",
                "info depth 11 seldepth 13 multipv 2 score cp 15 upperbound nodes 1 pv c7c5",
                "info depth 11 seldepth 13 multipv 2 score cp 18 nodes 1 pv c7c5 g1f3 d7d6",
                "info depth 6 seldepth 6 multipv 3 score cp -400 nodes 1 pv f7f6",
                "info string NNUE evaluation"}) infos.add(StockfishEngine.parseInfo(text));
        List<StockfishEngine.Line> lines = StockfishEngine.collectLines(infos);
        assertEquals(2, lines.size());
        assertEquals("e7e5", lines.get(0).move());
        assertEquals(StockfishEngine.Score.centipawns(35), lines.get(0).score());
        assertEquals("c7c5 g1f3 d7d6", lines.get(1).variation());
        assertEquals(1, StockfishEngine.parseInfo("info depth 5 score mate -2 pv a1a2").rank());
    }

    @Test public void anOptionButtonNamesItsPositionSoItWorksInTheHistory() {
        String afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";
        List<OpponentOptions.Option> options = OpponentOptions.of(afterE4, List.of(line("e7e5 g1f3", -20), line("c7c5 g1f3", -30)));
        CoachCards.Card card = OpponentOptions.card(options, afterE4, true, 1);
        assertTrue(OpponentOptions.isOptionsCard(card));
        CoachCards.Option second = card.controls().get(0).choices().get(1);
        assertTrue(second.on());
        assertEquals(new OpponentOptions.Pick(1, afterE4), OpponentOptions.parsePick(second.value()));
        assertEquals(new OpponentOptions.Pick(2, null), OpponentOptions.parsePick("2"));
    }

    @Test public void listsTheirSensibleMovesWithYourAnswer() {
        String afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";
        List<OpponentOptions.Option> options = OpponentOptions.of(afterE4, List.of(
                line("c7c5 g1f3 d7d6", -30), line("e7e5 g1f3 b8c6", -35), line("g8f6 e4e5 f6d5", -60), line("f7f6 d2d4", -900)));
        assertEquals(3, options.size());
        assertEquals("Pawn c7 → c5", options.get(0).words());
        assertEquals("Knight g1 → f3", options.get(0).reply().words());
        assertEquals("Pawn e4 → e5", options.get(2).reply().words());
        assertTrue(options.get(2).reply().reason().contains("pawn on e4 out of danger"));
        assertEquals("+0.3", options.get(0).eval());
        CoachCards.Card card = OpponentOptions.card(options);
        assertTrue(card.note().startsWith("1. Pawn c7 → c5 (their best)\n   → You: Knight g1 → f3"));
        assertEquals("3 sensible moves for them", card.title());
    }

    @Test public void aMoveThatEndsTheGameHasNoAnswer() {
        String before = "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4";
        List<OpponentOptions.Option> options = OpponentOptions.of(before,
                List.of(new StockfishEngine.Line("h5f7", "h5f7", StockfishEngine.Score.mateIn(1), 10)));
        assertEquals(1, options.size());
        assertNull(options.get(0).reply());
        assertTrue(OpponentOptions.card(options).note().contains("ends the game"));
    }

    @Test public void historyKeepsNewInformationAndStepsThroughIt() {
        InfoHistory h = new InfoHistory(3);
        h.record(List.of("tip A"), List.of(CoachCards.note("1")), "move 1");
        h.record(List.of("tip A", "mine A"), List.of(CoachCards.note("1b")), "move 1");
        assertEquals(1, h.entries.size());
        h.record(List.of("mine A"), List.of(CoachCards.note("part")), "move 1");
        assertEquals(1, h.entries.size());
        assertNull(h.nav());
        h.record(List.of("options B"), List.of(CoachCards.note("2")), "move 2");
        assertEquals("Latest", h.nav().text());
        h.back();
        assertEquals("1b", h.viewing().cards.get(0).note());
        assertEquals("Earlier · move 1 · 1/2", h.nav().text());
        assertFalse(h.nav().back());
        h.forward();
        assertNull(h.viewing());
        h.record(List.of(), List.of(CoachCards.note("status")), "move 2");
        h.back();
        assertEquals("2", h.viewing().cards.get(0).note());
    }

    @Test public void historyKeepsAtMostTheLimit() {
        InfoHistory h = new InfoHistory(2);
        h.record(List.of("a"), List.of(), "1");
        h.record(List.of("b"), List.of(), "2");
        h.back();
        assertNotNull(h.viewing());
        h.record(List.of("c"), List.of(), "3");
        assertEquals(2, h.entries.size());
        assertNull(h.viewing());
    }

    @Test public void theOpponentsOptionsAreSearchedWhileTheyThink() {
        LearnSession session = new LearnSession();
        String afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";
        LearnSession.Request request = session.next(afterE4, true, false, false, true, true);
        assertEquals(afterE4, request.fen());
        assertEquals(OpponentOptions.LINES, request.multipv());
        assertNull("Hint off: nothing to search", session.next(afterE4, true, false, false, true, false));
    }
}
