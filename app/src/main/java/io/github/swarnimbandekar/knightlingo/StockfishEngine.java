package io.github.swarnimbandekar.knightlingo;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class StockfishEngine implements Closeable {
    /**
     * The engine's evaluation from the side to move: centipawns, or mate in N moves when {@code mate}
     * is set (a negative N: the side to move is being mated). Same shape as the extension's score.
     */
    record Score(int cp, Integer mate) {
        static Score centipawns(int cp) { return new Score(cp, null); }
        static Score mateIn(int moves) { return new Score(0, moves); }
        boolean isMate() { return mate != null; }
    }
    /** One of a MultiPV search's best lines: its first move, the whole line and its score. */
    record Line(String move, String variation, Score score, int depth) {}
    /**
     * {@code score} is null when the engine reported none. {@code lines} holds the best few lines
     * of a MultiPV search, best first, and is null for an ordinary one.
     */
    record Result(String move, String variation, int depth, Score score, List<Line> lines) {
        Result(String move, String variation, int depth, Score score) { this(move, variation, depth, score, null); }
        Result(String move, String variation, int depth) { this(move, variation, depth, null, null); }
    }
    /** What one {@code info} line adds to a search in progress; {@code rank} is its MultiPV number. */
    record Info(int depth, String variation, Score score, int rank) {
        Info(int depth, String variation, Score score) { this(depth, variation, score, 1); }
    }
    private static final Pattern SCORE = Pattern.compile(" score (cp|mate) (-?\\d+)");
    private static final Pattern RANK = Pattern.compile(" multipv (\\d+)");
    private final LinkedBlockingQueue<String> lines = new LinkedBlockingQueue<>(1024);
    private final Process process;
    private final OutputStreamWriter input;
    private volatile boolean closed;

    StockfishEngine(File executable) throws IOException, InterruptedException {
        process = new ProcessBuilder(executable.getAbsolutePath()).redirectErrorStream(true).start();
        input = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
        Thread reader = new Thread(() -> {
            try (BufferedReader output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!closed && (line = output.readLine()) != null) {
                    if (!lines.offer(line)) { lines.poll(); lines.offer(line); }
                }
            } catch (IOException ignored) { }
        }, "Stockfish-Output");
        reader.setDaemon(true);
        reader.start();
        try {
            command("uci");
            await("uciok", 12000);
            command("setoption name Threads value 2");
            command("setoption name Hash value 32");
            command("setoption name Skill Level value 20");
            command("setoption name UCI_LimitStrength value false");
            command("isready");
            await("readyok", 12000);
        } catch (IOException | InterruptedException error) {
            close();
            throw error;
        }
    }

    Result analyze(String fen) throws IOException, InterruptedException { return analyze(fen, 1, 1000); }
    Result analyze(String fen, int multipv) throws IOException, InterruptedException { return analyze(fen, multipv, 1000); }

    /**
     * Searches one position. {@code multipv} > 1 also returns the best few lines (the opponent's
     * options, as extension/src/engine.js); they share the time, so such a search runs a little longer.
     */
    Result analyze(String fen, int multipv, int movetime) throws IOException, InterruptedException {
        return analyze(fen, multipv, movetime, null, null);
    }

    /**
     * As above; {@code start} and {@code moves} (UCI), when given, are the moves that led to
     * {@code fen}, so the engine knows which positions repeat (a draw).
     */
    Result analyze(String fen, int multipv, int movetime, String start, List<String> moves) throws IOException, InterruptedException {
        lines.clear();
        int ms = multipv > 1 ? movetime * 3 / 2 : movetime;
        command("setoption name MultiPV value " + multipv);
        command(start != null && moves != null && !moves.isEmpty()
                ? "position fen " + start + " moves " + String.join(" ", moves) : "position fen " + fen);
        command("go movetime " + ms);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms + 8000L);
        List<Info> infos = new ArrayList<>();
        while (!closed && System.nanoTime() < deadline) {
            String line = lines.poll(200, TimeUnit.MILLISECONDS);
            if (line == null) continue;
            if (line.startsWith("bestmove ")) {
                List<Line> best = collectLines(infos);
                Line top = best.isEmpty() ? new Line("", "", null, 0) : best.get(0);
                return new Result(line.split(" ")[1], top.variation(), top.depth(), top.score(), multipv > 1 ? best : null);
            }
            Info info = parseInfo(line);
            if (info != null) infos.add(info);
        }
        throw new IOException("Stockfish search timed out");
    }

    /**
     * The lines of a search, best first: each rank's last exact line, keeping only ranks searched
     * to (nearly) the full depth, so a shallow line never sits beside deep ones.
     */
    static List<Line> collectLines(List<Info> infos) {
        java.util.TreeMap<Integer, Info> byRank = new java.util.TreeMap<>();
        for (Info info : infos) if (info != null) byRank.put(info.rank(), info);
        int deepest = 0;
        for (Info info : byRank.values()) deepest = Math.max(deepest, info.depth());
        List<Line> found = new ArrayList<>();
        for (Info info : byRank.values()) {
            if (info.depth() < deepest - 1 || info.variation().isEmpty()) continue;
            found.add(new Line(info.variation().split(" ")[0], info.variation(), info.score(), info.depth()));
        }
        return found;
    }

    /**
     * Reads a principal-variation {@code info} line. Bound lines are partial results of an aborted
     * window; the next exact line replaces them, so they are skipped. Returns null for other lines.
     */
    static Info parseInfo(String line) {
        if (!line.startsWith("info depth ") || !line.contains(" pv ")) return null;
        if (line.contains(" upperbound ") || line.contains(" lowerbound ")) return null;
        int depth;
        try { depth = Integer.parseInt(line.split(" ")[2]); } catch (NumberFormatException error) { return null; }
        Matcher found = SCORE.matcher(line);
        Score score = null;
        if (found.find()) {
            int value = Integer.parseInt(found.group(2));
            score = found.group(1).equals("cp") ? Score.centipawns(value) : Score.mateIn(value);
        }
        Matcher rank = RANK.matcher(line);
        return new Info(depth, line.substring(line.indexOf(" pv ") + 4).trim(), score, rank.find() ? Integer.parseInt(rank.group(1)) : 1);
    }

    /**
     * Ends the search in progress early (from any thread): Stockfish answers with its best move so
     * far, so the waiting {@link #analyze} returns at once with a shallower result.
     */
    void stop() {
        try { command("stop"); } catch (IOException ignored) { }
    }

    private synchronized void command(String line) throws IOException {
        if (closed) throw new IOException("Engine closed");
        input.write(line + "\n");
        input.flush();
    }

    private void await(String token, int timeoutMs) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (!closed && System.nanoTime() < deadline) {
            String line = lines.poll(200, TimeUnit.MILLISECONDS);
            if (token.equals(line)) return;
            if (!process.isAlive() && lines.isEmpty()) throw new IOException("Stockfish exited before " + token);
        }
        throw new IOException("Stockfish initialization timed out: " + token);
    }

    @Override public void close() {
        closed = true;
        process.destroy();
        if (process.isAlive()) process.destroyForcibly();
        try { input.close(); } catch (IOException ignored) { }
    }
}
