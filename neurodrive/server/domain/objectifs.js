'use strict';
/**
 * SF01 — Objectifs et ambitions : hiérarchie (vision → certification → compétence → semaine → jour),
 * bénéfices personnels, échéances, prérequis, priorités, critères de réussite, rappel du sens de l'effort.
 */
const { err, assert, id: nouvelId, isBlank, choixStable, diffDays } = require('../core/util');
const catalogue = require('./catalogue');

const NIVEAUX = {
  vision: 'Ambition',
  certification: 'Certification',
  competence: 'Compétence',
  semaine: 'Objectif de la semaine',
  jour: 'Objectif du jour',
};

function getObjectif(app, id) {
  const o = app.store.get('objectifs', id);
  assert(o, err.notFound('Objectif introuvable.'));
  return o;
}

/** Avancement : formations liées (minutes terminées / prévues), sinon moyenne des sous-objectifs, sinon saisie manuelle. */
function avancement(app, o, vus = new Set()) {
  if (o.statut === 'atteint') return 100;
  if (vus.has(o.id)) return 0;
  vus.add(o.id);
  const fs = (o.formationIds || []).map((id) => app.store.get('formations', id)).filter(Boolean);
  const principales = fs.filter((f) => f.role === 'principal');
  const base = principales.length ? principales : fs;
  if (base.length) {
    let total = 0;
    let fait = 0;
    for (const f of base) {
      const s = catalogue.statsFormation(f);
      total += s.minutesTotal;
      fait += s.minutesFaites;
    }
    return total ? Math.round((fait / total) * 100) : 0;
  }
  const enfants = app.store.all('objectifs').filter((x) => x.parentId === o.id);
  if (enfants.length) return Math.round(enfants.reduce((s, e) => s + avancement(app, e, vus), 0) / enfants.length);
  return Math.max(0, Math.min(100, Number(o.avancementManuel) || 0));
}

function enrichir(app, o) {
  const aujourd = app.aujourdhui();
  return {
    ...o,
    niveauLibelle: NIVEAUX[o.niveau] || o.niveau,
    avancement: avancement(app, o),
    joursRestants: o.echeance ? diffDays(aujourd, o.echeance) : null,
  };
}

function lister(app) {
  const tous = app.store.all('objectifs').map((o) => enrichir(app, o));
  const parParent = (pid) => tous.filter((o) => (o.parentId || null) === pid).sort((a, b) => (a.priorite || 2) - (b.priorite || 2) || String(a.echeance || '9').localeCompare(String(b.echeance || '9')));
  const arbre = (pid) => parParent(pid).map((o) => ({ ...o, enfants: arbre(o.id) }));
  const racines = arbre(null);
  // Objectifs dont le parent a disparu : rattachés à la racine
  const ids = new Set(tous.map((o) => o.id));
  for (const o of tous) if (o.parentId && !ids.has(o.parentId)) racines.push({ ...o, enfants: arbre(o.id) });
  return { niveaux: NIVEAUX, arbre: racines, liste: tous };
}

function nettoyer(d) {
  const out = {};
  for (const k of ['titre', 'benefices', 'criteres', 'echeance', 'notes']) if (d[k] !== undefined) out[k] = String(d[k] || '').trim();
  if (d.niveau !== undefined) {
    assert(NIVEAUX[d.niveau], err.badRequest('Niveau d’objectif inconnu.'));
    out.niveau = d.niveau;
  }
  if (d.parentId !== undefined) out.parentId = d.parentId || null;
  if (d.priorite !== undefined) out.priorite = [1, 2, 3].includes(Number(d.priorite)) ? Number(d.priorite) : 2;
  if (d.prerequis !== undefined) out.prerequis = (Array.isArray(d.prerequis) ? d.prerequis : String(d.prerequis).split('\n')).map((x) => String(x).trim()).filter(Boolean);
  if (d.formationIds !== undefined) out.formationIds = (d.formationIds || []).filter(Boolean);
  if (d.statut !== undefined) out.statut = ['actif', 'atteint', 'en_pause'].includes(d.statut) ? d.statut : 'actif';
  if (d.avancementManuel !== undefined) out.avancementManuel = Math.max(0, Math.min(100, Number(d.avancementManuel) || 0));
  if (d.volumeEstimeH !== undefined) out.volumeEstimeH = d.volumeEstimeH === '' || d.volumeEstimeH === null ? null : Math.max(0, Number(d.volumeEstimeH) || 0);
  if (d.principal !== undefined) out.principal = !!d.principal;
  return out;
}

