'use strict';
/**
 * Chapitre 1 — Portefeuille et fiche projet ; Chapitre 2 (étape 1) — Rédaction des DAT.
 */
const { err, assert, isBlank, normalize, fmtDate } = require('../core/util');
const R = require('./referentiel');
const H = require('./habilitations');
const SP = require('../services/sharepoint');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });

function libType(app, type) {
  return (app.params.typesDat[type] && app.params.typesDat[type].libelle) || `DAT-${type}`;
}

function libDat(app, dat, version) {
  return `${libType(app, dat.type)}${version ? ' ' + version.numero : ''}`;
}

function exigerProjet(app, ctx, id) {
  const p = app.store.get('projets', id);
  H.exigerVueProjet(ctx, p);
  return p;
}

function exigerDat(app, ctx, id) {
  const d = app.store.get('dats', id);
  if (!d) throw err.notFound('DAT introuvable.');
  const p = exigerProjet(app, ctx, d.projetId);
  return { dat: d, projet: p };
}

function genererIdProjet(app, today) {
  const year = today.slice(0, 4);
  const nums = app.store.filter('projets', (p) => p.id.startsWith(`PRJ-${year}-`)).map((p) => parseInt(p.id.slice(9), 10)).filter(Number.isFinite);
  let n = Math.max(0, ...nums) + 1;
  let id;
  do { id = `PRJ-${year}-${String(n++).padStart(3, '0')}`; } while (app.store.get('projets', id));
  return id;
}

/* ------------------------------------------------------------------ Projets */

