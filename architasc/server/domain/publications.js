'use strict';
/**
 * Chapitre 5 — Publication des DAT validés : production du PDF de référence,
 * dépôt dans la bibliothèque SharePoint, états À publier / En cours / Publié / En erreur,
 * reprise sans doublon et rectificatifs.
 */
const { err, assert, isBlank, fmtDate, fmtDateLong, fmtDateTime } = require('../core/util');
const { PdfBuilder } = require('../core/pdf');
const { extractDocx } = require('../core/docx');
const R = require('./referentiel');
const H = require('./habilitations');
const P = require('./projets');
const SP = require('../services/sharepoint');
const Courriel = require('../services/courriel');

const meta = (ctx) => ({ now: ctx.now, by: ctx.user.id });

function creerPublication(app, ctx, decision) {
  const s = app.store;
  const existante = s.find('publications', (p) => p.decisionId === decision.id);
  if (existante) return existante;
  const attente = decision.issue === 'VALIDE_RESERVE' && app.params.reglePublicationReserve === 'APRES_LEVEE';
  const pub = s.insert('publications', {
    projetId: decision.projetId, datId: decision.datId, versionId: decision.versionId, decisionId: decision.id,
    statut: attente ? 'EN_ATTENTE_LEVEE' : 'A_PUBLIER', editions: [], tentatives: [], erreur: null, etapeErreur: null, alerteEnvoyee: false,
  }, meta(ctx));
  app.log(ctx, { projetId: decision.projetId, datId: decision.datId, entite: 'publication', entiteId: pub.id, action: 'PUBLICATION', libelle: attente ? 'Publication en attente de la levée des réserves (règle retenue)' : 'PDF de référence à publier' });
  return pub;
}

function debloquer(app, ctx, decisionId) {
  const pub = app.store.find('publications', (p) => p.decisionId === decisionId && p.statut === 'EN_ATTENTE_LEVEE');
  if (!pub) return;
  app.store.update('publications', pub.id, { statut: 'A_PUBLIER' }, meta(ctx));
  const dat = app.store.get('dats', pub.datId);
  app.log(ctx, { projetId: pub.projetId, datId: pub.datId, entite: 'publication', entiteId: pub.id, action: 'PUBLICATION', libelle: 'Toutes les réserves sont levées : PDF à publier' });
  app.notifier(ctx, [dat.proprietaireId], `Réserves levées : le PDF du ${P.libType(app, dat.type)} peut être publié`, `#/dats/${dat.id}?onglet=publication`);
}

/** Conversion de la version Word examinée (contenu textuel) ; échec explicite pour les formats illisibles. */
function convertir(app, version) {
  if (!version.documentId) return { blocs: null, avertissements: ['Aucune copie figée déposée : le PDF reprend l’identification et le lien vers la version source SharePoint (conversion réelle hors périmètre du prototype).'] };
  const doc = app.store.get('documents', version.documentId);
  const nom = (doc.meta && doc.meta.nomOrigine) || doc.nom;
  if (/\.doc$/i.test(nom)) {
    const e = new Error(`Format .doc ancien non converti par le prototype : fournissez une source convertible (.docx) pour la même version ${version.numero}. Le lien de traçabilité vers ${nom} est conservé.`);
    e.etape = 'CONVERSION';
    throw e;
  }
  if (/\.pdf$/i.test(nom)) return { blocs: null, avertissements: ['La copie figée est déjà un PDF : elle est référencée telle quelle en annexe.'] };
  try {
    const { blocks, stats } = extractDocx(SP.lire(app, doc));
    const avert = [];
    if (stats.tableaux) avert.push(`${stats.tableaux} tableau(x) converti(s) en texte : contrôler la mise en forme.`);
    if (stats.schemas) avert.push(`${stats.schemas} schéma(s) non reproduit(s) : contrôler les schémas et annexes dans la source.`);
    return { blocs: blocks, avertissements: avert };
  } catch (x) {
    const e = new Error(`Document illisible (${x.message}) : fournissez une source convertible pour la même version.`);
    e.etape = 'CONVERSION';
    throw e;
  }
}

