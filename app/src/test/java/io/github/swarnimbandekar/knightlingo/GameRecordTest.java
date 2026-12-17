package io.github.swarnimbandekar.knightlingo;

import static org.junit.Assert.*;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.List;
import org.junit.Test;

/** The review's game record; same game and texts as extension/test/gamerecord.test.js. */
public class GameRecordTest {
    private static Board play(GameRecord record, Board board, String sans) {
        String previous = board.getFen();
        MoveList list = new MoveList(previous);
        list.loadFromSan(sans);
        for (var move : list) {
            board.doMove(move);
            record.observe(previous, board.getFen(), Coach.findMoves(previous, board.getFen()));
            previous = board.getFen();
        }
        return board;
    }

    @Test public void recordsMovesAndWritesPgnAndLichessLink() {
        GameRecord record = new GameRecord();
        Board board = new Board();
        record.observe(null, board.getFen(), null);
        play(record, board, "e4 e5 Nf3 Nc6");
        assertEquals("1. e4 e5 2. Nf3 Nc6", record.movetext());
        assertEquals("[Event \"Duolingo chess\"]\n[Site \"https://www.duolingo.com\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 *\n", record.pgn("*"));
        assertEquals("https://lichess.org/analysis/pgn/1._e4_e5_2._Nf3_Nc6", record.lichessUrl());
        assertEquals(5, record.positions().size());
    }

    @Test public void startsOverAfterAMissedMove() {
        GameRecord record = new GameRecord();
        Board board = new Board();
        record.observe(null, board.getFen(), null);
        play(record, board, "e4 e5");
        String gap = board.getFen();
        Board ahead = new Board();
        ahead.loadFromFen(gap);
        MoveList skip = new MoveList(gap);
        skip.loadFromSan("Nf3 Nc6 Bc4");
        for (var move : skip) ahead.doMove(move);
        record.observe(gap, ahead.getFen(), null);
        String restart = ahead.getFen();
        play(record, ahead, "Bc5");
        assertEquals(restart, record.start);
        assertEquals("3... Bc5", record.movetext());
        assertTrue(record.pgn("1-0").contains("[FEN \"" + restart + "\"]"));
        assertTrue(record.lichessUrl().startsWith("https://lichess.org/analysis/standard/"));
    }

    @Test public void scoresAreFromWhitesSide() {
        GameRecord record = new GameRecord();
        Board board = new Board();
        record.observe(null, board.getFen(), null);
        play(record, board, "e4 e5");
        List<String> positions = record.positions();
        record.setScore(positions.get(0), StockfishEngine.Score.centipawns(30));
        record.setScore(positions.get(1), StockfishEngine.Score.centipawns(-40));
        record.setScore(positions.get(2), StockfishEngine.Score.mateIn(2));
        List<Double> evals = record.evals();
        assertTrue(evals.get(0) > 0 && evals.get(1) > 0);
        assertEquals(1.0, evals.get(2), 0);
    }

    @Test public void givesTheEngineTheMovesToARepeatedPosition() {
        GameRecord record = new GameRecord();
        Board board = new Board();
        String start = board.getFen();
        record.observe(null, start, null);
        play(record, board, "e4 e5 Nf3 Nf6 Ng1 Ng8 Nf3 Nf6 Ng1 Ng8");
        assertEquals(3, record.occurrences(board.getFen()));
        GameRecord.Line line = record.line(board.getFen());
        assertEquals(start, line.start());
        assertEquals(List.of("e2e4", "e7e5", "g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1", "f6g8"), line.moves());
        assertNull(new GameRecord().line(board.getFen()));
    }
}
