'use strict';
/**
 * SF13 — Cartographie Cloud : suivi par service des principes, performances, haute disponibilité,
 * sécurité, quotas, connectivité privée, patterns et laboratoires. Import de fiches Markdown / PDF
 * et génération de cartes (flashcards), QCM et scénarios, marqués « à vérifier » contre la
 * documentation officielle tant que l'utilisateur ne les a pas contrôlés.
 */
const { err, assert, id: nouvelId, normalize, isBlank, choixStable, uniq } = require('../core/util');
const { DOMAINES, DIMENSIONS, NIVEAUX_DIMENSION } = require('./referentiel');
const points = require('./points');

function getService(app, id) {
  const s = app.store.get('services', id);
  assert(s, err.notFound('Service introuvable.'));
  return s;
}

function dims(s) {
  s.dimensions = s.dimensions || {};
  for (const d of DIMENSIONS) if (!s.dimensions[d.id]) s.dimensions[d.id] = { niveau: 0, note: '' };
  return s.dimensions;
}

/** Exposition (contenu consulté) et maîtrise (compétence évaluée) d'un service, en %. */
function mesures(app, s) {
  const chapitres = app.store.all('formations').flatMap((f) => (f.chapitres || []).filter((c) => c.statut !== 'ignore' && (c.services || []).includes(s.id)));
  const vus = chapitres.filter((c) => c.statut === 'termine');
  const exposition = chapitres.length ? Math.round((vus.length / chapitres.length) * 100) : 0;
  const d = dims(s);
  const demontrees = DIMENSIONS.filter((x) => d[x.id].niveau >= 3).length;
  const cartes = app.store.all('cartes').filter((c) => c.serviceId === s.id && c.revision && c.revision.historique && c.revision.historique.length);
  const retention = cartes.length ? cartes.filter((c) => c.revision.niveau >= 3).length / cartes.length : null;
  const partDims = demontrees / DIMENSIONS.length;
  const maitrise = Math.round((retention === null ? partDims : (partDims + retention) / 2) * 100);
  return { exposition, maitrise, chapitres: chapitres.length, chapitresVus: vus.length, dimensionsDemontrees: demontrees, cartesEvaluees: cartes.length };
}

function vue(app) {
  const services = app.store.all('services').map((s) => ({ ...s, dimensions: dims(s), mesures: mesures(app, s), cartes: app.store.all('cartes').filter((c) => c.serviceId === s.id).length }));
  return {
    dimensions: DIMENSIONS.map(({ id, libelle }) => ({ id, libelle })),
    niveaux: NIVEAUX_DIMENSION,
    domaines: DOMAINES.map((d) => {
      const liste = services.filter((s) => s.domaine === d.id).sort((a, b) => a.nom.localeCompare(b.nom));
      const moy = (k) => (liste.length ? Math.round(liste.reduce((t, s) => t + s.mesures[k], 0) / liste.length) : 0);
      return { ...d, services: liste, exposition: moy('exposition'), maitrise: moy('maitrise') };
    }),
    fiches: app.store.all('fiches').map(({ texte, ...f }) => f).reverse(),
  };
}

