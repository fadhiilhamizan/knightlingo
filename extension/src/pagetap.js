// Taps on Duolingo's page: the pointer and mouse events of a real tap, built so that both Chrome
// and Firefox deliver them to the page's own listeners.

/**
 * Firefox runs content scripts behind Xray wrappers: an event built from the script's own
 * constructors can reach the page with fields it cannot read. There, the page's constructors and
 * cloneInto() build page-native events; Chrome uses the script's constructors directly.
 */
const pageWindow = typeof window.wrappedJSObject === 'object' && typeof cloneInto === 'function' ? window.wrappedJSObject : null;
function pageEvent(type, kind, init) {
  if (!pageWindow) return new (kind === 'pointer' ? PointerEvent : MouseEvent)(type, { ...init, view: window });
  const Ctor = kind === 'pointer' ? pageWindow.PointerEvent : pageWindow.MouseEvent;
  // No 'view' here: cloneInto cannot copy a window object and would throw, cancelling every tap.
  return new Ctor(type, cloneInto(init, pageWindow));
}

/** Synthesizes the pointer sequence of a real tap on the board canvas. */
export function tap(canvas, x, y) {
  const base = { bubbles: true, cancelable: true, composed: true, clientX: x, clientY: y, screenX: x, screenY: y };
  const pointer = { ...base, pointerId: 1, pointerType: 'mouse', isPrimary: true, width: 1, height: 1 };
  const send = (type, kind, init) => canvas.dispatchEvent(pageEvent(type, kind, init));
  send('pointerover', 'pointer', pointer);
  send('pointerenter', 'pointer', { ...pointer, bubbles: false });
  send('mousemove', 'mouse', base);
  send('pointermove', 'pointer', pointer);
  send('pointerdown', 'pointer', { ...pointer, button: 0, buttons: 1, pressure: 0.5 });
  send('mousedown', 'mouse', { ...base, button: 0, buttons: 1 });
  send('pointerup', 'pointer', { ...pointer, button: 0, buttons: 0 });
  send('mouseup', 'mouse', { ...base, button: 0, buttons: 0 });
  send('click', 'mouse', { ...base, button: 0, buttons: 0 });
}
