# Architecture du prototype ArchiTASC

## Principes

1. **Zéro dépendance** côté serveur : uniquement les modules natifs de Node.js (`http`, `fs`, `zlib`, `crypto`). Les formats XML, ZIP, XLSX, DOCX et PDF sont produits et lus par de petites bibliothèques internes (`server/core/`).
2. **Métier isolé** : toutes les règles du cahier des charges sont dans `server/domain/`. Chaque fonction reçoit l'application (`app`) et un contexte (`ctx` : utilisateur, rôles, horloge), vérifie les habilitations, applique la règle, journalise.
3. **Adaptateurs remplaçables** : dépôt de données, persistance, messagerie et SharePoint sont derrière des interfaces simples.
4. **Horloge injectable** : le contexte porte la date courante ; le jeu de démonstration est construit en rejouant le processus réel avec des dates passées.

## Couches

| Couche | Fichiers | Rôle |
|---|---|---|
| Présentation | `public/` | SPA Vue 3 (module ES embarqué), routage par ancre, composants maison |
| API | `server/api/routes.js`, `server/core/http.js` | REST JSON, cookie d'utilisateur, téléchargements |
| Métier | `server/domain/*.js` | règles, habilitations, vues composées, indicateurs |
| Services | `server/services/courriel.js`, `sharepoint.js` | envois idempotents, dépôts idempotents, simulation de pannes |
| Données | `server/data/store.js`, `persistence.js` | collections en mémoire, révisions (`_rev`), instantanés XML / XLSX |

## Modèle de données (collections)

| Collection | Contenu principal |
|---|---|
| `projets` | identifiant stable, intitulé, entité, objectif, phase, statut, architecte référent + historique des affectations, équipe (rôle, titulaire, suppléant) |
| `dats` | type G/D/C/F, titre, propriétaire + historique, lien Word, avancement + historique, étape, version courante, version de référence, dernière décision |
| `versions` | numéro, statut, identifiant SharePoint, copie figée, empreinte, substitutions, écart de source |
| `demandes` | inscription à un comité : version candidate, date souhaitée / confirmée / effective, séance, ordre, reports, destinataires, relecteurs, décision, ajournement, retrait |
| `seances` | type, date, heure, durée, lieu, présidence / délégataire, présents / excusés, reports, compte rendu (statut, visa, documents, extraits) |
| `avis`, `remarques` | registre de relecture : avis attendus ou rendus, remarques, réponses, vérifications, réouvertures, arbitrages |
| `decisions`, `reserves`, `actions` | issue par version examinée, motifs, suite, instantané présenté ; réserves (preuves, levée) ; actions |
| `fiches` | SAM, SBD, DPO, SLR/SLA : statut, propriétaire, échéance, DAT couverts, données métier, compléments |
| `publications`, `documents` | états de publication, éditions (rectificatifs reliés), tentatives ; documents déposés (URL SharePoint, empreinte SHA-256) |
| `courriels`, `notifications`, `journal` | boîte d'envoi idempotente, notifications in-app, audit (auteur, rôles, avant / après, sensible) |
| `parametres`, `personnes` | règles de gouvernance, référentiels, SharePoint, questionnaire SBD ; annuaire et rôles |

Chaque enregistrement porte `_rev`, `_cree`, `_creePar`, `_maj`, `_majPar`. Une mise à jour envoyée avec une révision périmée est refusée (HTTP 409) : le conflit est signalé avant écrasement.

## Habilitations

- **Vue globale** : responsable de département, secrétariat, présidence, administrateur.
- **Vue par projet** pour les autres profils : membre de l'équipe (titulaire ou suppléant), architecte référent, propriétaire d'un DAT, relecteur attendu, responsable d'une remarque, réserve, action ou fiche.
- **Détail DPO** : DPO, responsable de département, architectes du projet, interlocuteur habilité.
- Hors périmètre, un projet est « introuvable » (HTTP 404) : il n'apparaît ni dans les listes, ni dans la recherche, ni dans les compteurs, ni dans les exports, ni par lien direct.

## API (extraits)

| Méthode | Route | Usage |
|---|---|---|
| GET | `/api/session` | utilisateur courant, référentiels, paramètres |
| GET/POST | `/api/projets` | portefeuille / création |
| GET | `/api/projets/:id` | fiche projet composée |
| POST | `/api/projets/:id/dats` | création d'un DAT |
| GET | `/api/dats/:id` | dossier DAT complet |
| POST | `/api/dats/:id/demandes` | demande de Pré-TASC / TASC (brouillon) |
| GET | `/api/demandes/:id/courriel` | prévisualisation du courriel et contrôles |
| POST | `/api/demandes/:id/envoi` | envoi confirmé (idempotent) |
| POST | `/api/demandes/:id/confirmation` | confirmation d'un créneau (secrétariat) |
| POST | `/api/demandes/:id/decision` | décision TASC (présidence / délégataire) |
| POST | `/api/seances/:id/points/:demandeId` | examiné / retiré / reporté |
| POST | `/api/seances/:id/cr/publication` | génération et diffusion du compte rendu |
| POST | `/api/publications/:id/publication` | publication / reprise du PDF de référence |
| GET | `/api/tableau-de-bord`, `/api/tableau-de-bord/liste` | indicateurs et listes détaillées |
| GET | `/api/recherche`, `/api/espace` | recherche, espaces de travail |
| GET | `/api/exports/portefeuille.xlsx` | export Excel filtré par habilitations |
| POST | `/api/reprise/analyse`, `/api/reprise/validation` | reprise des classeurs existants |

La liste exhaustive figure dans `server/api/routes.js`.