function pdfDat(app, pub, numeroEdition, motifRectificatif) {
  const s = app.store;
  const dat = s.get('dats', pub.datId);
  const projet = s.get('projets', pub.projetId);
  const v = s.get('versions', pub.versionId);
  const dec = s.get('decisions', pub.decisionId);
  const seance = s.get('seances', dec.seanceId);
  const reserves = s.filter('reserves', (r) => r.decisionId === dec.id);
  const lt = P.libType(app, dat.type);
  const conv = convertir(app, v);
  const pr = app.params.protectionPdf;
  const pdf = new PdfBuilder({
    title: `${projet.id} — ${lt} ${v.numero} — ${dat.titre}`, author: app.nom(dat.proprietaireId), subject: `Dossier d'architecture validé en TASC le ${fmtDate(dec.date)}`,
    keywords: `projet=${projet.id}; type=${lt}; version=${v.numero}; decision=${R.ISSUES[dec.issue]}; date=${dec.date}; edition=${numeroEdition}`,
    header: `${app.params.organisation} — ${projet.id} — ${lt} ${v.numero}`,
    footer: `ArchiTASC • ${projet.id} • ${lt} ${v.numero} • ${R.ISSUES[dec.issue]} le ${fmtDate(dec.date)} • Édition ${numeroEdition} figée`,
    watermark: pr.filigrane ? `${pr.texteFiligrane} — ${projet.id}` : null,
  });
  pdf.spacer(20);
  pdf.text('DOSSIER D’ARCHITECTURE TECHNIQUE — ÉDITION DE RÉFÉRENCE', { font: 'F2', size: 10, color: '#6b7280' });
  pdf.text(`${lt} ${v.numero} — ${dat.titre}`, { font: 'F2', size: 20, color: '#1f3a5f', spaceAfter: 2 });
  pdf.text(`${projet.intitule} (${projet.id})`, { size: 13, color: '#22324a', spaceAfter: 14 });
  pdf.banner(`Décision TASC : ${R.ISSUES[dec.issue].toUpperCase()} — séance du ${fmtDateLong(dec.date)}`, { fill: dec.issue === 'VALIDE' ? '#e7f5ec' : '#fff4e0', color: dec.issue === 'VALIDE' ? '#17643a' : '#8a4b00', size: 12 });
  pdf.keyValues([
    ['Projet', `${projet.id} — ${projet.intitule}`],
    ['Entité', projet.entite],
    ['Type de livrable', lt],
    ['Version examinée', `${v.numero} (identifiant source : ${v.identifiantSource || v.numero})`],
    ['Architecte', app.nom(dat.proprietaireId)],
    ['Décision', `${R.ISSUES[dec.issue]} — ${fmtDateLong(dec.date)} (${app.nom(dec.decideurId)}, ${dec.qualiteDecideur})`],
    ['Séance', seance ? `${R.COMITES[seance.type]} du ${fmtDate(seance.date)} — ${seance.lieu}` : ''],
    ['Motifs', dec.motifs],
    ['Édition', `${numeroEdition}${motifRectificatif ? ` — rectificatif : ${motifRectificatif}` : ''}`],
    ['Source de travail', v.lienSource],
    ['Empreinte de la version', v.empreinte || '—'],
  ]);
  if (reserves.length) {
    pdf.heading('Réserves attachées à la décision', 2);
    pdf.table([{ header: 'Réserve', width: 0.44 }, { header: 'Responsable', width: 0.18 }, { header: 'Échéance', width: 0.13 }, { header: 'État à l’édition', width: 0.25 }], reserves.map((r) => [r.libelle, app.nom(r.responsableId), fmtDate(r.echeance), R.STATUTS_RESERVE[r.statut]]));
  }
  pdf.heading('Protection et diffusion', 2);
  pdf.text(`Publication réservée aux rôles habilités ; lecture limitée au périmètre du projet ${projet.id}. Édition figée : toute correction ultérieure fait l’objet d’un rectificatif relié à cette édition. Protection après téléchargement : ${pr.protectionApresTelechargement}. Signature : ${pr.signature ? 'requise' : 'non requise (à confirmer par la SSI)'}.`, { size: 9 });
  if (conv.avertissements.length) {
    pdf.heading('Contrôle de conversion', 2);
    for (const a of conv.avertissements) pdf.text(`• ${a}`, { size: 9, color: '#8a4b00' });
  }
  if (conv.blocs && conv.blocs.length) {
    pdf.newPage();
    pdf.heading(`Contenu de la version ${v.numero}`, 1);
    for (const b of conv.blocs) {
      if (b.type === 'table') {
        const n = Math.max(1, ...b.rows.map((r) => r.length));
        const w = 1 / n;
        const [h, ...rows] = b.rows;
        pdf.table(Array.from({ length: n }, (_, i) => ({ header: (h && h[i]) || '', width: w })), rows.map((r) => Array.from({ length: n }, (_, i) => r[i] || '')), { size: 8 });
      } else if (b.heading) pdf.heading(b.text, Math.min(3, b.heading));
      else pdf.text(b.text, { size: 9.5 });
    }
  }
  return pdf.build({ creationDate: new Date(`${dec.date}T12:00:00`) });
}

