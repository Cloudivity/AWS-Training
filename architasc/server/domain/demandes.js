'use strict';
/**
 * Chapitre 3 — Réservation : demandes de Pré-TASC / TASC, courriel de demande,
 * planification par le secrétariat, reports, annulations, substitutions de version.
 */
const { err, assert, isBlank, addDays, diffDays, fmtDateLong, fmtDate } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');
const Courriel = require('../services/courriel');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });
const lazy = { seances: () => require('./seances'), relecture: () => require('./relecture') };

function exigerDemande(app, ctx, id) {
  const d = app.store.get('demandes', id);
  assert(d, err.notFound('Demande introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, d.datId);
  return { d, dat, projet };
}

/** Recalcule l'étape d'un DAT à partir de ses passages et décisions. */
function recalculerEtape(app, ctx, datId) {
  const s = app.store;
  const dat = s.get('dats', datId);
  const relecture = lazy.relecture();
  const actives = s.filter('demandes', (d) => d.datId === datId && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut));
  let etape;
  const tasc = actives.find((d) => d.typeComite === 'TASC');
  const pre = actives.find((d) => d.typeComite === 'PRE_TASC');
  if (tasc) etape = tasc.statut === 'CONFIRMEE' ? 'TASC_PLANIFIEE' : 'TASC_DEMANDEE';
  else if (pre) etape = pre.statut === 'CONFIRMEE' ? 'PRE_TASC_PLANIFIEE' : 'PRE_TASC_DEMANDEE';
  else {
    const dec = dat.derniereDecisionId ? s.get('decisions', dat.derniereDecisionId) : null;
    const preTenue = relecture.preTascTenue(app, dat);
    const ajourn = s.filter('demandes', (d) => d.datId === datId && d.statut === 'AJOURNEE').map((d) => d.dateEffective || '').sort().pop() || '';
    const datePre = preTenue ? preTenue.dateEffective || '' : '';
    if (dec && dec.date >= datePre && dec.date >= ajourn) etape = dec.issue;
    else if (ajourn && ajourn >= datePre) etape = 'AJOURNE';
    else if (preTenue) etape = 'TRAITEMENT';
    else etape = 'REDACTION';
  }
  if (etape !== dat.etape) {
    app.store.update('dats', datId, { etape }, meta(ctx));
    app.log(ctx, { projetId: dat.projetId, datId, entite: 'dat', entiteId: datId, action: 'ETAPE', libelle: `Étape : ${R.ETAPES_DAT[dat.etape]} → ${R.ETAPES_DAT[etape]}`, avant: { etape: dat.etape }, apres: { etape } });
  }
  return etape;
}

/* -------------------------------------------------------------- Éligibilité */

function eligibilite(app, dat, typeComite, versionId) {
  const parc = app.params.parcours[dat.type];
  const motifs = [];
  const seuil = typeComite === 'PRE_TASC' ? parc.seuilPreTasc : parc.seuilTasc;
  if (dat.avancement < seuil) motifs.push(`Seuil non atteint : avancement ${dat.avancement} % pour un seuil attendu de ${seuil} % (${P.libType(app, dat.type)}). La demande reste en brouillon.`);
  if (typeComite === 'PRE_TASC' && !parc.preTascObligatoire) motifs.push(`Le parcours ${P.libType(app, dat.type)} ne prévoit pas de Pré-TASC.`);
  const v = versionId ? app.store.get('versions', versionId) : null;
  if (v && v.statut === 'REMPLACEE') motifs.push(`La version ${v.numero} a été remplacée.`);
  return { ok: motifs.length === 0, seuil, avancement: dat.avancement, motifs, aConfirmer: !!parc.aConfirmer };
}

/** Destinataires issus du projet : participants requis et personnes informées. */
function calculerDestinataires(app, projet) {
  const conf = app.params.destinataires || {};
  const fiches = app.store.filter('fiches', (f) => f.projetId === projet.id);
  const applicable = (type) => fiches.some((f) => f.type === type && f.statut !== 'NON_APPLICABLE');
  const map = new Map();
  for (const e of projet.equipe || []) {
    if (!e.personneId) continue;
    let mode = conf[e.role] || 'NON';
    if (mode === 'SI_APPLICABLE') mode = applicable(e.role === 'DPO' ? 'DPO' : 'SAM') ? 'REQUIS' : 'NON';
    if (mode === 'NON') continue;
    const lib = (R.ROLES_EQUIPE.find((r) => r.code === e.role) || {}).libelle;
    const cur = map.get(e.personneId);
    if (cur) {
      cur.roles.push(lib);
      if (mode === 'REQUIS') cur.mode = 'REQUIS';
    } else {
      const p = app.personne(e.personneId);
      map.set(e.personneId, { personneId: e.personneId, nom: `${p.prenom} ${p.nom}`, email: p.email, roles: [lib], mode });
    }
  }
  const all = [...map.values()].map((x) => ({ ...x, role: x.roles.join(', ') }));
  return { requis: all.filter((x) => x.mode === 'REQUIS'), informes: all.filter((x) => x.mode === 'INFORME') };
}

function relecteursParDefaut(app, projet) {
  const roles = ['PAIR', 'REFERENT_SSI', 'ARCHI_ENTREPRISE'];
  const fiches = app.store.filter('fiches', (f) => f.projetId === projet.id);
  if (fiches.some((f) => f.type === 'DPO' && f.statut !== 'NON_APPLICABLE')) roles.push('DPO');
  if (fiches.some((f) => f.type === 'SAM' && f.statut !== 'NON_APPLICABLE')) roles.push('SAM');
  return [...new Set((projet.equipe || []).filter((e) => roles.includes(e.role) && e.personneId).map((e) => e.personneId))];
}

function piecesDemande(app, d, dat, v, projet) {
  const base = app.params.urlApplication || '';
  const pieces = [];
  if (v && v.lienSource) pieces.push({ libelle: `${P.libType(app, dat.type)} ${v.numero} (document Word source)`, url: v.lienSource });
  if (v && v.documentId) pieces.push({ libelle: `Copie figée ${v.numero}`, url: `${base}/api/documents/${v.documentId}` });
  pieces.push({ libelle: d.typeComite === 'TASC' ? 'Synthèse de relecture Pré-TASC' : 'Registre de relecture (saisie des remarques)', url: `${base}/#/dats/${dat.id}?onglet=relecture` });
  pieces.push({ libelle: 'Fiches métier applicables (synthèse)', url: `${base}/#/projets/${projet.id}?onglet=fiches` });
  for (const p of d.pieces || []) if (p && p.url) pieces.push({ libelle: p.libelle || p.url, url: p.url });
  return pieces;
}

/** Contenu du courriel limité aux informations diffusables (pas de détail DPO). */
function contenuCourriel(app, d, dat, v, projet, dest) {
  const archi = app.personne(dat.proprietaireId);
  const comite = R.COMITES[d.typeComite];
  const lt = P.libType(app, dat.type);
  const objet = `[Demande ${comite}] ${projet.intitule} • ${lt} ${v.numero} • créneau souhaité le ${fmtDateLong(d.dateSouhaitee, false)}`;
  const fiches = app.store.filter('fiches', (f) => f.projetId === projet.id && f.statut !== 'NON_APPLICABLE');
  const pieces = piecesDemande(app, d, dat, v, projet);
  const corps = [
    'Bonjour,',
    '',
    `Je souhaite inscrire le ${lt} ${v.numero} du projet ${projet.intitule} (${projet.id}) à la ${comite} du ${fmtDateLong(d.dateSouhaitee, false)}.`,
    `L'ordre du jour proposé porte sur ${d.ordreDuJour || (d.typeComite === 'TASC' ? 'la validation du dossier après intégration des remarques de Pré-TASC' : 'la revue contradictoire du dossier par les pairs et les parties prenantes')}.`,
    `Durée proposée : ${d.dureeMin} minutes.`,
    '',
    'Pièces du dossier :',
    ...pieces.map((p) => `  • ${p.libelle} : ${p.url}`),
    '',
    'Fiches métier applicables :',
    ...(fiches.length ? fiches.map((f) => `  • ${R.TYPES_FICHE[f.type]} : ${R.STATUTS_FICHE[f.statut]}${f.type === 'DPO' ? ' (détail réservé à l’espace habilité)' : ''}`) : ['  • aucune fiche applicable déclarée']),
    '',
    `Participants requis : ${dest.requis.map((x) => `${x.nom} (${x.role})`).join(', ') || '—'}`,
    `Pour information : ${dest.informes.map((x) => `${x.nom} (${x.role})`).join(', ') || '—'}`,
    '',
    `Architecte à contacter : ${archi.prenom} ${archi.nom} — ${archi.email}${archi.telephone ? ' — ' + archi.telephone : ''}`,
    '',
    'Cordialement,',
    `${archi.prenom} ${archi.nom}`,
    '',
    '— Message préparé par ArchiTASC. Une demande envoyée ne vaut pas confirmation : le secrétariat TASC confirmera le créneau.',
  ].join('\n');
  return { objet, corps, pieces };
}

/* ----------------------------------------------------------------- Création */

function creerDemande(app, ctx, datId, b) {
  const s = app.store;
  const { dat, projet } = P.exigerDat(app, ctx, datId);
  assert(projet.statut !== 'ARCHIVE', err.rule('Le projet est archivé.'));
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire demande un passage en comité.'));
  assert(['PRE_TASC', 'TASC'].includes(b.typeComite), err.badRequest('Type de comité invalide.'));
  const enCours = s.find('demandes', (d) => d.datId === datId && d.typeComite === b.typeComite && R.DEMANDES_ACTIVES.includes(d.statut));
  assert(!enCours, err.conflict(`Une demande de ${R.COMITES[b.typeComite]} est déjà en cours pour ce DAT (${enCours && enCours.id}).`, { demandeId: enCours && enCours.id }));
  let versionId = b.versionId || dat.versionCouranteId;
  if (b.nouvelleVersion && b.nouvelleVersion.numero) versionId = P.creerVersion(app, ctx, datId, b.nouvelleVersion).id;
  const v = s.get('versions', versionId);
  assert(v && v.datId === datId, err.badRequest('Version candidate invalide.'));
  assert(v.statut !== 'REMPLACEE', err.rule(`La version ${v.numero} a été remplacée.`));
  assert(!isBlank(b.dateSouhaitee), err.badRequest('La date souhaitée est obligatoire.'));
  const dest = calculerDestinataires(app, projet);
  const d = s.insert('demandes', {
    projetId: projet.id, datId, typeComite: b.typeComite, versionId, statut: 'BROUILLON',
    dateSouhaitee: b.dateSouhaitee, dureeMin: Number(b.dureeMin) || app.params.dureesParDefaut[b.typeComite], ordreDuJour: b.ordreDuJour || '',
    pieces: (b.pieces || []).filter((p) => p && p.url), relecteurIds: b.typeComite === 'PRE_TASC' ? (b.relecteurIds || relecteursParDefaut(app, projet)) : [],
    destinataires: { requis: dest.requis.map((x) => x.personneId), informes: dest.informes.map((x) => x.personneId) },
    dateDemande: null, dateConfirmation: null, dateConfirmee: null, dateProposee: null, dateEffective: null, seanceId: null, ordre: null,
    reports: [], substitutions: [], historique: [{ date: ctx.now.toISOString(), par: ctx.user.id, action: 'BROUILLON', detail: '' }],
    courrielId: null, dernierEchec: null, ecartSource: false, decisionId: null, ajournement: null, retrait: null, origineId: b.origineId || null,
  }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId, entite: 'demande', entiteId: d.id, action: 'DEMANDE', libelle: `Demande de ${R.COMITES[b.typeComite]} préparée (${P.libType(app, dat.type)} ${v.numero}, souhaitée le ${fmtDate(b.dateSouhaitee)})` });
  return vueDemande(app, ctx, d);
}

