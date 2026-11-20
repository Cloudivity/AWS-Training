'use strict';
/**
 * Dépôt de données en mémoire.
 * Chaque enregistrement porte un numéro de révision (_rev) utilisé pour
 * détecter les modifications simultanées (verrouillage optimiste).
 * Cette couche est la seule à remplacer pour passer à une base de données.
 */
const { err, clone, fmtDateTime } = require('../core/util');

const COLLECTIONS = {
  parametres: null,
  personnes: null,
  projets: 'PRJ',
  dats: 'DAT',
  versions: 'VER',
  demandes: 'DEM',
  seances: 'SEA',
  avis: 'AVI',
  remarques: 'REM',
  decisions: 'DEC',
  reserves: 'RES',
  actions: 'ACT',
  fiches: 'FIC',
  publications: 'PUB',
  documents: 'DOC',
  courriels: 'MSG',
  notifications: 'NOT',
  journal: 'LOG',
};

class Store {
  constructor() {
    this.listeners = [];
    this.silent = 0;
    this.reset();
  }

  reset() {
    this.cols = {};
    for (const c of Object.keys(COLLECTIONS)) this.cols[c] = new Map();
    this.seq = {};
  }

  nextId(col) {
    const p = COLLECTIONS[col];
    this.seq[col] = (this.seq[col] || 0) + 1;
    return `${p}-${String(this.seq[col]).padStart(col === 'journal' || col === 'notifications' ? 6 : 4, '0')}`;
  }

  all(col) { return [...this.cols[col].values()]; }
  get(col, id) { return (id && this.cols[col].get(id)) || null; }

  filter(col, pred) {
    const out = [];
    for (const v of this.cols[col].values()) if (pred(v)) out.push(v);
    return out;
  }

  find(col, pred) {
    for (const v of this.cols[col].values()) if (pred(v)) return v;
    return null;
  }

  insert(col, obj, meta = {}) {
    const id = obj.id || this.nextId(col);
    if (this.cols[col].has(id)) throw err.conflict(`L'identifiant ${id} existe déjà.`);
    const now = meta.now ? new Date(meta.now).toISOString() : new Date().toISOString();
    const rec = { ...clone(obj), id, _rev: 1, _cree: now, _creePar: meta.by || null, _maj: now, _majPar: meta.by || null };
    this.cols[col].set(id, rec);
    this.changed();
    return rec;
  }

  /**
   * Applique un patch. Si meta.rev est fourni et diffère de la révision courante,
   * la modification est refusée (conflit signalé avant écrasement).
   */
  update(col, id, patch, meta = {}) {
    const rec = this.get(col, id);
    if (!rec) throw err.notFound();
    if (meta.rev !== undefined && meta.rev !== null && Number(meta.rev) !== rec._rev) {
      const auteur = rec._majPar ? this.get('personnes', rec._majPar) : null;
      throw err.conflict(
        `Modification concurrente détectée : cet élément a été modifié${auteur ? ' par ' + auteur.prenom + ' ' + auteur.nom : ''} le ${fmtDateTime(rec._maj)} depuis votre lecture. Rechargez pour consulter la version actuelle avant d'enregistrer.`,
        { revisionActuelle: rec._rev, revisionLue: Number(meta.rev), modifiePar: rec._majPar, modifieLe: rec._maj },
      );
    }
    const avant = clone(rec);
    for (const [k, v] of Object.entries(patch)) {
      if (k === 'id' || k.startsWith('_')) continue;
      rec[k] = clone(v);
    }
    rec._rev += 1;
    rec._maj = meta.now ? new Date(meta.now).toISOString() : new Date().toISOString();
    rec._majPar = meta.by || rec._majPar;
    this.changed();
    return { avant, apres: rec };
  }

  remove(col, id) {
    const ok = this.cols[col].delete(id);
    if (ok) this.changed();
    return ok;
  }

  snapshot() {
    const collections = {};
    for (const c of Object.keys(COLLECTIONS)) collections[c] = this.all(c);
    return { schemaVersion: 1, seq: { ...this.seq }, collections };
  }

  load(snap) {
    this.reset();
    for (const c of Object.keys(COLLECTIONS)) {
      for (const rec of (snap.collections && snap.collections[c]) || []) this.cols[c].set(rec.id, rec);
    }
    this.seq = { ...(snap.seq || {}) };
    // recalcule les séquences si besoin (fichier édité à la main)
    for (const [c, p] of Object.entries(COLLECTIONS)) {
      if (!p) continue;
      for (const id of this.cols[c].keys()) {
        const m = new RegExp(`^${p}-(\\d+)$`).exec(id);
        if (m) this.seq[c] = Math.max(this.seq[c] || 0, parseInt(m[1], 10));
      }
    }
  }

  onChange(fn) { this.listeners.push(fn); }
  changed() { if (!this.silent) for (const fn of this.listeners) fn(); }
}

module.exports = { Store, COLLECTIONS };