function creerProjet(app, ctx, b) {
  assert(H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul le responsable de département crée ou reprend un projet.'));
  assert(!isBlank(b.intitule), err.badRequest("L'intitulé du projet est obligatoire."));
  assert(!isBlank(b.entite), err.badRequest("L'entité est obligatoire."));
  assert(app.personne(b.architecteReferentId), err.badRequest('Choisissez un architecte référent dans l’annuaire.'));
  const id = isBlank(b.code) ? genererIdProjet(app, ctx.today) : String(b.code).trim().toUpperCase();
  assert(/^[A-Z0-9][A-Z0-9_.-]{2,40}$/.test(id), err.badRequest('Identifiant projet invalide (lettres, chiffres, tirets).'));
  assert(!app.store.get('projets', id), err.conflict(`L'identifiant ${id} est déjà attribué. Reprenez le projet existant.`, { existantId: id }));
  const doublon = app.store.find('projets', (p) => normalize(p.intitule) === normalize(b.intitule));
  if (doublon && !b.forcer) {
    throw err.conflict(`Un projet porte déjà cet intitulé (${doublon.id}). Reprenez-le ou confirmez la création d'un nouveau projet.`, { doublonId: doublon.id });
  }
  const equipe = R.ROLES_EQUIPE.map((r) => ({ role: r.code, personneId: r.code === 'ARCHITECTE_SI' ? b.architecteReferentId : null, suppleantId: null }));
  const projet = app.store.insert('projets', {
    id,
    intitule: b.intitule.trim(),
    entite: b.entite,
    objectif: b.objectif || '',
    phase: b.phase || 'Cadrage',
    statut: 'ACTIF',
    pointBloquant: '',
    architecteReferentId: b.architecteReferentId,
    affectations: [{ personneId: b.architecteReferentId, debut: ctx.today, fin: null, par: ctx.user.id, motif: 'Affectation initiale' }],
    equipe,
    reprise: b.reprise || null,
  }, meta(ctx));
  app.log(ctx, { projetId: id, entite: 'projet', entiteId: id, action: 'CREATION', libelle: `Création du projet ${id} — ${projet.intitule}`, apres: { intitule: projet.intitule, entite: projet.entite, architecte: app.nom(b.architecteReferentId) }, sensible: true });
  app.notifier(ctx, [b.architecteReferentId], `Vous êtes architecte référent du projet ${id} — ${projet.intitule}`, `#/projets/${id}`);
  return projet;
}

function modifierProjet(app, ctx, id, b) {
  const p = exigerProjet(app, ctx, id);
  assert(H.peutPiloterProjet(ctx, p), err.forbidden('Seuls le responsable de département et l’architecte référent modifient la fiche projet.'));
  const champs = ['intitule', 'entite', 'objectif', 'phase', 'pointBloquant'];
  const patch = {};
  for (const c of champs) if (b[c] !== undefined && b[c] !== p[c]) patch[c] = b[c];
  if (patch.intitule !== undefined) assert(!isBlank(patch.intitule), err.badRequest("L'intitulé ne peut pas être vide."));
  if (!Object.keys(patch).length) return p;
  const { avant, apres } = app.store.update('projets', id, patch, { ...meta(ctx), rev: b._rev });
  const av = {}; const ap = {};
  for (const k of Object.keys(patch)) { av[k] = avant[k]; ap[k] = apres[k]; }
  app.log(ctx, { projetId: id, entite: 'projet', entiteId: id, action: 'MODIFICATION', libelle: `Mise à jour de la fiche projet (${Object.keys(patch).join(', ')})`, avant: av, apres: ap, sensible: 'intitule' in patch || 'entite' in patch });
  return apres;
}

function affecterArchitecte(app, ctx, id, b) {
  const p = exigerProjet(app, ctx, id);
  assert(H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul le responsable de département modifie les affectations.'));
  const nouveau = app.personne(b.personneId);
  assert(nouveau, err.badRequest('Architecte inconnu.'));
  assert(b.personneId !== p.architecteReferentId, err.badRequest('Cette personne est déjà l’architecte référent.'));
  const ancien = p.architecteReferentId;
  const affectations = (p.affectations || []).map((a) => (a.fin ? a : { ...a, fin: ctx.today }));
  affectations.push({ personneId: b.personneId, debut: ctx.today, fin: null, par: ctx.user.id, motif: b.motif || '' });
  const equipe = (p.equipe || []).map((e) => (e.role === 'ARCHITECTE_SI' && e.personneId === ancien ? { ...e, personneId: b.personneId } : e));
  if (!equipe.some((e) => e.role === 'ARCHITECTE_SI' && e.personneId === b.personneId)) equipe.push({ role: 'ARCHITECTE_SI', personneId: b.personneId, suppleantId: null });
  const { apres } = app.store.update('projets', id, { architecteReferentId: b.personneId, affectations, equipe }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: id, entite: 'projet', entiteId: id, action: 'AFFECTATION', libelle: `Réaffectation de l'architecte référent : ${app.nom(ancien)} → ${app.nom(b.personneId)}`, avant: { architecteReferent: app.nom(ancien) }, apres: { architecteReferent: app.nom(b.personneId), motif: b.motif || '' }, sensible: true });
  app.notifier(ctx, [b.personneId, ancien], `Affectation du projet ${id} : ${app.nom(b.personneId)} devient architecte référent`, `#/projets/${id}`);
  return apres;
}

function majEquipe(app, ctx, id, b) {
  const p = exigerProjet(app, ctx, id);
  assert(H.peutPiloterProjet(ctx, p), err.forbidden('Seuls le responsable de département et l’architecte référent composent l’équipe.'));
  const codes = R.ROLES_EQUIPE.map((r) => r.code);
  const equipe = [];
  for (const e of b.equipe || []) {
    assert(codes.includes(e.role), err.badRequest(`Rôle inconnu : ${e.role}`));
    if (e.personneId) assert(app.personne(e.personneId), err.badRequest(`Personne inconnue : ${e.personneId}`));
    if (e.suppleantId) assert(app.personne(e.suppleantId), err.badRequest(`Suppléant inconnu : ${e.suppleantId}`));
    equipe.push({ role: e.role, personneId: e.personneId || null, suppleantId: e.suppleantId || null });
  }
  for (const r of R.ROLES_EQUIPE) if (!equipe.some((e) => e.role === r.code)) equipe.push({ role: r.code, personneId: null, suppleantId: null });
  const resume = (eq) => {
    const o = {};
    for (const r of R.ROLES_EQUIPE) {
      const l = eq.filter((e) => e.role === r.code).map((e) => (e.personneId ? app.nom(e.personneId) : 'À affecter') + (e.suppleantId ? ` (suppl. ${app.nom(e.suppleantId)})` : ''));
      o[r.libelle] = l.join(', ');
    }
    return o;
  };
  const avantR = resume(p.equipe || []);
  const { apres } = app.store.update('projets', id, { equipe }, { ...meta(ctx), rev: b._rev });
  const apresR = resume(equipe);
  const av = {}; const ap = {};
  for (const k of Object.keys(apresR)) if (avantR[k] !== apresR[k]) { av[k] = avantR[k]; ap[k] = apresR[k]; }
  if (Object.keys(ap).length) app.log(ctx, { projetId: id, entite: 'projet', entiteId: id, action: 'EQUIPE', libelle: `Modification de l'équipe (${Object.keys(ap).join(', ')})`, avant: av, apres: ap, sensible: true });
  return apres;
}

function archiver(app, ctx, id, b) {
  const p = exigerProjet(app, ctx, id);
  assert(H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul le responsable de département archive un projet.'));
  const statut = b.archive ? 'ARCHIVE' : 'ACTIF';
  const { apres } = app.store.update('projets', id, { statut }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: id, entite: 'projet', entiteId: id, action: 'STATUT', libelle: b.archive ? 'Projet archivé' : 'Projet réactivé', avant: { statut: p.statut }, apres: { statut, motif: b.motif || '' }, sensible: true });
  return apres;
}

/* ---------------------------------------------------------------------- DAT */

function creerDat(app, ctx, projetId, b) {
  const p = exigerProjet(app, ctx, projetId);
  assert(p.statut !== 'ARCHIVE', err.rule('Le projet est archivé.'));
  assert(H.peutCreerDat(ctx, p), err.forbidden('Seuls les architectes du projet et le responsable créent un DAT.'));
  assert(R.TYPES_DAT.includes(b.type), err.badRequest('Type de DAT invalide (G, D, C ou F).'));
  assert(!isBlank(b.titre), err.badRequest('Le titre du DAT est obligatoire.'));
  const proprietaireId = b.proprietaireId || (H.has(ctx, 'ARCHITECTE') ? ctx.user.id : p.architecteReferentId);
  assert(app.personne(proprietaireId), err.badRequest('Propriétaire inconnu.'));
  const dat = app.store.insert('dats', {
    projetId,
    type: b.type,
    titre: b.titre.trim(),
    proprietaireId,
    proprietaires: [{ personneId: proprietaireId, debut: ctx.today, fin: null, par: ctx.user.id, motif: 'Création' }],
    lienWord: b.lienWord || '',
    avancement: 0,
    avancements: [],
    etape: 'REDACTION',
    versionCouranteId: null,
    derniereDecisionId: null,
    versionReferenceId: null,
  }, meta(ctx));
  const version = app.store.insert('versions', {
    datId: dat.id, projetId, numero: b.numeroVersion || 'v0.1', lienSource: b.lienWord || '', identifiantSource: b.identifiantSource || '',
    statut: 'BROUILLON', commentaire: 'Version initiale', documentId: null, empreinte: null, figeeLe: null, substitutions: [], ecartSource: null,
  }, meta(ctx));
  app.store.update('dats', dat.id, { versionCouranteId: version.id }, meta(ctx));
  app.log(ctx, { projetId, datId: dat.id, entite: 'dat', entiteId: dat.id, action: 'CREATION', libelle: `Création du ${libType(app, b.type)} « ${dat.titre} » (${version.numero})`, apres: { type: b.type, titre: dat.titre, proprietaire: app.nom(proprietaireId), lien: dat.lienWord } });
  return app.store.get('dats', dat.id);
}

function modifierDat(app, ctx, id, b) {
  const { dat, projet } = exigerDat(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire pilote ce DAT.'));
  const patch = {};
  for (const c of ['titre', 'lienWord']) if (b[c] !== undefined && b[c] !== dat[c]) patch[c] = b[c];
  if (!Object.keys(patch).length) return dat;
  const { avant, apres } = app.store.update('dats', id, patch, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: dat.projetId, datId: id, entite: 'dat', entiteId: id, action: 'MODIFICATION', libelle: `Mise à jour du ${libType(app, dat.type)}`, avant: Object.fromEntries(Object.keys(patch).map((k) => [k, avant[k]])), apres: patch });
  return apres;
}

function declarerAvancement(app, ctx, id, b) {
  const { dat, projet } = exigerDat(app, ctx, id);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire déclare l’avancement.'));
  const v = Number(b.valeur);
  assert(Number.isInteger(v) && v >= 0 && v <= 100, err.badRequest("L'avancement est un entier entre 0 et 100 %."));
  const avancements = [...(dat.avancements || []), { valeur: v, par: ctx.user.id, date: ctx.now.toISOString(), commentaire: b.commentaire || '' }];
  const { apres } = app.store.update('dats', id, { avancement: v, avancements }, { ...meta(ctx), rev: b._rev });
  app.log(ctx, { projetId: dat.projetId, datId: id, entite: 'dat', entiteId: id, action: 'AVANCEMENT', libelle: `Avancement déclaré : ${dat.avancement} % → ${v} %`, avant: { avancement: dat.avancement }, apres: { avancement: v, commentaire: b.commentaire || '' } });
  return apres;
}

function reaffecterDat(app, ctx, id, b) {
  const { dat } = exigerDat(app, ctx, id);
  assert(H.has(ctx, 'RESP_DEPT'), err.forbidden('Seul le responsable de département réaffecte un DAT.'));
  assert(app.personne(b.personneId), err.badRequest('Architecte inconnu.'));
  assert(b.personneId !== dat.proprietaireId, err.badRequest('Cette personne est déjà propriétaire du DAT.'));
  const ancien = dat.proprietaireId;
  const proprietaires = (dat.proprietaires || []).map((x) => (x.fin ? x : { ...x, fin: ctx.today }));
  proprietaires.push({ personneId: b.personneId, debut: ctx.today, fin: null, par: ctx.user.id, motif: b.motif || '' });
  const { apres } = app.store.update('dats', id, { proprietaireId: b.personneId, proprietaires }, { ...meta(ctx), rev: b._rev });
  // Les corrections attendues suivent le nouveau titulaire.
  let transferts = 0;
  for (const r of app.store.filter('remarques', (x) => x.datId === id && x.responsableId === ancien && R.REMARQUES_OUVERTES.includes(x.statut))) {
    app.store.update('remarques', r.id, { responsableId: b.personneId }, meta(ctx));
    transferts++;
  }
  app.log(ctx, { projetId: dat.projetId, datId: id, entite: 'dat', entiteId: id, action: 'AFFECTATION', libelle: `Réaffectation du ${libType(app, dat.type)} : ${app.nom(ancien)} → ${app.nom(b.personneId)}${transferts ? ` (${transferts} correction(s) transférée(s))` : ''}`, avant: { proprietaire: app.nom(ancien) }, apres: { proprietaire: app.nom(b.personneId), motif: b.motif || '' }, sensible: true });
  app.notifier(ctx, [b.personneId, ancien], `Le ${libType(app, dat.type)} « ${dat.titre} » est désormais piloté par ${app.nom(b.personneId)}`, `#/dats/${id}`);
  return apres;
}

/* ----------------------------------------------------------------- Versions */

function creerVersion(app, ctx, datId, b) {
  const { dat, projet } = exigerDat(app, ctx, datId);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire crée une version.'));
  assert(!isBlank(b.numero), err.badRequest('Le numéro de version est obligatoire (ex. v1.3).'));
  const numero = String(b.numero).trim();
  assert(!app.store.find('versions', (v) => v.datId === datId && v.numero === numero), err.conflict(`La version ${numero} existe déjà pour ce DAT.`));
  const v = app.store.insert('versions', {
    datId, projetId: dat.projetId, numero, lienSource: b.lienSource || dat.lienWord || '', identifiantSource: b.identifiantSource || '',
    statut: 'BROUILLON', commentaire: b.commentaire || '', documentId: null, empreinte: null, figeeLe: null, substitutions: [], ecartSource: null,
  }, meta(ctx));
  app.store.update('dats', datId, { versionCouranteId: v.id }, meta(ctx));
  app.log(ctx, { projetId: dat.projetId, datId, entite: 'version', entiteId: v.id, action: 'VERSION', libelle: `Nouvelle version ${numero} du ${libType(app, dat.type)} (brouillon)`, apres: { numero, lien: v.lienSource, commentaire: v.commentaire } });
  return v;
}

function joindreFichier(app, ctx, versionId, b) {
  const v = app.store.get('versions', versionId);
  assert(v, err.notFound('Version introuvable.'));
  const { dat, projet } = exigerDat(app, ctx, v.datId);
  assert(H.peutPiloterDat(ctx, projet, dat), err.forbidden('Seul l’architecte propriétaire dépose le fichier de la version.'));
  assert(!isBlank(b.nom) && !isBlank(b.contenuBase64), err.badRequest('Fichier manquant.'));
  assert(/\.(docx?|pdf)$/i.test(b.nom), err.badRequest('Formats acceptés : .docx, .doc ou .pdf.'));
  assert(!v.documentId || v.statut === 'BROUILLON', err.rule('La copie figée d’une version soumise ne peut pas être remplacée : créez une nouvelle version.'));
  const buffer = Buffer.from(b.contenuBase64, 'base64');
  assert(buffer.length > 0 && buffer.length < 20 * 1024 * 1024, err.badRequest('Fichier vide ou trop volumineux (20 Mo maximum).'));
  const { document } = SP.deposer(app, ctx, {
    zone: 'dat', dossier: `${projet.id}/copies-figees`, nom: `${libType(app, dat.type)}_${v.numero}_${b.nom}`, buffer,
    projetId: projet.id, type: 'COPIE_FIGEE', cle: `copie:${v.id}`, meta: { versionId: v.id, datId: dat.id, nomOrigine: b.nom },
  });
  const { apres } = app.store.update('versions', versionId, { documentId: document.id, empreinte: document.sha256, nomFichier: b.nom }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'version', entiteId: versionId, action: 'FICHIER', libelle: `Copie figée déposée pour ${v.numero} (${b.nom})`, apres: { fichier: b.nom, sha256: document.sha256.slice(0, 16) + '…' } });
  return apres;
}

