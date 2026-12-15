// Why a move is good (or what a move gets wrong), in plain words. Stockfish only says which move
// is best; this reads the position before and after the move and names the chess ideas behind it:
// mates and checks, winning material, forks, pins, skewers, discovered attacks, threats made and
// threats parried, and the strategic ideas (castling, development, centre, open files, the 7th
// rank, passed pawns, outposts, king activity, connected rooks, pawn breaks, piece activity).
// Every text names pieces by square ("the knight on c6"), so it reads right for either side.
// Kept in step with app/src/main/java/.../MoveReasons.java: both are tested on the same positions.
import { Chess } from 'chess.js';

const VALUE = { p: 1, n: 3, b: 3, r: 5, q: 9, k: 100 };
const NAME = { p: 'pawn', n: 'knight', b: 'bishop', r: 'rook', q: 'queen', k: 'king' };
const FILES = 'abcdefgh';
const LINES = {
  b: [[1, 1], [1, -1], [-1, 1], [-1, -1]],
  r: [[1, 0], [-1, 0], [0, 1], [0, -1]],
  q: [[1, 1], [1, -1], [-1, 1], [-1, -1], [1, 0], [-1, 0], [0, 1], [0, -1]],
};
/** At most this many reasons are shown; the most important come first. */
export const MAX_REASONS = 4;

const other = (color) => (color === 'w' ? 'b' : 'w');
const squares = () => { const all = []; for (const f of FILES) for (let r = 1; r <= 8; r++) all.push(f + r); return all; };
const ALL = squares();
const fileOf = (sq) => FILES.indexOf(sq[0]);
const rankOf = (sq) => +sq[1];
const at = (f, r) => (f >= 0 && f < 8 && r >= 1 && r <= 8 ? FILES[f] + r : null);
const the = (piece, sq) => `the ${NAME[piece.type]} on ${sq}`;
const relRank = (sq, color) => (color === 'w' ? rankOf(sq) : 9 - rankOf(sq));
const join = (list) => (list.length <= 1 ? list.join('') : `${list.slice(0, -1).join(', ')} and ${list[list.length - 1]}`);

function load(fen) { try { return new Chess(fen); } catch { return null; } }

function play(fen, uci) {
  const board = load(fen);
  if (!board || !uci) return null;
  try {
    const move = board.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci[4] });
    return { board, move };
  } catch {
    return null;
  }
}

/** The same position with the other side to move: what a side threatens if it could move again. */
function passTurn(board) {
  if (board.inCheck()) return null;
  const parts = board.fen().split(' ');
  parts[1] = other(parts[1]);
  parts[3] = '-';
  return load(parts.join(' '));
}

/**
 * A move in everyday words instead of chess notation: "the rook on a1 takes the pawn on a6",
 * "the king on e1 goes to f2", "the pawn on d7 goes to d8 and becomes a queen", "the king castles".
 * Takes a chess.js move object.
 */
export function describe(move) {
  if (move.flags.includes('k') || move.flags.includes('q')) return `the king castles ${move.flags.includes('k') ? 'kingside' : 'queenside'}`;
  let text = `the ${NAME[move.piece]} on ${move.from} `;
  if (move.flags.includes('e')) text += `takes the pawn on ${move.to[0]}${move.from[1]} (en passant), landing on ${move.to}`;
  else text += move.captured ? `takes the ${NAME[move.captured]} on ${move.to}` : `goes to ${move.to}`;
  if (move.promotion) text += ` and becomes a ${NAME[move.promotion]}`;
  return text;
}

const capital = (text) => text.charAt(0).toUpperCase() + text.slice(1);

/** Moves of the side to move that give mate at once. */
function matesInOne(board) {
  if (!board) return [];
  const mates = [];
  for (const move of board.moves({ verbose: true })) {
    board.move(move);
    if (board.isCheckmate()) mates.push(move);
    board.undo();
  }
  return mates;
}

/**
 * True when the piece on `sq` can be won: attacked by the other side and either undefended or
 * attacked by something worth less. Kings never count.
 */
