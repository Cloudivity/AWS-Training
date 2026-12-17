'use strict';
/**
 * Pilotage de VLC par son interface web (HTTP) locale.
 *
 * NeuroDrive lance chaque vidéo dans une instance VLC dédiée avec l'interface HTTP activée
 * (127.0.0.1, port et mot de passe aléatoires) : il peut ensuite lire l'état et la position
 * de chaque instance qu'il a lancée. Pour mettre les autres vidéos en pause, il utilise la
 * commande « pl_forcepause » (pause forcée) et seulement sur les instances en lecture :
 * une vidéo déjà en pause n'est jamais relancée (la commande « pl_pause » bascule, on l'évite).
 *
 * Les instances VLC ouvertes hors NeuroDrive ne sont pas pilotables (sauf si l'utilisateur a
 * activé l'interface web de VLC et renseigné son port) : elles sont signalées en mode manuel.
 */
const http = require('http');
const net = require('net');
const crypto = require('crypto');

class RegistreVlc {
  constructor() { this.instances = new Map(); }
  ajouter(inst) { this.instances.set(inst.cle || String(inst.pid || inst.port), { ...inst, cle: inst.cle || String(inst.pid || inst.port) }); }
  retirer(cle) { this.instances.delete(cle); }
  liste() { return [...this.instances.values()]; }
  parChapitre(chapitreId) { return this.liste().find((i) => i.chapitreId === chapitreId) || null; }
}

function requete(inst, query = '', timeout = 1500) {
  return new Promise((resolve, reject) => {
    const auth = Buffer.from(`:${inst.motDePasse || ''}`).toString('base64');
    const req = http.get({ host: inst.hote || '127.0.0.1', port: inst.port, path: `/requests/status.json${query}`, headers: { Authorization: `Basic ${auth}` }, timeout }, (res) => {
      let corps = '';
      res.setEncoding('utf8');
      res.on('data', (c) => { corps += c; });
      res.on('end', () => {
        if (res.statusCode === 401) return reject(new Error('mot de passe VLC refusé'));
        if (res.statusCode !== 200) return reject(new Error(`réponse VLC ${res.statusCode}`));
        try { resolve(JSON.parse(corps)); } catch { reject(new Error('réponse VLC illisible')); }
      });
    });
    req.on('timeout', () => { req.destroy(new Error('VLC ne répond pas')); });
    req.on('error', reject);
  });
}

async function statut(inst) {
  const s = await requete(inst);
  return { etat: s.state, position: Number(s.time) || 0, duree: Number(s.length) || 0 };
}

async function commande(inst, cmd, extra = '') {
  return requete(inst, `?command=${encodeURIComponent(cmd)}${extra}`);
}

/**
 * Met en pause les instances en lecture, sauf `exclure` (clé de l'instance à garder).
 * Renvoie le détail par instance ; les instances injoignables sont retirées du registre.
 */
async function pauserAutres(registre, { exclure = null, supplementaires = [] } = {}) {
  const resultats = [];
  const cibles = [...registre.liste().filter((i) => i.cle !== exclure), ...supplementaires];
  for (const inst of cibles) {
    try {
      const s = await statut(inst);
      if (s.etat === 'playing') {
        await commande(inst, 'pl_forcepause');
        resultats.push({ cle: inst.cle, libelle: inst.libelle || `VLC ${inst.port}`, avant: 'playing', action: 'mise en pause' });
      } else {
        resultats.push({ cle: inst.cle, libelle: inst.libelle || `VLC ${inst.port}`, avant: s.etat, action: 'inchangée' });
      }
    } catch (e) {
      if (registre.instances.has(inst.cle)) registre.retirer(inst.cle);
      resultats.push({ cle: inst.cle, libelle: inst.libelle || `VLC ${inst.port}`, avant: 'injoignable', action: 'ignorée', detail: e.message });
    }
  }
  return resultats;
}

/** Reprend la lecture d'une instance existante (pause forcée → reprise forcée). */
async function reprendre(inst, positionSec) {
  if (positionSec) await commande(inst, 'seek', `&val=${Math.max(0, Math.round(positionSec))}`);
  await commande(inst, 'pl_forceresume');
}

function portLibre() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.unref();
    srv.on('error', reject);
    srv.listen(0, '127.0.0.1', () => {
      const { port } = srv.address();
      srv.close(() => resolve(port));
    });
  });
}

/** Arguments de lancement d'une instance VLC dédiée, pilotable et reprise à la bonne position. */
function argumentsLancement({ fichier, positionSec, port, motDePasse }) {
  const args = ['--no-one-instance', '--extraintf=http', '--http-host=127.0.0.1', `--http-port=${port}`, `--http-password=${motDePasse}`, '--no-qt-privacy-ask'];
  if (positionSec > 0) args.push(`--start-time=${Math.round(positionSec)}`);
  args.push(fichier);
  return args;
}

const motDePasse = () => crypto.randomBytes(9).toString('hex');

module.exports = { RegistreVlc, statut, commande, pauserAutres, reprendre, portLibre, argumentsLancement, motDePasse };