function creerService(app, d) {
  assert(!isBlank(d.nom), err.badRequest('Le nom du service est obligatoire.'));
  assert(DOMAINES.some((x) => x.id === d.domaine), err.badRequest('Domaine inconnu.'));
  const id = normalize(d.id || d.nom).replace(/^amazon |^aws /, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
  assert(!app.store.get('services', id), err.conflict('Ce service existe déjà.'));
  const s = { id, nom: d.nom.trim(), domaine: d.domaine, docUrl: (d.docUrl || '').trim(), alias: uniq((d.alias || []).map(normalize)), dimensions: {} };
  dims(s);
  return app.store.insert('services', s);
}

function majDimension(app, serviceId, dimension, { niveau, note }) {
  const s = getService(app, serviceId);
  assert(DIMENSIONS.some((x) => x.id === dimension), err.badRequest('Dimension inconnue.'));
  const d = dims(s)[dimension];
  if (niveau !== undefined) d.niveau = Math.max(0, Math.min(3, Number(niveau) || 0));
  if (note !== undefined) d.note = String(note || '');
  d.maj = app.maintenant().toISOString();
  verifierMaitrise(app, s);
  app.store.changed();
  return s;
}

function monter(s, dimension, niveau) {
  const d = dims(s)[dimension];
  if (d.niveau < niveau) d.niveau = niveau;
}

/** Un chapitre terminé fait progresser les services qu'il couvre. */
function surChapitreTermine(app, chapitre) {
  for (const sid of chapitre.services || []) {
    const s = app.store.get('services', sid);
    if (!s) continue;
    monter(s, 'principes', 1);
    if (chapitre.type === 'lab') { monter(s, 'laboratoires', 3); monter(s, 'patterns', 1); }
    if ((chapitre.type === 'quiz' || chapitre.type === 'examen') && Number(chapitre.score) >= 80) monter(s, 'principes', 3);
    verifierMaitrise(app, s);
  }
}

/** Une réponse juste en révision fait passer la dimension à « Compris », une carte bien ancrée à « Démontré ». */
function surRevision(app, carte, juste) {
  if (!carte.serviceId || !juste) return;
  const s = app.store.get('services', carte.serviceId);
  if (!s) return;
  const dimension = carte.dimension || 'principes';
  monter(s, dimension, 2);
  if (carte.revision && carte.revision.niveau >= 3) monter(s, dimension, 3);
  verifierMaitrise(app, s);
}

/** Service maîtrisé : au moins 6 dimensions sur 8 démontrées. */
function verifierMaitrise(app, s) {
  const d = dims(s);
  const demontrees = DIMENSIONS.filter((x) => d[x.id].niveau >= 3).length;
  if (demontrees >= 6 && !s.maitriseLe) {
    s.maitriseLe = app.maintenant().toISOString();
    points.attribuer(app, 'serviceMaitrise', s.nom, `service:${s.id}`);
  }
}

/* ------------------------------------------------------------------ Import de fiches */

function nettoyerMd(t) {
  return String(t)
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/(\*\*|__)(.*?)\1/g, '$2')
    .replace(/(^|\s)[*_]([^*_]+)[*_](?=\s|$|[.,;:])/g, '$1$2')
    .replace(/\s+/g, ' ')
    .trim();
}

/** Convertit le texte brut d'un PDF en pseudo-Markdown (titres et puces). */
function texteVersMarkdown(texte) {
  const lignes = texte.split('\n').map((l) => l.trim()).filter(Boolean);
  const out = [];
  for (let i = 0; i < lignes.length; i++) {
    const l = lignes[i];
    if (/^[•▪◦·\-–*]\s*/.test(l)) { out.push(`- ${l.replace(/^[•▪◦·\-–*]\s*/, '')}`); continue; }
    const court = l.split(/\s+/).length <= 8 && l.length <= 70;
    const titre = court && /^[\p{Lu}\d]/u.test(l) && !/[.,;:]$/.test(l) && i + 1 < lignes.length && lignes[i + 1].length > l.length;
    if (titre) out.push(`## ${l}`);
    else if (out.length && !out[out.length - 1].startsWith('#') && !/[.:!?]$/.test(out[out.length - 1])) out[out.length - 1] += ` ${l}`;
    else out.push(l);
  }
  return out.join('\n');
}

function detecterService(app, titre, texte, serviceId) {
  if (serviceId) return getService(app, serviceId);
  const services = app.store.all('services');
  const noms = (s) => uniq([s.id, normalize(s.nom), normalize(s.nom).replace(/^(amazon|aws) /, ''), ...(s.alias || [])]).filter((n) => n.length >= 2);
  const contient = (txt, n) => new RegExp(`(^|[^a-z0-9])${n.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}([^a-z0-9]|$)`).test(txt);
  const t = normalize(titre);
  const dansTitre = services.filter((s) => noms(s).some((n) => contient(t, n))).sort((a, b) => b.nom.length - a.nom.length);
  if (dansTitre.length) return dansTitre[0];
  const corps = normalize(texte);
  let meilleur = null;
  let max = 0;
  for (const s of services) {
    const n = noms(s).reduce((acc, nom) => acc + (corps.match(new RegExp(`(^|[^a-z0-9])${nom.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}([^a-z0-9]|$)`, 'g')) || []).length, 0);
    if (n > max) { max = n; meilleur = s; }
  }
  return max >= 2 ? meilleur : null;
}

