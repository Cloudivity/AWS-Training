'use strict';
/**
 * Chapitre 3 (planifier, modifier, tenir la séance) et chapitre 5 (compte rendu TASC).
 */
const { err, assert, isBlank, fmtDate, fmtDateLong, fmtDateTime, parseDate, pad } = require('../core/util');
const { PdfBuilder } = require('../core/pdf');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');
const Courriel = require('../services/courriel');
const SP = require('../services/sharepoint');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });
const lazy = { demandes: () => require('./demandes'), decisions: () => require('./decisions'), relecture: () => require('./relecture') };

function ics(app, seance, { titre, sequence = 0, annulation = false, uid } = {}) {
  const d = parseDate(seance.date);
  const [h, m] = String(seance.heure || '09:00').split(':').map(Number);
  const debut = new Date(d.getFullYear(), d.getMonth(), d.getDate(), h, m || 0);
  const fin = new Date(debut.getTime() + (seance.dureeMin || 60) * 60000);
  const f = (x) => `${x.getFullYear()}${pad(x.getMonth() + 1)}${pad(x.getDate())}T${pad(x.getHours())}${pad(x.getMinutes())}00`;
  const esc = (s) => String(s || '').replace(/\\/g, '\\\\').replace(/;/g, '\\;').replace(/,/g, '\\,').replace(/\n/g, '\\n');
  return [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//ArchiTASC//Prototype//FR', `METHOD:${annulation ? 'CANCEL' : 'REQUEST'}`,
    'BEGIN:VEVENT', `UID:${uid || seance.id + '@architasc'}`, `SEQUENCE:${sequence}`, `DTSTAMP:${f(new Date())}`,
    `DTSTART:${f(debut)}`, `DTEND:${f(fin)}`, `SUMMARY:${esc(titre || R.COMITES[seance.type])}`, `LOCATION:${esc(seance.lieu)}`,
    `DESCRIPTION:${esc(`${R.COMITES[seance.type]} du ${fmtDateLong(seance.date)} — ${app.params.organisation}`)}`,
    `STATUS:${annulation ? 'CANCELLED' : 'CONFIRMED'}`, 'END:VEVENT', 'END:VCALENDAR', '',
  ].join('\r\n');
}

function exigerSeance(app, id) {
  const se = app.store.get('seances', id);
  assert(se, err.notFound('Séance introuvable.'));
  return se;
}

function presidentParDefaut(app) {
  const p = app.store.find('personnes', (x) => (x.roles || []).includes('PRESIDENCE') && x.actif !== false);
  return p ? p.id : null;
}

function creerSeance(app, ctx, b) {
  assert(H.peutPlanifier(ctx), err.forbidden('Seul le secrétariat crée une séance.'));
  assert(['PRE_TASC', 'TASC'].includes(b.type), err.badRequest('Type de séance invalide.'));
  assert(!isBlank(b.date) && /^\d{4}-\d{2}-\d{2}$/.test(b.date), err.badRequest('Date de séance invalide.'));
  const heure = b.heure || (b.type === 'TASC' ? '14:00' : '10:00');
  assert(/^\d{2}:\d{2}$/.test(heure), err.badRequest('Heure invalide (HH:MM).'));
  const se = app.store.insert('seances', {
    type: b.type, date: b.date, heure, dureeMin: Number(b.dureeMin) || (b.type === 'TASC' ? 120 : 90), lieu: b.lieu || app.params.lieuParDefaut,
    presidentId: b.presidentId || (b.type === 'TASC' ? presidentParDefaut(app) : null), delegataireId: b.delegataireId || null,
    statut: 'PLANIFIEE', presents: [], excuses: [], dateEffective: null, reports: [], motifAnnulation: null,
    cr: { statut: 'BROUILLON', observations: '', visePar: null, dateVisa: null, documentId: null, extraits: [], erreur: null, historique: [] },
  }, meta(ctx));
  app.log(ctx, { entite: 'seance', entiteId: se.id, action: 'CREATION', libelle: `Séance ${R.COMITES[se.type]} créée le ${fmtDate(se.date)} à ${se.heure}` });
  return se;
}

function modifierSeance(app, ctx, id, b) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  const patch = {};
  for (const c of ['lieu', 'dureeMin', 'presidentId', 'delegataireId', 'heure']) if (b[c] !== undefined) patch[c] = c === 'dureeMin' ? Number(b[c]) : b[c];
  const { avant, apres } = app.store.update('seances', id, patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'MODIFICATION', libelle: `Séance ${id} modifiée`, avant: Object.fromEntries(Object.keys(patch).map((k) => [k, avant[k]])), apres: patch, sensible: 'presidentId' in patch || 'delegataireId' in patch });
  return apres;
}

function pointsActifs(app, seanceId) {
  return app.store.filter('demandes', (d) => d.seanceId === seanceId && d.statut === 'CONFIRMEE').sort((a, b) => (a.ordre || 0) - (b.ordre || 0));
}

