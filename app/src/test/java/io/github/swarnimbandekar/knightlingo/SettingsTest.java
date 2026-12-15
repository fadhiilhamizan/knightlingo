package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import org.junit.Test;

/** Settings (⚙) and step-by-step hints; mirrors extension/test/settings.test.js. */
public class SettingsTest {
    @Test public void onlyKnownChoicesAreKept() {
        UserSettings settings = new UserSettings();
        assertEquals(1000, settings.number("engineMs"));
        assertTrue(settings.set("engineMs", "2000"));
        assertEquals(2000, settings.number("engineMs"));
        assertFalse(settings.set("optionLines", "7"));
        assertEquals(5, settings.number("optionLines"));
        assertTrue(settings.set("hintLevel", "steps"));
        assertTrue(settings.stepHints());
        CoachCards.Control engine = settings.card().controls().stream().filter(c -> c.key().equals("engineMs")).findFirst().orElseThrow();
        assertEquals(1, engine.choices().stream().filter(CoachCards.Option::on).count());
        assertEquals(UserSettings.ALL.size(), settings.card().controls().size());
    }

    @Test public void aStepHintNamesThePieceThenTheSquare() {
        String start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
        HintSteps.Step one = HintSteps.at(start, "g1f3", 1);
        assertEquals("Move your knight", one.title());
        assertFalse(one.showArrow());
        assertTrue(one.note().contains("knight on g1"));
        HintSteps.Step two = HintSteps.at(start, "g1f3", 2);
        assertEquals("Knight g1 → f3", two.title());
        assertTrue(two.showArrow());
        assertNull(HintSteps.at(start, "g1f3", 3));
        assertNull(HintSteps.at(start, "e2e5", 1));
    }
}