function modifierDemande(app, ctx, id, b) {
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden());
  assert(['BROUILLON', 'A_ENVOYER'].includes(d.statut), err.rule('Une demande envoyée ne se modifie plus : annulez-la ou demandez un report.'));
  const patch = {};
  for (const c of ['dateSouhaitee', 'dureeMin', 'ordreDuJour', 'pieces', 'relecteurIds', 'versionId']) if (b[c] !== undefined) patch[c] = c === 'dureeMin' ? Number(b[c]) : b[c];
  if (patch.versionId) {
    const v = app.store.get('versions', patch.versionId);
    assert(v && v.datId === dat.id && v.statut !== 'REMPLACEE', err.badRequest('Version candidate invalide.'));
  }
  app.store.update('demandes', id, patch, { ...meta(ctx), rev: b._rev });
  return vueDemande(app, ctx, app.store.get('demandes', id));
}

/** Prévisualisation : courriel préparé, destinataires, liens et contrôles. */
function previsualiser(app, ctx, id) {
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  const v = app.store.get('versions', d.versionId);
  const dest = calculerDestinataires(app, projet);
  const sel = d.destinataires || {};
  const marque = (l, ids) => l.map((x) => ({ ...x, retenu: !ids || ids.includes(x.personneId) }));
  const contenu = contenuCourriel(app, d, dat, v, projet, { requis: dest.requis.filter((x) => !sel.requis || sel.requis.includes(x.personneId)), informes: dest.informes.filter((x) => !sel.informes || sel.informes.includes(x.personneId)) });
  return {
    demande: vueDemande(app, ctx, d),
    courriel: {
      de: 'ArchiTASC <no-reply@architasc.example>',
      a: [{ nom: 'Boîte fonctionnelle TASC', email: app.params.boiteTasc }],
      requis: marque(dest.requis, sel.requis),
      informes: marque(dest.informes, sel.informes),
      objet: contenu.objet,
      corps: contenu.corps,
      pieces: contenu.pieces,
      avertissement: 'Le courriel ne contient que des informations diffusables : le détail des fiches DPO reste dans l’espace habilité.',
    },
    eligibilite: eligibilite(app, dat, d.typeComite, d.versionId),
    controle: d.typeComite === 'TASC' ? lazy.relecture().controlePresentation(app, dat, d.versionId) : null,
  };
}

