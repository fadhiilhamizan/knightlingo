package io.github.swarnimbandekar.knightlingo;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The player's settings, shown in the dock behind ⚙ and kept in SharedPreferences. Same keys,
 * choices and defaults as extension/src/settings.js. Values are strings ("1000", "true", "steps")
 * so every setting is stored and compared the same way; an unknown stored value reads as the default.
 */
final class UserSettings {
    record Choice(String value, String label) {}
    record Setting(String key, String label, String help, List<Choice> choices, String fallback) {}

    static final Map<String, Setting> ALL = new LinkedHashMap<>();
    private static void define(String key, String label, String help, String fallback, String... pairs) {
        List<Choice> choices = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) choices.add(new Choice(pairs[i], pairs[i + 1]));
        ALL.put(key, new Setting(key, label, help, choices, fallback));
    }
    static {
        define("hintLevel", "Hint", "Step by step: first which piece, then where, then the whole move.", "full",
                "full", "Whole move", "steps", "Step by step");
        define("hintArrows", "Arrows ahead", "How many moves the hint draws, numbered in order: 1 is your best move only; more add the opponent’s best reply (red, dashed), your next move (green), and so on.", "1",
                "1", "1", "2", "2", "3", "3", "4", "4", "6", "6");
        define("engineMs", "Thinking time", "Longer is stronger but slower.", "1000",
                "500", "0.5 s", "1000", "1 s", "2000", "2 s", "3000", "3 s");
        define("optionLines", "Their options", "How many of the opponent’s moves Hint lists while they think.", "5",
                "0", "Off", "3", "3", "5", "5");
        define("avoidDraws", "Avoid draws", "Stockfish sees the moves played, so when you are ahead it never repeats a position into a draw.", "true",
                "true", "On", "false", "Off");
        define("threats", "Threats", "Say what the opponent threatens on your turn.", "true", "true", "On", "false", "Off");
        define("unprotected", "Loose pieces", "Mark pieces on the board that are attacked and not protected.", "false",
                "false", "Off", "true", "On");
        define("autoGoal", "Auto goal", "Lose gives the game away on purpose (hangs pieces until mated), to bring your rating down.", "win",
                "win", "Win", "lose", "Lose");
        define("gradeAuto", "Grade Auto moves", "Off: the review grades only the moves you play yourself. On: Auto-play’s moves are graded too, as if you had played them.", "false",
                "false", "Off", "true", "On");
        define("autoDelayMs", "Auto pause", "Wait before Auto-play moves.", "0", "0", "None", "1000", "1 s", "2000", "2 s", "4000", "4 s");
        define("evalBar", "Eval bar", "A bar above the board with Stockfish's view of the game: more white, better for White.", "false",
                "false", "Off", "true", "On");
        define("palette", "Colours", "Colour-blind safe: blue, orange and yellow arrows and dots in place of green and red.", "standard",
                "standard", "Standard", "colourblind", "Colour-blind safe");
        define("historySize", "History", "How many earlier cards ‹ › keeps.", "10", "5", "5", "10", "10", "20", "20");
        define("textSize", "Text size", "", "100", "90", "Small", "100", "Normal", "115", "Large", "130", "Larger");
    }

    private final Map<String, String> values = new LinkedHashMap<>();

    /** Every setting at its default. */
    UserSettings() { for (Setting setting : ALL.values()) values.put(setting.key(), setting.fallback()); }

    /** The stored settings; a value that is not one of its setting's choices reads as the default. */
    static UserSettings load(SharedPreferences preferences) {
        UserSettings settings = new UserSettings();
        for (Setting setting : ALL.values()) settings.set(setting.key(), preferences.getString("setting." + setting.key(), setting.fallback()));
        return settings;
    }

    void save(SharedPreferences preferences) {
        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, String> entry : values.entrySet()) editor.putString("setting." + entry.getKey(), entry.getValue());
        editor.apply();
    }

    /** Sets a value if it is one of the setting's choices; returns whether it was. */
    boolean set(String key, String value) {
        Setting setting = ALL.get(key);
        if (setting == null) return false;
        for (Choice choice : setting.choices()) {
            if (choice.value().equals(value)) { values.put(key, value); return true; }
        }
        values.put(key, setting.fallback());
        return false;
    }

    String get(String key) { return values.get(key); }
    int number(String key) { return Integer.parseInt(values.get(key)); }
    boolean on(String key) { return Boolean.parseBoolean(values.get(key)); }
    boolean stepHints() { return "steps".equals(values.get("hintLevel")); }

    /** The dock card for the settings: one row of choices per setting. */
    CoachCards.Card card() { return card(0); }

    /** The settings card; with puzzles saved, a button to practise them. */
    CoachCards.Card card(int puzzleCount) {
        return card(puzzleCount > 0 ? "🧩 Practise your mistakes (" + puzzleCount + ")" : null);
    }

    /** The settings card; {@code practise} labels the practice button (null: no puzzles yet). */
    CoachCards.Card card(String practise) {
        List<CoachCards.Control> controls = new ArrayList<>();
        for (Setting setting : ALL.values()) {
            List<CoachCards.Option> choices = new ArrayList<>();
            for (Choice choice : setting.choices()) choices.add(new CoachCards.Option(choice.value(), choice.label(), choice.value().equals(values.get(setting.key()))));
            controls.add(new CoachCards.Control(setting.key(), setting.label(), setting.help(), choices));
        }
        List<CoachCards.Action> actions = new ArrayList<>();
        if (practise != null) actions.add(new CoachCards.Action("practise", practise, false));
        actions.add(new CoachCards.Action("trainer-open", "📖 Opening trainer", false));
        actions.add(new CoachCards.Action("elo-open", "🎯 Elo goal", false));
        actions.add(new CoachCards.Action("capture", "📷 Save a debug capture", false));
        actions.add(new CoachCards.Action("tour", "Show the tour again", false));
        actions.add(new CoachCards.Action("close-settings", "Done", true));
        return new CoachCards.Card("Settings", null, null, null, "Export and import your data from the Knightlingo app screen, while the coach is stopped.",
                null, List.of(), List.of(), controls, actions);
    }
}
