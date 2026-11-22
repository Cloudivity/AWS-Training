'use strict';
/**
 * Générateur PDF minimal (PDF 1.4, polices standard Helvetica, encodage WinAnsi).
 * Mise en page en flux : titres, paragraphes, paires clé/valeur, tableaux,
 * en-têtes / pieds de page numérotés et filigrane de protection.
 */
const zlib = require('zlib');

// Largeurs AFM (1/1000 em) des caractères 32..126
const W_REG = [278,278,355,556,556,889,667,191,333,333,389,584,278,333,278,278,556,556,556,556,556,556,556,556,556,556,278,278,584,584,584,556,1015,667,667,722,722,667,611,778,722,278,500,667,556,833,722,778,667,778,722,667,611,722,667,944,667,667,611,278,278,278,469,556,333,556,556,500,556,556,278,556,556,222,222,500,222,833,556,556,556,556,333,500,278,556,500,722,500,500,500,334,260,334,584];
const W_BOLD = [278,333,474,556,556,889,722,238,333,333,389,584,278,333,278,278,556,556,556,556,556,556,556,556,556,556,333,333,584,584,584,611,975,722,722,722,722,667,611,778,722,278,556,722,611,833,722,778,667,778,722,667,611,722,667,944,667,667,611,333,278,333,584,556,333,556,611,556,611,556,333,611,611,278,278,556,278,889,611,611,611,611,389,556,333,611,556,778,556,556,500,389,280,389,584];
const W_SPECIAL = { '«': 556, '»': 556, '€': 556, '–': 556, '—': 1000, '’': 222, '‘': 222, '“': 333, '”': 333, '•': 350, '…': 1000, 'œ': 944, 'Œ': 1000, '°': 400, 'æ': 889, 'ß': 611, ' ': 278, ' ': 278, '§': 556, '²': 333, '±': 584, '×': 584 };

const CP1252 = { '€': 0x80, '‚': 0x82, 'ƒ': 0x83, '„': 0x84, '…': 0x85, '†': 0x86, '‡': 0x87, 'ˆ': 0x88, '‰': 0x89, 'Š': 0x8a, '‹': 0x8b, 'Œ': 0x8c, 'Ž': 0x8e, '‘': 0x91, '’': 0x92, '“': 0x93, '”': 0x94, '•': 0x95, '–': 0x96, '—': 0x97, '˜': 0x98, '™': 0x99, 'š': 0x9a, '›': 0x9b, 'œ': 0x9c, 'ž': 0x9e, 'Ÿ': 0x9f };

const FONTS = { F1: 'Helvetica', F2: 'Helvetica-Bold', F3: 'Helvetica-Oblique' };

function charWidth(ch, font) {
  const table = font === 'F2' ? W_BOLD : W_REG;
  const c = ch.charCodeAt(0);
  if (c >= 32 && c <= 126) return table[c - 32];
  if (W_SPECIAL[ch]) return W_SPECIAL[ch];
  const base = ch.normalize('NFD')[0];
  const b = base.charCodeAt(0);
  if (b >= 32 && b <= 126) return table[b - 32];
  return 556;
}

function encodeText(str) {
  let out = '';
  for (const ch of String(str)) {
    let code;
    const c = ch.charCodeAt(0);
    if (ch === ' ' || ch === ' ') code = 32;
    else if (c < 0x80) code = c;
    else if (CP1252[ch]) code = CP1252[ch];
    else if (c >= 0xa0 && c <= 0xff) code = c;
    else {
      const base = ch.normalize('NFD')[0].charCodeAt(0);
      code = base < 0x80 ? base : 63;
    }
    if (code === 40 || code === 41 || code === 92) out += '\\' + String.fromCharCode(code);
    else if (code < 32 || code > 126) out += '\\' + code.toString(8).padStart(3, '0');
    else out += String.fromCharCode(code);
  }
  return out;
}

function utf16Hex(str) {
  let hex = 'FEFF';
  for (const ch of String(str)) {
    const cp = ch.codePointAt(0);
    if (cp > 0xffff) {
      const v = cp - 0x10000;
      hex += (0xd800 + (v >> 10)).toString(16).padStart(4, '0') + (0xdc00 + (v & 0x3ff)).toString(16).padStart(4, '0');
    } else hex += cp.toString(16).padStart(4, '0');
  }
  return `<${hex.toUpperCase()}>`;
}