function envoyer(app, ctx, id, b = {}) {
  const s = app.store;
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire envoie la demande.'));
  if (['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut)) {
    // Relance après incident : aucune nouvelle demande, aucun doublon.
    return { ok: true, doublon: true, message: 'Demande déjà envoyée : aucun nouvel envoi effectué.', demande: vueDemande(app, ctx, d) };
  }
  assert(['BROUILLON', 'A_ENVOYER'].includes(d.statut), err.rule('Cette demande ne peut plus être envoyée.'));
  assert(b.confirme === true, err.badRequest('Vérifiez la liste des destinataires et les liens, puis confirmez l’envoi.'));
  const elig = eligibilite(app, dat, d.typeComite, d.versionId);
  assert(elig.ok, err.rule(elig.motifs.join(' '), { eligibilite: elig }));
  if (d.typeComite === 'TASC') {
    const c = lazy.relecture().controlePresentation(app, dat, d.versionId);
    const bloquants = c.motifs.filter((m) => m.niveau === 'BLOQUANT');
    assert(!bloquants.length, err.rule(`Présentation en TASC impossible : ${bloquants.map((m) => m.message).join(' ')}`, { controle: c }));
  }
  const v = s.get('versions', d.versionId);
  const dest = calculerDestinataires(app, projet);
  const requis = dest.requis.filter((x) => !b.requis || b.requis.includes(x.personneId));
  const informes = dest.informes.filter((x) => !b.informes || b.informes.includes(x.personneId));
  const contenu = contenuCourriel(app, d, dat, v, projet, { requis, informes });
  const res = Courriel.envoyer(app, ctx, {
    cle: `demande:${d.id}:envoi`, type: 'DEMANDE', objet: contenu.objet, corps: contenu.corps,
    a: [{ nom: 'Boîte fonctionnelle TASC', email: app.params.boiteTasc }], cc: requis, informes,
    projetId: projet.id, datId: dat.id, demandeId: d.id,
  });
  const destinataires = { requis: requis.map((x) => x.personneId), informes: informes.map((x) => x.personneId) };
  if (!res.ok) {
    s.update('demandes', id, { statut: 'A_ENVOYER', dernierEchec: { date: ctx.now.toISOString(), erreur: res.erreur }, destinataires, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'ECHEC_ENVOI', detail: res.erreur }] }, meta(ctx));
    app.notifier(ctx, [ctx.user.id], `Échec d'envoi de la demande ${d.id} : ${res.erreur}`, `#/dats/${dat.id}?onglet=passages`);
    return { ok: false, erreur: res.erreur, demande: vueDemande(app, ctx, s.get('demandes', id)) };
  }
  // Identification de la version exacte soumise (copie figée si disponible).
  const vPatch = { figeeLe: ctx.now.toISOString(), identifiantSource: v.identifiantSource || v.numero, empreinte: v.empreinte || `sharepoint:${v.identifiantSource || v.numero}` };
  if (v.statut === 'BROUILLON') vPatch.statut = 'SOUMISE';
  s.update('versions', v.id, vPatch, meta(ctx));
  s.update('demandes', id, {
    statut: 'ENVOYEE', dateDemande: ctx.today, dateDemandeTs: ctx.now.toISOString(), courrielId: res.courriel.id, dernierEchec: null, destinataires,
    historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'ENVOI', detail: res.courriel.id }],
  }, meta(ctx));
  if (d.typeComite === 'PRE_TASC') {
    for (const rid of d.relecteurIds || []) {
      if (!s.find('avis', (a) => a.demandeId === d.id && a.relecteurId === rid)) {
        s.insert('avis', { demandeId: d.id, projetId: projet.id, datId: dat.id, relecteurId: rid, roleEquipe: lazy.relecture().roleRelecteur(projet, rid), statut: 'ATTENDU', dateAvis: null, commentaire: '' }, meta(ctx));
      }
    }
    app.notifier(ctx, d.relecteurIds, `Avis attendu : ${P.libType(app, dat.type)} ${v.numero} — ${projet.intitule}`, `#/dats/${dat.id}?onglet=relecture`);
  }
  recalculerEtape(app, ctx, dat.id);
  const secretaires = s.filter('personnes', (p) => (p.roles || []).includes('SECRETARIAT')).map((p) => p.id);
  app.notifier(ctx, secretaires, `Nouvelle demande de ${R.COMITES[d.typeComite]} à planifier : ${projet.intitule} (${P.libType(app, dat.type)} ${v.numero})`, '#/seances?onglet=demandes');
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'ENVOI', libelle: `Demande de ${R.COMITES[d.typeComite]} envoyée (${P.libType(app, dat.type)} ${v.numero})`, apres: { courriel: res.courriel.id, requis: requis.length, informes: informes.length } });
  return { ok: true, doublon: !!res.doublon, message: 'Demande envoyée', demande: vueDemande(app, ctx, s.get('demandes', id)) };
}

