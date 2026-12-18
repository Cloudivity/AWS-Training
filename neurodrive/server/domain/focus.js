'use strict';
/**
 * SF06 — Concentration et Pomodoro : modes (activation 5, énergie faible 10/5, léger 15/5,
 * classique 25/5, approfondi 50/10, laboratoire 90/15, personnalisables), lancement des
 * ressources, affichage de l'objectif, pause et reprise, point d'arrêt.
 *
 * Une session alterne des phases « travail » et « pause » ; à la fin d'une pause, elle attend
 * l'utilisateur au lieu d'enchaîner automatiquement (aucun temps compté en son absence).
 */
const { err, assert, isoDate, diffDays, parsePosition, fmtPosition, id: nouvelId } = require('../core/util');
const { MODES_FOCUS, TYPES_CHAPITRE } = require('./referentiel');
const catalogue = require('./catalogue');
const labs = require('./labs');
const points = require('./points');
const objectifs = require('./objectifs');

const MS = 60000;
const ATTENTE_MAX_MS = 3 * 3600 * 1000;
const DUREE_MAX_MS = 8 * 3600 * 1000;

function configMode(app, mode) {
  assert(MODES_FOCUS[mode], err.badRequest('Mode de concentration inconnu.'));
  const p = (app.params().pomodoro || {})[mode] || {};
  const travail = Number(p.travail) > 0 ? Number(p.travail) : MODES_FOCUS[mode].travail;
  const pause = Number(p.pause) >= 0 && p.pause !== undefined ? Number(p.pause) : MODES_FOCUS[mode].pause;
  return { travail, pause };
}

function active(app) {
  return app.store.all('sessions').find((s) => s.etat !== 'terminee') || null;
}

/** Fait avancer les phases jusqu'à l'instant `now` (ms). Renvoie les transitions survenues. */
function avancer(s, now) {
  const evenements = [];
  while (s.phase && s.phase.depuis !== null) {
    const fin = s.phase.depuis + s.phase.resteMs;
    if (now < fin) break;
    if (s.phase.type === 'travail') {
      s.travailMs += s.phase.resteMs;
      s.cyclesTermines += 1;
      evenements.push({ type: 'finTravail', a: fin });
      if (s.config.pause > 0) {
        s.phase = { type: 'pause', dureeMs: s.config.pause * MS, resteMs: s.config.pause * MS, depuis: fin };
        s.etat = 'pause';
      } else {
        s.phase = null;
        s.etat = 'attente';
        s.attenteDepuis = fin;
      }
    } else {
      evenements.push({ type: 'finPause', a: fin });
      s.phase = null;
      s.etat = 'attente';
      s.attenteDepuis = fin;
    }
  }
  return evenements;
}

function travailEnCoursMs(s, now) {
  return s.phase && s.phase.type === 'travail' && s.phase.depuis !== null ? Math.max(0, now - s.phase.depuis) : 0;
}

function vue(app, s) {
  if (!s) return null;
  const now = app.maintenant().getTime();
  const resteMs = s.phase ? (s.phase.depuis !== null ? s.phase.depuis + s.phase.resteMs - now : s.phase.resteMs) : 0;
  return {
    id: s.id,
    debut: s.debut,
    fin: s.fin || null,
    etat: s.etat,
    mode: s.mode,
    modeLibelle: `${MODES_FOCUS[s.mode].libelle} ${s.config.travail}${s.config.pause ? '/' + s.config.pause : ' min'}`,
    config: s.config,
    phase: s.phase ? s.phase.type : null,
    dureePhaseSec: s.phase ? Math.round(s.phase.dureeMs / 1000) : 0,
    resteSec: Math.max(0, Math.round(resteMs / 1000)),
    finMs: s.phase && s.phase.depuis !== null ? s.phase.depuis + s.phase.resteMs : null,
    cycle: s.cycle,
    cyclesTermines: s.cyclesTermines,
    minutesEffectives: Math.round(((s.travailMs + travailEnCoursMs(s, now)) / MS) * 10) / 10,
    objectif: s.objectif,
    sens: s.sens || null,
    activite: s.activite,
    labId: s.labId || null,
    origine: s.origine,
    sansEvaluation: !!s.sansEvaluation,
    pointArret: s.pointArret || null,
    automatisation: s.automatisation || null,
    resultat: s.resultat || null,
  };
}

