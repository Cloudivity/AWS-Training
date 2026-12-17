'use strict';
/**
 * Référentiels : modes de concentration, domaines Cloud, dimensions de la cartographie,
 * causes de report, types d'activité. Toutes les valeurs chiffrées sont des propositions
 * configurables (voir Paramètres), pas des résultats observés.
 */

const MODES_FOCUS = {
  activation: { libelle: 'Activation', travail: 5, pause: 0, description: 'Cinq minutes pour démarrer, sans engagement au-delà.' },
  energieFaible: { libelle: 'Énergie faible', travail: 10, pause: 5, description: 'Cycles courts quand l’énergie manque.' },
  leger: { libelle: 'Léger', travail: 15, pause: 5, description: 'Une séance courte et tenable.' },
  classique: { libelle: 'Classique', travail: 25, pause: 5, description: 'Le cycle Pomodoro habituel.' },
  approfondi: { libelle: 'Approfondi', travail: 50, pause: 10, description: 'Pour un chapitre dense ou une révision de fond.' },
  laboratoire: { libelle: 'Laboratoire', travail: 90, pause: 15, description: 'Pour un lab complet sans interruption.' },
};

const DOMAINES = [
  { id: 'compute', libelle: 'Compute' },
  { id: 'storage', libelle: 'Storage' },
  { id: 'networking', libelle: 'Networking' },
  { id: 'iam', libelle: 'IAM et sécurité' },
  { id: 'databases', libelle: 'Databases' },
  { id: 'serverless', libelle: 'Serverless' },
  { id: 'dr', libelle: 'Reprise après sinistre (DR)' },
  { id: 'couts', libelle: 'Coûts' },
];

const DIMENSIONS = [
  { id: 'principes', libelle: 'Principes', motsCles: ['principe', 'concept', 'fonctionnement', 'definition', 'presentation', 'introduction', 'overview', 'bases'] },
  { id: 'performances', libelle: 'Performances', motsCles: ['performance', 'debit', 'iops', 'latence', 'throughput', 'mode de performance', 'scalabilite'] },
  { id: 'hauteDisponibilite', libelle: 'Haute disponibilité', motsCles: ['haute disponibilite', 'disponibilite', 'multi-az', 'resilience', 'tolerance', 'replication', 'redondance', 'failover', 'sauvegarde'] },
  { id: 'securite', libelle: 'Sécurité', motsCles: ['securite', 'chiffrement', 'kms', 'acces', 'iam', 'politique', 'policy', 'conformite'] },
  { id: 'quotas', libelle: 'Quotas et limites', motsCles: ['quota', 'limite', 'limits', 'maximum', 'plafond'] },
  { id: 'connectivitePrivee', libelle: 'Connectivité privée', motsCles: ['prive', 'privee', 'privatelink', 'endpoint', 'point de terminaison', 'vpc', 'peering', 'direct connect', 'vpn'] },
  { id: 'patterns', libelle: 'Patterns d’architecture', motsCles: ['pattern', 'architecture', 'cas d\'usage', 'cas d usage', 'scenario', 'bonne pratique', 'design'] },
  { id: 'laboratoires', libelle: 'Laboratoires', motsCles: ['lab', 'laboratoire', 'pratique', 'exercice', 'hands-on', 'mise en oeuvre', 'tp'] },
];

const NIVEAUX_DIMENSION = ['Non abordé', 'Vu', 'Compris', 'Démontré'];

