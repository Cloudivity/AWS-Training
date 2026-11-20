'use strict';
/**
 * Chapitre 2 (étapes 6 et 7) : décisions TASC, ajournements, réserves et leur levée.
 */
const { err, assert, isBlank, addDays, clone, fmtDate } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });
const lazy = { demandes: () => require('./demandes'), relecture: () => require('./relecture'), publications: () => require('./publications'), fiches: () => require('./fiches') };

/** Instantané de ce qui a été effectivement présenté (fiches, avis, remarques). */
function instantane(app, projet, dat, controle) {
  const s = app.store;
  const fiches = s.filter('fiches', (f) => f.projetId === projet.id).map((f) => ({
    id: f.id, type: f.type, libelleType: R.TYPES_FICHE[f.type], statut: f.statut, libelleStatut: R.STATUTS_FICHE[f.statut], motifNA: f.motifNA || '',
    proprietaire: app.nom(f.proprietaireId), echeance: f.echeance, data: clone(f.data || {}), dateMaj: f._maj,
  }));
  const rems = s.filter('remarques', (r) => r.datId === dat.id);
  return {
    date: new Date().toISOString(),
    fiches,
    remarques: {
      total: rems.length,
      ouvertes: rems.filter((r) => R.REMARQUES_OUVERTES.includes(r.statut)).length,
      bloquantesOuvertes: rems.filter((r) => r.bloquant && R.REMARQUES_OUVERTES.includes(r.statut)).length,
      acceptees: rems.filter((r) => r.statut === 'ACCEPTEE').length,
      ecartees: rems.filter((r) => r.statut === 'ECARTEE').map((r) => ({ id: r.id, texte: r.texte, arbitrage: r.arbitrage && r.arbitrage.motif })),
    },
    avis: controle.avis.map((a) => ({ relecteur: a.relecteur && a.relecteur.nom, role: a.libelleRole, statut: a.libelleStatut })),
    controle: controle.motifs,
    avancement: dat.avancement,
  };
}

