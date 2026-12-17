'use strict';
/**
 * Extraction du texte d'un PDF (sans dépendance), pour importer des fiches.
 * Gère les flux FlateDecode / ASCII85 / ASCIIHex, les flux d'objets (PDF 1.5+), les polices
 * avec table ToUnicode et l'encodage WinAnsi. Les PDF numérisés (images) ne contiennent pas
 * de texte : le résultat est alors vide et l'appelant l'indique.
 */
const zlib = require('zlib');

const WINANSI_80 = '€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f\u0090‘’“”•–—˜™š›œ\u009džŸ';

function inflate(buf) {
  try { return zlib.inflateSync(buf); } catch { /* flux tronqué : on tente une décompression tolérante */ }
  try { return zlib.inflateSync(buf, { finishFlush: zlib.constants.Z_SYNC_FLUSH }); } catch { /* suite */ }
  try { return zlib.inflateRawSync(buf, { finishFlush: zlib.constants.Z_SYNC_FLUSH }); } catch { return null; }
}

function ascii85(buf) {
  let s = buf.toString('latin1').replace(/\s+/g, '');
  if (s.startsWith('<~')) s = s.slice(2);
  const fin = s.indexOf('~>');
  if (fin >= 0) s = s.slice(0, fin);
  const out = [];
  let groupe = [];
  for (const ch of s) {
    if (ch === 'z' && groupe.length === 0) { out.push(0, 0, 0, 0); continue; }
    groupe.push(ch.charCodeAt(0) - 33);
    if (groupe.length === 5) {
      let v = 0;
      for (const g of groupe) v = v * 85 + g;
      out.push((v >>> 24) & 255, (v >>> 16) & 255, (v >>> 8) & 255, v & 255);
      groupe = [];
    }
  }
  if (groupe.length) {
    const n = groupe.length;
    while (groupe.length < 5) groupe.push(84);
    let v = 0;
    for (const g of groupe) v = v * 85 + g;
    const octets = [(v >>> 24) & 255, (v >>> 16) & 255, (v >>> 8) & 255, v & 255];
    out.push(...octets.slice(0, n - 1));
  }
  return Buffer.from(out);
}

function asciiHex(buf) {
  const s = buf.toString('latin1').replace(/[^0-9a-fA-F]/g, '');
  return Buffer.from(s.length % 2 ? s + '0' : s, 'hex');
}

function filtres(dict) {
  const m = /\/Filter\s*(\[[^\]]*\]|\/\w+)/.exec(dict);
  if (!m) return [];
  return (m[1].match(/\/\w+/g) || []).map((x) => x.slice(1));
}

function decoderFlux(dict, brut) {
  let b = brut;
  for (const f of filtres(dict)) {
    if (f === 'FlateDecode' || f === 'Fl') b = inflate(b);
    else if (f === 'ASCII85Decode' || f === 'A85') b = ascii85(b);
    else if (f === 'ASCIIHexDecode' || f === 'AHx') b = asciiHex(b);
    else return null; // filtres d'image ou chiffrement : ignorés
    if (!b) return null;
  }
  return b;
}

