# MY COPILOT — application Android (V1)

Implémentation Android du *Cahier des spécifications fonctionnelles MY COPILOT v1.1* (périmètre V1, §26) :
Android 12+ (cible Pixel 8a), interface en français, données locales, sans compte ni publicité.

## Construire et installer

Prérequis : JDK 17 ou plus récent, Android SDK (plateforme 35, build-tools 35).

```bash
cd mycopilot-android
echo "sdk.dir=/chemin/vers/Android/Sdk" > local.properties   # si ANDROID_HOME n'est pas défini
./gradlew assembleDebug          # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # tests unitaires + test de navigation Robolectric
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

La variante *debug* s'installe sous l'identifiant `fr.mycopilot.app.debug` (à côté d'une future version *release*).
Pour une version optimisée et signée : `./gradlew assembleRelease` avec votre configuration de signature.

## Vidéothèque et sites de formation intégrés

Les plateformes de formation (Udemy — Stéphane Maarek, Neal Davis —, Adrian Cantrill, Digital Cloud Training,
Whizlabs, A Cloud Guru / Pluralsight, AWS Skill Builder, Tutorials Dojo, ou tout autre site) sont des **sites web** :
l'application les intègre directement, avec vos identifiants.

1. **Vidéothèque → icône clé → Sites de formation** : choisissez un site proposé (adresses et domaines préremplis,
   modifiables) ou « Autre site de formation… ».
2. Saisissez **identifiant et mot de passe**, puis « Enregistrer et se connecter ».
3. Le site s'ouvre **dans l'application** : la page de connexion est détectée, les champs sont remplis et, si vous
   l'avez choisi, la connexion est validée. La session (cookies) est conservée : les ouvertures suivantes arrivent
   directement sur vos cours, à la dernière page consultée.
4. Depuis le site intégré : **« Ajouter à la vidéothèque »** (page en cours → fiche vidéo avec collection), ou, pour une
   vidéo déjà cataloguée, **« Repère »** (adresse exacte de la leçon + position de lecture si la page l'expose) pour
   reprendre plus tard au même endroit.

Sécurité des identifiants :

| Mesure | Détail |
|---|---|
| Chiffrement | AES-256-GCM, clé non exportable dans l'**Android Keystore** ; stockage séparé de la base de données. |
| Déverrouillage | Empreinte ou code de l'appareil avant tout remplissage (délai réglable, option activée par défaut). |
| Domaines autorisés | Remplissage **uniquement en HTTPS** sur les domaines déclarés pour le site (et leurs sous-domaines) : jamais sur une page de redirection, de publicité ou d'hameçonnage. |
| Pas de boucle | Au plus deux validations automatiques (identifiant puis mot de passe) en deux minutes : pas de verrouillage de compte en cas de mot de passe modifié. |
| Formulaires ignorés | Inscription / changement de mot de passe (plusieurs champs « mot de passe »), champs masqués. |
| Confidentialité | Identifiants jamais journalisés, jamais exportés (l'export JSON ne les contient pas), effacés avec « Supprimer toutes mes données ». Sauvegarde cloud Android désactivée. |
| Transparence | Chaque remplissage automatique est inscrit dans « Journal des actions automatiques » (domaine et identifiant masqué). |

Limites connues (propres aux vues web intégrées) :

* **Codes de validation** (MFA, code envoyé par e-mail par Udemy ou AWS Builder ID) : à saisir dans la page.
* **« Continuer avec Google / Apple »** : ces fournisseurs refusent les vues intégrées. L'application le signale et
  propose d'ouvrir le site dans le navigateur ; utilisez de préférence l'e-mail et le mot de passe du site.
* Formulaires de connexion placés dans un cadre (*iframe*) d'un autre domaine : non remplis (remplissage manuel).
* Aucun téléchargement ni contournement de protection (VID-02) : les vidéos restent lues sur le site d'origine
  (lecture protégée Widevine autorisée uniquement pour les domaines du site configuré).

Autres fonctions de la vidéothèque : fichiers locaux (sans copie) et liens directs lus par le lecteur intégré
(Media3 : vitesse, sous-titres, plein écran, position mémorisée, aucun autoplay), notes horodatées texte ou voix,
statuts À voir / En cours / Vu / À revoir, file et listes de lecture, rappel de révision, lien vers une tâche ou un
Pomodoro, recommandation « Que regarder maintenant ? » selon le temps disponible et vos objectifs, signalement
hors connexion.

## Vide-tête (TDAH)

Pour vider sa tête quand trop de choses s'y bousculent : **tout sortir d'abord, trier ensuite**, un élément à la fois.

Ouverture : bouton « Vider ma tête » de l'écran Aujourd'hui, tuile *Vide-tête* des Espaces, icône de la boîte de
réception, bouton « 🧠 Vider » du widget, raccourci de l'icône de l'application (appui long), ou en disant
« vider ma tête » à l'assistant (« vider ma tête : appeler Paul et réserver le train » ajoute directement les éléments).

1. **Vider** — à la voix ou au clavier. La dictée est la même que pour la saisie des tâches : reconnaissance vocale
   du système, en français, hors ligne si possible, déclenchée par un appui (aucune écoute en arrière-plan) et coupée
   en mode professionnel confidentiel ou si la dictée est désactivée. Option **« Enchaîner les dictées »** : le micro
   se relance après chaque phrase jusqu'à ce que vous disiez « c'est tout » ou fermiez la fenêtre. Des pistes
   (travail, promesses, personnes, argent, santé, formation, soucis…) aident à ne rien oublier.
   Une dictée sans ponctuation est découpée automatiquement : « appeler le garage et puis acheter du pain et du lait
   j'ai peur de rater l'examen » donne trois éléments (« et puis », « ensuite », « je dois », « il faut », « j'ai
   peur », « virgule », « à la ligne »… servent de séparateurs ; « du pain et du lait » reste un seul élément).
   Chaque élément est enregistré **immédiatement** dans la boîte de réception : rien n'est perdu si l'application est
   fermée.
2. **Trier** — une carte à la fois avec une suggestion expliquée (« Pourquoi : … ») et un bouton « Accepter » :
   *Tâche* (avec échéance, heure et espace reconnus comme en saisie vocale), *Rendez-vous* (créé dans l'agenda si la
   date et l'heure sont connues, sinon formulaire prérempli), *Courses* (un article par produit dans la liste
   « Courses »), *Note*, *Idée*, *Souci* (journal privé verrouillé, rubrique Coaching), *Assistant* (dépense,
   check-in, rappel…), **Lâcher** (supprimer) ou **Plus tard** (reste dans la boîte). Chaque choix est annulable.
3. **Choisir** — bilan de la séance et choix d'au plus trois priorités du jour parmi les tâches créées.

Les suggestions sont calculées sur l'appareil ; elles disparaissent si l'assistant est désactivé (le tri reste
manuel).

## Modules

| Espace | Contenu (exigences) |
|---|---|
| Aujourd'hui | Contexte du jour, mode minimum, état du jour et mode d'accompagnement, priorités, proposition de plan, « Je suis bloqué », relances, clôture (DASH-01…06, EXEC-01/06, NC-03) |
| Boîte de réception | Capture texte/dictée/partage Android/widget, classement assisté, recherche (TASK-01/02/10, UX-02) |
| Vide-tête | Dictée enchaînée ou saisie libre, découpage automatique, tri guidé un élément à la fois, priorités du jour |
| Assistant | Demande en langage naturel analysée **sur l'appareil**, propositions modifiables et annulables (VOICE-01…10, AI-01/03/04/05) |
| Tâches et objectifs | Fiche complète, sous-tâches, premier pas, relances, récurrence, historique (TASK-03…08) |
| Focus | Pomodoro et profils, minuteur persistant (notification, alarme exacte), distractions, bilan (POMO-01…09) |
| Projets | Fiche, décisions, blocages avec historique, préparation de réunion, portefeuille (PRO-01/02/03/05/07) |
| Agenda | Événements, rappels, import/export ICS (SERV-05) |
| Notes | Base de connaissances (SERV-01) |
| NeuroCompass | Check-in facultatif, modes explicables, tendances descriptives, catalogue d'habitudes (NC-01…09, HAB-01…04) |
| SelfControl | STOP et règle des 3 secondes, calme (respiration, ancrage…), journal protégé, Si… alors…, coach vocal volontaire (SC-01…13) |
| Messages flottants | Bibliothèque, bannière au-dessus des applications ou notification de repli, plafonds et arbitrage (FLOAT-01…07) |
| Santé | Carnet protégé, traitements prescrits avec rappels (sans suggestion de dose), aide immédiate 15 / 112 / 3114 / 114 (HEALTH-01/02/04/05/07) |
| Foyer | Listes, dépenses (HOME-02, FIN-02) |
| Paramètres | Modules, semaine type, heures silencieuses, mode Pause, mode professionnel confidentiel, export JSON, suppression totale (UX-01, SEC-01…07) |

## Architecture

* Kotlin, Jetpack Compose (Material 3), Navigation Compose, Room, Media3, AndroidX WebKit / Biometric.
* `domain/` : logique pure testée (analyse vocale française, vide-tête, planification, ICS, règles NeuroCompass).
* `focus/` : machine d'états Pomodoro (horodatages absolus, survit au redémarrage).
* `notify/` : moteur de rappels avec arbitrage (heures silencieuses, Pause, focus, plafonds, pas de rafale après redémarrage).
* `security/` : coffre d'identifiants (Keystore), déverrouillage, correspondance des domaines.
* `video/` : préréglages des sites, scripts de remplissage, ouverture, métadonnées, recommandations.

## Tests

`./gradlew testDebugUnitTest` : analyse vocale, vide-tête (découpage, suggestions, rangement et annulation sur la vraie
base), planification, Pomodoro, coffre d'identifiants et domaines, scripts de remplissage, ouverture des vidéos et
recommandations, et un test Robolectric qui ouvre chacun des écrans avec des données.
Les scripts de remplissage ont en outre été vérifiés dans Chromium sur des formulaires types (formulaire classique,
champs contrôlés de type React, inscription ignorée, connexion en deux étapes, champ masqué).