/** Publier ou reprendre une publication en erreur (idempotent : une seule édition, une seule notification). */
function publier(app, ctx, id) {
  const s = app.store;
  const pub = s.get('publications', id);
  assert(pub, err.notFound('Publication introuvable.'));
  const { dat, projet } = P.exigerDat(app, ctx, pub.datId);
  assert(H.peutPublier(ctx, projet, dat), err.forbidden('Publication réservée aux rôles habilités.'));
  if (pub.statut === 'PUBLIE') return { ok: true, dejaPublie: true, publication: vuePublication(app, ctx, pub) };
  assert(['A_PUBLIER', 'EN_ERREUR'].includes(pub.statut), err.rule(pub.statut === 'EN_ATTENTE_LEVEE' ? 'La règle retenue impose la levée de toutes les réserves avant publication.' : 'Publication déjà en cours.'));
  const numero = pub.editions.length + 1;
  const tentative = { date: ctx.now.toISOString(), par: ctx.user.id, edition: numero };
  s.update('publications', id, { statut: 'EN_COURS' }, meta(ctx));
  const v = s.get('versions', pub.versionId);
  let document;
  try {
    let buffer;
    try { buffer = pdfDat(app, pub, numero); } catch (e) { e.etape = e.etape || 'CONVERSION'; throw e; }
    try {
      document = SP.deposer(app, ctx, {
        zone: 'publications', dossier: projet.id, nom: `${projet.id}_${P.libType(app, dat.type)}_${v.numero}_edition-${numero}.pdf`, buffer, projetId: projet.id, type: 'PDF_DAT',
        cle: `pub:${pub.id}:ed${numero}`, meta: { publicationId: pub.id, edition: numero, versionId: v.id, decisionId: pub.decisionId },
      }).document;
    } catch (e) { e.etape = 'DEPOT'; throw e; }
  } catch (e) {
    const fresh = s.get('publications', id);
    const premiere = !fresh.alerteEnvoyee;
    s.update('publications', id, { statut: 'EN_ERREUR', erreur: e.message, etapeErreur: e.etape, tentatives: [...fresh.tentatives, { ...tentative, resultat: 'ECHEC', erreur: e.message, etape: e.etape }], alerteEnvoyee: true }, meta(ctx));
    app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'publication', entiteId: id, action: 'PUBLICATION_ERREUR', libelle: `Échec de publication (${e.etape === 'DEPOT' ? 'dépôt' : 'conversion'}) : ${e.message}`, apres: { erreur: e.message } });
    if (premiere) {
      app.notifier(ctx, [dat.proprietaireId, ctx.user.id], `Publication du PDF ${P.libType(app, dat.type)} ${v.numero} en erreur : ${e.message}`, `#/dats/${dat.id}?onglet=publication`, `pub-alerte:${id}`);
      Courriel.envoyer(app, ctx, {
        cle: `pub:${id}:alerte`, type: 'ALERTE', objet: `[ArchiTASC] Publication en erreur — ${projet.intitule} • ${P.libType(app, dat.type)} ${v.numero}`,
        corps: `Bonjour,\n\nLa publication du PDF de référence a échoué.\nÉtape : ${e.etape === 'DEPOT' ? 'dépôt SharePoint' : 'conversion'}\nErreur : ${e.message}\n\nLa décision TASC est conservée. Reprenez la publication depuis : ${app.params.urlApplication}/#/dats/${dat.id}?onglet=publication\n\nArchiTASC`,
        a: Courriel.destinataire(app, dat.proprietaireId) ? [Courriel.destinataire(app, dat.proprietaireId)] : [], projetId: projet.id, datId: dat.id,
      });
    }
    return { ok: false, erreur: e.message, etape: e.etape, publication: vuePublication(app, ctx, s.get('publications', id)) };
  }
  const fresh = s.get('publications', id);
  const edition = { numero, documentId: document.id, date: ctx.now.toISOString(), par: ctx.user.id, motif: numero === 1 ? 'Édition initiale' : 'Rectificatif', precedente: null };
  s.update('publications', id, { statut: 'PUBLIE', erreur: null, etapeErreur: null, editions: [...fresh.editions, edition], tentatives: [...fresh.tentatives, { ...tentative, resultat: 'SUCCES' }] }, meta(ctx));
  s.update('dats', dat.id, { versionReferenceId: v.id }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'publication', entiteId: id, action: 'PUBLIE', libelle: `PDF de référence publié : ${P.libType(app, dat.type)} ${v.numero}, édition ${numero}`, apres: { document: document.url, sha256: document.sha256.slice(0, 16) + '…' }, sensible: true });
  const equipe = (projet.equipe || []).map((e) => e.personneId).filter(Boolean);
  app.notifier(ctx, equipe, `PDF publié : ${projet.intitule} — ${P.libType(app, dat.type)} ${v.numero} (édition ${numero})`, `#/dats/${dat.id}?onglet=publication`, `pub:${id}:ed${numero}`);
  return { ok: true, publication: vuePublication(app, ctx, s.get('publications', id)) };
}

