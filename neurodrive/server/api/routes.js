'use strict';
/**
 * API JSON de NeuroDrive (servie uniquement sur 127.0.0.1, protégée par un jeton par lancement).
 */
const { err, assert } = require('../core/util');
const objectifs = require('../domain/objectifs');
const catalogue = require('../domain/catalogue');
const labs = require('../domain/labs');
const planning = require('../domain/planning');
const focus = require('../domain/focus');
const disponibilite = require('../domain/disponibilite');
const activation = require('../domain/activation');
const progression = require('../domain/progression');
const points = require('../domain/points');
const coach = require('../domain/coach');
const rappels = require('../domain/rappels');
const cartographie = require('../domain/cartographie');
const revisions = require('../domain/revisions');
const journal = require('../domain/journal');
const analyse = require('../domain/analyse');
const automatisation = require('../domain/automatisation');
const parametres = require('../domain/parametres');
const donnees = require('../domain/donnees');
const { CAUSES, TYPES_CHAPITRE, TYPES_PLANNING, DOMAINES, DIMENSIONS } = require('../domain/referentiel');

/** Écran d'accueil (SF03, SF05, SF17) : un objectif, la prochaine activité, deux actions. */
function accueil(app) {
  const p = app.params();
  const aujourd = app.aujourdhui();
  const jour = planning.jourPlanifie(app, aujourd);
  return {
    prenom: p.profil.prenom || '',
    premierLancement: !!p.premierLancement,
    evaluationAuDemarrage: p.accueil.evaluationAuDemarrage !== false,
    objectif: objectifs.principal(app),
    sens: objectifs.rappelSens(app),
    prochaine: catalogue.prochaineActivite(app),
    message: coach.message(app, 'accueil'),
    session: focus.etat(app),
    reprise: rappels.etatReprise(app),
    jour: jour ? { ...jour, realise: planning.realise(app, aujourd) } : null,
    aReviser: revisions.aReviser(app).length,
    rappels: journal.rappelsAVenir(app).slice(0, 3),
    points: (() => { const s = points.synthese(app); return { actifs: s.actifs, total: s.total, semaine: s.semaine }; })(),
    messages: rappels.enAttente(app),
    pause: planning.enPause(app, aujourd),
  };
}