/* ----------------------------------------------------------- Planification */

function heureMin(h) {
  const [a, b] = String(h || '09:00').split(':').map(Number);
  return a * 60 + (b || 0);
}

/** Signale les chevauchements connus avant confirmation d'un créneau. */
function verifierCreneau(app, ctx, b) {
  const s = app.store;
  const alertes = [];
  let date = b.date;
  let heure = b.heure;
  let duree = Number(b.dureeMin) || 60;
  let seanceId = b.seanceId || null;
  if (seanceId) {
    const se = s.get('seances', seanceId);
    if (se) { date = se.date; heure = se.heure; duree = se.dureeMin; }
  }
  if (!date) return { alertes };
  const debut = heureMin(heure);
  const fin = debut + duree;
  const demande = b.demandeId ? s.get('demandes', b.demandeId) : null;
  const personnes = demande ? [...(demande.destinataires.requis || []), ...(demande.relecteurIds || [])] : [];
  if (demande && demande.dateSouhaitee && demande.dateSouhaitee !== date) alertes.push({ niveau: 'INFO', message: `Créneau différent de la date souhaitée (${fmtDate(demande.dateSouhaitee)}).` });
  for (const se of s.filter('seances', (x) => x.statut === 'PLANIFIEE' && x.date === date && x.id !== seanceId)) {
    const d2 = heureMin(se.heure);
    const f2 = d2 + se.dureeMin;
    if (debut < f2 && d2 < fin) {
      alertes.push({ niveau: 'ATTENTION', message: `Chevauchement avec la séance ${R.COMITES[se.type]} du ${fmtDate(se.date)} ${se.heure}–${minHeure(f2)} (${se.lieu || 'lieu à préciser'}).` });
      const inscrits = s.filter('demandes', (d) => d.seanceId === se.id && d.statut === 'CONFIRMEE');
      const occupes = new Set(inscrits.flatMap((d) => [...(d.destinataires.requis || []), ...(d.relecteurIds || [])]));
      for (const pid of personnes) if (occupes.has(pid)) alertes.push({ niveau: 'ATTENTION', message: `${app.nom(pid)} est attendu(e) à cette autre séance au même moment.` });
    }
  }
  if (seanceId) {
    const se = s.get('seances', seanceId);
    const charge = s.filter('demandes', (d) => d.seanceId === seanceId && d.statut === 'CONFIRMEE').reduce((n, d) => n + (d.dureeMin || 0), 0) + (demande ? demande.dureeMin : 0);
    if (se && charge > se.dureeMin) alertes.push({ niveau: 'ATTENTION', message: `L'ordre du jour (${charge} min) dépasserait la durée de la séance (${se.dureeMin} min).` });
  }
  if (date < ctx.today) alertes.push({ niveau: 'ATTENTION', message: 'Le créneau choisi est dans le passé.' });
  return { alertes };
}

function minHeure(m) {
  return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
}

function inviteIds(d, dat) {
  return [...new Set([...(d.destinataires.requis || []), ...(d.destinataires.informes || []), ...(d.relecteurIds || []), dat.proprietaireId])];
}

function versDest(app, ids) {
  return ids.map((id) => Courriel.destinataire(app, id)).filter(Boolean);
}

function confirmer(app, ctx, id, b) {
  const s = app.store;
  const Seances = lazy.seances();
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPlanifier(ctx), err.forbidden('Seul le secrétariat TASC confirme un créneau.'));
  assert(['ENVOYEE', 'CONTRE_PROPOSITION'].includes(d.statut), err.rule('Seule une demande envoyée peut être confirmée.'));
  let seance;
  if (b.seanceId) {
    seance = s.get('seances', b.seanceId);
    assert(seance && seance.statut === 'PLANIFIEE', err.badRequest('Séance invalide ou non planifiée.'));
    assert(seance.type === d.typeComite, err.rule(`Cette séance est une ${R.COMITES[seance.type]}.`));
  } else {
    assert(!isBlank(b.date), err.badRequest('Choisissez une séance existante ou un nouveau créneau.'));
    seance = Seances.creerSeance(app, ctx, { type: d.typeComite, date: b.date, heure: b.heure, dureeMin: b.dureeMin, lieu: b.lieu, presidentId: b.presidentId, delegataireId: b.delegataireId });
  }
  const { alertes } = verifierCreneau(app, ctx, { seanceId: seance.id, demandeId: id });
  const ordre = Math.max(0, ...s.filter('demandes', (x) => x.seanceId === seance.id && x.statut === 'CONFIRMEE').map((x) => x.ordre || 0)) + 1;
  s.update('demandes', id, {
    statut: 'CONFIRMEE', seanceId: seance.id, dateConfirmee: seance.date, dateConfirmation: ctx.today, dateConfirmationTs: ctx.now.toISOString(), ordre,
    historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'CONFIRMATION', detail: `${seance.id} du ${fmtDate(seance.date)} ${seance.heure}` }],
  }, { ...meta(ctx), rev: b._rev });
  recalculerEtape(app, ctx, dat.id);
  const v = s.get('versions', d.versionId);
  const lt = `${P.libType(app, dat.type)} ${v.numero}`;
  const res = Courriel.envoyer(app, ctx, {
    cle: `demande:${id}:confirmation:${seance.id}`, type: 'CONFIRMATION',
    objet: `[Confirmation ${R.COMITES[d.typeComite]}] ${projet.intitule} • ${lt} • ${fmtDateLong(seance.date)} à ${seance.heure}`,
    corps: [
      'Bonjour,', '',
      `Le passage du ${lt} du projet ${projet.intitule} (${projet.id}) est confirmé à la ${R.COMITES[d.typeComite]} du ${fmtDateLong(seance.date)} à ${seance.heure} (${seance.lieu || 'lieu à préciser'}).`,
      `Position à l'ordre du jour : ${ordre}. Durée prévue : ${d.dureeMin} minutes.`, '',
      `Dossier : ${app.params.urlApplication}/#/dats/${dat.id}`, '',
      'Le secrétariat TASC',
    ].join('\n'),
    a: versDest(app, [dat.proprietaireId]), cc: versDest(app, (d.destinataires.requis || []).filter((x) => x !== dat.proprietaireId)), informes: versDest(app, d.destinataires.informes || []),
    projetId: projet.id, datId: dat.id, demandeId: id, seanceId: seance.id,
    ics: Seances.ics(app, seance, { titre: `${R.COMITES[seance.type]} — ${projet.intitule} (${lt})`, sequence: 0 }),
  });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'CONFIRMATION', libelle: `Créneau confirmé : ${R.COMITES[d.typeComite]} du ${fmtDate(seance.date)} ${seance.heure}`, avant: { statut: d.statut, dateSouhaitee: d.dateSouhaitee }, apres: { statut: 'CONFIRMEE', seance: seance.id, date: seance.date, delaiReservationJours: d.dateDemande ? diffDays(d.dateDemande, ctx.today) : null } });
  return { demande: vueDemande(app, ctx, s.get('demandes', id)), seance: Seances.resumeSeance(app, seance), alertes, courriel: { ok: res.ok, erreur: res.erreur } };
}

