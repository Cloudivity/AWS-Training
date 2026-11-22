# ArchiTASC — pilotage des dossiers d'architecture

Prototype d'application web **locale** pour le Département Architecture SI : conduite d'un dossier d'architecture technique (DAT) depuis l'affectation jusqu'à la publication de la décision TASC.

Le responsable du département retrouve, pour chaque projet, **qui intervient**, **quel livrable fait référence** et **ce qui empêche le prochain passage en comité**.

---

## 1. Installation et démarrage

### Sur un PC Windows : paquet d'installation complet (recommandé)

Le paquet `ArchiTASC-installation-windows-v<version>.zip` contient **tout le nécessaire, y compris le moteur Node.js** (aucun logiciel à installer, aucun droit administrateur requis) :

1. Décompresser le zip (si Windows l'a bloqué : clic droit › Propriétés › « Débloquer »).
2. Double-cliquer sur **`Installer ArchiTASC.bat`** : l'application est copiée dans `%LOCALAPPDATA%\Programs\ArchiTASC` et un raccourci **ArchiTASC** est créé sur le Bureau et dans le menu Démarrer.
3. Le raccourci démarre le serveur et **ouvre le navigateur** sur http://localhost:3000. Fermer la fenêtre « ArchiTASC » arrête l'application (les données sont sauvegardées).

Sans installation (mode portable) : double-cliquer sur `demarrer.bat` dans le dossier décompressé. Désinstallation : menu Démarrer › « Désinstaller ArchiTASC » (les données peuvent être conservées). Une réinstallation ou mise à jour conserve le dossier `data`. Le détail figure dans `LISEZMOI-INSTALLATION.txt`.

Le paquet se reconstruit avec `npm run paquet:windows` : le script télécharge le `node.exe` officiel (via le registre npm), **vérifie son empreinte SHA-256 contre celle publiée par nodejs.org**, puis produit le zip dans `dist/`.

### Avec Node.js déjà installé (Windows, macOS, Linux)

**Prérequis : Node.js 18 ou supérieur** ([nodejs.org](https://nodejs.org)). L'application n'a **aucune dépendance npm** : il n'y a rien à installer (pas de `npm install`).

| Système | Lancement |
|---|---|
| Windows | double-cliquer sur `demarrer.bat` |
| macOS / Linux | `sh demarrer.sh` (ou `./demarrer.sh`) |
| Toute plateforme | `npm start` ou `node server/index.js --ouvrir` |

Puis ouvrir **http://localhost:3000** (ouvert automatiquement par les lanceurs).

Au premier lancement, un jeu de démonstration réaliste est créé (7 projets, 9 DAT, séances passées et à venir, remarques, décisions, réserves, PDF publiés…), avec des dates calculées par rapport au jour courant.

### Couleurs

L'interface, les PDF et les exports Excel reprennent une palette inspirée de l'identité Safran : **bleu Safran `#1999D4`** (accents, indicateurs) avec une nuance foncée `#137AAD` pour les boutons et liens (contraste accessible), et **gris Safran `#4F5468`** (navigation, en-têtes). La charte officielle étant en accès restreint, ces valeurs proviennent de références publiques du logo : elles sont regroupées en tête de `public/css/app.css` (variables `--marque-…`) pour être remplacées par les codes du kit graphique officiel.

### Options

| Option | Effet |
|---|---|
| `--port=3001` | change le port (variable `PORT`) |
| `--stockage=xml` | **défaut** : données en mémoire, sauvegardées à chaque modification dans `data/architasc-base.xml` |
| `--stockage=xlsx` | données en mémoire, sauvegardées dans un classeur Excel `data/architasc-base.xlsx` (un onglet par collection) |
| `--stockage=memoire` | mémoire seule, rien n'est écrit (données perdues à l'arrêt) |
| `--fichier=chemin` | fichier de données à utiliser (variable `FICHIER_DONNEES`) |
| `--reinitialiser` | archive le fichier existant et recrée le jeu de démonstration |
| `--ouvrir` | ouvre le navigateur une fois le serveur prêt ; si ArchiTASC tourne déjà, ouvre simplement le navigateur dessus |

Raccourcis : `npm run start:xlsx`, `npm run start:memoire`, `npm run reinitialiser`.
Une copie `.bak` du fichier est conservée à chaque sauvegarde. L'écran *Administration › Données* permet aussi de télécharger une sauvegarde XML/Excel, de la restaurer et de réinitialiser la démonstration.

### Comptes de démonstration

Il n'y a pas d'authentification dans le prototype : le **sélecteur en haut à droite** permet d'endosser chaque profil pour tester les habilitations.

| Personne | Rôle | À essayer |
|---|---|---|
| Claire Martin | Responsable de département | tableau de bord, création de projet, réaffectations, arbitrages |
| Thomas Bernard | Architecte | demande de TASC « Migration Citrix interne », réponses aux remarques |
| Sophie Lefèvre | Architecte | seuil à 79 %, réserves, brouillon v2.1 et PDF publié v1.2 |
| Nadia Rousseau | Secrétariat TASC | demandes à planifier, chevauchements, reports, tenue de séance, CR |
| Philippe Garnier | Présidence | décisions, visa des CR, levée de réserves |
| Karim Benali / Émilie Laurent / Lucas Petit | SSI / DPO / SAM | avis, remarques, fiches métier |
| Laura André | Cheffe de projet | contributeur autorisé : détail DPO masqué |
| Paul Henry | Chef de projet d'un seul projet | utilisateur hors périmètre (confidentialité) |
| Marc Dubois | Administrateur | règles de gouvernance, annuaire, reprise Excel, simulation d'incidents |

L'écran **Guide et recette** reprend ces profils et déroule pas à pas les scénarios A1 à A8.

---

## 2. Couverture du cahier des charges

| Chapitre | Ce que fait l'application |
|---|---|
| **1. Portefeuille et fiche projet** | Création / reprise avec identifiant stable, détection de doublon, affectation et réaffectation avec historique des périodes. Fiche projet : synthèse (prochain comité, point bloquant, dernière mise à jour), équipe (annuaire, cumul de rôles, suppléant, « À affecter »), livrables (brouillon distinct de la version validée, lien Word, PDF publié), fiches métier, séances (dates souhaitée / confirmée / effective, reports et motifs), actions et journal chronologique. |
| **Recherche et espaces** | Recherche par code, nom, référence DPO (si habilité), responsable solution, architecte, chef de projet, SSI ; filtres combinables (type de DAT, état de fiche, décision, période de comité). « Mon travail » : chaque rôle voit projet, prochaine action, échéance et personne attendue. |
| **2. Instruction du dossier** | Avancement 0–100 % tracé (auteur, date). Seuil de Pré-TASC (80 % pour DAT-G, paramétrable par type). Relecture : remarques (domaine, section, bloquant, responsable, échéance), avis « Sans remarque », absence de réponse visible, réponse corrigée / non reprise avec version corrigée, acceptation ou réouverture. Contrôle avant TASC : une remarque bloquante ouverte empêche la présentation ; une remarque écartée exige un arbitrage motivé. Décision par version examinée (Validé / Validé avec réserve / Non validé), ajournement sans décision. Réserves avec preuve et autorité de levée. Nouveau passage = nouvelle inscription et nouvelle décision. |
| **3. Réservation et séances** | « Demander une Pré-TASC / TASC » : courriel prérempli (boîte TASC, requis / informés selon applicabilité), vérification avant envoi, « Demande envoyée », journalisation des envois et échecs, relance sans doublon. Planification : créneau, autre date proposée, affectation à une séance, ordre du jour, signalement des chevauchements. Report (créneau initial, motif, nouveau créneau), annulation, invitations `.ics`. Tenue de séance : présents / excusés, points examinés, décisions, actions, réinscription sans ressaisie. |
| **4. Fiches métier** | Formulaires SAM (plusieurs produits), SBD (questionnaire maintenu et versionné par la SSI), DPO (« En attente de référence », détail restreint), SLR/SLA (écart calculé, ex. 99,9 % demandé / 99,5 % proposé = écart à arbitrer). États À qualifier / À faire / En cours / Soumise / Terminée / Non applicable (motif), champs obligatoires paramétrables, demande de complément, **instantané figé** de ce qui a été présenté en TASC. |
| **5. Documents et publication** | Deux sites SharePoint paramétrés séparément (simulés dans `data/sharepoint/`). Version exacte identifiée ou copie figée à la soumission ; écart de source signalé, substitution explicite ou maintien motivé. PDF de référence (projet, type, version, décision, date, filigrane, édition figée, empreinte), conversion du contenu `.docx`, échec explicite pour un ancien `.doc`. États À publier / En cours / Publié / En erreur, reprise idempotente, rectificatifs reliés. Compte rendu : préparation, visa, PDF, extraits par projet, diffusion du lien. |
| **6. Pilotage et habilitations** | Tableau de bord à date et par période ; **chaque chiffre ouvre sa liste détaillée** avec le même périmètre. Indicateurs conformes aux définitions (révisions = un livrable, séances vs passages, dernière décision, DAT jamais examinés, délai de réservation, réserves échues, taux de fiches avec dénominateur et « Sans objet »). Habilitations appliquées aux écrans, recherches, compteurs, exports et liens ; journal d'audit (auteur, rôle, date, avant / après) ; **conflit de modification signalé avant écrasement**. |
| **7. Reprise et recette** | Modèle Excel de reprise, analyse préalable (doublons, références DPO manquantes, documents orphelins, personnes inconnues), conservation de l'original et mention « détail repris / consultable dans Excel ». **Tests automatisés A1 à A8** (`npm test`). |

### Arbitrages « avant réalisation » rendus paramétrables

Plutôt que de figer des choix non encore arbitrés, l'écran **Administration › Règles de gouvernance** les expose : parcours et seuils des DAT-D/C/F (marqués « à confirmer »), avis obligatoires avant TASC, délégation de décision, traitement des réserves avant publication (immédiate ou après levée), règle de la remarque bloquante, profil de protection PDF, destinataires par rôle, champs obligatoires des fiches, exigence et source de la référence DPO. Chaque modification est tracée au journal.

### Enrichissements proposés

- **Simulation d'incidents** (messagerie, dépôt SharePoint) pour rejouer les cas d'échec (A6) sans infrastructure.
- **Notifications** dans l'application, en plus des courriels (consultables et téléchargeables en `.eml`).
- **Calendrier** mensuel des séances et invitations `.ics` (création, report, annulation).
- **Exports Excel** du portefeuille et du registre de relecture, respectant les habilitations.
- **Sauvegarde / restauration** XML ou Excel et réinitialisation de la démonstration.
- Matrice des habilitations consultable, frise du parcours d'instruction sur chaque DAT.

---

## 3. Tests

```bash
npm test
```

Les 12 tests (`tests/recette.test.js`) rejouent les scénarios de recette **A1 à A8** du chapitre 7 sur les services métier, plus la persistance XML sans perte, la détection de conflit, la relance de courriel sans doublon et la reprise Excel.

---

## 4. Architecture

```
architasc/
├── server/                 Backend Node.js sans dépendance
│   ├── index.js            Démarrage (options, port, stockage)
│   ├── app.js              Assemblage : dépôt, persistance, HTTP
│   ├── core/               Socle : HTTP, XML, ZIP, Excel (.xlsx), Word (.docx), PDF
│   ├── data/               Dépôt en mémoire (verrouillage optimiste), persistance XML / Excel / mémoire, jeu de démo
│   ├── domain/             Règles métier : projets, demandes, séances, relecture, décisions, fiches,
│   │                       publications, pilotage, reprise, habilitations, référentiels
│   ├── services/           Adaptateurs simulés : messagerie, SharePoint
│   └── api/routes.js       API REST (JSON)
├── public/                 Interface web (Vue 3 embarqué, sans CDN ni compilation)
├── outils/                 Construction du paquet d'installation Windows (Node.js embarqué)
├── tests/                  Tests de recette A1–A8
├── docs/                   Architecture détaillée et feuille de route
└── data/                   Données générées (base XML/Excel, dépôts SharePoint simulés)
```

Les règles de gestion sont **uniquement** dans `server/domain/` ; l'API et l'interface ne font que les appeler. Le passage à une application d'entreprise consiste à remplacer les adaptateurs (dépôt → base de données, `services/` → Microsoft Graph, SMTP/Exchange, conversion PDF) sans réécrire le métier. Voir [`docs/architecture.md`](docs/architecture.md) et [`docs/feuille-de-route.md`](docs/feuille-de-route.md).

## 5. Limites assumées du prototype

- Pas d'authentification : le sélecteur d'utilisateur remplace le SSO.
- SharePoint et la messagerie sont simulés (fichiers dans `data/sharepoint/`, boîte d'envoi interne).
- La conversion Word → PDF reprend le contenu textuel et les tableaux d'un `.docx` ; schémas et mise en page ne sont pas reproduits (avertissement dans le PDF).
- Le PDF porte un filigrane et des métadonnées ; le chiffrement / la signature restent à préciser par la SSI.
- Mono-utilisateur technique (un seul processus) ; les conflits entre onglets ou utilisateurs sont néanmoins détectés.
