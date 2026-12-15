package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * The Java side against the extension's output on the same inputs: the fixtures in
 * resources/parity are written by extension/scripts/parity.mjs and checked there too.
 */
public class ParityTest {
    private static List<String[]> rows(String name) throws Exception {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(ParityTest.class.getResourceAsStream("/parity/" + name), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("#") || line.isEmpty()) continue;
                String[] fields = line.split("\t", -1);
                for (int i = 0; i < fields.length; i++) fields[i] = unescape(fields[i]);
                rows.add(fields);
            }
        }
        return rows;
    }

    private static String unescape(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\' || i + 1 == text.length()) { out.append(c); continue; }
            char next = text.charAt(++i);
            out.append(next == 'n' ? '\n' : next == 't' ? '\t' : next);
        }
        return out.toString();
    }

    private static List<StockfishEngine.Line> lines(String text) {
        List<StockfishEngine.Line> lines = new ArrayList<>();
        if (text.isEmpty()) return lines;
        for (String one : text.split(" / ")) {
            String[] parts = one.split(",");
            String[] score = parts[2].split(":");
            int value = Integer.parseInt(score[1]);
            lines.add(new StockfishEngine.Line(parts[0], parts[1],
                    score[0].equals("mate") ? StockfishEngine.Score.mateIn(value) : StockfishEngine.Score.centipawns(value), 18));
        }
        return lines;
    }

    @Test public void opponentOptionsMatchTheExtension() throws Exception {
        List<String[]> cases = rows("options.tsv");
        assertFalse(cases.isEmpty());
        for (String[] row : cases) {
            List<OpponentOptions.Option> options = OpponentOptions.of(row[0], lines(row[1]));
            CoachCards.Card card = options.isEmpty() ? null : OpponentOptions.card(options);
            assertEquals(row[0], row[2], card == null ? "" : card.title());
            assertEquals(row[0], row[3], card == null ? "" : card.note());
            String shown = card == null ? "" : String.join(" | ", card.rows().stream().map(r -> r[0] + ": " + r[1]).toList());
            assertEquals(row[0], row[4], shown);
        }
    }

    @Test public void historyMatchesTheExtension() throws Exception {
        for (String[] row : rows("history.tsv")) {
            InfoHistory history = new InfoHistory();
            List<String> out = new ArrayList<>();
            for (String op : row[0].split(";")) {
                String[] parts = op.split(" ");
                switch (parts[0]) {
                    case "record" -> {
                        List<String> keys = new ArrayList<>();
                        for (String key : parts[1].split(",")) keys.add(key.replace(':', ' '));
                        history.record(keys, List.of(), "move " + parts[2]);
                    }
                    case "limit" -> history.setLimit(Integer.parseInt(parts[1]));
                    case "back" -> history.back();
                    case "forward" -> history.forward();
                    case "live" -> history.live();
                    case "clear" -> history.clear();
                    default -> fail("unknown op " + op);
                }
                InfoHistory.Nav nav = history.nav();
                out.add(nav == null ? "none" : (nav.back() ? "B" : "-") + (nav.forward() ? "F" : "-") + " " + nav.text());
            }
            assertEquals(row[0], row[1], String.join(";", out));
        }
    }

    @Test public void scoresAreRoundedLikeTheExtension() {
        // Expected values from JavaScript: (cp / 100).toFixed(1) with "+" for positive scores.
        int[] cps = {-35, 35, -4, 0, 5, -5, 15, 25, -25, 145, -1050};
        String[] js = {"-0.3", "+0.3", "-0.0", "0.0", "+0.1", "-0.1", "+0.1", "+0.3", "-0.3", "+1.4", "-10.5"};
        for (int i = 0; i < cps.length; i++) assertEquals(js[i], Coach.formatScore(StockfishEngine.Score.centipawns(cps[i])));
    }
}
