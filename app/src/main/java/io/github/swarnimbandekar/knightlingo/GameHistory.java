package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Past games, as extension/src/games.js and in the same JSON shape (so a backup moves between the
 * app and the extension): the last games with their moves, the engine's scores and the graded moves,
 * so the review can replay any of them later. Stored as one JSON array in SharedPreferences.
 */
final class GameHistory {
    private GameHistory() {}

    static final int LIMIT = 20;

    /** A game for the history, or null when it has no moves. */
    static JSONObject archive(LearnSession.Finished game, String opening, long when) {
        GameRecord record = game.game();
        if (record == null || record.start == null || record.moves.isEmpty()) return null;
        try {
            JSONObject entry = new JSONObject();
            entry.put("when", when);
            entry.put("start", record.start);
            JSONArray moves = new JSONArray(), scores = new JSONArray(), graded = new JSONArray();
            for (Coach.Step step : record.moves) moves.put(step.uci());
            for (String fen : record.positions()) scores.put(score(record.whiteScore(fen)));
            boolean whiteBottom = true;
            for (Coach.Entry move : game.graded()) { graded.put(entry(move)); whiteBottom = move.whiteBottom(); }
            entry.put("moves", moves).put("scores", scores).put("graded", graded);
            entry.put("opening", opening == null ? JSONObject.NULL : opening);
            entry.put("result", record.result());
            entry.put("autoPlayed", game.autoPlayed());
            entry.put("whiteBottom", whiteBottom);
            return entry;
        } catch (JSONException error) {
            return null;
        }
    }

    /** The history with a game in front, at most {@code limit}; the same game twice is kept once. */
    static List<JSONObject> add(List<JSONObject> list, JSONObject game, int limit) {
        List<JSONObject> result = new ArrayList<>();
        result.add(game);
        String key = game.optString("start") + "|" + game.optJSONArray("moves");
        for (JSONObject other : list) {
            if (result.size() >= limit) break;
            if (!(other.optString("start") + "|" + other.optJSONArray("moves")).equals(key)) result.add(other);
        }
        return result;
    }

    /** A stored game back as the review shows it, or null when its moves no longer play. */
    static LearnSession.Finished restore(JSONObject entry) {
        try {
            GameRecord record = new GameRecord();
            record.start = entry.getString("start");
            String fen = record.start;
            JSONArray moves = entry.getJSONArray("moves");
            for (int i = 0; i < moves.length(); i++) {
                String uci = moves.getString(i);
                String after = Coach.after(fen, uci);
                if (after == null) return null;
                record.moves.add(new Coach.Step(fen.split(" ")[1].charAt(0), Coach.sanOf(fen, uci), uci, fen, after));
                fen = after;
            }
            JSONArray scores = entry.optJSONArray("scores");
            List<String> positions = record.positions();
            for (int i = 0; scores != null && i < scores.length() && i < positions.size(); i++) record.setWhiteScore(positions.get(i), score(scores.optJSONObject(i)));
            Coach.Review mine = new Coach.Review(), opponent = new Coach.Review();
            List<Coach.Entry> graded = new ArrayList<>();
            JSONArray stored = entry.optJSONArray("graded");
            for (int i = 0; stored != null && i < stored.length(); i++) {
                Coach.Entry move = entry(stored.getJSONObject(i));
                graded.add(move);
                (move.opponent() ? opponent : mine).add(move);
            }
            return new LearnSession.Finished(mine.summary(), opponent.summary(), record, graded, entry.optInt("autoPlayed"));
        } catch (JSONException | RuntimeException damaged) {
            return null;
        }
    }

    /** One line of the review's list of past games. */
    static String line(JSONObject entry) {
        java.text.DateFormat format = new java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault());
        String day = format.format(new java.util.Date(entry.optLong("when")));
        JSONArray graded = entry.optJSONArray("graded");
        double sum = 0;
        int mine = 0;
        for (int i = 0; graded != null && i < graded.length(); i++) {
            JSONObject move = graded.optJSONObject(i);
            if (move != null && !move.optBoolean("opponent")) { sum += move.optDouble("accuracy"); mine++; }
        }
        boolean white = entry.optBoolean("whiteBottom", true);
        String result = entry.optString("result", "*");
        String outcome = result.equals("1-0") ? (white ? "won" : "lost") : result.equals("0-1") ? (white ? "lost" : "won")
                : result.equals("1/2-1/2") ? "draw" : "unfinished";
        JSONArray moves = entry.optJSONArray("moves");
        int count = moves == null ? 0 : (moves.length() + 1) / 2;
        String opening = entry.isNull("opening") ? "" : " · " + entry.optString("opening");
        return day + " · " + outcome + " · " + (mine > 0 ? Math.round(sum / mine) + "%" : "not graded") + " · " + count + " moves" + opening;
    }

    static String encode(List<JSONObject> list) {
        JSONArray array = new JSONArray();
        for (JSONObject game : list) array.put(game);
        return array.toString();
    }

    static List<JSONObject> decode(String text) {
        List<JSONObject> list = new ArrayList<>();
        if (text == null || text.isEmpty()) return list;
        try {
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                JSONObject game = array.optJSONObject(i);
                if (game != null && game.has("start") && game.has("moves")) list.add(game);
            }
        } catch (JSONException damaged) { /* start the list over */ }
        return list;
    }

    // ---- JSON shapes shared with the extension ----------------------------------------------------

    static Object score(StockfishEngine.Score score) {
        if (score == null) return JSONObject.NULL;
        try {
            return score.isMate() ? new JSONObject().put("mate", score.mate()) : new JSONObject().put("cp", score.cp());
        } catch (JSONException error) {
            return JSONObject.NULL;
        }
    }

    static StockfishEngine.Score score(JSONObject json) {
        if (json == null) return null;
        if (json.has("mate")) return StockfishEngine.Score.mateIn(json.optInt("mate"));
        if (json.has("cp")) return StockfishEngine.Score.centipawns(json.optInt("cp"));
        return null;
    }

    private static JSONObject entry(Coach.Entry m) throws JSONException {
        return new JSONObject().put("moveLabel", m.moveLabel()).put("san", m.san()).put("uci", m.uci()).put("fen", m.fen())
                .put("opponent", m.opponent()).put("whiteBottom", m.whiteBottom())
                .put("kind", m.kind().name().toLowerCase(java.util.Locale.ROOT)).put("drop", m.drop()).put("accuracy", m.accuracy())
                .put("before", score(m.before())).put("after", score(m.after()))
                .put("bestUci", m.bestUci() == null ? JSONObject.NULL : m.bestUci()).put("bestSan", m.bestSan() == null ? JSONObject.NULL : m.bestSan());
    }

    private static Coach.Entry entry(JSONObject m) {
        Coach.Kind kind = Coach.Kind.valueOf(m.optString("kind", "good").toUpperCase(java.util.Locale.ROOT));
        return new Coach.Entry(m.optString("moveLabel"), m.optString("san"), m.optString("uci"), m.optString("fen"),
                m.optBoolean("opponent"), m.optBoolean("whiteBottom", true), kind, m.optDouble("drop", 0), m.optDouble("accuracy", 0),
                score(m.optJSONObject("before")), score(m.optJSONObject("after")),
                m.isNull("bestUci") ? null : m.optString("bestUci", null), m.isNull("bestSan") ? null : m.optString("bestSan", null), "");
    }
}
