// The colours of moves on the board and the small boards (#B10). Standard: Duolingo's green, red
// and yellow. Colour-blind: blue and orange-red (Okabe–Ito), which stay apart for every common kind
// of colour blindness. The colour objects other modules import are changed in place.
import { LINE_COLORS } from './hintline.js';
import { ARROW_COLORS } from './miniboard.js';
import { DOT_COLORS } from './markers.js';

export const PALETTES = {
  standard: { mine: '#58cc02', capture: '#ffc800', theirs: '#ff4b4b', better: '#58cc02', played: '#ff4b4b', dotMine: '#ff4b4b', dotTheirs: '#ffc800' },
  colourblind: { mine: '#56b4e9', capture: '#f0e442', theirs: '#d55e00', better: '#56b4e9', played: '#d55e00', dotMine: '#d55e00', dotTheirs: '#f0e442' },
};

/** Puts a palette into effect; an unknown name means the standard one. */
export function applyPalette(name) {
  const p = PALETTES[name] || PALETTES.standard;
  Object.assign(LINE_COLORS, { mine: p.mine, capture: p.capture, theirs: p.theirs });
  Object.assign(ARROW_COLORS, { better: p.better, played: p.played });
  Object.assign(DOT_COLORS, { mine: p.dotMine, theirs: p.dotTheirs });
}
