# Mémo vocal — application Android

Dictaphone Android qui enregistre avec le micro du téléphone, sauvegarde chaque enregistrement,
le **transcrit hors ligne** (sur le téléphone) et en rédige un **résumé avec Claude**.

| Liste | Enregistrement | Transcription | Résumé |
|---|---|---|---|
| ![Liste](captures/1-accueil.png) | ![Enregistrement](captures/2-enregistrement.png) | ![Transcription](captures/3-transcription.png) | ![Résumé](captures/4-resume.png) |

## Fonctionnalités

- **Enregistrement** au micro (AAC 44,1 kHz, fichier `.m4a`), avec pause/reprise, minuteur et forme
  d'onde en direct. L'enregistrement continue écran éteint ou application fermée (service au premier
  plan avec notification : pause, reprise, arrêt).
- **Sauvegarde automatique** de chaque enregistrement dans l'espace privé de l'application ; renommage,
  suppression, lecture avec barre de progression et sauts de ±10 s.
- **Copie dans le téléphone** : l'audio dans `Enregistrements/Mémo vocal` (ou `Music/` avant Android 12),
  et un fichier texte (résumé + transcription) dans `Téléchargements/Mémo vocal`. Partage vers d'autres
  applications (audio ou texte).
- **Transcription hors ligne** avec [Vosk](https://alphacephei.com/vosk/) : l'audio ne quitte pas le
  téléphone. Le modèle de la langue choisie (≈ 40 Mo) est téléchargé une seule fois. Langues : français,
  anglais, espagnol, allemand, italien, portugais. Texte horodaté : toucher un passage lance la lecture à
  cet endroit.
- **Résumé par Claude** (API Anthropic, modèle `claude-opus-5-5`), affiché au fil de sa rédaction, en
  trois formats : *court*, *détaillé* (synthèse + points clés) ou *compte rendu de réunion* (décisions,
  actions). Seul le texte de la transcription est envoyé. Si l'enregistrement n'est pas encore transcrit,
  il l'est automatiquement avant le résumé.
- Transcriptions et résumés tournent en arrière-plan (notification de progression), annulables.

## Installation sur le téléphone

1. Copier `MemoVocal.apk` sur le téléphone (ou le télécharger depuis le dépôt) et l'ouvrir.
2. Autoriser l'installation d'applications de cette source si Android le demande.
3. Au premier enregistrement, autoriser le micro et les notifications.
4. Pour les résumés : *Réglages* → coller une clé API Anthropic (créée sur
   [console.anthropic.com](https://console.anthropic.com/settings/keys)). La clé est chiffrée avec
   l'Android Keystore. Chaque résumé est facturé sur le compte Anthropic correspondant.

Android 10 (API 29) minimum ; téléphones ARM (32 et 64 bits).

## Compiler

Prérequis : JDK 17 ou plus, SDK Android (plateforme 36).

```bash
cd memo-vocal
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # chemin du SDK Android
./gradlew assembleRelease     # APK : app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # tests unitaires + captures d'écran (app/build/captures)
```

Sans fichier `signature/signature.properties` (non versionné), l'APK « release » est signé avec la clé de
débogage locale. Pour signer avec votre propre clé, créer ce fichier :

```properties
storeFile=signature/memovocal.jks
storePassword=…
keyAlias=memovocal
keyPassword=…
```

## Architecture

```
app/src/main/java/fr/memovocal/
├── MemoVocalApp.kt, MainActivity.kt      Application, navigation entre écrans
├── donnees/        Enregistrement (modèle), DepotEnregistrements (.m4a + .json), Reglages (clé chiffrée)
├── enregistrement/ ServiceEnregistrement (MediaRecorder au premier plan), Enregistreur (état observable)
├── transcription/  GestionnaireModeles (téléchargement Vosk), DecodeurAudio (MediaCodec → PCM),
│                   Transcripteur (Vosk), AnalyseVosk (résultats JSON → segments horodatés)
├── resume/         Resumeur (SDK Java Anthropic, streaming), FormatResume (consignes)
├── traitement/     Traitements (file des travaux), ServiceTraitement (premier plan + progression)
├── ui/             Écrans Jetpack Compose (Material 3, thème clair/sombre)
└── util/           Formats (durées, dates), Export (partage, MediaStore)
```

Chaque enregistrement est stocké sous la forme `<id>.m4a` + `<id>.json` (titre, durée, transcription,
résumé) dans le dossier privé `files/enregistrements` de l'application. Désinstaller l'application supprime
ces données : utilisez la copie dans le téléphone pour conserver un enregistrement.

### Appel à Claude

`Resumeur` utilise le SDK officiel `com.anthropic:anthropic-java` en streaming, sur le point d'accès bêta
pour activer le repli automatique côté serveur (`fallbacks: "default"`, en-tête
`server-side-fallback-2026-07-01`) si les filtres de sécurité refusent une requête. Effort `medium`,
réflexion adaptative (par défaut sur ce modèle). Les erreurs (clé refusée, quota, surcharge, absence de
réseau, refus) sont traduites en messages lisibles.

### Version réduite (R8)

L'APK « release » est réduit par R8 (≈ 13 Mo au lieu de ≈ 95 Mo), sans renommage des classes.
Les règles sont dans `app/proguard-rules.pro` ; le SDK Anthropic fournit les siennes. Le fonctionnement du
SDK après réduction a été vérifié en rejouant un résumé contre un faux serveur.

## Tests

- `AnalyseVoskTest`, `ConversionPcmTest`, `GestionnaireModelesTest` : découpage et mise en forme de la
  transcription, conversion audio, installation des modèles (dont la protection « zip slip »).
- `DepotEnregistrementsTest` : sauvegarde, relecture, suppression.
- `ResumeurTest` : requête envoyée à l'API (modèle, repli, streaming), texte reçu au fil de l'eau,
  réponse tronquée, refus, clé invalide, surcharge — contre un serveur simulé.
- `CapturesEcransTest` : rendu des écrans (Robolectric + Roborazzi), images dans `app/build/captures`.

Limites connues : la transcription Vosk « small » n'a pas de ponctuation et fait des erreurs sur les noms
propres ; le résumé en tient compte. Sa durée dépend de la puissance du téléphone et
de la longueur de l'enregistrement. L'application n'a pas encore été essayée sur un téléphone réel :
voir « Vérifications » ci-dessous.

## Vérifications effectuées

- Compilation debug et release, 36 tests unitaires et de rendu au vert.
- Appel à Claude vérifié contre un serveur simulé, y compris dans la version réduite par R8.
- **Non vérifié ici** (pas d'émulateur ni de téléphone dans l'environnement de compilation) : enregistrement
  au micro, décodage audio et transcription Vosk sur l'appareil, téléchargement réel des modèles, appel réel
  à l'API Anthropic.