function ordonner(app, ctx, id, b) {
  exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  const ids = b.demandeIds || [];
  const actifs = pointsActifs(app, id);
  assert(ids.length === actifs.length && actifs.every((d) => ids.includes(d.id)), err.badRequest("L'ordre du jour fourni ne correspond pas aux points inscrits."));
  ids.forEach((did, i) => app.store.update('demandes', did, { ordre: i + 1 }, meta(ctx)));
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'ORDRE_DU_JOUR', libelle: `Ordre du jour réordonné`, apres: { ordre: ids } });
  return vueSeance(app, ctx, id);
}

/** Report de la séance entière : chaque passage conserve l'ancien créneau et le motif. */
function reporterSeance(app, ctx, id, b) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(se.statut === 'PLANIFIEE', err.rule('Seule une séance planifiée peut être reportée.'));
  assert(!isBlank(b.date) && !isBlank(b.motif), err.badRequest('Nouvelle date et motif obligatoires.'));
  const ancien = { date: se.date, heure: se.heure };
  const nouvelleHeure = b.heure || se.heure;
  app.store.update('seances', id, { date: b.date, heure: nouvelleHeure, reports: [...(se.reports || []), { date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, ancienneDate: se.date, ancienneHeure: se.heure, nouvelleDate: b.date, nouvelleHeure }] }, meta(ctx));
  const maj = app.store.get('seances', id);
  for (const d of pointsActifs(app, id)) {
    const dat = app.store.get('dats', d.datId);
    const projet = app.store.get('projets', d.projetId);
    const reports = [...(d.reports || []), { date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, ancienneSeanceId: id, ancienneDate: ancien.date, ancienneHeure: ancien.heure, nouvelleSeanceId: id, nouvelleDate: b.date, nouvelleHeure }];
    app.store.update('demandes', d.id, { dateConfirmee: b.date, reports }, meta(ctx));
    const D = lazy.demandes();
    Courriel.envoyer(app, ctx, {
      cle: `demande:${d.id}:report:${reports.length}`, type: 'REPORT',
      objet: `[Report ${R.COMITES[se.type]}] ${projet.intitule} • ${P.libType(app, dat.type)} • nouveau créneau le ${fmtDateLong(b.date)}`,
      corps: `Bonjour,\n\nLa séance ${R.COMITES[se.type]} du ${fmtDateLong(ancien.date)} à ${ancien.heure} est reportée au ${fmtDateLong(b.date)} à ${nouvelleHeure}.\nMotif : ${b.motif}\n\nLe secrétariat TASC`,
      a: D.versDest(app, [dat.proprietaireId]), cc: D.versDest(app, D.inviteIds(d, dat).filter((x) => x !== dat.proprietaireId)),
      projetId: projet.id, datId: dat.id, demandeId: d.id, seanceId: id, ics: ics(app, maj, { titre: `${R.COMITES[se.type]} — ${projet.intitule}`, sequence: reports.length, uid: `${d.id}@architasc` }),
    });
  }
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'REPORT', libelle: `Séance reportée du ${fmtDate(ancien.date)} au ${fmtDate(b.date)}`, avant: ancien, apres: { date: b.date, heure: nouvelleHeure, motif: b.motif }, sensible: true });
  return vueSeance(app, ctx, id);
}

/** Annulation : les dossiers retournent dans les demandes à planifier, les invités sont avertis. */
function annulerSeance(app, ctx, id, b) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(se.statut === 'PLANIFIEE', err.rule('Seule une séance planifiée peut être annulée.'));
  assert(!isBlank(b.motif), err.badRequest("Le motif d'annulation est obligatoire."));
  const D = lazy.demandes();
  for (const d of pointsActifs(app, id)) {
    const dat = app.store.get('dats', d.datId);
    const projet = app.store.get('projets', d.projetId);
    const reports = [...(d.reports || []), { date: ctx.now.toISOString(), par: ctx.user.id, motif: `Séance annulée : ${b.motif}`, ancienneSeanceId: id, ancienneDate: se.date, ancienneHeure: se.heure, nouvelleSeanceId: null, nouvelleDate: null, nouvelleHeure: null }];
    app.store.update('demandes', d.id, { statut: 'ENVOYEE', seanceId: null, dateConfirmee: null, ordre: null, reports, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'SEANCE_ANNULEE', detail: b.motif }] }, meta(ctx));
    D.recalculerEtape(app, ctx, dat.id);
    Courriel.envoyer(app, ctx, {
      cle: `demande:${d.id}:seance-annulee:${id}`, type: 'ANNULATION',
      objet: `[Annulation ${R.COMITES[se.type]}] Séance du ${fmtDateLong(se.date)} — ${projet.intitule}`,
      corps: `Bonjour,\n\nLa séance ${R.COMITES[se.type]} du ${fmtDateLong(se.date)} à ${se.heure} est annulée.\nMotif : ${b.motif}\nLe dossier ${P.libType(app, dat.type)} du projet ${projet.intitule} retourne dans les demandes à planifier : un nouveau créneau vous sera proposé.\n\nLe secrétariat TASC`,
      a: D.versDest(app, [dat.proprietaireId]), cc: D.versDest(app, D.inviteIds(d, dat).filter((x) => x !== dat.proprietaireId)),
      projetId: projet.id, datId: dat.id, demandeId: d.id, seanceId: id, ics: ics(app, se, { titre: `${R.COMITES[se.type]} — ${projet.intitule}`, annulation: true, sequence: reports.length, uid: `${d.id}@architasc` }),
    });
  }
  app.store.update('seances', id, { statut: 'ANNULEE', motifAnnulation: b.motif }, meta(ctx));
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'ANNULATION', libelle: `Séance ${R.COMITES[se.type]} du ${fmtDate(se.date)} annulée`, apres: { motif: b.motif }, sensible: true });
  return vueSeance(app, ctx, id);
}

