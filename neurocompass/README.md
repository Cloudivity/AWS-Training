# NeuroCompass — application Android (MVP)

Assistant personnel adaptatif pour l'anhédonie, le TDAH, la gestion de l'énergie et la reprise de routines,
développé d'après le *Cahier des charges fonctionnel et technique v1.0* (18 novembre 2026).

> Outil d'accompagnement et de suivi, **sans fonction de diagnostic ni promesse thérapeutique**.
> Il ne remplace pas un professionnel de santé.

## Choix structurants

| Sujet | Décision prise pour ce MVP | Raison |
|---|---|---|
| Plateforme | Application Android native (Kotlin, Jetpack Compose, Material 3) | Demande explicite ; le cahier proposait une PWA |
| Hébergement (§13) | **Local-first, 100 % sur l'appareil** | Aucune permission INTERNET : rien ne peut sortir du téléphone |
| Chiffrement (SEC-01) | Base Room chiffrée avec **SQLCipher**, clé aléatoire protégée par l'**Android Keystore** | Chiffrement au repos sans mot de passe à retenir |
| Sauvegardes | Exclues des sauvegardes cloud et des transferts d'appareil | Données de santé |
| Coach IA (Phase 2) | **Coach local déterministe** ; point d'extension `RemoteCoach` prévu, désactivé | EF-07 : l'IA n'est jamais indispensable ; SEC-03 |
| Sommeil (§13) | Déclaratif uniquement | Pas de capteurs ni d'interprétation médicale |
| Connecteurs Microsoft 365 / santé | Non inclus (Phase 4) | Nécessitent l'accord de l'employeur (PSSI) |
| Questionnaires SHAPS / ASRS | Non inclus | Licences et cadre d'usage à vérifier (§08) |

## Fonctionnalités livrées

### Modules (§04)
- **M01 · Cockpit quotidien** : type de journée (télétravail / bureau / repos), mode du jour avec « Pourquoi ? »,
  **une seule prochaine action** (EF-02), au plus 3 priorités, rendez-vous essentiels, Préservation en 1 clic (US-01),
  raccourci Pause.
- **M02 · Observatoire** : check-in en moins de 60 s, 4 curseurs **tous facultatifs** (envie d'agir, plaisir ressenti,
  fatigue, concentration) + sommeil, note et signal de détresse en option ; bouton « Passer » sans conséquence.
- **M03 · Assistant TDAH — « Aide-moi à commencer »** : version 2 minutes → 30 secondes → simple préparation (EF-03),
  minuteur facultatif, session de concentration (rappels suspendus), arrêt sans sanction, point de reprise après
  interruption, découpage en sous-étapes, retour facultatif avant/après (effort, plaisir, sens).
- **M04 · Catalogue d'habitudes** : 17 fiches complètes (source, niveau de preuve A/B/C, déclencheur, durées
  min/standard/max, énergie, contextes, coût, obstacles, précautions, substitution), filtres preuve / durée / énergie /
  contexte, essai en version minimale, refus « Pas pour moi » sans pénalité, historique et utilité personnelle.
- **M05 · Agenda adaptatif** : gabarits télétravail / bureau (trajets) / repos d'après le §07, raccourcis selon le mode,
  bloc « sommeil protégé », report de 30 min ou au lendemain, rendez-vous essentiels, planification d'une tâche dans le
  premier créneau libre, « Replanifier sans sanction ».
- **M06 · Espace professionnel** : projets DAT-G, Citrix, AWS pré-créés ; tâches, sous-étapes, dépendances ;
  **révisions espacées** (boîtes de Leitner) avec cartes AWS de départ.
- **M07 · Santé et vie personnelle** : moments choisis (activité douce, récupération, proches) sans objectif chiffré
  ni suivi des proches.
- **M08 · Coach et bilan** : coach local (débloquer, réorganiser, expliquer, apprendre, bilan) avec garde-fous ;
  bilan hebdomadaire descriptif (jours avec action initiée, activités utiles / neutres / coûteuses, comparaison des
  modes, obstacles, **une seule** modification proposée), graphique de tendances 7/28 jours, export **PDF** et **CSV**.

