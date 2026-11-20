'use strict';
/**
 * Chapitre 7 — Reprise des classeurs Excel existants et exports Excel
 * (exports soumis aux mêmes habilitations que les écrans).
 */
const crypto = require('crypto');
const { err, assert, isBlank, normalize, fmtDate } = require('../core/util');
const { writeXlsx, readXlsx, sheetToObjects, excelDate } = require('../core/xlsx');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');
const SP = require('../services/sharepoint');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });
const analyses = new Map();

/* ------------------------------------------------------------------ Exports */

function exportPortefeuille(app, ctx) {
  const s = app.store;
  const projets = H.projetsVisibles(ctx);
  const ids = new Set(projets.map((p) => p.id));
  const dpo = new Map(projets.map((p) => [p.id, H.peutVoirDetailDpo(ctx, p)]));
  const dats = s.filter('dats', (d) => ids.has(d.projetId));
  const nomRole = (p, role) => (p.equipe || []).filter((e) => e.role === role).map((e) => (e.personneId ? app.nom(e.personneId) : 'À affecter')).join(', ');
  const sheets = [
    {
      name: 'Projets',
      columns: [
        { header: 'Code projet', key: 'id', width: 16 }, { header: 'Intitulé', key: 'intitule', width: 40 }, { header: 'Entité', key: 'entite', width: 28 },
        { header: 'Phase', key: 'phase', width: 14 }, { header: 'Statut', value: (p) => (p.statut === 'ACTIF' ? 'Actif' : 'Archivé'), width: 10 },
        { header: 'Architecte référent', value: (p) => app.nom(p.architecteReferentId), width: 22 }, { header: 'Chef de projet', value: (p) => nomRole(p, 'CHEF_PROJET'), width: 22 },
        { header: 'Responsable solution', value: (p) => nomRole(p, 'RESP_SOLUTION'), width: 22 }, { header: 'Référent SSI', value: (p) => nomRole(p, 'REFERENT_SSI'), width: 22 },
        { header: 'Point bloquant', key: 'pointBloquant', width: 40 }, { header: 'Objectif', key: 'objectif', width: 50 },
      ],
      rows: projets,
    },
    {
      name: 'DAT',
      columns: [
        { header: 'Code projet', key: 'projetId', width: 16 }, { header: 'Type', value: (d) => P.libType(app, d.type), width: 8 }, { header: 'Titre', key: 'titre', width: 40 },
        { header: 'Propriétaire', value: (d) => app.nom(d.proprietaireId), width: 22 }, { header: 'Avancement %', key: 'avancement', width: 12 },
        { header: 'Étape', value: (d) => R.ETAPES_DAT[d.etape], width: 22 },
        { header: 'Dernière décision', value: (d) => { const x = d.derniereDecisionId && s.get('decisions', d.derniereDecisionId); return x ? R.ISSUES[x.issue] : 'Jamais examiné'; }, width: 20 },
        { header: 'Date décision', value: (d) => { const x = d.derniereDecisionId && s.get('decisions', d.derniereDecisionId); return x ? x.date : ''; }, width: 12 },
        { header: 'Version de référence publiée', value: (d) => { const v = d.versionReferenceId && s.get('versions', d.versionReferenceId); return v ? v.numero : ''; }, width: 16 },
        { header: 'Lien Word', key: 'lienWord', width: 50 },
      ],
      rows: dats,
    },
    {
      name: 'Passages',
      columns: [
        { header: 'Demande', key: 'id', width: 10 }, { header: 'Code projet', key: 'projetId', width: 16 }, { header: 'Comité', value: (d) => R.COMITES[d.typeComite], width: 10 },
        { header: 'DAT', value: (d) => { const x = s.get('dats', d.datId); const v = s.get('versions', d.versionId); return `${P.libType(app, x.type)} ${v ? v.numero : ''}`; }, width: 14 },
        { header: 'Statut', value: (d) => R.STATUTS_DEMANDE[d.statut], width: 20 }, { header: 'Date de demande', key: 'dateDemande', width: 12 },
        { header: 'Date souhaitée', key: 'dateSouhaitee', width: 12 }, { header: 'Date de confirmation', key: 'dateConfirmation', width: 12 },
        { header: 'Date confirmée', value: (d) => { const se = d.seanceId && s.get('seances', d.seanceId); return se ? se.date : ''; }, width: 12 },
        { header: 'Date effective', key: 'dateEffective', width: 12 }, { header: 'Reports', value: (d) => (d.reports || []).map((r) => `${r.ancienneDate} → ${r.nouvelleDate || 'à replanifier'} (${r.motif})`).join(' ; '), width: 50 },
      ],
      rows: s.filter('demandes', (d) => ids.has(d.projetId)),
    },
    {
      name: 'Décisions',
      columns: [
        { header: 'Décision', key: 'id', width: 10 }, { header: 'Code projet', key: 'projetId', width: 16 },
        { header: 'DAT', value: (d) => { const x = s.get('dats', d.datId); const v = s.get('versions', d.versionId); return `${P.libType(app, x.type)} ${v ? v.numero : ''}`; }, width: 14 },
        { header: 'Issue', value: (d) => R.ISSUES[d.issue], width: 20 }, { header: 'Date de séance', key: 'date', width: 12 }, { header: 'Motifs', key: 'motifs', width: 50 },
        { header: 'Suite à donner', key: 'suite', width: 40 }, { header: 'Décideur', value: (d) => app.nom(d.decideurId), width: 22 },
      ],
      rows: s.filter('decisions', (d) => ids.has(d.projetId)),
    },
    {
      name: 'Réserves',
      columns: [
        { header: 'Réserve', key: 'id', width: 10 }, { header: 'Code projet', key: 'projetId', width: 16 }, { header: 'Libellé', key: 'libelle', width: 50 },
        { header: 'Responsable', value: (r) => app.nom(r.responsableId), width: 22 }, { header: 'Échéance', key: 'echeance', width: 12 },
        { header: 'Autorité de levée', value: (r) => app.nom(r.autoriteId), width: 22 }, { header: 'Statut', value: (r) => R.STATUTS_RESERVE[r.statut], width: 16 },
      ],
      rows: s.filter('reserves', (r) => ids.has(r.projetId)),
    },
    {
      name: 'Fiches métier',
      columns: [
        { header: 'Fiche', key: 'id', width: 10 }, { header: 'Code projet', key: 'projetId', width: 16 }, { header: 'Type', value: (f) => R.TYPES_FICHE[f.type], width: 14 },
        { header: 'Statut', value: (f) => R.STATUTS_FICHE[f.statut], width: 16 }, { header: 'Motif non applicable', key: 'motifNA', width: 30 },
        { header: 'Propriétaire', value: (f) => app.nom(f.proprietaireId), width: 22 }, { header: 'Échéance', key: 'echeance', width: 12 },
        { header: 'Référence DPO', value: (f) => (f.type !== 'DPO' ? '' : dpo.get(f.projetId) ? f.data.referenceDpo || 'En attente de référence' : 'Accès restreint'), width: 18 },
      ],
      rows: s.filter('fiches', (f) => ids.has(f.projetId)),
    },
    {
      name: 'Remarques',
      columns: [
        { header: 'Remarque', key: 'id', width: 10 }, { header: 'Code projet', key: 'projetId', width: 16 }, { header: 'Domaine', key: 'domaine', width: 20 },
        { header: 'Bloquante', value: (r) => (r.bloquant ? 'Oui' : 'Non'), width: 10 }, { header: 'Statut', value: (r) => R.STATUTS_REMARQUE[r.statut], width: 20 },
        { header: 'Auteur', value: (r) => app.nom(r.auteurId), width: 20 }, { header: 'Échéance', key: 'echeance', width: 12 }, { header: 'Remarque', key: 'texte', width: 60 },
      ],
      rows: s.filter('remarques', (r) => ids.has(r.projetId)),
    },
  ];
  app.log(ctx, { entite: 'export', entiteId: 'portefeuille', action: 'EXPORT', libelle: `Export Excel du portefeuille (${projets.length} projet(s) dans le périmètre)` });
  return writeXlsx(sheets, { title: 'Portefeuille ArchiTASC' });
}

