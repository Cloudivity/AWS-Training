'use strict';
/**
 * SF04 — Activation comportementale (« Je n'arrive pas à commencer ») et
 * SF12 — Procrastination : une seule micro-action à la fois, arrêt sans pénalité,
 * identification facultative de l'obstacle et réponse adaptée.
 */
const { err, assert, id: nouvelId, fmtPosition } = require('../core/util');
const { CAUSES } = require('./referentiel');
const catalogue = require('./catalogue');

/** Séquence de micro-actions construite à partir de la prochaine activité. */
function etapes(activite) {
  const plateforme = activite ? (activite.plateforme || activite.formation) : 'la plateforme de formation';
  const reprise = activite && activite.positionSec ? ` (reprise à ${fmtPosition(activite.positionSec)})` : '';
  return [
    { id: 'distractions', titre: 'Fermer une seule distraction', texte: 'Un onglet, une notification, le téléphone retourné. Une seule suffit.', bouton: 'C’est fait' },
    { id: 'plateforme', titre: `Ouvrir ${plateforme}`, texte: 'Juste l’ouvrir. Rien d’autre pour l’instant.', bouton: 'C’est ouvert', action: 'ouvrirPlateforme' },
    { id: 'chapitre', titre: 'Retrouver le chapitre', texte: activite ? `« ${activite.titre} »${reprise}.` : 'Retrouvez l’endroit où vous vous étiez arrêté.', bouton: 'Je l’ai trouvé' },
    { id: 'video', titre: activite && activite.type === 'lab' ? 'Ouvrir l’énoncé du laboratoire' : 'Lancer la vidéo', texte: 'Appuyer sur lecture, c’est tout.', bouton: 'C’est lancé', action: 'lancerVideo' },
    { id: 'deuxMinutes', titre: 'Regarder deux minutes', texte: 'Deux minutes, puis vous décidez librement de continuer ou d’arrêter.', bouton: 'Lancer 2 minutes', action: 'demarrerDeuxMinutes' },
  ];
}

function getActivation(app, id) {
  const a = app.store.get('activations', id);
  assert(a, err.notFound('Démarche introuvable.'));
  return a;
}

function vue(app, a) {
  const liste = etapes(a.activite);
  const i = Math.min(a.index, liste.length - 1);
  return {
    id: a.id,
    issue: a.issue,
    index: a.index,
    total: liste.length,
    etape: a.issue === 'en_cours' ? liste[i] : null,
    activite: a.activite,
    cause: a.cause || null,
    reponseCause: a.cause ? reponsePourCause(app, a.cause, a.activite) : null,
    message: a.message || null,
  };
}

function demarrer(app) {
  const activite = catalogue.prochaineActivite(app);
  const a = app.store.insert('activations', {
    id: nouvelId('act_'),
    debut: app.maintenant().toISOString(),
    fin: null,
    index: 0,
    faites: [],
    issue: 'en_cours',
    cause: null,
    activite,
  });
  const coach = require('./coach');
  return { ...vue(app, a), coach: coach.message(app, 'blocage', {}) };
}

/** Exécute l'action liée à une étape (ouvrir la plateforme, lancer la vidéo). */
async function executerAction(app, a, action) {
  if (!a.activite || !a.activite.formationId) return null;
  const auto = require('./automatisation');
  if (action === 'ouvrirPlateforme') return auto.ouvrirPlateforme(app, a.activite);
  if (action === 'lancerVideo') return auto.lancerVideo(app, a.activite);
  return null;
}

async function etapeFaite(app, id, { executer = false } = {}) {
  const a = getActivation(app, id);
  assert(a.issue === 'en_cours', err.rule('Cette démarche est déjà terminée.'));
  const liste = etapes(a.activite);
  const etape = liste[a.index];
  let resultat = null;
  if (executer && etape.action) resultat = await executerAction(app, a, etape.action);
  a.faites.push({ etape: etape.id, a: app.maintenant().toISOString() });
  if (a.index < liste.length - 1) a.index += 1;
  app.store.changed();
  return { ...vue(app, a), resultat };
}

/** Arrêt sans pénalité : le simple fait d'avoir essayé est reconnu. */
function arreter(app, id) {
  const a = getActivation(app, id);
  a.issue = 'arret';
  a.fin = app.maintenant().toISOString();
  a.message = a.faites.length
    ? `Vous avez fait ${a.faites.length} pas sur ${etapes(a.activite).length}. C’est enregistré tel quel, rien n’est perdu.`
    : 'Vous vous êtes arrêté ici, et c’est un choix valable. Rien n’est perdu, la prochaine activité vous attend.';
  app.store.changed();
  return vue(app, a);
}