function bandeau(app, s) {
  const v = vue(app, s);
  if (!v || v.etat === 'terminee') { app.plateforme.masquerBandeau(); return; }
  app.plateforme.afficherBandeau({
    objectif: v.objectif,
    phase: v.etat === 'attente' ? 'attente' : v.phase,
    finMs: v.finMs,
    restantSec: v.resteSec,
    enPause: v.etat === 'suspendue',
    mode: v.modeLibelle,
  });
}

function formatDe(activite) {
  if (!activite) return 'autre';
  return (TYPES_CHAPITRE[activite.type] || {}).format || 'autre';
}

/**
 * Démarre une session. `opts` : mode, formationId, chapitreId, labId, origine (accueil, blocage, flottant,
 * planning, vocal, revision), checkinId, activationId, travailMin (premier cycle), sansEvaluation, automatiser.
 */
async function demarrer(app, opts = {}) {
  const deja = active(app);
  if (deja) throw err.conflict('Une session est déjà en cours.', { sessionId: deja.id });
  const mode = opts.mode || 'classique';
  const config = configMode(app, mode);
  let activite = null;
  if (opts.revision) activite = { type: 'revision', titre: opts.revision, formation: 'Révisions', formationId: null, chapitreId: null, dureeMin: config.travail };
  else if (opts.labId) activite = labs.decrire(labs.getLab(app, opts.labId));
  else if (opts.chapitreId) {
    const t = catalogue.trouverChapitre(app, opts.chapitreId);
    assert(t, err.notFound('Chapitre introuvable.'));
    activite = catalogue.decrire(t.formation, t.chapitre);
  } else activite = catalogue.prochaineActivite(app);

  const now = app.maintenant();
  const nowMs = now.getTime();
  const premier = Number(opts.travailMin) > 0 ? Number(opts.travailMin) : config.travail;
  const principal = objectifs.principal(app);
  const checkin = opts.checkinId ? app.store.get('checkins', opts.checkinId) : null;
  const motivationFaible = opts.origine === 'blocage' || !!(checkin && ((checkin.motivation !== null && checkin.motivation !== undefined && checkin.motivation <= 3) || (checkin.energie !== null && checkin.energie !== undefined && checkin.energie <= 3)));
  const derniere = app.store.all('sessions').filter((x) => x.etat === 'terminee').sort((a, b) => String(b.debut).localeCompare(String(a.debut)))[0];
  const joursDepuis = derniere ? diffDays(derniere.debut, now) : null;

  const s = app.store.insert('sessions', {
    id: nouvelId('ses_'),
    debut: now.toISOString(),
    fin: null,
    mode,
    config: { ...config, premierCycle: premier },
    origine: opts.origine || 'accueil',
    checkinId: opts.checkinId || null,
    activationId: opts.activationId || null,
    messageId: opts.messageId || null,
    formationId: activite ? activite.formationId : null,
    chapitreId: activite ? activite.chapitreId : null,
    labId: activite && activite.labId ? activite.labId : null,
    activite,
    format: opts.revision ? 'revision' : formatDe(activite),
    objectif: activite ? `${activite.titre}${activite.formation && activite.formation !== 'Révisions' ? ' — ' + activite.formation : ''}` : (opts.objectif || 'Session libre'),
    sens: principal ? `${principal.titre}${principal.avancement ? ' — ' + principal.avancement + ' %' : ''}` : null,
    etat: 'travail',
    phase: { type: 'travail', dureeMs: premier * MS, resteMs: premier * MS, depuis: nowMs },
    cycle: 1,
    cyclesTermines: 0,
    travailMs: 0,
    nbPauses: 0,
    sansEvaluation: !!opts.sansEvaluation,
    motivationFaible,
    joursDepuisPrecedente: joursDepuis,
    automatisation: null,
  });

  points.attribuer(app, motivationFaible ? 'demarrageMotivationFaible' : 'demarrage', s.objectif, `demarrage:${s.id}`);
  if (joursDepuis !== null && joursDepuis >= 2) points.attribuer(app, 'reprise', `Après ${joursDepuis} jours`, `reprise:${isoDate(now)}`);
  if (activite && activite.chapitreId && activite.formationId) {
    const f = app.store.get('formations', activite.formationId);
    const c = f && f.chapitres.find((x) => x.id === activite.chapitreId);
    if (c && c.statut === 'a_faire') catalogue.changerStatut(app, f.id, c.id, 'en_cours');
  }
  if (activite && activite.labId) {
    const l = app.store.get('labs', activite.labId);
    if (l && l.statut === 'a_faire') labs.changerStatut(app, l.id, 'en_cours');
  }
  if (opts.activationId) {
    const a = app.store.get('activations', opts.activationId);
    if (a) Object.assign(a, { issue: 'demarre', fin: now.toISOString(), sessionId: s.id });
  }
  if (opts.messageId) {
    const m = app.store.get('messages', opts.messageId);
    if (m) m.sessionId = s.id;
  }
  if (opts.automatiser !== false && activite && (activite.formationId || activite.labId)) {
    try {
      s.automatisation = await require('./automatisation').preparerSession(app, activite);
    } catch (e) {
      s.automatisation = { etapes: [{ etape: 'automatisation', statut: 'echec', detail: e.message, consigne: 'Ouvrez la formation manuellement.' }] };
    }
  }
  app.store.changed();
  bandeau(app, s);
  return vue(app, s);
}

