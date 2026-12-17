'use strict';
/**
 * SF14 — Répétition espacée : intervalles adaptés aux réponses (J1, J3, J7, J14, J30, J60, J120),
 * rappel actif (on répond avant de voir la réponse), QCM corrigés automatiquement.
 * Les cartes générées restent « à vérifier » contre la documentation officielle (SF13).
 */
const { err, assert, id: nouvelId, addDays, isBlank, isoDate, normalize } = require('../core/util');
const points = require('./points');

const INTERVALLES = [1, 3, 7, 14, 30, 60, 120];
const NOTES = { oublie: 0, difficile: 1, correct: 2, facile: 3 };

function getCarte(app, id) {
  const c = app.store.get('cartes', id);
  assert(c, err.notFound('Carte introuvable.'));
  return c;
}

function creerCarte(app, d) {
  assert(!isBlank(d.question) && !isBlank(d.reponse), err.badRequest('Question et réponse sont obligatoires.'));
  const type = ['carte', 'qcm', 'scenario'].includes(d.type) ? d.type : 'carte';
  if (type === 'qcm') assert(Array.isArray(d.choix) && d.choix.length >= 2 && Number.isInteger(d.bonne) && d.bonne >= 0 && d.bonne < d.choix.length, err.badRequest('Un QCM nécessite au moins deux choix et la bonne réponse.'));
  const service = d.serviceId ? app.store.get('services', d.serviceId) : null;
  return app.store.insert('cartes', {
    id: nouvelId('car_'),
    type,
    serviceId: service ? service.id : null,
    domaine: service ? service.domaine : (d.domaine || null),
    dimension: d.dimension || 'principes',
    question: String(d.question).trim(),
    reponse: String(d.reponse).trim(),
    choix: type === 'qcm' ? d.choix.map(String) : [],
    bonne: type === 'qcm' ? d.bonne : null,
    source: d.source || { saisie: true },
    verification: d.verification || { statut: 'a_verifier', date: null, url: service ? service.docUrl : '' },
    revision: { niveau: -1, prochaine: app.aujourdhui(), historique: [] },
    creeLe: app.maintenant().toISOString(),
  });
}

function modifierCarte(app, id, d) {
  const c = getCarte(app, id);
  for (const k of ['question', 'reponse', 'dimension']) if (d[k] !== undefined) c[k] = String(d[k]).trim();
  if (d.choix !== undefined && c.type === 'qcm') c.choix = d.choix.map(String);
  if (d.bonne !== undefined && c.type === 'qcm') c.bonne = Number(d.bonne);
  if (d.question !== undefined || d.reponse !== undefined) {
    if (c.verification && c.verification.statut === 'verifiee') c.verification = { ...c.verification, statut: 'corrigee', date: app.maintenant().toISOString() };
  }
  app.store.changed();
  return c;
}

