'use strict';
/**
 * SF05 — Planification : semaine type, contraintes professionnelles, jours de repos, congés,
 * modifications manuelles d'un jour et allègement.
 *
 * Règle « sans dette » : une session manquée n'est jamais ajoutée aux jours suivants. Le contenu
 * est recalculé à partir de la progression réelle : ce qui n'a pas été fait reste simplement la
 * prochaine activité, et la durée des jours suivants reste celle prévue.
 */
const { err, assert, isoDate, addDays, lundi, parseDate, minutesDe, hhmm, JOURS, fmtDuree, clone } = require('../core/util');
const { TYPES_PLANNING } = require('./referentiel');
const catalogue = require('./catalogue');
const labsDomaine = require('./labs');

function enPause(app, date) {
  return (app.params().pauses || []).find((p) => p.debut <= date && date <= p.fin) || null;
}

/** Ce qui est prévu un jour donné (modèle + exception + congés + contraintes). */
function jourPlanifie(app, date) {
  const p = app.params().planning;
  const jour = parseDate(date).getDay();
  const modele = (p.modele || []).find((m) => m.jour === jour) || { jour, repos: true, type: 'formation', dureeMin: 0, heure: '' };
  const exception = (p.exceptions || {})[date];
  const prevu = { ...clone(modele), ...(exception || {}) };
  const pause = enPause(app, date);
  let heure = prevu.heure || '';
  let decale = null;
  for (const c of p.contraintes || []) {
    if (c.jour !== jour || !heure) continue;
    const h = minutesDe(heure);
    const d = minutesDe(c.debut);
    const f = minutesDe(c.fin);
    if (h !== null && d !== null && f !== null && h >= d && h < f) {
      decale = { de: heure, motif: c.libelle || 'contrainte professionnelle' };
      heure = hhmm(f);
    }
  }
  const repos = !!prevu.repos || !!pause || !(prevu.dureeMin > 0);
  return {
    date,
    jour,
    libelleJour: JOURS[jour],
    repos,
    pause: pause ? { motif: pause.motif || 'Pause choisie', fin: pause.fin } : null,
    type: prevu.type,
    typeLibelle: (TYPES_PLANNING[prevu.type] || {}).libelle || prevu.type,
    modeConseille: (TYPES_PLANNING[prevu.type] || {}).mode || 'classique',
    dureeMin: repos ? 0 : Math.round(prevu.dureeMin || 0),
    heure: repos ? '' : heure,
    decale,
    modifie: !!exception,
    allege: !!(exception && exception.allege),
  };
}

/** Minutes et sessions réalisées un jour donné. */
function realise(app, date) {
  const s = app.store.all('sessions').filter((x) => isoDate(x.debut) === date && x.etat === 'terminee');
  return { minutes: Math.round(s.reduce((t, x) => t + (x.minutesEffectives || 0), 0)), sessions: s.length };
}

function cibleSpeciale(type) {
  if (type === 'revision') return { libelle: 'Révisions espacées du jour (cartes à revoir)', vue: '/revisions' };
  if (type === 'quiz') return { libelle: 'Quiz sur les services étudiés cette semaine', vue: '/revisions' };
  if (type === 'bilan') return { libelle: 'Bilan de la semaine : progrès, obstacles, ajustements', vue: '/progres' };
  return null;
}

/** Semaine (lundi → dimanche) contenant `dateRef`, avec statut et contenu de chaque jour. */
function semaine(app, dateRef) {
  const aujourd = app.aujourdhui();
  const debut = lundi(dateRef || aujourd);
  const suite = catalogue.suiteParcours(app, 40);
  // Jours « laboratoire » : d'abord les labs de la section Labs, puis ceux des formations.
  const labs = [
    ...labsDomaine.tous(app).filter((l) => ['en_cours', 'a_faire'].includes(l.statut)).map(labsDomaine.decrire),
    ...suite.filter((c) => c.type === 'lab'),
  ];
  const autreLab = catalogue.prochaineActivite(app, { type: 'lab' });
  let curseur = 0;
  const jours = [];
  const installe = app.params().installeLe ? isoDate(app.params().installeLe) : null;
  for (let i = 0; i < 7; i++) {
    const date = addDays(debut, i);
    const prevu = jourPlanifie(app, date);
    const fait = realise(app, date);
    let statut;
    if (installe && date < installe && !fait.sessions) statut = 'avant';
    else if (prevu.pause) statut = 'pause';
    else if (prevu.repos) statut = fait.minutes ? 'fait' : 'repos';
    else if (date < aujourd) statut = fait.minutes >= prevu.dureeMin * 0.8 ? 'fait' : fait.minutes > 0 ? 'partiel' : 'manque';
    else if (date === aujourd) statut = fait.minutes >= prevu.dureeMin * 0.8 && fait.minutes > 0 ? 'fait' : 'aujourdhui';
    else statut = 'a_venir';

    let contenu = [];
    let cible = null;
    if (!prevu.repos && date >= aujourd && statut !== 'fait') {
      cible = cibleSpeciale(prevu.type);
      if (!cible) {
        if (prevu.type === 'laboratoire' && (labs[0] || autreLab)) {
          contenu = [labs.shift() || autreLab];
        } else {
          // Remplit la durée du jour avec les chapitres suivants du parcours (au moins un).
          let reste = prevu.dureeMin;
          while (curseur < suite.length && (contenu.length === 0 || reste >= Math.min(10, suite[curseur].dureeMin))) {
            const c = suite[curseur++];
            contenu.push(c);
            reste -= c.dureeMin;
            if (reste <= 0) break;
          }
        }
      }
    }
    jours.push({
      ...prevu,
      statut,
      realiseMin: fait.minutes,
      sessions: fait.sessions,
      contenu: contenu.map((c) => ({ formationId: c.formationId, chapitreId: c.chapitreId, labId: c.labId || null, titre: c.titre, formation: c.formation, dureeMin: c.dureeMin, type: c.type })),
      cible,
      note: statut === 'manque' ? 'Non réalisée : rien à rattraper, le contenu reste disponible pour la suite.' : '',
    });
  }
  const totalPrevu = jours.reduce((s, j) => s + j.dureeMin, 0);
  const totalRealise = jours.reduce((s, j) => s + j.realiseMin, 0);
  const manques = jours.filter((j) => j.statut === 'manque').length;
  return {
    debut,
    fin: addDays(debut, 6),
    jours,
    totalPrevuMin: totalPrevu,
    totalPrevu: fmtDuree(totalPrevu),
    totalRealiseMin: totalRealise,
    totalRealise: fmtDuree(totalRealise),
    message: manques
      ? `${manques} session(s) non réalisée(s) cette semaine. Rien n’est reporté sur les jours suivants : le planning repart de votre progression réelle.`
      : '',
  };
}