function loose(board, sq) {
  const piece = board.get(sq);
  if (!piece || piece.type === 'k') return false;
  const attackers = board.attackers(sq, other(piece.color));
  if (!attackers.length) return false;
  if (!board.attackers(sq, piece.color).length) return true;
  return Math.min(...attackers.map((a) => VALUE[board.get(a).type])) < VALUE[piece.type];
}

/** Enemy pieces the piece on `from` attacks. */
function targetsOf(board, from) {
  const piece = board.get(from);
  if (!piece) return [];
  return ALL.filter((sq) => { const p = board.get(sq); return p && p.color !== piece.color && board.attackers(sq, piece.color).includes(from); });
}

function material(board, color) {
  let sum = 0;
  for (const sq of ALL) { const p = board.get(sq); if (p && p.color === color && p.type !== 'k') sum += VALUE[p.type]; }
  return sum;
}

function pieceCount(board) {
  let count = 0;
  for (const sq of ALL) { const p = board.get(sq); if (p && p.type !== 'k' && p.type !== 'p') count++; }
  return count;
}

/** A pawn with no enemy pawn ahead of it on its own or a neighbouring file. */
function passed(board, sq, color) {
  const f = fileOf(sq), r = rankOf(sq), step = color === 'w' ? 1 : -1;
  for (let df = -1; df <= 1; df++) {
    for (let rr = r + step; rr >= 1 && rr <= 8; rr += step) {
      const s = at(f + df, rr);
      const p = s && board.get(s);
      if (p && p.type === 'p' && p.color !== color) return false;
    }
  }
  return true;
}

/** Pieces along each line from `from`, as [first, second] pieces hit (with their squares). */
function rays(board, from, type) {
  const out = [];
  for (const [df, dr] of LINES[type] || []) {
    const hits = [];
    let f = fileOf(from) + df, r = rankOf(from) + dr;
    while (hits.length < 2) {
      const s = at(f, r);
      if (!s) break;
      const p = board.get(s);
      if (p) hits.push({ sq: s, piece: p });
      f += df; r += dr;
    }
    if (hits.length) out.push(hits);
  }
  return out;
}

/** Number of moves `color` would have here, as if it were its turn. */
function mobility(board, color) {
  const view = board.turn() === color ? board : passTurn(board);
  return view ? view.moves().length : 0;
}

/**
 * Reasons for playing `uci` in `fen`, most important first.
 * @param {{score?: {cp?: number, mate?: number}, variation?: string}} engine Stockfish's view
 *   of `fen` when `uci` is its move: the score and the line it expects.
 * @returns {string[]}
 */