function enregistrerDecision(app, ctx, demandeId, b) {
  const s = app.store;
  const D = lazy.demandes();
  const { d, dat, projet } = D.exigerDemande(app, ctx, demandeId);
  assert(d.typeComite === 'TASC', err.rule('Les décisions sont rendues en TASC.'));
  assert(d.statut === 'CONFIRMEE' && d.seanceId, err.rule("Le dossier doit être inscrit à l'ordre du jour d'une séance."));
  const se = s.get('seances', d.seanceId);
  assert(se.statut === 'PLANIFIEE', err.rule('La séance est close ou annulée.'));
  assert(H.peutDecider(ctx, se), err.forbidden('Seule la présidence ou son délégataire désigné entérine une décision.'));
  assert(R.ISSUES[b.issue], err.badRequest('Issue invalide : Validé, Validé avec réserve ou Non validé.'));
  const controle = lazy.relecture().controlePresentation(app, dat, d.versionId);
  const bloquants = controle.motifs.filter((m) => m.niveau === 'BLOQUANT');
  assert(!bloquants.length, err.rule(`Présentation impossible selon la règle retenue : ${bloquants.map((m) => m.message).join(' ')}`, { controle }));
  if (b.issue !== 'VALIDE') assert(!isBlank(b.motifs), err.badRequest(b.issue === 'NON_VALIDE' ? 'Les motifs de non-validation sont obligatoires.' : 'Motivez la validation avec réserve.'));
  const reserves = b.issue === 'VALIDE_RESERVE' ? (b.reserves || []) : [];
  if (b.issue === 'VALIDE_RESERVE') {
    assert(reserves.length, err.badRequest('Saisissez au moins une réserve.'));
    for (const r of reserves) {
      assert(!isBlank(r.libelle), err.badRequest('Chaque réserve porte un libellé.'));
      assert(app.personne(r.responsableId), err.badRequest(`Responsable manquant pour la réserve « ${r.libelle} ».`));
      assert(!isBlank(r.echeance), err.badRequest(`Échéance manquante pour la réserve « ${r.libelle} ».`));
      assert(app.personne(r.autoriteId), err.badRequest(`Autorité de levée manquante pour la réserve « ${r.libelle} ».`));
    }
  }
  const qualite = H.has(ctx, 'PRESIDENCE') ? (se.presidentId === ctx.user.id ? 'Président de séance' : 'Présidence') : 'Délégataire';
  const dec = s.insert('decisions', {
    demandeId, seanceId: se.id, projetId: projet.id, datId: dat.id, versionId: d.versionId, issue: b.issue, motifs: b.motifs || '', suite: b.suite || '',
    date: se.date, enregistreLe: ctx.now.toISOString(), decideurId: ctx.user.id, qualiteDecideur: qualite, snapshot: instantane(app, projet, dat, controle),
  }, meta(ctx));
  for (const r of reserves) {
    s.insert('reserves', {
      decisionId: dec.id, projetId: projet.id, datId: dat.id, libelle: r.libelle.trim(), responsableId: r.responsableId, echeance: r.echeance, autoriteId: r.autoriteId,
      statut: 'OUVERTE', preuves: [], historique: [{ date: ctx.now.toISOString(), par: ctx.user.id, action: 'OUVERTURE', detail: '' }], leveeLe: null, leveePar: null,
    }, meta(ctx));
    app.notifier(ctx, [r.responsableId], `Réserve à lever (${projet.id}) : ${r.libelle} — échéance ${fmtDate(r.echeance)}`, `#/dats/${dat.id}?onglet=decisions`);
  }
  s.update('demandes', demandeId, { statut: 'EXAMINEE', decisionId: dec.id, dateEffective: se.date, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'DECISION', detail: R.ISSUES[b.issue] }] }, meta(ctx));
  const statutVersion = { VALIDE: 'VALIDEE', VALIDE_RESERVE: 'VALIDEE_RESERVE', NON_VALIDE: 'NON_VALIDEE' }[b.issue];
  s.update('versions', d.versionId, { statut: statutVersion }, meta(ctx));
  s.update('dats', dat.id, { derniereDecisionId: dec.id }, meta(ctx));
  D.recalculerEtape(app, ctx, dat.id);
  const v = s.get('versions', d.versionId);
  if (b.issue !== 'NON_VALIDE') lazy.publications().creerPublication(app, ctx, dec);
  else {
    require('./seances').creerAction(app, ctx, {
      projetId: projet.id, datId: dat.id, seanceId: se.id, libelle: `Préparer un nouveau passage du ${P.libType(app, dat.type)} sur une version corrigée (suite à la non-validation de ${v.numero})`,
      responsableId: dat.proprietaireId, echeance: b.echeanceNouveauPassage || addDays(se.date, 45), origine: 'Décision TASC',
    });
  }
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'decision', entiteId: dec.id, action: 'DECISION', libelle: `Décision TASC du ${fmtDate(se.date)} : ${R.ISSUES[b.issue]} (${P.libType(app, dat.type)} ${v.numero})`, apres: { issue: b.issue, motifs: b.motifs || '', reserves: reserves.length, decideur: app.nom(ctx.user.id), qualite }, sensible: true });
  const cdp = (projet.equipe || []).filter((e) => e.role === 'CHEF_PROJET').map((e) => e.personneId);
  app.notifier(ctx, [dat.proprietaireId, ...cdp], `Décision TASC — ${projet.intitule} (${P.libType(app, dat.type)} ${v.numero}) : ${R.ISSUES[b.issue]}`, `#/dats/${dat.id}?onglet=decisions`);
  return vueDecision(app, ctx, dec);
}