function enregistrerPresences(app, ctx, id, b) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden('Seul le secrétariat tient la feuille de présence.'));
  assert(se.statut !== 'ANNULEE', err.rule('Séance annulée.'));
  const presents = (b.presents || []).filter((x) => app.personne(x));
  const excuses = (b.excuses || []).filter((x) => app.personne(x) && !presents.includes(x));
  const { apres } = app.store.update('seances', id, { presents, excuses }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'PRESENCES', libelle: `Feuille de présence : ${presents.length} présent(s), ${excuses.length} excusé(s)` });
  return apres;
}

/** Traitement d'un point : examiné (Pré-TASC), retiré ou reporté. */
function traiterPoint(app, ctx, seanceId, demandeId, b) {
  const s = app.store;
  const se = exigerSeance(app, seanceId);
  assert(H.peutPlanifier(ctx), err.forbidden('Seul le secrétariat tient la séance.'));
  const d = s.get('demandes', demandeId);
  assert(d && d.seanceId === seanceId, err.notFound('Point absent de cet ordre du jour.'));
  assert(d.statut === 'CONFIRMEE', err.rule('Ce point a déjà été traité.'));
  const D = lazy.demandes();
  const dat = s.get('dats', d.datId);
  if (b.action === 'EXAMINE') {
    assert(se.type === 'PRE_TASC', err.rule('En TASC, un point examiné reçoit une décision ou un ajournement.'));
    s.update('demandes', demandeId, { statut: 'EXAMINEE', dateEffective: se.date, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'EXAMEN', detail: se.id }] }, meta(ctx));
    const v = s.get('versions', d.versionId);
    if (v && v.statut === 'SOUMISE') s.update('versions', v.id, { statut: 'EXAMINEE' }, meta(ctx));
    app.log(ctx, { projetId: d.projetId, datId: d.datId, entite: 'demande', entiteId: demandeId, action: 'EXAMEN', libelle: `Pré-TASC tenue : ${P.libType(app, dat.type)} ${v ? v.numero : ''} examiné` });
  } else if (b.action === 'RETIRE') {
    assert(!isBlank(b.motif), err.badRequest('Le motif du retrait est obligatoire.'));
    s.update('demandes', demandeId, { statut: 'RETIREE', ordre: null, retrait: { motif: b.motif, date: ctx.now.toISOString(), par: ctx.user.id, seanceId }, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'RETRAIT', detail: b.motif }] }, meta(ctx));
    app.log(ctx, { projetId: d.projetId, datId: d.datId, entite: 'demande', entiteId: demandeId, action: 'RETRAIT', libelle: `Point retiré de l'ordre du jour : ${b.motif}`, sensible: true });
  } else if (b.action === 'REPORTE') {
    assert(!isBlank(b.motif), err.badRequest('Le motif du report est obligatoire.'));
    if (b.seanceCibleId || b.date) return D.reporter(app, ctx, demandeId, { seanceId: b.seanceCibleId, date: b.date, heure: b.heure, motif: b.motif });
    const reports = [...(d.reports || []), { date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, ancienneSeanceId: seanceId, ancienneDate: se.date, ancienneHeure: se.heure, nouvelleSeanceId: null, nouvelleDate: null, nouvelleHeure: null }];
    s.update('demandes', demandeId, { statut: 'ENVOYEE', seanceId: null, dateConfirmee: null, ordre: null, reports, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'REPORT', detail: `À replanifier : ${b.motif}` }] }, meta(ctx));
    app.log(ctx, { projetId: d.projetId, datId: d.datId, entite: 'demande', entiteId: demandeId, action: 'REPORT', libelle: `Point reporté en séance (à replanifier) : ${b.motif}`, sensible: true });
  } else throw err.badRequest('Action inconnue.');
  D.recalculerEtape(app, ctx, d.datId);
  return vueSeance(app, ctx, seanceId);
}

function cloturer(app, ctx, id, b = {}) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(se.statut === 'PLANIFIEE', err.rule('La séance n’est pas en cours.'));
  const restants = pointsActifs(app, id);
  assert(!restants.length, err.rule(`${restants.length} point(s) de l'ordre du jour reste(nt) à traiter (examen, décision, ajournement, retrait ou report).`));
  const dateEffective = b.dateEffective || se.date;
  app.store.update('seances', id, { statut: 'TENUE', dateEffective }, meta(ctx));
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'CLOTURE', libelle: `Séance ${R.COMITES[se.type]} tenue le ${fmtDate(dateEffective)}` });
  return vueSeance(app, ctx, id);
}

