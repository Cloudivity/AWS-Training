#!/usr/bin/env node
'use strict';
/**
 * Construit le paquet d'installation complet pour Windows (x64) :
 * application + moteur Node.js portable (node.exe) + scripts d'installation.
 *
 *   node outils/paquet-windows.js [--node=22.23.5] [--sha256=<empreinte attendue>] [--licence=chemin/LICENSE]
 *
 * node.exe est récupéré via le registre npm (paquet node-win-x64, binaire officiel reconditionné)
 * puis son empreinte SHA-256 est contrôlée contre celle publiée par nodejs.org (SHASUMS256.txt).
 * Les modules npm de production (SDK Claude pour le coach IA facultatif) sont joints, sans
 * fichiers de types ni cartes de sources.
 * Résultat : dist/NeuroDrive-installation-windows-v<version>.zip
 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const zlib = require('zlib');
const https = require('https');
const crypto = require('crypto');
const { execFileSync } = require('child_process');
const { writeZip } = require('./zip');

// Empreintes officielles vérifiées (https://nodejs.org/dist/v<version>/SHASUMS256.txt, ligne win-x64/node.exe)
const EMPREINTES_CONNUES = {
  '22.23.5': '247e9693d316da9857e44990e5e11709f596f18112251b8026ec6eed80bdf38a',
};

const args = Object.fromEntries(process.argv.slice(2).map((a) => {
  const m = /^--([^=]+)(?:=(.*))?$/.exec(a);
  return m ? [m[1], m[2] === undefined ? true : m[2]] : [a, true];
}));
const racine = path.join(__dirname, '..');
const versionNode = args.node || '22.23.5';
const versionApp = JSON.parse(fs.readFileSync(path.join(racine, 'package.json'), 'utf8')).version;

function journal(m) { console.log(`  ${m}`); }

function telechargerTexte(url) {
  return new Promise((resolve) => {
    https.get(url, { timeout: 15000 }, (res) => {
      if (res.statusCode !== 200) { res.resume(); return resolve(null); }
      let t = '';
      res.setEncoding('utf8');
      res.on('data', (c) => { t += c; });
      res.on('end', () => resolve(t));
    }).on('error', () => resolve(null)).on('timeout', function () { this.destroy(); resolve(null); });
  });
}

/** Lit une archive tar (déjà décompressée) et renvoie le contenu du fichier demandé. */
function extraireDuTar(tar, nomCherche) {
  let p = 0;
  while (p + 512 <= tar.length) {
    const entete = tar.subarray(p, p + 512);
    if (entete.every((o) => o === 0)) break;
    const nom = entete.subarray(0, 100).toString('utf8').replace(/\0.*$/s, '');
    const prefixe = entete.subarray(345, 500).toString('utf8').replace(/\0.*$/s, '');
    const taille = parseInt(entete.subarray(124, 136).toString('utf8').replace(/\0.*$/s, '').trim() || '0', 8);
    const complet = prefixe ? `${prefixe}/${nom}` : nom;
    p += 512;
    if (complet === nomCherche) return tar.subarray(p, p + taille);
    p += Math.ceil(taille / 512) * 512;
  }
  return null;
}

function fichiersApplication(dir, base = '') {
  const exclus = new Set(['runtime', 'dist', 'node_modules', 'captures', '.git']);
  const out = [];
  for (const e of fs.readdirSync(path.join(dir, base), { withFileTypes: true })) {
    const rel = base ? `${base}/${e.name}` : e.name;
    if (!base && (exclus.has(e.name) || e.name.startsWith('.'))) continue;
    if (e.isDirectory()) {
      if (rel === 'data') { out.push('data/.gitkeep'); continue; }
      out.push(...fichiersApplication(dir, rel));
    } else out.push(rel);
  }
  return out;
}

/** Fichiers des modules npm utiles à l'exécution (sans .map, déclarations TypeScript ni sources). */
function fichiersModules(dir, base = 'node_modules') {
  const out = [];
  if (!fs.existsSync(path.join(dir, base))) return out;
  for (const e of fs.readdirSync(path.join(dir, base), { withFileTypes: true })) {
    const rel = `${base}/${e.name}`;
    if (e.isDirectory()) {
      if (e.name === 'src' || e.name === '.bin' || e.name === '.cache') continue;
      out.push(...fichiersModules(dir, rel));
    } else if (!/\.(map|ts|mts|cts)$/i.test(e.name) && e.name !== '.package-lock.json') out.push(rel);
  }
  return out;
}

