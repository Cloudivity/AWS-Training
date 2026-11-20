'use strict';
/**
 * Contexte applicatif partagé par les services métier :
 * dépôt, paramètres, horloge, utilisateur courant, journal, notifications.
 */
const { isoDate, err } = require('../core/util');

class App {
  constructor({ store, config }) {
    this.store = store;
    this.config = config;
  }

  get params() {
    return this.store.get('parametres', 'GLOBAL');
  }

  personne(id) {
    return this.store.get('personnes', id);
  }

  nom(id) {
    const p = this.personne(id);
    return p ? `${p.prenom} ${p.nom}` : id ? `(${id})` : '';
  }

  /** Construit le contexte d'une requête (utilisateur + horloge). */
  ctx(userId, now) {
    const user = this.personne(userId);
    if (!user || user.actif === false) throw err.forbidden('Utilisateur inconnu ou inactif.');
    const d = now ? new Date(now) : new Date();
    return { app: this, user, roles: new Set(user.roles || []), now: d, today: isoDate(d) };
  }

  /** Journal d'audit : auteur, rôle, date, ancienne et nouvelle valeur. */
  log(ctx, { projetId = null, datId = null, entite, entiteId, action, libelle, avant, apres, sensible = false }) {
    return this.store.insert('journal', {
      date: ctx.now.toISOString(),
      auteurId: ctx.user.id,
      auteurRoles: [...ctx.roles],
      projetId, datId, entite, entiteId, action, libelle,
      avant: avant === undefined ? null : avant,
      apres: apres === undefined ? null : apres,
      sensible,
    }, { now: ctx.now, by: ctx.user.id });
  }

  notifier(ctx, personneIds, texte, lien, cle) {
    const ids = [...new Set((personneIds || []).filter(Boolean))];
    for (const pid of ids) {
      if (cle && this.store.find('notifications', (n) => n.cle === cle && n.personneId === pid)) continue;
      this.store.insert('notifications', { personneId: pid, date: ctx.now.toISOString(), texte, lien: lien || null, lu: false, cle: cle || null }, { now: ctx.now, by: ctx.user.id });
    }
  }
}

module.exports = { App };
