'use strict';
/**
 * Administration : paramètres de gouvernance, annuaire, journal, boîte d'envoi,
 * notifications, sauvegarde / restauration de la base.
 */
const { err, assert, isBlank, normalize, clone } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const Courriel = require('../services/courriel');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });

const PARAMS_MODIFIABLES = [
  'organisation', 'boiteTasc', 'urlApplication', 'typesDat', 'parcours', 'regleRemarqueBloquante', 'avisObligatoires', 'reglePublicationReserve',
  'delegationDecision', 'destinataires', 'dureesParDefaut', 'lieuParDefaut', 'champsObligatoires', 'referenceDpoExigee', 'sourceReferenceDpo',
  'sharepoint', 'protectionPdf', 'domainesRelecture', 'entites', 'phases', 'simulation',
];

function lireParametres(app) {
  return clone(app.params);
}

function majParametres(app, ctx, b) {
  const simulationSeule = Object.keys(b).filter((k) => k !== '_rev').every((k) => k === 'simulation');
  assert(H.has(ctx, 'ADMIN') || (simulationSeule && H.has(ctx, 'RESP_DEPT')), err.forbidden("Les paramètres et référentiels sont maintenus par l'administrateur."));
  const p = app.params;
  const patch = {};
  for (const k of PARAMS_MODIFIABLES) if (b[k] !== undefined && JSON.stringify(b[k]) !== JSON.stringify(p[k])) patch[k] = b[k];
  if (patch.regleRemarqueBloquante) assert(['EMPECHE', 'AVERTIT'].includes(patch.regleRemarqueBloquante), err.badRequest('Règle invalide.'));
  if (patch.reglePublicationReserve) assert(['IMMEDIATE', 'APRES_LEVEE'].includes(patch.reglePublicationReserve), err.badRequest('Règle invalide.'));
  if (patch.parcours) for (const t of R.TYPES_DAT) {
    const x = patch.parcours[t];
    assert(x && x.seuilPreTasc >= 0 && x.seuilPreTasc <= 100 && x.seuilTasc >= 0 && x.seuilTasc <= 100, err.badRequest(`Seuils invalides pour le type ${t}.`));
  }
  if (!Object.keys(patch).length) return lireParametres(app);
  const { avant } = app.store.update('parametres', 'GLOBAL', patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { entite: 'parametres', entiteId: 'GLOBAL', action: 'PARAMETRES', libelle: `Paramètres modifiés : ${Object.keys(patch).join(', ')}`, avant: Object.fromEntries(Object.keys(patch).map((k) => [k, avant[k]])), apres: patch, sensible: true });
  return lireParametres(app);
}

/* ---------------------------------------------------------------- Annuaire */

function personneVue(p) {
  return { id: p.id, prenom: p.prenom, nom: p.nom, nomComplet: `${p.prenom} ${p.nom}`, email: p.email, telephone: p.telephone || '', entite: p.entite || '', fonction: p.fonction || '', roles: p.roles || [], actif: p.actif !== false, _rev: p._rev };
}

function listerPersonnes(app, ctx, q = {}) {
  let l = app.store.all('personnes');
  if (!q.inactifs) l = l.filter((p) => p.actif !== false);
  if (q.role) l = l.filter((p) => (p.roles || []).includes(q.role));
  if (q.texte) { const t = normalize(q.texte); l = l.filter((p) => normalize(`${p.prenom} ${p.nom} ${p.email}`).includes(t)); }
  return l.sort((a, b) => `${a.nom}${a.prenom}`.localeCompare(`${b.nom}${b.prenom}`)).map(personneVue);
}