(async () => {
  console.log(`\n  Paquet d'installation Windows — NeuroDrive ${versionApp}, Node.js ${versionNode}\n`);
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'neurodrive-paquet-'));
  journal(`Téléchargement de node-win-x64@${versionNode} depuis le registre npm…`);
  execFileSync(process.platform === 'win32' ? 'npm.cmd' : 'npm', ['pack', `node-win-x64@${versionNode}`, '--silent'], { cwd: tmp, stdio: ['ignore', 'ignore', 'inherit'], shell: process.platform === 'win32' });
  const tgz = fs.readdirSync(tmp).find((f) => f.endsWith('.tgz'));
  if (!tgz) throw new Error('Archive npm introuvable après « npm pack ».');
  const nodeExe = extraireDuTar(zlib.gunzipSync(fs.readFileSync(path.join(tmp, tgz))), 'package/bin/node.exe');
  if (!nodeExe) throw new Error('node.exe absent de l’archive npm.');
  const empreinte = crypto.createHash('sha256').update(nodeExe).digest('hex');
  journal(`node.exe : ${(nodeExe.length / 1048576).toFixed(1)} Mo, SHA-256 ${empreinte}`);

  let attendue = args.sha256 || EMPREINTES_CONNUES[versionNode] || null;
  if (!attendue) {
    const sums = await telechargerTexte(`https://nodejs.org/dist/v${versionNode}/SHASUMS256.txt`);
    const ligne = sums && sums.split('\n').find((l) => l.trim().endsWith(' win-x64/node.exe'));
    attendue = ligne ? ligne.trim().split(/\s+/)[0] : null;
  }
  if (!attendue) throw new Error(`Empreinte officielle introuvable : relancez avec --sha256=<valeur de win-x64/node.exe dans https://nodejs.org/dist/v${versionNode}/SHASUMS256.txt>.`);
  if (attendue !== empreinte) throw new Error(`Empreinte de node.exe différente de l’empreinte officielle (${attendue}) : paquet refusé.`);
  journal('Empreinte conforme au binaire officiel publié par nodejs.org.');

  const candidats = [args.licence, path.join(path.dirname(process.execPath), 'LICENSE'), path.join(path.dirname(process.execPath), '..', 'LICENSE')].filter(Boolean);
  const licence = candidats.find((c) => fs.existsSync(c));
  const texteLicence = licence ? fs.readFileSync(licence)
    : Buffer.from(`Node.js ${versionNode} est distribué sous licence MIT et licences tierces :\nhttps://github.com/nodejs/node/blob/v${versionNode}/LICENSE\n`);
  journal(licence ? `Licence Node.js reprise de ${licence}` : 'Licence Node.js : lien vers le texte officiel.');

  const dependances = Object.keys(JSON.parse(fs.readFileSync(path.join(racine, 'package.json'), 'utf8')).dependencies || {});
  const manquantes = dependances.filter((d) => !fs.existsSync(path.join(racine, 'node_modules', d, 'package.json')));
  if (manquantes.length) {
    journal(`Installation des modules de production (${manquantes.join(', ')})…`);
    execFileSync(process.platform === 'win32' ? 'npm.cmd' : 'npm', ['install', '--omit=dev', '--no-audit', '--no-fund', '--silent'], { cwd: racine, stdio: ['ignore', 'ignore', 'inherit'], shell: process.platform === 'win32' });
  }
  const modules = fichiersModules(racine);
  journal(`Modules npm joints : ${modules.length} fichiers.`);
  const entrees = [...fichiersApplication(racine), ...modules].map((rel) => ({ name: `NeuroDrive/${rel}`, data: fs.readFileSync(path.join(racine, rel)) }));
  entrees.push({ name: 'NeuroDrive/runtime/node.exe', data: nodeExe });
  entrees.push({ name: 'NeuroDrive/runtime/LICENSE-nodejs.txt', data: texteLicence });
  entrees.push({ name: 'NeuroDrive/runtime/LISEZMOI.txt', data: Buffer.from(`Moteur Node.js ${versionNode} (Windows x64) embarqué pour NeuroDrive.\r\nSHA-256 de node.exe : ${empreinte}\r\nVérifiable sur https://nodejs.org/dist/v${versionNode}/SHASUMS256.txt (ligne win-x64/node.exe).\r\n`) });

  fs.mkdirSync(path.join(racine, 'dist'), { recursive: true });
  const sortie = path.join(racine, 'dist', `NeuroDrive-installation-windows-v${versionApp}.zip`);
  journal(`Compression de ${entrees.length} fichiers…`);
  fs.writeFileSync(sortie, writeZip(entrees));
  fs.rmSync(tmp, { recursive: true, force: true });
  journal(`Paquet prêt : ${path.relative(process.cwd(), sortie)} (${(fs.statSync(sortie).size / 1048576).toFixed(1)} Mo)\n`);
})().catch((e) => { console.error(`\n  [ERREUR] ${e.message}\n`); process.exit(1); });