const rgb = (c) => (Array.isArray(c) ? c : hexColor(c)).map((v) => +v.toFixed(3)).join(' ');
function hexColor(h) {
  const x = String(h || '#000000').replace('#', '');
  return [0, 2, 4].map((i) => parseInt(x.slice(i, i + 2), 16) / 255);
}
const n = (v) => +Number(v).toFixed(2);

class PdfBuilder {
  constructor(opts = {}) {
    this.opts = opts;
    this.W = 595.28;
    this.H = 841.89;
    this.m = { l: 50, r: 50, t: 70, b: 60 };
    this.pages = [];
    this.newPage();
  }

  get cw() { return this.W - this.m.l - this.m.r; }

  newPage() {
    this.page = { ops: [] };
    this.pages.push(this.page);
    this.y = this.m.t;
  }

  ensure(h) {
    if (this.y + h > this.H - this.m.b) this.newPage();
  }

  width(str, font = 'F1', size = 10) {
    let w = 0;
    for (const ch of String(str)) w += charWidth(ch, font);
    return (w * size) / 1000;
  }

  wrap(str, font, size, maxW) {
    const lines = [];
    for (const para of String(str ?? '').split('\n')) {
      const words = para.split(/(\s+)/).filter((w) => w !== '');
      let line = '';
      for (const w of words) {
        const cand = line + w;
        if (this.width(cand.trimEnd(), font, size) <= maxW || line === '') {
          if (this.width(cand.trim(), font, size) > maxW && line === '') {
            // mot trop long : découpage caractère par caractère
            let chunk = '';
            for (const ch of w) {
              if (this.width(chunk + ch, font, size) > maxW) { lines.push(chunk); chunk = ''; }
              chunk += ch;
            }
            line = chunk;
          } else line = cand;
        } else {
          lines.push(line.trimEnd());
          line = /^\s+$/.test(w) ? '' : w;
        }
      }
      lines.push(line.trimEnd());
    }
    return lines;
  }

  rawText(x, yTop, str, { font = 'F1', size = 10, color = '#1a1a1a' } = {}) {
    const yPdf = this.H - yTop - size * 0.82;
    this.page.ops.push(`BT ${rgb(color)} rg /${font} ${n(size)} Tf 1 0 0 1 ${n(x)} ${n(yPdf)} Tm (${encodeText(str)}) Tj ET`);
  }

  rect(x, yTop, w, h, { fill, stroke, lineWidth = 0.6 } = {}) {
    const y = this.H - yTop - h;
    const ops = [];
    if (fill) ops.push(`${rgb(fill)} rg`);
    if (stroke) ops.push(`${rgb(stroke)} RG ${lineWidth} w`);
    ops.push(`${n(x)} ${n(y)} ${n(w)} ${n(h)} re ${fill && stroke ? 'B' : fill ? 'f' : 'S'}`);
    this.page.ops.push(`q ${ops.join(' ')} Q`);
  }

  line(x1, y1, x2, y2, { color = '#c8ced8', width = 0.6 } = {}) {
    this.page.ops.push(`q ${rgb(color)} RG ${width} w ${n(x1)} ${n(this.H - y1)} m ${n(x2)} ${n(this.H - y2)} l S Q`);
  }

  spacer(h = 6) { this.y += h; }

  text(str, { font = 'F1', size = 10, color = '#1a1a1a', indent = 0, lineHeight = 1.4, spaceAfter = 4, width } = {}) {
    const maxW = (width || this.cw) - indent;
    const lh = size * lineHeight;
    for (const l of this.wrap(str, font, size, maxW)) {
      this.ensure(lh);
      this.rawText(this.m.l + indent, this.y, l, { font, size, color });
      this.y += lh;
    }
    this.y += spaceAfter;
  }

