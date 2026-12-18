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

## NeuroDrive — assistant de motivation et d'apprentissage (Windows 10)

Version locale pour Windows 10 de l'application décrite dans la spécification fonctionnelle *NeuroDrive V1.0* : objectifs, formations et point de reprise, labs pratiques, sessions Pomodoro, « Je n'arrive pas à commencer », planning sans dette, messages flottants Windows, cartographie Cloud, répétition espacée, journal vocal, automatisation (bureaux virtuels, VLC, OneNote). Données chiffrées sur le poste, fonctionnement hors ligne, coach IA (Claude) facultatif.
Le code, la documentation et les tests se trouvent dans [`neurodrive/`](neurodrive/README.md).

```bash
cd neurodrive
npm start                # http://127.0.0.1:3717 (Node.js ≥ 20, aucune dépendance obligatoire)
npm test                 # tests de recette (critères d'acceptation de la spécification)
npm run paquet:windows   # paquet d'installation Windows avec moteur Node.js embarqué
```

| Accueil | Session Focus | Progrès |
|---|---|---|
| ![Accueil](neurodrive/captures/1-accueil.png) | ![Focus](neurodrive/captures/3-session-focus.png) | ![Progrès](neurodrive/captures/5-progres-exposition-maitrise.png) |
