'use strict';
/**
 * Assemblage de l'application : dépôt, persistance, données de démonstration, serveur HTTP.
 */
const http = require('http');
const path = require('path');
const { URL } = require('url');
const { Router, parseCookies, readBody, sendJson, sendFile, serveStatic } = require('./core/http');
const { AppError } = require('./core/util');
const { Store } = require('./data/store');
const { createPersistence } = require('./data/persistence');
const { seed } = require('./data/seed');
const { App } = require('./domain/context');
const SP = require('./services/sharepoint');
const routes = require('./api/routes');

const VERSION = '0.10.0';
const COOKIE = 'architasc_user';
const UTILISATEUR_DEFAUT = 'cmartin';

function creerApplication(config) {
  const store = new Store();
  const persistence = createPersistence(config.stockage, config.fichier);
  const app = new App({ store, config });

  const charger = () => {
    const snap = persistence.load();
    if (snap) store.load(snap);
    return !!snap;
  };

  const reinitialiser = () => {
    store.silent++;
    store.reset();
    SP.purger(app);
    seed(app, { now: new Date() });
    store.silent--;
    sauvegarderMaintenant();
  };

  let timer = null;
  let derniereSauvegarde = null;
  const sauvegarderMaintenant = () => {
    clearTimeout(timer);
    timer = null;
    persistence.save(store.snapshot());
    derniereSauvegarde = new Date().toISOString();
  };
  store.onChange(() => {
    if (persistence.kind === 'memoire') return;
    if (!timer) timer = setTimeout(sauvegarderMaintenant, 250);
  });

  let charge = false;
  try { charge = charger(); } catch (e) {
    console.error(`\n[ArchiTASC] Impossible de lire ${config.fichier} : ${e.message}`);
    console.error('[ArchiTASC] Corrigez ou supprimez le fichier (une copie .bak est conservée à chaque sauvegarde).\n');
    throw e;
  }
  if (!charge || !store.get('parametres', 'GLOBAL')) reinitialiser();
  if (config.port) store.get('parametres', 'GLOBAL').urlApplication = `http://localhost:${config.port}`;

  const runtime = {
    reinitialiser,
    infos: () => ({ version: VERSION, stockage: persistence.kind, fichier: persistence.file ? path.relative(process.cwd(), persistence.file) : null, derniereSauvegarde }),
  };
  const router = new Router();
  routes.register(router, app, runtime);

  async function handle(req, res) {
    const url = new URL(req.url, 'http://localhost');
    const pathname = url.pathname;
    if (!pathname.startsWith('/api/')) {
      if (req.method === 'GET' && serveStatic(config.publicDir, req, res, pathname)) return;
      if (req.method === 'GET' && !path.extname(pathname)) { serveStatic(config.publicDir, req, res, '/index.html'); return; }
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Introuvable');
      return;
    }
    try {
      const cookies = parseCookies(req);
      if (pathname === '/api/session' && req.method === 'POST') {
        const body = await readBody(req);
        const p = store.get('personnes', body.personneId);
        if (!p || p.actif === false) throw new AppError(400, 'Utilisateur inconnu.');
        sendJson(res, 200, { ok: true }, { 'Set-Cookie': `${COOKIE}=${encodeURIComponent(p.id)}; Path=/; SameSite=Lax; HttpOnly` });
        return;
      }
      const m = router.match(req.method, pathname);
      if (!m) throw new AppError(404, 'Ressource API inconnue.');
      let userId = cookies[COOKIE] || req.headers['x-utilisateur'] || UTILISATEUR_DEFAUT;
      if (!store.get('personnes', userId)) userId = UTILISATEUR_DEFAUT;
      const ctx = app.ctx(userId, config.horloge ? config.horloge() : undefined);
      const body = ['POST', 'PUT', 'DELETE'].includes(req.method) ? await readBody(req) : {};
      const query = Object.fromEntries(url.searchParams.entries());
      const result = await m.handler({ params: m.params, query, body }, ctx);
      if (result && result.__file) sendFile(res, result.__file);
      else sendJson(res, 200, result === undefined ? { ok: true } : result);
    } catch (e) {
      if (e instanceof AppError) sendJson(res, e.status, { erreur: e.message, details: e.details || null });
      else {
        console.error(e);
        sendJson(res, 500, { erreur: `Erreur technique : ${e.message}` });
      }
    }
  }

  const server = http.createServer((req, res) => { handle(req, res); });
  return { app, store, server, persistence, sauvegarderMaintenant, reinitialiser, handle };
}

module.exports = { creerApplication, VERSION };