/** Dossier ajourné : aucune décision, motif et suite à donner. */
function ajourner(app, ctx, demandeId, b) {
  const s = app.store;
  const D = lazy.demandes();
  const { d, dat, projet } = D.exigerDemande(app, ctx, demandeId);
  assert(d.typeComite === 'TASC' && d.statut === 'CONFIRMEE', err.rule('Seul un dossier inscrit en TASC peut être ajourné.'));
  const se = s.get('seances', d.seanceId);
  assert(H.peutDecider(ctx, se) || H.peutPlanifier(ctx), err.forbidden());
  assert(!isBlank(b.motif) && !isBlank(b.suite), err.badRequest("L'ajournement exige un motif et une suite à donner."));
  const ajournement = { motif: b.motif, suite: b.suite, date: se.date, par: ctx.user.id, seanceId: se.id };
  s.update('demandes', demandeId, { statut: 'AJOURNEE', ajournement, dateEffective: se.date, ordre: d.ordre, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'AJOURNEMENT', detail: b.motif }] }, meta(ctx));
  D.recalculerEtape(app, ctx, dat.id);
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: demandeId, action: 'AJOURNEMENT', libelle: `Dossier ajourné en TASC du ${fmtDate(se.date)} (sans décision)`, apres: ajournement, sensible: true });
  app.notifier(ctx, [dat.proprietaireId], `Dossier ajourné (${projet.id}) : ${b.motif}`, `#/dats/${dat.id}?onglet=passages`);
  return D.vueDemande(app, ctx, s.get('demandes', demandeId));
}

/* ----------------------------------------------------------------- Réserves */

function exigerReserve(app, ctx, id) {
  const r = app.store.get('reserves', id);
  assert(r, err.notFound('Réserve introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, r.datId);
  return { r, dat, projet };
}

function soumettrePreuve(app, ctx, id, b) {
  const { r, dat, projet } = exigerReserve(app, ctx, id);
  assert(r.responsableId === ctx.user.id || H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul le responsable de la réserve soumet la preuve.'));
  assert(r.statut === 'OUVERTE', err.rule('La réserve n’attend pas de preuve.'));
  assert(!isBlank(b.texte) || !isBlank(b.lien), err.badRequest('Décrivez la preuve ou joignez un lien.'));
  const preuve = { texte: b.texte || '', lien: b.lien || '', date: ctx.now.toISOString(), par: ctx.user.id };
  const { apres } = app.store.update('reserves', id, { statut: 'PREUVE_SOUMISE', preuves: [...(r.preuves || []), preuve], historique: [...r.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'PREUVE', detail: b.texte || b.lien }] }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'reserve', entiteId: id, action: 'PREUVE', libelle: `Preuve soumise pour la réserve ${id}`, apres: preuve });
  app.notifier(ctx, [r.autoriteId], `Levée de réserve à statuer (${projet.id}) : ${r.libelle}`, `#/dats/${dat.id}?onglet=decisions`);
  return vueReserve(app, ctx, apres);
}

function statuerLevee(app, ctx, id, b) {
  const s = app.store;
  const { r, dat, projet } = exigerReserve(app, ctx, id);
  assert(r.autoriteId === ctx.user.id || H.has(ctx, 'PRESIDENCE'), err.forbidden("Seule l'autorité de levée désignée statue sur la preuve."));
  assert(r.statut === 'PREUVE_SOUMISE', err.rule('Aucune preuve en attente.'));
  if (!b.accepte) assert(!isBlank(b.commentaire), err.badRequest('Motivez le refus de levée.'));
  const patch = b.accepte
    ? { statut: 'LEVEE', leveeLe: ctx.now.toISOString(), leveePar: ctx.user.id, commentaireLevee: b.commentaire || '' }
    : { statut: 'OUVERTE' };
  patch.historique = [...r.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: b.accepte ? 'LEVEE' : 'REFUS_LEVEE', detail: b.commentaire || '' }];
  const { apres } = s.update('reserves', id, patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'reserve', entiteId: id, action: b.accepte ? 'LEVEE' : 'REFUS_LEVEE', libelle: `${b.accepte ? 'Réserve levée' : 'Levée refusée'} : ${r.libelle}`, avant: { statut: r.statut }, apres: { statut: apres.statut, commentaire: b.commentaire || '' }, sensible: true });
  app.notifier(ctx, [r.responsableId, dat.proprietaireId], `${b.accepte ? 'Réserve levée' : 'Levée refusée'} (${projet.id}) : ${r.libelle}`, `#/dats/${dat.id}?onglet=decisions`);
  if (b.accepte) {
    const restantes = s.filter('reserves', (x) => x.decisionId === r.decisionId && x.statut !== 'LEVEE');
    if (!restantes.length) lazy.publications().debloquer(app, ctx, r.decisionId);
  }
  return vueReserve(app, ctx, apres);
}

