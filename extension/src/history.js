// What the dock showed before: each new piece of information replaces the card, so the earlier
// ones are kept here and the player can step back through them (‹ ›). A card is known by the keys
// of its blocks (the tip for a position, a graded move, the opponent's options…): a card that
// only adds blocks to the newest entry updates it, one that adds nothing new is not stored, and
// anything else is a new entry. Pure logic; app/.../InfoHistory.java is the same.

/** How many earlier cards are kept. */
export const HISTORY_LIMIT = 10;

const within = (keys, outer) => keys.every((key) => outer.includes(key));

export class InfoHistory {
  constructor(limit = HISTORY_LIMIT) {
    this.limit = limit;
    this.entries = []; // {keys, card, label}
    this.viewing = null; // the entry shown instead of the live card, or null
    this.liveKeys = [];
  }

  /** A new limit (Settings → History); the oldest entries go when it shrinks. */
  setLimit(limit) {
    this.limit = limit;
    while (this.entries.length > this.limit) {
      const dropped = this.entries.shift();
      if (dropped === this.viewing) this.viewing = null;
    }
  }

  clear() { this.entries = []; this.viewing = null; this.liveKeys = []; }

  /** The live card, with the keys of its blocks (none: a passing status note, not kept). */
  record(keys, card, label) {
    this.liveKeys = keys;
    if (!keys.length) return;
    const last = this.entries[this.entries.length - 1];
    if (last && within(last.keys, keys)) { Object.assign(last, { keys, card, label }); return; }
    if (last && within(keys, last.keys)) return; // part of what the newest entry already shows
    this.entries.push({ keys, card, label });
    while (this.entries.length > this.limit) {
      const dropped = this.entries.shift();
      if (dropped === this.viewing) this.viewing = null;
    }
  }

  /** True while the live card is (part of) the newest entry, so ‹ starts one further back. */
  liveIsNewest() {
    const last = this.entries[this.entries.length - 1];
    return !!last && this.liveKeys.length > 0 && within(this.liveKeys, last.keys);
  }

  index() { return this.viewing ? this.entries.indexOf(this.viewing) : -1; }

  canBack() {
    if (this.viewing) return this.index() > 0;
    return this.entries.length > (this.liveIsNewest() ? 1 : 0);
  }

  back() {
    if (!this.canBack()) return;
    const at = this.viewing ? this.index() - 1 : this.entries.length - (this.liveIsNewest() ? 2 : 1);
    this.viewing = this.entries[at];
  }

  /** One step later; past the newest entry (or onto the one the live card shows) is live again. */
  forward() {
    if (!this.viewing) return;
    const at = this.index() + 1;
    const last = this.entries.length - 1;
    this.viewing = at > last || (at === last && this.liveIsNewest()) ? null : this.entries[at];
  }

  live() { this.viewing = null; }

  /**
   * The navigation shown above the card: null when there is nothing earlier, else
   * {back, forward, text}, with the entry being read when the player stepped back.
   */
  nav() {
    if (!this.viewing && !this.canBack()) return null;
    if (!this.viewing) return { back: true, forward: false, text: 'Latest' };
    const at = this.index();
    return { back: at > 0, forward: true, text: `Earlier · ${this.viewing.label} · ${at + 1}/${this.entries.length}` };
  }
}
