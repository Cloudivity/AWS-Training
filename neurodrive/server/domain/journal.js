'use strict';
/**
 * SF15 — Journal vocal : la transcription (corrigible) est interprétée en action : note, chapitre
 * terminé, lancement d'une formation, obstacle, rappel, quiz. Les actions ambiguës demandent une
 * confirmation. Aucun son n'est conservé : seule la transcription validée est enregistrée.
 */
const { err, assert, id: nouvelId, normalize, isBlank, pad, isoDate } = require('../core/util');
const { CAUSES } = require('./referentiel');
const catalogue = require('./catalogue');

const JOURS_SEMAINE = ['dimanche', 'lundi', 'mardi', 'mercredi', 'jeudi', 'vendredi', 'samedi'];

const MOTS_CAUSES = [
  ['fatigue', /fatigu|epuise|creve|sommeil|crev/],
  ['difficulte', /difficile|comprends? (pas|rien)|complique|dur a comprendre|j.y arrive pas a comprendre|perdu/],
  ['ennui', /ennui|ennuie|ennuyeux|barbant|lassant|monotone/],
  ['choixExcessif', /trop de choix|sais pas par ou|ne sais pas quoi|quoi choisir|par quoi commencer/],
  ['distraction', /distrai|telephone|reseaux|youtube|notification|concentrer/],
  ['peurEchec', /peur|echouer|echec|pas au niveau|nul|rater/],
  ['surcharge', /surcharge|deborde|trop de travail|trop de choses|submerge/],
  ['manqueTemps', /pas le temps|manque de temps|pas eu le temps|trop occupe|pas de temps/],
];

/** Interprète une heure relative ou absolue (« demain à 18h30 », « dans 20 minutes », « lundi », « ce soir »). */
function interpreterQuand(texte, maintenant) {
  const t = normalize(texte);
  const d = new Date(maintenant.getTime());
  let trouve = false;
  const dans = /dans (\d+|une|un|deux|trois|quinze|trente|vingt) ?(minutes?|min|heures?|h)\b/.exec(t);
  if (dans) {
    const nombres = { une: 1, un: 1, deux: 2, trois: 3, quinze: 15, vingt: 20, trente: 30 };
    const n = nombres[dans[1]] || Number(dans[1]);
    d.setTime(d.getTime() + n * (/^h/.test(dans[2]) ? 3600000 : 60000));
    return { date: d, certain: true };
  }
  if (/apres[- ]demain/.test(t)) { d.setDate(d.getDate() + 2); trouve = true; }
  else if (/\bdemain\b/.test(t)) { d.setDate(d.getDate() + 1); trouve = true; }
  else {
    const j = JOURS_SEMAINE.findIndex((x) => new RegExp(`\\b${x}\\b`).test(t));
    if (j >= 0) { let delta = (j - d.getDay() + 7) % 7; if (delta === 0) delta = 7; d.setDate(d.getDate() + delta); trouve = true; }
  }
  const h = /\b(?:a|vers|pour)?\s*(\d{1,2})\s*(?:h|heures?|:)\s*(\d{2})?\b/.exec(t);
  if (h && Number(h[1]) < 24) {
    d.setHours(Number(h[1]), Number(h[2] || 0), 0, 0);
    if (!trouve && d.getTime() <= maintenant.getTime()) d.setDate(d.getDate() + 1);
    return { date: d, certain: true };
  }
  if (/ce soir|demain soir|\bsoir\b/.test(t)) { d.setHours(19, 0, 0, 0); if (!trouve && d <= maintenant) d.setDate(d.getDate() + 1); return { date: d, certain: true }; }
  if (/matin/.test(t)) { d.setHours(8, 30, 0, 0); if (!trouve && d <= maintenant) d.setDate(d.getDate() + 1); return { date: d, certain: true }; }
  if (/midi/.test(t)) { d.setHours(12, 30, 0, 0); if (!trouve && d <= maintenant) d.setDate(d.getDate() + 1); return { date: d, certain: true }; }
  if (trouve) { d.setHours(19, 0, 0, 0); return { date: d, certain: false }; }
  d.setTime(maintenant.getTime() + 3600000);
  return { date: d, certain: false };
}

