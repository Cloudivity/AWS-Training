'use strict';
/**
 * Habilitations : périmètre de visibilité des projets, accès aux détails
 * restreints (DPO) et droits d'action par rôle.
 * Les mêmes règles s'appliquent aux écrans, recherches, compteurs, exports et liens.
 */
const { err } = require('../core/util');

const VUE_GLOBALE = ['RESP_DEPT', 'SECRETARIAT', 'PRESIDENCE', 'ADMIN'];
const ROLE_METIER_FICHE = { SAM: 'SAM', SBD: 'SSI', DPO: 'DPO', SLR_SLA: 'RESP_SOLUTION' };
const ROLE_EQUIPE_FICHE = { SAM: 'SAM', SBD: 'REFERENT_SSI', DPO: 'DPO', SLR_SLA: 'RESP_SOLUTION' };

const has = (ctx, ...roles) => roles.some((r) => ctx.roles.has(r));

function membresProjet(app, projet) {
  const s = app.store;
  const ids = new Set();
  ids.add(projet.architecteReferentId);
  for (const e of projet.equipe || []) { ids.add(e.personneId); ids.add(e.suppleantId); }
  const dats = s.filter('dats', (d) => d.projetId === projet.id);
  for (const d of dats) ids.add(d.proprietaireId);
  for (const a of s.filter('avis', (x) => x.projetId === projet.id)) ids.add(a.relecteurId);
  for (const r of s.filter('remarques', (x) => x.projetId === projet.id)) { ids.add(r.auteurId); ids.add(r.responsableId); }
  for (const r of s.filter('reserves', (x) => x.projetId === projet.id)) { ids.add(r.responsableId); ids.add(r.autoriteId); }
  for (const a of s.filter('actions', (x) => x.projetId === projet.id)) ids.add(a.responsableId);
  for (const f of s.filter('fiches', (x) => x.projetId === projet.id)) { ids.add(f.proprietaireId); if (f.data) ids.add(f.data.interlocuteurId); }
  ids.delete(null); ids.delete(undefined);
  return ids;
}

function rolesDansProjet(projet, userId) {
  return (projet.equipe || []).filter((e) => e.personneId === userId || e.suppleantId === userId).map((e) => e.role);
}

function peutVoirProjet(ctx, projet) {
  if (!projet) return false;
  if (has(ctx, ...VUE_GLOBALE)) return true;
  return membresProjet(ctx.app, projet).has(ctx.user.id);
}

function projetsVisibles(ctx, { archives = true } = {}) {
  return ctx.app.store.filter('projets', (p) => (archives || p.statut !== 'ARCHIVE') && peutVoirProjet(ctx, p));
}

function exigerVueProjet(ctx, projet) {
  if (!projet) throw err.notFound('Projet introuvable.');
  // Hors périmètre : on répond « introuvable » pour ne pas révéler l'existence du projet.
  if (!peutVoirProjet(ctx, projet)) throw err.notFound('Projet introuvable ou hors de votre périmètre.');
}

function peutVoirDetailDpo(ctx, projet, fiche) {
  if (has(ctx, 'DPO', 'RESP_DEPT')) return true;
  if (projet.architecteReferentId === ctx.user.id) return true;
  const roles = rolesDansProjet(projet, ctx.user.id);
  if (roles.includes('DPO') || roles.includes('ARCHITECTE_SI')) return true;
  if (fiche && fiche.data && fiche.data.interlocuteurId === ctx.user.id) return true;
  if (ctx.app.store.find('dats', (d) => d.projetId === projet.id && d.proprietaireId === ctx.user.id)) return true;
  return false;
}

function peutPiloterProjet(ctx, projet) {
  return has(ctx, 'RESP_DEPT') || projet.architecteReferentId === ctx.user.id;
}

function peutPiloterDat(ctx, projet, dat) {
  return has(ctx, 'RESP_DEPT') || dat.proprietaireId === ctx.user.id || projet.architecteReferentId === ctx.user.id;
}

function peutCreerDat(ctx, projet) {
  return peutPiloterProjet(ctx, projet) || (has(ctx, 'ARCHITECTE') && rolesDansProjet(projet, ctx.user.id).includes('ARCHITECTE_SI'));
}

const peutPlanifier = (ctx) => has(ctx, 'SECRETARIAT', 'RESP_DEPT');

function peutDecider(ctx, seance) {
  if (has(ctx, 'PRESIDENCE')) return true;
  const p = ctx.app.params;
  return !!(p.delegationDecision && seance && (seance.presidentId === ctx.user.id || seance.delegataireId === ctx.user.id));
}

