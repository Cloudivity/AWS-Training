#!/usr/bin/env node
'use strict';
/**
 * NeuroDrive — assistant personnel de motivation et d'apprentissage (Windows 10).
 *
 *   node server/index.js [--port=3717] [--stockage=chiffre|clair|memoire] [--donnees=dossier]
 *                        [--ouvrir] [--arriere-plan] [--simulation] [--reinitialiser] [--lanceur]
 *
 * --lanceur       : (raccourcis Windows) relance le serveur en arrière-plan sans console et rend la main ;
 * --ouvrir        : ouvre la fenêtre de l'application une fois le serveur prêt ;
 * --arriere-plan  : démarre sans fenêtre (icône dans la zone de notification uniquement) ;
 * --simulation    : intégrations Windows simulées (automatique hors Windows) ;
 * --reinitialiser : met de côté les données actuelles (renommées) et repart de l'exemple.
 *
 * Une seule instance : si NeuroDrive tourne déjà sur le port, la fenêtre existante est ouverte.
 */
const path = require('path');
const fs = require('fs');
const http = require('http');
const { creerApplication, VERSION } = require('./app');

const args = Object.fromEntries(process.argv.slice(2).map((a) => {
  const m = /^--([^=]+)(?:=(.*))?$/.exec(a);
  return m ? [m[1], m[2] === undefined ? true : m[2]] : [a, true];
}));

const racine = path.join(__dirname, '..');

// Mode lanceur (raccourcis Windows) : relance NeuroDrive en arrière-plan, sans console, puis rend la main.
// Il remplace un script VBScript : les antivirus bloquent les scripts qui démarrent un programme.
if (args.lanceur) {
  const { spawn } = require('child_process');
  const suite = process.argv.slice(2).filter((a) => a !== '--lanceur');
  const enfant = spawn(process.execPath, [__filename, ...suite], { cwd: racine, detached: true, windowsHide: true, stdio: 'ignore' });
  enfant.unref();
  console.log(`NeuroDrive démarre en arrière-plan (processus ${enfant.pid}).`);
  process.exit(0);
}

const stockage = String(args.stockage || process.env.NEURODRIVE_STOCKAGE || 'chiffre').toLowerCase();
if (!['chiffre', 'clair', 'memoire'].includes(stockage)) {
  console.error(`Stockage inconnu « ${stockage} » : utilisez chiffre, clair ou memoire.`);
  process.exit(1);
}
const dataDir = path.resolve(args.donnees || process.env.NEURODRIVE_DONNEES || path.join(racine, 'data'));
const port = Number(args.port || process.env.NEURODRIVE_PORT || 3717);
const simulation = args.simulation ? true : process.platform !== 'win32';

if (args.reinitialiser && fs.existsSync(dataDir)) {
  const ts = new Date().toISOString().replace(/[:.]/g, '-');
  for (const f of ['neurodrive.dat', 'neurodrive.json']) {
    const src = path.join(dataDir, f);
    if (fs.existsSync(src)) fs.renameSync(src, `${src}.ancien-${ts}`);
  }
}

let instance;
function quitter(code = 0) {
  try { if (instance) instance.arreter(); } catch (e) { console.error(e.message); }
  setTimeout(() => process.exit(code), 600);
}

function alerteFatale(texte) {
  console.error(`\n[NeuroDrive] ${texte}\n`);
  if (process.platform === 'win32' && !simulation) {
    try {
      const { creerPlateforme } = require('./plateforme');
      creerPlateforme({ racine, dataDir, simulation: false }).alerte(texte);
    } catch { /* la console suffit */ }
  }
}

try {
  instance = creerApplication({ racine, dataDir, port, stockage, simulation, quitter: () => quitter(0) });
} catch (e) {
  alerteFatale(`Démarrage impossible : ${e.message}`);
  setTimeout(() => process.exit(1), 1500);
  return;
}
const { server, store, app, ouvrirFenetre, persistence } = instance;

server.listen(port, '127.0.0.1', () => {
  instance.demarrer();
  const lien = `http://127.0.0.1:${port}/`;
  if (args.ouvrir && !args['arriere-plan']) setTimeout(ouvrirFenetre, 200);
  const p = persistence();
  console.log('');
  console.log(`  NeuroDrive ${VERSION} — assistant de motivation et d'apprentissage`);
  console.log('  ────────────────────────────────────────────────────────────────');
  console.log(`  Application   : ${lien}`);
  console.log(`  Données       : ${p.kind}${p.file ? ' → ' + p.file : ' (perdues à l’arrêt)'}`);
  console.log(`  Intégrations  : ${simulation ? 'simulées' : 'Windows (zone de notification, messages flottants, VLC)'}`);
  console.log(`  Formations    : ${store.all('formations').length}`);
  for (const a of app.alertes) console.log(`  ! ${a.texte}`);
  console.log('  Arrêt         : menu de l’icône NeuroDrive > Quitter (ou Ctrl+C)');
  console.log('');
  for (const a of app.alertes) if (a.niveau === 'erreur') instance.plateforme.alerte(a.texte);
});

server.on('error', (e) => {
  if (e.code !== 'EADDRINUSE') { alerteFatale(`Erreur du serveur : ${e.message}`); process.exit(1); }
  // Port occupé : si c'est déjà NeuroDrive, on ouvre sa fenêtre et on s'arrête.
  http.get({ host: '127.0.0.1', port, path: '/api/ping', headers: { Host: `127.0.0.1:${port}` }, timeout: 2000 }, (res) => {
    let corps = '';
    res.on('data', (c) => { corps += c; });
    res.on('end', () => {
      let dejaLance = false;
      try { dejaLance = JSON.parse(corps).application === 'NeuroDrive'; } catch { /* autre application */ }
      if (dejaLance) {
        console.log(`\n  NeuroDrive est déjà démarré sur http://127.0.0.1:${port}/.`);
        if (!args['arriere-plan']) instance.plateforme.ouvrirFenetre(`http://127.0.0.1:${port}/`);
        setTimeout(() => process.exit(0), 800);
      } else {
        alerteFatale(`Le port ${port} est utilisé par une autre application. Lancez NeuroDrive avec --port=3718 par exemple.`);
        setTimeout(() => process.exit(1), 1500);
      }
    });
  }).on('error', () => { alerteFatale(`Le port ${port} est indisponible.`); setTimeout(() => process.exit(1), 1500); });
});

for (const sig of ['SIGINT', 'SIGTERM', 'SIGHUP', 'SIGBREAK']) {
  try { process.on(sig, () => quitter(0)); } catch { /* signal non pris en charge */ }
}
process.on('uncaughtException', (e) => {
  console.error(e);
  try { app.technique(`exception : ${e.stack || e.message}`); instance.sauvegarder(); } catch { /* rien */ }
});