function enregistrerPersonne(app, ctx, id, b) {
  assert(H.has(ctx, 'ADMIN'), err.forbidden("L'annuaire est maintenu par l'administrateur."));
  assert(!isBlank(b.prenom) && !isBlank(b.nom) && !isBlank(b.email), err.badRequest('Prénom, nom et e-mail sont obligatoires.'));
  const roles = (b.roles || []).filter((r) => R.ROLES[r]);
  const doublon = app.store.find('personnes', (p) => normalize(p.email) === normalize(b.email) && p.id !== id);
  assert(!doublon, err.conflict(`L'e-mail ${b.email} est déjà utilisé.`));
  const data = { prenom: b.prenom.trim(), nom: b.nom.trim(), email: b.email.trim(), telephone: b.telephone || '', entite: b.entite || '', fonction: b.fonction || '', roles, actif: b.actif !== false };
  if (id) {
    const { avant, apres } = app.store.update('personnes', id, data, { ...meta(ctx), rev: b._rev });
    app.log(ctx, { entite: 'personne', entiteId: id, action: 'ANNUAIRE', libelle: `Annuaire : ${data.prenom} ${data.nom} modifié(e)`, avant: { roles: avant.roles, actif: avant.actif }, apres: { roles, actif: data.actif }, sensible: JSON.stringify(avant.roles) !== JSON.stringify(roles) });
    return personneVue(apres);
  }
  const base = normalize(`${data.prenom[0]}${data.nom}`).replace(/[^a-z]/g, '');
  let nid = base;
  let k = 2;
  while (app.store.get('personnes', nid)) nid = `${base}${k++}`;
  const p = app.store.insert('personnes', { id: nid, ...data }, meta(ctx));
  app.log(ctx, { entite: 'personne', entiteId: nid, action: 'ANNUAIRE', libelle: `Annuaire : ${data.prenom} ${data.nom} ajouté(e)`, apres: { roles }, sensible: true });
  return personneVue(p);
}

/* ------------------------------------------------- Journal, courriels, notifications */

function journal(app, ctx, q = {}) {
  const global = H.has(ctx, ...H.VUE_GLOBALE);
  const vis = new Map(H.projetsVisibles(ctx).map((p) => [p.id, p]));
  let l = app.store.filter('journal', (j) => (j.projetId ? vis.has(j.projetId) : global));
  if (q.projetId) l = l.filter((j) => j.projetId === q.projetId);
  if (q.sensible) l = l.filter((j) => j.sensible);
  if (q.auteur) l = l.filter((j) => j.auteurId === q.auteur);
  if (q.texte) { const t = normalize(q.texte); l = l.filter((j) => normalize(`${j.libelle} ${j.action} ${j.entiteId}`).includes(t)); }
  l.sort((a, b) => b.date.localeCompare(a.date) || b.id.localeCompare(a.id));
  const total = l.length;
  return {
    total,
    entrees: l.slice(0, Number(q.limite) || 300).map((j) => {
      const masquer = j.entite === 'fiche-dpo' && !(j.projetId && H.peutVoirDetailDpo(ctx, vis.get(j.projetId)));
      return { id: j.id, date: j.date, auteur: app.nom(j.auteurId), roles: (j.auteurRoles || []).map((r) => R.ROLES[r] || r).join(', '), projetId: j.projetId, datId: j.datId, entite: j.entite, entiteId: j.entiteId, action: j.action, libelle: j.libelle, avant: masquer ? { detail: 'Accès restreint' } : j.avant, apres: masquer ? { detail: 'Accès restreint' } : j.apres, sensible: j.sensible };
    }),
  };
}

function courriels(app, ctx, q = {}) {
  const global = H.has(ctx, ...H.VUE_GLOBALE);
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  const me = ctx.user.id;
  let l = app.store.filter('courriels', (c) => global || (c.projetId && vis.has(c.projetId)) || [...(c.a || []), ...(c.cc || []), ...(c.informes || [])].some((d) => d.personneId === me) || c.expediteurId === me);
  if (q.statut) l = l.filter((c) => c.statut === q.statut);
  if (q.mes) l = l.filter((c) => [...(c.a || []), ...(c.cc || []), ...(c.informes || [])].some((d) => d.personneId === me));
  return l.sort((a, b) => (b.dateEnvoi || b.dateTentative || '').localeCompare(a.dateEnvoi || a.dateTentative || '')).map((c) => Courriel.resume(app, c));
}

function courriel(app, ctx, id) {
  const c = app.store.get('courriels', id);
  assert(c, err.notFound());
  const liste = courriels(app, ctx);
  assert(liste.some((x) => x.id === id), err.notFound('Courriel introuvable ou hors de votre périmètre.'));
  return { ...c, expediteur: app.nom(c.expediteurId) };
}

function notifications(app, ctx) {
  const l = app.store.filter('notifications', (n) => n.personneId === ctx.user.id).sort((a, b) => b.date.localeCompare(a.date));
  return { nonLues: l.filter((n) => !n.lu).length, items: l.slice(0, 60) };
}

function marquerLues(app, ctx, b = {}) {
  for (const n of app.store.filter('notifications', (x) => x.personneId === ctx.user.id && !x.lu && (!b.ids || b.ids.includes(x.id)))) {
    app.store.update('notifications', n.id, { lu: true }, meta(ctx));
  }
  return notifications(app, ctx);
}

module.exports = { lireParametres, majParametres, listerPersonnes, enregistrerPersonne, personneVue, journal, courriels, courriel, notifications, marquerLues };
