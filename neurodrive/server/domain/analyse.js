'use strict';
/**
 * SF16 — Analyse comportementale : créneaux, durées, formats et stratégies associés aux sessions
 * réalisées, avec le nombre d'observations. Corrélation n'est pas causalité ; les catégories
 * trop peu observées sont signalées comme « données insuffisantes ».
 * Indicateurs de réussite (§5) : taux de démarrage, délai intention → action, reprises,
 * sessions utiles, compétences démontrées.
 */
const { isoDate, JOURS, diffDays, addDays } = require('../core/util');
const { MODES_FOCUS } = require('./referentiel');

const SEUIL = 5;
const CRENEAUX = [
  ['matin', 'Matin (5 h – 12 h)', 5, 12],
  ['midi', 'Midi (12 h – 14 h)', 12, 14],
  ['apresMidi', 'Après-midi (14 h – 18 h)', 14, 18],
  ['soir', 'Soir (18 h – 22 h)', 18, 22],
  ['nuit', 'Nuit (22 h – 5 h)', 22, 5],
];
const ORIGINES = {
  accueil: 'Démarrage direct depuis l’accueil',
  blocage: 'Après « Je n’arrive pas à commencer »',
  flottant: 'Depuis un message flottant',
  planning: 'Depuis le planning',
  vocal: 'Par commande vocale',
  revision: 'Séance de révision',
  reprise: 'Proposition de reprise',
};
const FORMATS = { video: 'Vidéo', lab: 'Laboratoire', quiz: 'Quiz / examen', lecture: 'Lecture', revision: 'Révision espacée', autre: 'Autre' };

function creneau(d) {
  const h = new Date(d).getHours();
  const c = CRENEAUX.find(([, , a, b]) => (a < b ? h >= a && h < b : h >= a || h < b));
  return c ? c[0] : 'nuit';
}

/** Une session « menée » : au moins un cycle de travail complet ou un chapitre terminé. */
const menee = (s) => (s.cyclesTermines || 0) >= 1 || s.resultat === 'chapitre_termine';
const utile = (s) => (s.minutesEffectives || 0) >= 10 || s.resultat === 'chapitre_termine';

function grouper(sessions, cle, libelles) {
  const g = new Map();
  for (const s of sessions) {
    const k = cle(s);
    if (!g.has(k)) g.set(k, []);
    g.get(k).push(s);
  }
  return [...g.entries()].map(([k, l]) => ({
    cle: k,
    libelle: (libelles && libelles[k]) || k,
    observations: l.length,
    minutesMoyennes: Math.round(l.reduce((t, s) => t + (s.minutesEffectives || 0), 0) / l.length),
    tauxMenees: Math.round((l.filter(menee).length / l.length) * 100),
    insuffisant: l.length < SEUIL,
  })).sort((a, b) => b.observations - a.observations);
}

function sessionsTerminees(app) {
  return app.store.all('sessions').filter((s) => s.etat === 'terminee' && (s.resultat !== 'auto' || (s.minutesEffectives || 0) > 0));
}

function analyser(app) {
  const sessions = sessionsTerminees(app);
  const libCreneaux = Object.fromEntries(CRENEAUX.map(([k, l]) => [k, l]));
  const libModes = Object.fromEntries(Object.entries(MODES_FOCUS).map(([k, m]) => [k, `${m.libelle} (${m.travail}${m.pause ? '/' + m.pause : ' min'})`]));
  const libJours = Object.fromEntries(JOURS.map((j, i) => [i, j.charAt(0).toUpperCase() + j.slice(1)]));
  const activations = app.store.all('activations').filter((a) => a.issue !== 'en_cours');
  const causes = {};
  for (const a of activations) if (a.cause) causes[a.cause] = (causes[a.cause] || 0) + 1;
  for (const j of app.store.all('journal')) if (j.type === 'obstacle' && j.cause && !activations.some((a) => a.cause === j.cause && Math.abs(new Date(a.debut) - new Date(j.date)) < 3600000)) causes[j.cause] = (causes[j.cause] || 0) + 1;
  const { CAUSES } = require('./referentiel');
  return {
    observations: sessions.length,
    insuffisant: sessions.length < 10,
    avertissement: 'Ces tendances décrivent des associations observées dans vos sessions, pas des causes. Elles servent à essayer, pas à conclure.',
    seuil: SEUIL,
    creneaux: grouper(sessions, (s) => creneau(s.debut), libCreneaux),
    durees: grouper(sessions, (s) => s.mode, libModes),
    formats: grouper(sessions, (s) => s.format || 'autre', FORMATS),
    strategies: grouper(sessions, (s) => s.origine || 'accueil', ORIGINES),
    jours: grouper(sessions, (s) => new Date(s.debut).getDay(), libJours),
    activation: {
      observations: activations.length,
      demarrees: activations.filter((a) => a.issue === 'demarre').length,
      arretees: activations.filter((a) => a.issue === 'arret').length,
      reportees: activations.filter((a) => a.issue === 'report').length,
      insuffisant: activations.length < SEUIL,
    },
    obstacles: Object.entries(causes).map(([k, n]) => ({ cause: k, libelle: (CAUSES[k] || {}).libelle || k, observations: n })).sort((a, b) => b.observations - a.observations),
    indicateurs: indicateurs(app),
  };
}

