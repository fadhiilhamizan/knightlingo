package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stats across games, as in extension/src/stats.js: games graded, average accuracy, the grades of
 * all moves, the openings played and the last games' accuracy for a trend. Stored as text in
 * SharedPreferences.
 */
final class Stats {
    static final int RECENT = 20;

    int games, moves;
    double accuracySum;
    final Map<Coach.Kind, Integer> counts = new EnumMap<>(Coach.Kind.class);
    final Map<String, Integer> openings = new LinkedHashMap<>();
    /** The last games' accuracy, newest first. */
    final List<Integer> recent = new ArrayList<>();
    /** How often each kind of slip came back (Themes). */
    final Map<String, Integer> themes = new LinkedHashMap<>();

    /** Counts one more slip of this theme. */
    void addTheme(String theme) { themes.merge(theme, 1, Integer::sum); }

    Stats() { for (Coach.Kind kind : Coach.Kind.values()) counts.put(kind, 0); }

    /** Counts one more game: its review summary and opening name (or null). */
    void addGame(Coach.Summary summary, String opening) {
        if (summary == null || summary.total() == 0 || summary.accuracy() == null) return;
        games++;
        moves += summary.total();
        accuracySum += summary.accuracy();
        for (Coach.Kind kind : Coach.Kind.values()) counts.merge(kind, summary.counts().getOrDefault(kind, 0), Integer::sum);
        if (opening != null) openings.merge(opening, 1, Integer::sum);
        recent.add(0, (int) Math.round(summary.accuracy()));
        while (recent.size() > RECENT) recent.remove(recent.size() - 1);
    }

    record Summary(int games, int average, Integer trend, double perGame, String favourite, List<Integer> recent, Themes.Top theme) {}

    /** What the review shows about all games: null before the first. */
    Summary summary() {
        if (games == 0) return null;
        Integer trend = null;
        if (recent.size() >= 8) {
            List<Integer> now = recent.subList(0, 5), before = recent.subList(5, Math.min(10, recent.size()));
            trend = (int) Math.round(mean(now) - mean(before));
        }
        String favourite = null;
        int most = 0;
        for (Map.Entry<String, Integer> entry : openings.entrySet()) {
            if (entry.getValue() > most || entry.getValue() == most && favourite != null && entry.getKey().compareTo(favourite) < 0) {
                favourite = entry.getKey();
                most = entry.getValue();
            }
        }
        int slips = counts.get(Coach.Kind.MISTAKE) + counts.get(Coach.Kind.BLUNDER);
        List<Integer> shown = new ArrayList<>(recent.subList(0, Math.min(10, recent.size())));
        java.util.Collections.reverse(shown);
        return new Summary(games, (int) Math.round(accuracySum / games), trend, Math.round(slips * 10.0 / games) / 10.0, favourite, shown, Themes.top(themes));
    }

    private static double mean(List<Integer> values) {
        double sum = 0;
        for (int value : values) sum += value;
        return sum / values.size();
    }

    // ---- Storage: "key=value" lines -------------------------------------------------------------

    String encode() {
        StringBuilder text = new StringBuilder();
        text.append("games=").append(games).append('\n').append("moves=").append(moves).append('\n').append("accuracySum=").append(accuracySum).append('\n');
        for (Coach.Kind kind : Coach.Kind.values()) text.append("count.").append(kind.name()).append('=').append(counts.get(kind)).append('\n');
        for (Map.Entry<String, Integer> entry : openings.entrySet()) text.append("opening.").append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        for (Map.Entry<String, Integer> entry : themes.entrySet()) text.append("theme.").append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        StringBuilder last = new StringBuilder();
        for (int value : recent) last.append(last.length() == 0 ? "" : ",").append(value);
        return text.append("recent=").append(last).append('\n').toString();
    }

    static Stats decode(String text) {
        Stats stats = new Stats();
        if (text == null) return stats;
        try {
            for (String line : text.split("\n")) {
                int equals = line.lastIndexOf('=');
                if (equals < 0) continue;
                String key = line.substring(0, equals), value = line.substring(equals + 1);
                if (key.equals("games")) stats.games = Integer.parseInt(value);
                else if (key.equals("moves")) stats.moves = Integer.parseInt(value);
                else if (key.equals("accuracySum")) stats.accuracySum = Double.parseDouble(value);
                else if (key.startsWith("count.")) stats.counts.put(Coach.Kind.valueOf(key.substring(6)), Integer.parseInt(value));
                else if (key.startsWith("opening.")) stats.openings.put(key.substring(8), Integer.parseInt(value));
                else if (key.startsWith("theme.")) stats.themes.put(key.substring(6), Integer.parseInt(value));
                else if (key.equals("recent") && !value.isEmpty()) for (String one : value.split(",")) stats.recent.add(Integer.parseInt(one));
            }
        } catch (RuntimeException damaged) {
            return new Stats(); // damaged: start the stats over rather than show nonsense
        }
        return stats;
    }
}