function proposerDate(app, ctx, id, b) {
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPlanifier(ctx), err.forbidden());
  assert(['ENVOYEE', 'CONTRE_PROPOSITION'].includes(d.statut), err.rule('Seule une demande envoyée peut recevoir une autre date.'));
  assert(!isBlank(b.date), err.badRequest('Indiquez la date proposée.'));
  app.store.update('demandes', id, {
    statut: 'CONTRE_PROPOSITION', dateProposee: b.date, commentaireProposition: b.commentaire || '',
    historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'AUTRE_DATE', detail: `${fmtDate(b.date)} ${b.commentaire || ''}` }],
  }, meta(ctx));
  recalculerEtape(app, ctx, dat.id);
  const v = app.store.get('versions', d.versionId);
  Courriel.envoyer(app, ctx, {
    cle: `demande:${id}:proposition:${b.date}`, type: 'PROPOSITION',
    objet: `[${R.COMITES[d.typeComite]}] Autre date proposée pour ${projet.intitule} • ${P.libType(app, dat.type)} ${v.numero}`,
    corps: `Bonjour,\n\nLe créneau souhaité (${fmtDateLong(d.dateSouhaitee)}) n'est pas disponible. Le secrétariat propose le ${fmtDateLong(b.date)}.\n${b.commentaire || ''}\n\nMerci d'accepter la proposition depuis le dossier : ${app.params.urlApplication}/#/dats/${dat.id}?onglet=passages\n\nLe secrétariat TASC`,
    a: versDest(app, [dat.proprietaireId]), projetId: projet.id, datId: dat.id, demandeId: id,
  });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'AUTRE_DATE', libelle: `Autre date proposée : ${fmtDate(b.date)}`, avant: { dateSouhaitee: d.dateSouhaitee }, apres: { dateProposee: b.date, commentaire: b.commentaire || '' } });
  return vueDemande(app, ctx, app.store.get('demandes', id));
}

function accepterProposition(app, ctx, id) {
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden());
  assert(d.statut === 'CONTRE_PROPOSITION', err.rule('Aucune proposition en attente.'));
  app.store.update('demandes', id, {
    statut: 'ENVOYEE', dateSouhaitee: d.dateProposee, dateSouhaiteeInitiale: d.dateSouhaiteeInitiale || d.dateSouhaitee,
    historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'PROPOSITION_ACCEPTEE', detail: fmtDate(d.dateProposee) }],
  }, meta(ctx));
  recalculerEtape(app, ctx, dat.id);
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'PROPOSITION_ACCEPTEE', libelle: `Date proposée acceptée (${fmtDate(d.dateProposee)})` });
  return vueDemande(app, ctx, app.store.get('demandes', id));
}

/** Report : le créneau initial, le motif et le nouveau créneau sont conservés. */
function reporter(app, ctx, id, b) {
  const s = app.store;
  const Seances = lazy.seances();
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPlanifier(ctx), err.forbidden('Seul le secrétariat reporte un passage.'));
  assert(d.statut === 'CONFIRMEE', err.rule('Seul un passage confirmé peut être reporté.'));
  assert(!isBlank(b.motif), err.badRequest('Le motif du report est obligatoire.'));
  const ancienne = s.get('seances', d.seanceId);
  let nouvelle;
  if (b.seanceId) {
    nouvelle = s.get('seances', b.seanceId);
    assert(nouvelle && nouvelle.statut === 'PLANIFIEE' && nouvelle.type === d.typeComite, err.badRequest('Séance cible invalide.'));
  } else {
    assert(!isBlank(b.date), err.badRequest('Indiquez le nouveau créneau.'));
    nouvelle = Seances.creerSeance(app, ctx, { type: d.typeComite, date: b.date, heure: b.heure || ancienne.heure, dureeMin: b.dureeMin || ancienne.dureeMin, lieu: b.lieu || ancienne.lieu, presidentId: ancienne.presidentId, delegataireId: ancienne.delegataireId });
  }
  assert(nouvelle.id !== ancienne.id, err.badRequest('Choisissez un autre créneau.'));
  const report = {
    date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif.trim(),
    ancienneSeanceId: ancienne.id, ancienneDate: ancienne.date, ancienneHeure: ancienne.heure,
    nouvelleSeanceId: nouvelle.id, nouvelleDate: nouvelle.date, nouvelleHeure: nouvelle.heure,
  };
  const reports = [...(d.reports || []), report];
  const ordre = Math.max(0, ...s.filter('demandes', (x) => x.seanceId === nouvelle.id && x.statut === 'CONFIRMEE').map((x) => x.ordre || 0)) + 1;
  s.update('demandes', id, { seanceId: nouvelle.id, dateConfirmee: nouvelle.date, ordre, reports, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'REPORT', detail: `${fmtDate(ancienne.date)} → ${fmtDate(nouvelle.date)} : ${b.motif}` }] }, meta(ctx));
  const v = s.get('versions', d.versionId);
  const lt = `${P.libType(app, dat.type)} ${v.numero}`;
  const res = Courriel.envoyer(app, ctx, {
    cle: `demande:${id}:report:${reports.length}`, type: 'REPORT',
    objet: `[Report ${R.COMITES[d.typeComite]}] ${projet.intitule} • ${lt} • nouveau créneau le ${fmtDateLong(nouvelle.date)}`,
    corps: [
      'Bonjour,', '',
      `Le passage du ${lt} du projet ${projet.intitule} prévu le ${fmtDateLong(ancienne.date)} à ${ancienne.heure} est reporté au ${fmtDateLong(nouvelle.date)} à ${nouvelle.heure} (${nouvelle.lieu || 'lieu à préciser'}).`,
      `Motif : ${b.motif}`, '', 'Le secrétariat TASC',
    ].join('\n'),
    a: versDest(app, [dat.proprietaireId]), cc: versDest(app, inviteIds(d, dat).filter((x) => x !== dat.proprietaireId)),
    projetId: projet.id, datId: dat.id, demandeId: id, seanceId: nouvelle.id,
    ics: Seances.ics(app, nouvelle, { titre: `${R.COMITES[nouvelle.type]} — ${projet.intitule} (${lt})`, sequence: reports.length, uid: `${id}@architasc` }),
  });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'REPORT', libelle: `Passage reporté du ${fmtDate(ancienne.date)} au ${fmtDate(nouvelle.date)}`, avant: { seance: ancienne.id, date: ancienne.date, heure: ancienne.heure }, apres: { seance: nouvelle.id, date: nouvelle.date, heure: nouvelle.heure, motif: b.motif }, sensible: true });
  return { demande: vueDemande(app, ctx, s.get('demandes', id)), courriel: { ok: res.ok, erreur: res.erreur } };
}

