package io.github.swarnimbandekar.knightlingo;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Elo goal, as extension/src/elogoal.js: plays Oscar game after game with Auto, losing on purpose
 * or winning, until the chess rating reaches the target. The app has no internet permission, so the
 * rating is read from the screen (the accessibility tree of Duolingo's chess home) rather than from
 * Duolingo's API. Pure logic; TipService runs it and ChessTouchService reads and taps the screen.
 */
final class EloGoal {
    static final int MIN = 100, MAX = 3000;

    final int target;
    /** "down" to lose towards a lower target, "up" to win towards a higher one. */
    final String direction;
    int games;
    final int startElo;

    EloGoal(int target, String direction, int games, int startElo) {
        this.target = target;
        this.direction = direction;
        this.games = games;
        this.startElo = startElo;
    }

    boolean losing() { return "down".equals(direction); }

    /** "down", "up", or null when the rating is already the target. */
    static String direction(int elo, int target) {
        return elo == target ? null : target < elo ? "down" : "up";
    }

    boolean reached(int elo) { return losing() ? elo <= target : elo >= target; }

    /** The status line while the goal runs. */
    String label(Integer elo) {
        return "Elo goal · " + (elo == null ? "…" : elo) + " → " + target + " · " + (losing() ? "losing" : "winning") + " · game " + (games + 1);
    }

    static int clamp(int target) { return Math.max(MIN, Math.min(MAX, target)); }

    // ---- Stored as "target,direction,games,startElo" ----------------------------------------------

    String encode() { return target + "," + direction + "," + games + "," + startElo; }

    static EloGoal decode(String text) {
        if (text == null || text.isEmpty()) return null;
        String[] f = text.split(",");
        if (f.length != 4 || !(f[1].equals("up") || f[1].equals("down"))) return null;
        try {
            return new EloGoal(Integer.parseInt(f[0]), f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]));
        } catch (NumberFormatException damaged) {
            return null;
        }
    }

    // ---- Reading Duolingo's screen ----------------------------------------------------------------

    /** One visible piece of text on the screen, and whether tapping it (or a parent) does something. */
    record Text(String text, boolean clickable) {}

    private static final Pattern NEAR_ELO = Pattern.compile("(?:elo|rating)\\D{0,12}(\\d{2,4})|(\\d{2,4})\\s*(?:elo|rating)", Pattern.CASE_INSENSITIVE);

    /**
     * The rating shown on screen: a number next to "Elo" or "rating" in one text, or a lone number
     * in the text right after one that says "Elo". Null when none is seen.
     */
    static Integer eloFrom(List<Text> texts) {
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i).text();
            Matcher near = NEAR_ELO.matcher(text);
            if (near.find()) {
                int elo = Integer.parseInt(near.group(1) != null ? near.group(1) : near.group(2));
                if (elo >= 50 && elo <= 3500) return elo;
            }
            if (text.trim().toLowerCase(Locale.ROOT).matches("elo|rating|your elo|your rating") && i + 1 < texts.size()
                    && texts.get(i + 1).text().trim().matches("\\d{2,4}")) {
                return Integer.parseInt(texts.get(i + 1).text().trim());
            }
        }
        return null;
    }

    /** What the goal wants done next on the screen Duolingo shows. */
    enum Step { CONTINUE, PLAY, CHECK_ELO, WAIT }

    static boolean isContinue(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        return t.equals("continue") || t.equals("next") || t.equals("done") || t.equals("claim") || t.equals("no thanks");
    }

    static boolean isPlay(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        return t.equals("play") || t.startsWith("play ") || t.equals("start");
    }

    static boolean isOscar(String text) { return text.toLowerCase(Locale.ROOT).contains("oscar"); }

    static Step next(boolean inMatch, List<Text> texts) {
        if (inMatch) return Step.PLAY;
        boolean play = false;
        for (Text text : texts) {
            if (!text.clickable()) continue;
            if (isContinue(text.text())) return Step.CONTINUE;
            if (isPlay(text.text())) play = true;
        }
        return play ? Step.CHECK_ELO : Step.WAIT;
    }
}
