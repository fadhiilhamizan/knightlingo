package io.github.swarnimbandekar.knightlingo;

import java.util.ArrayList;
import java.util.List;

/**
 * What the dock showed before: each new piece of information replaces the card, so the earlier
 * ones are kept here and the player can step back through them (‹ ›). A card is known by the keys
 * of its blocks (the tip for a position, a graded move, the opponent's options…): a card that only
 * adds blocks to the newest entry updates it, one that adds nothing new is not stored, and anything
 * else is a new entry. Same as extension/src/history.js. Used on the main thread only.
 */
final class InfoHistory {
    static final int LIMIT = 10;

    static final class Entry {
        List<String> keys;
        List<CoachCards.Card> cards;
        String label;
        Entry(List<String> keys, List<CoachCards.Card> cards, String label) { this.keys = keys; this.cards = cards; this.label = label; }
    }

    /** The navigation above the card; {@code past} while an earlier entry is shown. */
    record Nav(boolean back, boolean forward, String text, boolean past) {}

    private int limit;
    final List<Entry> entries = new ArrayList<>();
    private Entry viewing;
    private List<String> liveKeys = List.of();

    InfoHistory() { this(LIMIT); }
    InfoHistory(int limit) { this.limit = limit; }

    /** A new limit (Settings → History); the oldest entries go when it shrinks. */
    void setLimit(int limit) {
        this.limit = limit;
        while (entries.size() > limit) {
            if (entries.remove(0) == viewing) viewing = null;
        }
    }

    void clear() { entries.clear(); viewing = null; liveKeys = List.of(); }

    /** The entry shown instead of the live card, or null. */
    Entry viewing() { return viewing; }

    /** The live card, with the keys of its blocks (none: a passing status note, not kept). */
    void record(List<String> keys, List<CoachCards.Card> cards, String label) {
        liveKeys = keys;
        if (keys.isEmpty()) return;
        Entry last = entries.isEmpty() ? null : entries.get(entries.size() - 1);
        if (last != null && keys.containsAll(last.keys)) { last.keys = keys; last.cards = cards; last.label = label; return; }
        if (last != null && last.keys.containsAll(keys)) return; // part of what the newest entry already shows
        entries.add(new Entry(keys, cards, label));
        while (entries.size() > limit) {
            if (entries.remove(0) == viewing) viewing = null;
        }
    }

    /** True while the live card is (part of) the newest entry, so ‹ starts one further back. */
    private boolean liveIsNewest() {
        return !entries.isEmpty() && !liveKeys.isEmpty() && entries.get(entries.size() - 1).keys.containsAll(liveKeys);
    }

    private int index() { return viewing == null ? -1 : entries.indexOf(viewing); }

    boolean canBack() {
        if (viewing != null) return index() > 0;
        return entries.size() > (liveIsNewest() ? 1 : 0);
    }

    void back() {
        if (!canBack()) return;
        int at = viewing != null ? index() - 1 : entries.size() - (liveIsNewest() ? 2 : 1);
        viewing = entries.get(at);
    }

    /** One step later; past the newest entry (or onto the one the live card shows) is live again. */
    void forward() {
        if (viewing == null) return;
        int at = index() + 1, last = entries.size() - 1;
        viewing = at > last || (at == last && liveIsNewest()) ? null : entries.get(at);
    }

    void live() { viewing = null; }

    /** Null when there is nothing earlier to show. */
    Nav nav() {
        if (viewing == null && !canBack()) return null;
        if (viewing == null) return new Nav(true, false, "Latest", false);
        int at = index();
        return new Nav(at > 0, true, "Earlier · " + viewing.label + " · " + (at + 1) + "/" + entries.size(), true);
    }
}
