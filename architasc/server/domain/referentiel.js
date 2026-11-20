'use strict';
/**
 * Référentiels, libellés et paramètres de gouvernance par défaut.
 * Les « arbitrages avant réalisation » du cahier des charges sont exposés
 * comme paramètres modifiables par l'administrateur.
 */

const ROLES = {
  RESP_DEPT: 'Responsable de département',
  ARCHITECTE: 'Architecte SI',
  PAIR: 'Pair relecteur',
  SECRETARIAT: 'Secrétariat TASC',
  PRESIDENCE: 'Présidence TASC',
  ADMIN: 'Administrateur',
  SSI: 'Sécurité SI (SSI)',
  DPO: 'Délégué à la protection des données',
  SAM: 'Software Asset Management',
  EA: "Architecture d'entreprise",
  PRA: 'Continuité / PRA',
  POSTE: 'Poste de travail',
  CDP: 'Chef de projet',
  RESP_SOLUTION: 'Responsable solution',
};

/** Rôles de l'équipe projet (fiche projet > Équipe). */
const ROLES_EQUIPE = [
  { code: 'CHEF_PROJET', libelle: 'Chef de projet', roleGlobal: 'CDP' },
  { code: 'ARCHITECTE_SI', libelle: 'Architecte SI', roleGlobal: 'ARCHITECTE' },
  { code: 'RESP_SOLUTION', libelle: 'Responsable solution', roleGlobal: 'RESP_SOLUTION' },
  { code: 'REFERENT_SSI', libelle: 'Référent SSI', roleGlobal: 'SSI' },
  { code: 'PAIR', libelle: 'Pair', roleGlobal: 'PAIR', multiple: true },
  { code: 'ARCHI_ENTREPRISE', libelle: "Architecture d'entreprise", roleGlobal: 'EA' },
  { code: 'DPO', libelle: 'DPO', roleGlobal: 'DPO' },
  { code: 'SAM', libelle: 'SAM', roleGlobal: 'SAM' },
  { code: 'PRA', libelle: 'PRA', roleGlobal: 'PRA' },
  { code: 'POSTE_TRAVAIL', libelle: 'Poste de travail', roleGlobal: 'POSTE' },
];

const TYPES_DAT = ['G', 'D', 'C', 'F'];

const ETAPES_DAT = {
  REDACTION: 'Rédaction',
  PRE_TASC_DEMANDEE: 'Pré-TASC demandée',
  PRE_TASC_PLANIFIEE: 'Pré-TASC planifiée',
  TRAITEMENT: 'Traitement des remarques',
  TASC_DEMANDEE: 'TASC demandée',
  TASC_PLANIFIEE: 'TASC planifiée',
  AJOURNE: 'Ajourné',
  VALIDE: 'Validé',
  VALIDE_RESERVE: 'Validé avec réserve',
  NON_VALIDE: 'Non validé',
};

/** Étapes du parcours d'instruction (chapitre 2) pour l'affichage en frise. */
const PARCOURS = [
  { code: 1, libelle: 'Rédaction', etapes: ['REDACTION'] },
  { code: 2, libelle: 'Demande de Pré-TASC', etapes: ['PRE_TASC_DEMANDEE'] },
  { code: 3, libelle: 'Pré-TASC', etapes: ['PRE_TASC_PLANIFIEE'] },
  { code: 4, libelle: 'Traitement', etapes: ['TRAITEMENT'] },
  { code: 5, libelle: 'Passage en TASC', etapes: ['TASC_DEMANDEE', 'TASC_PLANIFIEE', 'AJOURNE'] },
  { code: 6, libelle: 'Décision', etapes: ['VALIDE', 'VALIDE_RESERVE', 'NON_VALIDE'] },
  { code: 7, libelle: 'Suites', etapes: [] },
];

const STATUTS_VERSION = {
  BROUILLON: 'Brouillon',
  SOUMISE: 'Soumise',
  EXAMINEE: 'Examinée en Pré-TASC',
  VALIDEE: 'Validée',
  VALIDEE_RESERVE: 'Validée avec réserve',
  NON_VALIDEE: 'Non validée',
  REMPLACEE: 'Remplacée',
};

const COMITES = { PRE_TASC: 'Pré-TASC', TASC: 'TASC' };

