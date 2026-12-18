'use strict';
/**
 * Labs : laboratoires pratiques suivis à part des formations (AWS Skill Builder, Workshops,
 * Cantrill, Whizlabs, compte AWS de test…). Chaque lab a son lien, sa plateforme, sa durée,
 * les services AWS pratiqués, son environnement (bac à sable fourni ou compte personnel) et
 * les ressources à supprimer après coup.
 *
 * Un lab se lance dans une session Focus comme un chapitre : ouverture automatique du lien,
 * des ressources et du bureau virtuel ; une fois terminé, il rapporte les points « laboratoire »
 * et fait monter la dimension « Laboratoires » des services pratiqués.
 */
const { err, assert, id: nouvelId, isBlank, uniq, normalize } = require('../core/util');
const { TYPES_CHAPITRE } = require('./referentiel');
const catalogue = require('./catalogue');
const points = require('./points');

const STATUTS = ['a_faire', 'en_cours', 'termine', 'ignore'];
const NIVEAUX = { debutant: 'Débutant', intermediaire: 'Intermédiaire', avance: 'Avancé' };
const ENVIRONNEMENTS = {
  sandbox: 'Bac à sable fourni par la plateforme',
  compte: 'Mon compte AWS (ressources facturables)',
  local: 'Sur mon poste (sans compte AWS)',
};
const ORDRE_STATUT = { en_cours: 0, a_faire: 1, termine: 2, ignore: 3 };
const LIEN_EXEMPLE = 'https://catalog.workshops.aws/…';

function tous(app) {
  return app.store.all('labs').slice().sort((a, b) => (ORDRE_STATUT[a.statut] ?? 4) - (ORDRE_STATUT[b.statut] ?? 4) || (a.ordre || 0) - (b.ordre || 0));
}

function getLab(app, id) {
  const l = app.store.get('labs', id);
  assert(l, err.notFound('Lab introuvable.'));
  return l;
}

/**
 * Services AWS saisis librement (« S3, Amazon EFS, transit gateway ») : rattachés aux services de la
 * cartographie par identifiant, nom ou alias ; un nom inconnu est gardé tel quel.
 */
function resoudreServices(app, brut) {
  const liste = (Array.isArray(brut) ? brut : String(brut || '').split(/[,;\n]/)).map((s) => String(s).trim()).filter(Boolean);
  const services = app.store.all('services');
  return uniq(liste.map((saisie) => {
    const n = normalize(saisie);
    const tiret = n.replace(/\s+/g, '-');
    const s = services.find((x) => x.id === tiret || x.id === n)
      || services.find((x) => normalize(x.nom) === n || normalize(x.nom).replace(/^(amazon|aws) /, '') === n.replace(/^(amazon|aws) /, ''))
      || services.find((x) => (x.alias || []).includes(n));
    return s ? s.id : tiret;
  }));
}

function texte(v) {
  return String(v === undefined || v === null ? '' : v).trim();
}

function donneesLab(app, d) {
  const out = {};
  for (const k of ['titre', 'plateforme', 'formateur', 'certification', 'onenote', 'cout']) if (d[k] !== undefined) out[k] = texte(d[k]);
  for (const k of ['notes', 'nettoyage', 'description']) if (d[k] !== undefined) out[k] = String(d[k] || '');
  if (d.url !== undefined) out.url = catalogue.normaliserUrl(d.url, 'du lab', LIEN_EXEMPLE);
  if (d.dureeMin !== undefined) out.dureeMin = Math.max(0, Math.min(24 * 60, Math.round(Number(d.dureeMin) || 0)));
  if (d.niveau !== undefined) {
    assert(d.niveau === '' || d.niveau === null || NIVEAUX[d.niveau], err.badRequest('Niveau inconnu.'));
    out.niveau = d.niveau || '';
  }
  if (d.environnement !== undefined) {
    assert(d.environnement === '' || d.environnement === null || ENVIRONNEMENTS[d.environnement], err.badRequest('Environnement inconnu.'));
    out.environnement = d.environnement || '';
  }
  if (d.services !== undefined) out.services = resoudreServices(app, d.services);
  if (d.formationId !== undefined) {
    if (d.formationId) assert(app.store.get('formations', d.formationId), err.badRequest('Formation liée introuvable.'));
    out.formationId = d.formationId || null;
  }
  if (d.bureauVirtuel !== undefined) out.bureauVirtuel = catalogue.normaliserBureau(d.bureauVirtuel);
  if (d.ressources !== undefined) out.ressources = catalogue.nettoyerRessources(d.ressources);
  return out;
}