/* ------------------------------------------------------------------- Vues */

function resumeSeance(app, se) {
  const points = app.store.filter('demandes', (d) => d.seanceId === se.id && ['CONFIRMEE', 'EXAMINEE', 'AJOURNEE'].includes(d.statut));
  return {
    id: se.id, type: se.type, libelleType: R.COMITES[se.type], date: se.date, heure: se.heure, dureeMin: se.dureeMin, lieu: se.lieu, statut: se.statut,
    libelleStatut: R.STATUTS_SEANCE[se.statut], president: app.nom(se.presidentId), nbPoints: points.length, dateEffective: se.dateEffective,
    crStatut: se.cr ? se.cr.statut : null, libelleCr: se.cr ? R.STATUTS_CR[se.cr.statut] : null, reports: se.reports || [],
    projets: [...new Set(points.map((d) => d.projetId))],
  };
}

function listerSeances(app, ctx, q = {}) {
  let l = app.store.all('seances');
  if (q.type) l = l.filter((x) => x.type === q.type);
  if (q.du) l = l.filter((x) => x.date >= q.du);
  if (q.au) l = l.filter((x) => x.date <= q.au);
  if (q.statut) l = l.filter((x) => x.statut === q.statut);
  // Les profils sans vue globale ne voient que les séances de leurs projets.
  if (!H.has(ctx, ...H.VUE_GLOBALE)) {
    const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
    l = l.filter((se) => app.store.find('demandes', (d) => (d.seanceId === se.id || (d.reports || []).some((r) => r.ancienneSeanceId === se.id)) && vis.has(d.projetId)));
  }
  return l.sort((a, b) => `${a.date}${a.heure}`.localeCompare(`${b.date}${b.heure}`)).map((se) => resumeSeance(app, se));
}

function vueSeance(app, ctx, id) {
  const s = app.store;
  const se = exigerSeance(app, id);
  const relecture = lazy.relecture();
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  const tous = s.filter('demandes', (d) => d.seanceId === id && ['CONFIRMEE', 'EXAMINEE', 'AJOURNEE', 'RETIREE'].includes(d.statut))
    .concat(s.filter('demandes', (d) => d.seanceId !== id && (d.reports || []).some((r) => r.ancienneSeanceId === id)));
  if (!H.has(ctx, ...H.VUE_GLOBALE)) assert(tous.some((d) => vis.has(d.projetId)), err.notFound('Séance introuvable ou hors de votre périmètre.'));
  const points = tous.filter((d) => vis.has(d.projetId)).sort((a, b) => (a.ordre || 99) - (b.ordre || 99)).map((d) => {
    const dat = s.get('dats', d.datId);
    const projet = s.get('projets', d.projetId);
    const v = s.get('versions', d.versionId);
    const dec = d.decisionId ? s.get('decisions', d.decisionId) : null;
    const reporteAilleurs = d.seanceId !== id;
    return {
      demandeId: d.id, ordre: d.ordre, statut: reporteAilleurs ? 'REPORTEE' : d.statut, libelleStatut: reporteAilleurs ? 'Reporté' : R.STATUTS_DEMANDE[d.statut], dureeMin: d.dureeMin,
      projet: { id: projet.id, intitule: projet.intitule }, dat: { id: dat.id, libelle: P.libType(app, dat.type), titre: dat.titre, architecte: app.nom(dat.proprietaireId) },
      version: v ? { id: v.id, numero: v.numero, lienSource: v.lienSource, document: P.documentVue(app, v.documentId), ecartSource: v.ecartSource } : null,
      ordreDuJour: d.ordreDuJour, decision: dec ? lazy.decisions().vueDecision(app, ctx, dec) : null, ajournement: d.ajournement, retrait: d.retrait,
      controle: se.type === 'TASC' && d.statut === 'CONFIRMEE' ? relecture.controlePresentation(app, dat, d.versionId) : null,
      avis: se.type === 'PRE_TASC' ? s.filter('avis', (a) => a.demandeId === d.id).map((a) => relecture.avisVue(app, a)) : [],
      remarques: s.filter('remarques', (r) => r.demandeId === d.id).length,
      reports: d.reports || [], reinscriptionId: d.reinscriptionId || null,
      peutReinscrire: H.peutPlanifier(ctx) && ['RETIREE', 'AJOURNEE'].includes(d.statut) && !d.reinscriptionId,
      invites: [...new Set([...(d.destinataires.requis || []), ...(d.relecteurIds || []), dat.proprietaireId])],
    };
  });
  const invites = [...new Set(points.flatMap((p) => p.invites).concat([se.presidentId, se.delegataireId].filter(Boolean)))].map((pid) => ({ id: pid, nom: app.nom(pid) }));
  return {
    seance: { ...resumeSeance(app, se), presidentId: se.presidentId, delegataireId: se.delegataireId, delegataire: app.nom(se.delegataireId), presents: se.presents || [], excuses: se.excuses || [], motifAnnulation: se.motifAnnulation, _rev: se._rev },
    points,
    invites,
    actions: s.filter('actions', (a) => a.seanceId === id && vis.has(a.projetId)).map((a) => vueAction(app, ctx, a)),
    cr: vueCR(app, ctx, se),
    droits: { planifier: H.peutPlanifier(ctx), decider: H.peutDecider(ctx, se), viser: H.peutDecider(ctx, se) },
    seancesCibles: s.filter('seances', (x) => x.type === se.type && x.statut === 'PLANIFIEE' && x.id !== id && x.date >= ctx.today).map((x) => resumeSeance(app, x)),
  };
}