function exportRegistre(app, ctx, datId) {
  const s = app.store;
  const { dat, projet } = P.exigerDat(app, ctx, datId);
  const rems = s.filter('remarques', (r) => r.datId === datId).sort((a, b) => a.id.localeCompare(b.id));
  const derniere = (r) => (r.reponses || [])[r.reponses.length - 1] || {};
  const buf = writeXlsx([{
    name: 'Registre de relecture',
    columns: [
      { header: 'N°', key: 'id', width: 10 }, { header: 'Auteur', value: (r) => app.nom(r.auteurId), width: 20 }, { header: 'Domaine', key: 'domaine', width: 20 },
      { header: 'Version DAT', value: (r) => (s.get('versions', r.versionId) || {}).numero, width: 10 }, { header: 'Section / page', key: 'section', width: 14 },
      { header: 'Remarque', key: 'texte', width: 60 }, { header: 'Bloquant', value: (r) => (r.bloquant ? 'Oui' : 'Non'), width: 9 },
      { header: 'Responsable', value: (r) => app.nom(r.responsableId), width: 20 }, { header: 'Échéance', key: 'echeance', width: 12 },
      { header: 'Réponse', value: (r) => (derniere(r).type ? `${derniere(r).type === 'CORRIGEE' ? 'Corrigée' : 'Non reprise'} : ${derniere(r).texte}` : ''), width: 50 },
      { header: 'Version corrigée', value: (r) => derniere(r).versionCorrigee || '', width: 12 },
      { header: 'Vérification', value: (r) => (r.verification ? `${app.nom(r.verification.par)} le ${fmtDate(r.verification.date)}` : r.arbitrage ? `Arbitrage : ${r.arbitrage.motif}` : ''), width: 30 },
      { header: 'Réouvertures', value: (r) => (r.reouvertures || []).map((x) => `${fmtDate(x.date)} ${app.nom(x.par)} : ${x.commentaire}`).join(' ; '), width: 40 },
      { header: 'Statut', value: (r) => R.STATUTS_REMARQUE[r.statut], width: 18 },
    ],
    rows: rems,
  }], { title: `Registre de relecture ${projet.id} ${P.libType(app, dat.type)}` });
  return { buffer: buf, nom: `Registre_relecture_${projet.id}_${P.libType(app, dat.type)}.xlsx` };
}

