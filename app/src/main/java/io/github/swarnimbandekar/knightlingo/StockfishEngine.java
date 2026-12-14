package io.github.swarnimbandekar.knightlingo;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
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
    /** {@code score} is null when the engine reported none. */
    record Result(String move, String variation, int depth, Score score) {
        Result(String move, String variation, int depth) { this(move, variation, depth, null); }
    }
    /** What one {@code info} line adds to a search in progress. */
    record Info(int depth, String variation, Score score) {}
    private static final Pattern SCORE = Pattern.compile(" score (cp|mate) (-?\\d+)");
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

    Result analyze(String fen) throws IOException, InterruptedException {
        lines.clear();
        command("position fen " + fen);
        command("go movetime 1000");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        String variation = "";
        int depth = 0;
        Score score = null;
        while (!closed && System.nanoTime() < deadline) {
            String line = lines.poll(200, TimeUnit.MILLISECONDS);
            if (line == null) continue;
            if (line.startsWith("bestmove ")) return new Result(line.split(" ")[1], variation, depth, score);
            Info info = parseInfo(line);
            if (info != null) {
                depth = info.depth();
                variation = info.variation();
                if (info.score() != null) score = info.score();
            }
        }
        throw new IOException("Stockfish search timed out");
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
        return new Info(depth, line.substring(line.indexOf(" pv ") + 4), score);
    }

    private void command(String line) throws IOException {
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
