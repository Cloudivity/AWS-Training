#!/usr/bin/env node
'use strict';
/**
 * ArchiTASC — prototype local.
 *
 *   node server/index.js [--port=3000] [--stockage=xml|xlsx|memoire] [--fichier=chemin] [--reinitialiser] [--ouvrir]
 *
 * --ouvrir : ouvre le navigateur par défaut une fois le serveur prêt ; si ArchiTASC tourne déjà
 *            sur ce port, ouvre simplement le navigateur sur l'instance existante.
 *
 * Variables d'environnement équivalentes : PORT, STOCKAGE, FICHIER_DONNEES, HOTE.
 */
const path = require('path');
const fs = require('fs');
const http = require('http');
const { spawn } = require('child_process');
const { creerApplication, VERSION } = require('./app');

const args = Object.fromEntries(process.argv.slice(2).map((a) => {
  const m = /^--([^=]+)(?:=(.*))?$/.exec(a);
  return m ? [m[1], m[2] === undefined ? true : m[2]] : [a, true];
}));

const racine = path.join(__dirname, '..');
const stockage = String(args.stockage || process.env.STOCKAGE || 'xml').toLowerCase();
if (!['xml', 'xlsx', 'memoire'].includes(stockage)) {
  console.error(`Stockage inconnu « ${stockage} » : utilisez xml, xlsx ou memoire.`);
  process.exit(1);
}
const dataDir = path.join(racine, 'data');
const fichier = path.resolve(args.fichier || process.env.FICHIER_DONNEES || path.join(dataDir, stockage === 'xlsx' ? 'architasc-base.xlsx' : 'architasc-base.xml'));
const port = Number(args.port || process.env.PORT || 3000);
const hote = args.hote || process.env.HOTE || '127.0.0.1';

if (args.reinitialiser && fs.existsSync(fichier)) fs.renameSync(fichier, `${fichier}.${Date.now()}.ancien`);

const config = { stockage, fichier, dataDir, port, publicDir: path.join(racine, 'public') };
const { server, sauvegarderMaintenant, persistence, store } = creerApplication(config);

/** Ouvre une adresse dans le navigateur par défaut du poste. */
function ouvrirNavigateur(url) {
  const [cmd, opts] = process.platform === 'win32' ? ['rundll32', ['url.dll,FileProtocolHandler', url]]
    : process.platform === 'darwin' ? ['open', [url]] : ['xdg-open', [url]];
  try {
    const p = spawn(cmd, opts, { detached: true, stdio: 'ignore', windowsHide: true });
    p.on('error', () => console.log(`  Ouvrez votre navigateur sur ${url}`));
    p.unref();
  } catch { console.log(`  Ouvrez votre navigateur sur ${url}`); }
}

server.listen(port, hote, () => {
  const lien = `http://localhost:${port}`;
  if (args.ouvrir) setTimeout(() => ouvrirNavigateur(lien), 300);
  console.log('');
  console.log(`  ArchiTASC ${VERSION} — pilotage des dossiers d'architecture (prototype local)`);
  console.log('  ─────────────────────────────────────────────────────────────────────');
  console.log(`  Application      : ${lien}`);
  console.log(`  Stockage         : ${persistence.kind}${persistence.file ? ' → ' + path.relative(process.cwd(), persistence.file) : ' (données perdues à l’arrêt)'}`);
  console.log(`  Projets chargés  : ${store.all('projets').length}`);
  console.log(`  Arrêt            : ${args.ouvrir ? 'fermez cette fenêtre (ou Ctrl+C)' : 'Ctrl+C'}`);
  console.log('');
});

server.on('error', (e) => {
  if (e.code !== 'EADDRINUSE') { console.error(e); process.exit(1); }
  // Port occupé : si c'est déjà ArchiTASC, on se contente d'ouvrir le navigateur dessus.
  const lien = `http://localhost:${port}`;
  http.get(`${lien}/api/session`, (res) => {
    let corps = '';
    res.on('data', (c) => { corps += c; });
    res.on('end', () => {
      let dejaLance = false;
      try { dejaLance = !!JSON.parse(corps).utilisateur; } catch { /* autre application */ }
      if (dejaLance) {
        console.log(`\n  ArchiTASC est déjà démarré sur ${lien}.`);
        if (args.ouvrir) ouvrirNavigateur(lien);
        setTimeout(() => process.exit(0), 500);
      } else {
        console.error(`Le port ${port} est utilisé par une autre application. Relancez avec --port=3001 par exemple.`);
        process.exit(1);
      }
    });
  }).on('error', () => {
    console.error(`Le port ${port} est déjà utilisé. Relancez avec --port=3001 par exemple.`);
    process.exit(1);
  });
});

const arret = () => {
  try { if (persistence.kind !== 'memoire') sauvegarderMaintenant(); } catch (e) { console.error(e.message); }
  console.log('\n  Données sauvegardées. À bientôt.');
  process.exit(0);
};
process.on('SIGINT', arret);
process.on('SIGTERM', arret);
// Fermeture de la fenêtre de console sous Windows : sauvegarde avant arrêt.
process.on('SIGHUP', arret);