/* ------------------------------------------------------------ Compte rendu */

function contenuCR(app, se, projetId) {
  const s = app.store;
  const points = s.filter('demandes', (d) => d.seanceId === se.id && ['EXAMINEE', 'AJOURNEE', 'RETIREE', 'CONFIRMEE'].includes(d.statut) && (!projetId || d.projetId === projetId))
    .concat(s.filter('demandes', (d) => d.seanceId !== se.id && (d.reports || []).some((r) => r.ancienneSeanceId === se.id) && (!projetId || d.projetId === projetId)))
    .sort((a, b) => (a.ordre || 99) - (b.ordre || 99))
    .map((d) => {
      const dat = s.get('dats', d.datId);
      const projet = s.get('projets', d.projetId);
      const v = s.get('versions', d.versionId);
      const dec = d.decisionId ? s.get('decisions', d.decisionId) : null;
      const rep = (d.reports || []).filter((r) => r.ancienneSeanceId === se.id).pop();
      return {
        projet: `${projet.id} — ${projet.intitule}`, projetId: projet.id, dat: `${P.libType(app, dat.type)} ${v ? v.numero : ''}`, titre: dat.titre, architecte: app.nom(dat.proprietaireId),
        resultat: dec ? R.ISSUES[dec.issue] : d.statut === 'AJOURNEE' ? 'Ajourné (sans décision)' : d.statut === 'RETIREE' ? "Retiré de l'ordre du jour" : d.seanceId !== se.id ? 'Reporté' : d.statut === 'EXAMINEE' ? 'Examiné' : 'Non traité',
        issue: dec ? dec.issue : null,
        motifs: dec ? dec.motifs : d.ajournement ? d.ajournement.motif : d.retrait ? d.retrait.motif : rep ? rep.motif : '',
        suite: dec ? dec.suite : d.ajournement ? d.ajournement.suite : '',
        reserves: dec ? s.filter('reserves', (r) => r.decisionId === dec.id).map((r) => ({ libelle: r.libelle, responsable: app.nom(r.responsableId), echeance: r.echeance, autorite: app.nom(r.autoriteId), statut: R.STATUTS_RESERVE[r.statut] })) : [],
        remarques: se.type === 'PRE_TASC' ? s.filter('remarques', (r) => r.demandeId === d.id).length : null,
      };
    });
  const actions = s.filter('actions', (a) => a.seanceId === se.id && (!projetId || a.projetId === projetId)).map((a) => ({ libelle: a.libelle, responsable: app.nom(a.responsableId), echeance: a.echeance, projet: a.projetId, statut: R.STATUTS_ACTION[a.statut] }));
  return { points, actions, presents: (se.presents || []).map((x) => app.nom(x)), excuses: (se.excuses || []).map((x) => app.nom(x)) };
}

function vueCR(app, ctx, se) {
  const cr = se.cr || {};
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  const global = H.has(ctx, ...H.VUE_GLOBALE);
  const contenu = contenuCR(app, se);
  if (!global) contenu.points = contenu.points.filter((p) => vis.has(p.projetId));
  const doc = global && cr.documentId ? P.documentVue(app, cr.documentId) : null;
  return {
    statut: cr.statut, libelleStatut: R.STATUTS_CR[cr.statut], observations: cr.observations || '', visePar: app.nom(cr.visePar), dateVisa: cr.dateVisa,
    document: doc, extraits: (cr.extraits || []).filter((e) => vis.has(e.projetId)).map((e) => ({ projetId: e.projetId, document: P.documentVue(app, e.documentId) })),
    erreur: cr.erreur, historique: (cr.historique || []).map((h) => ({ ...h, parNom: app.nom(h.par) })), contenu,
    droits: {
      modifier: H.peutPlanifier(ctx) && ['BROUILLON'].includes(cr.statut),
      soumettre: H.peutPlanifier(ctx) && cr.statut === 'BROUILLON' && se.statut === 'TENUE',
      viser: H.peutDecider(ctx, se) && cr.statut === 'A_VISER',
      renvoyer: H.peutDecider(ctx, se) && cr.statut === 'A_VISER',
      publier: H.peutPlanifier(ctx) && ['VISE', 'EN_ERREUR'].includes(cr.statut),
    },
  };
}

function histoCR(cr, ctx, action, detail) {
  return [...(cr.historique || []), { date: ctx.now.toISOString(), par: ctx.user.id, action, detail: detail || '' }];
}