/** Texte d'un rappel : sans la formule de commande ni les indications de date et d'heure. */
function nettoyerQuoi(texte) {
  let q = String(texte)
    .replace(/^.*?\b(rappelle[- ]?moi|fais[- ]moi penser|cr[ée]e[rz]? un rappel|mets? un rappel|programme un rappel|rappel)\b\s*/i, '')
    .replace(/\b(apr[èe]s[- ]demain|demain|aujourd[’']hui|ce soir|ce matin|cet apr[èe]s[- ]midi|(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)( prochain)?)\b/gi, ' ')
    .replace(/\b(dans (\d+|une?|deux|trois|quinze|vingt|trente) ?(minutes?|min|heures?|h))\b/gi, ' ')
    .replace(/(^|\s)(?:(?:à|a|vers|pour)\s+)?\d{1,2}\s*(?:h|heures?|:)\s*(\d{2})?(?=$|[\s,.;:])/gi, ' ')
    .replace(/\b(le )?(soir|matin|midi)\b/gi, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  q = q.replace(/^(de|d[’']|que|pour|à|qu[’']il faut|qu[’']on)(\s+|(?<=[’']))/i, '').replace(/^[,:;.\s]+|[,:;\s]+$/g, '').trim();
  return q ? q.charAt(0).toUpperCase() + q.slice(1) : '';
}

function fmtQuand(d, maintenant) {
  const jour = isoDate(d) === isoDate(maintenant) ? 'aujourd’hui' : isoDate(d) === isoDate(new Date(maintenant.getTime() + 86400000)) ? 'demain' : JOURS_SEMAINE[d.getDay()];
  return `${jour} à ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function trouverFormation(app, t) {
  const fs = app.store.all('formations');
  const mots = (f) => [f.formateur, f.plateforme, f.titre].filter(Boolean).map(normalize);
  const candidats = fs.filter((f) => mots(f).some((m) => m && (t.includes(m) || m.split(/\s+/).some((w) => w.length >= 5 && t.includes(w)))));
  return candidats;
}

function trouverService(app, t) {
  return app.store.all('services').filter((s) => {
    const noms = [s.id, normalize(s.nom), normalize(s.nom).replace(/^(amazon|aws) /, ''), ...(s.alias || [])].filter((n) => n.length >= 2);
    return noms.some((n) => new RegExp(`(^|[^a-z0-9])${n.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}([^a-z0-9]|$)`).test(t));
  });
}

/** Chapitres en cours ou correspondant au texte (numéro ou titre). */
function trouverChapitres(app, t) {
  const num = /chapitre (\d+)/.exec(t);
  const tous = app.store.all('formations').flatMap((f) => (f.chapitres || []).map((c) => ({ f, c })));
  if (num) {
    const n = Number(num[1]);
    const principales = tous.filter(({ f }) => f.role === 'principal');
    return principales.filter(({ c, f }) => f.chapitres.slice().sort((a, b) => a.ordre - b.ordre).indexOf(c) + 1 === n);
  }
  // Score : mots du titre (acronymes de 3 lettres compris, ex. « EFS ») et services du chapitre cités.
  const motsTexte = new Set(t.split(/[^a-z0-9]+/).filter((w) => w.length >= 3));
  const VIDES = new Set(['les', 'des', 'une', 'pour', 'avec', 'dans', 'sur', 'par', 'and', 'the', 'quiz', 'demo', 'chapitre', 'module', 'video', 'lab', 'cours', 'section', 'amazon', 'aws']);
  const notes = tous.map(({ f, c }) => {
    const mots = [...new Set(normalize(c.titre).split(/[^a-z0-9]+/).filter((w) => w.length >= 3 && !VIDES.has(w)))];
    const communs = mots.filter((w) => motsTexte.has(w)).length;
    const services = (c.services || []).filter((id) => motsTexte.has(id)).length;
    const titreOk = mots.length && communs >= Math.min(2, mots.length);
    return { f, c, score: communs * 2 + services, retenu: titreOk || communs >= 1 || services >= 1 };
  }).filter((x) => x.retenu);
  if (notes.length) {
    const max = Math.max(...notes.map((x) => x.score));
    const ordreStatut = { en_cours: 0, a_faire: 1, termine: 2 };
    return notes.filter((x) => x.score === max)
      .sort((a, b) => (ordreStatut[a.c.statut] ?? 1) - (ordreStatut[b.c.statut] ?? 1))
      .map(({ f, c }) => ({ f, c }));
  }
  return tous.filter(({ c }) => c.statut === 'en_cours');
}

/**
 * Interprète une transcription. Renvoie l'intention, ses paramètres, un résumé lisible et
 * `aConfirmer` lorsque l'action est ambiguë.
 */
function interpreter(app, texteBrut) {
  const texte = String(texteBrut || '').trim();
  assert(texte, err.badRequest('La transcription est vide.'));
  const t = normalize(texte);
  const maintenant = app.maintenant();

  const note = /^(note|noter|prends? note|prendre note|nouvelle note)\b\s*(que|:|,)?\s*/.exec(t);
  if (note) {
    const contenu = texte.slice(note[0].length).trim() || texte;
    return { intention: 'note', libelle: 'Ajouter une note', parametres: { texte: contenu }, resume: `Note : « ${contenu} »`, aConfirmer: false };
  }

  if (/(rappelle[- ]?moi|fais[- ]moi penser|cree un rappel|creer un rappel|mets? un rappel|programme un rappel|\brappel\b)/.test(t)) {
    const q = interpreterQuand(t, maintenant);
    const quoi = nettoyerQuoi(texte) || 'Reprendre la formation';
    return {
      intention: 'rappel', libelle: 'Créer un rappel',
      parametres: { quand: q.date.toISOString(), texte: quoi },
      resume: `Rappel ${fmtQuand(q.date, maintenant)} : « ${quoi} »`,
      aConfirmer: !q.certain,
      question: q.certain ? null : `Je n’ai pas compris l’heure. Je propose ${fmtQuand(q.date, maintenant)} : modifiez-la si besoin.`,
    };
  }

  if (/(quiz|interroge[- ]?moi|questionne[- ]?moi|teste[- ]?moi|pose[- ]moi des questions)/.test(t)) {
    const services = trouverService(app, t);
    return {
      intention: 'quiz', libelle: 'Lancer un quiz',
      parametres: { serviceId: services[0] ? services[0].id : null },
      resume: services[0] ? `Quiz sur ${services[0].nom}` : 'Quiz sur les services étudiés récemment',
      aConfirmer: services.length > 1,
      choix: services.length > 1 ? services.map((s) => ({ serviceId: s.id, libelle: s.nom })) : null,
      question: services.length > 1 ? 'Plusieurs services reconnus : lequel ?' : null,
    };
  }

  if (/(termine|fini|acheve|boucle)/.test(t) && /(chapitre|module|video|lab|laboratoire|cours|section)/.test(t)) {
    const liste = trouverChapitres(app, t);
    const choix = liste.slice(0, 6).map(({ f, c }) => ({ formationId: f.id, chapitreId: c.id, libelle: `${c.titre} — ${f.titre}` }));
    return {
      intention: 'chapitreTermine', libelle: 'Déclarer un chapitre terminé',
      parametres: choix.length === 1 ? { formationId: choix[0].formationId, chapitreId: choix[0].chapitreId } : {},
      resume: choix.length === 1 ? `Marquer « ${choix[0].libelle} » comme terminé` : 'Quel chapitre est terminé ?',
      aConfirmer: choix.length !== 1,
      choix: choix.length !== 1 ? choix : null,
      question: choix.length === 0 ? 'Aucun chapitre reconnu : précisez son titre ou choisissez-le dans Formations.' : choix.length > 1 ? 'Plusieurs chapitres possibles : lequel ?' : null,
    };
  }

  const cause = MOTS_CAUSES.find(([, re]) => re.test(t));
  if (/(je bloque|bloque sur|obstacle|j.?arrive pas|je n.?arrive pas|j.?ai du mal|probleme|pas envie)/.test(t) || cause) {
    return {
      intention: 'obstacle', libelle: 'Signaler un obstacle',
      parametres: { cause: cause ? cause[0] : null, texte },
      resume: cause ? `Obstacle : ${CAUSES[cause[0]].libelle}` : 'Obstacle signalé (cause à préciser)',
      aConfirmer: !cause,
      choix: cause ? null : Object.entries(CAUSES).map(([id, c]) => ({ cause: id, libelle: c.libelle })),
      question: cause ? null : 'Qu’est-ce qui bloque, à peu près ? (facultatif)',
    };
  }

  if (/^(lance|lancer|demarre|demarrer|commence|commencer|ouvre|ouvrir|reprends?|reprendre|on reprend|on commence)\b/.test(t) || /(lance|demarre|ouvre|reprends?) (la |ma )?(formation|session|cours|video)/.test(t)) {
    const fs = trouverFormation(app, t);
    const activite = catalogue.prochaineActivite(app);
    if (fs.length === 1) {
      const f = fs[0];
      const c = chapitreDeReprise(f);
      return { intention: 'lancer', libelle: 'Lancer une formation', parametres: { chapitreId: c ? c.id : null }, resume: `Lancer ${f.titre}${c ? ` — « ${c.titre} »` : ''}`, aConfirmer: false };
    }
    return {
      intention: 'lancer', libelle: 'Lancer une formation',
      parametres: { chapitreId: activite ? activite.chapitreId : null },
      resume: activite ? `Lancer la prochaine activité : « ${activite.titre} »` : 'Lancer une session libre',
      aConfirmer: fs.length > 1,
      choix: fs.length > 1 ? fs.map((f) => ({ formationId: f.id, libelle: f.titre })) : null,
      question: fs.length > 1 ? 'Plusieurs formations correspondent : laquelle ?' : null,
    };
  }

  return { intention: 'note', libelle: 'Ajouter une note', parametres: { texte }, resume: `Note : « ${texte} »`, aConfirmer: true, question: 'Je n’ai pas reconnu de commande. L’enregistrer comme note ?' };
}

/** Chapitre où reprendre une formation : point de reprise, sinon chapitre en cours, sinon premier à faire. */
function chapitreDeReprise(f) {
  const ch = (f.chapitres || []).slice().sort((a, b) => a.ordre - b.ordre);
  return (f.reprise && ch.find((x) => x.id === f.reprise.chapitreId)) || ch.find((x) => x.statut === 'en_cours') || ch.find((x) => x.statut === 'a_faire') || null;
}

function creerRappel(app, { quand, texte }) {
  assert(!isBlank(quand) && !Number.isNaN(new Date(quand).getTime()), err.badRequest('Date du rappel invalide.'));
  return app.store.insert('rappels', { id: nouvelId('rap_'), quand: new Date(quand).toISOString(), texte: String(texte || 'Reprendre la formation').trim(), fait: false, creeLe: app.maintenant().toISOString() });
}

/** Exécute une intention confirmée (paramètres éventuellement corrigés par l'utilisateur). */
async function executer(app, { intention, parametres = {}, transcription }) {
  const p = parametres;
  let resultat;
  if (intention === 'note') {
    assert(!isBlank(p.texte), err.badRequest('La note est vide.'));
    resultat = { entree: app.journaliser('note', p.texte, { transcription: transcription || null }) };
  } else if (intention === 'rappel') {
    const r = creerRappel(app, p);
    app.journaliser('rappel', `Rappel créé : ${r.texte}`, { transcription: transcription || null });
    resultat = { rappel: r };
  } else if (intention === 'chapitreTermine') {
    assert(p.formationId && p.chapitreId, err.badRequest('Choisissez le chapitre terminé.'));
    const c = catalogue.changerStatut(app, p.formationId, p.chapitreId, 'termine', {});
    app.journaliser('chapitre', `Chapitre terminé : ${c.titre}`, { transcription: transcription || null });
    resultat = { chapitre: c };
  } else if (intention === 'obstacle') {
    const activation = require('./activation');
    resultat = p.cause ? { reponse: activation.obstacleDirect(app, p.cause, p.texte || transcription) } : { entree: app.journaliser('obstacle', p.texte || transcription || 'Obstacle signalé') };
  } else if (intention === 'lancer') {
    if (!p.chapitreId && p.formationId) {
      const f = app.store.get('formations', p.formationId);
      assert(f, err.notFound('Formation introuvable.'));
      const c = chapitreDeReprise(f);
      p.chapitreId = c ? c.id : null;
    }
    const session = await require('./focus').demarrer(app, { chapitreId: p.chapitreId || undefined, mode: p.mode || 'classique', origine: 'vocal' });
    resultat = { session };
  } else if (intention === 'quiz') {
    resultat = { quiz: require('./revisions').quiz(app, { serviceId: p.serviceId || undefined }) };
  } else throw err.badRequest('Intention inconnue.');
  return { intention, ...resultat };
}

function lister(app, { type, limite = 100 } = {}) {
  return app.store.all('journal').filter((e) => !type || e.type === type).slice().sort((a, b) => String(b.date).localeCompare(String(a.date))).slice(0, limite);
}

function supprimerEntree(app, id) {
  assert(app.store.get('journal', id), err.notFound('Entrée introuvable.'));
  app.store.remove('journal', id);
}

function rappelsAVenir(app) {
  return app.store.all('rappels').filter((r) => !r.fait).sort((a, b) => a.quand.localeCompare(b.quand));
}

function rappelFait(app, id) {
  const r = app.store.get('rappels', id);
  assert(r, err.notFound('Rappel introuvable.'));
  r.fait = true;
  app.store.changed();
  return r;
}

module.exports = { interpreter, interpreterQuand, executer, creerRappel, lister, supprimerEntree, rappelsAVenir, rappelFait };
