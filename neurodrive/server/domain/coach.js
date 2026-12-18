'use strict';
/**
 * SF09 — Assistant motivationnel : modes bienveillant, stimulant, rationnel, mentor Cloud et
 * énergie minimale. Messages adaptés aux objectifs et aux stratégies ayant fonctionné (SF16),
 * diffusés en texte, en voix (synthèse Windows locale) ou en message flottant.
 *
 * Le moteur local fonctionne hors connexion. L'assistant IA en ligne (Claude) est facultatif,
 * soumis à consentement, et ne reçoit que le contexte minimal (jamais le journal). Aucun message
 * ne formule de diagnostic médical.
 */
const { choixStable, fmtDuree } = require('../core/util');
const { MODES_COACH } = require('./referentiel');

const T = {
  accueil: {
    bienveillant: ['Bonjour{prenom}. Une seule chose compte aujourd’hui : la prochaine activité. Le reste peut attendre.', 'Rebonjour{prenom}. Vous avancez vers « {objectif} », à votre rythme.'],
    stimulant: ['{prenom_debut}« {objectif} » se construit séance après séance. La prochaine est prête.', 'Allez{prenom} : {activite}, et la journée compte déjà.'],
    rationnel: ['Prochaine étape identifiée : {activite} ({duree}). Durée connue, effort borné.', 'État : objectif « {objectif} ». Action suivante : {activite}.'],
    mentor: ['Un architecte avance par patterns. Aujourd’hui : {activite}. Reliez-le à un cas d’usage concret.', 'Pour « {objectif} », chaque service compris enrichit votre boîte à outils d’architecte.'],
    minimal: ['Une seule action possible : ouvrir {activite}.', 'Juste démarrer. Rien d’autre.'],
  },
  demarrage: {
    bienveillant: ['C’est parti. Vous pouvez vous arrêter quand vous voulez : avoir commencé compte déjà.'],
    stimulant: ['Lancé ! Le plus difficile est fait : vous êtes dedans.'],
    rationnel: ['Session démarrée. Le chronomètre tourne, l’objectif est affiché.'],
    mentor: ['Session ouverte. Gardez une question d’architecte en tête : « quand choisirais-je ce service ? »'],
    minimal: ['Démarré. C’est suffisant.'],
  },
  blocage: {
    bienveillant: ['Ça arrive. On ne cherche pas l’envie : juste un tout petit pas, un seul à la fois.', 'Pas besoin d’être motivé pour faire un premier geste minuscule.'],
    stimulant: ['On découpe : un geste de 30 secondes, et on voit après.'],
    rationnel: ['Le démarrage est l’étape la plus coûteuse. On la réduit à une micro-action.'],
    mentor: ['Même les architectes confirmés démarrent par « ouvrir la doc ». Un geste, puis on voit.'],
    minimal: ['Un geste. Un seul.'],
  },
  finSession: {
    bienveillant: ['{minutes} min ont été investies. C’est enregistré, quoi que vous ressentiez maintenant.', 'Session terminée : {minutes} min. Merci d’avoir pris ce temps.'],
    stimulant: ['{minutes} min de plus vers « {objectif} ». La suite est prête quand vous voulez.'],
    rationnel: ['{minutes} min enregistrées. La progression est mise à jour.'],
    mentor: ['{minutes} min. Notez une idée d’architecture retenue : c’est elle qui restera.'],
    minimal: ['{minutes} min. C’est fait.'],
  },
  finSessionChapitre: {
    bienveillant: ['Chapitre terminé. Un pas concret vers « {objectif} ».'],
    stimulant: ['Chapitre bouclé ! Le parcours avance.'],
    rationnel: ['Chapitre terminé : progression du parcours recalculée.'],
    mentor: ['Chapitre terminé. Pour l’ancrer : un quiz court demain fera plus qu’un second visionnage.'],
    minimal: ['Chapitre fait.'],
  },
  finSessionLab: {
    bienveillant: ['Lab terminé. La pratique ancre ce que les vidéos ont expliqué : un vrai pas vers « {objectif} ».'],
    stimulant: ['Lab bouclé ! Vous l’avez construit, pas seulement regardé.'],
    rationnel: ['Lab terminé : dimension « Laboratoires » des services pratiqués mise à jour.'],
    mentor: ['Lab terminé. Notez en deux lignes ce qui a résisté : c’est souvent la question d’examen.'],
    minimal: ['Lab fait.'],
  },
  reprise: {
    bienveillant: ['Content de vous revoir{prenom}. Rien n’a été perdu : vos acquis sont intacts.', 'Une interruption de {jours} jour(s), c’est normal. On reprend doucement.'],
    stimulant: ['Retour en piste ! Vos {heures} de formation sont toujours là.'],
    rationnel: ['Interruption de {jours} jour(s). Acquis conservés. Proposition : une reprise courte.'],
    mentor: ['Reprendre après une pause, c’est aussi une compétence d’architecte : réévaluer, puis repartir.'],
    minimal: ['On reprend. Cinq minutes.'],
  },
  flottantSession: {
    bienveillant: ['C’est l’heure prévue : {activite}. Cinq minutes suffisent pour commencer.'],
    stimulant: ['Créneau prévu maintenant : {activite}. On y va ?'],
    rationnel: ['Session planifiée maintenant : {activite} ({duree}).'],
    mentor: ['Rendez-vous d’architecte : {activite}.'],
    minimal: ['5 minutes : {activite} ?'],
  },
  flottantInactivite: {
    bienveillant: ['Pas encore de session aujourd’hui, et ce n’est pas grave. Cinq minutes, si vous voulez ?'],
    stimulant: ['Cinq minutes aujourd’hui gardent le fil. On tente ?'],
    rationnel: ['Aucune session aujourd’hui. Coût d’une micro-session : 5 minutes.'],
    mentor: ['Cinq minutes sur {activite} suffisent à garder le contact avec le sujet.'],
    minimal: ['5 minutes ?'],
  },
  flottantDistraction: {
    bienveillant: ['Vous aviez prévu {activite}. Revenir cinq minutes, sans pression ?'],
    stimulant: ['Petit détour repéré. Retour sur {activite} pour cinq minutes ?'],
    rationnel: ['Application hors sujet au premier plan pendant un créneau prévu. Reprendre {activite} ?'],
    mentor: ['Le prochain pattern vous attend : {activite}.'],
    minimal: ['Retour 5 minutes ?'],
  },
  pause: {
    bienveillant: ['Cycle terminé. Levez-vous, buvez un verre d’eau, regardez au loin.'],
    stimulant: ['Cycle bouclé ! Courte pause, puis on enchaîne si vous le souhaitez.'],
    rationnel: ['Fin du cycle. Pause recommandée avant le suivant.'],
    mentor: ['Pause : résumez en une phrase ce que vous venez d’apprendre.'],
    minimal: ['Pause.'],
  },
};