/** Simule une modification du Word source après soumission (écart à traiter). */
function signalerModificationSource(app, ctx, versionId, b) {
  const v = app.store.get('versions', versionId);
  assert(v, err.notFound('Version introuvable.'));
  const { dat, projet } = exigerDat(app, ctx, v.datId);
  assert(H.peutPiloterDat(ctx, projet, dat) || H.peutPlanifier(ctx), err.forbidden());
  const ecart = { date: ctx.now.toISOString(), par: ctx.user.id, identifiantActuel: b.identifiantActuel || '', commentaire: b.commentaire || 'Le document source a été modifié dans SharePoint.' };
  const { apres } = app.store.update('versions', versionId, { ecartSource: ecart }, meta(ctx));
  const demandes = app.store.filter('demandes', (d) => d.versionId === versionId && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(d.statut));
  for (const d of demandes) app.store.update('demandes', d.id, { ecartSource: true }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'version', entiteId: versionId, action: 'ECART_SOURCE', libelle: `Écart détecté : la source de ${v.numero} a changé après soumission — substitution explicite requise`, apres: ecart, sensible: true });
  const secretaires = app.store.filter('personnes', (p) => (p.roles || []).includes('SECRETARIAT')).map((p) => p.id);
  app.notifier(ctx, [dat.proprietaireId, ...secretaires], `Écart de version sur ${libType(app, dat.type)} ${v.numero} (${projet.id}) : substitution à décider`, `#/dats/${dat.id}`);
  return apres;
}