function dimensionDe(titre) {
  const t = normalize(titre);
  const d = DIMENSIONS.find((x) => x.motsCles.some((m) => t.includes(m)));
  return d ? d.id : null;
}

/** Découpe un document Markdown en sections avec leurs puces et paragraphes. */
function sections(md) {
  const out = [];
  let titreDoc = '';
  let cur = { titre: '', lignes: [] };
  for (const brute of md.split(/\r?\n/)) {
    const h = /^(#{1,6})\s+(.*)$/.exec(brute.trim());
    if (h) {
      if (h[1].length === 1 && !titreDoc) { titreDoc = nettoyerMd(h[2]); continue; }
      if (cur.titre || cur.lignes.length) out.push(cur);
      cur = { titre: nettoyerMd(h[2]), lignes: [] };
    } else if (brute.trim()) cur.lignes.push(brute);
  }
  if (cur.titre || cur.lignes.length) out.push(cur);
  return { titreDoc, sections: out };
}

/** Génère cartes, QCM et scénarios à partir d'une fiche. */
function generer(app, md, service, source) {
  const { sections: secs } = sections(md);
  const cartes = [];
  const paires = [];
  const nomService = service ? service.nom : 'ce service';
  const base = (dimension) => ({
    serviceId: service ? service.id : null,
    domaine: service ? service.domaine : null,
    dimension: dimension || 'principes',
    source,
    verification: { statut: 'a_verifier', date: null, url: service ? service.docUrl : '' },
  });
  for (const sec of secs) {
    const dimension = dimensionDe(sec.titre);
    const puces = [];
    let qEnAttente = null;
    for (const l of sec.lignes) {
      const t = l.trim();
      const q = /^(?:q|question)\s*[:：]\s*(.+)$/i.exec(t);
      const r = /^(?:r|a|réponse|reponse)\s*[:：]\s*(.+)$/i.exec(t);
      if (q) { qEnAttente = nettoyerMd(q[1]); continue; }
      if (r && qEnAttente) { cartes.push({ ...base(dimension), type: 'carte', question: qEnAttente, reponse: nettoyerMd(r[1]) }); qEnAttente = null; continue; }
      const puce = /^(?:[-*+•]|\d+[.)])\s+(.*)$/.exec(t);
      if (puce) {
        const texte = puce[1];
        const def = /^\*\*(.+?)\*\*\s*[:：–—-]\s*(.+)$/.exec(texte) || /^([^:：]{2,50}?)\s*[:：]\s+(.{8,})$/.exec(texte);
        if (def) paires.push({ terme: nettoyerMd(def[1]), definition: nettoyerMd(def[2]), dimension });
        puces.push(nettoyerMd(texte));
      }
    }
    if (puces.length >= 2 && sec.titre) {
      const scenario = /pattern|scenario|scénario|cas d.usage|use case|architecture/i.test(sec.titre);
      cartes.push({
        ...base(dimension || (scenario ? 'patterns' : null)),
        type: scenario ? 'scenario' : 'carte',
        question: scenario
          ? `Scénario — ${nomService} : dans quel contexte appliquer « ${sec.titre} », et avec quels éléments d’architecture ?`
          : `${nomService} — ${sec.titre} : citez les points clés (${puces.length}).`,
        reponse: puces.map((p) => `• ${p}`).join('\n'),
      });
    }
  }
  for (const p of paires) {
    cartes.push({ ...base(p.dimension), type: 'carte', question: `${nomService} : que désigne « ${p.terme} » ?`, reponse: p.definition });
  }
  if (paires.length >= 4) {
    for (const p of paires.slice(0, 8)) {
      const autres = paires.filter((x) => x !== p).map((x) => x.terme);
      const leurres = [];
      for (let k = 0; leurres.length < 3 && k < autres.length * 3; k++) {
        const c = choixStable(autres, `${p.terme}-${k}`);
        if (!leurres.includes(c)) leurres.push(c);
      }
      const choix = [...leurres, p.terme];
      const ordre = choix.map((c) => ({ c, k: choixStable([...Array(1000).keys()], `${p.definition}-${c}`) })).sort((a, b) => a.k - b.k).map((x) => x.c);
      cartes.push({ ...base(p.dimension), type: 'qcm', question: `${nomService} — quelle notion correspond à : « ${p.definition} » ?`, reponse: p.terme, choix: ordre, bonne: ordre.indexOf(p.terme) });
    }
  }
  return cartes;
}

