# Architecture de NeuroDrive (Windows 10)

## Principes

1. **Local d'abord.** Tout s'exécute sur le poste. Le serveur Node.js n'écoute que sur
   `127.0.0.1`. Les fonctions essentielles marchent sans connexion. Seul le coach IA, facultatif
   et soumis à consentement, sort du poste.
2. **Aucune dépendance d'exécution.** Le serveur n'utilise que les modules natifs (`http`, `fs`,
   `crypto`, `zlib`, `child_process`). Le SDK Claude (`@anthropic-ai/sdk`) est chargé à la
   demande : s'il est absent, le coach utilise ses messages locaux. L'interface embarque Vue 3
   (`public/js/vendor/`) et ne charge aucune ressource externe.
3. **Règles métier isolées.** Chaque exigence SF01 à SF18 vit dans `server/domain/`. Les
   fonctions reçoivent l'application (`app` : dépôt, horloge, plateforme, paramètres) et
   n'accèdent à Windows qu'à travers l'adaptateur de plateforme.
4. **Plateforme remplaçable.** `server/plateforme/index.js` fournit deux adaptateurs :
   - un adaptateur Windows : compagnon PowerShell, VLC, Edge, registre ;
   - un adaptateur simulé, qui journalise les demandes. Il est utilisé hors Windows et par les tests.
5. **Horloge injectable.** Les tests rejouent des journées entières : sessions manquées,
   horaires silencieux, seuils d'interruption.
6. **Aucune culpabilisation par construction.** Aucune fonction ne retire de points. Le planning
   ne reporte jamais une séance manquée. Les messages passent par un filtre de vocabulaire
   médical ou diagnostique (`coach.INTERDITS`).

## Processus et flux

```
┌──────────────────────┐  HTTP 127.0.0.1:3717   ┌──────────────────────────┐
│ Fenêtre Edge (--app) │ ─────────────────────▶ │ Serveur Node.js          │
│ SPA Vue 3 (public/)  │  jeton par lancement   │ server/index.js          │
└──────────────────────┘                        │  ├─ api/routes.js        │
                                                │  ├─ domain/* (SF01–SF18) │
┌──────────────────────┐  JSON par lignes       │  ├─ data/ (dépôt chiffré)│
│ compagnon.ps1        │ ◀────────────────────▶ │  └─ plateforme/          │
│ icône, messages,     │  stdin / stdout        │       ├─ Windows         │
│ bandeau, bureaux     │                        │       └─ simulée         │
└──────────────────────┘                        └────────────┬─────────────┘
                                                             │ HTTP local + mot de passe aléatoire
                                                       ┌─────▼─────┐
                                                       │ VLC (n)   │
                                                       └───────────┘
```

- **Démarrage.** Les raccourcis lancent `runtime\node.exe server\index.js --lanceur --ouvrir`, en
  fenêtre réduite. Le mode lanceur relance le serveur détaché et sans console
  (`detached`, `windowsHide`), puis se termine. Avec `--arriere-plan`, au démarrage de Windows,
  seule l'icône de notification apparaît.
  La version 1.0.0 passait par un script `NeuroDrive.vbs` exécuté par `wscript.exe`. Un antivirus
  l'a bloqué : ce schéma est typique des logiciels malveillants. Les lancements évitent aussi
  rundll32, PowerShell encodé (`-EncodedCommand`) et `-WindowStyle Hidden` ; un test de recette
  le vérifie.
- **Boucle (30 s).** Elle fait avancer les sessions Focus (fin de cycle, pause, attente). Elle
  évalue aussi les messages flottants, compte tenu de plusieurs éléments :
  - les horaires silencieux ;
  - les pauses choisies et la suspension ;
  - l'intervalle minimal et la session prévue ;
  - l'inactivité ;
  - les seuils d'interruption.
- **Compagnon.** Il reçoit des commandes (`message`, `bandeau`, `surveillance`, `bureau`…) et
  renvoie des événements :
  - réponses aux messages ;
  - activité et application au premier plan, si l'utilisateur y a consenti ;
  - actions de l'icône.

  Quand il est indisponible, les messages s'affichent dans la fenêtre de l'application.
- **Interface.** Elle interroge `/api/etat` toutes les 15 s et `/api/interface` toutes les 4 s.
  Ce second appel ouvre l'écran demandé depuis l'icône : *Commencer 5 minutes* ou *Je n'arrive
  pas à commencer*.

## Couches