export function reasonsFor(fen, uci, engine = {}) {
  const before = load(fen);
  const played = play(fen, uci);
  if (!before || !played) return [];
  const { board: after, move } = played;
  const me = move.color, them = other(me);
  const mover = { type: move.promotion || move.piece, color: me };
  const found = []; // [weight, text]
  const add = (weight, text) => { if (!found.some(([, t]) => t === text)) found.push([weight, text]); };

  // ---- The game ends ----------------------------------------------------------------------
  if (after.isCheckmate()) return ['Checkmate: the opponent’s king has no escape.'];
  if (after.isStalemate()) return ['Stalemate: the opponent has no legal move, so the game is a draw. That is the best result left here.'];
  if (after.isInsufficientMaterial()) add(90, 'Leaves too little material to mate: the game is drawn.');
  const score = engine.score;
  if (score && 'mate' in score && score.mate > 0) {
    add(95, score.mate === 1 ? 'Forced mate next move.' : `Starts a forced mate in ${score.mate}: every reply loses.`);
  }

  // ---- Answering the opponent ------------------------------------------------------------
  if (before.inCheck()) {
    const checkers = before.attackers(before.findPiece({ type: 'k', color: me })[0], them);
    if (move.captured && checkers.includes(move.to)) add(88, `Gets out of check by taking the checking ${NAME[move.captured]}.`);
    else if (move.piece === 'k') add(88, 'Gets the king out of check to a safe square.');
    else add(88, 'Gets out of check by blocking the line of attack.');
  }
  const threatsBefore = matesInOne(passTurn(before));
  if (!before.inCheck() && threatsBefore.length && !matesInOne(after).length) {
    add(92, `Stops a checkmate threat (${describe(threatsBefore[0])}, mate).`);
  }

  // ---- Material ----------------------------------------------------------------------------
  if (move.flags.includes('e')) add(70, 'Takes the pawn en passant, the special capture right after a two-square pawn push.');
  else if (move.captured) {
    const gain = VALUE[move.captured], cost = VALUE[move.piece];
    const victim = `the ${NAME[move.captured]} on ${move.to}`;
    const defended = before.attackers(move.to, them).length > 0;
    if (!defended) add(85, `Wins ${victim} for free: nothing defends it.`);
    else if (gain > cost) add(84, `Wins material: the ${NAME[move.piece]} (${cost}) takes ${victim} (${gain}).`);
    else if (gain === cost) {
      const ahead = material(before, me) - material(before, them);
      const trade = move.piece === move.captured ? `Trades ${NAME[move.captured]}s` : `Trades the ${NAME[move.piece]} for ${victim}`;
      add(ahead >= 2 ? 60 : 45, ahead >= 2 ? `${trade}: trading pieces when you are ahead makes the win easier.`
        : `${trade}, keeping the material even.`);
    } else add(50, `Gives the ${NAME[move.piece]} for ${victim}: Stockfish sees that it pays off later.`);
    // Removing the defender: their pieces the victim guarded, now loose.
    const exposed = ALL.filter((sq) => { const p = before.get(sq); return p && p.color === them && sq !== move.to && !loose(before, sq) && loose(after, sq); });
    if (exposed.length) add(75, `It also removes a defender: ${the(after.get(exposed[0]), exposed[0])} is left unprotected.`);
  }
  if (move.promotion) add(87, `Promotes the pawn to a ${NAME[move.promotion]}.`);

  // ---- Checks and tactics ------------------------------------------------------------------
  const theirKing = after.findPiece({ type: 'k', color: them })[0];
  if (after.inCheck()) {
    const checkers = after.attackers(theirKing, me);
    if (checkers.length > 1) add(83, 'Double check: two pieces give check at once, so only a king move helps.');
    else if (!checkers.includes(move.to)) add(80, `Discovered check: moving away opens the line for ${the(after.get(checkers[0]), checkers[0])}.`);
    else add(55, 'Gives check, so the opponent must answer it before anything else.');
  }

  const targets = targetsOf(after, move.to);
  const moverSafe = !loose(after, move.to);
  const worth = (sq) => { const p = after.get(sq); return p.type === 'k' || loose(after, sq) || VALUE[p.type] > VALUE[mover.type]; };
  const forked = targets.filter(worth);
  if (forked.length >= 2 && (moverSafe || forked.some((sq) => after.get(sq).type === 'k'))) {
    forked.sort((a, b) => VALUE[after.get(b).type] - VALUE[after.get(a).type]);
    const names = forked.slice(0, 3).map((sq) => the(after.get(sq), sq));
    add(86, `Fork: attacks ${join(names)} at once, and they cannot all be saved.`);
  }

  if (LINES[mover.type]) {
    for (const [first, second] of rays(after, move.to, mover.type)) {
      if (!second || first.piece.color !== them || second.piece.color !== them) continue;
      if (first.piece.type === 'k') {
        add(82, `Skewer: the king must step aside, and then ${the(second.piece, second.sq)} behind it falls.`);
      } else if (second.piece.type === 'k') {
        add(first.piece.type === 'p' ? 40 : 78, `Pins ${the(first.piece, first.sq)} to the king: it is not allowed to move.`);
      } else if (first.piece.type !== 'p' && VALUE[second.piece.type] > VALUE[first.piece.type]) {
        add(70, `Pins ${the(first.piece, first.sq)}: if it moves, ${the(second.piece, second.sq)} behind it is lost.`);
      } else if (VALUE[first.piece.type] > VALUE[second.piece.type] && VALUE[first.piece.type] > VALUE[mover.type]) {
        add(72, `Skewer: ${the(first.piece, first.sq)} must move away, exposing ${the(second.piece, second.sq)} behind it.`);
      }
    }
  }

  // Discovered attacks by other pieces whose line the move opened.
  for (const sq of ALL) {
    const p = after.get(sq);
    if (!p || p.color !== them || p.type === 'k') continue;
    const newly = after.attackers(sq, me).filter((a) => a !== move.to && !before.attackers(sq, me).includes(a));
    if (newly.length && (loose(after, sq) || VALUE[p.type] >= 5)) {
      add(74, `Discovered attack: the move uncovers ${the(after.get(newly[0]), newly[0])} against ${the(p, sq)}.`);
      break;
    }
  }

  if (!forked.length || forked.length < 2) {
    const threatened = targets.filter((sq) => after.get(sq).type !== 'k' && worth(sq))
      .sort((a, b) => VALUE[after.get(b).type] - VALUE[after.get(a).type]);
    if (threatened.length && moverSafe) {
      const sq = threatened[0], p = after.get(sq);
      add(65, loose(after, sq) ? `Attacks ${the(p, sq)}, which is not defended well enough.`
        : `Attacks ${the(p, sq)} with a less valuable piece, so it has to move.`);
    }
  }

  const mateThreat = after.inCheck() ? [] : matesInOne(passTurn(after));
  if (mateThreat.length) add(81, `Threatens checkmate next move (${describe(mateThreat[0])}, mate).`);

  // ---- Safety of your own pieces -----------------------------------------------------------
  if (move.piece !== 'k' && loose(before, move.from) && moverSafe) add(68, `Moves ${the({ type: move.piece }, move.from)} out of danger.`);
  const saved = ALL.filter((sq) => { const p = before.get(sq); return p && p.color === me && sq !== move.from && loose(before, sq) && after.get(sq) && !loose(after, sq); });
  if (saved.length) add(66, `Protects ${the(after.get(saved[0]), saved[0])}, which was under attack.`);

  // ---- Strategy ----------------------------------------------------------------------------
  if (move.flags.includes('k') || move.flags.includes('q')) add(62, 'Castles: the king gets to safety and the rook comes into play.');
  const opening = before.moveNumber() <= 12;
  if (opening && (move.piece === 'n' || move.piece === 'b') && relRank(move.from, me) === 1) {
    add(52, `Develops the ${NAME[move.piece]}: bringing pieces off the back rank early gets them into the game.`);
  }
  const centre = ['d4', 'e4', 'd5', 'e5'];
  if (move.piece === 'p' && centre.includes(move.to)) add(48, 'Takes space in the centre, where pieces have the most room.');
  else if (move.piece !== 'k' && move.piece !== 'p') {
    const watched = centre.filter((sq) => after.attackers(sq, me).includes(move.to)).length;
    if (watched >= 2 && opening) add(40, `Puts the ${NAME[move.piece]} where it controls the centre.`);
  }
  if (move.piece === 'r') {
    const rookSq = move.to;
    {
      const file = rookSq[0];
      let mine = 0, theirs = 0;
      for (let r = 1; r <= 8; r++) { const p = after.get(file + r); if (p && p.type === 'p') { if (p.color === me) mine++; else theirs++; } }
      if (!mine && !theirs && rookSq[0] !== move.from[0]) add(50, `Puts the rook on the open ${file}-file, with no pawns in its way.`);
      else if (!mine && rookSq[0] !== move.from[0]) add(44, `Puts the rook on the half-open ${file}-file, pressing on the pawn there.`);
      if (relRank(rookSq, me) === 7 && relRank(move.from, me) !== 7) add(53, 'Rook on the 7th rank: it attacks pawns and boxes in the enemy king.');
    }
  }
  const backRank = me === 'w' ? '1' : '8';
  const rooks = ALL.filter((sq) => sq[1] === backRank && (after.get(sq) || {}).type === 'r' && after.get(sq).color === me);
  if (rooks.length === 2) {
    const [a, b] = rooks.map(fileOf).sort((x, y) => x - y);
    const clear = (board) => { for (let f = a + 1; f < b; f++) if (board.get(FILES[f] + backRank)) return false; return true; };
    const wereBoth = ALL.filter((sq) => sq[1] === backRank && (before.get(sq) || {}).type === 'r' && before.get(sq).color === me).length === 2;
    if (clear(after) && !(wereBoth && clear(before))) add(42, 'Connects the rooks, so they defend each other.');
  }
  if (move.piece === 'p') {
    if (passed(after, move.to, me)) {
      const left = 8 - relRank(move.to, me);
      add(relRank(move.to, me) >= 6 ? 76 : 54, `Pushes the passed pawn: nothing can stop it with a pawn, and it is ${left} square${left === 1 ? '' : 's'} from promoting.`);
    }
    const breaks = targetsOf(after, move.to).filter((sq) => after.get(sq).type === 'p');
    if (breaks.length && !move.captured) add(46, `Challenges the pawn on ${breaks[0]}: a pawn break that opens lines.`);
    const king = after.findPiece({ type: 'k', color: me })[0];
    if (relRank(king, me) === 1 && 'fgh'.includes(move.to[0]) && 'gh'.includes(king[0]) && relRank(move.to, me) === 3 && !found.length) {
      add(38, 'Makes an escape square for the king (luft), so it cannot be mated on the back rank.');
    }
  }
  if (move.captured && move.piece !== 'p') {
    // A capture that leaves one of your pawns with no enemy pawns ahead.
    const made = ALL.find((sq) => { const p = after.get(sq); return p && p.color === me && p.type === 'p' && passed(after, sq, me) && !passed(before, sq, me); });
    if (made) add(58, `Creates a passed pawn on ${made}.`);
  }
  if ((move.piece === 'n' || move.piece === 'b') && relRank(move.to, me) >= 4 && relRank(move.to, me) <= 6) {
    const step = me === 'w' ? -1 : 1;
    const supported = [-1, 1].some((df) => { const s = at(fileOf(move.to) + df, rankOf(move.to) + step); const p = s && after.get(s); return p && p.type === 'p' && p.color === me; });
    const chasers = [-1, 1].some((df) => {
      for (let r = rankOf(move.to) - step; r >= 1 && r <= 8; r -= step) {
        const s = at(fileOf(move.to) + df, r); const p = s && after.get(s);
        if (p && p.type === 'p' && p.color === them) return true;
      }
      return false;
    });
    if (supported && !chasers) add(56, `Outpost: the ${NAME[move.piece]} is protected by a pawn and no enemy pawn can chase it away.`);
  }
  if (move.piece === 'k' && pieceCount(before) <= 4 && !before.inCheck()) {
    const distance = (sq) => Math.max(Math.abs(fileOf(sq) - 3.5), Math.abs(rankOf(sq) - 4.5));
    if (distance(move.to) < distance(move.from)) add(50, 'Activates the king: in the endgame the king is a strong fighting piece.');
  }
  if (!found.length || found.every(([w]) => w < 45)) {
    const gainedMoves = mobility(after, me) - mobility(before, me);
    if (gainedMoves >= 5) add(36, `Improves the ${NAME[mover.type]}: your pieces get ${gainedMoves} more squares to use.`);
  }

  // ---- What it prepares, from Stockfish's line ---------------------------------------------
  const line = (engine.variation || '').split(' ').filter(Boolean);
  if (line[0] === uci && line.length >= 3) {
    const board = load(fen);
    try {
      board.move({ from: line[0].slice(0, 2), to: line[0].slice(2, 4), promotion: line[0][4] });
      const reply = board.move({ from: line[1].slice(0, 2), to: line[1].slice(2, 4), promotion: line[1][4] });
      const next = board.move({ from: line[2].slice(0, 2), to: line[2].slice(2, 4), promotion: line[2][4] });
      if (next.captured || next.san.includes('+') || next.san.includes('#') || next.promotion) {
        const check = next.san.includes('+') ? ', giving check' : '';
        add(next.captured ? 64 : found.length ? 34 : 60, `Sets up the next move: after ${describe(reply)}, ${describe(next)}${check}.`);
      }
    } catch { /* a line that no longer fits the board */ }
  }

  if (!found.length) {
    if (score && 'cp' in score) add(10, 'A quiet improving move: nothing is forced, but it makes your position a little better than the alternatives.');
    else add(10, 'Stockfish’s top move in this position.');
  }
  return found.sort((a, b) => b[0] - a[0]).slice(0, MAX_REASONS).map(([, text]) => text);
}

