'use strict';
/**
 * Assemblage de NeuroDrive : dépôt chiffré, données initiales, plateforme (Windows ou simulée),
 * boucle des rappels et serveur HTTP local protégé (hôte vérifié + jeton par lancement).
 */
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { URL } = require('url');
const { Router, readBody, sendJson, serveStatic } = require('./core/http');
const { AppError } = require('./core/util');
const { obtenirCle, supprimerCle } = require('./core/chiffrement');
const { Store } = require('./data/store');
const { createPersistence, DonneesIllisibles } = require('./data/persistence');
const { peupler } = require('./data/seed');
const { App } = require('./domain/context');
const { creerPlateforme } = require('./plateforme');
const focus = require('./domain/focus');
const rappels = require('./domain/rappels');
const parametres = require('./domain/parametres');
const routes = require('./api/routes');

const VERSION = '1.0.2';
const ENTETE_JETON = 'x-neurodrive-jeton';
const FRAICHEUR_ACTIVITE_MS = 2 * 60 * 1000;

/**
 * @param {object} config
 *  racine, dataDir, publicDir, port, stockage ('chiffre'|'clair'|'memoire'), simulation (bool),
 *  horloge (fn → Date, tests), plateforme (injection, tests), tickMs (0 = pas de boucle),
 *  jeton (imposé, tests), dpapi (bool), quitter (fn appelée depuis la zone de notification)
 */
