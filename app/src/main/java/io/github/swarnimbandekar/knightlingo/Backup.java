package io.github.swarnimbandekar.knightlingo;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Export and import, as extension/src/backup.js and in the same JSON file: settings, puzzles, stats
 * and past games. An import replaces the settings and stats and adds the puzzles and games to those
 * already kept. The app has no internet permission: the file goes where the player saves it.
 */
final class Backup {
    private Backup() {}

    static final String FORMAT = "knightlingo-backup";
    static final int VERSION = 1;

    /** The backup file's text, from the "settings" and "puzzles" preferences. */
    static String make(SharedPreferences settingsStore, SharedPreferences practiceStore, String appVersion, long when) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", FORMAT).put("version", VERSION).put("app", appVersion).put("source", "android").put("exported", when);
        JSONObject settings = new JSONObject();
        UserSettings stored = UserSettings.load(settingsStore);
        for (String key : UserSettings.ALL.keySet()) settings.put(key, stored.get(key));
        root.put("settings", settings);
        JSONArray puzzles = new JSONArray();
        for (Puzzles.Puzzle p : Puzzles.decode(practiceStore.getString("puzzles", ""))) {
            puzzles.put(new JSONObject().put("fen", p.fen()).put("best", p.best()).put("played", p.played() == null ? JSONObject.NULL : p.played())
                    .put("san", p.san()).put("bestSan", p.bestSan()).put("whiteBottom", p.whiteBottom()).put("kind", p.kind())
                    .put("added", p.added()).put("solved", p.solved()).put("due", p.due()).put("streak", p.streak()));
        }
        root.put("puzzles", puzzles);
        Stats stats = Stats.decode(practiceStore.getString("stats", ""));
        JSONObject counts = new JSONObject();
        for (Map.Entry<Coach.Kind, Integer> e : stats.counts.entrySet()) counts.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getValue());
        JSONArray recent = new JSONArray();
        for (int accuracy : stats.recent) recent.put(accuracy);
        root.put("stats", new JSONObject().put("games", stats.games).put("moves", stats.moves).put("accuracySum", stats.accuracySum)
                .put("counts", counts).put("openings", new JSONObject(stats.openings)).put("themes", new JSONObject(stats.themes)).put("recent", recent));
        JSONArray games = new JSONArray();
        for (JSONObject game : GameHistory.decode(practiceStore.getString("games", ""))) games.put(game);
        root.put("games", games);
        return root.toString(1);
    }

    /** A file name for a backup made at {@code when}: knightlingo-backup-2026-12-17.json. */
    static String name(long when) {
        return "knightlingo-backup-" + new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date(when)) + ".json";
    }

    /** What an import did, in words for the player. */
    record Result(int settings, int puzzles, int games, boolean stats) {
        String words() {
            return "Imported " + (settings > 0 ? "settings, " : "") + (stats ? "stats, " : "") + puzzles + " puzzles and " + games + " past games.";
        }
    }

    /** Reads a backup into the preferences; throws IllegalArgumentException with words for the player. */
    static Result restore(String text, SharedPreferences settingsStore, SharedPreferences practiceStore) {
        JSONObject root;
        try { root = new JSONObject(text); } catch (JSONException e) { throw new IllegalArgumentException("This file is not a Knightlingo backup (not JSON)."); }
        if (!FORMAT.equals(root.optString("format"))) throw new IllegalArgumentException("This file is not a Knightlingo backup.");
        if (root.optInt("version") > VERSION) throw new IllegalArgumentException("This backup comes from a newer Knightlingo. Update Knightlingo first.");

        int settingsRead = 0;
        JSONObject settings = root.optJSONObject("settings");
        if (settings != null) {
            UserSettings current = UserSettings.load(settingsStore);
            for (Iterator<String> keys = settings.keys(); keys.hasNext(); ) {
                String key = keys.next();
                // The extension stores values as JSON (numbers, booleans); the app keeps text.
                if (current.set(key, String.valueOf(settings.opt(key)))) settingsRead++;
            }
            current.save(settingsStore);
        }

        SharedPreferences.Editor edit = practiceStore.edit();
        List<Puzzles.Puzzle> added = new ArrayList<>();
        JSONArray puzzles = root.optJSONArray("puzzles");
        for (int i = 0; puzzles != null && i < puzzles.length(); i++) {
            JSONObject p = puzzles.optJSONObject(i);
            if (p == null || !p.has("fen") || !p.has("best")) continue;
            long addedAt = p.optLong("added");
            added.add(new Puzzles.Puzzle(p.optString("fen"), p.optString("best"), p.isNull("played") ? null : p.optString("played", null),
                    p.optString("san"), p.optString("bestSan"), p.optBoolean("whiteBottom", true), p.optString("kind", "mistake"),
                    addedAt, p.optInt("solved"), p.optLong("due", addedAt), p.optInt("streak")));
        }
        if (!added.isEmpty()) {
            edit.putString("puzzles", Puzzles.encode(Puzzles.add(Puzzles.decode(practiceStore.getString("puzzles", "")), added, Puzzles.LIMIT)));
        }

        boolean statsRead = false;
        JSONObject s = root.optJSONObject("stats");
        if (s != null && s.has("games")) {
            Stats stats = new Stats();
            stats.games = s.optInt("games");
            stats.moves = s.optInt("moves");
            stats.accuracySum = s.optDouble("accuracySum", 0);
            JSONObject counts = s.optJSONObject("counts");
            for (Coach.Kind kind : Coach.Kind.values()) stats.counts.put(kind, counts == null ? 0 : counts.optInt(kind.name().toLowerCase(Locale.ROOT)));
            copy(s.optJSONObject("openings"), stats.openings);
            copy(s.optJSONObject("themes"), stats.themes);
            JSONArray recent = s.optJSONArray("recent");
            for (int i = 0; recent != null && i < recent.length() && i < Stats.RECENT; i++) {
                Object game = recent.opt(i);
                // The extension keeps {accuracy, ...} per game; the app only the accuracy.
                if (game instanceof JSONObject) stats.recent.add(((JSONObject) game).optInt("accuracy"));
                else if (game instanceof Number) stats.recent.add(((Number) game).intValue());
            }
            edit.putString("stats", stats.encode());
            statsRead = true;
        }

        int gamesRead = 0;
        JSONArray games = root.optJSONArray("games");
        if (games != null) {
            List<JSONObject> list = GameHistory.decode(practiceStore.getString("games", ""));
            for (int i = games.length() - 1; i >= 0; i--) {
                JSONObject game = games.optJSONObject(i);
                if (game == null || !game.has("start") || !game.has("moves")) continue;
                list = GameHistory.add(list, game, GameHistory.LIMIT);
                gamesRead++;
            }
            edit.putString("games", GameHistory.encode(list));
        }
        edit.apply();
        return new Result(settingsRead, added.size(), gamesRead, statsRead);
    }

    private static void copy(JSONObject from, Map<String, Integer> to) {
        if (from == null) return;
        for (Iterator<String> keys = from.keys(); keys.hasNext(); ) {
            String key = keys.next();
            to.put(key, from.optInt(key));
        }
    }
}