const STATUTS_DEMANDE = {
  BROUILLON: 'Brouillon',
  A_ENVOYER: 'Envoi à relancer',
  ENVOYEE: 'Demande envoyée',
  CONTRE_PROPOSITION: 'Autre date proposée',
  CONFIRMEE: 'Confirmée',
  EXAMINEE: 'Examinée',
  AJOURNEE: 'Ajournée',
  RETIREE: "Retirée de l'ordre du jour",
  ANNULEE: 'Annulée',
};
const DEMANDES_ACTIVES = ['BROUILLON', 'A_ENVOYER', 'ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'];
const DEMANDES_A_PLANIFIER = ['ENVOYEE', 'CONTRE_PROPOSITION'];

const STATUTS_SEANCE = { PLANIFIEE: 'Planifiée', TENUE: 'Tenue', ANNULEE: 'Annulée' };
const STATUTS_CR = { BROUILLON: 'En préparation', A_VISER: 'À viser', VISE: 'Visé', PUBLIE: 'Publié', EN_ERREUR: 'Publication en erreur' };

const STATUTS_AVIS = { ATTENDU: 'Avis attendu', SANS_REMARQUE: 'Sans remarque', AVEC_REMARQUES: 'Avec remarques' };

const STATUTS_REMARQUE = {
  OUVERTE: 'Ouverte',
  REPONDUE: 'Répondue — à vérifier',
  ROUVERTE: 'Rouverte',
  ACCEPTEE: 'Acceptée (close)',
  ECARTEE: 'Écartée par arbitrage',
};
const REMARQUES_OUVERTES = ['OUVERTE', 'REPONDUE', 'ROUVERTE'];

const ISSUES = { VALIDE: 'Validé', VALIDE_RESERVE: 'Validé avec réserve', NON_VALIDE: 'Non validé' };

const STATUTS_RESERVE = { OUVERTE: 'Ouverte', PREUVE_SOUMISE: 'Preuve soumise', LEVEE: 'Levée' };
const STATUTS_ACTION = { OUVERTE: 'Ouverte', FAITE: 'Faite', ANNULEE: 'Annulée' };

const TYPES_FICHE = { SAM: 'SAM', SBD: 'SBD (sécurité)', DPO: 'DPO', SLR_SLA: 'SLR / SLA' };
const STATUTS_FICHE = {
  A_QUALIFIER: 'À qualifier',
  A_FAIRE: 'À faire',
  EN_COURS: 'En cours',
  SOUMISE: 'Soumise',
  TERMINEE: 'Terminée',
  NON_APPLICABLE: 'Non applicable',
};

const STATUTS_PUBLICATION = {
  EN_ATTENTE_LEVEE: 'En attente de levée des réserves',
  A_PUBLIER: 'À publier',
  EN_COURS: 'En cours',
  PUBLIE: 'Publié',
  EN_ERREUR: 'En erreur',
};

const PHASES = ['Opportunité', 'Cadrage', 'Conception', 'Réalisation', 'Déploiement', 'Exploitation'];

const QUESTIONNAIRE_SBD = {
  version: 3,
  majLe: '2026-09-01',
  questions: [
    { id: 'SBD-01', theme: 'Identification', libelle: "Les accès utilisateurs reposent-ils sur l'annuaire d'entreprise et l'authentification forte ?" },
    { id: 'SBD-02', theme: 'Habilitations', libelle: 'Les profils et la revue périodique des habilitations sont-ils définis ?' },
    { id: 'SBD-03', theme: 'Données', libelle: 'Les données sensibles sont-elles chiffrées au repos et en transit ?' },
    { id: 'SBD-04', theme: 'Traçabilité', libelle: 'Les journaux de sécurité sont-ils collectés par le SOC ?' },
    { id: 'SBD-05', theme: 'Exposition', libelle: "Le service est-il exposé sur Internet ? Si oui, derrière quel dispositif de filtrage ?" },
    { id: 'SBD-06', theme: 'Tiers', libelle: "Un prestataire ou un service cloud tiers intervient-il ? Clauses de sécurité contractualisées ?" },
  ],
};