function creerApplication(config) {
  const racine = config.racine || path.join(__dirname, '..');
  const dataDir = config.dataDir || path.join(racine, 'data');
  const publicDir = config.publicDir || path.join(racine, 'public');
  const stockage = config.stockage || 'chiffre';
  fs.mkdirSync(dataDir, { recursive: true });

  const store = new Store();
  const plateforme = config.plateforme || creerPlateforme({ racine, dataDir, simulation: config.simulation });
  const app = new App({ store, plateforme, horloge: config.horloge, config });
  const jeton = config.jeton || crypto.randomBytes(24).toString('hex');
  const horodatage = () => new Date().toISOString().replace(/[:.]/g, '-');

  /* ------------------------------------------------------------ Persistance */
  let protection = null;
  const dpapi = config.dpapi !== undefined ? config.dpapi : process.platform === 'win32';
  function cle() {
    if (stockage !== 'chiffre') return null;
    try {
      const r = obtenirCle(dataDir, { windows: dpapi });
      protection = r.protection;
      if (r.avertissement) app.alertes.push({ niveau: 'attention', texte: r.avertissement });
      return r.cle;
    } catch (e) {
      // Clé illisible (profil Windows différent…) : on la met de côté avec les données, jamais supprimée.
      const ts = horodatage();
      for (const f of ['cle.dpapi', 'neurodrive.dat', 'neurodrive.dat.bak']) {
        const src = path.join(dataDir, f);
        if (fs.existsSync(src)) fs.renameSync(src, `${src}.illisible-${ts}`);
      }
      app.alertes.push({ niveau: 'erreur', texte: `La clé de chiffrement n’a pas pu être lue (${e.message}). Les anciennes données ont été mises de côté dans le dossier data (suffixe .illisible-${ts}) et NeuroDrive repart de zéro. Elles restent lisibles depuis le compte Windows d’origine.` });
      const r = obtenirCle(dataDir, { windows: dpapi });
      protection = r.protection;
      return r.cle;
    }
  }
  let persistence = createPersistence(stockage, { dossier: dataDir, cle: cle() });

  let minuteurSauvegarde = null;
  let derniereSauvegarde = null;
  const sauvegarder = () => {
    clearTimeout(minuteurSauvegarde);
    minuteurSauvegarde = null;
    try {
      persistence.save(store.snapshot());
      derniereSauvegarde = new Date().toISOString();
    } catch (e) {
      app.technique(`Sauvegarde impossible : ${e.message}`);
      console.error(`[NeuroDrive] Sauvegarde impossible : ${e.message}`);
    }
  };
  store.onChange(() => {
    if (persistence.kind === 'memoire') return;
    if (!minuteurSauvegarde) minuteurSauvegarde = setTimeout(sauvegarder, 400);
  });

  /** Recharge un dépôt vide selon le mode, en conservant les paramètres existants si demandé. */
  function reinitialiser(mode = 'exemple', { garderParametres = true } = {}) {
    const anciens = garderParametres ? store.singleton('parametres') : null;
    store.silent++;
    try {
      store.reset();
      if (anciens) store.setSingleton('parametres', anciens);
      app.paramsComplets();
      app.params().premierLancement = !garderParametres;
      peupler(app, mode);
      if (mode === 'demo' || garderParametres) app.params().premierLancement = false;
    } finally { store.silent--; }
    sauvegarder();
    parametres.appliquerSurveillance(app);
  }

  /** Suppression complète : données, sauvegardes et clé ; NeuroDrive repart comme au premier lancement. */
  function supprimerTout() {
    clearTimeout(minuteurSauvegarde);
    minuteurSauvegarde = null;
    for (const f of fs.readdirSync(dataDir)) {
      if (/^neurodrive\.(dat|json)(\.bak|\.tmp)?$/.test(f) || /\.illisible-/.test(f)) fs.rmSync(path.join(dataDir, f), { force: true });
    }
    supprimerCle(dataDir);
    app.alertes.length = 0;
    persistence = createPersistence(stockage, { dossier: dataDir, cle: cle() });
    reinitialiser('exemple', { garderParametres: false });
    if (plateforme.demarrageAuto && app.params().windows.demarrageAuto === false) plateforme.demarrageAuto(false).catch(() => {});
  }

  let charge = false;
  try {
    const snap = persistence.load();
    if (snap) { store.load(snap); charge = true; }
  } catch (e) {
    if (!(e instanceof DonneesIllisibles)) throw e;
    const ts = horodatage();
    fs.renameSync(persistence.file, `${persistence.file}.illisible-${ts}`);
    app.alertes.push({ niveau: 'erreur', texte: `Le fichier de données était illisible (${e.message}). Il a été conservé sous ${path.basename(persistence.file)}.illisible-${ts} ; la copie de sécurité ${path.basename(persistence.file)}.bak peut aussi être restaurée.` });
  }
  if (!charge || !store.singleton('parametres')) reinitialiser('exemple', { garderParametres: false });
  else { app.paramsComplets(); if (!app.params().installeLe) app.params().installeLe = app.maintenant().toISOString(); }

  /* ------------------------------------------------- Compagnon Windows */
  const url = () => `http://127.0.0.1:${config.port}/`;
  const ouvrirFenetre = () => plateforme.ouvrirFenetre(url());

  async function surEvenement(m) {
    try {
      if (m.evt === 'menu') {
        if (m.action === 'ouvrir') ouvrirFenetre();
        else if (m.action === 'bloque') { app.demandeInterface = { vue: 'bloque', date: Date.now() }; ouvrirFenetre(); }
        else if (m.action === 'commencer5') {
          if (!focus.active(app)) await focus.demarrer(app, { mode: 'activation', origine: 'zoneNotification' });
          app.demandeInterface = { vue: 'focus', date: Date.now() };
          ouvrirFenetre();
        } else if (m.action === 'suspendre') { rappels.suspendre(app, 60); plateforme.etatRappels(true); }
        else if (m.action === 'reprendre') { rappels.suspendre(app, 0); plateforme.etatRappels(false); }
        else if (m.action === 'quitter' && config.quitter) config.quitter();
      } else if (m.evt === 'reponse') {
        const r = await rappels.repondre(app, m.id, m.bouton);
        if (r.session) { app.demandeInterface = { vue: 'focus', date: Date.now() }; ouvrirFenetre(); }
      } else if (m.evt === 'bandeau') {
        if (m.action === 'pause') focus.pause(app);
        else if (m.action === 'reprendre') focus.reprendre(app);
        else if (m.action === 'terminer') await focus.terminer(app, {});
        else if (m.action === 'ouvrir') { app.demandeInterface = { vue: 'focus', date: Date.now() }; ouvrirFenetre(); }
      } else if (m.evt === 'erreur') app.technique(`compagnon : ${m.detail || m.message || 'erreur'}`);
    } catch (e) {
      app.technique(`événement ${m.evt}/${m.action || m.bouton || ''} : ${e.message}`);
    }
  }

  /* ------------------------------------------------------------ Boucle */
  let enCours = false;
  async function tick() {
    if (enCours) return;
    enCours = true;
    try {
      await focus.tick(app);
      if (!app.params().premierLancement) {
        const a = plateforme.derniereActivite;
        const frais = a && Date.now() - new Date(a.date).getTime() < FRAICHEUR_ACTIVITE_MS ? a : null;
        rappels.verifier(app, frais);
      }
    } catch (e) {
      app.technique(`boucle : ${e.message}`);
    } finally { enCours = false; }
  }
  let minuteurBoucle = null;
  function demarrer() {
    plateforme.demarrer({ surEvenement });
    if (plateforme.demarrageAutoActif) {
      const actif = plateforme.demarrageAutoActif();
      if (actif !== null && app.params().windows.demarrageAuto !== actif) { app.params().windows.demarrageAuto = actif; store.changed(); }
    }
    parametres.appliquerSurveillance(app);
    const r = app.params().rappels;
    plateforme.etatRappels(!!(r.suspenduJusqu && new Date(r.suspenduJusqu) > new Date()));
    const s = focus.active(app);
    if (s) focus.pause(app); // une session restée ouverte à l'arrêt reprend en pause, jamais en comptant le temps d'absence
    const ms = config.tickMs === undefined ? 30000 : config.tickMs;
    if (ms > 0) { minuteurBoucle = setInterval(tick, ms); minuteurBoucle.unref(); setTimeout(tick, 3000).unref(); }
  }
  function arreter() {
    clearInterval(minuteurBoucle);
    if (persistence.kind !== 'memoire') sauvegarder();
    plateforme.arreter();
  }

  /* ------------------------------------------------------------- HTTP */
  const router = new Router();
  const ctx = {
    app, version: VERSION, plateforme, reinitialiser, supprimerTout, sauvegarder,
    stockage: () => ({ mode: persistence.kind, protection, fichier: persistence.file ? path.basename(persistence.file) : null, dossier: dataDir, derniereSauvegarde }),
  };
  routes.enregistrer(router, ctx);
  router.get('/api/interface', () => { const d = app.demandeInterface; app.demandeInterface = null; return { demande: d && Date.now() - d.date < 60000 ? d.vue : null }; });

  const hotesAutorises = () => new Set([`127.0.0.1:${config.port}`, `localhost:${config.port}`]);
  const injecter = (html) => html.replace('__JETON__', jeton).replace('__VERSION__', VERSION);

  async function handle(req, res) {
    // Protection contre le « DNS rebinding » : seules les adresses locales sont servies.
    if (!hotesAutorises().has(String(req.headers.host || '').toLowerCase())) {
      res.writeHead(421, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Hôte non autorisé.');
      return;
    }
    const u = new URL(req.url, 'http://127.0.0.1');
    const pathname = u.pathname;
    if (!pathname.startsWith('/api/')) {
      if (req.method === 'GET' && serveStatic(publicDir, res, pathname, injecter)) return;
      if (req.method === 'GET' && !path.extname(pathname) && serveStatic(publicDir, res, '/index.html', injecter)) return;
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Introuvable');
      return;
    }
    try {
      if (pathname !== '/api/ping') {
        const fourni = String(req.headers[ENTETE_JETON] || '');
        const ok = fourni.length === jeton.length && crypto.timingSafeEqual(Buffer.from(fourni), Buffer.from(jeton));
        if (!ok) throw new AppError(403, 'Accès refusé : ouvrez NeuroDrive depuis son raccourci.');
      }
      const m = router.match(req.method, pathname);
      if (!m) throw new AppError(404, 'Ressource API inconnue.');
      const body = ['POST', 'PUT', 'DELETE'].includes(req.method) ? await readBody(req) : {};
      const result = await m.handler({ params: m.params, query: u.searchParams, body });
      sendJson(res, 200, result === undefined || result === null ? { ok: true } : result);
    } catch (e) {
      if (e instanceof AppError) sendJson(res, e.status, { erreur: e.message, details: e.details || null });
      else {
        app.technique(`${req.method} ${pathname} : ${e.stack || e.message}`);
        console.error(e);
        sendJson(res, 500, { erreur: `Erreur technique : ${e.message}` });
      }
    }
  }

  const server = http.createServer((req, res) => { handle(req, res); });
  return { app, store, server, plateforme, jeton, demarrer, arreter, tick, sauvegarder, reinitialiser, supprimerTout, ouvrirFenetre, persistence: () => persistence, VERSION };
}

module.exports = { creerApplication, VERSION, ENTETE_JETON };
