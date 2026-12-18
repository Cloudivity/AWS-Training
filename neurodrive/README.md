# NeuroDrive 1.0 — version Windows 10

Assistant personnel de motivation et d'apprentissage, d'après la spécification fonctionnelle
*NeuroDrive V1.0*. Premier cas d'usage : la préparation de la certification
AWS Solutions Architect Professional.

L'application s'exécute **entièrement sur le poste**. Un petit serveur Node.js écoute sur
`127.0.0.1:3717`, l'interface s'ouvre dans une fenêtre d'application Microsoft Edge, et un
compagnon PowerShell gère l'icône de notification, les messages flottants, le bandeau de
session, les bureaux virtuels et la dictée. Les données sont chiffrées sur le disque. Les
fonctions essentielles marchent sans connexion.

![Accueil](captures/1-accueil.png)

## Installer sous Windows 10

1. Construire le paquet (ou récupérer `NeuroDrive-installation-windows-v1.1.0.zip`) :
   `npm run paquet:windows`. Le paquet contient l'application, le moteur Node.js officiel
   (`runtime/node.exe`, empreinte SHA-256 vérifiée) et le SDK Claude pour le coach IA facultatif.
2. Sur le poste Windows, extraire l'archive, puis double-cliquer sur **Installer NeuroDrive.bat**.
   - Aucun droit administrateur n'est demandé.
   - L'application s'installe dans `%LOCALAPPDATA%\Programs\NeuroDrive`.
   - Des raccourcis sont créés sur le Bureau et dans le menu Démarrer.
   - Le lancement à l'ouverture de session est facultatif.
3. Mises à jour : relancer l'installateur d'une version plus récente. Le dossier `data` est conservé.
4. Désinstallation : menu Démarrer > *Désinstaller NeuroDrive*. On choisit de garder ou non ses données.

Le détail pour l'utilisateur final est dans [LISEZMOI-INSTALLATION.txt](LISEZMOI-INSTALLATION.txt).

## Développer

Node.js 20 ou plus récent. Aucune dépendance n'est nécessaire pour faire tourner l'application. `npm install` ajoute seulement le SDK Claude, utilisé par le coach IA facultatif.

```bash
npm start              # http://127.0.0.1:3717 — données chiffrées dans data/
npm run start:demo     # en mémoire, intégrations Windows simulées
npm test               # tests de recette (critères d'acceptation de la spécification)
npm run paquet:windows # dist/NeuroDrive-installation-windows-v<version>.zip
```

Options du serveur :

| Option | Rôle |
|---|---|
| `--port=3717` | Port d'écoute. |
| `--stockage=chiffre\|clair\|memoire` | Mode de stockage. Par défaut : `chiffre`. |
| `--donnees=<dossier>` | Dossier des données. |
| `--ouvrir` | Ouvre la fenêtre au démarrage. |
| `--arriere-plan` | Démarre sans fenêtre. |
| `--simulation` | Simule les intégrations Windows. C'est automatique hors Windows. |
| `--reinitialiser` | Met de côté les données actuelles et repart de l'exemple. |
| `--lanceur` | Relance le serveur en arrière-plan, sans console, et rend la main. C'est le mode utilisé par les raccourcis Windows. |

## Correspondance avec la spécification