/** Report : crée un rappel discret à l'heure choisie. */
function reporter(app, id, { minutes = 60 } = {}) {
  const a = getActivation(app, id);
  const quand = new Date(app.maintenant().getTime() + Math.max(5, Number(minutes) || 60) * 60000);
  a.issue = 'report';
  a.fin = app.maintenant().toISOString();
  require('./journal').creerRappel(app, { quand: quand.toISOString(), texte: a.activite ? `Reprendre « ${a.activite.titre} »` : 'Reprendre la formation' });
  a.message = `C’est noté : un rappel discret vous sera proposé à ${String(quand.getHours()).padStart(2, '0')}:${String(quand.getMinutes()).padStart(2, '0')}.`;
  app.store.changed();
  return vue(app, a);
}

/** SF12 : réponse adaptée à la cause du report. */
function reponsePourCause(app, cause, activite) {
  const c = CAUSES[cause];
  assert(c, err.badRequest('Cause inconnue.'));
  const actions = [];
  if (c.reponse === 'repos') {
    actions.push({ id: 'repos', libelle: 'Me reposer 15 minutes', type: 'reporter', minutes: 15 });
    actions.push({ id: 'minimal', libelle: '5 minutes en énergie minimale', type: 'session', mode: 'activation' });
  } else if (c.reponse === 'explication') {
    const services = (activite && activite.services) || [];
    actions.push({ id: 'cartes', libelle: 'Revoir les notions clés du service', type: 'vue', vue: services[0] ? `/cartographie?service=${services[0]}` : '/revisions' });
    actions.push({ id: 'expliquer', libelle: 'Demander une explication courte', type: 'expliquer', service: services[0] || null });
    actions.push({ id: 'decouper', libelle: 'Découper le chapitre', type: 'decomposer' });
  } else if (c.reponse === 'laboratoire') {
    const lab = require('./labs').prochain(app) || catalogue.prochaineActivite(app, { type: 'lab' });
    if (lab) actions.push({ id: 'lab', libelle: `Passer au laboratoire « ${lab.titre} »`, type: 'session', mode: 'approfondi', chapitreId: lab.chapitreId || undefined, labId: lab.labId || undefined });
    actions.push({ id: 'quiz', libelle: 'Faire un quiz rapide à la place', type: 'vue', vue: '/revisions' });
  } else if (c.reponse === 'selectionUnique') {
    actions.push({ id: 'unique', libelle: activite ? `Faire uniquement : « ${activite.titre} »` : 'Faire la prochaine activité', type: 'session', mode: 'leger' });
  } else if (c.reponse === 'microSession') {
    actions.push({ id: 'cinq', libelle: 'Lancer 5 minutes', type: 'session', mode: 'activation' });
    actions.push({ id: 'plus-tard', libelle: 'Choisir un moment plus tard', type: 'reporter', minutes: 120 });
  } else if (c.reponse === 'sansEvaluation') {
    actions.push({ id: 'libre', libelle: 'Séance de 10 minutes sans évaluation', type: 'session', mode: 'energieFaible', sansEvaluation: true });
  } else if (c.reponse === 'decomposition') {
    actions.push({ id: 'decouper', libelle: 'Découper le chapitre en 3 étapes', type: 'decomposer' });
    actions.push({ id: 'alleger', libelle: 'Alléger le planning de la semaine', type: 'alleger' });
  }
  return { cause, libelle: c.libelle, titre: c.titre, texte: c.texte, actions, decomposition: c.reponse === 'decomposition' || c.reponse === 'explication' ? decomposer(activite) : null };
}

/** Découpage d'une activité en trois petites étapes. */
function decomposer(activite) {
  if (!activite) return null;
  const d = Math.max(3, Math.round((activite.dureeMin || 15) / 3));
  if (activite.type === 'lab') {
    return [
      { titre: 'Lire l’énoncé et noter le résultat attendu', dureeMin: 5 },
      { titre: 'Réaliser la première partie seulement', dureeMin: d },
      { titre: 'Vérifier et noter ce qui a marché', dureeMin: 5 },
    ];
  }
  return [
    { titre: `Regarder le premier tiers (≈ ${d} min)`, dureeMin: d },
    { titre: 'Noter trois idées clés, sans chercher la perfection', dureeMin: 3 },
    { titre: 'Regarder la suite si l’envie est là, sinon s’arrêter', dureeMin: d },
  ];
}

function declarerCause(app, id, cause) {
  const a = getActivation(app, id);
  assert(CAUSES[cause], err.badRequest('Cause inconnue.'));
  a.cause = cause;
  app.journaliser('obstacle', `Obstacle déclaré : ${CAUSES[cause].libelle}`, { cause });
  app.store.changed();
  return vue(app, a);
}

/** Obstacle signalé hors démarche (accueil, journal vocal). */
function obstacleDirect(app, cause, texte) {
  assert(CAUSES[cause], err.badRequest('Cause inconnue.'));
  app.journaliser('obstacle', texte || `Obstacle déclaré : ${CAUSES[cause].libelle}`, { cause });
  return reponsePourCause(app, cause, catalogue.prochaineActivite(app));
}

function causes() {
  return Object.entries(CAUSES).map(([id, c]) => ({ id, libelle: c.libelle }));
}

module.exports = { etapes, demarrer, etapeFaite, arreter, reporter, declarerCause, reponsePourCause, obstacleDirect, decomposer, causes, vue };
