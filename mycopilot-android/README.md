# MY COPILOT — application Android (1.5)

Implémentation Android du *Cahier des spécifications fonctionnelles MY COPILOT v1.1* (périmètre V1, §26) :
Android 12+ (cible Pixel 8a), interface en français, données locales, sans compte ni publicité.

## Construire et installer

Prérequis : JDK 17 ou plus récent, Android SDK (plateforme 35, build-tools 35).

```bash
cd mycopilot-android
echo "sdk.dir=/chemin/vers/Android/Sdk" > local.properties   # si ANDROID_HOME n'est pas défini
./gradlew assembleRelease        # version optimisée (≈ 6 Mo) : app/build/outputs/apk/release/app-release.apk
./gradlew assembleDebug          # version de test (≈ 70 Mo) : app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # tests unitaires et parcours d'écrans Robolectric
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Versions, signature et mises à jour sans perte

* **Release** (`fr.mycopilot.app`) : code optimisé et réduit par R8, ressources inutilisées retirées.
* **Debug** (`fr.mycopilot.app.debug`) : s'installe à côté de la release, pour tester.
* Une mise à jour s'installe **par-dessus** l'application (données conservées) si elle est signée avec la même clé
  et que son `versionCode` est supérieur ou égal (à augmenter dans `app/build.gradle.kts` à chaque version distribuée).
  Les évolutions de la base passent par des migrations explicites : une mise à jour n'efface jamais les données.
* **Clé de partage** : `app/debug.keystore` (clé de débogage Android standard, non secrète) est versionnée ; tout APK
  compilé depuis ce dépôt, sur n'importe quel poste, met donc à jour le précédent. Sans configuration, la release est
  aussi signée avec cette clé : pratique pour un usage personnel, pas pour une diffusion publique.
* **Votre propre clé** (recommandé pour diffuser) : `outils/creer-cle-signature.sh` crée la clé et `keystore.properties`
  (non versionnés, voir `keystore.properties.example`), ou utilisez les variables `MYCOPILOT_KEYSTORE`,
  `MYCOPILOT_KEYSTORE_PASSWORD`, `MYCOPILOT_KEY_ALIAS`, `MYCOPILOT_KEY_PASSWORD`. Conservez la clé : sans elle, plus
  aucune mise à jour possible. Changer de clé impose de désinstaller : faites d'abord une sauvegarde chiffrée.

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

Ouverture : bouton « Vider ma tête » de l'écran Aujourd'hui (et du bilan du soir), tuile *Vide-tête* des Espaces,
icône de la boîte de réception, bouton « 🧠 Vider » du widget, raccourci de l'icône de l'application (appui long),
**tuile des réglages rapides** « Vider ma tête » (ajout proposé dans Paramètres › Affichage), ou en disant
« vider ma tête » à l'assistant (« vider ma tête : appeler Paul et réserver le train » ajoute directement les éléments).

1. **Vider** — à la voix ou au clavier. Par défaut, **dictée continue sans fenêtre** : un appui ouvre le micro, le
   texte s'affiche pendant que vous parlez et chaque phrase est ajoutée dès que vous marquez une pause, jusqu'à
   « c'est tout », deux silences d'affilée, 15 minutes ou la sortie de l'écran. Reconnaissance sur le téléphone
   quand elle existe (sinon service de reconnaissance du système), aucune écoute en arrière-plan, aucun audio
   conservé, micro coupé en mode professionnel confidentiel ou si la dictée est désactivée. En repli (ou au choix),
   la fenêtre de dictée du système, avec l'option « Enchaîner les dictées ». Des pistes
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

### Moment soucis et vide-tête du soir

* **Moment soucis** (report des inquiétudes) : les soucis posés dans le vide-tête attendent sur l'écran *Moment
  soucis* (Espaces, ou le compteur du bilan du soir). Chaque jour à l'heure choisie (18 h par défaut), un rappel
  propose de les relire pendant 10 à 30 minutes, minuteur à l'appui ; pour chacun : **Apaisé**, **En faire une
  tâche** ou **Toujours là**. Pas de rappel s'il n'y a rien à relire.
* **Invitation du soir** (20 h 30 par défaut) : deux minutes pour vider sa tête, puis « Clore la journée » ; rien si
  la journée est déjà close. Le bilan du soir propose aussi « Vider ma tête » juste avant « Clore la journée ».
* Ces rappels respectent le mode Pause et les heures silencieuses (ils sont alors abandonnés, jamais reportés au
  lendemain matin). Réglages : Paramètres › Rappels, ou en bas de l'écran Moment soucis.

## Messages flottants

Chaque message a :

* ses **jours** (raccourcis En semaine / Week-end / Tous) ;
* ses **heures fixes** et ses **plages horaires** (« de 9 h à 12 h »). Sous chaque plage, l'option **Journée entière**
  couvre toute la journée en dehors des heures silencieuses (de 7 h à 21 h 30 par défaut). Décochée, la plage retrouve
  ses heures ;
* pour **chaque plage**, sa **fréquence** : une fois à un moment variable, ou **toutes les N minutes**, saisies à la main
  (de 5 à 720 min, raccourcis 15, 30, 45, 60 et 90 min). Le passage peut varier d'au plus la moitié de l'intervalle,
  sans sortir de la plage ;
* un contexte de journée facultatif ;
* son **affichage** : bannière au-dessus des applications, bannière **et** notification, ou notification seule
  (avec « Plus tard » et « STOP »).

L'écran d'édition montre les cinq prochains passages. Il prévient quand la fréquence choisie dépasse le maximum
quotidien de messages flottants (jusqu'à 20) ou le plafond de notifications, ou quand des passages sont plus proches
que le délai minimum entre deux messages (à partir de 5 min). Ces réglages sont sur l'écran *Messages flottants*.

## Démarrer malgré le manque d'envie et le brouillard

Fonctions pensées pour l'anhédonie, la procrastination et le brouillard cérébral. Elles ne remplacent pas un suivi
médical : elles aident à commencer, sans culpabiliser. Elles fonctionnent sans connexion et n'envoient rien hors du
téléphone.

* **Prévu / vécu** : avant une activité, un pari en un geste (plaisir et effort attendus, de 0 à 10, facultatif).
  Quelques minutes après la durée prévue, une notification « Comment c'était ? » demande ce que vous avez vécu,
  une seule fois et jamais pendant les heures silencieuses. La note s'affiche aussi sur Aujourd'hui, et dans le bilan
  du minuteur quand le pari portait sur une tâche. L'écran *Prévu / vécu* montre l'écart (« vous prévoyez en moyenne
  2,6/10 de plaisir et vous vivez 5,7/10 ») et le détail activité par activité. Le but : se fier aux chiffres plutôt
  qu'à l'envie du moment.
* **Menu d'activités** : 37 petites activités de départ (bouger, dehors, contact, sens, créer, curiosité, prendre
  soin de soi, accomplir), toutes modifiables, avec des filtres par énergie (préremplie depuis le check-in du jour),
  durée et envie. « Proposez-moi quelque chose » tire au sort une activité : celles qui vous ont fait du bien
  reviennent plus souvent, celles jamais essayées ont leur chance. « Pas ça » en propose une autre, sans justification.
* **Démarreur** (icône minuteur à côté des tâches d'Aujourd'hui, tuile *Démarreur* des Espaces) : « Qu'est-ce qui bloque ? » (flou, trop gros,
  ennuyeux, peur de mal faire, pas d'énergie, aucune envie, je ne sais pas). À chaque blocage correspondent des remèdes :
  premier geste, découper, associer un plaisir, défi chrono, version brouillon (« moche d'abord »), juste 2 ou 5 minutes,
  pari prévu / vécu. Puis le
  contrat « Je fais juste N minutes. J'ai le droit d'arrêter ensuite. » lance le minuteur. L'application retient les
  remèdes qui vous aident vraiment (« a aidé 3 fois sur 4 »). **Après trois reports**, plus de relance : la tâche
  propose de *la découper*, *lui donner un créneau précis*, *la confier à quelqu'un* ou *la lâcher, sans culpabilité*.
* **Lancement en un geste** : sur la fiche d'une tâche, « Pour commencer en un geste » regroupe ce qu'il faut ouvrir :
  un lien, un fichier, une application, un numéro de téléphone. Le bouton ▶ « Commencer » (fiche, Aujourd'hui) passe
  la tâche en cours, lance le minuteur et ouvre le premier élément. Les autres restent à un geste pendant le minuteur.
* **Mode brouillard** (« Une chose à la fois » : bouton d'Aujourd'hui, tuile, raccourci de l'icône) : l'application
  choisit pour vous et affiche une seule chose à la fois. D'abord la tâche reprise, puis les priorités et les échéances,
  avec un premier geste et 2 à 5 minutes. Quand l'énergie est basse, une recharge courte passe en premier. « Pas ça »
  passe à la suivante. Lecture à voix haute sur demande, coupée en mode professionnel confidentiel. Quand le check-in
  indique une concentration basse (3/10 ou moins), Aujourd'hui le propose : pour une fois, ou **toute la journée**
  (l'application s'ouvre alors directement sur ce mode).
* **Où en étais-je ?** : à la fin d'une session de minuteur, une ligne « Où en êtes-vous ? (prochaine étape) », à la voix
  ou au clavier. Elle s'affiche sur Aujourd'hui (« Où en étiez-vous ? » avec ▶ pour reprendre), sur la fiche de la
  tâche et en tête du mode brouillard.

Réglages : Paramètres › *Brouillard et motivation* (mode brouillard toute la journée, suggestion automatique, lecture à
voix haute, demander « Comment c'était ? »).

## Poids et analyses de sang

Carnet santé › **Suivi**, ou Espaces › *Poids* / *Analyses de sang*. Ces écrans font partie de l'espace Santé : ils
sont protégés comme le reste du carnet et n'apparaissent ni sur l'écran verrouillé ni dans les widgets.

* **Poids** : saisie en kilos (virgule acceptée, date modifiable, note facultative ; une valeur improbable comme
  « 724 » est signalée). *En bref* : dernière pesée, moyenne sur 7 jours et son écart sur 30 jours (« historique trop
  court » tant qu'il n'y a pas assez de pesées). Courbe sur 1 mois, 3 mois, 1 an ou tout : les pesées en points, la
  moyenne sur 7 jours en ligne (le poids varie naturellement d'un jour à l'autre) ; un appui ou un glissement lit la
  valeur à une date. Historique modifiable, suppression annulable. Aucun objectif, aucun jugement.
* **Analyses définies par vous** : *Ajouter une analyse* (nom, unité, intervalle de référence — min, max ou les deux —
  recopié de votre compte rendu, catégorie, note), ou *Analyses courantes…* pour cocher des analyses fréquentes
  (ferritine, vitamine D, TSH, glycémie, bilan lipidique, CRP…) avec leur unité habituelle et **sans intervalle** : il
  varie selon les laboratoires, vous le recopiez.
* **Prise de sang** : date, laboratoire, une valeur par analyse (laisser vide ce qui n'a pas été dosé), note. Chaque
  résultat garde l'intervalle de son compte rendu, modifiable pour cette prise de sang ; une analyse encore sans
  intervalle reprend celui saisi. Suppression avec confirmation, annulable.
* **Fiche d'une analyse** : dernier résultat, courbe avec l'intervalle de référence (bande grise, bornes en pointillés
  nommées), liste de tous les résultats ; « Proposer à chaque prise de sang » se désactive pour une analyse ponctuelle
  (son historique est conservé).
* L'application **compare** chaque valeur à l'intervalle de votre compte rendu (« Dans l'intervalle », « Au-dessus de
  l'intervalle », « En dessous de l'intervalle », toujours avec une icône et un texte) : **aucune interprétation
  médicale**, seul votre médecin interprète.
* Ces données sont incluses dans la sauvegarde chiffrée ; dans l'export JSON, seulement si vous incluez les espaces
  sensibles. La base passe en version 4 par une migration qui conserve toutes les données existantes.

## Widgets de l'écran d'accueil

Appui long sur l'écran d'accueil › *Widgets* › MY COPILOT. Quatre widgets, redimensionnables, en mode clair ou sombre.
**Vide-tête** et **Tâches du jour** se posent en **2 × 2** (on peut les agrandir) ; Moment soucis en 3 × 2 :

| Widget | Ce qu'il montre | En un geste |
|---|---|---|
| **Vide-tête** (2 × 2) | Le nombre d'éléments qui restent à trier | Grand bouton **Dicter** (dictée continue immédiate), **Écrire**, **Trier (N)** : le vide-tête s'ouvre directement sur le tri, un élément à la fois |
| **Tâches du jour** (2 × 2) | Priorités du jour, échéances dépassées ou du jour, tâches en cours et tâches avec un point de reprise (« ↪ prochaine étape ») ; 2 tâches en 2 × 2, plus de lignes quand le widget est plus haut | Appui sur une tâche : sa fiche. **◯** (à gauche en 2 × 2) ou **✓** : cochée sans ouvrir l'application, avec **Annuler** pendant 10 minutes (une tâche récurrente retrouve aussi son occurrence suivante). **▶** (widget élargi à 3 colonnes ou plus, ou depuis la fiche) : la tâche passe en cours, le minuteur démarre et le kit de lancement s'ouvre. **＋** : nouvelle tâche. **Une chose à la fois** : mode brouillard (en 2 × 2, proposé quand la liste est vide) |
| **Moment soucis** | Le nombre de soucis en attente et l'heure de relecture (« c'est le moment » pendant le moment soucis) | **Poser** ou **Dicter** un souci : écran en écriture seule, sans déverrouiller le journal ; « Terminé » ramène à l'écran d'accueil. **Relire (N)** : le moment soucis (journal protégé) |
| Capture rapide | — | Capturer, dicter une commande, vider ma tête, focus, STOP |

Confidentialité : l'écran d'accueil se voit sans déverrouiller l'application. Les tâches des espaces Santé, Finances et
Coaching y apparaissent comme « Tâche privée (Santé) » tant que la protection des espaces sensibles est activée, et
le texte des soucis n'y est **jamais** affiché, seulement leur nombre. En mode professionnel confidentiel ou si la
dictée est désactivée, les boutons « Dicter » disparaissent. Les widgets se mettent à jour dès qu'une donnée change
dans l'application, et au moins toutes les 30 minutes sinon (changement de jour).

## Sauvegarde chiffrée et changement de téléphone

Paramètres › Mes données › **Sauvegarde chiffrée et restauration** :

* **Créer une sauvegarde** : toutes les données (espaces sensibles compris) et les réglages dans un fichier `.mcb`
  chiffré par un mot de passe que vous choisissez (PBKDF2-SHA256, AES-256-GCM, fichier infalsifiable). Sans le mot de
  passe, le fichier est illisible et ne peut pas être récupéré.
* **Sauvegarde automatique chaque semaine** dans un dossier de votre choix (carte SD, Google Drive, OneDrive…), en
  gardant les 2 à 12 plus récentes ; le mot de passe est conservé chiffré par le Keystore du téléphone ; notification
  en cas d'échec.
* **Restaurer** : résumé du contenu, confirmation, puis remplacement de toutes les données en une seule opération
  (rien n'est modifié en cas d'erreur). Proposé aussi dès le premier lancement (« Vous changez de téléphone ? »).
* Les identifiants des sites de formation ne sont **jamais** sauvegardés : ressaisissez-les sur un nouveau téléphone.

## Agendas du téléphone (Google, Outlook…)

Agenda › menu › *Agendas du téléphone*, ou Paramètres : après autorisation, vos rendez-vous synchronisés sur le
téléphone (Google, Outlook/Exchange — option « Synchroniser les calendriers » de l'application Outlook —, Samsung…)
apparaissent dans l'agenda, dans « Prochain rendez-vous » et comme créneaux occupés du plan de la journée. Choix des
agendas un par un. **Lecture seule** : rien n'est modifié, copié, sauvegardé ni exporté ; un appui ouvre le rendez-vous
dans votre application d'agenda.

## Vidéos, tablette

* Lecteur intégré : **image dans l'image** automatique quand vous quittez l'application pendant la lecture (ou bouton
  dédié) ; la lecture s'arrête quand la petite fenêtre est fermée.
* Sur tablette ou écran large : rail de navigation latéral et contenu centré.

## IA locale (Gemini Nano) : non intégrée pour l'instant

La bibliothèque ML Kit GenAI (Gemini Nano, version 1.0.0) a été évaluée : elle ne fonctionne que sur quelques
téléphones récents équipés d'AICore, ne peut pas être testée ici, et ajoute des bibliothèques de journalisation de
Google (Data Transport). La compréhension de la dictée reste donc assurée par l'analyseur français intégré, entièrement
local et testé.

## Modules

| Espace | Contenu (exigences) |
|---|---|
| Aujourd'hui | Contexte du jour, mode minimum, état du jour et mode d'accompagnement, priorités, proposition de plan, démarreur, « Commencer », « Où en étiez-vous ? », relances, clôture (DASH-01…06, EXEC-01/06, NC-03) |
| Démarrer | Démarreur (blocage → remède → contrat de N minutes, décision après 3 reports), mode brouillard, menu d'activités, prévu / vécu, kit de lancement |
| Boîte de réception | Capture texte/dictée/partage Android/widget, classement assisté, recherche (TASK-01/02/10, UX-02) |
| Vide-tête | Dictée continue sans fenêtre ou saisie libre, découpage automatique, tri guidé un élément à la fois, priorités du jour, moment soucis |
| Assistant | Demande en langage naturel analysée **sur l'appareil**, propositions modifiables et annulables (VOICE-01…10, AI-01/03/04/05) |
| Tâches et objectifs | Fiche complète, sous-tâches, premier pas, relances, récurrence, historique (TASK-03…08) |
| Focus | Pomodoro et profils, minuteur persistant (notification, alarme exacte), distractions, bilan (POMO-01…09) |
| Projets | Fiche, décisions, blocages avec historique, préparation de réunion, portefeuille (PRO-01/02/03/05/07) |
| Agenda | Événements, rappels, import/export ICS, agendas du téléphone en lecture seule (SERV-05) |
| Notes | Base de connaissances (SERV-01) |
| NeuroCompass | Check-in facultatif, modes explicables, tendances descriptives, catalogue d'habitudes (NC-01…09, HAB-01…04) |
| SelfControl | STOP et règle des 3 secondes, calme (respiration, ancrage…), journal protégé, Si… alors…, coach vocal volontaire (SC-01…13) |
| Messages flottants | Bibliothèque, jours, plages horaires ou journée entière avec fréquence en minutes, bannière et/ou notification, plafonds et arbitrage (FLOAT-01…07) |
| Santé | Carnet protégé, traitements prescrits avec rappels (sans suggestion de dose), suivi du poids et des analyses de sang définies par vous (courbes, intervalles de référence de vos comptes rendus, sans interprétation), aide immédiate 15 / 112 / 3114 / 114 (HEALTH-01/02/04/05/07) |
| Foyer | Listes, dépenses (HOME-02, FIN-02) |
| Paramètres | Modules, semaine type, heures silencieuses, mode Pause, moment soucis, mode professionnel confidentiel, sauvegarde chiffrée, export JSON, suppression totale (UX-01, SEC-01…07) |

## Architecture

* Kotlin, Jetpack Compose (Material 3), Navigation Compose, Room, Media3, AndroidX WebKit / Biometric.
* `domain/` : logique pure testée (analyse vocale française, vide-tête, planification, ICS, règles NeuroCompass).
* `focus/` : machine d'états Pomodoro (horodatages absolus, survit au redémarrage).
* `notify/` : moteur de rappels avec arbitrage (heures silencieuses, Pause, focus, plafonds, pas de rafale après redémarrage).
* `security/` : coffre d'identifiants (Keystore), déverrouillage, correspondance des domaines.
* `video/` : préréglages des sites, scripts de remplissage, ouverture, métadonnées, recommandations.
* `data/backup/` : format de sauvegarde chiffré, restauration transactionnelle, sauvegarde hebdomadaire.
* `voice/` : dictée continue (règles testables indépendamment d'Android).
* `calendar/` : lecture des agendas du téléphone (CalendarContract).
* `widget/` : widgets de l'écran d'accueil (contenu calculé par `domain/WidgetContent.kt`), tuile des réglages rapides.
* `domain/Activation.kt` : écart prévu / vécu, tirage pondéré du menu, remèdes du démarreur, ordre du mode brouillard.
* `domain/Measures.kt` : nombres à la française, moyenne du poids sur 7 jours, position d'un résultat par rapport à
  l'intervalle, analyses courantes ; `data/Measures.kt` : prises de sang enregistrées en une transaction, suppressions
  annulables ; `ui/health/MeasureChart.kt` : courbe (une seule échelle, lecture au doigt, bande de référence).
* `data/Activation.kt` : démarrage d'une tâche (statut, minuteur, kit), paris et notations, ouverture des liens, fichiers, applications et numéros.

## Tests

`./gradlew testDebugUnitTest` (141 tests) : analyse vocale, vide-tête (découpage, suggestions, rangement et annulation
sur la vraie base), poids et analyses de sang (moyenne sur 7 jours, intervalles, prise de sang remplacée, suppressions
annulées, export sans les données de santé, et parcours écran : pesée, analyse créée par l'utilisateur, prise de sang
sous l'intervalle), dictée continue (règles, et parcours écran avec reconnaissance simulée), planification des messages
flottants, migrations de la base v1 → v2 → v3 → v4, contenu de départ créé une seule fois, sauvegarde (chiffrement, falsification, restauration complète, sauvegarde
ancienne, rotation automatique), moment soucis et invitation du soir, agendas du téléphone (fournisseur simulé),
planification, Pomodoro, coffre d'identifiants et domaines, scripts de remplissage, ouverture des vidéos, tablette,
image dans l'image, tuile, prévu / vécu, menu, démarreur et mode brouillard (règles, et parcours écran : découper
puis démarrer 5 minutes et ouvrir le kit, lâcher une tâche reportée trois fois, mode brouillard à l'ouverture, pari
puis notation depuis la notification, point de reprise), widgets (contenu et ordre, masquage des espaces sensibles, cocher puis annuler depuis le widget,
▶ qui lance le minuteur et le kit, souci posé sans déverrouiller, tri ouvert directement), et un test Robolectric qui
ouvre chacun des écrans avec des données.
Les scripts de remplissage ont en outre été vérifiés dans Chromium sur des formulaires types (formulaire classique,
champs contrôlés de type React, inscription ignorée, connexion en deux étapes, champ masqué).