/** Messages anti-abandon (SF17) selon le seuil atteint. */
const ANTI_ABANDON = {
  rappel: 'Un petit signe : la formation est là quand vous voulez. Aucune urgence.',
  micro: 'Et si on faisait seulement cinq minutes aujourd’hui ? Juste pour garder le contact.',
  microObstacle: 'Cinq minutes, ou bien : qu’est-ce qui rend la reprise difficile en ce moment ? (facultatif)',
  obstacles: 'Quelques jours sans session : regardons ensemble ce qui bloque, sans jugement.',
  planning: 'Le planning actuel ne colle peut-être plus à votre vie. On l’allège pour une semaine ?',
  plan: 'Nouveau départ : un seul objectif, des séances courtes, un planning allégé. Vos acquis restent intacts.',
};

function remplir(modele, v) {
  return modele.replace(/\{(\w+)\}/g, (_, k) => (v[k] !== undefined && v[k] !== null ? String(v[k]) : ''));
}

function variables(app, extra = {}) {
  const p = app.params();
  const objectifs = require('./objectifs');
  const catalogue = require('./catalogue');
  const o = objectifs.principal(app);
  const sens = objectifs.rappelSens(app);
  const a = catalogue.prochaineActivite(app);
  const prenom = (p.profil && p.profil.prenom) || '';
  const minutesTotal = app.store.all('sessions').reduce((t, s) => t + (s.minutesEffectives || 0), 0);
  return {
    prenom: prenom ? ` ${prenom}` : '',
    prenom_debut: prenom ? `${prenom}, ` : '',
    objectif: o ? o.titre : 'votre objectif',
    benefice: sens && sens.benefice ? sens.benefice : '',
    activite: a ? a.titre : 'la prochaine activité',
    duree: a ? fmtDuree(a.dureeMin) : '',
    heures: fmtDuree(minutesTotal),
    ...extra,
  };
}

/** Message du moteur local, stable pour un contexte et une journée donnés. */
function message(app, contexte, extra = {}) {
  const p = app.params();
  const mode = (p.coach && p.coach.mode) in MODES_COACH ? p.coach.mode : 'bienveillant';
  const ctx = contexte === 'finSession' && extra.chapitreTermine ? (extra.labTermine ? 'finSessionLab' : 'finSessionChapitre') : contexte;
  const bloc = T[ctx] || T.accueil;
  const liste = bloc[mode] || bloc.bienveillant;
  const v = variables(app, extra);
  let texte = remplir(choixStable(liste, `${app.aujourdhui()}-${ctx}-${mode}`), v);
  // Rappel du sens de l'effort et de ce qui a fonctionné (SF01, SF16)
  if (ctx === 'accueil' && v.benefice && mode !== 'minimal') texte += ` Pour rappel : ${v.benefice.replace(/\.$/, '')}.`;
  if (['blocage', 'reprise', 'flottantInactivite'].includes(ctx) && mode !== 'minimal') {
    const s = require('./analyse').strategieEfficace(app);
    if (s) texte += ` ${s.phrase}`;
  }
  return { texte: texte.replace(/\s+/g, ' ').trim(), mode, modeLibelle: MODES_COACH[mode], source: 'local', voix: !!(p.coach && p.coach.voix) };
}