  heading(str, level = 1) {
    const size = level === 1 ? 15 : level === 2 ? 12.5 : 11;
    this.ensure(size * 3);
    this.y += level === 1 ? 8 : 6;
    this.text(str, { font: 'F2', size, color: level === 1 ? '#4F5468' : '#3A3E4F', spaceAfter: 2 });
    if (level <= 2) {
      this.line(this.m.l, this.y + 1, this.m.l + this.cw, this.y + 1, { color: level === 1 ? '#4F5468' : '#c8ced8', width: level === 1 ? 1 : 0.5 });
      this.y += 6;
    }
  }

  banner(str, { fill = '#E3F3FB', color = '#4F5468', font = 'F2', size = 10 } = {}) {
    const lines = this.wrap(str, font, size, this.cw - 16);
    const h = lines.length * size * 1.4 + 10;
    this.ensure(h + 4);
    this.rect(this.m.l, this.y, this.cw, h, { fill });
    let y = this.y + 5;
    for (const l of lines) { this.rawText(this.m.l + 8, y, l, { font, size, color }); y += size * 1.4; }
    this.y += h + 6;
  }

  keyValues(pairs, { labelWidth = 150, size = 9.5 } = {}) {
    for (const [k, v] of pairs) {
      const lines = this.wrap(v === undefined || v === null || v === '' ? '—' : String(v), 'F1', size, this.cw - labelWidth);
      const h = lines.length * size * 1.4;
      this.ensure(h + 2);
      this.rawText(this.m.l, this.y, k, { font: 'F2', size, color: '#4a5568' });
      let y = this.y;
      for (const l of lines) { this.rawText(this.m.l + labelWidth, y, l, { size }); y += size * 1.4; }
      this.y += h + 2;
    }
    this.y += 4;
  }

  /** columns: [{ header, width (fraction) }], rows: [[cellules]] */
  table(columns, rows, { size = 8.5, headerFill = '#4F5468', zebra = '#f5f7fa' } = {}) {
    const widths = columns.map((c) => c.width * this.cw);
    const pad = 4;
    const lh = size * 1.35;
    const drawHeader = () => {
      const hl = columns.map((c, i) => this.wrap(c.header, 'F2', size, widths[i] - 2 * pad));
      const h = Math.max(...hl.map((l) => l.length)) * lh + 2 * pad;
      this.ensure(h + lh + 2 * pad);
      this.rect(this.m.l, this.y, this.cw, h, { fill: headerFill });
      let x = this.m.l;
      hl.forEach((lines, i) => {
        let y = this.y + pad;
        for (const l of lines) { this.rawText(x + pad, y, l, { font: 'F2', size, color: '#ffffff' }); y += lh; }
        x += widths[i];
      });
      this.y += h;
    };
    drawHeader();
    rows.forEach((row, ri) => {
      const cl = row.map((v, i) => this.wrap(v === undefined || v === null || v === '' ? '—' : String(v), 'F1', size, widths[i] - 2 * pad));
      const h = Math.max(1, ...cl.map((l) => l.length)) * lh + 2 * pad;
      if (this.y + h > this.H - this.m.b) { this.newPage(); drawHeader(); }
      if (ri % 2 === 1) this.rect(this.m.l, this.y, this.cw, h, { fill: zebra });
      let x = this.m.l;
      cl.forEach((lines, i) => {
        let y = this.y + pad;
        for (const l of lines) { this.rawText(x + pad, y, l, { size }); y += lh; }
        x += widths[i];
      });
      this.y += h;
      this.line(this.m.l, this.y, this.m.l + this.cw, this.y, { color: '#dde2ea', width: 0.4 });
    });
    this.y += 8;
  }

