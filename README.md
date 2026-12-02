# AWS-Training

## Mémo vocal — application Android

Dictaphone Android : enregistrement au micro, sauvegarde, transcription hors ligne (Vosk) et résumé par
Claude. Code, documentation et tests dans [`memo-vocal/`](memo-vocal/README.md) ; APK prêt à installer :
[`memo-vocal/MemoVocal.apk`](memo-vocal/MemoVocal.apk).

| Liste | Enregistrement | Transcription | Résumé |
|---|---|---|---|
| ![Liste](memo-vocal/captures/1-accueil.png) | ![Enregistrement](memo-vocal/captures/2-enregistrement.png) | ![Transcription](memo-vocal/captures/3-transcription.png) | ![Résumé](memo-vocal/captures/4-resume.png) |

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
