'use strict';
/**
 * Déclaration des routes REST. Chaque route délègue à un service métier ;
 * aucune règle de gestion n'est codée ici.
 */
const { err, assert } = require('../core/util');
const { toXml, toXlsx, fromXml, fromXlsx } = require('../data/persistence');
const R = require('../domain/referentiel');
const H = require('../domain/habilitations');
const P = require('../domain/projets');
const D = require('../domain/demandes');
const S = require('../domain/seances');
const Rl = require('../domain/relecture');
const Dc = require('../domain/decisions');
const F = require('../domain/fiches');
const Pub = require('../domain/publications');
const Pil = require('../domain/pilotage');
const Rep = require('../domain/reprise');
const Adm = require('../domain/admin');
const Courriel = require('../services/courriel');
const SP = require('../services/sharepoint');

const fichier = (buffer, filename, inline = false) => ({ __file: { buffer, filename, inline } });

function referentiels(app) {
  return {
    roles: R.ROLES, rolesEquipe: R.ROLES_EQUIPE, typesDat: R.TYPES_DAT, etapesDat: R.ETAPES_DAT, parcours: R.PARCOURS, statutsVersion: R.STATUTS_VERSION,
    comites: R.COMITES, statutsDemande: R.STATUTS_DEMANDE, statutsSeance: R.STATUTS_SEANCE, statutsCr: R.STATUTS_CR, statutsAvis: R.STATUTS_AVIS,
    statutsRemarque: R.STATUTS_REMARQUE, issues: R.ISSUES, statutsReserve: R.STATUTS_RESERVE, statutsAction: R.STATUTS_ACTION, typesFiche: R.TYPES_FICHE,
    statutsFiche: R.STATUTS_FICHE, statutsPublication: R.STATUTS_PUBLICATION, libellesChamps: R.LIBELLES_CHAMPS,
  };
}

function lireDocument(app, ctx, id) {
  const doc = app.store.get('documents', id);
  assert(doc, err.notFound('Document introuvable.'));
  if (doc.projetId) H.exigerVueProjet(ctx, app.store.get('projets', doc.projetId));
  else if (doc.type === 'CR') {
    const se = app.store.get('seances', doc.meta && doc.meta.seanceId);
    const participant = se && [...(se.presents || []), ...(se.excuses || []), se.presidentId, se.delegataireId].includes(ctx.user.id);
    assert(H.has(ctx, ...H.VUE_GLOBALE) || participant, err.notFound('Document hors de votre périmètre.'));
  } else assert(H.has(ctx, 'ADMIN', 'RESP_DEPT'), err.notFound('Document hors de votre périmètre.'));
  return fichier(SP.lire(app, doc), doc.nom, /\.pdf$/i.test(doc.nom));
}