function modifierModele(app, modele) {
  assert(Array.isArray(modele), err.badRequest('Semaine type invalide.'));
  const p = app.params().planning;
  p.modele = [0, 1, 2, 3, 4, 5, 6].map((jour) => {
    const m = modele.find((x) => Number(x.jour) === jour) || {};
    const type = TYPES_PLANNING[m.type] ? m.type : 'formation';
    const heure = m.heure && minutesDe(m.heure) !== null ? m.heure : '';
    return { jour, type, dureeMin: Math.max(0, Math.round(Number(m.dureeMin) || 0)), heure, repos: !!m.repos };
  });
  app.store.changed();
  return p.modele;
}

function modifierContraintes(app, contraintes) {
  const p = app.params().planning;
  p.contraintes = (contraintes || []).filter((c) => minutesDe(c.debut) !== null && minutesDe(c.fin) !== null).map((c) => ({
    jour: Number(c.jour), debut: c.debut, fin: c.fin, libelle: String(c.libelle || 'Travail').trim(),
  }));
  app.store.changed();
  return p.contraintes;
}

/** Modification manuelle d'un jour précis (ou retour au modèle si `null`). */
function modifierJour(app, date, d) {
  assert(/^\d{4}-\d{2}-\d{2}$/.test(date), err.badRequest('Date invalide.'));
  const p = app.params().planning;
  p.exceptions = p.exceptions || {};
  if (d === null || d.reinitialiser) delete p.exceptions[date];
  else {
    const e = {};
    if (d.repos !== undefined) e.repos = !!d.repos;
    if (d.type !== undefined && TYPES_PLANNING[d.type]) e.type = d.type;
    if (d.dureeMin !== undefined) e.dureeMin = Math.max(0, Math.round(Number(d.dureeMin) || 0));
    if (d.heure !== undefined) e.heure = minutesDe(d.heure) !== null ? d.heure : '';
    p.exceptions[date] = { ...(p.exceptions[date] || {}), ...e };
  }
  app.store.changed();
  return jourPlanifie(app, date);
}

/** Allège les prochains jours (SF17 : révision du planning après une interruption). */
function alleger(app, { jours = 7, facteur = 0.5 } = {}) {
  const aujourd = app.aujourdhui();
  const p = app.params().planning;
  p.exceptions = p.exceptions || {};
  const modifies = [];
  for (let i = 0; i < jours; i++) {
    const date = addDays(aujourd, i);
    const prevu = jourPlanifie(app, date);
    if (prevu.repos) continue;
    const duree = Math.max(5, Math.round((prevu.dureeMin * facteur) / 5) * 5);
    p.exceptions[date] = { ...(p.exceptions[date] || {}), dureeMin: duree, allege: true };
    modifies.push({ date, avant: prevu.dureeMin, apres: duree });
  }
  app.store.changed();
  return modifies;
}

function retablir(app) {
  const p = app.params().planning;
  for (const [date, e] of Object.entries(p.exceptions || {})) if (e.allege && date >= app.aujourdhui()) delete p.exceptions[date];
  app.store.changed();
}

/** Congés et pauses choisies : suspendent les rappels et l'anti-abandon. */
function ajouterPause(app, { debut, fin, motif }) {
  assert(/^\d{4}-\d{2}-\d{2}$/.test(debut || '') && /^\d{4}-\d{2}-\d{2}$/.test(fin || ''), err.badRequest('Dates de pause invalides.'));
  assert(debut <= fin, err.badRequest('La fin de la pause doit suivre son début.'));
  const p = app.params();
  p.pauses = [...(p.pauses || []), { id: `pau_${Date.now().toString(36)}`, debut, fin, motif: String(motif || 'Pause').trim() }];
  app.store.changed();
  return p.pauses;
}

function supprimerPause(app, id) {
  const p = app.params();
  p.pauses = (p.pauses || []).filter((x) => x.id !== id);
  app.store.changed();
  return p.pauses;
}

module.exports = { jourPlanifie, realise, semaine, modifierModele, modifierContraintes, modifierJour, alleger, retablir, ajouterPause, supprimerPause, enPause };