/** Lit tous les objets « n g obj … endobj », y compris ceux des flux d'objets. */
function lireObjets(pdf) {
  const texte = pdf.toString('latin1');
  const objets = new Map();
  const re = /(\d+)\s+(\d+)\s+obj\b/g;
  let m;
  while ((m = re.exec(texte))) {
    const debut = m.index + m[0].length;
    const fin = texte.indexOf('endobj', debut);
    if (fin < 0) break;
    const corps = texte.slice(debut, fin);
    const iStream = corps.search(/\bstream\r?\n/);
    let dict = corps;
    let flux = null;
    if (iStream >= 0) {
      dict = corps.slice(0, iStream);
      const d = debut + iStream + corps.slice(iStream).match(/^stream\r?\n/)[0].length;
      const longueur = /\/Length\s+(\d+)(?!\s+\d+\s+R)/.exec(dict);
      let e = longueur ? d + Number(longueur[1]) : texte.indexOf('endstream', d);
      if (!longueur || texte.slice(e, e + 20).indexOf('endstream') < 0) e = texte.indexOf('endstream', d);
      flux = pdf.subarray(d, e);
    }
    objets.set(Number(m[1]), { dict, flux });
    re.lastIndex = fin;
  }
  // Flux d'objets (PDF 1.5+)
  for (const [, o] of [...objets]) {
    if (!o.flux || !/\/Type\s*\/ObjStm/.test(o.dict)) continue;
    const b = decoderFlux(o.dict, o.flux);
    if (!b) continue;
    const n = Number((/\/N\s+(\d+)/.exec(o.dict) || [])[1] || 0);
    const first = Number((/\/First\s+(\d+)/.exec(o.dict) || [])[1] || 0);
    const s = b.toString('latin1');
    const entetes = s.slice(0, first).trim().split(/\s+/).map(Number);
    for (let i = 0; i < n; i++) {
      const num = entetes[2 * i];
      const off = first + entetes[2 * i + 1];
      const finObj = i + 1 < n ? first + entetes[2 * i + 3] : s.length;
      if (!objets.has(num)) objets.set(num, { dict: s.slice(off, finObj), flux: null });
    }
  }
  return objets;
}

const ref = (txt, cle) => {
  const m = new RegExp(`/${cle}\\s+(\\d+)\\s+\\d+\\s+R`).exec(txt);
  return m ? Number(m[1]) : null;
};

/** Contenu d'un dictionnaire « << … >> » qui suit une clé (gère l'imbrication). */
function sousDict(txt, cle) {
  const i = txt.search(new RegExp(`/${cle}\\s*<<`));
  if (i < 0) return null;
  let p = txt.indexOf('<<', i);
  let prof = 0;
  for (let j = p; j < txt.length - 1; j++) {
    if (txt[j] === '<' && txt[j + 1] === '<') { prof++; j++; }
    else if (txt[j] === '>' && txt[j + 1] === '>') { prof--; j++; if (prof === 0) return txt.slice(p + 2, j - 1); }
  }
  return null;
}

function lireCMap(s) {
  const map = new Map();
  let octets = 1;
  const espace = /begincodespacerange\s*<([0-9a-fA-F]+)>/.exec(s);
  if (espace) octets = Math.max(1, espace[1].length / 2);
  const hexVersTexte = (h) => {
    let t = '';
    for (let i = 0; i + 4 <= h.length; i += 4) t += String.fromCharCode(parseInt(h.slice(i, i + 4), 16));
    if (h.length % 4 === 2) t += String.fromCharCode(parseInt(h.slice(-2), 16));
    return t;
  };
  for (const bloc of s.match(/beginbfchar([\s\S]*?)endbfchar/g) || []) {
    for (const m of bloc.matchAll(/<([0-9a-fA-F]+)>\s*<([0-9a-fA-F]*)>/g)) map.set(parseInt(m[1], 16), hexVersTexte(m[2]));
  }
  for (const bloc of s.match(/beginbfrange([\s\S]*?)endbfrange/g) || []) {
    for (const m of bloc.matchAll(/<([0-9a-fA-F]+)>\s*<([0-9a-fA-F]+)>\s*(<[0-9a-fA-F]+>|\[[^\]]*\])/g)) {
      const lo = parseInt(m[1], 16);
      const hi = parseInt(m[2], 16);
      if (hi - lo > 5000) continue;
      if (m[3].startsWith('[')) {
        const liste = [...m[3].matchAll(/<([0-9a-fA-F]+)>/g)].map((x) => x[1]);
        liste.forEach((h, k) => map.set(lo + k, hexVersTexte(h)));
      } else {
        const base = m[3].slice(1, -1);
        const dernier = parseInt(base.slice(-4), 16);
        for (let c = lo; c <= hi; c++) map.set(c, hexVersTexte(base.slice(0, -4) + (dernier + c - lo).toString(16).padStart(4, '0')));
      }
    }
  }
  return { map, octets };
}

