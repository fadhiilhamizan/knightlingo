package io.github.swarnimbandekar.knightlingo;

/**
 * The dock's status line and its coloured dot, from what TipService knows at the moment. Pure: no
 * views, so the wording and colours can be checked without a phone.
 */
final class DockStatus {
    private DockStatus() {}

    /** Everything the status line depends on. */
    record State(
            boolean ready, boolean waiting, boolean learning, String pendingSan,
            boolean tipOn, boolean learnOn, boolean myTurn, boolean reliable, boolean terminal,
            boolean autoOn, boolean autoLose, boolean autoWaitingForNextGame, boolean autoPromotionPending,
            boolean autoWaitingForBoard, boolean autoWaitingForMove, String autoNote,
            String inputWait, String lastError, String coachStatus, String coachDetail, String boardHint,
            boolean wholeScreen, boolean hasReview, boolean cardEnlarged) {}

    /** The line shown, the note under it, and the dot's colour. */
    record Shown(String label, String detail, int dot) {}

    static Shown of(State s) {
        boolean inputWaiting = !s.inputWait().isEmpty();
        String label = s.autoWaitingForNextGame() ? "Game over"
                : s.autoPromotionPending() ? "Choose a promotion"
                : s.waiting() ? (s.autoWaitingForMove() ? "Checking the move…" : inputWaiting ? "Waiting" : "Re-reading the board…")
                : s.pendingSan() != null ? "Grading " + s.pendingSan() + "…"
                : s.learning() ? (s.myTurn() ? (s.tipOn() ? "Your turn · finding a hint…" : "Your turn · guess!") : "Opponent’s turn")
                : s.ready() ? "Your turn"
                : s.autoOn() && s.reliable() && !s.terminal() ? (s.autoLose() ? (s.myTurn() ? "Auto · losing on purpose" : "Auto (Lose) · opponent’s turn")
                        : s.myTurn() ? "Auto is thinking…" : "Auto · opponent’s turn")
                : s.tipOn() && s.reliable() && s.myTurn() && !s.terminal() && s.lastError() == null ? "Thinking…"
                : s.coachStatus();
        String detail = s.wholeScreen() ? "Disconnect, then reconnect with ‘Single app → Duolingo’."
                : inputWaiting ? s.inputWait() : s.autoPromotionPending() ? "Pick the promotion piece on the board."
                : s.autoWaitingForNextGame() ? "Open a new game to continue."
                : s.autoWaitingForBoard() ? s.boardHint().trim()
                : s.autoWaitingForMove() || s.ready() || s.learning() || s.autoOn() ? ""
                : s.lastError() != null ? s.lastError() : !s.autoNote().isEmpty() ? s.autoNote()
                : !s.reliable() ? (s.coachDetail().isEmpty() ? "Keep the whole board visible on screen." : s.coachDetail().replace('\n', ' ')) + s.boardHint()
                : s.terminal() ? (s.hasReview() ? "Tap 📊 Review to see how you did." : "")
                : !s.tipOn() && s.myTurn() ? "Tap ♞ Hint for the best move, or 🎓 Learn to practise guessing it." : "";
        if (s.cardEnlarged()) { label = "Paused · card enlarged"; detail = "Tap ⤡ Smaller to read the board again."; }
        int dot = s.wholeScreen() || s.lastError() != null ? Ui.RED : s.ready() ? Ui.GREEN
                : s.waiting() || (s.tipOn() || s.learnOn()) && !s.reliable() || s.tipOn() && s.myTurn() && !s.terminal() ? Ui.YELLOW
                : s.autoOn() || s.autoWaitingForNextGame() ? Ui.BLUE : s.pendingSan() != null || s.learning() && s.myTurn() ? Ui.PURPLE
                : s.terminal() && s.reliable() ? Ui.GREEN : s.tipOn() ? Ui.GREEN : Ui.SUBTLE;
        return new Shown(label, detail, dot);
    }
}