| Exigence | Où |
|---|---|
| SF01 Objectifs (vision → certification → compétence → semaine) | Objectifs · `server/domain/objectifs.js` |
| SF02 Formations, chapitres, redondances, parcours principal, point de reprise | Formations · `catalogue.js` |
| Labs : laboratoires pratiques (lien, plateforme, durée, services, environnement, nettoyage), lancés en session Focus | Labs · `labs.js` |
| SF03 Disponibilité mentale (facultative, « Passer ») | Accueil · `disponibilite.js` |
| SF04 « Je n'arrive pas à commencer » (bouton permanent, une micro-action à la fois) | En-tête · `activation.js` |
| SF05 Planification sans dette (semaine type 4 h 30, alléger, pause choisie) | Planning · `planning.js` |
| SF06 Modes Pomodoro : 5 · 10/5 · 15/5 · 25/5 · 50/10 · 90/15 | Focus · `focus.js` |
| SF07 Progression : exposition et maîtrise séparées | Progrès · `progression.js` |
| SF08 Points jamais retirés | Progrès > Points · `points.js` |
| SF09 Coach (bienveillant, stimulant, rationnel, mentor Cloud), sans diagnostic | Accueil · `coach.js`, `ia.js` |
| SF10 Messages flottants Windows (Commencer 5 min / Reporter / Ignorer) | `rappels.js`, `windows/compagnon.ps1` |
| SF11 Bénéfices futurs (30 min × 5 j × 52 sem = 130 h) | Progrès > Bénéfices futurs |
| SF12 Causes de procrastination et réponse adaptée | Je bloque · `referentiel.js` |
| SF13 Cartographie service × 8 dimensions, import de fiches Markdown/PDF | Cartographie · `cartographie.js`, `core/pdf-texte.js` |
| SF14 Répétition espacée (J1, J3, J7, J14, J30…) | Révisions · `revisions.js` |
| SF15 Journal vocal, confirmation des commandes ambiguës | Journal · `journal.js`, `windows/dictee.ps1` |
| SF16 Analyse comportementale (nombre d'observations, corrélation ≠ causalité) | Progrès > Ce qui m'aide · `analyse.js` |
| SF17 Anti-abandon : seuils 1/2/3/5/7/14 jours, suspendus pendant une pause | Accueil · `coach.js`, `rappels.js` |
| SF18 Automatisation Windows : bureau virtuel, ressources, VLC, OneNote, mode manuel | Focus · `automatisation.js`, `plateforme/` |

Les critères d'acceptation sont vérifiés par [`tests/recette.test.js`](tests/recette.test.js) :

- démarrage en deux actions au plus ;
- blocage : une micro-action, arrêt sans pénalité ;
- session manquée sans dette ;
- VLC : les vidéos en pause restent en pause, les autres sont mises en pause ;
- « vu » distinct d'« évalué » ;
- horaires silencieux et désactivation respectés ;
- export et suppression des données ;
- fonctionnement hors ligne ;
- sécurité locale et chiffrement.

## Données et confidentialité

- **Chiffrement.** `data/neurodrive.dat` est chiffré en AES-256-GCM. La clé est protégée par
  Windows DPAPI et liée au compte (`data/cle.dpapi`). L'écriture est atomique et une copie
  `.bak` est gardée. Un fichier illisible est mis de côté (`.illisible-<date>`), jamais écrasé.
- **Sécurité locale.** Le serveur n'écoute que sur 127.0.0.1. L'en-tête `Host` est vérifié. Un
  jeton est tiré à chaque lancement et toutes les API l'exigent. Une politique CSP stricte
  s'applique et aucune ressource externe n'est chargée.
- **Export, import et suppression.** Paramètres > Données et confidentialité. L'export est un
  JSON lisible, sans la clé API.
- **Désactivés par défaut.** La surveillance des applications (messages en cas de distraction)
  et l'assistant IA restent désactivés tant que l'utilisateur ne les a pas explicitement acceptés.
- **Dictée.** La dictée utilise la reconnaissance vocale de Windows (System.Speech), hors
  connexion. Le micro n'est ouvert que pendant la dictée, et aucun son n'est enregistré.

## Coach IA facultatif (Claude)

Sans IA, le coach fonctionne avec des messages locaux. Une fois activé dans Paramètres > Coach
et assistant IA, avec consentement, NeuroDrive appelle Claude via le SDK officiel
`@anthropic-ai/sdk`. Le modèle se choisit dans les paramètres, avec repli automatique côté serveur en cas de refus.

- **Données envoyées.** Seulement le contexte minimal du message : type de message, titre de
  l'objectif, prochaine activité et durée, service étudié. Jamais le prénom, le journal, les
  rappels, les évaluations ni l'historique.
- **Filtre de sortie.** Toute réponse contenant un vocabulaire médical ou diagnostique est
  écartée au profit du message local.
- **Identifiants.** Deux possibilités :
  - saisir une clé API dans Paramètres, où elle est stockée chiffrée ;
  - laisser NeuroDrive utiliser les identifiants du poste : `ant auth login`, ou à défaut la
    variable `ANTHROPIC_API_KEY`.

## Intégrations Windows

| Intégration | Fonctionnement |
|---|---|
| Lancement | Les raccourcis démarrent directement `runtime\node.exe server\index.js --lanceur`, sans script VBScript, rundll32 ni PowerShell encodé : ce sont des schémas que les antivirus associent aux logiciels malveillants. Un test de recette vérifie qu'ils ne reviennent pas. |
| Fenêtre | Edge en mode application (`--app`, profil séparé). Sinon, le navigateur par défaut. |
| Compagnon (`windows/compagnon.ps1`) | Icône de notification, messages flottants sans vol du focus, bandeau de session, détection d'inactivité (réglable), observation de l'application au premier plan seulement avec consentement, bascule de bureau virtuel (Ctrl+Win+flèches, nom lu dans le registre). |
| VLC | Lancé à la position enregistrée, avec une interface HTTP locale protégée par un mot de passe aléatoire. Seules les instances *en lecture* sont mises en pause (`pl_forcepause`) ; celles en pause ne sont jamais relancées. Une instance ouverte à la main est signalée, ou pilotée si son interface web est configurée. |
| OneNote, ressources | Ouverts par association de fichiers ou d'URL. |
| Mode manuel | Rien n'est ouvert : la liste des étapes s'affiche. |

Hors Windows, et avec `--simulation`, ces intégrations sont simulées. C'est ainsi que les tests
s'exécutent.

## Captures

| | |
|---|---|
| ![Je n'arrive pas à commencer](captures/2-je-n-arrive-pas-a-commencer.png) | ![Session Focus](captures/3-session-focus.png) |
| ![Formation et reprise](captures/4-formation-et-reprise.png) | ![Progrès](captures/5-progres-exposition-maitrise.png) |
| ![Planning](captures/6-planning-sans-dette.png) | ![Cartographie](captures/7-cartographie-cloud.png) |
| ![Journal vocal](captures/8-journal-vocal.png) | ![Révisions](captures/9-revisions-espacees.png) |
| ![Coach et IA](captures/10-parametres-coach-ia.png) | ![Message flottant](captures/11-message-flottant.png) |
| ![Labs](captures/12-labs.png) | ![Fiche d'un lab](captures/13-fiche-lab.png) |

Architecture détaillée : [docs/architecture.md](docs/architecture.md).