function getActive(app) {
  const s = active(app);
  assert(s, err.notFound('Aucune session en cours.'));
  avancer(s, app.maintenant().getTime());
  return s;
}

function pause(app) {
  const s = getActive(app);
  const now = app.maintenant().getTime();
  if (s.phase && s.phase.depuis !== null) {
    const ecoule = now - s.phase.depuis;
    s.phase.resteMs = Math.max(0, s.phase.resteMs - ecoule);
    if (s.phase.type === 'travail') s.travailMs += ecoule;
    s.phase.depuis = null;
    s.etat = 'suspendue';
    s.nbPauses += 1;
  }
  app.store.changed();
  bandeau(app, s);
  return vue(app, s);
}

function reprendre(app) {
  const s = getActive(app);
  if (s.etat === 'suspendue' && s.phase) {
    s.phase.depuis = app.maintenant().getTime();
    s.etat = s.phase.type === 'travail' ? 'travail' : 'pause';
  } else if (s.etat === 'attente') return cycleSuivant(app);
  app.store.changed();
  bandeau(app, s);
  return vue(app, s);
}

/** Lance le cycle de travail suivant (depuis l'attente, ou en écourtant la pause). */
function cycleSuivant(app, { mode } = {}) {
  const s = getActive(app);
  if (mode && mode !== s.mode) {
    const c = configMode(app, mode);
    s.mode = mode;
    s.config = { ...c, premierCycle: s.config.premierCycle };
  }
  s.cycle += 1;
  s.phase = { type: 'travail', dureeMs: s.config.travail * MS, resteMs: s.config.travail * MS, depuis: app.maintenant().getTime() };
  s.etat = 'travail';
  app.store.changed();
  bandeau(app, s);
  return vue(app, s);
}

function enregistrerPointArret(app, { positionSec, note }) {
  const s = getActive(app);
  const pos = parsePosition(positionSec);
  s.pointArret = { positionSec: pos, position: pos !== null ? fmtPosition(pos) : null, note: note || '' };
  if (s.formationId && s.chapitreId) catalogue.enregistrerReprise(app, s.formationId, s.chapitreId, { positionSec: pos, note });
  if (s.labId && note && app.store.get('labs', s.labId)) labs.enregistrerReprise(app, s.labId, { note });
  app.store.changed();
  return vue(app, s);
}

