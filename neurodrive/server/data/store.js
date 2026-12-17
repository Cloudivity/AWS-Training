'use strict';
/**
 * Dépôt en mémoire : collections d'objets identifiés + singletons (paramètres).
 * Toute modification déclenche une sauvegarde différée (voir app.js).
 */
const { id: nouvelId, clone } = require('../core/util');

class Store {
  constructor() {
    this.data = {};
    this.listeners = [];
    this.silent = 0;
  }

  onChange(fn) { this.listeners.push(fn); }

  changed() {
    if (this.silent) return;
    for (const fn of this.listeners) fn();
  }

  coll(nom) {
    if (!Array.isArray(this.data[nom])) this.data[nom] = [];
    return this.data[nom];
  }

  all(nom) { return this.coll(nom); }

  get(nom, id) { return this.coll(nom).find((x) => x.id === id) || null; }

  insert(nom, obj) {
    const o = { ...obj };
    if (!o.id) o.id = nouvelId(nom.slice(0, 3) + '_');
    this.coll(nom).push(o);
    this.changed();
    return o;
  }

  update(nom, id, patch) {
    const o = this.get(nom, id);
    if (!o) return null;
    Object.assign(o, patch);
    this.changed();
    return o;
  }

  remove(nom, id) {
    const c = this.coll(nom);
    const i = c.findIndex((x) => x.id === id);
    if (i < 0) return false;
    c.splice(i, 1);
    this.changed();
    return true;
  }

  removeWhere(nom, pred) {
    const c = this.coll(nom);
    const avant = c.length;
    this.data[nom] = c.filter((x) => !pred(x));
    if (this.data[nom].length !== avant) this.changed();
  }

  singleton(nom) { return this.data[`$${nom}`] || null; }

  setSingleton(nom, valeur) {
    this.data[`$${nom}`] = valeur;
    this.changed();
    return valeur;
  }

  snapshot() { return clone({ schema: 1, data: this.data }); }

  load(snap) {
    if (!snap || typeof snap.data !== 'object') throw new Error('Instantané de données invalide.');
    this.data = clone(snap.data);
  }

  reset() { this.data = {}; }
}

module.exports = { Store };