function enregistrer(r, ctx) {
  const { app, version, plateforme } = ctx;

  /* ------------------------------------------------------------- État général */
  r.get('/api/ping', () => ({ ok: true, application: 'NeuroDrive', version }));
  r.get('/api/etat', () => ({
    version,
    aujourdhui: app.aujourdhui(),
    maintenant: app.maintenant().toISOString(),
    stockage: ctx.stockage(),
    plateforme: plateforme.etat(),
    alertes: app.alertes,
    session: focus.etat(app),
    messages: rappels.enAttente(app),
    autorisation: rappels.autorisation(app),
    referentiels: { causes: Object.entries(CAUSES).map(([id, c]) => ({ id, ...c })), typesChapitre: TYPES_CHAPITRE, typesPlanning: TYPES_PLANNING, domaines: DOMAINES, dimensions: DIMENSIONS.map(({ id, libelle }) => ({ id, libelle })) },
  }));
  r.post('/api/alertes/lues', () => { app.alertes.length = 0; return { ok: true }; });
  r.get('/api/accueil', () => accueil(app));
  r.post('/api/bienvenue', async ({ body }) => {
    if (body.prenom !== undefined) await parametres.modifier(app, 'profil', { prenom: body.prenom });
    if (body.donnees === 'demo' || body.donnees === 'vierge') ctx.reinitialiser(body.donnees);
    app.params().premierLancement = false;
    app.store.changed();
    return accueil(app);
  });

  /* --------------------------------------------- SF03 disponibilité mentale */
  r.post('/api/checkin', ({ body }) => disponibilite.evaluer(app, body));
  r.post('/api/checkin/passer', () => disponibilite.passer(app));

  /* ------------------------------------------------- SF06 sessions de focus */
  r.get('/api/sessions/modes', () => focus.modes(app));
  r.get('/api/sessions/active', () => ({ session: focus.etat(app) }));
  r.get('/api/sessions', ({ query }) => focus.historique(app, { limite: Number(query.get('limite')) || 50 }));
  r.post('/api/sessions', async ({ body }) => {
    const session = await focus.demarrer(app, body);
    return { session, coach: coach.message(app, 'demarrage') };
  });
  r.post('/api/sessions/active/pause', () => focus.pause(app));
  r.post('/api/sessions/active/reprendre', () => focus.reprendre(app));
  r.post('/api/sessions/active/cycle', ({ body }) => focus.cycleSuivant(app, body));
  r.post('/api/sessions/active/point-arret', ({ body }) => focus.enregistrerPointArret(app, body));
  r.post('/api/sessions/active/terminer', async ({ body }) => {
    const res = await focus.terminer(app, body);
    const ia = await coach.messageIA(app, 'finSession', { minutes: Math.max(1, Math.round(res.session.minutesEffectives)), chapitreTermine: !!body.chapitreTermine, labTermine: !!(body.chapitreTermine && res.session.labId) });
    return { ...res, message: ia };
  });

  /* ------------------------------------------- SF04 / SF12 activation, obstacles */
  r.get('/api/activation/causes', () => activation.causes());
  r.post('/api/activation', () => activation.demarrer(app));
  r.post('/api/activation/:id/etape', ({ params, body }) => activation.etapeFaite(app, params.id, body));
  r.post('/api/activation/:id/arreter', ({ params }) => activation.arreter(app, params.id));
  r.post('/api/activation/:id/reporter', ({ params, body }) => activation.reporter(app, params.id, body));
  r.post('/api/activation/:id/cause', ({ params, body }) => activation.declarerCause(app, params.id, body.cause));
  r.post('/api/obstacles', ({ body }) => activation.obstacleDirect(app, body.cause, body.texte));

  /* -------------------------------------------------------- SF01 objectifs */
  r.get('/api/objectifs', () => objectifs.lister(app));
  r.post('/api/objectifs', ({ body }) => objectifs.creer(app, body));
  r.put('/api/objectifs/:id', ({ params, body }) => objectifs.modifier(app, params.id, body));
  r.delete('/api/objectifs/:id', ({ params }) => { objectifs.supprimer(app, params.id); return { ok: true }; });

  /* ---------------------------------------------- SF02 catalogue de formations */
  r.get('/api/formations', () => catalogue.lister(app));
  r.post('/api/formations', ({ body }) => catalogue.creerFormation(app, body));
  r.get('/api/formations/redondances', () => catalogue.redondances(app));
  r.get('/api/formations/parcours', () => catalogue.parcours(app).map(({ formation: f, chapitre: c }) => ({
    formationId: f.id, formation: f.titre, formateur: f.formateur, role: f.role,
    chapitreId: c.id, titre: c.titre, type: c.type, dureeMin: c.dureeMin, statut: c.statut, services: c.services || [],
  })));
  r.post('/api/formations/parcours/proposer', ({ body }) => catalogue.proposerParcours(app, body.certification));
  r.post('/api/formations/parcours/appliquer', ({ body }) => catalogue.appliquerParcours(app, body));
  r.get('/api/formations/:id', ({ params }) => catalogue.detail(app, params.id));
  r.put('/api/formations/:id', ({ params, body }) => catalogue.modifierFormation(app, params.id, body));
  r.delete('/api/formations/:id', ({ params }) => { catalogue.supprimerFormation(app, params.id); return { ok: true }; });
  r.post('/api/formations/:id/chapitres', ({ params, body }) => catalogue.ajouterChapitre(app, params.id, body));
  r.put('/api/formations/:id/chapitres/:cid', ({ params, body }) => catalogue.modifierChapitre(app, params.id, params.cid, body));
  r.delete('/api/formations/:id/chapitres/:cid', ({ params }) => { catalogue.supprimerChapitre(app, params.id, params.cid); return { ok: true }; });
  r.post('/api/formations/:id/chapitres/:cid/deplacer', ({ params, body }) => catalogue.deplacerChapitre(app, params.id, params.cid, body.sens));
  r.post('/api/formations/:id/chapitres/:cid/statut', ({ params, body }) => catalogue.changerStatut(app, params.id, params.cid, body.statut, body));
  r.post('/api/formations/:id/chapitres/:cid/reprise', ({ params, body }) => catalogue.enregistrerReprise(app, params.id, params.cid, body));
  r.post('/api/formations/:id/ouvrir', async ({ params }) => {
    const f = catalogue.getFormation(app, params.id);
    assert(f.url, err.badRequest('Aucune adresse enregistrée pour cette formation.'));
    return plateforme.ouvrir(f.url);
  });

  /* ------------------------------------------------------------------ Labs */
  r.get('/api/labs', () => labs.lister(app));
  r.post('/api/labs', ({ body }) => labs.creer(app, body));
  r.get('/api/labs/referentiel', () => labs.referentiel());
  r.get('/api/labs/:id', ({ params }) => labs.detail(app, params.id));
  r.put('/api/labs/:id', ({ params, body }) => labs.modifier(app, params.id, body));
  r.delete('/api/labs/:id', ({ params }) => { labs.supprimer(app, params.id); return { ok: true }; });
  r.post('/api/labs/:id/statut', ({ params, body }) => labs.changerStatut(app, params.id, body.statut));
  r.post('/api/labs/:id/reprise', ({ params, body }) => labs.enregistrerReprise(app, params.id, body));
  r.post('/api/labs/:id/ouvrir', async ({ params }) => {
    const l = labs.getLab(app, params.id);
    assert(l.url, err.badRequest('Aucun lien enregistré pour ce lab.'));
    return plateforme.ouvrir(l.url);
  });

  /* ------------------------------------------------------ SF05 planning */
  r.get('/api/planning', ({ query }) => planning.semaine(app, query.get('date') || app.aujourdhui()));
  r.put('/api/planning/modele', ({ body }) => planning.modifierModele(app, body.modele));
  r.put('/api/planning/contraintes', ({ body }) => planning.modifierContraintes(app, body.contraintes));
  r.put('/api/planning/jours/:date', ({ params, body }) => planning.modifierJour(app, params.date, body));
  r.post('/api/planning/alleger', ({ body }) => planning.alleger(app, body));
  r.post('/api/planning/retablir', () => planning.retablir(app));
  r.post('/api/planning/pauses', ({ body }) => planning.ajouterPause(app, body));
  r.delete('/api/planning/pauses/:id', ({ params }) => { planning.supprimerPause(app, params.id); return { ok: true }; });

  /* ---------------------------------------- SF07, SF08, SF11, SF16 progrès */
  r.get('/api/progression', () => progression.synthese(app));
  r.get('/api/points', () => points.synthese(app));
  r.get('/api/benefices', ({ query }) => progression.simulerBenefices(app, {
    minutesParJour: Number(query.get('minutesParJour')) || 30,
    joursParSemaine: Number(query.get('joursParSemaine')) || 5,
    semaines: Number(query.get('semaines')) || 52,
  }));
  r.get('/api/analyse', () => analyse.analyser(app));

  /* -------------------------------------------- SF13 cartographie Cloud */
  r.get('/api/cartographie', () => cartographie.vue(app));
  r.post('/api/cartographie/services', ({ body }) => cartographie.creerService(app, body));
  r.put('/api/cartographie/services/:id/dimensions/:dim', ({ params, body }) => cartographie.majDimension(app, params.id, params.dim, body));
  r.post('/api/cartographie/fiches', ({ body }) => cartographie.importerFiche(app, body));
  r.delete('/api/cartographie/fiches/:id', ({ params, query }) => cartographie.supprimerFiche(app, params.id, { avecCartes: query.get('avecCartes') === '1' }));
  r.post('/api/cartographie/expliquer', ({ body }) => coach.expliquer(app, body));

  /* -------------------------------------------- SF14 répétition espacée */
  r.get('/api/revisions', ({ query }) => ({ synthese: revisions.synthese(app), cartes: revisions.liste(app, { serviceId: query.get('serviceId') || undefined, q: query.get('q') || undefined, statut: query.get('statut') || undefined }) }));
  r.get('/api/revisions/quiz', ({ query }) => revisions.quiz(app, { serviceId: query.get('serviceId') || undefined, domaine: query.get('domaine') || undefined, n: Number(query.get('n')) || 8 }));
  r.post('/api/revisions/cartes', ({ body }) => revisions.creerCarte(app, body));
  r.put('/api/revisions/cartes/:id', ({ params, body }) => revisions.modifierCarte(app, params.id, body));
  r.delete('/api/revisions/cartes/:id', ({ params }) => { revisions.supprimerCarte(app, params.id); return { ok: true }; });
  r.post('/api/revisions/cartes/:id/reponse', ({ params, body }) => revisions.repondre(app, params.id, body));
  r.post('/api/revisions/cartes/:id/verification', ({ params, body }) => revisions.verifier(app, params.id, body));

  /* ------------------------------------------------ SF15 journal vocal */
  r.get('/api/journal', ({ query }) => ({ entrees: journal.lister(app, { type: query.get('type') || undefined }), rappels: journal.rappelsAVenir(app) }));
  r.post('/api/journal/interpreter', ({ body }) => journal.interpreter(app, body.texte));
  r.post('/api/journal/executer', ({ body }) => journal.executer(app, body));
  r.post('/api/journal/dictee', async ({ body }) => {
    const p = app.params();
    assert(p.dictee.moteur === 'windows', err.badRequest('La dictée Windows locale est désactivée dans les paramètres.'));
    return plateforme.dicter({ dureeMax: Number(body.duree) || 15 });
  });
  r.delete('/api/journal/:id', ({ params }) => { journal.supprimerEntree(app, params.id); return { ok: true }; });
  r.post('/api/rappels/:id/fait', ({ params }) => journal.rappelFait(app, params.id));

  /* -------------------------------------- SF10 messages flottants, SF17 */
  r.get('/api/messages', () => ({ enAttente: rappels.enAttente(app), statistiques: rappels.statistiques(app), autorisation: rappels.autorisation(app), reprise: rappels.etatReprise(app) }));
  r.post('/api/messages/:id/reponse', ({ params, body }) => rappels.repondre(app, params.id, body.bouton));
  r.post('/api/messages/suspendre', ({ body }) => {
    const jusqua = rappels.suspendre(app, Number(body.minutes) || 0);
    plateforme.etatRappels(!!jusqua);
    return { suspenduJusqu: jusqua };
  });
  r.post('/api/messages/tester', () => rappels.afficher(app, { declencheur: 'test', cle: `test:${Date.now()}`, titre: 'Message de test', texte: 'Voici un message flottant NeuroDrive. Les vrais messages respectent vos horaires silencieux, vos pauses et vos réglages.' }));

  /* ------------------------------------------------- SF09 coach */
  r.get('/api/coach/:contexte', ({ params }) => coach.messageIA(app, params.contexte));

  /* ----------------------------------------------------- Paramètres */
  r.get('/api/parametres', () => parametres.lire(app));
  r.put('/api/parametres/:section', ({ params, body }) => parametres.modifier(app, params.section, body));

  /* ------------------------------------------- SF18 automatisation */
  r.get('/api/automatisation/diagnostic', () => automatisation.diagnostic(app));
  r.post('/api/automatisation/preparer', ({ body }) => {
    const a = body.labId ? labs.decrire(labs.getLab(app, body.labId))
      : body.chapitreId ? (() => { const t = catalogue.trouverChapitre(app, body.chapitreId); assert(t, err.notFound('Chapitre introuvable.')); return catalogue.decrire(t.formation, t.chapitre); })() : catalogue.prochaineActivite(app);
    return automatisation.preparerSession(app, a);
  });
  r.post('/api/automatisation/pauser-videos', () => automatisation.pauserAutresVideos(app));
  r.post('/api/automatisation/bureau', ({ body }) => plateforme.basculerBureau({ numero: Number(body.numero) || 1, nom: body.nom || '' }, app.params().automatisation.bureau));

  /* -------------------------------------------------------- Données */
  r.get('/api/donnees/export', () => donnees.exporter(app, version));
  r.post('/api/donnees/import', ({ body }) => { const res = donnees.importer(app, body); ctx.sauvegarder(); return res; });
  r.post('/api/donnees/supprimer', ({ body }) => {
    assert(body.confirmation === 'SUPPRIMER', err.badRequest('Tapez SUPPRIMER pour confirmer la suppression de toutes vos données.'));
    ctx.supprimerTout();
    return { ok: true };
  });
  r.post('/api/donnees/reinitialiser', ({ body }) => {
    assert(['exemple', 'demo', 'vierge'].includes(body.mode), err.badRequest('Mode inconnu : exemple, demo ou vierge.'));
    ctx.reinitialiser(body.mode);
    return { ok: true };
  });
}

module.exports = { enregistrer, accueil };
