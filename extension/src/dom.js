// Builds DOM nodes from plain data instead of HTML strings: ['div', {class: 'x'}, 'text', [...]].
// Strings always become text nodes, so nothing a page or engine produces can turn into markup.
// Element attributes are set one by one; 'on' takes event listeners. Keeps the UI free of
// innerHTML, which add-on reviewers flag.

const SVG_NS = 'http://www.w3.org/2000/svg';

/** @param view a string, a number, null/false (nothing), an array of views, or [tag, attrs?, ...children] */
export function render(view, svg = false) {
  if (view === null || view === undefined || view === false) return document.createDocumentFragment();
  if (typeof view === 'string' || typeof view === 'number') return document.createTextNode(String(view));
  if (!Array.isArray(view)) throw new TypeError('Not a view');
  if (typeof view[0] !== 'string') {
    const fragment = document.createDocumentFragment();
    for (const child of view) fragment.append(render(child, svg));
    return fragment;
  }
  const [tag, maybeAttrs, ...rest] = view;
  const hasAttrs = maybeAttrs && typeof maybeAttrs === 'object' && !Array.isArray(maybeAttrs);
  const attrs = hasAttrs ? maybeAttrs : {};
  const children = hasAttrs ? rest : [maybeAttrs, ...rest];
  const inSvg = svg || tag === 'svg';
  const element = inSvg ? document.createElementNS(SVG_NS, tag) : document.createElement(tag);
  for (const [name, value] of Object.entries(attrs)) {
    if (name === 'on') { for (const [type, handler] of Object.entries(value)) element.addEventListener(type, handler); continue; }
    if (value === false || value === null || value === undefined) continue;
    element.setAttribute(name, value === true ? '' : String(value));
  }
  for (const child of children) element.append(render(child, inSvg && tag !== 'foreignObject'));
  return element;
}

/** Replaces a node's children with the rendered view (SVG children inside an SVG parent). */
export function mount(parent, view) {
  parent.replaceChildren(render(view, parent.namespaceURI === SVG_NS && parent.localName !== 'foreignObject'));
}
