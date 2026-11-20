'use strict';
/**
 * Adaptateurs de persistance du dépôt en mémoire :
 *  - memoire : aucune écriture (données perdues à l'arrêt),
 *  - xml     : instantané complet dans un fichier XML lisible (défaut),
 *  - xlsx    : instantané dans un classeur Excel (un onglet par collection).
 */
const fs = require('fs');
const path = require('path');
const { parseXml, escapeXml, elements, textOf } = require('../core/xml');
const { writeXlsx, readXlsx } = require('../core/xlsx');
const { COLLECTIONS } = require('./store');

function writeAtomic(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = `${file}.tmp`;
  fs.writeFileSync(tmp, data);
  if (fs.existsSync(file)) {
    try { fs.copyFileSync(file, `${file}.bak`); } catch { /* sauvegarde facultative */ }
  }
  fs.renameSync(tmp, file);
}

/* ---------- XML ---------- */

function valueXml(tag, name, v, ind) {
  const nAttr = name !== null ? ` n="${escapeXml(name)}"` : '';
  if (v === null || v === undefined) return `${ind}<${tag}${nAttr} t="null"/>`;
  if (typeof v === 'number') return `${ind}<${tag}${nAttr} t="number">${v}</${tag}>`;
  if (typeof v === 'boolean') return `${ind}<${tag}${nAttr} t="boolean">${v}</${tag}>`;
  if (Array.isArray(v)) {
    if (!v.length) return `${ind}<${tag}${nAttr} t="array"/>`;
    return `${ind}<${tag}${nAttr} t="array">\n${v.map((x) => valueXml('i', null, x, ind + '  ')).join('\n')}\n${ind}</${tag}>`;
  }
  if (typeof v === 'object') {
    const entries = Object.entries(v).filter(([, x]) => x !== undefined);
    if (!entries.length) return `${ind}<${tag}${nAttr} t="object"/>`;
    return `${ind}<${tag}${nAttr} t="object">\n${entries.map(([k, x]) => valueXml('f', k, x, ind + '  ')).join('\n')}\n${ind}</${tag}>`;
  }
  return `${ind}<${tag}${nAttr}>${escapeXml(v)}</${tag}>`;
}

function toXml(snap) {
  const out = ['<?xml version="1.0" encoding="UTF-8"?>'];
  out.push(`<architasc schemaVersion="${snap.schemaVersion}" savedAt="${new Date().toISOString()}">`);
  out.push('  <!-- Base de données du prototype ArchiTASC. Fichier régénéré à chaque modification. -->');
  out.push('  <sequences>');
  for (const [k, v] of Object.entries(snap.seq)) out.push(`    <seq collection="${escapeXml(k)}" value="${v}"/>`);
  out.push('  </sequences>');
  for (const [c, items] of Object.entries(snap.collections)) {
    out.push(`  <collection name="${c}" count="${items.length}">`);
    for (const rec of items) {
      out.push(`    <record id="${escapeXml(rec.id)}">`);
      for (const [k, v] of Object.entries(rec)) {
        if (k === 'id' || v === undefined) continue;
        out.push(valueXml('f', k, v, '      '));
      }
      out.push('    </record>');
    }
    out.push('  </collection>');
  }
  out.push('</architasc>');
  return out.join('\n') + '\n';
}

function xmlValue(el) {
  const t = el.attrs.t;
  if (t === 'null') return null;
  if (t === 'number') return Number(textOf(el));
  if (t === 'boolean') return textOf(el).trim() === 'true';
  if (t === 'array') return elements(el, 'i').map(xmlValue);
  if (t === 'object') {
    const o = {};
    for (const f of elements(el, 'f')) o[f.attrs.n] = xmlValue(f);
    return o;
  }
  return textOf(el);
}

function fromXml(str) {
  const root = parseXml(str);
  if (!root || root.name !== 'architasc') throw new Error('Fichier XML non reconnu (élément racine <architasc> attendu).');
  const seq = {};
  for (const s of elements(elements(root, 'sequences')[0] || { children: [] }, 'seq')) seq[s.attrs.collection] = Number(s.attrs.value);
  const collections = {};
  for (const c of elements(root, 'collection')) {
    collections[c.attrs.name] = elements(c, 'record').map((r) => {
      const rec = { id: r.attrs.id };
      for (const f of elements(r, 'f')) rec[f.attrs.n] = xmlValue(f);
      return rec;
    });
  }
  return { schemaVersion: Number(root.attrs.schemaVersion || 1), seq, collections };
}

/* ---------- XLSX ---------- */

function toXlsx(snap) {
  const sheets = [{ name: '_meta', data: [['clé', 'valeur'], ['schemaVersion', snap.schemaVersion], ['savedAt', new Date().toISOString()], ['seq', JSON.stringify(snap.seq)]] }];
  for (const [c, items] of Object.entries(snap.collections)) {
    const keys = ['id'];
    const json = new Set();
    for (const rec of items) for (const [k, v] of Object.entries(rec)) {
      if (!keys.includes(k)) keys.push(k);
      if (v !== null && typeof v === 'object') json.add(k);
    }
    const header = keys.map((k) => (json.has(k) ? `${k}#json` : k));
    const rows = items.map((rec) => keys.map((k) => {
      const v = rec[k];
      if (json.has(k)) return v === undefined ? '' : JSON.stringify(v);
      return v === null || v === undefined ? '' : v;
    }));
    sheets.push({ name: c, data: [header, ...rows] });
  }
  return writeXlsx(sheets, { title: 'Base ArchiTASC' });
}

function fromXlsx(buf) {
  const sheets = readXlsx(buf);
  const meta = sheets.find((s) => s.name === '_meta');
  const seq = meta ? JSON.parse((meta.rows.find((r) => r[0] === 'seq') || [])[1] || '{}') : {};
  const collections = {};
  for (const s of sheets) {
    if (s.name === '_meta' || !(s.name in COLLECTIONS)) continue;
    const [header = [], ...rows] = s.rows;
    collections[s.name] = rows.filter((r) => r && r[0]).map((r) => {
      const rec = {};
      header.forEach((h, i) => {
        if (!h) return;
        const v = r[i];
        if (String(h).endsWith('#json')) { if (v !== undefined && v !== '') rec[h.slice(0, -5)] = JSON.parse(v); }
        else if (v !== undefined && v !== '') rec[h] = v;
      });
      return rec;
    });
  }
  return { schemaVersion: 1, seq, collections };
}

function createPersistence(kind, file) {
  if (kind === 'memoire') return { kind, file: null, load: () => null, save: () => {} };
  if (kind === 'xlsx') {
    return {
      kind, file,
      load: () => (fs.existsSync(file) ? fromXlsx(fs.readFileSync(file)) : null),
      save: (snap) => writeAtomic(file, toXlsx(snap)),
    };
  }
  return {
    kind: 'xml', file,
    load: () => (fs.existsSync(file) ? fromXml(fs.readFileSync(file, 'utf8')) : null),
    save: (snap) => writeAtomic(file, toXml(snap)),
  };
}

module.exports = { createPersistence, toXml, fromXml, toXlsx, fromXlsx };