function parametresParDefaut() {
  return {
    id: 'GLOBAL',
    organisation: 'Département Architecture SI',
    boiteTasc: 'tasc@entreprise.example',
    urlApplication: 'http://localhost:3000',
    typesDat: {
      G: { libelle: 'DAT-G' },
      D: { libelle: 'DAT-D' },
      C: { libelle: 'DAT-C' },
      F: { libelle: 'DAT-F' },
    },
    parcours: {
      G: { preTascObligatoire: true, seuilPreTasc: 80, seuilTasc: 80, aConfirmer: false },
      D: { preTascObligatoire: true, seuilPreTasc: 80, seuilTasc: 80, aConfirmer: true },
      C: { preTascObligatoire: true, seuilPreTasc: 80, seuilTasc: 80, aConfirmer: true },
      F: { preTascObligatoire: true, seuilPreTasc: 80, seuilTasc: 80, aConfirmer: true },
    },
    regleRemarqueBloquante: 'EMPECHE', // EMPECHE | AVERTIT
    avisObligatoires: ['REFERENT_SSI'], // rôles d'équipe dont l'avis Pré-TASC est requis avant la TASC
    reglePublicationReserve: 'IMMEDIATE', // IMMEDIATE | APRES_LEVEE
    delegationDecision: true, // le délégataire désigné sur la séance peut entériner
    destinataires: {
      CHEF_PROJET: 'REQUIS',
      ARCHITECTE_SI: 'REQUIS',
      REFERENT_SSI: 'REQUIS',
      PAIR: 'REQUIS',
      DPO: 'SI_APPLICABLE',
      SAM: 'SI_APPLICABLE',
      RESP_SOLUTION: 'INFORME',
      ARCHI_ENTREPRISE: 'INFORME',
      PRA: 'NON',
      POSTE_TRAVAIL: 'NON',
    },
    dureesParDefaut: { PRE_TASC: 60, TASC: 30 },
    lieuParDefaut: 'Salle Vauban — Teams',
    champsObligatoires: {
      SAM: ['avis', 'dateAvis'],
      SBD: ['avisReferent', 'dateAvis'],
      DPO: ['dateTransmission', 'referenceDpo', 'dateRetour'],
      SLR_SLA: ['accordResponsable'],
    },
    referenceDpoExigee: true,
    sourceReferenceDpo: 'Registre des traitements tenu par le DPO',
    sharepoint: {
      dat: { site: 'https://entreprise.sharepoint.com/sites/ArchitectureSI', bibliotheque: 'Dossiers DAT' },
      relectures: { site: 'https://entreprise.sharepoint.com/sites/RelecturesTASC', bibliotheque: 'Relectures historiques' },
      publications: { site: 'https://entreprise.sharepoint.com/sites/ArchitectureSI', bibliotheque: 'DAT publiés' },
      comptesRendus: { site: 'https://entreprise.sharepoint.com/sites/ArchitectureSI', bibliotheque: 'Comptes rendus TASC' },
    },
    protectionPdf: {
      filigrane: true,
      texteFiligrane: 'Diffusion restreinte',
      protectionApresTelechargement: 'À préciser par la SSI',
      signature: false,
    },
    domainesRelecture: ['Architecture applicative', 'Infrastructure', 'Sécurité (SSI)', 'Données', 'Exploitation', 'Réseau', 'Poste de travail', 'Continuité (PRA)', 'Urbanisation', 'Licences (SAM)'],
    entites: ['DSI — Infrastructures', 'DSI — Applications', 'Direction financière', 'Direction des ressources humaines', 'Direction commerciale', 'Direction des opérations'],
    phases: PHASES,
    questionnaireSbd: QUESTIONNAIRE_SBD,
    simulation: { echecCourriel: false, echecSharePoint: false },
  };
}

const LIBELLES_CHAMPS = {
  avis: 'Avis', dateAvis: "Date de l'avis", avisReferent: 'Avis du référent', dateTransmission: 'Date de transmission',
  referenceDpo: 'Référence DPO', dateRetour: 'Date de retour', accordResponsable: 'Accord du responsable',
  objetSaisine: 'Objet de la saisine', interlocuteurId: 'Interlocuteur habilité', perimetreExamine: 'Périmètre examiné',
};

module.exports = {
  ROLES, ROLES_EQUIPE, TYPES_DAT, ETAPES_DAT, PARCOURS, STATUTS_VERSION, COMITES, STATUTS_DEMANDE, DEMANDES_ACTIVES,
  DEMANDES_A_PLANIFIER, STATUTS_SEANCE, STATUTS_CR, STATUTS_AVIS, STATUTS_REMARQUE, REMARQUES_OUVERTES, ISSUES,
  STATUTS_RESERVE, STATUTS_ACTION, TYPES_FICHE, STATUTS_FICHE, STATUTS_PUBLICATION, PHASES, LIBELLES_CHAMPS,
  parametresParDefaut,
};
