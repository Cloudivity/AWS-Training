# AWS-Training

## ArchiTASC — prototype local

Application web de pilotage des dossiers d'architecture (DAT, Pré-TASC, TASC) pour le Département Architecture SI.
Le code, la documentation et les tests se trouvent dans [`architasc/`](architasc/README.md).

```bash
cd architasc
npm start        # http://localhost:3000 — aucune dépendance à installer (Node.js ≥ 18)
npm test         # scénarios de recette A1 à A8
```

### Captures d'écran

| Accueil (tableau de bord) | Portefeuille | Séances et planification |
|---|---|---|
| ![Tableau de bord](captures/1-accueil-tableau-de-bord.png) | ![Portefeuille](captures/2-portefeuille.png) | ![Séances](captures/3-seances-et-planification.png) |

## MY COPILOT — application Android

Application Android (Kotlin, Jetpack Compose) issue du cahier des spécifications fonctionnelles MY COPILOT v1.1 :
tâches, **vide-tête TDAH à la voix** (dictée continue, moment soucis), **widgets** vide-tête et tâches du jour (2 × 2), moment soucis, **aide au démarrage** (démarreur, mode
brouillard « une chose à la fois », menu d'activités, prévu / vécu, lancement en un geste, « où en étais-je ? »), agenda (et agendas Google/Outlook du téléphone),
focus/Pomodoro, NeuroCompass, SelfControl, messages flottants (jours, plages horaires ou journée entière, fréquence en minutes, notification), sauvegarde
chiffrée, projets,
foyer, carnet santé avec **suivi du poids et des analyses de sang** (analyses définies par vous, courbes, intervalles de vos comptes rendus) et vidéothèque avec **intégration directe des sites de formation** (Udemy, Cantrill, Whizlabs, Pluralsight,
AWS Skill Builder…) et de vos identifiants, chiffrés sur l'appareil.
Le code et la documentation se trouvent dans [`mycopilot-android/`](mycopilot-android/README.md).

```bash
cd mycopilot-android
./gradlew assembleRelease      # version optimisée : app/build/outputs/apk/release/app-release.apk
./gradlew assembleDebug        # APK de test : app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # tests unitaires et test de navigation
```