function register(router, app, runtime) {
  const r = router;
  const q = (req) => req.query;

  /* Session et référentiels */
  r.get('/api/session', (req, ctx) => ({
    utilisateur: { id: ctx.user.id, nom: `${ctx.user.prenom} ${ctx.user.nom}`, prenom: ctx.user.prenom, email: ctx.user.email, fonction: ctx.user.fonction, roles: ctx.user.roles, libellesRoles: ctx.user.roles.map((x) => R.ROLES[x]) },
    vueGlobale: H.has(ctx, ...H.VUE_GLOBALE),
    droits: { planifier: H.peutPlanifier(ctx), admin: H.has(ctx, 'ADMIN'), responsable: H.has(ctx, 'RESP_DEPT'), presidence: H.has(ctx, 'PRESIDENCE'), reprise: H.has(ctx, 'ADMIN', 'RESP_DEPT'), ssi: H.has(ctx, 'SSI', 'ADMIN') },
    personnes: Adm.listerPersonnes(app, ctx),
    referentiels: referentiels(app),
    parametres: { organisation: app.params.organisation, typesDat: app.params.typesDat, parcours: app.params.parcours, domainesRelecture: app.params.domainesRelecture, entites: app.params.entites, phases: app.params.phases, dureesParDefaut: app.params.dureesParDefaut, lieuParDefaut: app.params.lieuParDefaut, regleRemarqueBloquante: app.params.regleRemarqueBloquante, reglePublicationReserve: app.params.reglePublicationReserve, simulation: app.params.simulation, boiteTasc: app.params.boiteTasc, sharepoint: app.params.sharepoint },
    systeme: runtime.infos(),
    aujourdhui: ctx.today,
  }));
  r.get('/api/habilitations', () => ({ matrice: H.MATRICE.map((m) => ({ ...m, libelle: R.ROLES[m.role] })) }));

  /* Annuaire */
  r.get('/api/personnes', (req, ctx) => Adm.listerPersonnes(app, ctx, q(req)));
  r.post('/api/personnes', (req, ctx) => Adm.enregistrerPersonne(app, ctx, null, req.body));
  r.put('/api/personnes/:id', (req, ctx) => Adm.enregistrerPersonne(app, ctx, req.params.id, req.body));

  /* Portefeuille et fiche projet */
  r.get('/api/projets', (req, ctx) => P.listerProjets(app, ctx, q(req)));
  r.post('/api/projets', (req, ctx) => P.creerProjet(app, ctx, req.body));
  r.get('/api/projets/:id', (req, ctx) => P.vueProjet(app, ctx, req.params.id));
  r.put('/api/projets/:id', (req, ctx) => P.modifierProjet(app, ctx, req.params.id, req.body));
  r.post('/api/projets/:id/affectation', (req, ctx) => P.affecterArchitecte(app, ctx, req.params.id, req.body));
  r.put('/api/projets/:id/equipe', (req, ctx) => P.majEquipe(app, ctx, req.params.id, req.body));
  r.post('/api/projets/:id/archivage', (req, ctx) => P.archiver(app, ctx, req.params.id, req.body));
  r.post('/api/projets/:id/dats', (req, ctx) => P.creerDat(app, ctx, req.params.id, req.body));
  r.post('/api/projets/:id/fiches', (req, ctx) => F.creerFiche(app, ctx, req.params.id, req.body));

  /* DAT et versions */
  r.get('/api/dats/:id', (req, ctx) => P.vueDat(app, ctx, req.params.id));
  r.put('/api/dats/:id', (req, ctx) => P.modifierDat(app, ctx, req.params.id, req.body));
  r.post('/api/dats/:id/avancement', (req, ctx) => P.declarerAvancement(app, ctx, req.params.id, req.body));
  r.post('/api/dats/:id/reaffectation', (req, ctx) => P.reaffecterDat(app, ctx, req.params.id, req.body));
  r.post('/api/dats/:id/versions', (req, ctx) => P.creerVersion(app, ctx, req.params.id, req.body));
  r.post('/api/dats/:id/demandes', (req, ctx) => D.creerDemande(app, ctx, req.params.id, req.body));
  r.get('/api/dats/:id/registre', (req, ctx) => Rl.registre(app, ctx, req.params.id, q(req)));
  r.get('/api/dats/:id/registre.xlsx', (req, ctx) => { const x = Rep.exportRegistre(app, ctx, req.params.id); return fichier(x.buffer, x.nom); });
  r.post('/api/versions/:id/fichier', (req, ctx) => P.joindreFichier(app, ctx, req.params.id, req.body));
  r.post('/api/versions/:id/ecart-source', (req, ctx) => P.signalerModificationSource(app, ctx, req.params.id, req.body));

  /* Demandes de passage */
  r.get('/api/demandes', (req, ctx) => D.listerDemandes(app, ctx, q(req)));
  r.get('/api/demandes/:id', (req, ctx) => D.vueDemande(app, ctx, D.exigerDemande(app, ctx, req.params.id).d));
  r.put('/api/demandes/:id', (req, ctx) => D.modifierDemande(app, ctx, req.params.id, req.body));
  r.get('/api/demandes/:id/courriel', (req, ctx) => D.previsualiser(app, ctx, req.params.id));
  r.post('/api/demandes/:id/envoi', (req, ctx) => D.envoyer(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/verification-creneau', (req, ctx) => D.verifierCreneau(app, ctx, { ...req.body, demandeId: req.params.id }));
  r.post('/api/demandes/:id/confirmation', (req, ctx) => D.confirmer(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/autre-date', (req, ctx) => D.proposerDate(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/acceptation-date', (req, ctx) => D.accepterProposition(app, ctx, req.params.id));
  r.post('/api/demandes/:id/report', (req, ctx) => D.reporter(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/annulation', (req, ctx) => D.annuler(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/substitution', (req, ctx) => D.substituer(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/maintien-version', (req, ctx) => D.maintenirVersion(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/reinscription', (req, ctx) => D.reinscrire(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/relecteurs', (req, ctx) => D.ajouterRelecteurs(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/remarques', (req, ctx) => Rl.ajouterRemarque(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/avis', (req, ctx) => Rl.rendreAvis(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/decision', (req, ctx) => Dc.enregistrerDecision(app, ctx, req.params.id, req.body));
  r.post('/api/demandes/:id/ajournement', (req, ctx) => Dc.ajourner(app, ctx, req.params.id, req.body));

  /* Remarques de relecture */
  r.put('/api/remarques/:id', (req, ctx) => Rl.modifierRemarque(app, ctx, req.params.id, req.body));
  r.post('/api/remarques/:id/reponse', (req, ctx) => Rl.repondre(app, ctx, req.params.id, req.body));
  r.post('/api/remarques/:id/acceptation', (req, ctx) => Rl.accepter(app, ctx, req.params.id, req.body));
  r.post('/api/remarques/:id/reouverture', (req, ctx) => Rl.rouvrir(app, ctx, req.params.id, req.body));
  r.post('/api/remarques/:id/arbitrage', (req, ctx) => Rl.ecarter(app, ctx, req.params.id, req.body));

  /* Séances */
  r.get('/api/seances', (req, ctx) => S.listerSeances(app, ctx, q(req)));
  r.post('/api/seances', (req, ctx) => S.resumeSeance(app, S.creerSeance(app, ctx, req.body)));
  r.post('/api/verification-creneau', (req, ctx) => D.verifierCreneau(app, ctx, req.body));
  r.get('/api/seances/:id', (req, ctx) => S.vueSeance(app, ctx, req.params.id));
  r.put('/api/seances/:id', (req, ctx) => S.modifierSeance(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/ordre', (req, ctx) => S.ordonner(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/report', (req, ctx) => S.reporterSeance(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/annulation', (req, ctx) => S.annulerSeance(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/presences', (req, ctx) => S.enregistrerPresences(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/points/:demandeId', (req, ctx) => S.traiterPoint(app, ctx, req.params.id, req.params.demandeId, req.body));
  r.post('/api/seances/:id/cloture', (req, ctx) => S.cloturer(app, ctx, req.params.id, req.body));
  r.put('/api/seances/:id/cr', (req, ctx) => S.majCR(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/cr/soumission', (req, ctx) => S.soumettreCR(app, ctx, req.params.id));
  r.post('/api/seances/:id/cr/visa', (req, ctx) => S.viserCR(app, ctx, req.params.id, req.body));
  r.post('/api/seances/:id/cr/publication', (req, ctx) => S.publierCR(app, ctx, req.params.id));
  r.get('/api/seances/:id/ics', (req, ctx) => { const se = S.exigerSeance(app, req.params.id); S.vueSeance(app, ctx, se.id); return fichier(Buffer.from(S.ics(app, se, { titre: `${R.COMITES[se.type]} — ${app.params.organisation}` })), `${se.type}_${se.date}.ics`); });

  /* Réserves et actions */
  r.get('/api/reserves', (req, ctx) => Dc.listerReserves(app, ctx, q(req)));
  r.post('/api/reserves/:id/preuve', (req, ctx) => Dc.soumettrePreuve(app, ctx, req.params.id, req.body));
  r.post('/api/reserves/:id/levee', (req, ctx) => Dc.statuerLevee(app, ctx, req.params.id, req.body));
  r.get('/api/actions', (req, ctx) => S.listerActions(app, ctx, q(req)));
  r.post('/api/actions', (req, ctx) => S.creerAction(app, ctx, req.body));
  r.put('/api/actions/:id', (req, ctx) => S.majAction(app, ctx, req.params.id, req.body));

  /* Fiches métier */
  r.get('/api/fiches/:id', (req, ctx) => F.vueFiche(app, ctx, req.params.id));
  r.put('/api/fiches/:id', (req, ctx) => F.modifierFiche(app, ctx, req.params.id, req.body));
  r.post('/api/fiches/:id/statut', (req, ctx) => F.changerStatut(app, ctx, req.params.id, req.body));
  r.post('/api/fiches/:id/complement', (req, ctx) => F.demanderComplement(app, ctx, req.params.id, req.body));
  r.put('/api/questionnaire-sbd', (req, ctx) => F.majQuestionnaireSbd(app, ctx, req.body));

  /* Publications et documents */
  r.get('/api/publications', (req, ctx) => Pub.listerPublications(app, ctx, q(req)));
  r.post('/api/publications/:id/publication', (req, ctx) => Pub.publier(app, ctx, req.params.id));
  r.post('/api/publications/:id/rectificatif', (req, ctx) => Pub.rectificatif(app, ctx, req.params.id, req.body));
  r.get('/api/documents/:id', (req, ctx) => lireDocument(app, ctx, req.params.id));

  /* Pilotage, recherche, espaces */
  r.get('/api/tableau-de-bord', (req, ctx) => Pil.tableauDeBord(app, ctx, q(req)));
  r.get('/api/tableau-de-bord/liste', (req, ctx) => Pil.listeIndicateur(app, ctx, q(req)));
  r.get('/api/recherche', (req, ctx) => Pil.rechercher(app, ctx, q(req)));
  r.get('/api/espace', (req, ctx) => Pil.espace(app, ctx));

  /* Courriels, notifications, journal */
  r.get('/api/courriels', (req, ctx) => Adm.courriels(app, ctx, q(req)));
  r.get('/api/courriels/:id', (req, ctx) => Adm.courriel(app, ctx, req.params.id));
  r.get('/api/courriels/:id/eml', (req, ctx) => { const c = Adm.courriel(app, ctx, req.params.id); return fichier(Buffer.from(Courriel.eml(c), 'utf8'), `${c.id}.eml`); });
  r.get('/api/notifications', (req, ctx) => Adm.notifications(app, ctx));
  r.post('/api/notifications/lues', (req, ctx) => Adm.marquerLues(app, ctx, req.body));
  r.get('/api/journal', (req, ctx) => Adm.journal(app, ctx, q(req)));

  /* Paramètres, exports, reprise, sauvegarde */
  r.get('/api/parametres', () => Adm.lireParametres(app));
  r.put('/api/parametres', (req, ctx) => Adm.majParametres(app, ctx, req.body));
  r.get('/api/exports/portefeuille.xlsx', (req, ctx) => fichier(Rep.exportPortefeuille(app, ctx), `Portefeuille_ArchiTASC_${ctx.today}.xlsx`));
  r.get('/api/reprise/modele.xlsx', () => fichier(Rep.modeleReprise(), 'Modele_reprise_ArchiTASC.xlsx'));
  r.post('/api/reprise/analyse', (req, ctx) => Rep.analyser(app, ctx, req.body));
  r.post('/api/reprise/validation', (req, ctx) => Rep.valider(app, ctx, req.body));
  r.get('/api/admin/sauvegarde.xml', (req, ctx) => { assert(H.has(ctx, 'ADMIN'), err.forbidden()); return fichier(Buffer.from(toXml(app.store.snapshot()), 'utf8'), `architasc-sauvegarde-${ctx.today}.xml`); });
  r.get('/api/admin/sauvegarde.xlsx', (req, ctx) => { assert(H.has(ctx, 'ADMIN'), err.forbidden()); return fichier(toXlsx(app.store.snapshot()), `architasc-sauvegarde-${ctx.today}.xlsx`); });
  r.post('/api/admin/restauration', (req, ctx) => {
    assert(H.has(ctx, 'ADMIN'), err.forbidden());
    const buf = Buffer.from(req.body.contenuBase64 || '', 'base64');
    let snap;
    try { snap = /\.xlsx$/i.test(req.body.nom || '') ? fromXlsx(buf) : fromXml(buf.toString('utf8')); } catch (e) { throw err.badRequest(`Sauvegarde illisible : ${e.message}`); }
    assert(snap.collections && (snap.collections.parametres || []).length && (snap.collections.personnes || []).length, err.badRequest('Sauvegarde incomplète (paramètres ou annuaire absents).'));
    app.store.load(snap);
    app.store.changed();
    return { ok: true, projets: app.store.all('projets').length };
  });
  r.post('/api/admin/reinitialisation', (req, ctx) => {
    assert(H.has(ctx, 'ADMIN'), err.forbidden('Réservé à l’administrateur.'));
    runtime.reinitialiser();
    return { ok: true };
  });
}

module.exports = { register };