/**
 * Termine la session : minutes effectives, point d'arrêt (position VLC lue automatiquement si possible),
 * chapitre éventuellement terminé. Arrêter n'est jamais pénalisé.
 */
async function terminer(app, d = {}, { auto = false } = {}) {
  const s = getActive(app);
  const now = app.maintenant().getTime();
  if (s.phase && s.phase.type === 'travail' && s.phase.depuis !== null) s.travailMs += now - s.phase.depuis;
  s.phase = null;
  s.etat = 'terminee';
  s.fin = new Date(now).toISOString();
  s.minutesEffectives = Math.round((s.travailMs / MS) * 10) / 10;
  s.resultat = auto ? 'auto' : d.chapitreTermine ? 'chapitre_termine' : 'arret';

  let positionSec = parsePosition(d.positionSec);
  if (positionSec === null && s.chapitreId && !d.chapitreTermine) {
    try { positionSec = await require('./automatisation').lirePositionVideo(app, s.chapitreId); } catch { positionSec = null; }
  }
  if (s.formationId && s.chapitreId) {
    if (d.chapitreTermine) catalogue.changerStatut(app, s.formationId, s.chapitreId, 'termine', { score: d.score });
    else if (positionSec !== null || d.note) catalogue.enregistrerReprise(app, s.formationId, s.chapitreId, { positionSec, note: d.note });
  }
  let labTermine = null;
  if (s.labId && app.store.get('labs', s.labId)) {
    if (d.chapitreTermine) labTermine = labs.changerStatut(app, s.labId, 'termine');
    else if (d.note) labs.enregistrerReprise(app, s.labId, { note: d.note });
  }
  if (positionSec !== null || d.note) s.pointArret = { positionSec, position: positionSec !== null ? fmtPosition(positionSec) : null, note: d.note || '' };
  if (d.ressenti) s.ressenti = String(d.ressenti);
  app.store.changed();
  bandeau(app, s);
  const coach = require('./coach');
  const message = coach.message(app, 'finSession', { minutes: Math.max(1, Math.round(s.minutesEffectives)), chapitreTermine: !!d.chapitreTermine, labTermine: !!labTermine });
  const nettoyage = labTermine && labTermine.environnement === 'compte'
    ? `Pensez à supprimer les ressources AWS créées pendant le lab${labTermine.nettoyage ? ` : ${labTermine.nettoyage.trim().replace(/[.\s]*$/, '')}.` : '.'} Un rappel de vérification est programmé dans 2 heures.`
    : null;
  return { session: vue(app, s), message, nettoyage, prochaine: catalogue.prochaineActivite(app) };
}

/** Appelé régulièrement : transitions de phase, fermeture d'une session abandonnée à l'écran. */
async function tick(app) {
  const s = active(app);
  if (!s) return [];
  const now = app.maintenant().getTime();
  const evts = avancer(s, now);
  if (evts.length) { app.store.changed(); bandeau(app, s); }
  const tropLongue = now - new Date(s.debut).getTime() > DUREE_MAX_MS;
  const attenteLongue = s.etat === 'attente' && now - (s.attenteDepuis || now) > ATTENTE_MAX_MS;
  if (tropLongue || attenteLongue) {
    await terminer(app, {}, { auto: true });
    evts.push({ type: 'fermetureAuto' });
  }
  return evts;
}

function etat(app) {
  const s = active(app);
  if (s) avancer(s, app.maintenant().getTime());
  return vue(app, s);
}

function historique(app, { limite = 50 } = {}) {
  return app.store.all('sessions').filter((s) => s.etat === 'terminee').sort((a, b) => String(b.debut).localeCompare(String(a.debut))).slice(0, limite).map((s) => vue(app, s));
}

function modes(app) {
  return Object.entries(MODES_FOCUS).map(([id, m]) => ({ id, libelle: m.libelle, description: m.description, ...configMode(app, id) }));
}

module.exports = { configMode, active, avancer, demarrer, pause, reprendre, cycleSuivant, enregistrerPointArret, terminer, tick, etat, historique, modes, vue };