/**
 * What a played move gets wrong, compared with the position before it: mates it allows, pieces it
 * leaves loose, and what the opponent's best reply (Stockfish's line after the move) does.
 * @param {string} reply Stockfish's best answer to the move (UCI), if known.
 */
export function problemsWith(fen, uci, reply = '') {
  const played = play(fen, uci);
  if (!played) return [];
  const { board: after, move } = played;
  const me = move.color;
  const problems = [];
  const mates = matesInOne(after);
  if (mates.length) problems.push(`Allows checkmate: ${describe(mates[0])}, mate.`);
  const before = load(fen);
  const loosened = ALL.filter((sq) => { const p = after.get(sq); return p && p.color === me && loose(after, sq) && !(sq !== move.to && loose(before, sq)); })
    .sort((a, b) => VALUE[after.get(b).type] - VALUE[after.get(a).type]);
  if (loosened.length) {
    const sq = loosened[0], p = after.get(sq);
    problems.push(sq === move.to ? `Puts ${the(p, sq)} where it can be taken.` : `Leaves ${the(p, sq)} unprotected.`);
  }
  const stillLoose = ALL.filter((sq) => { const p = before.get(sq); return p && p.color === me && sq !== move.from && loose(before, sq) && after.get(sq) && loose(after, sq); });
  if (stillLoose.length && !loosened.includes(stillLoose[0])) problems.push(`Does not deal with the attack on ${the(after.get(stillLoose[0]), stillLoose[0])}.`);
  if (reply && !mates.length) {
    const answer = play(after.fen(), reply);
    if (answer) {
      const why = reasonsFor(after.fen(), reply).filter((t) => !t.startsWith('A quiet') && !t.startsWith('Stockfish’s top'));
      if (why.length) problems.push(`Their best answer: ${describe(answer.move)}. ${why[0]}`);
    }
  }
  return problems.slice(0, 3);
}