/* -------------------------------------------------------------------- Reprise */

const COLS_PROJETS = ['Code projet', 'Intitulé', 'Entité', 'Objectif', 'Phase', 'Statut', 'Architecte', 'Chef de projet', 'Responsable solution', 'Référent SSI', 'DPO applicable', 'Référence DPO'];
const COLS_DOCS = ['Code projet', 'Type DAT', 'Titre', 'Version', 'Lien SharePoint', 'Dernière décision', 'Date décision', 'Lien PDF publié'];

function modeleReprise() {
  return writeXlsx([
    { name: 'Projets', data: [COLS_PROJETS,
      ['PRJ-2023-041', 'Archivage électronique', 'Direction financière', 'Archivage à valeur probante des pièces comptables', 'Exploitation', 'Actif', 'julien.moreau@entreprise.example', 'Laura André', '', 'Karim Benali', 'Oui', 'DPO-2023-0088'],
      ['PRJ-2022-017', 'Refonte intranet', 'DSI — Applications', 'Nouvel intranet collaboratif', 'Exploitation', 'Archivé', 'Sophie Lefèvre', 'Romain Chevalier', 'Camille Bonnet', '', 'Oui', ''],
    ] },
    { name: 'Documents', data: [COLS_DOCS,
      ['PRJ-2023-041', 'G', 'Architecture générale de l’archivage', 'v2.0', 'https://entreprise.sharepoint.com/sites/ArchitectureSI/DAT/PRJ-2023-041/DAT-G.docx', 'Validé', '2023-06-15', 'https://entreprise.sharepoint.com/sites/ArchitectureSI/DAT publiés/PRJ-2023-041_DAT-G_v2.0.pdf'],
      ['PRJ-2022-017', 'G', 'Architecture intranet', 'v1.4', 'https://entreprise.sharepoint.com/sites/ArchitectureSI/DAT/PRJ-2022-017/DAT-G.docx', 'Validé avec réserve', '2022-11-03', ''],
      ['PRJ-2021-999', 'D', 'Ancien dossier sans projet', 'v1.0', 'https://entreprise.sharepoint.com/sites/ArchitectureSI/DAT/old/DAT-D.doc', '', '', ''],
    ] },
    { name: 'Lisez-moi', data: [['Consignes'],
      ['Onglet Projets : une ligne par projet. Le code projet est l’identifiant stable. Les personnes sont désignées par e-mail ou « Prénom Nom » de l’annuaire.'],
      ['Onglet Documents : une ligne par DAT (Type G, D, C ou F). Dernière décision : Validé, Validé avec réserve, Non validé ou vide.'],
      ['L’analyse présente les doublons, les références DPO manquantes, les documents orphelins et les personnes inconnues avant toute validation.'],
      ['Le classeur original est conservé dans la bibliothèque des relectures historiques et relié aux projets repris.'],
    ] },
  ], { title: 'Modèle de reprise ArchiTASC' });
}