/**
 * Importe une fiche (Markdown, texte ou PDF en base64) et crée les cartes correspondantes.
 * Les doublons (même question) sont ignorés.
 */
function importerFiche(app, { nom, format, contenu, base64, serviceId }) {
  let texte = contenu || '';
  let fmt = (format || '').toLowerCase();
  if (!fmt) fmt = /\.pdf$/i.test(nom || '') ? 'pdf' : 'md';
  if (fmt === 'pdf') {
    assert(base64, err.badRequest('Contenu PDF manquant.'));
    const pages = require('../core/pdf-texte').extraireTexte(Buffer.from(base64, 'base64'));
    texte = texteVersMarkdown(pages.join('\n\n'));
    assert(texte.replace(/\s/g, '').length > 40, err.rule('Aucun texte n’a pu être extrait de ce PDF (document numérisé ou protégé). Exportez la fiche en Markdown pour l’importer.'));
  } else if (base64 && !texte) texte = Buffer.from(base64, 'base64').toString('utf8');
  assert(texte.trim(), err.badRequest('La fiche est vide.'));
  const { titreDoc } = sections(texte);
  const titre = titreDoc || (nom || 'Fiche').replace(/\.(md|markdown|txt|pdf)$/i, '');
  const service = detecterService(app, titre, texte, serviceId);
  const fiche = app.store.insert('fiches', {
    id: nouvelId('fic_'), titre, nom: nom || titre, format: fmt, importeLe: app.maintenant().toISOString(),
    serviceId: service ? service.id : null, texte: texte.slice(0, 200000),
  });
  const existantes = new Set(app.store.all('cartes').map((c) => normalize(c.question)));
  const generees = generer(app, texte, service, { ficheId: fiche.id, fiche: titre });
  const creees = [];
  const revisions = require('./revisions');
  for (const c of generees) {
    if (existantes.has(normalize(c.question))) continue;
    existantes.add(normalize(c.question));
    creees.push(revisions.creerCarte(app, c, { silencieux: true }));
  }
  if (service) {
    for (const sec of sections(texte).sections) {
      const dim = dimensionDe(sec.titre);
      if (dim) monter(service, dim, 1);
    }
  }
  fiche.cartes = creees.length;
  app.store.changed();
  return {
    fiche: { id: fiche.id, titre, format: fmt, serviceId: fiche.serviceId, service: service ? service.nom : null },
    creees: creees.length,
    parType: { carte: creees.filter((c) => c.type === 'carte').length, qcm: creees.filter((c) => c.type === 'qcm').length, scenario: creees.filter((c) => c.type === 'scenario').length },
    avertissement: service ? null : 'Aucun service reconnu : les cartes ne sont rattachées à aucun service. Choisissez-le lors de l’import pour les classer.',
  };
}

function supprimerFiche(app, id, { avecCartes = false } = {}) {
  assert(app.store.get('fiches', id), err.notFound('Fiche introuvable.'));
  if (avecCartes) app.store.removeWhere('cartes', (c) => c.source && c.source.ficheId === id);
  app.store.remove('fiches', id);
}

module.exports = { vue, creerService, majDimension, surChapitreTermine, surRevision, verifierMaitrise, importerFiche, supprimerFiche, mesures, texteVersMarkdown, generer, detecterService };
