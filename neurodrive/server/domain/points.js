'use strict';
/**
 * SF08 — Renforcement positif. Points facultatifs et configurables.
 * Règle intangible : aucun point n'est retiré et rien n'est remis à zéro après une interruption.
 */
const { isoDate, lundi } = require('../core/util');
const { LIBELLES_POINTS } = require('./referentiel');

/** Attribue des points (si activés). `cle` évite un double comptage du même fait. */
function attribuer(app, action, detail = '', cle = null) {
  const p = app.params();
  if (!p.points || !p.points.actifs) return null;
  const valeur = Number((p.points.bareme || {})[action] || 0);
  if (!(valeur > 0)) return null;
  if (cle && app.store.all('points').some((e) => e.cle === cle)) return null;
  return app.store.insert('points', { date: app.maintenant().toISOString(), action, points: valeur, libelle: LIBELLES_POINTS[action] || action, detail, cle });
}

function synthese(app) {
  const evts = app.store.all('points');
  const debutSemaine = lundi(app.aujourdhui());
  const total = evts.reduce((s, e) => s + e.points, 0);
  const semaine = evts.filter((e) => isoDate(e.date) >= debutSemaine).reduce((s, e) => s + e.points, 0);
  const parAction = {};
  for (const e of evts) {
    parAction[e.action] = parAction[e.action] || { action: e.action, libelle: e.libelle, nombre: 0, points: 0 };
    parAction[e.action].nombre += 1;
    parAction[e.action].points += e.points;
  }
  return {
    actifs: !!(app.params().points || {}).actifs,
    total,
    semaine,
    parAction: Object.values(parAction).sort((a, b) => b.points - a.points),
    derniers: [...evts].sort((a, b) => (a.date < b.date ? 1 : a.date > b.date ? -1 : 0)).slice(0, 12),
  };
}

module.exports = { attribuer, synthese };