function majCR(app, ctx, id, b) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden('Le secrétariat prépare le compte rendu.'));
  assert(se.cr.statut === 'BROUILLON', err.rule('Le compte rendu n’est plus modifiable (soumis au visa ou publié).'));
  app.store.update('seances', id, { cr: { ...se.cr, observations: b.observations || '' } }, { ...meta(ctx), rev: b._rev });
  return vueSeance(app, ctx, id);
}

function soumettreCR(app, ctx, id) {
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(se.statut === 'TENUE', err.rule('Clôturez la séance avant de soumettre le compte rendu.'));
  assert(se.cr.statut === 'BROUILLON', err.rule('Compte rendu déjà soumis.'));
  app.store.update('seances', id, { cr: { ...se.cr, statut: 'A_VISER', historique: histoCR(se.cr, ctx, 'SOUMISSION') } }, meta(ctx));
  const vis = [se.presidentId, se.delegataireId].filter(Boolean);
  app.notifier(ctx, vis, `Compte rendu ${R.COMITES[se.type]} du ${fmtDate(se.date)} à viser`, `#/seances/${id}?onglet=cr`);
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'CR_SOUMIS', libelle: `Compte rendu du ${fmtDate(se.date)} soumis au visa` });
  return vueSeance(app, ctx, id);
}

function viserCR(app, ctx, id, b = {}) {
  const se = exigerSeance(app, id);
  assert(H.peutDecider(ctx, se), err.forbidden('Le visa relève de la présidence ou de son délégataire.'));
  assert(se.cr.statut === 'A_VISER', err.rule('Le compte rendu n’est pas soumis au visa.'));
  if (b.refuser) {
    app.store.update('seances', id, { cr: { ...se.cr, statut: 'BROUILLON', historique: histoCR(se.cr, ctx, 'RENVOI', b.commentaire) } }, meta(ctx));
    app.log(ctx, { entite: 'seance', entiteId: id, action: 'CR_RENVOYE', libelle: `Compte rendu renvoyé au secrétariat : ${b.commentaire || ''}` });
  } else {
    app.store.update('seances', id, { cr: { ...se.cr, statut: 'VISE', visePar: ctx.user.id, dateVisa: ctx.now.toISOString(), historique: histoCR(se.cr, ctx, 'VISA', b.commentaire) } }, meta(ctx));
    app.log(ctx, { entite: 'seance', entiteId: id, action: 'CR_VISE', libelle: `Compte rendu du ${fmtDate(se.date)} visé`, sensible: true });
  }
  return vueSeance(app, ctx, id);
}

function pdfCR(app, se, projetId) {
  const c = contenuCR(app, se, projetId);
  const projet = projetId ? app.store.get('projets', projetId) : null;
  const titre = `Compte rendu ${R.COMITES[se.type]} du ${fmtDateLong(se.date)}`;
  const pdf = new PdfBuilder({
    title: projet ? `${titre} — extrait ${projet.id}` : titre, author: app.params.organisation, subject: 'Compte rendu de comité', keywords: `${se.type} ${se.date} ${projetId || ''}`,
    header: `${app.params.organisation} — ${R.COMITES[se.type]} du ${fmtDate(se.date)}${projet ? ' — extrait ' + projet.id : ''}`,
    footer: `ArchiTASC • ${se.id} • CR visé par ${app.nom(se.cr.visePar)} le ${fmtDateTime(se.cr.dateVisa)}`,
    watermark: app.params.protectionPdf.filigrane ? `${app.params.protectionPdf.texteFiligrane}${projet ? ' — ' + projet.id : ''}` : null,
  });
  pdf.heading(projet ? `${titre} — extrait pour le projet ${projet.id}` : titre, 1);
  if (projet) pdf.banner(`Extrait limité au périmètre du projet ${projet.id} — ${projet.intitule}. Les autres dossiers examinés ne figurent pas dans ce document.`);
  pdf.keyValues([
    ['Séance', `${R.COMITES[se.type]} — ${fmtDateLong(se.dateEffective || se.date)} à ${se.heure} (${se.dureeMin} min)`],
    ['Lieu', se.lieu],
    ['Présidence', app.nom(se.presidentId) + (se.delegataireId ? ` (délégataire : ${app.nom(se.delegataireId)})` : '')],
    ['Présents', c.presents.join(', ')],
    ['Excusés', c.excuses.join(', ')],
    ['Visa', `${app.nom(se.cr.visePar)} — ${fmtDateTime(se.cr.dateVisa)}`],
  ]);
  pdf.heading('Synthèse des dossiers', 2);
  pdf.table([{ header: 'Projet', width: 0.34 }, { header: 'Livrable / version', width: 0.2 }, { header: 'Architecte', width: 0.18 }, { header: 'Résultat', width: 0.28 }], c.points.map((p) => [p.projet, p.dat, p.architecte, p.resultat]));
  c.points.forEach((p, i) => {
    pdf.heading(`${i + 1}. ${p.projet} — ${p.dat}`, 3);
    pdf.keyValues([['Objet', p.titre], ['Résultat', p.resultat], ['Motifs', p.motifs], ['Suite à donner', p.suite], ...(p.remarques !== null ? [['Remarques de relecture', String(p.remarques)]] : [])], { labelWidth: 120 });
    if (p.reserves.length) pdf.table([{ header: 'Réserve', width: 0.46 }, { header: 'Responsable', width: 0.18 }, { header: 'Échéance', width: 0.14 }, { header: 'Autorité de levée', width: 0.22 }], p.reserves.map((r) => [r.libelle, r.responsable, fmtDate(r.echeance), r.autorite]));
  });
  if (c.actions.length) {
    pdf.heading('Actions', 2);
    pdf.table([{ header: 'Action', width: 0.5 }, { header: 'Projet', width: 0.16 }, { header: 'Responsable', width: 0.2 }, { header: 'Échéance', width: 0.14 }], c.actions.map((a) => [a.libelle, a.projet, a.responsable, fmtDate(a.echeance)]));
  }
  if (se.cr.observations && !projet) { pdf.heading('Observations', 2); pdf.text(se.cr.observations); }
  pdf.spacer(10);
  pdf.text('Document généré par ArchiTASC après visa. Diffusion réservée aux personnes habilitées sur le périmètre concerné.', { size: 8, color: '#6b7280', font: 'F3' });
  return pdf.build({ creationDate: new Date(se.cr.dateVisa || Date.now()) });
}

