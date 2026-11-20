'use strict';
/**
 * Jeu de données de démonstration. Il est construit en rejouant le processus métier
 * avec les services de l'application (dates relatives à aujourd'hui), ce qui garantit
 * sa cohérence avec les règles de gestion.
 */
const { addDays, isoDate } = require('../core/util');
const R = require('../domain/referentiel');
const P = require('../domain/projets');
const F = require('../domain/fiches');
const D = require('../domain/demandes');
const S = require('../domain/seances');
const Rl = require('../domain/relecture');
const Dc = require('../domain/decisions');
const Pub = require('../domain/publications');

const PERSONNES = [
  ['cmartin', 'Claire', 'Martin', ['RESP_DEPT'], 'Responsable du département Architecture SI', 'Département Architecture SI'],
  ['tbernard', 'Thomas', 'Bernard', ['ARCHITECTE'], 'Architecte SI', 'Département Architecture SI'],
  ['slefevre', 'Sophie', 'Lefèvre', ['ARCHITECTE'], 'Architecte SI', 'Département Architecture SI'],
  ['jmoreau', 'Julien', 'Moreau', ['ARCHITECTE'], 'Architecte SI', 'Département Architecture SI'],
  ['amercier', 'Antoine', 'Mercier', ['ARCHITECTE', 'PAIR'], 'Architecte SI senior', 'Département Architecture SI'],
  ['hfaure', 'Hélène', 'Faure', ['ARCHITECTE', 'PAIR'], 'Architecte infrastructure', 'Département Architecture SI'],
  ['nrousseau', 'Nadia', 'Rousseau', ['SECRETARIAT'], 'Secrétariat TASC', 'Département Architecture SI'],
  ['pgarnier', 'Philippe', 'Garnier', ['PRESIDENCE'], 'Président de la TASC — DSI adjoint', 'Direction des systèmes d’information'],
  ['ifournier', 'Isabelle', 'Fournier', ['EA'], "Architecte d'entreprise (déléguée de la présidence)", 'Urbanisation'],
  ['mdubois', 'Marc', 'Dubois', ['ADMIN'], 'Administrateur des référentiels', 'Département Architecture SI'],
  ['kbenali', 'Karim', 'Benali', ['SSI'], 'Référent sécurité SI', 'RSSI'],
  ['elaurent', 'Émilie', 'Laurent', ['DPO'], 'Déléguée à la protection des données', 'Juridique'],
  ['lpetit', 'Lucas', 'Petit', ['SAM'], 'Référent Software Asset Management', 'Achats IT'],
  ['oroux', 'Olivier', 'Roux', ['PRA'], 'Responsable continuité', 'Production'],
  ['cblanc', 'Céline', 'Blanc', ['POSTE'], 'Responsable poste de travail', 'Support'],
  ['rchevalier', 'Romain', 'Chevalier', ['CDP'], 'Chef de projet', 'DSI — Projets'],
  ['landre', 'Laura', 'André', ['CDP'], 'Cheffe de projet', 'DSI — Projets'],
  ['nlambert', 'Nicolas', 'Lambert', ['RESP_SOLUTION'], 'Responsable de solution', 'DSI — Applications'],
  ['cbonnet', 'Camille', 'Bonnet', ['RESP_SOLUTION'], 'Responsable de solution', 'DSI — Applications'],
  ['phenry', 'Paul', 'Henry', ['CDP'], 'Chef de projet (opérations)', 'Direction des opérations'],
];

const SP_DAT = 'https://entreprise.sharepoint.com/sites/ArchitectureSI/Dossiers%20DAT';

function equipe(map) {
  const out = [];
  for (const r of R.ROLES_EQUIPE) {
    const v = map[r.code];
    if (Array.isArray(v)) for (const id of v) out.push({ role: r.code, personneId: id, suppleantId: null });
    else out.push({ role: r.code, personneId: v || null, suppleantId: map[`${r.code}_SUPPL`] || null });
  }
  return out;
}

