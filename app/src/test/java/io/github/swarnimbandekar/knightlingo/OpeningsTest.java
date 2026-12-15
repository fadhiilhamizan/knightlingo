package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

/** Opening names from the shared list; same checks as extension/test/openings.test.js. */
public class OpeningsTest {
    private static Openings load() throws Exception {
        Path path = Path.of("src/main/assets/openings.tsv");
        if (!Files.exists(path)) path = Path.of("app/src/main/assets/openings.tsv");
        return new Openings(new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void everyLineCanBePlayed() throws Exception {
        assertEquals(java.util.List.of(), load().skipped);
    }

    @Test public void namesAnOpeningAlsoByTransposition() throws Exception {
        Openings openings = load();
        String italian = "r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3";
        assertEquals("Italian Game", openings.at(italian).name());
        assertNull(openings.at("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"));
        assertEquals(3, Openings.moveNumber(italian));
    }
}