  /** Construit le fichier PDF. Les en-têtes, pieds et filigranes sont ajoutés ici. */
  build({ creationDate } = {}) {
    const total = this.pages.length;
    const { title = 'Document', author = 'ArchiTASC', subject = '', keywords = '', header, footer, watermark } = this.opts;
    this.pages.forEach((p, i) => {
      const pre = [];
      if (watermark) {
        const size = 34;
        const w = this.width(watermark, 'F2', size);
        const cos = Math.cos(Math.PI / 5), sin = Math.sin(Math.PI / 5);
        const cx = this.W / 2 - (w / 2) * cos, cy = this.H / 2 - (w / 2) * sin;
        pre.push(`q BT 0.88 0.9 0.93 rg /F2 ${size} Tf ${n(cos)} ${n(sin)} ${n(-sin)} ${n(cos)} ${n(cx)} ${n(cy)} Tm (${encodeText(watermark)}) Tj ET Q`);
      }
      const saved = this.page;
      this.page = { ops: [] };
      if (header) {
        this.rawText(this.m.l, 30, header, { font: 'F2', size: 8, color: '#4F5468' });
        this.line(this.m.l, 44, this.W - this.m.r, 44, { color: '#4F5468', width: 0.8 });
      }
      const f = typeof footer === 'function' ? footer(i + 1, total) : footer || `Page ${i + 1} / ${total}`;
      this.line(this.m.l, this.H - 42, this.W - this.m.r, this.H - 42);
      this.rawText(this.m.l, this.H - 36, f, { size: 7.5, color: '#6b7280' });
      const pg = `${i + 1} / ${total}`;
      this.rawText(this.W - this.m.r - this.width(pg, 'F1', 7.5), this.H - 36, pg, { size: 7.5, color: '#6b7280' });
      const deco = this.page.ops;
      this.page = saved;
      p.final = [...pre, ...p.ops, ...deco].join('\n');
    });

    const objects = [];
    const add = (s) => { objects.push(s); return objects.length; };
    const catalogId = add(null);
    const pagesId = add(null);
    const fontIds = {};
    for (const [k, base] of Object.entries(FONTS)) fontIds[k] = add(`<< /Type /Font /Subtype /Type1 /BaseFont /${base} /Encoding /WinAnsiEncoding >>`);
    const d = creationDate || new Date();
    const pdfDate = `D:${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}${String(d.getHours()).padStart(2, '0')}${String(d.getMinutes()).padStart(2, '0')}00`;
    const infoId = add(`<< /Title ${utf16Hex(title)} /Author ${utf16Hex(author)} /Subject ${utf16Hex(subject)} /Keywords ${utf16Hex(keywords)} /Creator ${utf16Hex('ArchiTASC (prototype)')} /Producer ${utf16Hex('ArchiTASC PDF')} /CreationDate (${pdfDate}) >>`);
    const fontRes = Object.entries(fontIds).map(([k, id]) => `/${k} ${id} 0 R`).join(' ');
    const pageIds = [];
    for (const p of this.pages) {
      const stream = zlib.deflateSync(Buffer.from(p.final, 'latin1'));
      const contentId = add({ dict: `<< /Length ${stream.length} /Filter /FlateDecode >>`, stream });
      pageIds.push(add(`<< /Type /Page /Parent ${pagesId} 0 R /MediaBox [0 0 ${this.W} ${this.H}] /Resources << /Font << ${fontRes} >> >> /Contents ${contentId} 0 R >>`));
    }
    objects[catalogId - 1] = `<< /Type /Catalog /Pages ${pagesId} 0 R >>`;
    objects[pagesId - 1] = `<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(' ')}] /Count ${pageIds.length} >>`;

    const chunks = [Buffer.from('%PDF-1.4\n%\xe2\xe3\xcf\xd3\n', 'latin1')];
    let offset = chunks[0].length;
    const offsets = [];
    objects.forEach((o, i) => {
      offsets.push(offset);
      let buf;
      if (typeof o === 'string') buf = Buffer.from(`${i + 1} 0 obj\n${o}\nendobj\n`, 'latin1');
      else buf = Buffer.concat([Buffer.from(`${i + 1} 0 obj\n${o.dict}\nstream\n`, 'latin1'), o.stream, Buffer.from('\nendstream\nendobj\n', 'latin1')]);
      chunks.push(buf);
      offset += buf.length;
    });
    let xref = `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
    for (const o of offsets) xref += `${String(o).padStart(10, '0')} 00000 n \n`;
    xref += `trailer\n<< /Size ${objects.length + 1} /Root ${catalogId} 0 R /Info ${infoId} 0 R >>\nstartxref\n${offset}\n%%EOF\n`;
    chunks.push(Buffer.from(xref, 'latin1'));
    return Buffer.concat(chunks);
  }
}

module.exports = { PdfBuilder };