function seed(app, { now = new Date() } = {}) {
  const s = app.store;
  const T = isoDate(now);
  s.insert('parametres', R.parametresParDefaut(), { now });
  PERSONNES.forEach(([id, prenom, nom, roles, fonction, entite], i) => {
    const email = `${prenom}.${nom}`.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^a-z.]/g, '') + '@entreprise.example';
    s.insert('personnes', { id, prenom, nom, email, telephone: `01 40 00 ${String(10 + i).padStart(2, '0')} 00`, roles, fonction, entite, actif: true }, { now });
  });

  const at = (jours, heure = 10) => { const d = new Date(`${addDays(T, jours)}T${String(heure).padStart(2, '0')}:00:00`); return d; };
  const ctx = (user, jours, heure) => app.ctx(user, at(jours, heure));
  const J = (n) => addDays(T, n);

  /* ===================== Projet 2 — Refonte du portail RH (validé avec réserve, publié, brouillon v2.1) */
  let c = ctx('cmartin', -130);
  const p2 = P.creerProjet(app, c, { code: 'PRJ-2026-021', intitule: 'Refonte du portail RH', entite: 'Direction des ressources humaines', objectif: 'Remplacer le portail RH vieillissant par une solution SaaS intégrée au SIRH et à l’annuaire.', phase: 'Réalisation', architecteReferentId: 'slefevre' });
  P.majEquipe(app, c, p2.id, { equipe: equipe({ CHEF_PROJET: 'landre', ARCHITECTE_SI: 'slefevre', RESP_SOLUTION: 'cbonnet', REFERENT_SSI: 'kbenali', PAIR: ['amercier'], ARCHI_ENTREPRISE: 'ifournier', DPO: 'elaurent', SAM: 'lpetit', PRA: 'oroux', POSTE_TRAVAIL: null }) });

  /* ===================== Projet 3 — Plateforme données clients */
  c = ctx('cmartin', -125);
  const p3 = P.creerProjet(app, c, { code: 'PRJ-2025-087', intitule: 'Plateforme de données clients (CRM)', entite: 'Direction commerciale', objectif: 'Consolider les données clients dans une plateforme unique alimentant le CRM et les tableaux de bord commerciaux.', phase: 'Conception', architecteReferentId: 'jmoreau' });
  P.majEquipe(app, c, p3.id, { equipe: equipe({ CHEF_PROJET: 'rchevalier', ARCHITECTE_SI: 'jmoreau', RESP_SOLUTION: 'nlambert', REFERENT_SSI: 'kbenali', PAIR: ['hfaure'], ARCHI_ENTREPRISE: 'ifournier', DPO: 'elaurent', SAM: null }) });

  /* ===================== Projet 4 — Modernisation de la messagerie */
  c = ctx('cmartin', -120);
  const p4 = P.creerProjet(app, c, { code: 'PRJ-2026-030', intitule: 'Modernisation de la messagerie', entite: 'DSI — Infrastructures', objectif: 'Migrer la messagerie on-premise vers une offre de messagerie collaborative hébergée.', phase: 'Conception', architecteReferentId: 'tbernard' });
  P.majEquipe(app, c, p4.id, { equipe: equipe({ CHEF_PROJET: 'landre', ARCHITECTE_SI: 'tbernard', RESP_SOLUTION: 'nlambert', REFERENT_SSI: 'kbenali', PAIR: ['hfaure'], ARCHI_ENTREPRISE: null, POSTE_TRAVAIL: 'cblanc' }) });

  // DAT et fiches des projets 2, 3, 4
  const dat2 = P.creerDat(app, ctx('slefevre', -118), p2.id, { type: 'G', titre: 'Architecture générale du portail RH', lienWord: `${SP_DAT}/PRJ-2026-021/DAT-G_Portail_RH.docx`, numeroVersion: 'v1.0' });
  const dat3 = P.creerDat(app, ctx('jmoreau', -115), p3.id, { type: 'G', titre: 'Architecture générale de la plateforme données clients', lienWord: `${SP_DAT}/PRJ-2025-087/DAT-G_Plateforme_clients.docx`, numeroVersion: 'v1.0' });
  const dat4 = P.creerDat(app, ctx('tbernard', -112), p4.id, { type: 'G', titre: 'Architecture cible de la messagerie', lienWord: `${SP_DAT}/PRJ-2026-030/DAT-G_Messagerie.docx`, numeroVersion: 'v1.0' });

  // Fiches projet 2 (toutes renseignées)
  c = ctx('slefevre', -110);
  const f2dpo = F.creerFiche(app, c, p2.id, { type: 'DPO', proprietaireId: 'elaurent', echeance: J(-60), perimetre: 'Données des salariés (dossier RH, paie)', datsCouverts: [dat2.id] });
  const f2sam = F.creerFiche(app, c, p2.id, { type: 'SAM', proprietaireId: 'lpetit', echeance: J(-60), datsCouverts: [dat2.id] });
  const f2sbd = F.creerFiche(app, c, p2.id, { type: 'SBD', proprietaireId: 'kbenali', echeance: J(-60), datsCouverts: [dat2.id] });
  const f2sla = F.creerFiche(app, c, p2.id, { type: 'SLR_SLA', proprietaireId: 'cbonnet', echeance: J(-60), datsCouverts: [dat2.id] });
  F.changerStatut(app, ctx('elaurent', -105), f2dpo.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('elaurent', -95), f2dpo.id, { data: { applicabilite: 'OUI', objetSaisine: 'Traitement des données RH des salariés dans une solution SaaS hébergée dans l’UE', dateTransmission: J(-100), interlocuteurId: 'elaurent', referenceDpo: 'DPO-2026-0147', etat: 'Avis favorable rendu', dateRetour: J(-80), commentaire: 'Clauses contractuelles de sous-traitance validées.' } });
  F.changerStatut(app, ctx('elaurent', -80), f2dpo.id, { statut: 'TERMINEE' });
  F.changerStatut(app, ctx('lpetit', -100), f2sam.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('lpetit', -90), f2sam.id, { data: { produits: [{ solution: 'Suite SaaS RH', editeur: 'HR Cloud SA', modeLicence: 'Abonnement par salarié actif', perimetre: '4 800 salariés', justificatif: 'Contrat cadre 2026-117' }], referentSamId: 'lpetit', avis: 'Favorable', avisCommentaire: 'Licences couvertes par le contrat cadre.', dateAvis: J(-88) } });
  F.changerStatut(app, ctx('lpetit', -88), f2sam.id, { statut: 'TERMINEE' });
  F.changerStatut(app, ctx('kbenali', -100), f2sbd.id, { statut: 'A_FAIRE' });
  const qs = F.donneesInitiales(app, 'SBD').questions.map((q, i) => ({ ...q, reponse: ['Oui, via fédération d’identité et MFA.', 'Oui, revue annuelle.', 'Oui, chiffrement AES-256 et TLS 1.3.', 'Oui, collecte via le connecteur SIEM.', 'Oui, via le reverse-proxy d’entreprise.', 'Oui, PAS signé.'][i], ecart: i === 1 ? 'Revue annuelle seulement (trimestrielle attendue)' : '', action: i === 1 ? 'Mettre en place une revue trimestrielle' : '' }));
  F.modifierFiche(app, ctx('kbenali', -92), f2sbd.id, { data: { perimetreExamine: 'Portail RH, flux SIRH, authentification', questions: qs, avisReferent: 'Favorable avec réserve', avisCommentaire: 'Revue des habilitations à renforcer.', dateAvis: J(-85) } });
  F.changerStatut(app, ctx('kbenali', -85), f2sbd.id, { statut: 'TERMINEE' });
  F.changerStatut(app, ctx('cbonnet', -100), f2sla.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('cbonnet', -90), f2sla.id, { data: { lignes: [{ service: 'Portail RH', exigence: 'Disponibilité en heures ouvrées', plage: 'Lun–Ven 7h–20h', indicateur: 'Disponibilité', unite: '%', cible: 99.5, engagement: 99.5, sens: 'HAUT', accord: true }, { service: 'Portail RH', exigence: 'Délai de rétablissement', plage: 'Heures ouvrées', indicateur: 'RTO', unite: 'h', cible: 4, engagement: 4, sens: 'BAS', accord: true }], accordResponsable: true, responsableAccordId: 'cbonnet', dateAccord: J(-88) } });
  F.changerStatut(app, ctx('cbonnet', -88), f2sla.id, { statut: 'SOUMISE' });
  F.changerStatut(app, ctx('cbonnet', -87), f2sla.id, { statut: 'TERMINEE' });

  // Fiches projet 3 (DPO en attente de référence)
  c = ctx('jmoreau', -108);
  const f3dpo = F.creerFiche(app, c, p3.id, { type: 'DPO', proprietaireId: 'elaurent', echeance: J(10), perimetre: 'Données clients et prospects' });
  const f3sbd = F.creerFiche(app, c, p3.id, { type: 'SBD', proprietaireId: 'kbenali', echeance: J(-50) });
  F.creerFiche(app, c, p3.id, { type: 'SAM', proprietaireId: 'jmoreau', echeance: J(15) });
  F.changerStatut(app, ctx('elaurent', -100), f3dpo.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('elaurent', -60), f3dpo.id, { data: { applicabilite: 'OUI', objetSaisine: 'Constitution d’un référentiel client unique et profilage commercial', dateTransmission: J(-60), interlocuteurId: 'elaurent', referenceDpo: '', etat: 'Saisine transmise — analyse d’impact en cours', dateRetour: '' } });
  F.changerStatut(app, ctx('kbenali', -95), f3sbd.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('kbenali', -60), f3sbd.id, { data: { perimetreExamine: 'Plateforme de données et API d’exposition', questions: F.donneesInitiales(app, 'SBD').questions.map((q) => ({ ...q, reponse: 'Conforme' })), avisReferent: 'Favorable', dateAvis: J(-55) } });
  F.changerStatut(app, ctx('kbenali', -55), f3sbd.id, { statut: 'TERMINEE' });

  // Fiches projet 4
  c = ctx('tbernard', -105);
  const f4dpo = F.creerFiche(app, c, p4.id, { type: 'DPO', proprietaireId: 'tbernard' });
  F.changerStatut(app, c, f4dpo.id, { statut: 'NON_APPLICABLE', motif: 'Pas de nouveau traitement : migration à périmètre fonctionnel constant (traitement existant au registre).' });
  const f4sla = F.creerFiche(app, c, p4.id, { type: 'SLR_SLA', proprietaireId: 'nlambert', echeance: J(20) });
  F.changerStatut(app, ctx('nlambert', -90), f4sla.id, { statut: 'A_FAIRE' });

  // Avancements et Pré-TASC commune (J-70)
  P.declarerAvancement(app, ctx('slefevre', -80), dat2.id, { valeur: 85, commentaire: 'Chapitres sécurité et intégration rédigés.' });
  P.declarerAvancement(app, ctx('jmoreau', -79), dat3.id, { valeur: 80, commentaire: 'Version soumise à la relecture.' });
  P.declarerAvancement(app, ctx('tbernard', -79), dat4.id, { valeur: 82 });
  const d2pre = D.creerDemande(app, ctx('slefevre', -78), dat2.id, { typeComite: 'PRE_TASC', nouvelleVersion: { numero: 'v1.1', lienSource: `${SP_DAT}/PRJ-2026-021/DAT-G_Portail_RH.docx`, identifiantSource: '3.0' }, dateSouhaitee: J(-70), dureeMin: 45, ordreDuJour: 'la revue de l’architecture générale avant TASC' });
  D.envoyer(app, ctx('slefevre', -78), d2pre.id, { confirme: true });
  const d3pre = D.creerDemande(app, ctx('jmoreau', -77), dat3.id, { typeComite: 'PRE_TASC', dateSouhaitee: J(-70), dureeMin: 45 });
  D.envoyer(app, ctx('jmoreau', -77), d3pre.id, { confirme: true });
  const d4pre = D.creerDemande(app, ctx('tbernard', -77), dat4.id, { typeComite: 'PRE_TASC', dateSouhaitee: J(-70), dureeMin: 45 });
  D.envoyer(app, ctx('tbernard', -77), d4pre.id, { confirme: true });
  const sePre1 = D.confirmer(app, ctx('nrousseau', -76), d2pre.id, { date: J(-70), heure: '10:00', dureeMin: 150, lieu: 'Salle Vauban — Teams' }).seance;
  D.confirmer(app, ctx('nrousseau', -76), d3pre.id, { seanceId: sePre1.id });
  D.confirmer(app, ctx('nrousseau', -75), d4pre.id, { seanceId: sePre1.id });

  // Relectures
  const r2a = Rl.ajouterRemarque(app, ctx('kbenali', -72), d2pre.id, { domaine: 'Sécurité (SSI)', section: '§4.2 Habilitations', texte: 'La revue des habilitations doit être trimestrielle pour les profils gestionnaires RH.', bloquant: true });
  const r2b = Rl.ajouterRemarque(app, ctx('amercier', -72), d2pre.id, { domaine: 'Architecture applicative', section: '§3.1', texte: 'Préciser le mode de synchronisation avec le SIRH (événementiel ou batch).', bloquant: false });
  Rl.rendreAvis(app, ctx('ifournier', -71), d2pre.id, { statut: 'SANS_REMARQUE', commentaire: 'Cohérent avec la cartographie cible.' });
  Rl.rendreAvis(app, ctx('elaurent', -71), d2pre.id, { statut: 'SANS_REMARQUE' });
  Rl.rendreAvis(app, ctx('lpetit', -71), d2pre.id, { statut: 'SANS_REMARQUE' });
  const r3a = Rl.ajouterRemarque(app, ctx('hfaure', -72), d3pre.id, { domaine: 'Infrastructure', section: '§5 Dimensionnement', texte: 'Le dimensionnement du cluster ne tient pas compte de la volumétrie des historiques.', bloquant: true });
  Rl.rendreAvis(app, ctx('kbenali', -71), d3pre.id, { statut: 'SANS_REMARQUE' });
  Rl.rendreAvis(app, ctx('ifournier', -71), d3pre.id, { statut: 'SANS_REMARQUE' });
  const r4a = Rl.ajouterRemarque(app, ctx('kbenali', -72), d4pre.id, { domaine: 'Sécurité (SSI)', section: '§6 Flux', texte: 'Le relais SMTP sortant doit être filtré par la passerelle antispam d’entreprise.', bloquant: true });
  Rl.ajouterRemarque(app, ctx('hfaure', -71), d4pre.id, { domaine: 'Exploitation', section: '§7', texte: 'La trajectoire de migration des boîtes partagées n’est pas décrite.', bloquant: false });

  c = ctx('nrousseau', -70, 12);
  S.enregistrerPresences(app, c, sePre1.id, { presents: ['slefevre', 'jmoreau', 'tbernard', 'kbenali', 'amercier', 'hfaure', 'ifournier', 'nrousseau'], excuses: ['elaurent'] });
  for (const d of [d2pre, d3pre, d4pre]) S.traiterPoint(app, c, sePre1.id, d.id, { action: 'EXAMINE' });
  S.cloturer(app, c, sePre1.id);
  S.majCR(app, ctx('nrousseau', -69), sePre1.id, { observations: 'Trois dossiers examinés. Les points bloquants sont à traiter avant inscription en TASC.' });
  S.soumettreCR(app, ctx('nrousseau', -69), sePre1.id);
  S.viserCR(app, ctx('pgarnier', -68), sePre1.id, {});
  S.publierCR(app, ctx('nrousseau', -68), sePre1.id);

  // Traitement des remarques
  const v2_12 = P.creerVersion(app, ctx('slefevre', -60), dat2.id, { numero: 'v1.2', lienSource: `${SP_DAT}/PRJ-2026-021/DAT-G_Portail_RH.docx`, identifiantSource: '4.0', commentaire: 'Intégration des remarques de Pré-TASC' });
  Rl.repondre(app, ctx('slefevre', -60), r2a.id, { type: 'CORRIGEE', texte: 'Revue trimestrielle ajoutée au §4.2 pour les profils gestionnaires.', versionCorrigeeId: v2_12.id });
  Rl.repondre(app, ctx('slefevre', -60), r2b.id, { type: 'CORRIGEE', texte: 'Synchronisation événementielle décrite au §3.1.', versionCorrigeeId: v2_12.id });
  Rl.accepter(app, ctx('kbenali', -58), r2a.id, { commentaire: 'OK' });
  Rl.accepter(app, ctx('amercier', -58), r2b.id, {});
  const v3_11 = P.creerVersion(app, ctx('jmoreau', -60), dat3.id, { numero: 'v1.1', identifiantSource: '2.0' });
  Rl.repondre(app, ctx('jmoreau', -60), r3a.id, { type: 'CORRIGEE', texte: 'Dimensionnement recalculé avec 5 ans d’historique.', versionCorrigeeId: v3_11.id });
  Rl.accepter(app, ctx('hfaure', -57), r3a.id, {});
  const v4_11 = P.creerVersion(app, ctx('tbernard', -60), dat4.id, { numero: 'v1.1', identifiantSource: '2.0' });
  Rl.repondre(app, ctx('tbernard', -59), r4a.id, { type: 'NON_REPRISE', texte: 'Le filtrage est assuré nativement par l’offre hébergée ; la passerelle d’entreprise est redondante.' });
  Rl.ecarter(app, ctx('pgarnier', -50), r4a.id, { motif: 'Arbitrage : point à instruire en TASC, le filtrage natif de l’offre doit être démontré en séance.' });
  for (const [dat, u, v] of [[dat2, 'slefevre', 92], [dat3, 'jmoreau', 90], [dat4, 'tbernard', 85]]) P.declarerAvancement(app, ctx(u, -52), dat.id, { valeur: v });

  // TASC (J-40) : trois dossiers, trois issues
  const seTasc1 = S.creerSeance(app, ctx('nrousseau', -50), { type: 'TASC', date: J(-40), heure: '14:00', dureeMin: 120, lieu: 'Salle du Conseil — Teams', delegataireId: 'ifournier' });
  const d2t = D.creerDemande(app, ctx('slefevre', -49), dat2.id, { typeComite: 'TASC', versionId: v2_12.id, dateSouhaitee: J(-40), dureeMin: 30, ordreDuJour: 'la validation du dossier après intégration des remarques de Pré-TASC' });
  D.envoyer(app, ctx('slefevre', -49), d2t.id, { confirme: true });
  const d3t = D.creerDemande(app, ctx('jmoreau', -48), dat3.id, { typeComite: 'TASC', versionId: v3_11.id, dateSouhaitee: J(-40), dureeMin: 30 });
  D.envoyer(app, ctx('jmoreau', -48), d3t.id, { confirme: true });
  const d4t = D.creerDemande(app, ctx('tbernard', -48), dat4.id, { typeComite: 'TASC', versionId: v4_11.id, dateSouhaitee: J(-41), dureeMin: 30 });
  D.envoyer(app, ctx('tbernard', -48), d4t.id, { confirme: true });
  for (const d of [d2t, d3t, d4t]) D.confirmer(app, ctx('nrousseau', -46), d.id, { seanceId: seTasc1.id });
  S.enregistrerPresences(app, ctx('nrousseau', -40, 14), seTasc1.id, { presents: ['pgarnier', 'ifournier', 'slefevre', 'jmoreau', 'tbernard', 'kbenali', 'landre', 'rchevalier', 'nrousseau'], excuses: ['cmartin'] });
  Dc.enregistrerDecision(app, ctx('pgarnier', -40, 15), d2t.id, {
    issue: 'VALIDE_RESERVE', motifs: 'Architecture conforme ; deux points de vigilance sécurité et continuité.', suite: 'Lever les réserves avant mise en production.',
    reserves: [
      { libelle: 'Mettre en œuvre la revue trimestrielle des habilitations des gestionnaires RH', responsableId: 'cbonnet', echeance: J(-5), autoriteId: 'kbenali' },
      { libelle: 'Documenter et tester le PRA de la base RH', responsableId: 'slefevre', echeance: J(30), autoriteId: 'pgarnier' },
    ],
  });
  Dc.enregistrerDecision(app, ctx('pgarnier', -40, 15), d3t.id, { issue: 'VALIDE', motifs: '', suite: 'Publier le DAT de référence.' });
  Dc.enregistrerDecision(app, ctx('pgarnier', -40, 16), d4t.id, { issue: 'NON_VALIDE', motifs: 'Trajectoire de migration des boîtes partagées non démontrée ; filtrage des flux sortants non justifié.', suite: 'Présenter une version corrigée avec la trajectoire de migration et la démonstration du filtrage.' });
  S.cloturer(app, ctx('nrousseau', -40, 17), seTasc1.id);
  S.creerAction(app, ctx('nrousseau', -39), { projetId: p3.id, datId: dat3.id, seanceId: seTasc1.id, libelle: 'Présenter le plan de purge des historiques au comité d’exploitation', responsableId: 'nlambert', echeance: J(10) });
  S.majCR(app, ctx('nrousseau', -39), seTasc1.id, { observations: 'Séance tenue en présence du président et de sa déléguée.' });
  S.soumettreCR(app, ctx('nrousseau', -39), seTasc1.id);
  S.viserCR(app, ctx('pgarnier', -38), seTasc1.id, {});
  S.publierCR(app, ctx('nrousseau', -38), seTasc1.id);

  // Publication du DAT-G RH (édition 1) ; DAT-G CRM laissé « À publier »
  const pub2 = s.find('publications', (p) => p.datId === dat2.id);
  Pub.publier(app, ctx('nrousseau', -37), pub2.id);
  // Réserve : preuve soumise pour la réserve PRA ; réserve habilitations échue
  const resPra = s.find('reserves', (r) => r.datId === dat2.id && r.responsableId === 'slefevre');
  Dc.soumettrePreuve(app, ctx('slefevre', -4), resPra.id, { texte: 'PRA documenté et test de bascule réalisé le ' + J(-6), lien: `${SP_DAT}/PRJ-2026-021/PRA_base_RH.pdf` });
  // Nouveau brouillon v2.1 du DAT-G RH : la version publiée v1.2 reste la référence
  P.creerVersion(app, ctx('slefevre', -3), dat2.id, { numero: 'v2.1', lienSource: `${SP_DAT}/PRJ-2026-021/DAT-G_Portail_RH.docx`, commentaire: 'Ajout du module de gestion des talents (brouillon)' });
  P.declarerAvancement(app, ctx('slefevre', -3), dat2.id, { valeur: 20, commentaire: 'Nouvelle version en cours de rédaction (module talents).' });

  // Projet 4 : nouvelle version après non-validation
  P.creerVersion(app, ctx('tbernard', -30), dat4.id, { numero: 'v2.0', identifiantSource: '3.0', commentaire: 'Version corrigée suite à la non-validation' });
  P.declarerAvancement(app, ctx('tbernard', -10), dat4.id, { valeur: 60, commentaire: 'Trajectoire de migration en cours de rédaction.' });

  // Projet 3 : DAT-C en Pré-TASC planifiée (J+6)
  const dat3c = P.creerDat(app, ctx('jmoreau', -35), p3.id, { type: 'C', titre: "Composant d'intégration des données clients", lienWord: `${SP_DAT}/PRJ-2025-087/DAT-C_Integration.docx`, numeroVersion: 'v0.9' });
  P.declarerAvancement(app, ctx('jmoreau', -12), dat3c.id, { valeur: 82 });
  const d3c = D.creerDemande(app, ctx('jmoreau', -11), dat3c.id, { typeComite: 'PRE_TASC', nouvelleVersion: { numero: 'v1.0', identifiantSource: '1.0' }, dateSouhaitee: J(6), dureeMin: 60, ordreDuJour: 'la revue du composant d’intégration (flux et reprise des données)' });
  D.envoyer(app, ctx('jmoreau', -11), d3c.id, { confirme: true });
  D.confirmer(app, ctx('nrousseau', -9), d3c.id, { date: J(6), heure: '10:00', dureeMin: 90, lieu: 'Salle Vauban — Teams' });
  Rl.ajouterRemarque(app, ctx('hfaure', -2), d3c.id, { domaine: 'Données', section: '§2.3', texte: 'Préciser la stratégie de reprise en cas d’échec d’un lot d’intégration.', bloquant: false });

  /* ===================== Projet 1 — Migration Citrix interne (exemple du cahier des charges) */
  c = ctx('cmartin', -62);
  const p1 = P.creerProjet(app, c, { code: 'PRJ-2026-014', intitule: 'Migration Citrix interne', entite: 'DSI — Infrastructures', objectif: 'Migrer la ferme Citrix interne vers la version supportée et rationaliser les publications applicatives.', phase: 'Conception', architecteReferentId: 'tbernard' });
  P.majEquipe(app, c, p1.id, { equipe: equipe({ CHEF_PROJET: 'rchevalier', CHEF_PROJET_SUPPL: 'landre', ARCHITECTE_SI: 'tbernard', RESP_SOLUTION: 'nlambert', REFERENT_SSI: 'kbenali', PAIR: ['amercier', 'hfaure'], ARCHI_ENTREPRISE: 'ifournier', DPO: 'elaurent', SAM: 'lpetit', PRA: 'oroux', POSTE_TRAVAIL: 'cblanc' }) });
  const dat1 = P.creerDat(app, ctx('tbernard', -58), p1.id, { type: 'G', titre: 'Architecture cible de la ferme Citrix', lienWord: `${SP_DAT}/PRJ-2026-014/DAT-G_Citrix.docx`, numeroVersion: 'v1.0' });
  const dat1d = P.creerDat(app, ctx('tbernard', -20), p1.id, { type: 'D', titre: 'Conception détaillée des pools de publication', lienWord: `${SP_DAT}/PRJ-2026-014/DAT-D_Pools.docx`, numeroVersion: 'v0.3' });
  P.declarerAvancement(app, ctx('tbernard', -8), dat1d.id, { valeur: 45 });
  c = ctx('tbernard', -55);
  const f1sam = F.creerFiche(app, c, p1.id, { type: 'SAM', proprietaireId: 'lpetit', echeance: J(-20), datsCouverts: [dat1.id, dat1d.id] });
  const f1sbd = F.creerFiche(app, c, p1.id, { type: 'SBD', proprietaireId: 'kbenali', echeance: J(12), datsCouverts: [dat1.id] });
  const f1dpo = F.creerFiche(app, c, p1.id, { type: 'DPO', proprietaireId: 'elaurent', echeance: J(-30) });
  const f1sla = F.creerFiche(app, c, p1.id, { type: 'SLR_SLA', proprietaireId: 'nlambert', echeance: J(5), datsCouverts: [dat1.id] });
  F.changerStatut(app, ctx('lpetit', -50), f1sam.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('lpetit', -45), f1sam.id, { data: { produits: [{ solution: 'Citrix Virtual Apps and Desktops', editeur: 'Cloud Software Group', modeLicence: 'Utilisateur concurrent', perimetre: '1 200 utilisateurs simultanés', justificatif: 'Contrat de support 2025-044' }, { solution: 'Microsoft RDS CAL', editeur: 'Microsoft', modeLicence: 'Par utilisateur', perimetre: '1 500 utilisateurs', justificatif: 'Accord entreprise' }], referentSamId: 'lpetit', avis: 'Favorable', avisCommentaire: 'Volumétrie couverte.', dateAvis: J(-40) } });
  F.changerStatut(app, ctx('lpetit', -40), f1sam.id, { statut: 'TERMINEE' });
  F.changerStatut(app, ctx('kbenali', -50), f1sbd.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('kbenali', -20), f1sbd.id, { data: { perimetreExamine: 'Ferme Citrix, passerelle d’accès et flux d’administration', questions: F.donneesInitiales(app, 'SBD').questions.map((q, i) => ({ ...q, reponse: i < 4 ? 'Oui' : '', ecart: i === 2 ? 'Chiffrement des profils utilisateurs non prévu' : '', action: i === 2 ? 'Activer le chiffrement des profils' : '' })) } });
  F.changerStatut(app, ctx('elaurent', -48), f1dpo.id, { statut: 'NON_APPLICABLE', motif: 'Aucun nouveau traitement de données personnelles : infrastructure de mise à disposition d’applications existantes.' });
  F.changerStatut(app, ctx('nlambert', -30), f1sla.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('nlambert', -12), f1sla.id, { data: { lignes: [
    { service: 'Accès aux applications publiées', exigence: 'Disponibilité demandée par les métiers', plage: '24/7', indicateur: 'Disponibilité', unite: '%', cible: 99.9, engagement: 99.5, sens: 'HAUT', accord: false, commentaire: 'Écart lié à l’absence de site secondaire actif.' },
    { service: 'Ouverture de session', exigence: 'Temps d’ouverture de session', plage: 'Heures ouvrées', indicateur: 'Délai', unite: 's', cible: 30, engagement: 25, sens: 'BAS', accord: true },
  ], accordResponsable: false } });
  F.changerStatut(app, ctx('nlambert', -12), f1sla.id, { statut: 'SOUMISE' });

  P.declarerAvancement(app, ctx('tbernard', -40), dat1.id, { valeur: 85, commentaire: 'Prêt pour relecture.' });
  const d1pre = D.creerDemande(app, ctx('tbernard', -38), dat1.id, { typeComite: 'PRE_TASC', nouvelleVersion: { numero: 'v1.1', lienSource: `${SP_DAT}/PRJ-2026-014/DAT-G_Citrix.docx`, identifiantSource: '5.0' }, dateSouhaitee: J(-27), dureeMin: 60, ordreDuJour: 'la revue contradictoire de l’architecture cible' });
  D.envoyer(app, ctx('tbernard', -38), d1pre.id, { confirme: true });
  const conf1 = D.confirmer(app, ctx('nrousseau', -36), d1pre.id, { date: J(-27), heure: '10:00', dureeMin: 90, lieu: 'Salle Vauban — Teams' });
  // Report demandé par le secrétariat (indisponibilité SSI)
  D.reporter(app, ctx('nrousseau', -30), d1pre.id, { date: J(-25), heure: '14:00', motif: 'Indisponibilité du référent SSI le jour initialement prévu.' });
  const sePre2 = s.get('demandes', d1pre.id).seanceId;
  S.annulerSeance(app, ctx('nrousseau', -30), conf1.seance.id, { motif: 'Séance sans dossier après report.' });
  const r1a = Rl.ajouterRemarque(app, ctx('kbenali', -28), d1pre.id, { domaine: 'Sécurité (SSI)', section: '§5.3 Administration', texte: "Les flux d'administration ne sont pas cloisonnés : prévoir un bastion d'administration.", bloquant: true });
  const r1b = Rl.ajouterRemarque(app, ctx('amercier', -27), d1pre.id, { domaine: 'Architecture applicative', section: '§3.2', texte: 'Justifier le maintien de deux catalogues de publication distincts.', bloquant: false });
  const r1c = Rl.ajouterRemarque(app, ctx('amercier', -27), d1pre.id, { domaine: 'Infrastructure', section: 'p. 18', texte: 'Le schéma de répartition de charge ne mentionne pas la persistance de session.', bloquant: false });
  const r1d = Rl.ajouterRemarque(app, ctx('ifournier', -26), d1pre.id, { domaine: 'Urbanisation', section: '§2', texte: 'Rattacher la cible au schéma directeur poste de travail 2027.', bloquant: false });
  Rl.rendreAvis(app, ctx('hfaure', -26), d1pre.id, { statut: 'SANS_REMARQUE', commentaire: 'Dossier clair.' });
  c = ctx('nrousseau', -25, 16);
  S.enregistrerPresences(app, c, sePre2, { presents: ['tbernard', 'kbenali', 'amercier', 'hfaure', 'ifournier', 'rchevalier', 'nrousseau'], excuses: ['lpetit'] });
  S.traiterPoint(app, c, sePre2, d1pre.id, { action: 'EXAMINE' });
  S.cloturer(app, c, sePre2);
  const v1_12 = P.creerVersion(app, ctx('tbernard', -18), dat1.id, { numero: 'v1.2', lienSource: `${SP_DAT}/PRJ-2026-014/DAT-G_Citrix.docx`, identifiantSource: '6.0', commentaire: 'Intégration des remarques de Pré-TASC' });
  Rl.repondre(app, ctx('tbernard', -18), r1a.id, { type: 'CORRIGEE', texte: 'Bastion d’administration ajouté (§5.3) ; flux d’administration isolés dans un VLAN dédié.', versionCorrigeeId: v1_12.id });
  Rl.repondre(app, ctx('tbernard', -18), r1b.id, { type: 'NON_REPRISE', texte: 'Deux catalogues imposés par la séparation des populations internes / prestataires ; justification ajoutée en annexe.' });
  Rl.repondre(app, ctx('tbernard', -18), r1c.id, { type: 'CORRIGEE', texte: 'Persistance de session décrite sur le schéma p. 18.', versionCorrigeeId: v1_12.id });
  Rl.repondre(app, ctx('tbernard', -17), r1d.id, { type: 'CORRIGEE', texte: 'Rattachement au schéma directeur ajouté au §2.', versionCorrigeeId: v1_12.id });
  Rl.accepter(app, ctx('kbenali', -15), r1a.id, { commentaire: 'Correction vérifiée dans la v1.2.' });
  Rl.accepter(app, ctx('amercier', -14), r1b.id, {});
  Rl.rouvrir(app, ctx('amercier', -14), r1c.id, { commentaire: 'Le mode de persistance (cookie ou IP) reste à préciser.' });
  Rl.repondre(app, ctx('tbernard', -10), r1c.id, { type: 'CORRIGEE', texte: 'Persistance par cookie précisée p. 18.', versionCorrigeeId: v1_12.id });
  Rl.accepter(app, ctx('amercier', -9), r1c.id, {});
  Rl.accepter(app, ctx('ifournier', -9), r1d.id, {});
  P.declarerAvancement(app, ctx('tbernard', -6), dat1.id, { valeur: 95, commentaire: 'Remarques intégrées en v1.2.' });
  // Demande de TASC envoyée pour le 10 décembre (exemple du cahier des charges) — à planifier
  S.creerSeance(app, ctx('nrousseau', -20), { type: 'TASC', date: J(20), heure: '14:00', dureeMin: 120, lieu: 'Salle du Conseil — Teams' });
  const d1t = D.creerDemande(app, ctx('tbernard', -5), dat1.id, { typeComite: 'TASC', versionId: v1_12.id, dateSouhaitee: J(20), dureeMin: 30, ordreDuJour: 'la validation du dossier après intégration des remarques de Pré-TASC' });
  D.envoyer(app, ctx('tbernard', -5), d1t.id, { confirme: true });

  /* ===================== Projet 5 — Factures fournisseurs (avancement 79 % : demande bloquée) */
  c = ctx('cmartin', -45);
  const p5 = P.creerProjet(app, c, { code: 'PRJ-2026-042', intitule: 'Dématérialisation des factures fournisseurs', entite: 'Direction financière', objectif: 'Recevoir, contrôler et archiver les factures fournisseurs au format électronique (réforme de la facturation électronique).', phase: 'Cadrage', architecteReferentId: 'slefevre' });
  P.majEquipe(app, c, p5.id, { equipe: equipe({ CHEF_PROJET: 'landre', ARCHITECTE_SI: 'slefevre', RESP_SOLUTION: null, REFERENT_SSI: 'kbenali', PAIR: ['amercier'], DPO: null, SAM: 'lpetit' }) });
  const dat5 = P.creerDat(app, ctx('slefevre', -40), p5.id, { type: 'G', titre: 'Architecture de la chaîne de facturation électronique', lienWord: `${SP_DAT}/PRJ-2026-042/DAT-G_Factures.docx`, numeroVersion: 'v0.8' });
  P.declarerAvancement(app, ctx('slefevre', -2), dat5.id, { valeur: 79, commentaire: 'Reste le chapitre archivage.' });
  const f5 = F.creerFiche(app, ctx('slefevre', -30), p5.id, { type: 'SAM', proprietaireId: 'lpetit', echeance: J(25) });
  F.creerFiche(app, ctx('slefevre', -30), p5.id, { type: 'DPO', echeance: J(25) });
  void f5;
  D.creerDemande(app, ctx('slefevre', -1), dat5.id, { typeComite: 'PRE_TASC', dateSouhaitee: J(15), dureeMin: 60, ordreDuJour: 'la revue de l’architecture de la chaîne de facturation' });

  /* ===================== Projet 6 — Application mobile terrain (date souhaitée dépassée) */
  c = ctx('cmartin', -50);
  const p6 = P.creerProjet(app, c, { code: 'PRJ-2026-050', intitule: 'Application mobile terrain', entite: 'Direction des opérations', objectif: 'Doter les techniciens d’intervention d’une application mobile hors ligne.', phase: 'Conception', architecteReferentId: 'jmoreau' });
  P.majEquipe(app, c, p6.id, { equipe: equipe({ CHEF_PROJET: 'phenry', ARCHITECTE_SI: 'jmoreau', REFERENT_SSI: 'kbenali', PAIR: ['hfaure'], POSTE_TRAVAIL: 'cblanc' }) });
  const dat6 = P.creerDat(app, ctx('jmoreau', -45), p6.id, { type: 'F', titre: 'Architecture fonctionnelle de l’application mobile', lienWord: `${SP_DAT}/PRJ-2026-050/DAT-F_Mobile.docx`, numeroVersion: 'v1.0' });
  P.declarerAvancement(app, ctx('jmoreau', -16), dat6.id, { valeur: 85 });
  const d6 = D.creerDemande(app, ctx('jmoreau', -15), dat6.id, { typeComite: 'PRE_TASC', dateSouhaitee: J(-3), dureeMin: 45 });
  D.envoyer(app, ctx('jmoreau', -15), d6.id, { confirme: true });
  const f6 = F.creerFiche(app, ctx('jmoreau', -40), p6.id, { type: 'DPO', proprietaireId: 'elaurent', echeance: J(-5) });
  F.changerStatut(app, ctx('elaurent', -35), f6.id, { statut: 'A_FAIRE' });
  F.modifierFiche(app, ctx('elaurent', -20), f6.id, { data: { applicabilite: 'OUI', objetSaisine: 'Géolocalisation des techniciens pendant les interventions', dateTransmission: J(-20), interlocuteurId: 'elaurent', referenceDpo: 'DPO-2026-0201', etat: 'Analyse d’impact en cours' } });

  /* ===================== Projet 7 — Supervision réseau (archivé, publié de longue date) */
  c = ctx('cmartin', -400);
  const p7 = P.creerProjet(app, c, { code: 'PRJ-2024-112', intitule: 'Supervision réseau unifiée', entite: 'DSI — Infrastructures', objectif: 'Unifier les outils de supervision réseau.', phase: 'Exploitation', architecteReferentId: 'hfaure' });
  P.majEquipe(app, c, p7.id, { equipe: equipe({ CHEF_PROJET: 'rchevalier', ARCHITECTE_SI: 'hfaure', REFERENT_SSI: 'kbenali', PAIR: ['amercier'] }) });
  const dat7 = P.creerDat(app, ctx('hfaure', -390), p7.id, { type: 'G', titre: 'Architecture de la supervision réseau', lienWord: `${SP_DAT}/PRJ-2024-112/DAT-G_Supervision.docx`, numeroVersion: 'v1.0' });
  P.declarerAvancement(app, ctx('hfaure', -360), dat7.id, { valeur: 90 });
  const d7p = D.creerDemande(app, ctx('hfaure', -355), dat7.id, { typeComite: 'PRE_TASC', dateSouhaitee: J(-340), dureeMin: 45 });
  D.envoyer(app, ctx('hfaure', -355), d7p.id, { confirme: true });
  const se7p = D.confirmer(app, ctx('nrousseau', -352), d7p.id, { date: J(-340), heure: '10:00', dureeMin: 60 }).seance;
  Rl.rendreAvis(app, ctx('kbenali', -342), d7p.id, { statut: 'SANS_REMARQUE' });
  Rl.rendreAvis(app, ctx('amercier', -342), d7p.id, { statut: 'SANS_REMARQUE' });
  S.traiterPoint(app, ctx('nrousseau', -340), se7p.id, d7p.id, { action: 'EXAMINE' });
  S.cloturer(app, ctx('nrousseau', -340), se7p.id);
  const d7t = D.creerDemande(app, ctx('hfaure', -330), dat7.id, { typeComite: 'TASC', dateSouhaitee: J(-320), dureeMin: 30 });
  D.envoyer(app, ctx('hfaure', -330), d7t.id, { confirme: true });
  const se7t = D.confirmer(app, ctx('nrousseau', -328), d7t.id, { date: J(-320), heure: '14:00' }).seance;
  Dc.enregistrerDecision(app, ctx('pgarnier', -320), d7t.id, { issue: 'VALIDE', suite: 'Publication.' });
  S.cloturer(app, ctx('nrousseau', -320), se7t.id);
  Pub.publier(app, ctx('hfaure', -318), s.find('publications', (p) => p.datId === dat7.id).id);
  P.archiver(app, ctx('cmartin', -100), p7.id, { archive: true, motif: 'Projet terminé, en exploitation.' });

  // Notifications de démonstration : marquées lues pour les événements anciens
  for (const n of s.all('notifications')) if (n.date < at(-7).toISOString()) n.lu = true;
  return { projets: s.all('projets').length };
}

module.exports = { seed, PERSONNES };
