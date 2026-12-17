'use strict';
/**
 * Chiffrement des données au repos.
 *
 * Les données sont chiffrées en AES-256-GCM avec une clé aléatoire de 32 octets.
 * Sous Windows, cette clé est elle-même protégée par DPAPI (portée « utilisateur courant ») :
 * seul le compte Windows qui a installé NeuroDrive peut la relire. Ailleurs (développement,
 * tests), elle est conservée dans un fichier local lisible par le seul propriétaire.
 */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { execFileSync } = require('child_process');

const FICHIER_DPAPI = 'cle.dpapi';
const FICHIER_LOCAL = 'cle.locale';

function chiffrer(buffer, cle) {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', cle, iv);
  const donnees = Buffer.concat([c.update(buffer), c.final()]);
  return { format: 'neurodrive', v: 1, alg: 'aes-256-gcm', iv: iv.toString('base64'), tag: c.getAuthTag().toString('base64'), donnees: donnees.toString('base64') };
}

function dechiffrer(enveloppe, cle) {
  if (!enveloppe || enveloppe.alg !== 'aes-256-gcm') throw new Error('Format de fichier chiffré inconnu.');
  const d = crypto.createDecipheriv('aes-256-gcm', cle, Buffer.from(enveloppe.iv, 'base64'));
  d.setAuthTag(Buffer.from(enveloppe.tag, 'base64'));
  return Buffer.concat([d.update(Buffer.from(enveloppe.donnees, 'base64')), d.final()]);
}

/** Exécute un court script PowerShell (Windows) et renvoie sa sortie texte. */
function powershell(script, timeout = 30000) {
  const encode = Buffer.from(script, 'utf16le').toString('base64');
  return execFileSync('powershell.exe', ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-EncodedCommand', encode], {
    windowsHide: true, timeout, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'],
  }).trim();
}

function dpapi(sens, base64) {
  if (!/^[A-Za-z0-9+/=]+$/.test(base64)) throw new Error('Clé mal formée.');
  const methode = sens === 'proteger' ? 'Protect' : 'Unprotect';
  return powershell(`$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; `
    + `$b=[Convert]::FromBase64String('${base64}'); `
    + `$r=[Security.Cryptography.ProtectedData]::${methode}($b,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser); `
    + `[Console]::Out.Write([Convert]::ToBase64String($r))`);
}

/**
 * Récupère (ou crée) la clé de chiffrement du dossier de données.
 * @returns {{ cle: Buffer, protection: 'dpapi'|'locale', avertissement?: string }}
 */
function obtenirCle(dossier, { windows = process.platform === 'win32' } = {}) {
  fs.mkdirSync(dossier, { recursive: true });
  const fDpapi = path.join(dossier, FICHIER_DPAPI);
  const fLocal = path.join(dossier, FICHIER_LOCAL);
  if (fs.existsSync(fDpapi)) {
    const brut = dpapi('lire', fs.readFileSync(fDpapi, 'utf8').trim());
    return { cle: Buffer.from(brut, 'base64'), protection: 'dpapi' };
  }
  if (fs.existsSync(fLocal)) {
    const cle = Buffer.from(fs.readFileSync(fLocal, 'utf8').trim(), 'base64');
    if (windows) {
      // Une clé créée sans DPAPI (PowerShell indisponible au premier lancement) est protégée dès que possible.
      try {
        fs.writeFileSync(fDpapi, dpapi('proteger', cle.toString('base64')));
        fs.rmSync(fLocal, { force: true });
        return { cle, protection: 'dpapi' };
      } catch { /* on reste en clé locale */ }
      return { cle, protection: 'locale', avertissement: 'La clé de chiffrement n’a pas pu être protégée par Windows (DPAPI) : elle est conservée dans le dossier de données.' };
    }
    return { cle, protection: 'locale' };
  }
  const cle = crypto.randomBytes(32);
  if (windows) {
    try {
      fs.writeFileSync(fDpapi, dpapi('proteger', cle.toString('base64')));
      return { cle, protection: 'dpapi' };
    } catch { /* repli ci-dessous */ }
  }
  fs.writeFileSync(fLocal, cle.toString('base64'), { mode: 0o600 });
  return windows
    ? { cle, protection: 'locale', avertissement: 'La clé de chiffrement n’a pas pu être protégée par Windows (DPAPI) : elle est conservée dans le dossier de données.' }
    : { cle, protection: 'locale' };
}

function supprimerCle(dossier) {
  for (const f of [FICHIER_DPAPI, FICHIER_LOCAL]) fs.rmSync(path.join(dossier, f), { force: true });
}

module.exports = { chiffrer, dechiffrer, obtenirCle, supprimerCle, powershell };