function decoderOctets(octets, police) {
  if (police && police.cmap) {
    const { map, octets: n } = police.cmap;
    let t = '';
    for (let i = 0; i + n <= octets.length; i += n) {
      let code = 0;
      for (let k = 0; k < n; k++) code = code * 256 + octets[i + k];
      t += map.has(code) ? map.get(code) : (n === 1 ? String.fromCharCode(code) : '');
    }
    return t;
  }
  let t = '';
  for (const o of octets) t += o >= 0x80 && o <= 0x9f ? WINANSI_80[o - 0x80] : String.fromCharCode(o);
  return t;
}

/** Analyse lexicale minimale d'un flux de contenu. */
function* jetons(s) {
  let i = 0;
  const n = s.length;
  while (i < n) {
    const c = s[i];
    if (/\s/.test(c)) { i++; continue; }
    if (c === '%') { while (i < n && s[i] !== '\n' && s[i] !== '\r') i++; continue; }
    if (c === '(') {
      let prof = 1;
      const octets = [];
      i++;
      while (i < n && prof > 0) {
        const x = s[i];
        if (x === '\\') {
          const y = s[i + 1];
          const echap = { n: 10, r: 13, t: 9, b: 8, f: 12, '(': 40, ')': 41, '\\': 92 };
          if (y in echap) { octets.push(echap[y]); i += 2; }
          else if (/[0-7]/.test(y)) { let o = ''; let k = i + 1; while (k < n && o.length < 3 && /[0-7]/.test(s[k])) o += s[k++]; octets.push(parseInt(o, 8) & 255); i = k; }
          else if (y === '\r' || y === '\n') { i += 2; if (y === '\r' && s[i] === '\n') i++; }
          else { i += 2; }
          continue;
        }
        if (x === '(') prof++;
        if (x === ')') { prof--; if (prof === 0) { i++; break; } }
        octets.push(x.charCodeAt(0) & 255);
        i++;
      }
      yield { t: 'chaine', v: Buffer.from(octets) };
      continue;
    }
    if (c === '<' && s[i + 1] !== '<') {
      const fin = s.indexOf('>', i);
      let h = s.slice(i + 1, fin).replace(/\s/g, '');
      if (h.length % 2) h += '0';
      yield { t: 'chaine', v: Buffer.from(h, 'hex') };
      i = fin + 1;
      continue;
    }
    if (c === '<' || c === '>') { yield { t: 'op', v: s.slice(i, i + 2) }; i += 2; continue; }
    if (c === '[' || c === ']') { yield { t: c }; i++; continue; }
    if (c === '/') { let k = i + 1; while (k < n && !/[\s/\[\]()<>%{}]/.test(s[k])) k++; yield { t: 'nom', v: s.slice(i + 1, k) }; i = k; continue; }
    let k = i;
    while (k < n && !/[\s/\[\]()<>%{}]/.test(s[k])) k++;
    if (k === i) { i++; continue; }
    const mot = s.slice(i, k);
    yield /^[-+]?(\d+\.?\d*|\.\d+)$/.test(mot) ? { t: 'nb', v: Number(mot) } : { t: 'op', v: mot };
    i = k;
  }
}

function texteContenu(s, polices) {
  const pile = [];
  let tableau = null;
  let police = null;
  let y = null;
  let out = '';
  const nl = () => { if (out && !out.endsWith('\n')) out += '\n'; };
  const placer = (ny) => {
    if (y !== null && Math.abs(ny - y) > 1) nl();
    else if (out && !/[\s\n]$/.test(out)) out += ' ';
    y = ny;
  };
  for (const j of jetons(s)) {
    if (j.t === '[') { tableau = []; continue; }
    if (j.t === ']') { pile.push({ t: 'tab', v: tableau || [] }); tableau = null; continue; }
    if (tableau) { tableau.push(j); continue; }
    if (j.t !== 'op') { pile.push(j); continue; }
    const op = j.v;
    if (op === 'Tf') { const nom = pile.find((x) => x.t === 'nom'); police = nom ? polices.get(nom.v) || null : null; }
    else if (op === 'Tm') { const nb = pile.filter((x) => x.t === 'nb'); if (nb.length >= 6) placer(nb[5].v); }
    else if (op === 'Td' || op === 'TD') { const nb = pile.filter((x) => x.t === 'nb'); if (nb.length >= 2 && Math.abs(nb[1].v) > 0.5) { nl(); y = (y || 0) + nb[1].v; } }
    else if (op === 'T*' || op === "'" || op === '"') nl();
    if (op === 'Tj' || op === "'" || op === '"') { const c = pile.filter((x) => x.t === 'chaine').pop(); if (c) out += decoderOctets(c.v, police); }
    else if (op === 'TJ') {
      const t = pile.filter((x) => x.t === 'tab').pop();
      for (const e of (t ? t.v : [])) {
        if (e.t === 'chaine') out += decoderOctets(e.v, police);
        else if (e.t === 'nb' && e.v < -200 && !out.endsWith(' ')) out += ' ';
      }
    } else if (op === 'ET') { /* fin de bloc texte */ }
    pile.length = 0;
  }
  return out;
}

