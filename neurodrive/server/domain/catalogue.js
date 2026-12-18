'use strict';
/**
 * SF02 — Catalogue de formations : formations, chapitres, ressources, position de reprise,
 * redondances entre formateurs et parcours principal.
 */
const { err, assert, id: nouvelId, isBlank, uniq, normalize, parsePosition, fmtPosition } = require('../core/util');
const { TYPES_CHAPITRE } = require('./referentiel');
const points = require('./points');

const STATUTS = ['a_faire', 'en_cours', 'termine', 'ignore'];
const ROLES = ['principal', 'complement', 'reserve'];
const ORDRE_ROLE = { principal: 0, complement: 1, reserve: 2 };

function formations(app) {
  return app.store.all('formations').slice().sort((a, b) => (ORDRE_ROLE[a.role] ?? 3) - (ORDRE_ROLE[b.role] ?? 3) || (a.ordre || 0) - (b.ordre || 0));
}

function getFormation(app, id) {
  const f = app.store.get('formations', id);
  assert(f, err.notFound('Formation introuvable.'));
  return f;
}

function getChapitre(f, cid) {
  const c = (f.chapitres || []).find((x) => x.id === cid);
  assert(c, err.notFound('Chapitre introuvable.'));
  return c;
}

function trouverChapitre(app, cid) {
  for (const f of app.store.all('formations')) {
    const c = (f.chapitres || []).find((x) => x.id === cid);
    if (c) return { formation: f, chapitre: c };
  }
  return null;
}

function statsFormation(f) {
  const ch = (f.chapitres || []).filter((c) => c.statut !== 'ignore');
  const total = ch.reduce((s, c) => s + (c.dureeMin || 0), 0);
  const faites = ch.filter((c) => c.statut === 'termine').reduce((s, c) => s + (c.dureeMin || 0), 0);
  return {
    chapitres: ch.length,
    termines: ch.filter((c) => c.statut === 'termine').length,
    minutesTotal: total,
    minutesFaites: faites,
    progression: total ? Math.round((faites / total) * 100) : 0,
  };
}

function resume(f) {
  return { id: f.id, titre: f.titre, formateur: f.formateur, plateforme: f.plateforme, role: f.role, certification: f.certification, ...statsFormation(f) };
}

function lister(app) {
  return formations(app).map((f) => ({ ...resume(f), url: f.url, reprise: f.reprise || null, bureauVirtuel: f.bureauVirtuel || null }));
}

function detail(app, id) {
  const f = getFormation(app, id);
  return { ...f, stats: statsFormation(f), chapitres: (f.chapitres || []).slice().sort((a, b) => a.ordre - b.ordre) };
}

function nettoyerRessources(liste) {
  return (Array.isArray(liste) ? liste : []).filter((r) => r && !isBlank(r.cible)).map((r) => ({
    id: r.id || nouvelId('res_'),
    type: ['lien', 'dossier', 'fichier', 'onenote'].includes(r.type) ? r.type : 'lien',
    libelle: String(r.libelle || r.cible).trim(),
    cible: String(r.cible).trim(),
    auto: r.auto !== false,
  }));
}

function normaliserBureau(b) {
  if (!b || (isBlank(b.numero) && isBlank(b.nom))) return null;
  const numero = Number(b.numero);
  return { numero: Number.isInteger(numero) && numero > 0 ? numero : null, nom: String(b.nom || '').trim() };
}

/**
 * Lien (URL) de la formation : vide, ou adresse web http(s). « udemy.com/course/x » devient
 * « https://udemy.com/course/x ».
 */