const peutArbitrer = (ctx) => has(ctx, 'PRESIDENCE', 'RESP_DEPT');

function peutRelire(ctx, projet, demande) {
  if (has(ctx, 'RESP_DEPT')) return true;
  if (demande && ctx.app.store.find('avis', (a) => a.demandeId === demande.id && a.relecteurId === ctx.user.id)) return true;
  const roles = rolesDansProjet(projet, ctx.user.id);
  return roles.some((r) => ['PAIR', 'REFERENT_SSI', 'DPO', 'SAM', 'ARCHI_ENTREPRISE', 'PRA', 'POSTE_TRAVAIL'].includes(r));
}

function peutPublier(ctx, projet, dat) {
  return has(ctx, 'SECRETARIAT', 'RESP_DEPT') || peutPiloterDat(ctx, projet, dat);
}

function peutEditerFiche(ctx, projet, fiche) {
  if (fiche.type === 'DPO' && !peutVoirDetailDpo(ctx, projet, fiche)) return false;
  if (has(ctx, 'RESP_DEPT') || peutPiloterProjet(ctx, projet)) return true;
  if (fiche.proprietaireId === ctx.user.id) return true;
  if (ctx.app.store.find('dats', (d) => d.projetId === projet.id && d.proprietaireId === ctx.user.id)) return true;
  const roles = rolesDansProjet(projet, ctx.user.id);
  return roles.includes(ROLE_EQUIPE_FICHE[fiche.type]) || (has(ctx, ROLE_METIER_FICHE[fiche.type]) && peutVoirProjet(ctx, projet));
}

/** Le référent métier peut terminer la fiche ou demander un complément. */
function estReferentMetier(ctx, projet, fiche) {
  if (has(ctx, 'RESP_DEPT')) return true;
  const roles = rolesDansProjet(projet, ctx.user.id);
  return roles.includes(ROLE_EQUIPE_FICHE[fiche.type]) || has(ctx, ROLE_METIER_FICHE[fiche.type]);
}

const MATRICE = [
  { role: 'RESP_DEPT', droits: ['Voit tout le portefeuille', 'Crée / archive les projets', 'Affecte et réaffecte architectes et DAT', 'Arbitre les remarques', 'Accès au détail DPO'] },
  { role: 'ARCHITECTE', droits: ['Voit les projets dont il est membre', 'Pilote ses DAT (avancement, versions, demandes)', 'Répond aux remarques', 'Publie ses DAT validés', 'Accès au détail DPO de ses projets'] },
  { role: 'PAIR', droits: ['Voit les projets où son avis est attendu', 'Saisit remarques et avis « Sans remarque »', 'Accepte ou rouvre les réponses'] },
  { role: 'SSI', droits: ['Instruit les fiches SBD', 'Maintient le questionnaire SBD', 'Relit les DAT de son périmètre'] },
  { role: 'DPO', droits: ['Instruit les fiches DPO', 'Attribue la référence DPO', 'Seul (avec architectes et responsable) à voir le détail DPO'] },
  { role: 'SAM', droits: ['Instruit les fiches SAM'] },
  { role: 'CDP', droits: ['Consulte les projets autorisés', 'Renseigne les actions attribuées', 'Ne voit pas le détail DPO'] },
  { role: 'RESP_SOLUTION', droits: ['Consulte les projets autorisés', 'Renseigne les actions et la fiche SLR/SLA'] },
  { role: 'SECRETARIAT', droits: ['Planifie les séances et l’ordre du jour', 'Tient la séance', 'Prépare, publie et diffuse les CR', 'Publie les DAT validés'] },
  { role: 'PRESIDENCE', droits: ['Entérine les décisions', 'Vise les comptes rendus', 'Arbitre les remarques', 'Lève les réserves dont il est l’autorité'] },
  { role: 'ADMIN', droits: ['Maintient référentiels, paramètres et modèles', 'Annuaire', 'Reprise des données Excel', 'Sauvegarde / restauration'] },
];

module.exports = {
  VUE_GLOBALE, has, membresProjet, rolesDansProjet, peutVoirProjet, projetsVisibles, exigerVueProjet, peutVoirDetailDpo,
  peutPiloterProjet, peutPiloterDat, peutCreerDat, peutPlanifier, peutDecider, peutArbitrer, peutRelire, peutPublier,
  peutEditerFiche, estReferentMetier, MATRICE, ROLE_EQUIPE_FICHE,
};
