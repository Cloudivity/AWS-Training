#!/usr/bin/env node
'use strict';
/**
 * ArchiTASC — prototype local.
 *
 *   node server/index.js [--port=3000] [--stockage=xml|xlsx|memoire] [--fichier=chemin] [--reinitialiser]
 *
 * Variables d'environnement équivalentes : PORT, STOCKAGE, FICHIER_DONNEES, HOTE.
 */
const path = require('path');
const fs = require('fs');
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

server.listen(port, hote, () => {
  const lien = `http://localhost:${port}`;
  console.log('');
  console.log(`  ArchiTASC ${VERSION} — pilotage des dossiers d'architecture (prototype local)`);
  console.log('  ─────────────────────────────────────────────────────────────────────');
  console.log(`  Application      : ${lien}`);
  console.log(`  Stockage         : ${persistence.kind}${persistence.file ? ' → ' + path.relative(process.cwd(), persistence.file) : ' (données perdues à l’arrêt)'}`);
  console.log(`  Projets chargés  : ${store.all('projets').length}`);
  console.log('  Arrêt            : Ctrl+C');
  console.log('');
});

server.on('error', (e) => {
  if (e.code === 'EADDRINUSE') console.error(`Le port ${port} est déjà utilisé. Relancez avec --port=3001 par exemple.`);
  else console.error(e);
  process.exit(1);
});

const arret = () => {
  try { if (persistence.kind !== 'memoire') sauvegarderMaintenant(); } catch (e) { console.error(e.message); }
  console.log('\n  Données sauvegardées. À bientôt.');
  process.exit(0);
};
process.on('SIGINT', arret);
process.on('SIGTERM', arret);