function creer(app, d = {}) {
  assert(!isBlank(d.titre), err.badRequest('Le titre du lab est obligatoire.'));
  const ordre = Math.max(0, ...app.store.all('labs').map((l) => l.ordre || 0)) + 1;
  return app.store.insert('labs', {
    id: nouvelId('lab_'),
    titre: '', url: '', plateforme: '', formateur: '', certification: '', description: '',
    dureeMin: 60, niveau: '', environnement: '', cout: '', nettoyage: '', services: [], formationId: null,
    bureauVirtuel: null, onenote: '', ressources: [], notes: '',
    statut: 'a_faire', debuteLe: null, termineLe: null, reprise: null, ordre,
    ...donneesLab(app, d),
  });
}

function modifier(app, id, d = {}) {
  const l = getLab(app, id);
  const patch = donneesLab(app, d);
  if (patch.titre === '') throw err.badRequest('Le titre du lab est obligatoire.');
  if (d.ordre !== undefined) patch.ordre = Number(d.ordre) || 0;
  Object.assign(l, patch);
  if (d.statut !== undefined && d.statut !== l.statut) return changerStatut(app, id, d.statut);
  app.store.changed();
  return l;
}

function supprimer(app, id) {
  getLab(app, id);
  app.store.remove('labs', id);
}

/**
 * Change le statut d'un lab. Terminé : points « laboratoire » (une seule fois), dimension
 * « Laboratoires » des services pratiqués et, pour un lab fait dans son propre compte AWS,
 * rappel de vérification du nettoyage. Revenir en arrière ne retire jamais de points.
 */
function changerStatut(app, id, statut) {
  assert(STATUTS.includes(statut), err.badRequest('Statut inconnu.'));
  const l = getLab(app, id);
  const maintenant = app.maintenant();
  l.statut = statut;
  if (statut === 'en_cours' && !l.debuteLe) l.debuteLe = maintenant.toISOString();
  if (statut === 'termine') {
    l.termineLe = l.termineLe || maintenant.toISOString();
    l.reprise = null;
    points.attribuer(app, TYPES_CHAPITRE.lab.points, l.titre, `lab:${l.id}`);
    require('./cartographie').surChapitreTermine(app, { services: l.services || [], type: 'lab' });
    if (l.environnement === 'compte' && !l.rappelNettoyageId) {
      const r = require('./journal').creerRappel(app, {
        quand: new Date(maintenant.getTime() + 2 * 3600000),
        texte: `Lab « ${l.titre} » : vérifier que les ressources AWS sont bien supprimées${l.nettoyage ? ` (${l.nettoyage.split('\n')[0].slice(0, 120)})` : ''}`,
      });
      l.rappelNettoyageId = r.id;
    }
  } else {
    l.termineLe = null;
  }
  app.store.changed();
  return l;
}

/** Note « où j'en suis » d'un lab interrompu. */
function enregistrerReprise(app, id, { note } = {}) {
  const l = getLab(app, id);
  if (l.statut === 'a_faire') { l.statut = 'en_cours'; l.debuteLe = l.debuteLe || app.maintenant().toISOString(); }
  l.reprise = { note: String(note || ''), date: app.maintenant().toISOString() };
  app.store.changed();
  return l.reprise;
}