/* ------------------------------------------------------------------- Vues */

function personneVue(app, id) {
  const p = app.personne(id);
  return p ? { id, nom: `${p.prenom} ${p.nom}`, email: p.email, telephone: p.telephone || '' } : null;
}

function documentVue(app, id) {
  const d = id && app.store.get('documents', id);
  return d ? { id: d.id, nom: d.nom, url: d.url, taille: d.taille, sha256: d.sha256, lien: `/api/documents/${d.id}` } : null;
}

function versionVue(app, v) {
  if (!v) return null;
  return {
    id: v.id, numero: v.numero, statut: v.statut, libelleStatut: R.STATUTS_VERSION[v.statut], lienSource: v.lienSource, identifiantSource: v.identifiantSource,
    figeeLe: v.figeeLe, empreinte: v.empreinte, document: documentVue(app, v.documentId), nomFichier: v.nomFichier || null,
    substitutions: v.substitutions || [], ecartSource: v.ecartSource, commentaire: v.commentaire, creeLe: v._cree, creePar: app.nom(v._creePar), _rev: v._rev,
  };
}

/** Synthèse d'un DAT pour la ligne « Livrables » de la fiche projet. */
function ligneDat(app, ctx, dat) {
  const s = app.store;
  const versions = s.filter('versions', (v) => v.datId === dat.id);
  const decision = dat.derniereDecisionId ? s.get('decisions', dat.derniereDecisionId) : null;
  const versionDecision = decision ? s.get('versions', decision.versionId) : null;
  const examinees = s.filter('demandes', (d) => d.datId === dat.id && ['EXAMINEE', 'AJOURNEE'].includes(d.statut)).sort((a, b) => (a.dateEffective || '').localeCompare(b.dateEffective || ''));
  const derniereExam = examinees[examinees.length - 1];
  const vRef = dat.versionReferenceId ? s.get('versions', dat.versionReferenceId) : null;
  const pubRef = vRef ? s.find('publications', (p) => p.versionId === vRef.id && p.statut === 'PUBLIE') : null;
  const edition = pubRef ? pubRef.editions[pubRef.editions.length - 1] : null;
  const courante = dat.versionCouranteId ? s.get('versions', dat.versionCouranteId) : null;
  const brouillon = courante && (!vRef || courante.id !== vRef.id) && !['VALIDEE', 'VALIDEE_RESERVE'].includes(courante.statut) ? courante : null;
  const active = s.find('demandes', (d) => d.datId === dat.id && R.DEMANDES_ACTIVES.includes(d.statut));
  const seance = active && active.seanceId ? s.get('seances', active.seanceId) : null;
  return {
    id: dat.id, type: dat.type, libelleType: libType(app, dat.type), titre: dat.titre, proprietaire: personneVue(app, dat.proprietaireId),
    avancement: dat.avancement, etape: dat.etape, libelleEtape: R.ETAPES_DAT[dat.etape],
    derniereDecision: decision ? { id: decision.id, issue: decision.issue, libelle: R.ISSUES[decision.issue], date: decision.date, version: versionDecision && versionDecision.numero } : null,
    versionExaminee: derniereExam ? (s.get('versions', derniereExam.versionId) || {}).numero : null,
    lienWord: dat.lienWord,
    versionCourante: courante ? { id: courante.id, numero: courante.numero, statut: courante.statut, libelleStatut: R.STATUTS_VERSION[courante.statut] } : null,
    brouillon: brouillon ? { id: brouillon.id, numero: brouillon.numero, statut: brouillon.statut } : null,
    reference: vRef
      ? { versionId: vRef.id, numero: vRef.numero, pdf: edition ? documentVue(app, edition.documentId) : null, edition: edition ? edition.numero : null, publicationId: pubRef && pubRef.id }
      : dat.pdfHistorique && versionDecision
        ? { versionId: versionDecision.id, numero: versionDecision.numero, pdf: { nom: 'PDF historique (SharePoint)', url: dat.pdfHistorique, lien: dat.pdfHistorique }, edition: null, historique: true }
        : null,
    demandeActive: active ? { id: active.id, type: active.typeComite, statut: active.statut, libelleStatut: R.STATUTS_DEMANDE[active.statut], dateSouhaitee: active.dateSouhaitee, dateConfirmee: seance ? seance.date : null } : null,
    nbVersions: versions.length,
    _maj: dat._maj,
  };
}

