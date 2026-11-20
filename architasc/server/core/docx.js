'use strict';
/**
 * Extraction du contenu textuel d'un document Word (.docx) :
 * titres, paragraphes et tableaux. Utilisé pour produire le PDF de référence.
 */
const { readZip } = require('./zip');
const { parseXml, elements, element, descendants } = require('./xml');

function runText(el) {
  let s = '';
  for (const c of el.children) {
    if (typeof c !== 'object') continue;
    const n = c.name;
    if (n === 'w:t') s += c.children.filter((x) => typeof x === 'string').join('');
    else if (n === 'w:tab') s += '\t';
    else if (n === 'w:br' || n === 'w:cr') s += '\n';
    else if (n === 'w:drawing' || n === 'w:pict' || n === 'w:object') s += ' [schéma] ';
    else if (n !== 'w:pPr' && n !== 'w:rPr' && n !== 'w:instrText') s += runText(c);
  }
  return s;
}

function paragraph(p) {
  const pPr = element(p, 'w:pPr');
  const style = pPr ? element(pPr, 'w:pStyle')?.attrs['w:val'] || '' : '';
  const m = /(heading|titre|title)\s*(\d)?/i.exec(style);
  let level = 0;
  if (m) level = m[2] ? parseInt(m[2], 10) : 1;
  return { type: 'p', text: runText(p).replace(/[ \t]+/g, ' ').trim(), heading: level, style };
}

function extractDocx(buf) {
  const files = readZip(buf);
  const xml = files.get('word/document.xml');
  if (!xml) throw new Error('Document Word illisible : partie word/document.xml absente.');
  const doc = parseXml(xml.toString('utf8'));
  const body = descendants(doc, 'body')[0];
  const blocks = [];
  const stats = { paragraphes: 0, tableaux: 0, schemas: 0 };
  for (const el of elements(body)) {
    if (el.name === 'w:p') {
      const p = paragraph(el);
      if (p.text) { blocks.push(p); stats.paragraphes++; }
      stats.schemas += descendants(el, 'w:drawing').length + descendants(el, 'w:pict').length;
    } else if (el.name === 'w:tbl') {
      const rows = elements(el, 'w:tr').map((tr) =>
        elements(tr, 'w:tc').map((tc) => elements(tc, 'w:p').map((p) => paragraph(p).text).filter(Boolean).join(' / ')));
      blocks.push({ type: 'table', rows });
      stats.tableaux++;
    }
  }
  return { blocks, stats };
}

module.exports = { extractDocx };