function antiAbandon(etape) {
  return ANTI_ABANDON[etape] || ANTI_ABANDON.rappel;
}

/* --------------------------------------------------------------- Assistant IA (facultatif) */

const INTERDITS = /(diagnosti|tdah|trouble d|d[ée]pression|anxi[ée]t[ée] g[ée]n[ée]ralis|pathologi|m[ée]dicament|th[ée]rapie|psychiatr)/i;

function systemeCoach(mode) {
  return [
    'Tu es le coach de NeuroDrive, un assistant personnel d’activation et de persévérance pour des formations Cloud (AWS).',
    `Style demandé : ${MODES_COACH[mode] || 'Bienveillant'}.`,
    'Réponds en français, en deux phrases au maximum, sans liste ni titre.',
    'Ne culpabilise jamais, n’exige aucune performance, valorise le simple fait de commencer.',
    'Ne promets ni certification ni évolution professionnelle.',
    'Ne formule aucun diagnostic ni conseil médical ou psychologique, et ne nomme aucun trouble.',
    'Ne suppose pas que des points ou des récompenses rendent l’activité agréable.',
  ].join(' ');
}

/**
 * Message du coach : IA si elle est activée et consentie, sinon (ou en cas d'échec) moteur local.
 * `appelerIA` est injectable pour les tests.
 */
async function messageIA(app, contexte, extra = {}, { appelerIA } = {}) {
  const local = message(app, contexte, extra);
  const ia = (app.params().coach || {}).ia || {};
  if (!ia.active || !ia.consentement) return local;
  const v = variables(app, extra);
  const demande = `Contexte : ${contexte}. Objectif : ${v.objectif}. Prochaine activité : ${v.activite} (${v.duree}).${extra.jours ? ` Jours sans session : ${extra.jours}.` : ''}${extra.minutes ? ` Minutes de la session : ${extra.minutes}.` : ''} Écris le message du coach.`;
  try {
    const appel = appelerIA || require('./ia').demander;
    const texte = await appel(app, { systeme: systemeCoach(local.mode), message: demande });
    if (!texte || INTERDITS.test(texte)) return { ...local, note: 'Réponse IA écartée : message local utilisé.' };
    return { ...local, texte: texte.trim(), source: 'ia' };
  } catch (e) {
    return { ...local, note: `Assistant IA indisponible (${e.message}) : message local utilisé.` };
  }
}

/** Explication courte d'une notion (SF12 « difficulté ») : IA si consentie, sinon fiche locale. */
async function expliquer(app, { serviceId, question }, { appelerIA } = {}) {
  const s = serviceId ? app.store.get('services', serviceId) : null;
  const cartes = app.store.all('cartes').filter((c) => s && c.serviceId === s.id).slice(0, 5);
  const local = {
    source: 'local',
    service: s ? s.nom : null,
    texte: cartes.length ? 'Notions clés enregistrées pour ce service :' : 'Aucune fiche enregistrée pour ce service : la documentation officielle reste la référence.',
    points: cartes.map((c) => ({ question: c.question, reponse: c.reponse, aVerifier: c.verification.statut === 'a_verifier' })),
    docUrl: s ? s.docUrl : 'https://docs.aws.amazon.com/',
  };
  const ia = (app.params().coach || {}).ia || {};
  if (!ia.active || !ia.consentement) return local;
  try {
    const appel = appelerIA || require('./ia').demander;
    const texte = await appel(app, {
      systeme: 'Tu expliques des notions AWS à une personne qui prépare une certification d’architecte. Réponds en français, en 6 phrases au plus, de façon concrète. Termine par la page de documentation officielle AWS à consulter pour vérifier. Si tu n’es pas sûr d’un chiffre ou d’une limite, dis-le.',
      message: `Explique simplement${s ? ` (service : ${s.nom})` : ''} : ${question || 'les notions essentielles à connaître pour l’examen'}.`,
      maxTokens: 4096,
    });
    return { ...local, source: 'ia', texte: texte.trim(), avertissement: 'Explication générée par IA : vérifiez les points techniques dans la documentation officielle.' };
  } catch (e) {
    return { ...local, note: `Assistant IA indisponible (${e.message}).` };
  }
}

module.exports = { message, messageIA, antiAbandon, expliquer, systemeCoach, INTERDITS };