| Couche | Fichiers | Rôle |
|---|---|---|
| Présentation | `public/js/main.js`, `views/*.js`, `composants.js` | SPA Vue 3 (gabarits compilés à l'exécution), routage par ancre, graphiques SVG accessibles (tableau équivalent) |
| API | `server/api/routes.js`, `server/core/http.js` | REST JSON, contrôle de l'hôte et du jeton, CSP, fichiers statiques |
| Métier | `server/domain/*.js` | une exigence par module (voir le README) |
| Plateforme | `server/plateforme/index.js`, `vlc.js`, `windows/*.ps1` | compagnon, VLC, Edge, OneNote, bureaux virtuels, dictée, démarrage automatique |
| Données | `server/data/store.js`, `persistence.js`, `seed.js`, `server/core/chiffrement.js` | collections en mémoire, persistance chiffrée, données d'exemple et de démonstration |

## Modèle de données

Les collections du dépôt :

| Collection | Contenu |
|---|---|
| `objectifs` | Hiérarchie vision > certification > compétence > semaine, échéance, bénéfices, critères, objectif principal, formations liées. |
| `formations` | Formateur, rôle (principal ou complémentaire), chapitres, ressources, bureau virtuel, position de reprise. Pour chaque chapitre : type, durée, statut, position, fichier vidéo, services. |
| `labs` | Laboratoires pratiques : lien, plateforme, auteur, durée, niveau, environnement (bac à sable, compte AWS, poste), coût, services, ressources à supprimer, bureau virtuel, ressources, OneNote, statut, note de reprise. |
| `sessions` | Mode Pomodoro, cycles, minutes effectives, origine (accueil, message flottant, blocage, planning, vocal), activité (chapitre ou lab), point d'arrêt, résultat. |
| `activations` | Parcours « Je n'arrive pas à commencer » : cause, micro-actions proposées et réalisées, arrêt sans pénalité. |
| `checkins` | Disponibilité mentale facultative : énergie, motivation, concentration. |
| `services`, `fiches` | Cartographie : niveau par dimension (0 à 3), notes, mesures ; fiches importées (Markdown ou PDF) et cartes générées. |
| `cartes` | Répétition espacée : échéance, intervalle, historique des réponses, état de vérification (« à vérifier » ou « vérifiée », avec URL de documentation). |
| `journal`, `rappels` | Entrées du journal vocal (transcription validée uniquement) ; rappels datés. |
| `messages` | Messages flottants émis et réponses : commencer, reporter, ignorer. |
| `points` | Événements de points, ajoutés et jamais retirés. |

Un singleton `parametres` porte en outre les réglages :

- profil, coach et IA (la clé est chiffrée) ;
- messages flottants, interruptions, durées, points, automatisation, dictée, démarrage ;
- planning (semaine type, contraintes) et pauses choisies.

## Sécurité

| Mesure | Détail |
|---|---|
| Écoute | `127.0.0.1` uniquement. Un en-tête `Host` autre que `127.0.0.1:<port>` ou `localhost:<port>` reçoit 421, ce qui protège du rebinding DNS. |
| Jeton | Tiré à chaque lancement, injecté dans la page (`<meta>`) et exigé par l'en-tête `x-neurodrive-jeton` sur toute l'API, sauf `/api/ping`. |
| CSP | `default-src 'self'`, pas de script en ligne, `frame-ancestors 'none'`. |
| Fichiers | Les chemins statiques sont normalisés : un chemin qui sort de `public/` reçoit 404. |
| Données au repos | AES-256-GCM. La clé est protégée par DPAPI (portée utilisateur) ou, à défaut, stockée localement. Un fichier altéré n'est jamais écrasé : il est renommé `.illisible-<date>` et une alerte s'affiche. |
| VLC | L'interface HTTP de chaque instance lancée par NeuroDrive écoute sur un port libre de `127.0.0.1`, avec un mot de passe aléatoire. |
| Consentements | Observation de l'application au premier plan, titres de fenêtres, assistant IA et dictée en ligne : désactivés tant qu'ils n'ont pas été acceptés, retirables à tout moment. |

## Paquet Windows

`outils/paquet-windows.js` produit `dist/NeuroDrive-installation-windows-v<version>.zip` :

- il récupère `node.exe` officiel (paquet npm `node-win-x64`) et vérifie son SHA-256 par rapport
  à `SHASUMS256.txt` de nodejs.org ;
- il joint les modules de production (SDK Claude), sans fichiers de types ni cartes de sources ;
- il exclut `data/`, `captures/` et `dist/`.

Les scripts `.bat` et `.ps1` sont en CRLF, et les `.ps1` en UTF-8 avec BOM pour Windows
PowerShell 5.1. Un test de recette le vérifie, et `.gitattributes` le garantit.