/** Activité Focus correspondant au lab (même forme qu'un chapitre de formation). */
function decrire(l) {
  return {
    labId: l.id,
    formationId: null,
    chapitreId: null,
    formation: l.plateforme || 'Lab',
    formateur: l.formateur || '',
    plateforme: l.plateforme || '',
    titre: l.titre,
    type: 'lab',
    typeLibelle: 'Lab',
    dureeMin: l.dureeMin || 0,
    positionSec: 0,
    position: null,
    services: l.services || [],
    lien: l.url || '',
    fichierVideo: '',
    environnement: l.environnement || '',
    nettoyage: l.nettoyage || '',
    noteReprise: (l.reprise && l.reprise.note) || '',
  };
}

/** Prochain lab à faire : celui en cours, sinon le premier à faire. */
function prochain(app) {
  const l = tous(app).find((x) => x.statut === 'en_cours') || tous(app).find((x) => x.statut === 'a_faire');
  return l ? decrire(l) : null;
}

function nomsServices(app) {
  return Object.fromEntries(app.store.all('services').map((s) => [s.id, s.nom]));
}

function resume(app, l, noms = nomsServices(app)) {
  const f = l.formationId ? app.store.get('formations', l.formationId) : null;
  return {
    ...l,
    niveauLibelle: NIVEAUX[l.niveau] || '',
    environnementLibelle: ENVIRONNEMENTS[l.environnement] || '',
    servicesNoms: (l.services || []).map((s) => ({ id: s, nom: noms[s] || s, connu: !!noms[s] })),
    formation: f ? { id: f.id, titre: f.titre } : null,
  };
}

function statistiques(app) {
  const ls = app.store.all('labs').filter((l) => l.statut !== 'ignore');
  const faits = ls.filter((l) => l.statut === 'termine');
  return {
    total: ls.length,
    termines: faits.length,
    enCours: ls.filter((l) => l.statut === 'en_cours').length,
    minutesTotal: ls.reduce((t, l) => t + (l.dureeMin || 0), 0),
    minutesFaites: faits.reduce((t, l) => t + (l.dureeMin || 0), 0),
    services: uniq(faits.flatMap((l) => l.services || [])).length,
  };
}

/** Labs inclus dans les formations (chapitres de type laboratoire), pour une vue d'ensemble. */
function labsDesFormations(app) {
  const out = [];
  for (const f of catalogue.formations(app)) {
    for (const c of (f.chapitres || []).slice().sort((a, b) => a.ordre - b.ordre)) {
      if (c.type !== 'lab' || c.statut === 'ignore') continue;
      out.push({ formationId: f.id, formation: f.titre, chapitreId: c.id, titre: c.titre, dureeMin: c.dureeMin || 0, statut: c.statut, services: c.services || [] });
    }
  }
  return out;
}

function lister(app) {
  const noms = nomsServices(app);
  return { labs: tous(app).map((l) => resume(app, l, noms)), statistiques: statistiques(app), desFormations: labsDesFormations(app) };
}

function detail(app, id) {
  const l = getLab(app, id);
  const sessions = app.store.all('sessions')
    .filter((s) => s.labId === l.id && s.etat === 'terminee')
    .sort((a, b) => String(b.debut).localeCompare(String(a.debut)))
    .map((s) => ({ id: s.id, debut: s.debut, minutes: s.minutesEffectives || 0, resultat: s.resultat, mode: s.mode, note: (s.pointArret && s.pointArret.note) || '' }));
  return { ...resume(app, l), sessions, minutesPassees: Math.round(sessions.reduce((t, s) => t + s.minutes, 0)) };
}

function referentiel() {
  return {
    statuts: STATUTS,
    niveaux: Object.entries(NIVEAUX).map(([id, libelle]) => ({ id, libelle })),
    environnements: Object.entries(ENVIRONNEMENTS).map(([id, libelle]) => ({ id, libelle })),
  };
}

module.exports = {
  STATUTS, NIVEAUX, ENVIRONNEMENTS, tous, getLab, resoudreServices, creer, modifier, supprimer, changerStatut,
  enregistrerReprise, decrire, prochain, lister, detail, statistiques, labsDesFormations, referentiel,
};
