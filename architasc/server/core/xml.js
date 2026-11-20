'use strict';
/**
 * Mini-analyseur XML (non validant) suffisant pour :
 *  - la base de données XML de l'application,
 *  - les classeurs Excel (.xlsx) et documents Word (.docx).
 * Produit un arbre { name, attrs, children: [element | string] }.
 */

const ENTITIES = { lt: '<', gt: '>', amp: '&', quot: '"', apos: "'" };

function decode(s) {
  if (s.indexOf('&') === -1) return s;
  return s.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);/g, (m, e) => {
    if (e[0] === '#') {
      const code = e[1] === 'x' || e[1] === 'X' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
      return Number.isFinite(code) ? String.fromCodePoint(code) : m;
    }
    return ENTITIES[e] !== undefined ? ENTITIES[e] : m;
  });
}

function escapeXml(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    // caractères de contrôle interdits en XML 1.0
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '');
}

function parseXml(str) {
  if (str.charCodeAt(0) === 0xfeff) str = str.slice(1);
  const root = { name: '#document', attrs: {}, children: [] };
  const stack = [root];
  const top = () => stack[stack.length - 1];
  const len = str.length;
  let i = 0;
  while (i < len) {
    const lt = str.indexOf('<', i);
    if (lt === -1) {
      top().children.push(decode(str.slice(i)));
      break;
    }
    if (lt > i) top().children.push(decode(str.slice(i, lt)));
    if (str.startsWith('<?', lt)) { i = str.indexOf('?>', lt) + 2; continue; }
    if (str.startsWith('<!--', lt)) { i = str.indexOf('-->', lt) + 3; continue; }
    if (str.startsWith('<![CDATA[', lt)) {
      const end = str.indexOf(']]>', lt);
      top().children.push(str.slice(lt + 9, end));
      i = end + 3;
      continue;
    }
    if (str.startsWith('<!', lt)) { i = str.indexOf('>', lt) + 1; continue; }
    if (str[lt + 1] === '/') {
      const gt = str.indexOf('>', lt);
      if (stack.length > 1) stack.pop();
      i = gt + 1;
      continue;
    }
    let j = lt + 1;
    let q = null;
    while (j < len) {
      const c = str[j];
      if (q) { if (c === q) q = null; }
      else if (c === '"' || c === "'") q = c;
      else if (c === '>') break;
      j++;
    }
    let inner = str.slice(lt + 1, j);
    let selfClose = false;
    if (inner.endsWith('/')) { selfClose = true; inner = inner.slice(0, -1); }
    const m = /^([^\s/>]+)/.exec(inner);
    const name = m ? m[1] : '';
    const attrs = {};
    const re = /([^\s=]+)\s*=\s*("([^"]*)"|'([^']*)')/g;
    const rest = inner.slice(name.length);
    let a;
    while ((a = re.exec(rest))) attrs[a[1]] = decode(a[3] !== undefined ? a[3] : a[4]);
    const el = { name, attrs, children: [] };
    top().children.push(el);
    if (!selfClose) stack.push(el);
    i = j + 1;
  }
  return root.children.find((c) => typeof c === 'object') || null;
}

const localName = (n) => (n.indexOf(':') >= 0 ? n.slice(n.indexOf(':') + 1) : n);

function elements(el, name) {
  if (!el) return [];
  return el.children.filter((c) => typeof c === 'object' && (!name || c.name === name || localName(c.name) === name));
}

function element(el, name) {
  return elements(el, name)[0] || null;
}

/** Tous les descendants portant ce nom (recherche en profondeur). */
function descendants(el, name, out = []) {
  if (!el) return out;
  for (const c of el.children) {
    if (typeof c !== 'object') continue;
    if (c.name === name || localName(c.name) === name) out.push(c);
    descendants(c, name, out);
  }
  return out;
}

function textOf(el) {
  if (!el) return '';
  let s = '';
  for (const c of el.children) s += typeof c === 'string' ? c : textOf(c);
  return s;
}

module.exports = { parseXml, escapeXml, decode, elements, element, descendants, textOf, localName };