### Ajouts de la version 1.1
- **Pomodoro (onglet Focus)** : durées réglables de la concentration (5–90 min), de la pause courte (1–30 min),
  de la pause longue (5–60 min) et du nombre de sessions avant la pause longue (2–8) ; préréglages
  (10/5, 15/3, 25/5, 45/10) et durée suggérée selon le mode du jour ; enchaînement automatique des pauses et/ou des
  sessions au choix ; tâche liée ; pause, reprise, arrêt et « passer » sans sanction. Le minuteur est persistant :
  il continue écran éteint ou application fermée (alarme exacte, compte à rebours dans la notification avec actions
  Pause / Arrêter, reprogrammation après redémarrage). Pendant une session, les autres rappels sont suspendus (EF-04),
  et l'alerte de fin reste silencieuse pendant les heures de repos.
- **Gestion de tâches (onglet Tâches)** : ajout rapide en une ligne, vues Aujourd'hui / À venir / Sans date / Toutes /
  Terminées, filtre par projet, tri (priorité, date, durée, création), recherche, section neutre « À reprendre »
  (jamais « en retard »), fiche détaillée (notes, première étape, date prévue, échéance, répétition quotidienne /
  jours ouvrés / hebdomadaire / mensuelle, durée, importance, contexte, projet, dépendance, sous-étapes, pomodoros
  réalisés), actions rapides (aide au démarrage, pomodoro, priorité du jour, report, planification dans l'agenda),
  annulation après « terminer », effacement des tâches terminées.
- Bilan hebdomadaire et export professionnel enrichis du nombre de sessions de concentration.
- Mise à jour sans perte de données depuis la 1.0 (migration Room 1 → 2 testée).

### Ajouts de la version 1.2
- **Vide-tête** : déposer en quelques secondes ce qui occupe l'esprit (une ligne = une pensée, étiquette Perso / Pro
  facultative), depuis l'accueil, l'onglet Tâches, le minuteur (sans quitter la session) ou l'appui long sur l'icône.
  Tri facultatif, une pensée à la fois : en faire une tâche (titre nettoyé, première étape suggérée, date, projet),
  plusieurs tâches, « un jour peut-être » ou « c'est réglé ». Pas de compteur culpabilisant ; les pensées non triées
  depuis 30 jours passent en archives sans être supprimées. Exclu de l'export « sans santé » et de l'export
  professionnel ; proposition douce d'aide si une pensée exprime une détresse.
- **Rituels guidés de 2 minutes** : le matin (check-in, priorités, première action prête) et le soir (ce qui a été
  fait, points de reprise, « demain je commence par… », vide-tête, rappel du coucher). Proposés au bon moment sur
  l'accueil, jamais imposés.
- **Sauvegarde chiffrée et restauration** (OPS-01) : fichier `.ncbackup` chiffré en AES-256-GCM avec une clé dérivée
  du mot de passe (PBKDF2, 210 000 itérations), restauration possible dès l'accueil initial d'un nouveau téléphone.
- **Robustesse** : changement de jour pris en compte quand l'application reste ouverte, journal d'erreurs local
  exportable, clé de signature conservée dans le projet (`app/debug.keystore`) pour que chaque version s'installe
  par-dessus la précédente sans perte de données.
- Mise à jour sans perte depuis la 1.0 et la 1.1 (migrations Room 1 → 2 → 3 testées).

### Ajouts de la version 1.3
- **Compléments alimentaires** (Plus › Compléments, et sur l'accueil) : nom, dose libre, note, une ou plusieurs heures
  de prise, jours choisis ; rappel à l'heure exacte avec, dans la notification, « Pris », « Pas aujourd'hui » ou
  « Dans 15 min » ; confirmation aussi depuis l'accueil ; repère descriptif sur 7 jours, sans série ni objectif.
  Strictement un aide-mémoire : aucun conseil de dose, d'effet ou d'arrêt (§09). Rappels silencieux pendant les
  heures de repos, reprogrammés après redémarrage ou changement d'heure. Données de santé : consentement requis,
  exclues des exports « sans santé » et professionnel.
- **Vide-tête → tâches** : l'application propose de transformer les pensées en tâches juste après un dépôt, et une
  fois par jour sur l'accueil (« Pas aujourd'hui » possible ; jamais en mode Pause ou Préservation).
