'use strict';
/**
 * Données : export (JSON lisible), import, suppression complète. Fonctionnement hors connexion :
 * tout est local ; seul l'assistant IA facultatif utilise le réseau.
 */
const { err, assert, clone } = require('../core/util');

const COLLECTIONS = ['objectifs', 'formations', 'labs', 'sessions', 'checkins', 'activations', 'points', 'services', 'cartes', 'fiches', 'journal', 'rappels', 'messages'];

/** Export complet ; la clé de l'assistant IA n'est jamais exportée. */
function exporter(app, version) {
  const snap = app.store.snapshot();
  const data = clone(snap.data);
  if (data.$parametres && data.$parametres.coach && data.$parametres.coach.ia) data.$parametres.coach.ia.cle = '';
  delete data.technique;
  return {
    application: 'NeuroDrive',
    version,
    exporteLe: app.maintenant().toISOString(),
    schema: snap.schema,
    resume: Object.fromEntries(COLLECTIONS.map((c) => [c, (data[c] || []).length])),
    data,
  };
}

function valider(contenu) {
  assert(contenu && typeof contenu === 'object', err.badRequest('Fichier d’export invalide.'));
  assert(contenu.application === 'NeuroDrive' && contenu.data && typeof contenu.data === 'object', err.badRequest('Ce fichier n’est pas un export NeuroDrive.'));
  for (const c of COLLECTIONS) assert(contenu.data[c] === undefined || Array.isArray(contenu.data[c]), err.badRequest(`Export invalide : collection « ${c} » mal formée.`));
}

/** Remplace les données par celles d'un export (la clé IA en place est conservée). */
function importer(app, contenu) {
  valider(contenu);
  const cle = (((app.store.singleton('parametres') || {}).coach || {}).ia || {}).cle || '';
  app.store.load({ schema: contenu.schema || 1, data: contenu.data });
  const p = app.paramsComplets();
  if (cle && !p.coach.ia.cle) p.coach.ia.cle = cle;
  p.premierLancement = false;
  app.store.changed();
  return { importe: Object.fromEntries(COLLECTIONS.map((c) => [c, (contenu.data[c] || []).length])) };
}

module.exports = { exporter, importer, valider, COLLECTIONS };