/** Rectificatif : nouvelle édition reliée à la précédente, avec motif et auteur. */
function rectificatif(app, ctx, id, b) {
  const s = app.store;
  const pub = s.get('publications', id);
  assert(pub, err.notFound());
  const { dat, projet } = P.exigerDat(app, ctx, pub.datId);
  assert(H.peutPublier(ctx, projet, dat), err.forbidden());
  assert(pub.statut === 'PUBLIE', err.rule('Un rectificatif porte sur une édition publiée.'));
  assert(!isBlank(b.motif), err.badRequest('Le motif du rectificatif est obligatoire.'));
  if (b.changementArchitecture) throw err.rule('Un changement d’architecture suit le circuit d’une nouvelle version du DAT (rédaction, Pré-TASC, TASC), pas un rectificatif.');
  const numero = pub.editions.length + 1;
  const precedente = pub.editions[pub.editions.length - 1];
  let document;
  try {
    const buffer = pdfDat(app, pub, numero, b.motif);
    document = SP.deposer(app, ctx, {
      zone: 'publications', dossier: projet.id, nom: `${projet.id}_${P.libType(app, dat.type)}_${s.get('versions', pub.versionId).numero}_edition-${numero}.pdf`, buffer, projetId: projet.id, type: 'PDF_DAT',
      cle: `pub:${pub.id}:ed${numero}`, meta: { publicationId: pub.id, edition: numero, rectificatif: true },
    }).document;
  } catch (e) {
    throw err.unavailable(`Rectificatif non publié : ${e.message}`);
  }
  const edition = { numero, documentId: document.id, date: ctx.now.toISOString(), par: ctx.user.id, motif: b.motif, precedente: precedente ? precedente.numero : null };
  s.update('publications', id, { editions: [...pub.editions, edition] }, meta(ctx));
  app.log(ctx, { projetId: projet.id, datId: dat.id, entite: 'publication', entiteId: id, action: 'RECTIFICATIF', libelle: `Rectificatif : édition ${numero} reliée à l'édition ${precedente.numero}`, avant: { edition: precedente.numero }, apres: { edition: numero, motif: b.motif, auteur: app.nom(ctx.user.id) }, sensible: true });
  return vuePublication(app, ctx, s.get('publications', id));
}

function vuePublication(app, ctx, pub) {
  const s = app.store;
  const dat = s.get('dats', pub.datId);
  const projet = s.get('projets', pub.projetId);
  const v = s.get('versions', pub.versionId);
  const dec = s.get('decisions', pub.decisionId);
  return {
    id: pub.id, statut: pub.statut, libelleStatut: R.STATUTS_PUBLICATION[pub.statut], erreur: pub.erreur, etapeErreur: pub.etapeErreur,
    projet: { id: projet.id, intitule: projet.intitule }, dat: { id: dat.id, libelle: P.libType(app, dat.type), titre: dat.titre }, version: v.numero, versionId: v.id,
    decision: { id: dec.id, issue: dec.issue, libelle: R.ISSUES[dec.issue], date: dec.date },
    editions: pub.editions.map((e) => ({ ...e, parNom: app.nom(e.par), document: P.documentVue(app, e.documentId), courante: e.numero === pub.editions.length })),
    tentatives: (pub.tentatives || []).map((t) => ({ ...t, parNom: app.nom(t.par), libelleDate: fmtDateTime(t.date) })),
    reference: dat.versionReferenceId === v.id,
    droits: { publier: H.peutPublier(ctx, projet, dat) && ['A_PUBLIER', 'EN_ERREUR'].includes(pub.statut), rectifier: H.peutPublier(ctx, projet, dat) && pub.statut === 'PUBLIE' },
  };
}

function listerPublications(app, ctx, q = {}) {
  const vis = new Set(H.projetsVisibles(ctx).map((p) => p.id));
  let l = app.store.filter('publications', (p) => vis.has(p.projetId));
  if (q.statut) { const st = String(q.statut).split(','); l = l.filter((p) => st.includes(p.statut)); }
  return l.sort((a, b) => (b._maj || '').localeCompare(a._maj || '')).map((p) => vuePublication(app, ctx, p));
}

module.exports = { creerPublication, debloquer, publier, rectificatif, vuePublication, listerPublications, pdfDat };