function normaliserUrl(brute, quoi = 'de la formation', exemple = 'https://www.udemy.com/course/…') {
  let u = String(brute || '').trim();
  if (!u) return '';
  if (!/^[a-z][a-z0-9+.-]*:/i.test(u) && /^(www\.)?[a-z0-9-]+(\.[a-z0-9-]+)+([/?#]\S*)?$/i.test(u)) u = `https://${u}`;
  let ok = false;
  try { const p = new URL(u); ok = (p.protocol === 'https:' || p.protocol === 'http:') && !!p.hostname && !/\s/.test(u); } catch { ok = false; }
  assert(ok, err.badRequest(`Lien ${quoi} invalide : saisissez une adresse web, par exemple ${exemple}`));
  return u;
}

function creerFormation(app, d) {
  assert(!isBlank(d.titre), err.badRequest('Le titre de la formation est obligatoire.'));
  const ordre = Math.max(0, ...app.store.all('formations').map((f) => f.ordre || 0)) + 1;
  return app.store.insert('formations', {
    id: nouvelId('for_'),
    titre: d.titre.trim(),
    formateur: (d.formateur || '').trim(),
    plateforme: (d.plateforme || '').trim(),
    certification: (d.certification || '').trim(),
    url: normaliserUrl(d.url),
    role: ROLES.includes(d.role) ? d.role : 'complement',
    ordre,
    bureauVirtuel: normaliserBureau(d.bureauVirtuel),
    onenote: (d.onenote || '').trim(),
    ressources: nettoyerRessources(d.ressources),
    notes: d.notes || '',
    chapitres: [],
    reprise: null,
  });
}

function modifierFormation(app, id, d) {
  const f = getFormation(app, id);
  const patch = {};
  for (const k of ['titre', 'formateur', 'plateforme', 'certification', 'onenote', 'notes']) if (d[k] !== undefined) patch[k] = String(d[k] || '').trim();
  if (d.url !== undefined) patch.url = normaliserUrl(d.url);
  if (patch.titre === '') throw err.badRequest('Le titre de la formation est obligatoire.');
  if (d.role !== undefined) {
    assert(ROLES.includes(d.role), err.badRequest('Rôle inconnu.'));
    patch.role = d.role;
  }
  if (d.ordre !== undefined) patch.ordre = Number(d.ordre) || 0;
  if (d.bureauVirtuel !== undefined) patch.bureauVirtuel = normaliserBureau(d.bureauVirtuel);
  if (d.ressources !== undefined) patch.ressources = nettoyerRessources(d.ressources);
  return app.store.update('formations', f.id, patch);
}

function supprimerFormation(app, id) {
  getFormation(app, id);
  app.store.remove('formations', id);
  for (const o of app.store.all('objectifs')) if ((o.formationIds || []).includes(id)) o.formationIds = o.formationIds.filter((x) => x !== id);
  for (const l of app.store.all('labs')) if (l.formationId === id) l.formationId = null;
  app.store.changed();
}

function donneesChapitre(d) {
  const out = {};
  if (d.titre !== undefined) out.titre = String(d.titre).trim();
  if (d.type !== undefined) {
    assert(TYPES_CHAPITRE[d.type], err.badRequest('Type de chapitre inconnu.'));
    out.type = d.type;
  }
  if (d.dureeMin !== undefined) out.dureeMin = Math.max(0, Math.round(Number(d.dureeMin) || 0));
  if (d.lien !== undefined) out.lien = String(d.lien || '').trim();
  if (d.fichierVideo !== undefined) out.fichierVideo = String(d.fichierVideo || '').trim();
  if (d.services !== undefined) out.services = uniq((Array.isArray(d.services) ? d.services : String(d.services).split(',')).map((s) => normalize(s).replace(/\s+/g, '-')));
  if (d.notes !== undefined) out.notes = String(d.notes || '');
  if (d.exercices !== undefined) out.exercices = String(d.exercices || '');
  if (d.positionSec !== undefined) out.positionSec = parsePosition(d.positionSec) || 0;
  return out;
}

function ajouterChapitre(app, fid, d) {
  const f = getFormation(app, fid);
  const c = { id: nouvelId('cha_'), ordre: Math.max(0, ...(f.chapitres || []).map((x) => x.ordre || 0)) + 1, titre: '', type: 'video', dureeMin: 10, lien: '', fichierVideo: '', services: [], statut: 'a_faire', termineLe: null, positionSec: 0, notes: '', exercices: '', ...donneesChapitre(d) };
  assert(!isBlank(c.titre), err.badRequest('Le titre du chapitre est obligatoire.'));
  f.chapitres = [...(f.chapitres || []), c];
  app.store.changed();
  return c;
}

function modifierChapitre(app, fid, cid, d) {
  const f = getFormation(app, fid);
  const c = getChapitre(f, cid);
  const patch = donneesChapitre(d);
  if (patch.titre === '') throw err.badRequest('Le titre du chapitre est obligatoire.');
  Object.assign(c, patch);
  if (d.statut !== undefined && d.statut !== c.statut) changerStatut(app, fid, cid, d.statut, d);
  app.store.changed();
  return c;
}

function supprimerChapitre(app, fid, cid) {
  const f = getFormation(app, fid);
  getChapitre(f, cid);
  f.chapitres = f.chapitres.filter((c) => c.id !== cid);
  if (f.reprise && f.reprise.chapitreId === cid) f.reprise = null;
  app.store.changed();
}

function deplacerChapitre(app, fid, cid, sens) {
  const f = getFormation(app, fid);
  const liste = f.chapitres.slice().sort((a, b) => a.ordre - b.ordre);
  const i = liste.findIndex((c) => c.id === cid);
  assert(i >= 0, err.notFound('Chapitre introuvable.'));
  const j = sens === 'haut' ? i - 1 : i + 1;
  if (j < 0 || j >= liste.length) return;
  [liste[i].ordre, liste[j].ordre] = [liste[j].ordre, liste[i].ordre];
  app.store.changed();
}

/**
 * Change le statut d'un chapitre. Un chapitre terminé rapporte ses points une seule fois ;
 * revenir en arrière ne retire jamais de points.
 */
function changerStatut(app, fid, cid, statut, d = {}) {
  assert(STATUTS.includes(statut), err.badRequest('Statut inconnu.'));
  const f = getFormation(app, fid);
  const c = getChapitre(f, cid);
  const avant = c.statut;
  c.statut = statut;
  if (statut === 'termine') {
    c.termineLe = c.termineLe || app.maintenant().toISOString();
    if (d.score !== undefined && d.score !== null && d.score !== '') c.score = Math.max(0, Math.min(100, Number(d.score) || 0));
    const type = TYPES_CHAPITRE[c.type] || TYPES_CHAPITRE.video;
    points.attribuer(app, type.points, `${f.titre} — ${c.titre}`, `chapitre:${c.id}`);
    if (f.reprise && f.reprise.chapitreId === c.id) f.reprise = null;
    require('./cartographie').surChapitreTermine(app, c);
  } else if (statut !== 'termine') {
    c.termineLe = null;
  }
  if (statut === 'en_cours' && avant !== 'en_cours') f.reprise = { chapitreId: c.id, positionSec: c.positionSec || 0, note: (f.reprise && f.reprise.chapitreId === c.id && f.reprise.note) || '', date: app.maintenant().toISOString() };
  app.store.changed();
  return c;
}

/** Enregistre le point d'arrêt (position vidéo, note) d'un chapitre. */
function enregistrerReprise(app, fid, cid, { positionSec, note }) {
  const f = getFormation(app, fid);
  const c = getChapitre(f, cid);
  const pos = parsePosition(positionSec);
  if (pos !== null) c.positionSec = pos;
  if (c.statut === 'a_faire') c.statut = 'en_cours';
  f.reprise = { chapitreId: c.id, positionSec: c.positionSec || 0, note: note !== undefined ? String(note) : ((f.reprise && f.reprise.note) || ''), date: app.maintenant().toISOString() };
  app.store.changed();
  return f.reprise;
}

/** Chapitres du parcours principal, dans l'ordre. */
function parcours(app) {
  const fs = formations(app);
  const principales = fs.filter((f) => f.role === 'principal');
  const base = principales.length ? principales : fs.slice(0, 1);
  const out = [];
  for (const f of base) {
    for (const c of (f.chapitres || []).slice().sort((a, b) => a.ordre - b.ordre)) out.push({ formation: f, chapitre: c });
  }
  return out;
}

function decrire(f, c) {
  return {
    formationId: f.id,
    formation: f.titre,
    formateur: f.formateur,
    plateforme: f.plateforme,
    chapitreId: c.id,
    titre: c.titre,
    type: c.type,
    typeLibelle: (TYPES_CHAPITRE[c.type] || {}).libelle || c.type,
    dureeMin: c.dureeMin || 0,
    positionSec: c.positionSec || 0,
    position: c.positionSec ? fmtPosition(c.positionSec) : null,
    services: c.services || [],
    lien: c.lien || f.url || '',
    fichierVideo: c.fichierVideo || '',
    noteReprise: f.reprise && f.reprise.chapitreId === c.id ? f.reprise.note : '',
  };
}

/**
 * Prochaine activité : le chapitre en cours de la formation principale (point de reprise),
 * sinon le premier chapitre non terminé du parcours.
 */
function prochaineActivite(app, { type } = {}) {
  const liste = parcours(app).filter(({ chapitre }) => ['a_faire', 'en_cours'].includes(chapitre.statut));
  if (type) {
    const parType = [...liste, ...autresChapitres(app)].find(({ chapitre }) => chapitre.type === type);
    if (parType) return decrire(parType.formation, parType.chapitre);
  }
  if (!liste.length) {
    const autre = autresChapitres(app)[0];
    return autre ? decrire(autre.formation, autre.chapitre) : null;
  }
  const enCours = liste.find(({ formation, chapitre }) => formation.reprise && formation.reprise.chapitreId === chapitre.id)
    || liste.find(({ chapitre }) => chapitre.statut === 'en_cours');
  const choix = enCours || liste[0];
  return decrire(choix.formation, choix.chapitre);
}

function autresChapitres(app) {
  const out = [];
  for (const f of formations(app).filter((x) => x.role !== 'principal')) {
    for (const c of (f.chapitres || []).slice().sort((a, b) => a.ordre - b.ordre)) if (['a_faire', 'en_cours'].includes(c.statut)) out.push({ formation: f, chapitre: c });
  }
  return out;
}

/** Chapitres suivants du parcours (pour remplir le planning). */
function suiteParcours(app, n = 20) {
  return parcours(app).filter(({ chapitre }) => ['a_faire', 'en_cours'].includes(chapitre.statut)).slice(0, n).map(({ formation, chapitre }) => decrire(formation, chapitre));
}

/**
 * Redondances : services traités par plusieurs formations. Le chapitre de la formation principale
 * (ou à défaut le premier terminé) sert de référence ; les autres deviennent facultatifs.
 */
function redondances(app) {
  const services = new Map();
  const nomsServices = Object.fromEntries(app.store.all('services').map((s) => [s.id, s.nom]));
  for (const f of formations(app)) {
    for (const c of f.chapitres || []) {
      if (c.statut === 'ignore' || c.type === 'examen') continue;
      for (const s of c.services || []) {
        if (!services.has(s)) services.set(s, []);
        services.get(s).push({ formationId: f.id, formation: f.titre, formateur: f.formateur, role: f.role, chapitreId: c.id, chapitre: c.titre, type: c.type, statut: c.statut, dureeMin: c.dureeMin || 0 });
      }
    }
  }
  const out = [];
  for (const [service, liste] of services) {
    const nbFormations = new Set(liste.map((x) => x.formationId)).size;
    if (nbFormations < 2) continue;
    const reference = liste.find((x) => x.role === 'principal' && x.type !== 'lab') || liste.find((x) => x.statut === 'termine') || liste[0];
    const facultatifs = liste.filter((x) => x !== reference && x.type === reference.type);
    const complementaires = liste.filter((x) => x !== reference && x.type !== reference.type);
    out.push({
      service, nom: nomsServices[service] || service, reference, facultatifs, complementaires,
      minutesEconomisables: facultatifs.filter((x) => x.statut !== 'termine').reduce((s, x) => s + x.dureeMin, 0),
    });
  }
  return out.sort((a, b) => b.minutesEconomisables - a.minutesEconomisables);
}

/**
 * Propose un parcours pour une certification : la formation vidéo la plus couvrante devient principale,
 * celles qui apportent des laboratoires ou des examens blancs deviennent des compléments, les autres une réserve.
 */
function proposerParcours(app, certification) {
  const cible = normalize(certification || '');
  const candidates = app.store.all('formations').filter((f) => !cible || normalize(f.certification).includes(cible));
  const evaluer = (f) => {
    const ch = f.chapitres || [];
    const services = new Set(ch.flatMap((c) => c.services || []));
    const video = ch.filter((c) => ['video', 'lecture'].includes(c.type)).reduce((s, c) => s + (c.dureeMin || 0), 0);
    return { f, couverture: services.size, video, labs: ch.filter((c) => c.type === 'lab').length, examens: ch.filter((c) => c.type === 'examen').length };
  };
  const notes = candidates.map(evaluer).sort((a, b) => b.couverture - a.couverture || b.video - a.video);
  const principal = notes.find((n) => n.video > 0) || notes[0];
  const proposition = notes.map((n) => {
    let role = 'reserve';
    let raison = 'Contenu déjà couvert par la formation principale : à garder en réserve.';
    if (n === principal) { role = 'principal'; raison = `Couvre le plus de services (${n.couverture}) avec ${Math.round(n.video / 60)} h de cours.`; }
    else if (n.labs) { role = 'complement'; raison = `Apporte ${n.labs} laboratoire(s) pratique(s).`; }
    else if (n.examens) { role = 'complement'; raison = `Apporte ${n.examens} examen(s) blanc(s).`; }
    return { formationId: n.f.id, titre: n.f.titre, formateur: n.f.formateur, roleActuel: n.f.role, role, raison };
  });
  return { certification: certification || '', proposition };
}

function appliquerParcours(app, proposition) {
  for (const p of proposition || []) {
    const f = app.store.get('formations', p.formationId);
    if (f && ROLES.includes(p.role)) f.role = p.role;
  }
  app.store.changed();
  return lister(app);
}

module.exports = {
  STATUTS, formations, getFormation, trouverChapitre, statsFormation, lister, detail, creerFormation, modifierFormation, supprimerFormation,
  ajouterChapitre, modifierChapitre, supprimerChapitre, deplacerChapitre, changerStatut, enregistrerReprise,
  parcours, prochaineActivite, suiteParcours, redondances, proposerParcours, appliquerParcours, decrire, resume,
  normaliserUrl, normaliserBureau, nettoyerRessources,
};
