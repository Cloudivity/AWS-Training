# Feuille de route : du prototype local à l'application d'entreprise

Le prototype valide les parcours, les règles et les écrans avec les utilisateurs. La cible d'entreprise conserve le modèle métier (`server/domain/`) et remplace les adaptateurs.

## Étape 1 — Valider le métier avec le prototype (en cours)

- Ateliers par profil à partir des comptes de démonstration et des scénarios A1–A8.
- Rendre les **arbitrages** du chapitre 7 directement dans *Administration › Règles de gouvernance* : parcours DAT-D/C/F, avis obligatoires, délégations, réserves avant publication, protection PDF, destinataires, source du numéro DPO.
- Rapprocher les champs des formulaires SAM / SBD / DPO / SLR-SLA des classeurs réellement utilisés, avec chaque propriétaire métier.
- Tester la **reprise** sur des classeurs réels (modèle fourni) et faire valider les anomalies détectées.

## Étape 2 — Industrialisation

| Sujet | Prototype | Cible proposée |
|---|---|---|
| Données | mémoire + XML / Excel | PostgreSQL (ou SQL Server) ; la couche `store.js` devient un dépôt SQL avec la même révision `_rev` pour le verrouillage optimiste |
| Identité | sélecteur d'utilisateur | SSO Microsoft Entra ID (OIDC), rôles par groupes ; annuaire synchronisé |
| SharePoint | dossier `data/sharepoint/` | Microsoft Graph : versions de fichiers (identification exacte de la version soumise), bibliothèques DAT / relectures / publications / CR, droits par périmètre |
| Messagerie | boîte d'envoi simulée | Exchange Online via Graph ou SMTP relais ; invitations calendrier natives ; file d'envoi avec clé d'idempotence (déjà présente) |
| Conversion PDF | extraction texte `.docx` | conversion fidèle (Graph `?format=pdf`, ou LibreOffice / Gotenberg) ; contrôle des tableaux, schémas et annexes |
| Protection PDF | filigrane + métadonnées | selon décision SSI : étiquettes de confidentialité (Purview / MIP), signature électronique, chiffrement |
| Interface | Vue 3 embarqué | même code Vue avec outillage (Vite, TypeScript), tests de composants |
| Exploitation | processus local | conteneur, journalisation centralisée, sauvegardes, supervision |
| Sécurité | — | revue SBD de l'application elle-même, journal d'audit immuable, RGPD (durées de conservation) |

## Étape 3 — Extensions possibles

- Tableau de bord de tendances (évolution mensuelle des passages, délais moyens par type de DAT).
- Notifications Teams pour les demandes à planifier et les échéances.
- Signature du visa du compte rendu.
- Connexion au registre des traitements du DPO pour récupérer automatiquement la référence.
- API ouverte pour le PPM / l'outil de gestion de portefeuille de l'entreprise.