function annuler(app, ctx, id, b = {}) {
  const s = app.store;
  const Seances = lazy.seances();
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  const pilote = H.peutPiloterDat(ctx, projet, dat);
  assert(pilote || H.peutPlanifier(ctx), err.forbidden());
  assert(R.DEMANDES_ACTIVES.includes(d.statut), err.rule('Cette demande n’est plus active.'));
  if (d.statut === 'CONFIRMEE') assert(H.peutPlanifier(ctx) || pilote, err.forbidden());
  const envoyee = ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut);
  if (envoyee) assert(!isBlank(b.motif), err.badRequest("Le motif d'annulation est obligatoire."));
  s.update('demandes', id, {
    statut: 'ANNULEE', motifAnnulation: b.motif || 'Brouillon abandonné', annuleLe: ctx.now.toISOString(), annulePar: ctx.user.id, ordre: null,
    historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'ANNULATION', detail: b.motif || '' }],
  }, meta(ctx));
  recalculerEtape(app, ctx, dat.id);
  let courriel = null;
  if (envoyee) {
    const v = s.get('versions', d.versionId);
    const seance = d.statut === 'CONFIRMEE' ? s.get('seances', d.seanceId) : null;
    const lt = `${P.libType(app, dat.type)} ${v.numero}`;
    courriel = Courriel.envoyer(app, ctx, {
      cle: `demande:${id}:annulation`, type: 'ANNULATION',
      objet: `[Annulation ${R.COMITES[d.typeComite]}] ${projet.intitule} • ${lt}`,
      corps: `Bonjour,\n\nLe passage du ${lt} du projet ${projet.intitule}${seance ? ` prévu le ${fmtDateLong(seance.date)} à ${seance.heure}` : ''} est annulé et retiré de l'ordre du jour.\nMotif : ${b.motif}\n\nArchiTASC`,
      a: [{ nom: 'Boîte fonctionnelle TASC', email: app.params.boiteTasc }], cc: versDest(app, inviteIds(d, dat)),
      projetId: projet.id, datId: dat.id, demandeId: id, seanceId: seance ? seance.id : null,
      ics: seance ? Seances.ics(app, seance, { titre: `${R.COMITES[seance.type]} — ${projet.intitule} (${lt})`, annulation: true, sequence: (d.reports || []).length + 1, uid: `${id}@architasc` }) : null,
    });
  }
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'ANNULATION', libelle: `Demande de ${R.COMITES[d.typeComite]} annulée`, avant: { statut: d.statut }, apres: { statut: 'ANNULEE', motif: b.motif || '' }, sensible: envoyee });
  return { demande: vueDemande(app, ctx, s.get('demandes', id)), courriel: courriel && { ok: courriel.ok, erreur: courriel.erreur } };
}