/** Renvoie le texte du PDF, page par page. */
function extraireTexte(pdf) {
  const objets = lireObjets(pdf);
  const contenuObjet = (num) => objets.get(num) || null;
  const cmaps = new Map();
  const policeDe = (num) => {
    const o = contenuObjet(num);
    if (!o) return null;
    const tu = ref(o.dict, 'ToUnicode');
    if (tu && !cmaps.has(tu)) {
      const f = contenuObjet(tu);
      const b = f && f.flux ? decoderFlux(f.dict, f.flux) : null;
      cmaps.set(tu, b ? lireCMap(b.toString('latin1')) : null);
    }
    return { cmap: tu ? cmaps.get(tu) : null };
  };
  const policesPage = (dict) => {
    const polices = new Map();
    let ress = sousDict(dict, 'Resources');
    if (!ress) { const r = ref(dict, 'Resources'); ress = r && contenuObjet(r) ? contenuObjet(r).dict : ''; }
    let fonts = sousDict(ress || '', 'Font');
    if (!fonts) { const r = ref(ress || '', 'Font'); fonts = r && contenuObjet(r) ? contenuObjet(r).dict : ''; }
    for (const m of (fonts || '').matchAll(/\/([^\s/]+)\s+(\d+)\s+\d+\s+R/g)) polices.set(m[1], policeDe(Number(m[2])));
    return polices;
  };
  // Ordre des pages : arbre /Pages depuis le catalogue, sinon ordre des objets
  const pages = [];
  const visiter = (num, prof = 0) => {
    const o = contenuObjet(num);
    if (!o || prof > 50) return;
    if (/\/Type\s*\/Page\b/.test(o.dict)) { pages.push(num); return; }
    const kids = /\/Kids\s*\[([^\]]*)\]/.exec(o.dict);
    if (kids) for (const m of kids[1].matchAll(/(\d+)\s+\d+\s+R/g)) visiter(Number(m[1]), prof + 1);
  };
  const racine = /\/Root\s+(\d+)\s+\d+\s+R/.exec(pdf.toString('latin1'));
  if (racine) { const cat = contenuObjet(Number(racine[1])); const p = cat && ref(cat.dict, 'Pages'); if (p) visiter(p); }
  if (!pages.length) for (const [num, o] of objets) if (/\/Type\s*\/Page\b/.test(o.dict)) pages.push(num);

  const textes = [];
  for (const num of pages) {
    const o = contenuObjet(num);
    const polices = policesPage(o.dict);
    let contenus = [];
    const tab = /\/Contents\s*\[([^\]]*)\]/.exec(o.dict);
    if (tab) contenus = [...tab[1].matchAll(/(\d+)\s+\d+\s+R/g)].map((m) => Number(m[1]));
    else { const r = ref(o.dict, 'Contents'); if (r) contenus = [r]; }
    let t = '';
    for (const c of contenus) {
      const f = contenuObjet(c);
      const b = f && f.flux ? decoderFlux(f.dict, f.flux) : null;
      if (b) t += texteContenu(b.toString('latin1'), polices) + '\n';
    }
    textes.push(t.replace(/[ \t]+/g, ' ').replace(/ *\n */g, '\n').replace(/\n{3,}/g, '\n\n').trim());
  }
  return textes;
}

module.exports = { extraireTexte };
