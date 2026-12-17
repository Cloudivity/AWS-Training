'use strict';
/**
 * SF03 — Disponibilité mentale : évaluation facultative (énergie, motivation, concentration sur 10,
 * temps disponible 5/15/30/60 min) et proposition adaptée : repos, micro-session, révision légère
 * ou apprentissage approfondi. L'étape peut toujours être passée.
 */
const { id: nouvelId } = require('../core/util');
const catalogue = require('./catalogue');

const TEMPS = [5, 15, 30, 60];

function note(v) {
  if (v === null || v === undefined || v === '') return null;
  const n = Number(v);
  return Number.isFinite(n) ? Math.max(0, Math.min(10, Math.round(n))) : null;
}

/** Calcule la proposition à partir des réponses (toutes facultatives). */
function recommander(app, r) {
  const energie = note(r.energie);
  const motivation = note(r.motivation);
  const concentration = note(r.concentration);
  const temps = TEMPS.includes(Number(r.temps)) ? Number(r.temps) : null;
  const valeurs = [energie, motivation, concentration].filter((x) => x !== null);
  const moyenne = valeurs.length ? valeurs.reduce((s, x) => s + x, 0) / valeurs.length : null;
  const prochaine = catalogue.prochaineActivite(app);
  const lab = prochaine && prochaine.type === 'lab';
  const cartesDues = require('./revisions').aReviser(app).length;

  let p;
  if (energie !== null && energie <= 2) {
    p = { type: 'repos', titre: 'Repos proposé', mode: null, texte: 'L’énergie est très basse : un vrai repos est une option légitime. Si vous voulez quand même avancer, cinq minutes d’activation suffisent.', alternative: { type: 'micro', mode: 'activation' } };
  } else if (temps === 5) {
    p = { type: 'micro', titre: 'Micro-session de 5 minutes', mode: 'activation', texte: 'Cinq minutes sur la prochaine activité. Démarrer compte déjà.' };
  } else if (moyenne !== null && moyenne <= 4) {
    p = cartesDues
      ? { type: 'revision', titre: 'Révision légère', mode: 'energieFaible', revision: true, texte: `${cartesDues} carte(s) à revoir : du rappel actif en cycles courts de 10 minutes.` }
      : { type: 'micro', titre: 'Séance en énergie faible', mode: 'energieFaible', texte: 'Des cycles de 10 minutes avec 5 minutes de pause, sans objectif de quantité.' };
  } else if (temps === 15 || (moyenne !== null && moyenne <= 6 && temps !== 60)) {
    p = { type: 'leger', titre: 'Séance légère', mode: 'leger', texte: 'Un cycle de 15 minutes sur la prochaine activité.' };
  } else if (temps === 60 && (moyenne === null || moyenne >= 7) && lab) {
    p = { type: 'approfondi', titre: 'Laboratoire', mode: 'laboratoire', texte: 'Vous avez du temps et de l’énergie : bon moment pour le laboratoire prévu.' };
  } else if (temps === 60 && (moyenne === null || moyenne >= 6)) {
    p = { type: 'approfondi', titre: 'Apprentissage approfondi', mode: 'approfondi', texte: 'Un cycle de 50 minutes pour avancer sur un chapitre dense.' };
  } else {
    p = { type: 'classique', titre: 'Session classique', mode: 'classique', texte: 'Un cycle de 25 minutes, puis une pause de 5 minutes.' };
  }
  return { ...p, reponses: { energie, motivation, concentration, temps }, activite: p.revision ? null : prochaine };
}

/** Enregistre l'évaluation et renvoie la proposition. */
function evaluer(app, r) {
  const reco = recommander(app, r);
  const c = app.store.insert('checkins', {
    id: nouvelId('chk_'),
    date: app.maintenant().toISOString(),
    ...reco.reponses,
    passe: false,
    recommandation: reco.type,
    modePropose: reco.mode,
  });
  return { checkinId: c.id, ...reco };
}

/** L'utilisateur passe l'étape : on le note (pour l'analyse) sans rien exiger. */
function passer(app) {
  const c = app.store.insert('checkins', { id: nouvelId('chk_'), date: app.maintenant().toISOString(), passe: true });
  return { checkinId: c.id };
}

module.exports = { TEMPS, recommander, evaluer, passer };