/** Publication du CR : PDF global + extraits par projet, dépôt et partage du lien. Reprise idempotente. */
function publierCR(app, ctx, id) {
  const s = app.store;
  const se = exigerSeance(app, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(['VISE', 'EN_ERREUR'].includes(se.cr.statut), err.rule('Le compte rendu doit être visé avant publication.'));
  const projets = [...new Set(contenuCR(app, se).points.map((p) => p.projetId))];
  const dossier = `${se.date.slice(0, 4)}/${se.date}_${se.type}`;
  let global;
  const extraits = [];
  try {
    global = SP.deposer(app, ctx, { zone: 'comptesRendus', dossier, nom: `CR_${se.type}_${se.date}.pdf`, buffer: pdfCR(app, se), type: 'CR', cle: `cr:${se.id}:global`, meta: { seanceId: se.id } }).document;
    for (const pid of projets) {
      const doc = SP.deposer(app, ctx, { zone: 'comptesRendus', dossier: `${dossier}/extraits`, nom: `CR_${se.type}_${se.date}_extrait_${pid}.pdf`, buffer: pdfCR(app, se, pid), projetId: pid, type: 'CR_EXTRAIT', cle: `cr:${se.id}:extrait:${pid}`, meta: { seanceId: se.id } }).document;
      extraits.push({ projetId: pid, documentId: doc.id });
    }
  } catch (e) {
    s.update('seances', id, { cr: { ...se.cr, statut: 'EN_ERREUR', erreur: e.message, historique: histoCR(se.cr, ctx, 'ECHEC_PUBLICATION', e.message) } }, meta(ctx));
    app.log(ctx, { entite: 'seance', entiteId: id, action: 'CR_ERREUR', libelle: `Échec de publication du CR : ${e.message}` });
    app.notifier(ctx, [ctx.user.id], `Publication du CR ${fmtDate(se.date)} en erreur : ${e.message}`, `#/seances/${id}?onglet=cr`, `cr-erreur:${id}:${(se.cr.historique || []).length}`);
    return { ok: false, erreur: e.message, vue: vueSeance(app, ctx, id) };
  }
  s.update('seances', id, { cr: { ...se.cr, statut: 'PUBLIE', erreur: null, documentId: global.id, extraits, datePublication: ctx.now.toISOString(), historique: histoCR(se.cr, ctx, 'PUBLICATION') } }, meta(ctx));
  const D = lazy.demandes();
  const participants = [...new Set([...(se.presents || []), ...(se.excuses || []), se.presidentId, se.delegataireId].filter(Boolean))];
  Courriel.envoyer(app, ctx, {
    cle: `cr:${se.id}:diffusion`, type: 'CR', objet: `[CR ${R.COMITES[se.type]}] Séance du ${fmtDateLong(se.date)}`,
    corps: `Bonjour,\n\nLe compte rendu visé de la ${R.COMITES[se.type]} du ${fmtDateLong(se.date)} est disponible :\n${global.url}\n(accès via ArchiTASC : ${app.params.urlApplication}/api/documents/${global.id})\n\nLe secrétariat TASC`,
    a: D.versDest(app, participants), seanceId: se.id,
  });
  for (const e of extraits) {
    const p = s.get('projets', e.projetId);
    const doc = s.get('documents', e.documentId);
    const membres = [...new Set(s.filter('demandes', (d) => d.seanceId === se.id && d.projetId === e.projetId).flatMap((d) => [...(d.destinataires.requis || []), ...(d.destinataires.informes || [])]))];
    Courriel.envoyer(app, ctx, {
      cle: `cr:${se.id}:extrait:${e.projetId}`, type: 'CR_EXTRAIT', objet: `[CR ${R.COMITES[se.type]}] Extrait pour ${p.intitule} — séance du ${fmtDateLong(se.date)}`,
      corps: `Bonjour,\n\nVoici l'extrait du compte rendu concernant le projet ${p.id} — ${p.intitule} :\n${doc.url}\n(accès via ArchiTASC : ${app.params.urlApplication}/api/documents/${doc.id})\n\nLe secrétariat TASC`,
      a: D.versDest(app, membres), projetId: p.id, seanceId: se.id,
    });
  }
  app.log(ctx, { entite: 'seance', entiteId: id, action: 'CR_PUBLIE', libelle: `Compte rendu publié (${extraits.length} extrait(s) par projet)`, apres: { document: global.url } });
  return { ok: true, vue: vueSeance(app, ctx, id) };
}

/* ----------------------------------------------------------------- Actions */

function vueAction(app, ctx, a) {
  const peut = a.responsableId === ctx.user.id || H.peutPlanifier(ctx) || H.has(ctx, 'PRESIDENCE') || a._creePar === ctx.user.id;
  return {
    id: a.id, libelle: a.libelle, projetId: a.projetId, datId: a.datId, seanceId: a.seanceId, responsable: app.nom(a.responsableId), responsableId: a.responsableId,
    echeance: a.echeance, statut: a.statut, libelleStatut: R.STATUTS_ACTION[a.statut], origine: a.origine, commentaires: (a.commentaires || []).map((c) => ({ ...c, parNom: app.nom(c.par) })),
    enRetard: a.statut === 'OUVERTE' && a.echeance && a.echeance < ctx.today, _rev: a._rev, droits: { modifier: peut },
  };
}

function creerAction(app, ctx, b) {
  const projet = P.exigerProjet(app, ctx, b.projetId);
  assert(H.peutPlanifier(ctx) || H.has(ctx, 'PRESIDENCE') || H.peutPiloterProjet(ctx, projet), err.forbidden());
  assert(!isBlank(b.libelle), err.badRequest("Le libellé de l'action est obligatoire."));
  assert(app.personne(b.responsableId), err.badRequest('Responsable inconnu.'));
  const a = app.store.insert('actions', { projetId: projet.id, datId: b.datId || null, seanceId: b.seanceId || null, libelle: b.libelle.trim(), responsableId: b.responsableId, echeance: b.echeance || null, statut: 'OUVERTE', origine: b.origine || (b.seanceId ? 'Séance' : 'Projet'), commentaires: [] }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: b.datId || null, entite: 'action', entiteId: a.id, action: 'ACTION', libelle: `Action ouverte : ${a.libelle} (${app.nom(a.responsableId)}, échéance ${fmtDate(a.echeance)})` });
  app.notifier(ctx, [a.responsableId], `Action attribuée (${projet.id}) : ${a.libelle}`, '#/reserves?onglet=actions');
  return vueAction(app, ctx, a);
}