function vueReserve(app, ctx, r) {
  const s = app.store;
  const dat = s.get('dats', r.datId);
  const projet = s.get('projets', r.projetId);
  return {
    id: r.id, decisionId: r.decisionId, projet: { id: projet.id, intitule: projet.intitule }, dat: { id: dat.id, libelle: P.libType(app, dat.type) },
    libelle: r.libelle, responsable: app.nom(r.responsableId), responsableId: r.responsableId, echeance: r.echeance, autorite: app.nom(r.autoriteId), autoriteId: r.autoriteId,
    statut: r.statut, libelleStatut: R.STATUTS_RESERVE[r.statut], preuves: (r.preuves || []).map((p) => ({ ...p, parNom: app.nom(p.par) })),
    historique: (r.historique || []).map((h) => ({ ...h, parNom: app.nom(h.par) })), leveeLe: r.leveeLe, leveePar: app.nom(r.leveePar),
    enRetard: r.statut !== 'LEVEE' && r.echeance < ctx.today, _rev: r._rev,
    droits: {
      preuve: (r.responsableId === ctx.user.id || H.peutPiloterDat(ctx, projet, dat)) && r.statut === 'OUVERTE',
      statuer: (r.autoriteId === ctx.user.id || H.has(ctx, 'PRESIDENCE')) && r.statut === 'PREUVE_SOUMISE',
    },
  };
}

function vueDecision(app, ctx, dec) {
  const s = app.store;
  const v = s.get('versions', dec.versionId);
  const projet = s.get('projets', dec.projetId);
  const fichesSvc = lazy.fiches();
  const snap = clone(dec.snapshot || {});
  if (snap.fiches) snap.fiches = snap.fiches.map((f) => (f.type === 'DPO' && !H.peutVoirDetailDpo(ctx, projet) ? { ...f, data: fichesSvc.masquerDpo(f.data), masque: true } : f));
  const pub = s.find('publications', (p) => p.decisionId === dec.id);
  return {
    id: dec.id, issue: dec.issue, libelle: R.ISSUES[dec.issue], date: dec.date, seanceId: dec.seanceId, demandeId: dec.demandeId, version: v ? v.numero : '', versionId: dec.versionId,
    motifs: dec.motifs, suite: dec.suite, decideur: app.nom(dec.decideurId), qualite: dec.qualiteDecideur, enregistreLe: dec.enregistreLe,
    reserves: s.filter('reserves', (r) => r.decisionId === dec.id).map((r) => vueReserve(app, ctx, r)), snapshot: snap,
    publication: pub ? { id: pub.id, statut: pub.statut, libelleStatut: R.STATUTS_PUBLICATION[pub.statut] } : null,
  };
}

function listerReserves(app, ctx, q = {}) {
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  let l = app.store.filter('reserves', (r) => vis.has(r.projetId));
  if (q.statut === 'NON_LEVEES') l = l.filter((r) => r.statut !== 'LEVEE');
  else if (q.statut) l = l.filter((r) => r.statut === q.statut);
  if (q.echues) l = l.filter((r) => r.statut !== 'LEVEE' && r.echeance < ctx.today);
  if (q.mes) l = l.filter((r) => r.responsableId === ctx.user.id || r.autoriteId === ctx.user.id);
  return l.sort((a, b) => (a.echeance || '').localeCompare(b.echeance || '')).map((r) => vueReserve(app, ctx, r));
}

module.exports = { enregistrerDecision, ajourner, soumettrePreuve, statuerLevee, vueReserve, vueDecision, listerReserves };