/** SF12 : causes de report et réponse adaptée. */
const CAUSES = {
  fatigue: { libelle: 'Fatigue', reponse: 'repos', titre: 'Se reposer vraiment, ou cinq minutes très légères', texte: 'La fatigue n’est pas un manque de volonté. Un vrai repos de 15 minutes est un choix valable ; si vous préférez avancer un peu, cinq minutes d’énergie minimale suffisent.' },
  difficulte: { libelle: 'Difficulté du sujet', reponse: 'explication', titre: 'Commencer par une explication courte', texte: 'Le sujet résiste : relisez d’abord les notions clés du service (cartes et fiche), ou demandez une explication, avant de reprendre la vidéo.' },
  ennui: { libelle: 'Ennui', reponse: 'laboratoire', titre: 'Changer de format : passer à la pratique', texte: 'Quand la vidéo lasse, la pratique relance l’attention : un laboratoire ou un exercice sur le même service.' },
  choixExcessif: { libelle: 'Trop de choix', reponse: 'selectionUnique', titre: 'Une seule chose, choisie pour vous', texte: 'Tout le reste est mis de côté. Il n’y a qu’une activité à l’écran.' },
  distraction: { libelle: 'Distraction', reponse: 'microSession', titre: 'Fermer une distraction, puis cinq minutes', texte: 'Fermez une seule source de distraction, puis lancez cinq minutes. Le mode focus affiche l’objectif pendant ce temps.' },
  peurEchec: { libelle: 'Peur de l’échec', reponse: 'sansEvaluation', titre: 'Une séance sans évaluation', texte: 'Rien n’est noté pendant cette séance : regarder, manipuler, se tromper. Le but est seulement d’être en contact avec le sujet.' },
  surcharge: { libelle: 'Surcharge', reponse: 'decomposition', titre: 'Découper en petites étapes', texte: 'Le chapitre est découpé en trois étapes de quelques minutes. Seule la première compte aujourd’hui. Le planning de la semaine peut aussi être allégé.' },
  manqueTemps: { libelle: 'Manque de temps', reponse: 'microSession', titre: 'Cinq minutes maintenant, ou un créneau plus tard', texte: 'Cinq minutes comptent. Sinon, choisissez un autre moment : le planning s’adapte sans accumuler de retard.' },
};

/** Types d'activité du planning (SF05) et mode de concentration conseillé. */
const TYPES_PLANNING = {
  formation: { libelle: 'Formation', mode: 'classique' },
  revision: { libelle: 'Révision', mode: 'leger' },
  approfondie: { libelle: 'Formation approfondie', mode: 'approfondi' },
  quiz: { libelle: 'Quiz', mode: 'leger' },
  laboratoire: { libelle: 'Laboratoire', mode: 'approfondi' },
  formationLabo: { libelle: 'Formation et laboratoire', mode: 'laboratoire' },
  bilan: { libelle: 'Bilan', mode: 'classique' },
};

const TYPES_CHAPITRE = {
  video: { libelle: 'Vidéo', points: 'video', format: 'video' },
  lecture: { libelle: 'Lecture / documentation', points: 'video', format: 'lecture' },
  lab: { libelle: 'Laboratoire', points: 'laboratoire', format: 'lab' },
  quiz: { libelle: 'Quiz', points: 'quiz', format: 'quiz' },
  examen: { libelle: 'Examen blanc', points: 'examenBlanc', format: 'quiz' },
};

const MODES_COACH = {
  bienveillant: 'Bienveillant',
  stimulant: 'Stimulant',
  rationnel: 'Rationnel',
  mentor: 'Mentor Cloud',
  minimal: 'Énergie minimale',
};

const BAREME_DEFAUT = {
  demarrage: 5,
  demarrageMotivationFaible: 20,
  video: 10,
  quiz: 15,
  laboratoire: 30,
  reprise: 25,
  serviceMaitrise: 50,
  examenBlanc: 100,
  certification: 500,
  revision: 5,
};

const LIBELLES_POINTS = {
  demarrage: 'Démarrage d’une session',
  demarrageMotivationFaible: 'Démarrage malgré une motivation faible',
  video: 'Vidéo ou lecture terminée',
  quiz: 'Quiz réalisé',
  laboratoire: 'Laboratoire réalisé',
  reprise: 'Reprise après interruption',
  serviceMaitrise: 'Service maîtrisé',
  examenBlanc: 'Examen blanc passé',
  certification: 'Certification obtenue',
  revision: 'Séance de révision',
};

module.exports = { MODES_FOCUS, DOMAINES, DIMENSIONS, NIVEAUX_DIMENSION, CAUSES, TYPES_PLANNING, TYPES_CHAPITRE, MODES_COACH, BAREME_DEFAUT, LIBELLES_POINTS };