// ---- What the board shows the player (Settings → Threats, Loose pieces) ----------------------

const uciOf = (move) => move.from + move.to + (move.promotion || '');

/**
 * The pieces that can be won where they stand, for both sides: attacked and not protected, or
 * attacked by something worth less. [{square, color, type}], file by file from a1. Kings never count.
 */
export function looseSquares(fen) {
  const board = load(fen);
  if (!board) return [];
  return ALL.filter((sq) => loose(board, sq)).map((sq) => ({ square: sq, color: board.get(sq).color, type: board.get(sq).type }));
}

/**
 * What the side not to move threatens, if it could move again: {kind: 'mate' | 'material', uci,
 * text} or null. A mate in one comes first, then the capture that wins the most (ties: the more
 * valuable piece, then the move's letters), so the Android version picks the same one.
 */
export function threatOf(fen) {
  const board = load(fen);
  const passed = board && passTurn(board);
  if (!passed) return null;
  const me = board.turn();
  const moves = passed.moves({ verbose: true }).sort((a, b) => (uciOf(a) < uciOf(b) ? -1 : 1));
  for (const move of moves) {
    passed.move(move);
    const mate = passed.isCheckmate();
    passed.undo();
    if (mate) return { kind: 'mate', uci: uciOf(move), text: `Threat of checkmate: ${describe(move)}.` };
  }
  let best = null;
  for (const move of moves) {
    if (!move.captured) continue;
    const defended = board.attackers(move.to, me).length > 0;
    const gain = defended ? VALUE[move.captured] - VALUE[move.piece] : VALUE[move.captured];
    if (gain < 1) continue;
    if (!best || gain > best.gain || (gain === best.gain && VALUE[move.captured] > VALUE[best.move.captured])) best = { move, gain, defended };
  }
  if (!best) return null;
  return { kind: 'material', uci: uciOf(best.move),
    text: `Threat: ${describe(best.move)}${best.defended ? ', winning material' : ', which is unprotected'}.` };
}
