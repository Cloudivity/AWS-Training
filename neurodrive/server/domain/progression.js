'use strict';
/**
 * SF07 — Progression visible : temps investi, sessions, services étudiés, progression du parcours,
 * compétences démontrées, graphiques hebdomadaires et cartographie par domaine.
 * Le temps passé (contenu consulté) est toujours présenté séparément de la maîtrise réelle
 * (compétence évaluée : quiz, laboratoires, révisions réussies).
 *
 * SF11 — Bénéfices futurs : simulation du volume de formation cumulé, sans garantie de résultat.
 */
const { isoDate, addDays, lundi, fmtDuree, JOURS, diffDays } = require('../core/util');
const catalogue = require('./catalogue');
const cartographie = require('./cartographie');
const objectifs = require('./objectifs');

function minutesEntre(sessions, debut, fin) {
  return Math.round(sessions.filter((s) => { const d = isoDate(s.debut); return d >= debut && d <= fin; }).reduce((t, s) => t + (s.minutesEffectives || 0), 0));
}

function synthese(app) {
  const aujourd = app.aujourdhui();
  const sessions = app.store.all('sessions').filter((s) => s.etat === 'terminee');
  const debutSemaine = lundi(aujourd);
  const total = Math.round(sessions.reduce((t, s) => t + (s.minutesEffectives || 0), 0));

  // Semaine en cours, jour par jour (lundi → dimanche)
  const semaine = [];
  for (let i = 0; i < 7; i++) {
    const d = addDays(debutSemaine, i);
    const j = new Date(d + 'T12:00:00').getDay();
    semaine.push({ date: d, jour: JOURS[j].slice(0, 3), minutes: minutesEntre(sessions, d, d), futur: d > aujourd, aujourdhui: d === aujourd });
  }
  // 8 dernières semaines
  const hebdo = [];
  for (let k = 7; k >= 0; k--) {
    const debut = addDays(debutSemaine, -7 * k);
    const fin = addDays(debut, 6);
    hebdo.push({ debut, minutes: minutesEntre(sessions, debut, fin), sessions: sessions.filter((s) => isoDate(s.debut) >= debut && isoDate(s.debut) <= fin).length, enCours: k === 0 });
  }

  const formations = app.store.all('formations');
  const chapitres = formations.flatMap((f) => (f.chapitres || []).map((c) => ({ ...c, formation: f.titre, role: f.role })));
  const parcours = catalogue.parcours(app).map((x) => x.chapitre).filter((c) => c.statut !== 'ignore');
  const minutesParcours = parcours.reduce((t, c) => t + (c.dureeMin || 0), 0);
  const minutesParcoursFaites = parcours.filter((c) => c.statut === 'termine').reduce((t, c) => t + (c.dureeMin || 0), 0);

  const labsFaits = app.store.all('labs').filter((l) => l.statut === 'termine');
  const servicesEtudies = new Set([...chapitres.filter((c) => c.statut === 'termine'), ...labsFaits].flatMap((c) => c.services || []));
  for (const s of app.store.all('services')) if (Object.values(s.dimensions || {}).some((d) => d.niveau >= 1)) servicesEtudies.add(s.id);

  const carto = cartographie.vue(app);
  const competences = {
    labs: chapitres.filter((c) => c.type === 'lab' && c.statut === 'termine').length + labsFaits.length,
    quiz: chapitres.filter((c) => c.type === 'quiz' && c.statut === 'termine').length,
    examens: chapitres.filter((c) => c.type === 'examen' && c.statut === 'termine').map((c) => ({ titre: c.titre, score: c.score ?? null, date: c.termineLe })),
    servicesMaitrises: app.store.all('services').filter((s) => s.maitriseLe).map((s) => s.nom),
    cartesAncrees: app.store.all('cartes').filter((c) => c.revision.niveau >= 3).length,
    dimensionsDemontrees: app.store.all('services').reduce((t, s) => t + Object.values(s.dimensions || {}).filter((d) => d.niveau >= 3).length, 0),
  };
  return {
    tempsTotalMin: total,
    tempsTotal: fmtDuree(total),
    tempsSemaineMin: minutesEntre(sessions, debutSemaine, aujourd),
    tempsJourMin: minutesEntre(sessions, aujourd, aujourd),
    sessionsTotal: sessions.length,
    sessionsSemaine: sessions.filter((s) => isoDate(s.debut) >= debutSemaine).length,
    servicesEtudies: servicesEtudies.size,
    servicesTotal: app.store.all('services').length,
    parcours: {
      progression: minutesParcours ? Math.round((minutesParcoursFaites / minutesParcours) * 100) : 0,
      chapitresTermines: parcours.filter((c) => c.statut === 'termine').length,
      chapitres: parcours.length,
      minutesRestantes: minutesParcours - minutesParcoursFaites,
    },
    formations: catalogue.lister(app).map(({ id, titre, formateur, role, progression, chapitres: n, termines }) => ({ id, titre, formateur, role, progression, chapitres: n, termines })),
    competences,
    semaine,
    hebdo,
    domaines: carto.domaines.map((d) => ({ id: d.id, libelle: d.libelle, exposition: d.exposition, maitrise: d.maitrise, services: d.services.length })),
    points: require('./points').synthese(app),
  };
}

/** SF11 : 30 min × 5 jours × 52 semaines = 130 heures. */
function simulerBenefices(app, { minutesParJour = 30, joursParSemaine = 5, semaines = 52 } = {}) {
  const m = Math.max(0, Math.min(600, Number(minutesParJour) || 0));
  const j = Math.max(0, Math.min(7, Number(joursParSemaine) || 0));
  const s = Math.max(0, Math.min(520, Number(semaines) || 0));
  const heures = Math.round(((m * j * s) / 60) * 10) / 10;
  const parSemaine = (m * j) / 60;
  const dejaFaites = Math.round(app.store.all('sessions').reduce((t, x) => t + (x.minutesEffectives || 0), 0) / 6) / 10;
  const objectifsVises = objectifs.lister(app).liste
    .filter((o) => o.statut !== 'atteint' && o.volumeEstimeH)
    .map((o) => {
      const restant = Math.max(0, o.volumeEstimeH * (1 - o.avancement / 100));
      const semainesNecessaires = parSemaine > 0 ? Math.ceil(restant / parSemaine) : null;
      const dateEstimee = semainesNecessaires !== null ? addDays(app.aujourdhui(), semainesNecessaires * 7) : null;
      const echeanceTenable = o.echeance && dateEstimee ? dateEstimee <= o.echeance : null;
      return { id: o.id, titre: o.titre, volumeEstimeH: o.volumeEstimeH, avancement: o.avancement, heuresRestantes: Math.round(restant), semainesNecessaires, dateEstimee, echeance: o.echeance || null, echeanceTenable, joursAvantEcheance: o.echeance ? diffDays(app.aujourdhui(), o.echeance) : null };
    });
  const restants = app.store.all('services').filter((x) => !x.maitriseLe).length;
  return {
    minutesParJour: m, joursParSemaine: j, semaines: s,
    heures,
    formule: `${m} min × ${j} jour${j > 1 ? 's' : ''} × ${s} semaine${s > 1 ? 's' : ''} = ${heures.toLocaleString('fr-FR')} heure${heures > 1 ? 's' : ''}`,
    heuresDejaInvesties: dejaFaites,
    objectifs: objectifsVises,
    servicesRestants: restants,
    avertissement: 'Simulation indicative à partir de vos estimations : elle ne garantit ni l’obtention d’une certification ni une évolution professionnelle.',
  };
}

module.exports = { synthese, simulerBenefices };