function majAction(app, ctx, id, b) {
  const a = app.store.get('actions', id);
  assert(a, err.notFound());
  P.exigerProjet(app, ctx, a.projetId);
  assert(a.responsableId === ctx.user.id || H.peutPlanifier(ctx) || H.has(ctx, 'PRESIDENCE') || a._creePar === ctx.user.id, err.forbidden('Seul le responsable renseigne cette action.'));
  const patch = {};
  if (b.statut) { assert(R.STATUTS_ACTION[b.statut], err.badRequest('Statut invalide.')); patch.statut = b.statut; }
  if (b.echeance !== undefined) patch.echeance = b.echeance;
  if (!isBlank(b.commentaire)) patch.commentaires = [...(a.commentaires || []), { date: ctx.now.toISOString(), par: ctx.user.id, texte: b.commentaire }];
  const { avant, apres } = app.store.update('actions', id, patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: a.projetId, datId: a.datId, entite: 'action', entiteId: id, action: 'ACTION_MAJ', libelle: `Action ${id} mise à jour${patch.statut ? ' : ' + R.STATUTS_ACTION[patch.statut] : ''}`, avant: { statut: avant.statut, echeance: avant.echeance }, apres: { statut: apres.statut, echeance: apres.echeance, commentaire: b.commentaire || '' } });
  return vueAction(app, ctx, apres);
}

function listerActions(app, ctx, q = {}) {
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  let l = app.store.filter('actions', (a) => vis.has(a.projetId));
  if (q.statut) l = l.filter((a) => a.statut === q.statut);
  if (q.mes) l = l.filter((a) => a.responsableId === ctx.user.id);
  return l.sort((a, b) => (a.echeance || '9999').localeCompare(b.echeance || '9999')).map((a) => vueAction(app, ctx, a));
}

module.exports = {
  ics, creerSeance, modifierSeance, ordonner, reporterSeance, annulerSeance, enregistrerPresences, traiterPoint, cloturer, resumeSeance, listerSeances,
  vueSeance, contenuCR, vueCR, majCR, soumettreCR, viserCR, pdfCR, publierCR, creerAction, majAction, listerActions, vueAction, pointsActifs, exigerSeance,
};
