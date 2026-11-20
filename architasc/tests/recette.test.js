'use strict';
/**
 * Tests de recette métier A1 à A8 (chapitre 7 du cahier des charges),
 * plus quelques tests techniques (persistance, conflits, idempotence).
 * Lancement : npm test
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const os = require('os');
const fs = require('fs');
const path = require('path');
const { creerApplication } = require('../server/app');
const { addDays, isoDate } = require('../server/core/util');
const { readXlsx, sheetToObjects } = require('../server/core/xlsx');
const { writeZip } = require('../server/core/zip');
const { toXml, fromXml } = require('../server/data/persistence');
const P = require('../server/domain/projets');
const D = require('../server/domain/demandes');
const S = require('../server/domain/seances');
const Rl = require('../server/domain/relecture');
const Dc = require('../server/domain/decisions');
const F = require('../server/domain/fiches');
const Pub = require('../server/domain/publications');
const Pil = require('../server/domain/pilotage');
const Rep = require('../server/domain/reprise');
const Adm = require('../server/domain/admin');

function nouvelleApp() {
  const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'architasc-test-'));
  const a = creerApplication({ stockage: 'memoire', fichier: null, dataDir, port: 0, publicDir: path.join(__dirname, '..', 'public') });
  return { app: a.app, store: a.store, ctx: (u) => a.app.ctx(u), dataDir };
}

const T = isoDate(new Date());
const J = (n) => addDays(T, n);
const datDe = (store, projetId, type) => store.find('dats', (d) => d.projetId === projetId && d.type === type);
const attendErreur = (fn, status, motif) => assert.throws(fn, (e) => e.status === status && (!motif || motif.test(e.message)));

function docxMinimal(titre) {
  const xml = '<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>'
    + `<w:p><w:pPr><w:pStyle w:val="Titre1"/></w:pPr><w:r><w:t>${titre}</w:t></w:r></w:p>`
    + '<w:p><w:r><w:t xml:space="preserve">Contexte et enjeux de l’application mobile. </w:t></w:r></w:p>'
    + '<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Composant</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Hébergement</w:t></w:r></w:p></w:tc></w:tr>'
    + '<w:tr><w:tc><w:p><w:r><w:t>API mobile</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Cloud privé</w:t></w:r></w:p></w:tc></w:tr></w:tbl>'
    + '</w:body></w:document>';
  return writeZip([{ name: '[Content_Types].xml', data: '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"/>' }, { name: 'word/document.xml', data: xml }]);
}

test('A1 · Affectation : recherche par chef de projet et réaffectation du DAT-D', () => {
  const { app, store, ctx } = nouvelleApp();
  const res = Pil.rechercher(app, ctx('cmartin'), { q: 'Romain Chevalier' });
  const citrix = res.resultats.find((r) => r.projet.id === 'PRJ-2026-014');
  assert.ok(citrix, 'le projet Citrix est retrouvé par son chef de projet');
  assert.ok(citrix.raisons.some((x) => /Chef de projet/.test(x)));
  assert.deepEqual(citrix.dats.map((d) => d.libelle.slice(0, 5)).sort(), ['DAT-D', 'DAT-G']);

  const datD = datDe(store, 'PRJ-2026-014', 'D');
  // Avant réaffectation, Julien Moreau est hors du périmètre du projet : le DAT lui est invisible.
  attendErreur(() => P.declarerAvancement(app, ctx('jmoreau'), datD.id, { valeur: 50 }), 404);
  P.reaffecterDat(app, ctx('cmartin'), datD.id, { personneId: 'jmoreau', motif: 'Rééquilibrage du plan de charge' });
  const apres = store.get('dats', datD.id);
  assert.equal(apres.proprietaireId, 'jmoreau');
  assert.equal(apres.proprietaires.length, 2, "l'historique des titulaires est conservé");
  assert.equal(apres.proprietaires[0].personneId, 'tbernard');
  assert.ok(apres.proprietaires[0].fin, "l'ancienne période de responsabilité est close");
  const log = store.find('journal', (j) => j.datId === datD.id && j.action === 'AFFECTATION');
  assert.ok(log && log.sensible && log.avant.proprietaire === 'Thomas Bernard' && log.apres.proprietaire === 'Julien Moreau');
  // Droits conformes au nouveau périmètre
  P.declarerAvancement(app, ctx('jmoreau'), datD.id, { valeur: 50 });
  attendErreur(() => P.declarerAvancement(app, ctx('amercier'), datD.id, { valeur: 55 }), 403);
  attendErreur(() => P.reaffecterDat(app, ctx('tbernard'), datD.id, { personneId: 'tbernard' }), 403);
});

test('A2 · Seuil : Pré-TASC bloquée à 79 %, envoyée à 80 % avec boîte TASC, acteurs requis et liens', () => {
  const { app, store, ctx } = nouvelleApp();
  const dat = datDe(store, 'PRJ-2026-042', 'G');
  assert.equal(dat.avancement, 79);
  const dem = store.find('demandes', (d) => d.datId === dat.id && d.statut === 'BROUILLON');
  const prev = D.previsualiser(app, ctx('slefevre'), dem.id);
  assert.equal(prev.eligibilite.ok, false);
  assert.equal(prev.eligibilite.seuil, 80);
  attendErreur(() => D.envoyer(app, ctx('slefevre'), dem.id, { confirme: true }), 422, /Seuil non atteint/);
  assert.equal(store.get('demandes', dem.id).statut, 'BROUILLON', 'la demande reste en brouillon');

  P.declarerAvancement(app, ctx('slefevre'), dat.id, { valeur: 80 });
  const r = D.envoyer(app, ctx('slefevre'), dem.id, { confirme: true });
  assert.equal(r.ok, true);
  assert.equal(r.message, 'Demande envoyée');
  const mail = store.get('courriels', store.get('demandes', dem.id).courrielId);
  assert.equal(mail.a[0].email, app.params.boiteTasc, 'boîte fonctionnelle TASC');
  const requis = mail.cc.map((x) => x.personneId);
  assert.ok(requis.includes('landre') && requis.includes('kbenali'), 'chef de projet et SSI requis');
  assert.ok(mail.informes.length >= 0);
  assert.match(mail.objet, /^\[Demande Pré-TASC\] Dématérialisation des factures fournisseurs • DAT-G v0\.8 • créneau souhaité le/);
  assert.match(mail.corps, /Dossiers%20DAT\/PRJ-2026-042\/DAT-G_Factures\.docx/, 'lien vers le DAT');
  assert.match(mail.corps, /#\/dats\/.*onglet=relecture/, 'lien vers la relecture');
  assert.match(mail.corps, /Architecte à contacter : Sophie Lefèvre/);
  // Relance : pas de doublon
  const r2 = D.envoyer(app, ctx('slefevre'), dem.id, { confirme: true });
  assert.equal(r2.doublon, true);
  assert.equal(store.filter('courriels', (c) => c.demandeId === dem.id && c.type === 'DEMANDE').length, 1);
});

test('A3 · Report : les trois informations sont conservées et une seule séance à venir est comptée', () => {
  const { app, store, ctx } = nouvelleApp();
  const dat = datDe(store, 'PRJ-2026-014', 'G');
  const dem = store.find('demandes', (d) => d.datId === dat.id && d.typeComite === 'TASC' && d.statut === 'ENVOYEE');
  assert.equal(dem.dateSouhaitee, J(20));
  const seance = store.find('seances', (s) => s.type === 'TASC' && s.date === J(20));
  D.confirmer(app, ctx('nrousseau'), dem.id, { seanceId: seance.id });
  const r = D.reporter(app, ctx('nrousseau'), dem.id, { date: J(27), heure: '14:00', motif: 'Président indisponible' });
  assert.equal(r.demande.dateSouhaitee, J(20), 'date souhaitée');
  assert.equal(r.demande.reports[0].ancienneDate, J(20), 'créneau initialement confirmé');
  assert.equal(r.demande.reports[0].nouvelleDate, J(27), 'nouveau créneau');
  assert.equal(r.demande.reports[0].motif, 'Président indisponible');
  assert.equal(r.demande.seance.date, J(27));
  const mail = store.find('courriels', (c) => c.demandeId === dem.id && c.type === 'REPORT');
  assert.ok(mail && mail.ics && /SEQUENCE:1/.test(mail.ics), 'les invités reçoivent la mise à jour (invitation .ics)');
  assert.ok(mail.cc.some((x) => x.personneId === 'rchevalier'));
  // Vue d'un membre du projet Citrix uniquement (PRA) : une seule séance à venir
  const tb = Pil.listeIndicateur(app, ctx('oroux'), { cle: 'planification.aVenir' });
  assert.equal(tb.items.length, 1);
  assert.match(tb.items[0].titre, /TASC/);
  const vue = P.vueProjet(app, ctx('cmartin'), 'PRJ-2026-014');
  const passage = vue.passages.find((p) => p.id === dem.id);
  assert.equal(passage.dateSouhaitee, J(20));
  assert.equal(passage.dateConfirmee, J(27));
  assert.equal(passage.reports.length, 1);
});

test('A4 · Relecture : correction acceptée, point bloquant empêchant la TASC, version relue accessible', () => {
  const { app, store, ctx } = nouvelleApp();
  const dat = datDe(store, 'PRJ-2026-050', 'F');
  const dem = store.find('demandes', (d) => d.datId === dat.id && d.statut === 'ENVOYEE');
  // Copie figée de la version soumise
  const v1 = store.get('versions', dem.versionId);
  P.joindreFichier(app, ctx('jmoreau'), v1.id, { nom: 'DAT-F_Mobile.docx', contenuBase64: docxMinimal('Architecture fonctionnelle').toString('base64') });
  const conf = D.confirmer(app, ctx('nrousseau'), dem.id, { date: J(3), heure: '09:00' });
  const rSsi = Rl.ajouterRemarque(app, ctx('kbenali'), dem.id, { domaine: 'Sécurité (SSI)', section: '§4', texte: 'Chiffrer le stockage local du terminal.', bloquant: true });
  const rPair = Rl.ajouterRemarque(app, ctx('hfaure'), dem.id, { domaine: 'Infrastructure', texte: 'Décrire la synchronisation hors ligne.', bloquant: true });
  // Le Word est modifié dans SharePoint : écart signalé, la version relue reste accessible
  P.signalerModificationSource(app, ctx('jmoreau'), v1.id, { identifiantActuel: '7.0' });
  assert.equal(store.get('demandes', dem.id).ecartSource, true);
  const doc = store.get('documents', store.get('versions', v1.id).documentId);
  assert.ok(fs.existsSync(path.join(app.config.dataDir, 'sharepoint', doc.fichier)), 'copie figée conservée');
  D.maintenirVersion(app, ctx('jmoreau'), dem.id, { motif: 'Modification de forme : la copie figée fait foi.' });
  S.traiterPoint(app, ctx('nrousseau'), conf.seance.id, dem.id, { action: 'EXAMINE' });
  // Correction rattachée à la remarque SSI puis acceptée
  const v2 = P.creerVersion(app, ctx('jmoreau'), dat.id, { numero: 'v1.1' });
  Rl.repondre(app, ctx('jmoreau'), rSsi.id, { type: 'CORRIGEE', texte: 'Chiffrement AES activé (§4).', versionCorrigeeId: v2.id });
  Rl.accepter(app, ctx('kbenali'), rSsi.id, {});
  const rem = store.get('remarques', rSsi.id);
  assert.equal(rem.statut, 'ACCEPTEE');
  assert.equal(rem.reponses[0].versionCorrigee, 'v1.1');
  assert.equal(rem.versionId, v1.id, 'la remarque reste rattachée à la version relue');
  // Point bloquant encore ouvert : présentation en TASC impossible (règle par défaut)
  P.declarerAvancement(app, ctx('jmoreau'), dat.id, { valeur: 95 });
  const t = D.creerDemande(app, ctx('jmoreau'), dat.id, { typeComite: 'TASC', versionId: v2.id, dateSouhaitee: J(30) });
  attendErreur(() => D.envoyer(app, ctx('jmoreau'), t.id, { confirme: true }), 422, /remarque\(s\) bloquante\(s\)/);
  const ctrl = Rl.controlePresentation(app, store.get('dats', dat.id), v2.id);
  assert.equal(ctrl.ok, false);
  assert.ok(ctrl.remarquesRestantes.some((r) => r.id === rPair.id));
  // Arbitrage motivé et tracé : la remarque écartée lève le blocage
  attendErreur(() => Rl.ecarter(app, ctx('jmoreau'), rPair.id, { motif: 'x' }), 403);
  Rl.ecarter(app, ctx('pgarnier'), rPair.id, { motif: 'Synchronisation traitée dans le DAT-D.' });
  assert.equal(D.envoyer(app, ctx('jmoreau'), t.id, { confirme: true }).ok, true);
  assert.ok(store.find('journal', (j) => j.entiteId === rPair.id && j.action === 'ARBITRAGE' && j.sensible));
});

test('A5 · Décisions : trois issues dans le CR, motif de refus, réserve levée tracée, PDF sur la version examinée', () => {
  const { app, store, ctx } = nouvelleApp();
  const seance = store.find('seances', (s) => s.type === 'TASC' && s.date === J(-40));
  const cr = S.contenuCR(app, seance);
  assert.deepEqual(cr.points.map((p) => p.issue).sort(), ['NON_VALIDE', 'VALIDE', 'VALIDE_RESERVE']);
  const refus = cr.points.find((p) => p.issue === 'NON_VALIDE');
  assert.match(refus.motifs, /Trajectoire de migration/);
  assert.equal(cr.points.find((p) => p.issue === 'VALIDE_RESERVE').reserves.length, 2);
  assert.equal(seance.cr.statut, 'PUBLIE');
  // Réserve : reste attribuée jusqu'à sa levée tracée
  const datRh = datDe(store, 'PRJ-2026-021', 'G');
  const resPra = store.find('reserves', (r) => r.datId === datRh.id && r.statut === 'PREUVE_SOUMISE');
  const resHab = store.find('reserves', (r) => r.datId === datRh.id && r.statut === 'OUVERTE');
  assert.equal(resHab.responsableId, 'cbonnet');
  attendErreur(() => Dc.statuerLevee(app, ctx('slefevre'), resPra.id, { accepte: true }), 403);
  Dc.statuerLevee(app, ctx('pgarnier'), resPra.id, { accepte: true, commentaire: 'Test de bascule probant.' });
  const levee = store.get('reserves', resPra.id);
  assert.equal(levee.statut, 'LEVEE');
  assert.equal(levee.leveePar, 'pgarnier');
  assert.ok(levee.historique.some((h) => h.action === 'LEVEE'));
  const decision = store.get('decisions', levee.decisionId);
  assert.equal(decision.issue, 'VALIDE_RESERVE', 'la décision initiale reste consultable');
  // PDF publié : version examinée
  const pub = store.find('publications', (p) => p.decisionId === decision.id);
  assert.equal(pub.statut, 'PUBLIE');
  const doc = store.get('documents', pub.editions[0].documentId);
  assert.equal(doc.meta.versionId, decision.versionId);
  const pdf = fs.readFileSync(path.join(app.config.dataDir, 'sharepoint', doc.fichier));
  assert.equal(pdf.slice(0, 5).toString(), '%PDF-');
  // Nouvelle décision sur une version corrigée après non-validation (nouveau passage)
  const datMsg = datDe(store, 'PRJ-2026-030', 'G');
  assert.equal(datMsg.etape, 'NON_VALIDE');
  assert.ok(store.find('actions', (a) => a.datId === datMsg.id && /nouveau passage/.test(a.libelle)));
});

test('A6 · Incident : dépôt PDF indisponible, reprise sans doublon ni modification du résultat', () => {
  const { app, store, ctx } = nouvelleApp();
  const dat = datDe(store, 'PRJ-2025-087', 'G');
  const pub = store.find('publications', (p) => p.datId === dat.id);
  assert.equal(pub.statut, 'A_PUBLIER');
  const issueAvant = store.get('decisions', pub.decisionId).issue;
  Adm.majParametres(app, ctx('mdubois'), { simulation: { echecCourriel: false, echecSharePoint: true } });
  const e1 = Pub.publier(app, ctx('nrousseau'), pub.id);
  assert.equal(e1.ok, false);
  assert.equal(e1.publication.statut, 'EN_ERREUR');
  assert.match(e1.erreur, /indisponible/);
  const e2 = Pub.publier(app, ctx('nrousseau'), pub.id);
  assert.equal(e2.ok, false);
  assert.equal(store.filter('courriels', (c) => c.cle === `pub:${pub.id}:alerte`).length, 1, 'une seule alerte');
  Adm.majParametres(app, ctx('mdubois'), { simulation: { echecCourriel: false, echecSharePoint: false } });
  const ok = Pub.publier(app, ctx('nrousseau'), pub.id);
  assert.equal(ok.ok, true);
  assert.equal(ok.publication.editions.length, 1, 'une seule édition');
  const encore = Pub.publier(app, ctx('nrousseau'), pub.id);
  assert.equal(encore.dejaPublie, true);
  assert.equal(store.get('publications', pub.id).editions.length, 1);
  assert.equal(store.filter('documents', (d) => d.meta && d.meta.publicationId === pub.id).length, 1, 'pas de PDF dupliqué');
  assert.equal(store.filter('notifications', (n) => n.cle === `pub:${pub.id}:ed1` && n.personneId === 'rchevalier').length, 1, 'pas de notification dupliquée');
  assert.equal(store.get('decisions', pub.decisionId).issue, issueAvant, 'résultat de séance inchangé');
  assert.equal(store.get('dats', dat.id).versionReferenceId, store.get('decisions', pub.decisionId).versionId);
});

test('A7 · Confidentialité : hors périmètre rien n’apparaît, contributeur limité aux détails permis', () => {
  const { app, store, ctx } = nouvelleApp();
  // Paul Henry : chef de projet du seul projet « Application mobile terrain »
  const ph = ctx('phenry');
  assert.deepEqual(P.listerProjets(app, ph).map((p) => p.id), ['PRJ-2026-050']);
  assert.equal(Pil.rechercher(app, ph, { q: 'DPO-2026-0147' }).total, 0);
  assert.equal(Pil.rechercher(app, ph, { q: 'Refonte' }).total, 0);
  assert.equal(Pil.rechercher(app, ph, { q: 'DPO-2026-0201' }).total, 0, 'pas de recherche par référence DPO sans habilitation');
  attendErreur(() => P.vueProjet(app, ph, 'PRJ-2026-021'), 404);
  assert.equal(Pil.tableauDeBord(app, ph, {}).valeurs.portefeuille.projets, 1);
  const sheets = readXlsx(Rep.exportPortefeuille(app, ph));
  const projets = sheetToObjects(sheets.find((s) => s.name === 'Projets'));
  assert.deepEqual(projets.map((p) => p['Code projet']), ['PRJ-2026-050']);
  const fiches = sheetToObjects(sheets.find((s) => s.name === 'Fiches métier'));
  assert.ok(fiches.every((f) => f['Référence DPO'] === '' || f['Référence DPO'] === 'Accès restreint'));
  assert.ok(!JSON.stringify(sheets).includes('DPO-2026-0201'));
  const pubRh = store.find('publications', (p) => p.projetId === 'PRJ-2026-021' && p.statut === 'PUBLIE');
  const routes = require('../server/api/routes');
  void routes;
  // Contributeur autorisé (cheffe de projet du portail RH) : statut DPO visible, détail masqué
  const la = ctx('landre');
  const vue = P.vueProjet(app, la, 'PRJ-2026-021');
  const dpo = vue.fiches.find((f) => f.type === 'DPO');
  assert.equal(dpo.statut, 'TERMINEE');
  assert.equal(dpo.referenceDpo, null);
  assert.equal(dpo.accesDetail, false);
  const fiche = F.vueFiche(app, la, dpo.id);
  assert.equal(fiche.fiche.data.masque, true);
  assert.equal(fiche.fiche.data.objetSaisine, undefined);
  assert.equal(Pil.rechercher(app, la, { q: 'DPO-2026-0147' }).total, 0);
  attendErreur(() => F.modifierFiche(app, la, dpo.id, { data: { referenceDpo: 'X' } }), 403);
  // L'architecte du projet est habilité
  assert.equal(Pil.rechercher(app, ctx('slefevre'), { q: 'DPO-2026-0147' }).total, 1);
  assert.ok(pubRh);
});

test('A8 · Comptage : séances et passages, fiche non applicable exclue du taux, brouillon et PDF approuvé', () => {
  const { app, store, ctx } = nouvelleApp();
  const tb = Pil.tableauDeBord(app, ctx('cmartin'), { du: J(-45), au: J(-35) });
  assert.equal(tb.valeurs.comites.TASC.seances, 1, 'une séance');
  assert.equal(tb.valeurs.comites.TASC.passages, 3, 'trois DAT examinés = trois passages');
  // Fiches DPO : les non applicables sont exclues du dénominateur
  const actifs = new Set(store.filter('projets', (p) => p.statut === 'ACTIF').map((p) => p.id));
  const dpo = store.filter('fiches', (f) => f.type === 'DPO' && actifs.has(f.projetId));
  const na = dpo.filter((f) => f.statut === 'NON_APPLICABLE').length;
  const faites = dpo.filter((f) => f.statut === 'TERMINEE').length;
  const ligne = tb.valeurs.fiches.find((f) => f.type === 'DPO');
  assert.ok(na >= 1);
  assert.equal(ligne.nonApplicables, na);
  assert.equal(ligne.applicables, dpo.length - na);
  assert.equal(ligne.taux, Math.round((faites / (dpo.length - na)) * 1000) / 10);
  assert.equal(F.synthese([{ statut: 'NON_APPLICABLE' }]).libelleTaux, 'Sans objet');
  // Révisions : un DAT compte pour un seul livrable
  assert.equal(tb.valeurs.portefeuille.dats, store.filter('dats', (d) => actifs.has(d.projetId)).length);
  // Brouillon récent : le PDF approuvé reste visible
  const ligneRh = P.ligneDat(app, ctx('cmartin'), datDe(store, 'PRJ-2026-021', 'G'));
  assert.equal(ligneRh.brouillon.numero, 'v2.1');
  assert.equal(ligneRh.reference.numero, 'v1.2');
  assert.ok(ligneRh.reference.pdf && ligneRh.reference.pdf.lien);
});

test('Technique · persistance XML sans perte', () => {
  const { store } = nouvelleApp();
  const snap = store.snapshot();
  const back = fromXml(toXml(snap));
  const canon = (o) => (Array.isArray(o) ? `[${o.map(canon).join(',')}]` : o && typeof o === 'object' ? `{${Object.keys(o).sort().map((k) => `${k}:${canon(o[k])}`).join(',')}}` : JSON.stringify(o));
  for (const c of Object.keys(snap.collections)) assert.equal(canon(back.collections[c]), canon(snap.collections[c]), c);
});

test('Technique · conflit de modification signalé avant écrasement', () => {
  const { app, store, ctx } = nouvelleApp();
  const p = store.get('projets', 'PRJ-2026-014');
  const rev = p._rev;
  P.modifierProjet(app, ctx('cmartin'), p.id, { pointBloquant: 'Attente du bastion', _rev: rev });
  attendErreur(() => P.modifierProjet(app, ctx('tbernard'), p.id, { pointBloquant: 'Autre', _rev: rev }), 409, /Modification concurrente/);
  assert.equal(store.get('projets', p.id).pointBloquant, 'Attente du bastion');
});

test('Technique · échec de courriel puis relance sans doublon', () => {
  const { app, store, ctx } = nouvelleApp();
  const dat = datDe(store, 'PRJ-2026-042', 'G');
  P.declarerAvancement(app, ctx('slefevre'), dat.id, { valeur: 85 });
  const dem = store.find('demandes', (d) => d.datId === dat.id);
  Adm.majParametres(app, ctx('mdubois'), { simulation: { echecCourriel: true, echecSharePoint: false } });
  const r1 = D.envoyer(app, ctx('slefevre'), dem.id, { confirme: true });
  assert.equal(r1.ok, false);
  assert.equal(store.get('demandes', dem.id).statut, 'A_ENVOYER');
  Adm.majParametres(app, ctx('mdubois'), { simulation: { echecCourriel: false, echecSharePoint: false } });
  const r2 = D.envoyer(app, ctx('slefevre'), dem.id, { confirme: true });
  assert.equal(r2.ok, true);
  const mails = store.filter('courriels', (c) => c.cle === `demande:${dem.id}:envoi`);
  assert.equal(mails.length, 1);
  assert.equal(mails[0].tentatives, 2);
});

test('Technique · reprise Excel : anomalies présentées avant validation', () => {
  const { app, store, ctx } = nouvelleApp();
  const modele = Rep.modeleReprise();
  const a = Rep.analyser(app, ctx('mdubois'), { nom: 'modele.xlsx', contenuBase64: modele.toString('base64') });
  assert.equal(a.anomalies.orphelins.length, 1);
  assert.equal(a.anomalies.dpoManquantes.length, 1);
  const v = Rep.valider(app, ctx('mdubois'), { jeton: a.jeton });
  assert.equal(v.projets.length, 2);
  assert.ok(store.get('projets', 'PRJ-2023-041').reprise.mention);
  const lr = P.ligneDat(app, ctx('cmartin'), datDe(store, 'PRJ-2023-041', 'G'));
  assert.equal(lr.derniereDecision.issue, 'VALIDE');
  assert.ok(lr.reference.historique);
});