function trouverPersonne(app, v) {
  const t = normalize(v);
  if (!t) return null;
  return app.store.find('personnes', (p) => normalize(p.email) === t || normalize(`${p.prenom} ${p.nom}`) === t || normalize(`${p.nom} ${p.prenom}`) === t || p.id === v);
}

const ISSUE_TXT = { valide: 'VALIDE', 'valide avec reserve': 'VALIDE_RESERVE', 'valide avec reserves': 'VALIDE_RESERVE', 'non valide': 'NON_VALIDE' };

function analyser(app, ctx, b) {
  assert(H.has(ctx, 'ADMIN', 'RESP_DEPT'), err.forbidden('La reprise est réservée à l’administrateur et au responsable de département.'));
  assert(!isBlank(b.contenuBase64), err.badRequest('Fichier manquant.'));
  let sheets;
  try { sheets = readXlsx(Buffer.from(b.contenuBase64, 'base64')); } catch (e) { throw err.badRequest(`Classeur illisible : ${e.message}`); }
  const shP = sheets.find((x) => normalize(x.name) === 'projets');
  const shD = sheets.find((x) => normalize(x.name) === 'documents');
  assert(shP, err.badRequest('Onglet « Projets » introuvable : utilisez le modèle de reprise.'));
  const lignes = sheetToObjects(shP);
  const docs = shD ? sheetToObjects(shD) : [];
  const anomalies = { doublons: [], dpoManquantes: [], orphelins: [], personnesInconnues: [], bloquantes: [] };
  const vus = new Map();
  const projets = lignes.map((l) => {
    const code = String(l['Code projet'] || '').trim().toUpperCase();
    const intitule = String(l['Intitulé'] || '').trim();
    const out = { ligne: l.__ligne, code, intitule, entite: l['Entité'] || '', action: 'CREER', anomalies: [] };
    if (!intitule) { out.action = 'IGNORER'; out.anomalies.push('Intitulé manquant'); anomalies.bloquantes.push(`Projets ligne ${l.__ligne} : intitulé manquant`); }
    if (code && vus.has(code)) { out.action = 'IGNORER'; out.anomalies.push(`Doublon du code ${code} (ligne ${vus.get(code)})`); anomalies.doublons.push(`Code ${code} présent aux lignes ${vus.get(code)} et ${l.__ligne}`); }
    else if (code) vus.set(code, l.__ligne);
    if (code && app.store.get('projets', code)) { out.action = 'IGNORER'; out.anomalies.push('Projet déjà présent dans l’application (non écrasé)'); anomalies.doublons.push(`${code} existe déjà dans l’application`); }
    const homonyme = intitule && (app.store.find('projets', (p) => normalize(p.intitule) === normalize(intitule) && p.id !== code) || lignes.find((x) => x !== l && normalize(x['Intitulé']) === normalize(intitule)));
    if (homonyme) { out.anomalies.push('Intitulé identique à un autre projet (doublon probable)'); anomalies.doublons.push(`« ${intitule} » : intitulé en double (ligne ${l.__ligne})`); }
    const archi = trouverPersonne(app, l['Architecte']);
    if (!archi) { out.action = 'IGNORER'; out.anomalies.push(`Architecte introuvable : « ${l['Architecte'] || ''} »`); anomalies.bloquantes.push(`Projets ligne ${l.__ligne} : architecte « ${l['Architecte'] || '(vide)'} » introuvable dans l’annuaire`); }
    out.architecteId = archi ? archi.id : null;
    out.equipe = {};
    for (const [col, role] of [['Chef de projet', 'CHEF_PROJET'], ['Responsable solution', 'RESP_SOLUTION'], ['Référent SSI', 'REFERENT_SSI']]) {
      if (isBlank(l[col])) continue;
      const p = trouverPersonne(app, l[col]);
      if (p) out.equipe[role] = p.id;
      else { out.anomalies.push(`${col} inconnu : « ${l[col]} » (À affecter)`); anomalies.personnesInconnues.push(`Ligne ${l.__ligne} : ${col} « ${l[col]} »`); }
    }
    out.dpoApplicable = normalize(l['DPO applicable']);
    out.referenceDpo = String(l['Référence DPO'] || '').trim();
    if (out.dpoApplicable === 'oui' && !out.referenceDpo) { out.anomalies.push('Référence DPO manquante'); anomalies.dpoManquantes.push(`${code || intitule} (ligne ${l.__ligne})`); }
    out.objectif = l['Objectif'] || '';
    out.phase = l['Phase'] || 'Exploitation';
    out.statut = normalize(l['Statut']).startsWith('archiv') ? 'ARCHIVE' : 'ACTIF';
    return out;
  });
  const codes = new Set(projets.filter((p) => p.action !== 'IGNORER' && p.code).map((p) => p.code));
  const vusDoc = new Set();
  const documents = docs.map((l) => {
    const code = String(l['Code projet'] || '').trim().toUpperCase();
    const type = String(l['Type DAT'] || '').trim().toUpperCase().replace('DAT-', '');
    const out = { ligne: l.__ligne, code, type, titre: l['Titre'] || '', version: String(l['Version'] || 'v1.0'), lien: l['Lien SharePoint'] || '', pdf: l['Lien PDF publié'] || '', action: 'CREER', anomalies: [] };
    const issueTxt = normalize(l['Dernière décision']);
    out.issue = ISSUE_TXT[issueTxt] || null;
    out.dateDecision = excelDate(l['Date décision']);
    if (issueTxt && !out.issue) out.anomalies.push(`Décision non reconnue : « ${l['Dernière décision']} »`);
    if (!R.TYPES_DAT.includes(type)) { out.action = 'IGNORER'; out.anomalies.push(`Type de DAT invalide : « ${l['Type DAT']} »`); }
    if (!codes.has(code) && !app.store.get('projets', code)) { out.action = 'IGNORER'; out.anomalies.push('Document orphelin : projet introuvable'); anomalies.orphelins.push(`${code || '(sans code)'} — ${out.titre || out.lien} (ligne ${l.__ligne})`); }
    const k = `${code}|${type}|${out.version}`;
    if (vusDoc.has(k)) { out.action = 'IGNORER'; out.anomalies.push('Doublon de document'); anomalies.doublons.push(`Document ${code} ${type} ${out.version} en double`); }
    vusDoc.add(k);
    if (/\.doc$/i.test(out.lien)) out.anomalies.push('Ancien format .doc : prévoir une source convertible pour la publication');
    return out;
  });
  const jeton = crypto.randomBytes(8).toString('hex');
  analyses.set(jeton, { projets, documents, nom: b.nom || 'reprise.xlsx', contenuBase64: b.contenuBase64, par: ctx.user.id, date: ctx.now.toISOString() });
  return {
    jeton, fichier: b.nom, projets, documents, anomalies,
    resume: { projetsACreer: projets.filter((p) => p.action === 'CREER').length, documentsACreer: documents.filter((d) => d.action === 'CREER').length, ignores: projets.filter((p) => p.action === 'IGNORER').length + documents.filter((d) => d.action === 'IGNORER').length },
  };
}