function creer(app, d) {
  const o = { id: nouvelId('obj_'), niveau: 'competence', parentId: null, priorite: 2, prerequis: [], formationIds: [], statut: 'actif', principal: false, benefices: '', criteres: '', echeance: '', ...nettoyer(d) };
  assert(!isBlank(o.titre), err.badRequest('Le titre de l’objectif est obligatoire.'));
  if (o.parentId) getObjectif(app, o.parentId);
  if (o.principal) for (const x of app.store.all('objectifs')) x.principal = false;
  return app.store.insert('objectifs', o);
}

function modifier(app, id, d) {
  const o = getObjectif(app, id);
  const patch = nettoyer(d);
  if (patch.titre === '') throw err.badRequest('Le titre de l’objectif est obligatoire.');
  if (patch.parentId) {
    assert(patch.parentId !== id, err.badRequest('Un objectif ne peut pas être son propre parent.'));
    let p = getObjectif(app, patch.parentId);
    while (p && p.parentId) {
      assert(p.parentId !== id, err.badRequest('Cette hiérarchie créerait une boucle.'));
      p = app.store.get('objectifs', p.parentId);
    }
  }
  if (patch.principal) for (const x of app.store.all('objectifs')) x.principal = false;
  const avant = o.statut;
  app.store.update('objectifs', id, patch);
  if (patch.statut === 'atteint' && avant !== 'atteint' && o.niveau === 'certification') {
    require('./points').attribuer(app, 'certification', o.titre, `certification:${o.id}`);
  }
  return enrichir(app, o);
}

function supprimer(app, id) {
  const o = getObjectif(app, id);
  for (const e of app.store.all('objectifs')) if (e.parentId === id) e.parentId = o.parentId || null;
  app.store.remove('objectifs', id);
}

/** Objectif principal : celui marqué comme tel, sinon la certification active prioritaire. */
function principal(app) {
  const actifs = app.store.all('objectifs').filter((o) => o.statut !== 'atteint');
  const o = actifs.find((x) => x.principal)
    || actifs.filter((x) => x.niveau === 'certification').sort((a, b) => (a.priorite || 2) - (b.priorite || 2))[0]
    || actifs[0];
  return o ? enrichir(app, o) : null;
}

/** Chaîne de sens : l'objectif principal et ses ancêtres (ambition), avec leurs bénéfices. */
function chaineDeSens(app, o) {
  const out = [];
  let x = o ? app.store.get('objectifs', o.id) : null;
  const vus = new Set();
  while (x && !vus.has(x.id)) {
    vus.add(x.id);
    out.unshift({ titre: x.titre, niveau: NIVEAUX[x.niveau], benefices: x.benefices || '' });
    x = x.parentId ? app.store.get('objectifs', x.parentId) : null;
  }
  return out;
}

/** Rappel du sens de l'effort, stable pour la journée. */
function rappelSens(app) {
  const o = principal(app);
  if (!o) return null;
  const chaine = chaineDeSens(app, o);
  const avecBenefices = chaine.filter((c) => c.benefices);
  const choix = choixStable(avecBenefices.length ? avecBenefices : chaine, app.aujourdhui());
  return {
    objectif: o.titre,
    ambition: chaine[0] ? chaine[0].titre : o.titre,
    benefice: choix && choix.benefices ? choix.benefices.split('\n')[0] : '',
    chaine,
  };
}

module.exports = { NIVEAUX, lister, creer, modifier, supprimer, principal, rappelSens, avancement, chaineDeSens };