/** Substitution explicite de la version candidate (source modifiée avant la séance). */
function substituer(app, ctx, id, b) {
  const s = app.store;
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire substitue la version.'));
  assert(['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut), err.rule('Substitution possible uniquement sur une demande envoyée ou confirmée.'));
  assert(!isBlank(b.motif), err.badRequest('Le motif de substitution est obligatoire.'));
  let nv;
  if (b.nouvelleVersion && b.nouvelleVersion.numero) nv = P.creerVersion(app, ctx, dat.id, b.nouvelleVersion);
  else nv = s.get('versions', b.versionId);
  assert(nv && nv.datId === dat.id && nv.id !== d.versionId && nv.statut !== 'REMPLACEE', err.badRequest('Choisissez une autre version du DAT.'));
  const ancienne = s.get('versions', d.versionId);
  const trace = { date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, ancienneVersionId: ancienne.id, ancienne: ancienne.numero, nouvelleVersionId: nv.id, nouvelle: nv.numero };
  s.update('versions', ancienne.id, { statut: 'REMPLACEE', substitutions: [...(ancienne.substitutions || []), { ...trace, sens: 'REMPLACEE_PAR' }] }, meta(ctx));
  s.update('versions', nv.id, { statut: 'SOUMISE', figeeLe: ctx.now.toISOString(), identifiantSource: nv.identifiantSource || nv.numero, empreinte: nv.empreinte || `sharepoint:${nv.identifiantSource || nv.numero}`, ecartSource: null, substitutions: [...(nv.substitutions || []), { ...trace, sens: 'REMPLACE' }] }, meta(ctx));
  s.update('demandes', id, { versionId: nv.id, ecartSource: false, substitutions: [...(d.substitutions || []), trace], historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'SUBSTITUTION', detail: `${ancienne.numero} → ${nv.numero}` }] }, meta(ctx));
  s.update('dats', dat.id, { versionCouranteId: nv.id }, meta(ctx));
  const relecteurs = s.filter('avis', (a) => a.demandeId === id).map((a) => a.relecteurId);
  const lt = P.libType(app, dat.type);
  Courriel.envoyer(app, ctx, {
    cle: `demande:${id}:substitution:${nv.id}`, type: 'SUBSTITUTION',
    objet: `[${R.COMITES[d.typeComite]}] Substitution de version : ${projet.intitule} • ${lt} ${ancienne.numero} → ${nv.numero}`,
    corps: `Bonjour,\n\nLa version soumise ${ancienne.numero} du ${lt} (${projet.intitule}) est remplacée par la version ${nv.numero}.\nMotif : ${b.motif}\nLa version ${ancienne.numero} et les remarques qui la concernent restent consultables.\n\nDossier : ${app.params.urlApplication}/#/dats/${dat.id}?onglet=versions\n\nArchiTASC`,
    a: [{ nom: 'Boîte fonctionnelle TASC', email: app.params.boiteTasc }], cc: versDest(app, relecteurs),
    projetId: projet.id, datId: dat.id, demandeId: id,
  });
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'SUBSTITUTION', libelle: `Version substituée : ${ancienne.numero} → ${nv.numero}`, avant: { version: ancienne.numero }, apres: { version: nv.numero, motif: b.motif }, sensible: true });
  return vueDemande(app, ctx, s.get('demandes', id));
}

/** Maintien de la version soumise malgré la modification de la source (copie figée). */
function maintenirVersion(app, ctx, id, b) {
  const s = app.store;
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden());
  assert(d.ecartSource, err.rule('Aucun écart de source à traiter.'));
  assert(!isBlank(b.motif), err.badRequest('Motivez le maintien de la version soumise.'));
  const v = s.get('versions', d.versionId);
  assert(v.documentId, err.rule('Aucune copie figée de la version soumise : la substitution est nécessaire pour reconstituer la décision.'));
  s.update('versions', v.id, { ecartSource: null, maintiens: [...(v.maintiens || []), { date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, ecart: v.ecartSource }] }, meta(ctx));
  s.update('demandes', id, { ecartSource: false, historique: [...d.historique, { date: ctx.now.toISOString(), par: ctx.user.id, action: 'MAINTIEN_VERSION', detail: b.motif }] }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: id, action: 'MAINTIEN_VERSION', libelle: `Version ${v.numero} maintenue (copie figée) malgré la modification de la source`, apres: { motif: b.motif }, sensible: true });
  return vueDemande(app, ctx, s.get('demandes', id));
}

/** Réinscription d'un point retiré, ajourné ou annulé sans ressaisie. */
function reinscrire(app, ctx, id, b = {}) {
  const s = app.store;
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPlanifier(ctx) || H.peutPiloterDat(ctx, projet, dat), err.forbidden());
  assert(['RETIREE', 'AJOURNEE', 'ANNULEE'].includes(d.statut), err.rule('Seul un point retiré, ajourné ou annulé peut être réinscrit.'));
  const active = s.find('demandes', (x) => x.datId === dat.id && x.typeComite === d.typeComite && R.DEMANDES_ACTIVES.includes(x.statut));
  assert(!active, err.conflict(`Une demande de ${R.COMITES[d.typeComite]} est déjà active (${active && active.id}).`));
  let versionId = b.versionId || d.versionId;
  const v = s.get('versions', versionId);
  if (!v || v.statut === 'REMPLACEE') versionId = dat.versionCouranteId;
  const nd = s.insert('demandes', {
    projetId: projet.id, datId: dat.id, typeComite: d.typeComite, versionId, statut: 'ENVOYEE',
    dateSouhaitee: b.dateSouhaitee || addDays(ctx.today, 14), dureeMin: d.dureeMin, ordreDuJour: d.ordreDuJour, pieces: d.pieces || [], relecteurIds: d.relecteurIds || [],
    destinataires: d.destinataires, dateDemande: ctx.today, dateDemandeTs: ctx.now.toISOString(), dateConfirmation: null, dateConfirmee: null, dateProposee: null, dateEffective: null,
    seanceId: null, ordre: null, reports: [], substitutions: [], courrielId: d.courrielId, dernierEchec: null, ecartSource: false, decisionId: null, ajournement: null, retrait: null,
    origineId: d.id, historique: [{ date: ctx.now.toISOString(), par: ctx.user.id, action: 'REINSCRIPTION', detail: `Réinscription de ${d.id}` }],
  }, meta(ctx));
  s.update('demandes', id, { reinscriptionId: nd.id }, meta(ctx));
  if (d.typeComite === 'PRE_TASC') {
    for (const a of s.filter('avis', (x) => x.demandeId === d.id)) {
      s.insert('avis', { demandeId: nd.id, projetId: projet.id, datId: dat.id, relecteurId: a.relecteurId, roleEquipe: a.roleEquipe, statut: a.statut === 'SANS_REMARQUE' ? 'SANS_REMARQUE' : a.statut, dateAvis: a.dateAvis, commentaire: a.commentaire }, meta(ctx));
    }
  }
  recalculerEtape(app, ctx, dat.id);
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'demande', entiteId: nd.id, action: 'REINSCRIPTION', libelle: `Point réinscrit (${d.id} → ${nd.id}) en attente de planification` });
  return vueDemande(app, ctx, nd);
}