/** La stratégie ou le créneau le mieux associé aux sessions menées (n ≥ 5), pour le coach. */
function strategieEfficace(app) {
  const sessions = sessionsTerminees(app);
  if (sessions.length < 10) return null;
  const cands = [
    ...grouper(sessions, (s) => s.origine || 'accueil', ORIGINES).map((g) => ({ ...g, genre: 'strategie' })),
    ...grouper(sessions, (s) => creneau(s.debut), Object.fromEntries(CRENEAUX.map(([k, l]) => [k, l]))).map((g) => ({ ...g, genre: 'creneau' })),
    ...grouper(sessions, (s) => s.mode).map((g) => ({ ...g, genre: 'mode' })),
  ].filter((g) => !g.insuffisant);
  if (!cands.length) return null;
  const meilleur = cands.sort((a, b) => b.tauxMenees - a.tauxMenees || b.observations - a.observations)[0];
  let phrase;
  if (meilleur.genre === 'strategie') phrase = `Ce qui a souvent aidé jusqu’ici : ${meilleur.libelle.charAt(0).toLowerCase()}${meilleur.libelle.slice(1)} (${meilleur.observations} sessions).`;
  else if (meilleur.genre === 'creneau') phrase = `Vos sessions du créneau « ${meilleur.libelle.split(' (')[0].toLowerCase()} » ont souvent été menées à bien (${meilleur.observations} sessions).`;
  else phrase = `Le mode ${MODES_FOCUS[meilleur.cle] ? MODES_FOCUS[meilleur.cle].libelle.toLowerCase() : meilleur.cle} a souvent fonctionné (${meilleur.observations} sessions).`;
  return { ...meilleur, phrase };
}

/** Indicateurs de réussite, comparés sur plusieurs semaines (sans cible imposée). */
function indicateurs(app) {
  const aujourd = app.aujourdhui();
  const sessions = app.store.all('sessions').filter((s) => s.etat === 'terminee');
  const planning = require('./planning');
  const installe = app.params().installeLe ? isoDate(app.params().installeLe) : null;
  const semaines = [];
  for (let k = 3; k >= 0; k--) {
    const fin = addDays(aujourd, -7 * k);
    const debut = addDays(fin, -6);
    let prevus = 0;
    let demarres = 0;
    for (let i = 0; i < 7; i++) {
      const d = addDays(debut, i);
      const p = planning.jourPlanifie(app, d);
      if (p.repos || d > aujourd || (installe && d < installe)) continue;
      prevus++;
      if (sessions.some((s) => isoDate(s.debut) === d)) demarres++;
    }
    const sem = sessions.filter((s) => isoDate(s.debut) >= debut && isoDate(s.debut) <= fin);
    semaines.push({
      debut, fin,
      tauxDemarrage: prevus ? Math.round((demarres / prevus) * 100) : null,
      joursPrevus: prevus,
      joursDemarres: demarres,
      sessionsUtiles: sem.filter(utile).length,
      minutes: Math.round(sem.reduce((t, s) => t + (s.minutesEffectives || 0), 0)),
    });
  }
  // Délai entre intention et action : début d'une démarche d'activation ou d'un message → session.
  const delais = [];
  for (const a of app.store.all('activations')) if (a.issue === 'demarre' && a.fin) delais.push((new Date(a.fin) - new Date(a.debut)) / 60000);
  for (const m of app.store.all('messages')) if (m.sessionId && m.reponduLe) delais.push((new Date(m.reponduLe) - new Date(m.date)) / 60000);
  delais.sort((a, b) => a - b);
  const mediane = delais.length ? Math.round(delais[Math.floor(delais.length / 2)] * 10) / 10 : null;
  const triees = sessions.slice().sort((a, b) => String(a.debut).localeCompare(String(b.debut)));
  let reprises = 0;
  for (let i = 1; i < triees.length; i++) if (diffDays(triees[i - 1].debut, triees[i].debut) >= 2) reprises++;
  const competences = app.store.all('formations').flatMap((f) => f.chapitres || []).filter((c) => c.statut === 'termine' && ['lab', 'quiz', 'examen'].includes(c.type)).length
    + app.store.all('labs').filter((l) => l.statut === 'termine').length
    + app.store.all('services').filter((s) => s.maitriseLe).length;
  return { semaines, delaiIntentionActionMin: mediane, observationsDelai: delais.length, reprises, sessionsUtiles: sessions.filter(utile).length, competencesDemontrees: competences };
}

module.exports = { analyser, strategieEfficace, indicateurs, creneau, SEUIL };