/** Prochain comité d'un ensemble de DAT : date confirmée, sinon souhaitée. */
function prochainComite(app, ctx, dats) {
  const s = app.store;
  const ids = new Set(dats.map((d) => d.id));
  const items = [];
  for (const d of s.filter('demandes', (x) => ids.has(x.datId) && ['ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(x.statut))) {
    const seance = d.seanceId ? s.get('seances', d.seanceId) : null;
    const confirmee = d.statut === 'CONFIRMEE' && seance;
    const date = confirmee ? seance.date : d.dateProposee || d.dateSouhaitee;
    const dat = s.get('dats', d.datId);
    items.push({ date, type: d.typeComite, libelleType: R.COMITES[d.typeComite], confirmee: !!confirmee, demandeId: d.id, seanceId: confirmee ? seance.id : null, dat: libType(app, dat.type) });
  }
  items.sort((a, b) => a.date.localeCompare(b.date));
  return items.find((i) => i.date >= ctx.today) || items[0] || null;
}

function listerProjets(app, ctx, q = {}) {
  const relecture = require('./relecture');
  let projets = H.projetsVisibles(ctx);
  if (q.statut) projets = projets.filter((p) => p.statut === q.statut);
  if (q.entite) projets = projets.filter((p) => p.entite === q.entite);
  if (q.architecte) projets = projets.filter((p) => p.architecteReferentId === q.architecte);
  if (q.texte) {
    const t = normalize(q.texte);
    projets = projets.filter((p) => normalize(`${p.id} ${p.intitule} ${p.objectif}`).includes(t));
  }
  return projets.map((p) => {
    const dats = app.store.filter('dats', (d) => d.projetId === p.id);
    const obstacles = dats.reduce((n, d) => n + relecture.obstaclesDat(app, d).filter((o) => o.niveau === 'BLOQUANT').length, 0);
    const cdp = (p.equipe || []).find((e) => e.role === 'CHEF_PROJET' && e.personneId);
    return {
      id: p.id, intitule: p.intitule, entite: p.entite, phase: p.phase, statut: p.statut, architecte: personneVue(app, p.architecteReferentId),
      chefProjet: cdp ? app.nom(cdp.personneId) : null,
      dats: dats.map((d) => ({ id: d.id, type: d.type, etape: d.etape, libelleEtape: R.ETAPES_DAT[d.etape] })),
      prochainComite: prochainComite(app, ctx, dats), obstacles, pointBloquant: p.pointBloquant, derniereMaj: derniereMaj(app, p),
    };
  }).sort((a, b) => a.id.localeCompare(b.id));
}

function derniereMaj(app, p) {
  const s = app.store;
  let max = p._maj;
  for (const col of ['dats', 'versions', 'demandes', 'fiches', 'remarques', 'decisions', 'reserves', 'actions', 'publications']) {
    for (const x of s.filter(col, (y) => y.projetId === p.id)) if (x._maj > max) max = x._maj;
  }
  return max;
}

function vueProjet(app, ctx, id) {
  const s = app.store;
  const relecture = require('./relecture');
  const fiches = require('./fiches');
  const p = exigerProjet(app, ctx, id);
  const dats = s.filter('dats', (d) => d.projetId === id);
  const roles = R.ROLES_EQUIPE;
  const equipe = (p.equipe || []).map((e) => ({
    role: e.role, libelleRole: (roles.find((r) => r.code === e.role) || {}).libelle || e.role,
    titulaire: personneVue(app, e.personneId), suppleant: personneVue(app, e.suppleantId), vacant: !e.personneId,
  })).sort((a, b) => roles.findIndex((r) => r.code === a.role) - roles.findIndex((r) => r.code === b.role));

  const demandes = s.filter('demandes', (d) => d.projetId === id).sort((a, b) => (b._cree || '').localeCompare(a._cree || ''));
  const passages = demandes.map((d) => {
    const dat = s.get('dats', d.datId);
    const v = s.get('versions', d.versionId);
    const seance = d.seanceId ? s.get('seances', d.seanceId) : null;
    const dec = d.decisionId ? s.get('decisions', d.decisionId) : null;
    return {
      id: d.id, typeComite: d.typeComite, libelleComite: R.COMITES[d.typeComite], dat: `${libType(app, dat.type)} ${v ? v.numero : ''}`, datId: dat.id,
      statut: d.statut, libelleStatut: R.STATUTS_DEMANDE[d.statut], dateSouhaitee: d.dateSouhaitee, dateProposee: d.dateProposee || null,
      dateConfirmee: d.statut === 'CONFIRMEE' || d.dateEffective ? (seance && seance.date) || d.dateConfirmee : d.dateConfirmee || null,
      dateEffective: d.dateEffective || null, seanceId: d.seanceId, reports: d.reports || [], motifAnnulation: d.motifAnnulation || null,
      decision: dec ? { issue: dec.issue, libelle: R.ISSUES[dec.issue] } : null, ajournement: d.ajournement || null, retrait: d.retrait || null,
    };
  });

  const remarques = s.filter('remarques', (r) => r.projetId === id && R.REMARQUES_OUVERTES.includes(r.statut));
  const reserves = s.filter('reserves', (r) => r.projetId === id && r.statut !== 'LEVEE');
  const actions = s.filter('actions', (a) => a.projetId === id && a.statut === 'OUVERTE');
  const aFaire = [
    ...remarques.map((r) => ({ type: 'Remarque', id: r.id, libelle: r.texte, bloquant: r.bloquant, statut: R.STATUTS_REMARQUE[r.statut], proprietaire: app.nom(r.statut === 'REPONDUE' ? r.auteurId : r.responsableId), echeance: r.echeance, lien: `#/dats/${r.datId}?onglet=relecture` })),
    ...reserves.map((r) => ({ type: 'Réserve', id: r.id, libelle: r.libelle, bloquant: false, statut: R.STATUTS_RESERVE[r.statut], proprietaire: app.nom(r.statut === 'PREUVE_SOUMISE' ? r.autoriteId : r.responsableId), echeance: r.echeance, lien: `#/dats/${r.datId}?onglet=decisions` })),
    ...actions.map((a) => ({ type: 'Action', id: a.id, libelle: a.libelle, bloquant: false, statut: R.STATUTS_ACTION[a.statut], proprietaire: app.nom(a.responsableId), echeance: a.echeance, lien: '#/reserves' })),
  ].map((x) => ({ ...x, enRetard: !!(x.echeance && x.echeance < ctx.today) }));

  const journal = s.filter('journal', (j) => j.projetId === id).sort((a, b) => b.date.localeCompare(a.date)).slice(0, 200)
    .map((j) => ({ id: j.id, date: j.date, auteur: app.nom(j.auteurId), action: j.action, libelle: j.libelle, avant: j.avant, apres: j.apres, sensible: j.sensible }));

  const obstacles = [];
  for (const d of dats) for (const o of relecture.obstaclesDat(app, d)) obstacles.push({ ...o, dat: libType(app, d.type), datId: d.id });

  const ficheList = s.filter('fiches', (f) => f.projetId === id).map((f) => fiches.vueFicheResume(app, ctx, p, f));
  return {
    projet: {
      id: p.id, intitule: p.intitule, entite: p.entite, objectif: p.objectif, phase: p.phase, statut: p.statut, pointBloquant: p.pointBloquant,
      architecte: personneVue(app, p.architecteReferentId), affectations: (p.affectations || []).map((a) => ({ ...a, nom: app.nom(a.personneId), parNom: app.nom(a.par) })),
      reprise: p.reprise, _rev: p._rev, creeLe: p._cree,
    },
    derniereMaj: derniereMaj(app, p),
    prochainComite: prochainComite(app, ctx, dats),
    obstacles,
    equipe,
    livrables: dats.map((d) => ligneDat(app, ctx, d)),
    fiches: ficheList,
    syntheseFiches: fiches.synthese(ficheList),
    passages,
    aFaire,
    journal,
    droits: {
      modifier: H.peutPiloterProjet(ctx, p),
      equipe: H.peutPiloterProjet(ctx, p),
      affecter: H.has(ctx, 'RESP_DEPT'),
      archiver: H.has(ctx, 'RESP_DEPT'),
      creerDat: H.peutCreerDat(ctx, p) && p.statut !== 'ARCHIVE',
      creerFiche: H.peutPiloterProjet(ctx, p) || dats.some((d) => d.proprietaireId === ctx.user.id),
      detailDpo: H.peutVoirDetailDpo(ctx, p),
    },
  };
}

function vueDat(app, ctx, id) {
  const s = app.store;
  const relecture = require('./relecture');
  const { dat, projet } = exigerDat(app, ctx, id);
  const versions = s.filter('versions', (v) => v.datId === id).sort((a, b) => (a._cree || '').localeCompare(b._cree || '')).map((v) => versionVue(app, v));
  const demandes = s.filter('demandes', (d) => d.datId === id).sort((a, b) => (b._cree || '').localeCompare(a._cree || ''));
  const passages = demandes.map((d) => require('./demandes').vueDemande(app, ctx, d, { leger: true }));
  const decisions = s.filter('decisions', (d) => d.datId === id).sort((a, b) => (b.date || '').localeCompare(a.date || '')).map((d) => require('./decisions').vueDecision(app, ctx, d));
  const publications = s.filter('publications', (p) => p.datId === id).sort((a, b) => (b._cree || '').localeCompare(a._cree || '')).map((p) => require('./publications').vuePublication(app, ctx, p));
  const versionCandidate = (dat.versionCouranteId && s.get('versions', dat.versionCouranteId)) || null;
  const params = app.params.parcours[dat.type];
  return {
    dat: {
      id: dat.id, type: dat.type, libelleType: libType(app, dat.type), titre: dat.titre, lienWord: dat.lienWord, avancement: dat.avancement,
      avancements: (dat.avancements || []).map((a) => ({ ...a, parNom: app.nom(a.par) })).reverse(),
      etape: dat.etape, libelleEtape: R.ETAPES_DAT[dat.etape], proprietaire: personneVue(app, dat.proprietaireId),
      proprietaires: (dat.proprietaires || []).map((x) => ({ ...x, nom: app.nom(x.personneId), parNom: app.nom(x.par) })),
      versionCouranteId: dat.versionCouranteId, versionReferenceId: dat.versionReferenceId, _rev: dat._rev,
    },
    ligne: ligneDat(app, ctx, dat),
    projet: { id: projet.id, intitule: projet.intitule, entite: projet.entite, statut: projet.statut },
    parcours: { ...params, libelleType: libType(app, dat.type) },
    versions,
    passages,
    decisions,
    publications,
    controle: relecture.controlePresentation(app, dat, versionCandidate && versionCandidate.id),
    obstacles: relecture.obstaclesDat(app, dat),
    droits: {
      piloter: H.peutPiloterDat(ctx, projet, dat) && projet.statut !== 'ARCHIVE',
      reaffecter: H.has(ctx, 'RESP_DEPT'),
      publier: H.peutPublier(ctx, projet, dat),
      relire: H.peutRelire(ctx, projet, null),
      arbitrer: H.peutArbitrer(ctx),
      planifier: H.peutPlanifier(ctx),
    },
  };
}

module.exports = {
  libType, libDat, exigerProjet, exigerDat, creerProjet, modifierProjet, affecterArchitecte, majEquipe, archiver,
  creerDat, modifierDat, declarerAvancement, reaffecterDat, creerVersion, joindreFichier, signalerModificationSource,
  listerProjets, vueProjet, vueDat, ligneDat, versionVue, personneVue, documentVue, prochainComite, derniereMaj, fmtDate,
};
