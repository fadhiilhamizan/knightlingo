package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

/** Why a move is played: the same positions and words as extension/test/reasons.test.js. */
public class MoveReasonsTest {
    private static final String[][] CASES = {
            {"checkmate", "6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", "a1a8", "Checkmate"},
            {"knight fork with check", "r3k3/8/8/1N6/8/8/8/4K3 w - - 0 1", "b5c7", "Fork"},
            {"free piece", "4k3/8/8/8/3n4/8/8/3QK3 w - - 0 1", "d1d4", "Wins the knight on d4 for free"},
            {"winning material", "4k3/8/8/3q4/4P3/8/8/4K3 w - - 0 1", "e4d5", "Wins"},
            {"pin to the king", "4k3/8/2n5/8/8/8/8/4KB2 w - - 0 1", "f1b5", "Pins the knight on c6 to the king"},
            {"skewer", "4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1", "a1e1", "Skewer"},
            {"stops a mate threat", "4r1k1/5ppp/8/8/8/8/5PPP/6K1 w - - 0 1", "h2h3", "Stops a checkmate threat (the rook on e8 goes to e1, mate)"},
            {"threatens mate", "6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "g1f1", "Threatens checkmate next move (the rook on d1 goes to d8, mate)"},
            {"castling", "r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", "e1g1", "Castles"},
            {"development", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "g1f3", "Develops the knight"},
            {"centre", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "e2e4", "centre"},
            {"passed pawn", "4k3/8/8/3P4/8/8/8/4K3 w - - 0 1", "d5d6", "passed pawn"},
            {"promotion", "8/3P2k1/8/8/8/8/8/4K3 w - - 0 1", "d7d8q", "Promotes the pawn to a queen"},
            {"escape from attack", "4k3/8/8/4p3/3N4/8/8/4K3 w - - 0 1", "d4f3", "out of danger"},
            {"open file", "4k3/pp4pp/8/8/8/8/PP4PP/R5K1 w - - 0 1", "a1d1", "open d-file"},
            {"rook to the 7th", "6k1/pp3ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "d1d7", "7th rank"},
            {"out of check", "4k3/8/8/8/8/8/3q4/4K3 w - - 0 1", "e1d2", "out of check"},
            {"discovered check", "4k3/8/8/8/8/4N3/8/4R1K1 w - - 0 1", "e3d5", "Discovered check"},
            {"king activity", "8/8/8/3k4/8/8/2p5/6K1 w - - 0 1", "g1f2", "king"},
    };

    private static void has(List<String> reasons, String text) {
        for (String reason : reasons) if (reason.contains(text)) return;
        fail("expected \"" + text + "\" in " + reasons);
    }

    @Test public void namesTheIdeaBehindEachClassicMove() {
        for (String[] c : CASES) {
            List<String> reasons = MoveReasons.reasonsFor(c[1], c[2]);
            has(reasons, c[3]);
            assertTrue(c[0], !reasons.isEmpty() && reasons.size() <= MoveReasons.MAX_REASONS);
        }
    }

    @Test public void namesAForcedMateFromTheEngine() {
        has(MoveReasons.reasonsFor("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", "a1a7", new StockfishEngine.Score(0, 3), null), "forced mate in 3");
    }

    @Test public void namesWhatStockfishExpectsNext() {
        String fen = "r1bqkbnr/1ppp1ppp/p1n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4";
        has(MoveReasons.reasonsFor(fen, "b5c6", null, "b5c6 d7c6 f3e5"), "Sets up the next move: after the pawn on d7 takes the bishop on c6, the knight on f3 takes the pawn on e5");
    }

    @Test public void everyMoveGetsAReason() {
        assertEquals(1, MoveReasons.reasonsFor("4k3/8/8/8/8/8/8/4K3 w - - 0 1", "e1d1", new StockfishEngine.Score(0, null), null).size());
    }

    @Test public void namesWhatAWeakMoveGetsWrong() {
        has(MoveReasons.problemsWith("4k3/8/4p3/8/8/2N5/8/4K3 w - - 0 1", "c3d5", null), "Puts the knight on d5 where it can be taken");
        has(MoveReasons.problemsWith("1r4k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1", "a1a5", null), "Allows checkmate: the rook on b8 goes to b1, mate");
        has(MoveReasons.problemsWith("4k3/8/4p3/8/8/2N5/8/4K3 w - - 0 1", "c3d5", "e6d5"), "Their best answer: the pawn on e6 takes the knight on d5. Wins the knight on d5 for free");
    }

    /** Positions from random games with the extension's answers (reasons-parity.tsv): same words here. */
    @Test public void saysExactlyWhatTheExtensionSays() throws Exception {
        int checked = 0;
        StringBuilder diffs = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(getClass().getResourceAsStream("/reasons-parity.tsv"), StandardCharsets.UTF_8))) {
            for (String row; (row = in.readLine()) != null; ) {
                if (row.isBlank()) continue;
                String[] c = row.split("\t", -1);
                String reasons = String.join(" | ", MoveReasons.reasonsFor(c[0], c[1]));
                String problems = String.join(" | ", MoveReasons.problemsWith(c[0], c[1], null));
                if (!reasons.equals(c[2])) diffs.append("\n").append(c[0]).append(" ").append(c[1]).append("\n  js:   ").append(c[2]).append("\n  java: ").append(reasons);
                if (!problems.equals(c[3])) diffs.append("\n").append(c[0]).append(" ").append(c[1]).append(" problems\n  js:   ").append(c[3]).append("\n  java: ").append(problems);
                checked++;
            }
        }
        assertTrue(checked > 100);
        assertEquals("", diffs.toString());
    }
}