- **Matrice d'Eisenhower** : deux questions facultatives lors du tri (important ? urgent ?) qui orientent l'action
  (faire aujourd'hui, planifier, alléger ou déléguer, laisser de côté) ; onglet « Matrice » dans Tâches avec
  suggestions de classement ; quadrant modifiable dans la fiche de chaque tâche et pris en compte par le moteur
  pour choisir la prochaine action.
- Mise à jour sans perte depuis toutes les versions précédentes (migrations Room 1 → 2 → 3 → 4 testées).

### Ajouts de la version 1.4
- **Dictée vocale** dans le vide-tête, l'ajout rapide de tâches, la fiche tâche (intitulé et notes) et la saisie rapide
  du minuteur : tu parles, le texte s'affiche puis tu le relis avant de valider. Écoute continue jusqu'à « Terminer »
  (ou deux silences) ; dans le vide-tête, chaque pause crée une nouvelle pensée ; dans les tâches, une phrase comme
  « appeler le plombier et réserver le restaurant » peut être séparée en plusieurs tâches.
- **Confidentialité** : reconnaissance **hors ligne** du téléphone en priorité (Android 12+), l'audio ne quitte pas
  l'appareil ; si le français hors ligne manque, le téléphone lance son téléchargement. Le service vocal en ligne du
  téléphone (souvent Google) n'est utilisé qu'avec un accord explicite, révocable dans Confidentialité. L'audio n'est
  jamais enregistré et l'application ne demande toujours pas l'accès à Internet.

### Ajouts de la version 1.5
- **Deux widgets d'écran d'accueil** : « Vider ma tête » et « Nouvelle tâche ». Un appui ouvre un petit panneau de
  dictée par-dessus l'écran d'accueil (sans ouvrir l'application complète) qui écoute immédiatement. « Enregistrer »
  dépose les pensées dans le vide-tête (une par pause) ou crée la ou les tâches (aujourd'hui par défaut, demain ou
  sans date), affiche une confirmation puis se ferme. Le texte reste modifiable avant l'enregistrement, et le clavier
  prend le relais si la dictée n'est pas disponible. Mêmes règles de confidentialité que la dictée de la 1.4.

### Ajouts de la version 1.6
- **Widget Pomodoro** (3 × 2, redimensionnable) : phase en cours et position dans le cycle, compte à rebours qui
  défile sur l'écran d'accueil sans réveiller l'application (chronomètre système), tâche liée, boutons
  « Démarrer / Pause / Reprendre » et « Arrêter ». Couleur selon l'état (prêt, concentration, pause). Un appui
  ailleurs sur le widget ouvre l'onglet Focus. Le widget se met à jour à chaque changement d'état, y compris
  depuis la notification, à la fin d'une phase et après un redémarrage du téléphone.

### Ajouts de la version 1.7
- **Deuxième widget Pomodoro : icône ronde 1 × 1** affichant la durée de concentration (« 25 » par défaut, ou la
  durée réglée dans Focus). Un appui lance la session ; pendant la session, le cercle affiche le compte à rebours
  (bleu nuit pour la concentration, violet pour une pause) et un nouvel appui met en pause ou reprend. Le grand
  widget de la 1.6 reste disponible ; les deux se mettent à jour ensemble.
- Récepteurs du minuteur et des compléments plus robustes (erreurs consignées dans le journal, jamais de plantage).

### Moteur adaptatif (§06)
Déterministe, versionné (`AdaptiveEngine.VERSION`) et testé. Règles implémentées : **RA-01** (fatigue ≥ 8 ou mauvaise
nuit → Préservation), **RA-02** (tâche reportée ≥ 2 fois → version réduite), **RA-03** (jamais après l'heure du coucher,
jamais de compression du sommeil), **RA-04** (3 propositions sans réponse → proposer pause ou fréquence réduite),
**RA-05** (journée favorable → pas de « dette de productivité »), **RA-06** (détresse → arrêt de l'optimisation et aide
humaine), ainsi que le jour de repos sans transfert automatique des tâches professionnelles.
Chaque recommandation est tracée (règle, version, réponse ; données utilisées seulement avec consentement).

### Confidentialité (SEC-01 à SEC-03, US-07)
Consentements granulaires et historisés, rétention de la traçabilité (30/90/365 j), journal des recommandations,
export JSON complet ou **sans données de santé**, export professionnel CSV **sans aucune donnée de santé**,
suppression totale des données.

### Garde-fous (§09)
Ressources d'aide selon le pays (FR : 3114, 15, 112, SOS Amitié ; BE, CH, CA), contact de confiance choisi,
aucun conseil sur les médicaments / compléments / PPC, aucune affirmation « dopaminergique », formulations facultatives,
zéro série cassée ni classement (UX-03).

## Architecture

```
app/src/main/java/com/neurocompass/app/
├── core/            Logique métier pure Kotlin, testée sur JVM
│   ├── AdaptiveEngine.kt    moteur de règles (§06)
│   ├── TaskShrinker.kt      réduction de tâches (EF-03, RA-02)
│   ├── DayPlanner.kt        gabarits d'agenda et protection du sommeil (§07, RA-03)
│   ├── NotificationPolicy.kt silence, pause, concentration, RA-04
│   ├── Coach.kt / Safety.kt coach local, détection de détresse, ressources d'aide
│   ├── WeeklyReport.kt      bilan hebdomadaire descriptif
│   ├── Exporter.kt          CSV / JSON, export professionnel sans santé
│   ├── Pomodoro.kt          règles du minuteur (phases, cycle, durées)
│   ├── TaskQueries.kt       vues, tri, recherche et récurrence des tâches
│   ├── BrainDump.kt         vide-tête : découpage et suggestion de tâches
│   ├── Backup.kt            sauvegarde chiffrée (AES-GCM + PBKDF2)
│   ├── Eisenhower.kt        matrice d'Eisenhower (classement, suggestions)
│   ├── Supplements.kt       prises de compléments : planning, prochain rappel
│   ├── VoiceText.kt         mise en forme du texte dicté, découpage en tâches
│   └── SpacedRepetition.kt  révisions espacées
├── data/            Room + SQLCipher, entités du §10, dépôt, Pomodoro, gestion de clé Keystore, données initiales
├── notifications/   WorkManager (check-in, rendez-vous essentiels) et alarmes du Pomodoro
├── widget/          widgets d'écran d'accueil (dictée vide-tête et tâches, Pomodoro)
└── ui/              Jetpack Compose : navigation, thème, écrans, dictée vocale (ui/voice)
```

## Construire et installer

Prérequis : JDK 17+ et le SDK Android (plateforme 36).

```bash
cd neurocompass
./gradlew assembleDebug          # APK : app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/debug/app-debug.apk
```

Ou ouvrir le dossier `neurocompass/` dans Android Studio. Android 8.0 (API 26) minimum.

Pour une version release signée, configurer une clé de signature (`signingConfigs`) puis `./gradlew assembleRelease`
(minification R8 activée).

## Tests

```bash
./gradlew testDebugUnitTest
```

- `AcceptanceTest` : les **7 tests d'acceptation obligatoires** du §12 (fatigue 9/10 → mode doux et ≤ 3 objectifs ;
  refus sans sanction ni notification accrue ; « lire 60 pages de DAT-G » → « ouvrir le fichier » ; aucune donnée de
  santé dans l'export professionnel ; rien après l'heure du coucher ; fonctionnement sans IA ; pause sans justification).
- `EngineTest` : moteur, réduction de tâches, agenda, notifications, coach, révisions, bilan.
- `TasksAndPomodoroTest`, `PomodoroControllerTest` : règles et machine à états du minuteur, vues et récurrence des tâches.
- `MigrationTest` : mises à jour 1.0 → 1.1 → 1.2 → 1.3 → 1.4 sans perte de données.
- `DictationTest` : écoute continue, silences, français hors ligne absent, annulation, mise en forme du texte dicté.
- `VoiceWidgetTest` : appui sur chaque widget, dictée vers le vide-tête et vers les tâches depuis le panneau.
- `PomodoroWidgetTest` : affichage des deux widgets Pomodoro selon l'état, boutons et icône ronde qui pilotent
  réellement le minuteur, mise à jour simultanée des deux types de widgets.
- `EisenhowerAndSupplementsTest`, `SupplementControllerTest` : matrice, planning des prises, rappels, report de
  15 minutes, silence la nuit, confirmations.
- `BrainDumpAndBackupTest`, `BackupRestoreTest` : vide-tête, chiffrement, sauvegarde puis restauration complète,
  mauvais mot de passe sans modification des données, archivage à 30 jours.
- `AppSmokeTest` (Robolectric) : parcours complet de l'interface, de l'accueil initial jusqu'au mode pause,
  incluant l'ajout rapide de tâche et un cycle Pomodoro.

Robolectric télécharge un runtime Android au premier lancement. Derrière un réseau restreint, le pré-télécharger
puis exporter `ROBOLECTRIC_DEPS_DIR=<dossier>` (voir `app/build.gradle.kts`).

## Décisions ouvertes (§13) et suites possibles

- Coach IA distant (Phase 2) : choisir le fournisseur, le niveau d'exposition des données de santé et la politique
  d'envoi ; brancher une implémentation de `RemoteCoach` (la sécurité reste traitée localement).
- Synchronisation multi-appareils / version Windows : nécessiterait un serveur ou un export chiffré.
- Calendrier Microsoft 365 et données de santé (Health Connect) : Phase 4, après validation employeur.
- Statut réglementaire (REG-01) à qualifier selon les fonctions effectivement livrées.
