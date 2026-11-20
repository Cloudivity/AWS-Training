'use strict';
/**
 * Simulation des deux sites SharePoint : les fichiers sont déposés dans
 * data/sharepoint/<zone>/... Un dépôt est idempotent (même clé = même document,
 * fichier remplacé et non dupliqué). Une panne peut être simulée.
 */
const fs = require('fs');
const path = require('path');
const { err, sha256 } = require('../core/util');

const ZONES = { dat: 'site-architecture/dossiers-dat', relectures: 'site-relectures/relectures-historiques', publications: 'site-architecture/dat-publies', comptesRendus: 'site-architecture/comptes-rendus' };

function racine(app) {
  return path.join(app.config.dataDir, 'sharepoint');
}

function nomSur(s) {
  return String(s || 'fichier').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/[^A-Za-z0-9._-]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 120) || 'fichier';
}

/**
 * @param {object} d { zone, dossier, nom, buffer, projetId, type, cle, meta }
 */
function deposer(app, ctx, d) {
  const sp = app.params.sharepoint[d.zone];
  if (app.params.simulation && app.params.simulation.echecSharePoint && d.zone !== 'dat') {
    throw err.unavailable(`Dépôt impossible : la bibliothèque SharePoint « ${sp.bibliotheque} » est indisponible (incident simulé).`);
  }
  const relDir = path.join(ZONES[d.zone], ...String(d.dossier || '').split('/').filter(Boolean).map(nomSur));
  const nom = nomSur(d.nom);
  const rel = path.join(relDir, nom);
  const abs = path.join(racine(app), rel);
  fs.mkdirSync(path.dirname(abs), { recursive: true });
  fs.writeFileSync(abs, d.buffer);
  const empreinte = sha256(d.buffer);
  const url = `${sp.site}/${encodeURIComponent(sp.bibliotheque)}/${[...String(d.dossier || '').split('/').filter(Boolean).map(nomSur), nom].join('/')}`;
  const meta = { now: ctx.now, by: ctx.user.id };
  const existant = app.store.find('documents', (x) => (d.cle && x.cle === d.cle) || x.fichier === rel.split(path.sep).join('/'));
  const rec = {
    cle: d.cle || null, zone: d.zone, nom: d.nom, fichier: rel.split(path.sep).join('/'), url, taille: d.buffer.length,
    sha256: empreinte, projetId: d.projetId || null, type: d.type, meta: d.meta || {}, deposeLe: ctx.now.toISOString(), deposePar: ctx.user.id,
  };
  if (existant) return { document: app.store.update('documents', existant.id, rec, meta).apres, remplace: true };
  return { document: app.store.insert('documents', rec, meta), remplace: false };
}

function lire(app, doc) {
  const abs = path.join(racine(app), doc.fichier);
  if (!fs.existsSync(abs)) throw err.notFound('Fichier absent du dépôt SharePoint simulé.');
  return fs.readFileSync(abs);
}

function purger(app) {
  fs.rmSync(racine(app), { recursive: true, force: true });
}

module.exports = { deposer, lire, purger, nomSur };