function ajouterRelecteurs(app, ctx, id, b) {
  const s = app.store;
  const { d, dat, projet } = exigerDemande(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat) || H.peutPlanifier(ctx), err.forbidden());
  assert(d.typeComite === 'PRE_TASC', err.rule('Les relecteurs concernent la Pré-TASC.'));
  const ids = (b.relecteurIds || []).filter((x) => app.personne(x));
  const relecteurIds = [...new Set([...(d.relecteurIds || []), ...ids])];
  s.update('demandes', id, { relecteurIds }, meta(ctx));
  if (!['BROUILLON', 'A_ENVOYER'].includes(d.statut)) {
    for (const rid of ids) if (!s.find('avis', (a) => a.demandeId === id && a.relecteurId === rid)) {
      s.insert('avis', { demandeId: id, projetId: projet.id, datId: dat.id, relecteurId: rid, roleEquipe: lazy.relecture().roleRelecteur(projet, rid), statut: 'ATTENDU', dateAvis: null, commentaire: '' }, meta(ctx));
    }
    app.notifier(ctx, ids, `Avis attendu : ${P.libType(app, dat.type)} — ${projet.intitule}`, `#/dats/${dat.id}?onglet=relecture`);
  }
  return vueDemande(app, ctx, s.get('demandes', id));
}

/* -------------------------------------------------------------------- Vues */

function vueDemande(app, ctx, d, { leger = false } = {}) {
  const s = app.store;
  const dat = s.get('dats', d.datId);
  const projet = s.get('projets', d.projetId);
  const v = s.get('versions', d.versionId);
  const seance = d.seanceId ? s.get('seances', d.seanceId) : null;
  const dec = d.decisionId ? s.get('decisions', d.decisionId) : null;
  const pilote = H.peutPiloterDat(ctx, projet, dat);
  const planif = H.peutPlanifier(ctx);
  const out = {
    id: d.id, typeComite: d.typeComite, libelleComite: R.COMITES[d.typeComite], statut: d.statut, libelleStatut: R.STATUTS_DEMANDE[d.statut],
    projet: { id: projet.id, intitule: projet.intitule }, dat: { id: dat.id, type: dat.type, libelleType: P.libType(app, dat.type), titre: dat.titre, avancement: dat.avancement, proprietaire: app.nom(dat.proprietaireId), proprietaireId: dat.proprietaireId },
    version: v ? { id: v.id, numero: v.numero, statut: v.statut, lienSource: v.lienSource, document: P.documentVue(app, v.documentId), identifiantSource: v.identifiantSource, ecartSource: v.ecartSource } : null,
    dateSouhaitee: d.dateSouhaitee, dateSouhaiteeInitiale: d.dateSouhaiteeInitiale || null, dureeMin: d.dureeMin, ordreDuJour: d.ordreDuJour, dateDemande: d.dateDemande,
    dateConfirmation: d.dateConfirmation, dateConfirmee: seance && ['CONFIRMEE', 'EXAMINEE', 'AJOURNEE', 'RETIREE'].includes(d.statut) ? seance.date : d.dateConfirmee,
    dateProposee: d.dateProposee, commentaireProposition: d.commentaireProposition || '', dateEffective: d.dateEffective,
    delaiReservation: d.dateDemande && d.dateConfirmation ? diffDays(d.dateDemande, d.dateConfirmation) : null,
    seance: seance ? { id: seance.id, date: seance.date, heure: seance.heure, lieu: seance.lieu, statut: seance.statut, type: seance.type } : null,
    ordre: d.ordre, reports: (d.reports || []).map((r) => ({ ...r, parNom: app.nom(r.par) })), substitutions: (d.substitutions || []).map((r) => ({ ...r, parNom: app.nom(r.par) })),
    dernierEchec: d.dernierEchec, ecartSource: !!d.ecartSource, motifAnnulation: d.motifAnnulation || null,
    decision: dec ? { id: dec.id, issue: dec.issue, libelle: R.ISSUES[dec.issue], date: dec.date } : null,
    ajournement: d.ajournement, retrait: d.retrait, origineId: d.origineId, reinscriptionId: d.reinscriptionId || null,
    enRetard: ['ENVOYEE', 'CONTRE_PROPOSITION'].includes(d.statut) && d.dateSouhaitee < ctx.today,
    droits: {
      modifier: pilote && ['BROUILLON', 'A_ENVOYER'].includes(d.statut),
      envoyer: pilote && ['BROUILLON', 'A_ENVOYER'].includes(d.statut),
      annuler: (pilote || planif) && R.DEMANDES_ACTIVES.includes(d.statut),
      substituer: pilote && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut),
      planifier: planif && ['ENVOYEE', 'CONTRE_PROPOSITION'].includes(d.statut),
      reporter: planif && d.statut === 'CONFIRMEE',
      accepterProposition: pilote && d.statut === 'CONTRE_PROPOSITION',
      reinscrire: (planif || pilote) && ['RETIREE', 'AJOURNEE', 'ANNULEE'].includes(d.statut) && !d.reinscriptionId,
    },
  };
  if (!leger) {
    out.eligibilite = eligibilite(app, dat, d.typeComite, d.versionId);
    out.relecteurs = (d.relecteurIds || []).map((id) => ({ id, nom: app.nom(id) }));
    out.avis = s.filter('avis', (a) => a.demandeId === d.id).map((a) => lazy.relecture().avisVue(app, a));
    out.destinataires = { requis: (d.destinataires.requis || []).map((id) => ({ id, nom: app.nom(id) })), informes: (d.destinataires.informes || []).map((id) => ({ id, nom: app.nom(id) })) };
    out.pieces = d.pieces || [];
    out.historique = (d.historique || []).map((h) => ({ ...h, parNom: app.nom(h.par) }));
  }
  return out;
}

function listerDemandes(app, ctx, q = {}) {
  const visibles = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  let l = app.store.filter('demandes', (d) => visibles.has(d.projetId));
  if (q.statut) { const st = String(q.statut).split(','); l = l.filter((d) => st.includes(d.statut)); }
  if (q.type) l = l.filter((d) => d.typeComite === q.type);
  if (q.aPlanifier) l = l.filter((d) => R.DEMANDES_A_PLANIFIER.includes(d.statut));
  return l.sort((a, b) => (a.dateSouhaitee || '').localeCompare(b.dateSouhaitee || '')).map((d) => vueDemande(app, ctx, d));
}

module.exports = {
  recalculerEtape, eligibilite, calculerDestinataires, relecteursParDefaut, contenuCourriel, creerDemande, modifierDemande, previsualiser, envoyer,
  verifierCreneau, confirmer, proposerDate, accepterProposition, reporter, annuler, substituer, maintenirVersion, reinscrire, ajouterRelecteurs,
  vueDemande, listerDemandes, versDest, inviteIds, exigerDemande,
};