/** Contrôle d'une réponse technique contre une source officielle (URL de documentation AWS). */
function verifier(app, id, { statut, url }) {
  const c = getCarte(app, id);
  assert(['a_verifier', 'verifiee', 'corrigee'].includes(statut), err.badRequest('Statut de vérification inconnu.'));
  if (statut !== 'a_verifier') assert(/^https:\/\/([a-z0-9-]+\.)*(aws\.amazon\.com|amazon\.com|awsstatic\.com)\//i.test(url || ''), err.badRequest('Indiquez l’adresse de la documentation officielle AWS (https://docs.aws.amazon.com/…) utilisée pour la vérification.'));
  c.verification = { statut, url: url || c.verification.url || '', date: statut === 'a_verifier' ? null : app.maintenant().toISOString() };
  app.store.changed();
  return c;
}

function supprimerCarte(app, id) {
  getCarte(app, id);
  app.store.remove('cartes', id);
}

function aReviser(app, { serviceId, domaine } = {}) {
  const aujourd = app.aujourdhui();
  return app.store.all('cartes').filter((c) => c.revision.prochaine <= aujourd && (!serviceId || c.serviceId === serviceId) && (!domaine || c.domaine === domaine));
}

/** Nouvel état de révision après une réponse. */
function planifier(rev, note, aujourd) {
  let niveau = rev.niveau;
  if (note === 0) niveau = 0;
  else if (note === 1) niveau = Math.max(0, niveau);
  else if (note === 2) niveau = Math.min(INTERVALLES.length - 1, niveau + 1);
  else niveau = Math.min(INTERVALLES.length - 1, niveau + 2);
  let jours = INTERVALLES[Math.max(0, niveau)];
  if (note === 1) jours = Math.max(1, Math.round(jours / 2));
  return { niveau, prochaine: addDays(aujourd, jours), jours };
}

/**
 * Enregistre une réponse. Pour un QCM, `choix` est corrigé automatiquement ;
 * sinon `note` est l'auto-évaluation (oublie, difficile, correct, facile).
 */
function repondre(app, id, { note, choix, reponseDonnee }) {
  const c = getCarte(app, id);
  const aujourd = app.aujourdhui();
  let n;
  let juste;
  if (c.type === 'qcm' && choix !== undefined && choix !== null) {
    juste = Number(choix) === c.bonne;
    n = juste ? NOTES.correct : NOTES.oublie;
  } else {
    assert(note in NOTES, err.badRequest('Réponse attendue : oublie, difficile, correct ou facile.'));
    n = NOTES[note];
    juste = n >= 2;
  }
  const p = planifier(c.revision, n, aujourd);
  c.revision.niveau = p.niveau;
  c.revision.prochaine = p.prochaine;
  c.revision.historique.push({ date: app.maintenant().toISOString(), note: n, juste, reponseDonnee: reponseDonnee ? String(reponseDonnee).slice(0, 500) : undefined });
  require('./cartographie').surRevision(app, c, juste);
  // Une séance de révision rapporte ses points une fois par jour, dès 5 cartes revues.
  const revuesAujourdhui = app.store.all('cartes').reduce((t, x) => t + x.revision.historique.filter((h) => isoDate(h.date) === aujourd).length, 0);
  if (revuesAujourdhui >= 5) points.attribuer(app, 'revision', `${revuesAujourdhui} cartes revues`, `revision:${aujourd}`);
  app.store.changed();
  return { carte: c, juste, prochaineDans: p.jours, bonneReponse: c.type === 'qcm' ? c.choix[c.bonne] : c.reponse };
}

/** Quiz : sélection de questions (QCM en priorité) sur un service, un domaine ou les dernières études. */
function quiz(app, { serviceId, domaine, n = 8 } = {}) {
  let cartes = app.store.all('cartes').filter((c) => (!serviceId || c.serviceId === serviceId) && (!domaine || c.domaine === domaine));
  if (!serviceId && !domaine) {
    const recents = new Set(app.store.all('sessions').slice(-10).flatMap((s) => (s.activite && s.activite.services) || []));
    const ciblees = cartes.filter((c) => recents.has(c.serviceId));
    if (ciblees.length >= 4) cartes = ciblees;
  }
  const tri = (c) => (c.type === 'qcm' ? 0 : 1) + (c.revision.niveau >= 3 ? 2 : 0);
  return cartes.slice().sort((a, b) => tri(a) - tri(b) || String(a.revision.prochaine).localeCompare(String(b.revision.prochaine))).slice(0, n).map(vueCarte);
}

function vueCarte(c) {
  return { ...c, aVerifier: !c.verification || c.verification.statut === 'a_verifier' };
}

function liste(app, { serviceId, q, statut } = {}) {
  const nq = normalize(q || '');
  return app.store.all('cartes')
    .filter((c) => (!serviceId || c.serviceId === serviceId) && (!statut || (c.verification && c.verification.statut === statut)) && (!nq || normalize(`${c.question} ${c.reponse}`).includes(nq)))
    .map(vueCarte);
}

function synthese(app) {
  const cartes = app.store.all('cartes');
  const aujourd = app.aujourdhui();
  return {
    total: cartes.length,
    aReviser: cartes.filter((c) => c.revision.prochaine <= aujourd).length,
    nouvelles: cartes.filter((c) => c.revision.niveau < 0).length,
    ancrees: cartes.filter((c) => c.revision.niveau >= 3).length,
    aVerifier: cartes.filter((c) => !c.verification || c.verification.statut === 'a_verifier').length,
    revueesAujourdhui: cartes.reduce((t, c) => t + c.revision.historique.filter((h) => isoDate(h.date) === aujourd).length, 0),
    intervalles: INTERVALLES,
  };
}

module.exports = { INTERVALLES, NOTES, creerCarte, modifierCarte, verifier, supprimerCarte, aReviser, planifier, repondre, quiz, liste, synthese, vueCarte };