function valider(app, ctx, b) {
  assert(H.has(ctx, 'ADMIN', 'RESP_DEPT'), err.forbidden());
  const a = analyses.get(b.jeton);
  assert(a, err.badRequest('Analyse expirée : relancez l’analyse du classeur.'));
  const s = app.store;
  // Conservation de l'original dans la bibliothèque des relectures historiques
  const { document } = SP.deposer(app, ctx, { zone: 'relectures', dossier: 'reprise', nom: `${ctx.today}_${a.nom}`, buffer: Buffer.from(a.contenuBase64, 'base64'), type: 'REPRISE', cle: `reprise:${b.jeton}` });
  const crees = [];
  const aArchiver = [];
  const ctxResp = { ...ctx, roles: new Set([...ctx.roles, 'RESP_DEPT']) };
  for (const p of a.projets.filter((x) => x.action === 'CREER')) {
    const projet = P.creerProjet(app, ctxResp, {
      code: p.code || undefined, intitule: p.intitule, entite: p.entite || 'Non renseignée', objectif: p.objectif, phase: p.phase, architecteReferentId: p.architecteId, forcer: true,
      reprise: { source: a.nom, documentId: document.id, ligne: p.ligne, date: ctx.today, detailRepris: !!b.detailRepris, mention: b.detailRepris ? 'Détail repris dans ArchiTASC' : 'Détail historique consultable dans le classeur Excel d’origine' },
    });
    const equipe = projet.equipe.map((e) => (p.equipe[e.role] ? { ...e, personneId: p.equipe[e.role] } : e));
    s.update('projets', projet.id, { equipe }, meta(ctx));
    if (p.statut === 'ARCHIVE') aArchiver.push(projet.id);
    if (p.dpoApplicable === 'oui' || p.dpoApplicable === 'non') {
      const f = require('./fiches').creerFiche(app, ctxResp, projet.id, { type: 'DPO' });
      s.update('fiches', f.id, { statut: p.dpoApplicable === 'non' ? 'NON_APPLICABLE' : p.referenceDpo ? 'TERMINEE' : 'EN_COURS', motifNA: p.dpoApplicable === 'non' ? 'Reprise : DPO non applicable' : '', data: { ...f.data, applicabilite: p.dpoApplicable === 'oui' ? 'OUI' : 'NON', referenceDpo: p.referenceDpo, etat: 'Repris de l’historique' } }, meta(ctx));
    }
    crees.push(projet.id);
  }
  let nbDocs = 0;
  for (const d of a.documents.filter((x) => x.action === 'CREER')) {
    const projet = s.get('projets', d.code);
    if (!projet) continue;
    const dat = P.creerDat(app, { ...ctxResp }, projet.id, { type: d.type, titre: d.titre || `${P.libType(app, d.type)} repris`, proprietaireId: projet.architecteReferentId, lienWord: d.lien, numeroVersion: d.version });
    const v = s.get('versions', dat.versionCouranteId);
    if (d.issue) {
      const dec = s.insert('decisions', { demandeId: null, seanceId: null, projetId: projet.id, datId: dat.id, versionId: v.id, issue: d.issue, motifs: 'Décision reprise de l’historique Excel', suite: '', date: d.dateDecision || ctx.today, enregistreLe: ctx.now.toISOString(), decideurId: ctx.user.id, qualiteDecideur: 'Reprise historique', snapshot: {}, reprise: true }, meta(ctx));
      s.update('versions', v.id, { statut: { VALIDE: 'VALIDEE', VALIDE_RESERVE: 'VALIDEE_RESERVE', NON_VALIDE: 'NON_VALIDEE' }[d.issue] }, meta(ctx));
      s.update('dats', dat.id, { derniereDecisionId: dec.id, etape: d.issue, avancement: 100, pdfHistorique: d.pdf || null }, meta(ctx));
    }
    nbDocs++;
  }
  for (const id of aArchiver) s.update('projets', id, { statut: 'ARCHIVE' }, meta(ctx));
  analyses.delete(b.jeton);
  app.log(ctx, { entite: 'reprise', entiteId: document.id, action: 'REPRISE', libelle: `Reprise Excel « ${a.nom} » : ${crees.length} projet(s), ${nbDocs} DAT`, apres: { projets: crees, original: document.url }, sensible: true });
  return { projets: crees, documents: nbDocs, original: P.documentVue(app, document.id) };
}

module.exports = { exportPortefeuille, exportRegistre, modeleReprise, analyser, valider, COLS_PROJETS, COLS_DOCS };
