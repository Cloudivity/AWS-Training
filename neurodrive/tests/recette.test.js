'use strict';
/**
 * Tests de recette NeuroDrive : critères d'acceptation de la spécification fonctionnelle V1.0
 * (§ « Critères d'acceptation »), plus sécurité locale, chiffrement, import PDF et commandes vocales.
 * Lancement : `npm test` (ou `node --test tests/`). Aucune dépendance, aucun accès réseau externe.
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const os = require('os');
const path = require('path');
const http = require('http');
const zlib = require('zlib');

const RACINE = path.join(__dirname, '..');
const { creerApplication } = require('../server/app');
const { portLibre } = require('../server/plateforme/vlc');
const planning = require('../server/domain/planning');
const rappels = require('../server/domain/rappels');
const catalogue = require('../server/domain/catalogue');
const revisions = require('../server/domain/revisions');
const progression = require('../server/domain/progression');
const automatisation = require('../server/domain/automatisation');
const coach = require('../server/domain/coach');
const { MODES_COACH } = require('../server/domain/referentiel');

const JETON = 'jeton-de-test';

/** Horloge pilotable (heure locale). */
function horloge(debut) {
  const h = { t: new Date(debut) };
  h.fn = () => h.t;
  h.aller = (iso) => { h.t = new Date(iso); };
  h.avancerMinutes = (m) => { h.t = new Date(h.t.getTime() + m * 60000); };
  return h;
}

/** Instance de NeuroDrive en mémoire, intégrations Windows simulées, serveur HTTP local démarré. */
async function lancer({ donnees = 'exemple', stockage = 'memoire', dataDir, clock } = {}) {
  const dossier = dataDir || fs.mkdtempSync(path.join(os.tmpdir(), 'neurodrive-test-'));
  const port = await portLibre();
  const inst = creerApplication({ racine: RACINE, dataDir: dossier, stockage, simulation: true, port, tickMs: 0, jeton: JETON, dpapi: false, horloge: clock ? clock.fn : undefined });
  if (donnees !== 'exemple') inst.reinitialiser(donnees);
  await new Promise((r) => inst.server.listen(port, '127.0.0.1', r));
  inst.demarrer();
  const appel = async (methode, chemin, corps, entetes = {}) => {
    const rep = await fetch(`http://127.0.0.1:${port}${chemin}`, {
      method: methode,
      headers: { 'content-type': 'application/json', 'x-neurodrive-jeton': JETON, ...entetes },
      body: corps === undefined ? undefined : JSON.stringify(corps),
    });
    const texte = await rep.text();
    let json; try { json = JSON.parse(texte); } catch { json = texte; }
    return { statut: rep.status, json };
  };
  const ok = async (methode, chemin, corps) => {
    const r = await appel(methode, chemin, corps);
    assert.ok(r.statut < 400, `${methode} ${chemin} → ${r.statut} ${JSON.stringify(r.json)}`);
    return r.json;
  };
  const fermer = () => new Promise((r) => { inst.arreter(); inst.server.close(r); });
  return { inst, app: inst.app, port, appel, ok, fermer, dossier };
}

/** Requête HTTP brute (pour maîtriser l'en-tête Host, que fetch impose). */
function brut(port, chemin, entetes = {}) {
  return new Promise((resolve, reject) => {
    http.get({ host: '127.0.0.1', port, path: chemin, headers: entetes }, (res) => { res.resume(); res.on('end', () => resolve(res.statusCode)); }).on('error', reject);
  });
}

const totalPoints = (app) => app.store.all('points').reduce((t, p) => t + p.points, 0);

/* =========================================================================================
 * Critère « Démarrage » : une session peut commencer en deux actions maximum depuis l'accueil.
 * ========================================================================================= */
test('Démarrage : session lancée en deux actions au plus depuis l’accueil', async () => {
  const t = await lancer();
  try {
    await t.ok('PUT', '/api/parametres/profil', { prenom: 'Test', premierLancement: false });
    const accueil = await t.ok('GET', '/api/accueil');
    assert.ok(accueil.prochaine && accueil.prochaine.titre, 'une prochaine activité est proposée');

    // Évaluation proposée : « Passer et commencer » = 2 appels, aucune saisie obligatoire.
    const passe = await t.ok('POST', '/api/checkin/passer');
    const r = await t.ok('POST', '/api/sessions', { origine: 'accueil', checkinId: passe.checkinId });
    assert.equal(r.session.etat, 'travail');
    assert.equal(r.session.activite.titre, accueil.prochaine.titre, 'la session porte sur la prochaine activité');
    assert.ok(r.session.objectif, 'l’objectif est affiché pendant la session');
    await t.ok('POST', '/api/sessions/active/terminer', {});

    // Évaluation désactivée : un seul appel suffit.
    await t.ok('PUT', '/api/parametres/accueil', { evaluationAuDemarrage: false });
    assert.equal((await t.ok('GET', '/api/accueil')).evaluationAuDemarrage, false);
    const r2 = await t.ok('POST', '/api/sessions', { origine: 'accueil' });
    assert.equal(r2.session.etat, 'travail');
    // Une seconde session n'est pas créée par erreur : conflit explicite.
    assert.equal((await t.appel('POST', '/api/sessions', {})).statut, 409);
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « Blocage » : une seule micro-action à la fois, arrêt possible sans pénalité.
 * ========================================================================================= */
test('Blocage : une micro-action à la fois et arrêt sans pénalité', async () => {
  const t = await lancer({ donnees: 'demo' });
  try {
    const pointsAvant = totalPoints(t.app);
    const a = await t.ok('POST', '/api/activation');
    assert.equal(a.issue, 'en_cours');
    assert.ok(a.etape && a.etape.titre, 'une étape est présentée');
    assert.ok(!Array.isArray(a.etape), 'une seule étape à la fois');
    assert.ok(a.total >= 3, 'la séquence est découpée en plusieurs micro-étapes');

    const b = await t.ok('POST', `/api/activation/${a.id}/etape`, {});
    assert.equal(b.index, 1);
    assert.notEqual(b.etape.titre, a.etape.titre, 'l’étape suivante remplace la précédente');

    const fin = await t.ok('POST', `/api/activation/${a.id}/arreter`);
    assert.equal(fin.issue, 'arret');
    assert.match(fin.message, /rien n’est perdu/i);
    assert.doesNotMatch(fin.message, /échec|dommage|aurait dû|retard/i);
    assert.ok(totalPoints(t.app) >= pointsAvant, 'aucun point n’est retiré');
    assert.equal(t.app.store.all('points').filter((p) => p.points < 0).length, 0, 'aucun point négatif');

    // Cause déclarée (SF12) : une réponse adaptée, avec une action concrète.
    const c = await t.ok('POST', '/api/activation');
    const rc = await t.ok('POST', `/api/activation/${c.id}/cause`, { cause: 'choixExcessif' });
    assert.ok(rc.reponseCause && rc.reponseCause.actions.length >= 1);
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « Session manquée » : aucune dette automatique.
 * ========================================================================================= */
test('Session manquée : aucune dette ni rattrapage automatique', async () => {
  const h = horloge('2026-03-02T10:00:00'); // lundi
  const t = await lancer({ clock: h });
  try {
    await t.ok('PUT', '/api/parametres/profil', { prenom: '', premierLancement: false });
    const modele = await t.ok('GET', '/api/planning');
    const prevuModele = modele.jours.map((j) => j.dureeMin);
    const pointsAvant = totalPoints(t.app);

    h.aller('2026-03-05T10:00:00'); // jeudi : lundi, mardi et mercredi ont été manqués
    const s = await t.ok('GET', '/api/planning');
    assert.deepEqual(s.jours.slice(0, 3).map((j) => j.statut), ['manque', 'manque', 'manque']);
    assert.deepEqual(s.jours.map((j) => j.dureeMin), prevuModele, 'les durées des jours suivants restent celles de la semaine type');
    assert.equal(s.totalPrevuMin, modele.totalPrevuMin, 'le volume de la semaine n’augmente pas');
    assert.match(s.message, /Rien n’est reporté/);
    for (const j of s.jours.filter((x) => x.statut === 'manque')) assert.match(j.note, /rien à rattraper/);
    assert.equal(totalPoints(t.app), pointsAvant, 'aucun point retiré');

    // Les jours suivants ne sont pas chargés des chapitres manqués : le jour J contient au plus sa durée.
    const jeudi = s.jours[3];
    const minutesContenu = jeudi.contenu.reduce((x, c) => x + c.dureeMin, 0);
    assert.ok(jeudi.contenu.length <= 1 || minutesContenu <= jeudi.dureeMin + 30, 'pas de surcharge du jour');
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « VLC » : les vidéos déjà en pause restent en pause, les autres sont mises en pause.
 * ========================================================================================= */
function fauxVlc(etat) {
  const v = { etat, commandes: [], auth: [] };
  v.serveur = http.createServer((req, res) => {
    const u = new URL(req.url, 'http://vlc');
    v.auth.push(req.headers.authorization || '');
    const cmd = u.searchParams.get('command');
    if (cmd) {
      v.commandes.push(cmd);
      if (cmd === 'pl_forcepause') v.etat = 'paused';
      if (cmd === 'pl_forceresume') v.etat = 'playing';
      if (cmd === 'pl_pause') v.etat = v.etat === 'playing' ? 'paused' : 'playing'; // bascule : à ne jamais utiliser
    }
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify({ state: v.etat, time: 120, length: 900 }));
  });
  return new Promise((r) => v.serveur.listen(0, '127.0.0.1', () => { v.port = v.serveur.address().port; r(v); }));
}

test('VLC : seules les vidéos en lecture sont mises en pause, celles en pause ne sont jamais relancées', async () => {
  const t = await lancer();
  const enLecture = await fauxVlc('playing');
  const enPause = await fauxVlc('paused');
  const arretee = await fauxVlc('stopped');
  const externe = await fauxVlc('playing'); // VLC ouvert à la main, interface web activée
  try {
    const pf = t.inst.plateforme;
    pf.vlc.ajouter({ cle: 'lecture', pid: 101, port: enLecture.port, motDePasse: 'a', libelle: 'Cours A' });
    pf.vlc.ajouter({ cle: 'pause', pid: 102, port: enPause.port, motDePasse: 'b', libelle: 'Cours B' });
    pf.vlc.ajouter({ cle: 'arret', pid: 103, port: arretee.port, motDePasse: 'c', libelle: 'Cours C' });
    await t.ok('PUT', '/api/parametres/automatisation', { vlcHttp: { actif: true, port: externe.port, motDePasse: 'secret' } });

    const r = await t.ok('POST', '/api/automatisation/pauser-videos');
    assert.equal(enLecture.etat, 'paused');
    assert.deepEqual(enLecture.commandes, ['pl_forcepause']);
    assert.equal(externe.etat, 'paused');
    assert.equal(enPause.etat, 'paused', 'la vidéo déjà en pause reste en pause');
    assert.deepEqual(enPause.commandes, [], 'aucune commande envoyée à une vidéo déjà en pause');
    assert.deepEqual(arretee.commandes, []);
    for (const v of [enLecture, enPause, arretee, externe]) assert.ok(!v.commandes.includes('pl_pause'), 'la commande bascule pl_pause n’est jamais utilisée');
    assert.match(r.etape.detail, /2 vidéo\(s\) mise\(s\) en pause/);
    assert.ok(externe.auth.every((a) => a === `Basic ${Buffer.from(':secret').toString('base64')}`), 'mot de passe de l’interface web transmis');

    // Deuxième passage : tout est en pause, rien n'est relancé.
    await t.ok('POST', '/api/automatisation/pauser-videos');
    for (const v of [enLecture, enPause, externe]) assert.equal(v.etat, 'paused');
    assert.equal(enLecture.commandes.length, 1);

    // Le mot de passe enregistré n'est jamais renvoyé à l'interface.
    const p = await t.ok('GET', '/api/parametres');
    assert.equal(p.automatisation.vlcHttp.motDePasse, '');
    assert.equal(p.automatisation.vlcHttp.motDePasseEnregistre, true);
  } finally {
    for (const v of [enLecture, enPause, arretee, externe]) v.serveur.close();
    await t.fermer();
  }
});

test('Automatisation : le mode manuel n’ouvre rien et liste les étapes', async () => {
  const t = await lancer();
  try {
    await t.ok('PUT', '/api/parametres/automatisation', { modeManuel: true });
    const avant = t.inst.plateforme.actions.length;
    const prep = await t.ok('POST', '/api/automatisation/preparer', {});
    assert.equal(prep.mode, 'manuel');
    assert.ok(prep.etapes.length >= 2);
    assert.ok(prep.etapes.every((e) => e.statut === 'manuel' || e.statut === 'ok' || e.statut === 'ignore'));
    const ouvertures = t.inst.plateforme.actions.slice(avant).filter((e) => e.type === 'ouvrir' || e.type === 'vlc' || e.type === 'bureau');
    assert.equal(ouvertures.length, 0, 'aucune ouverture en mode manuel');
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « Progression » : contenu consulté distinct de la compétence évaluée.
 * ========================================================================================= */
test('Progression : une vidéo vue augmente l’exposition, pas la maîtrise', async () => {
  const t = await lancer();
  try {
    const domaine = (p) => p.domaines.find((d) => d.id === 'storage');
    const avant = domaine(await t.ok('GET', '/api/progression'));
    const efs = t.app.store.all('formations').flatMap((f) => f.chapitres.map((c) => ({ f, c }))).find(({ c }) => (c.services || []).includes('efs') && c.type === 'video');
    assert.ok(efs, 'un chapitre vidéo sur EFS existe dans le catalogue');
    await t.ok('POST', `/api/formations/${efs.f.id}/chapitres/${efs.c.id}/statut`, { statut: 'termine' });
    const apresVideo = domaine(await t.ok('GET', '/api/progression'));
    assert.ok(apresVideo.exposition > avant.exposition, 'contenu consulté en hausse');
    assert.equal(apresVideo.maitrise, avant.maitrise, 'compétence évaluée inchangée par une vidéo');

    // Une carte réussie et ancrée (intervalle ≥ 14 j) fait progresser la compétence évaluée.
    const carte = t.app.store.all('cartes').find((c) => c.serviceId === 'efs' && c.type === 'carte');
    await t.ok('POST', `/api/revisions/cartes/${carte.id}/reponse`, { note: 'facile' });
    await t.ok('POST', `/api/revisions/cartes/${carte.id}/reponse`, { note: 'facile' });
    const apresCarte = domaine(await t.ok('GET', '/api/progression'));
    assert.ok(apresCarte.maitrise > apresVideo.maitrise, 'compétence évaluée en hausse après évaluation');
    assert.equal(apresCarte.exposition, apresVideo.exposition, 'l’exposition ne dépend pas des révisions');
  } finally { await t.fermer(); }
});

test('Points : jamais retirés, y compris après une interruption', async () => {
  const h = horloge('2026-03-02T19:00:00');
  const t = await lancer({ clock: h });
  try {
    await t.ok('POST', '/api/sessions', {});
    h.avancerMinutes(12);
    await t.ok('POST', '/api/sessions/active/terminer', {});
    const apres = (await t.ok('GET', '/api/points')).total;
    assert.ok(apres > 0, 'commencer rapporte des points');
    h.aller('2026-03-20T19:00:00'); // 18 jours sans session
    assert.ok((await t.ok('GET', '/api/points')).total >= apres);
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « Notifications » : horaires silencieux et désactivation respectés.
 * ========================================================================================= */
test('Notifications : rien pendant les horaires silencieux ni une fois désactivées', async () => {
  const h = horloge('2026-03-02T09:00:00');
  const t = await lancer({ clock: h });
  try {
    await t.ok('PUT', '/api/parametres/profil', { prenom: '', premierLancement: false });
    await t.ok('PUT', '/api/parametres/rappels', { silence: { debut: '22:00', fin: '08:00' } });
    const pf = t.inst.plateforme;
    // Rappel personnel prévu à 23 h.
    await t.ok('POST', '/api/journal/executer', { intention: 'rappel', parametres: { quand: new Date('2026-03-02T23:00:00').toISOString(), texte: 'Revoir les SCP' } });

    h.aller('2026-03-02T23:30:00');
    assert.equal(rappels.autorisation(t.app).actif, false);
    assert.match(rappels.autorisation(t.app).raison, /silencieux/);
    assert.equal(await t.inst.tick(), undefined);
    assert.equal(pf.messages.length, 0, 'aucun message en horaires silencieux');

    h.aller('2026-03-03T07:59:00');
    await t.inst.tick();
    assert.equal(pf.messages.length, 0, 'toujours silencieux juste avant la fin de la plage');

    h.aller('2026-03-03T08:05:00');
    await t.inst.tick();
    assert.equal(pf.messages.length, 1, 'le rappel s’affiche à la fin des horaires silencieux');
    assert.equal(pf.messages[0].titre, 'Rappel');
    assert.deepEqual(pf.messages[0].boutons.map((b) => b.id), ['commencer', 'reporter', 'ignorer']);

    // Désactivation : plus aucun message, même avec un rappel échu.
    await t.ok('PUT', '/api/parametres/rappels', { actifs: false });
    await t.ok('POST', '/api/journal/executer', { intention: 'rappel', parametres: { quand: new Date('2026-03-03T08:00:00').toISOString(), texte: 'Autre' } });
    h.aller('2026-03-03T12:00:00');
    await t.inst.tick();
    assert.equal(pf.messages.length, 1, 'aucun nouveau message une fois désactivés');
    assert.equal((await t.ok('GET', '/api/etat')).autorisation.actif, false);

    // Pause choisie : messages et anti-abandon suspendus.
    await t.ok('PUT', '/api/parametres/rappels', { actifs: true });
    await t.ok('POST', '/api/planning/pauses', { debut: '2026-03-03', fin: '2026-03-10', motif: 'Congés' });
    await t.inst.tick();
    assert.equal(pf.messages.length, 1, 'aucun message pendant une pause choisie');
    assert.equal(rappels.etatReprise(t.app), null, 'anti-abandon suspendu pendant la pause');
  } finally { await t.fermer(); }
});

test('Messages flottants : « Commencer 5 min » démarre une session, « Reporter » repropose plus tard', async () => {
  const h = horloge('2026-03-02T19:05:00');
  const t = await lancer({ clock: h });
  try {
    await t.ok('PUT', '/api/parametres/profil', { prenom: '', premierLancement: false });
    await t.inst.tick();
    const pf = t.inst.plateforme;
    assert.equal(pf.messages.length, 1, 'session prévue à 19 h : un message');
    const m = pf.messages[0];
    const r = await t.ok('POST', `/api/messages/${m.id}/reponse`, { bouton: 'reporter' });
    assert.equal(r.message.reponse, 'reporter');
    h.avancerMinutes(5);
    await t.inst.tick();
    assert.equal(pf.messages.length, 1, 'pas de nouveau message avant la fin du report');
    h.avancerMinutes(50);
    await t.inst.tick();
    assert.equal(pf.messages.length, 2, 'message reproposé après le report et l’intervalle minimal');
    const c = await t.ok('POST', `/api/messages/${pf.messages[1].id}/reponse`, { bouton: 'commencer' });
    assert.equal(c.session.mode, 'activation');
    assert.equal(c.session.config.travail, 5);
    assert.equal(c.session.origine, 'flottant');
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * SF17 : seuils anti-abandon 1/2/3/5/7/14 jours.
 * ========================================================================================= */
test('Anti-abandon : seuils progressifs, sans culpabilisation', async () => {
  const h = horloge('2026-03-02T10:00:00');
  const t = await lancer({ clock: h });
  try {
    await t.ok('POST', '/api/sessions', {});
    h.avancerMinutes(10);
    await t.ok('POST', '/api/sessions/active/terminer', {});
    const attendus = { 1: 1, 2: 2, 3: 3, 4: 3, 5: 5, 6: 5, 7: 7, 10: 7, 14: 14, 30: 14 };
    for (const [jours, seuil] of Object.entries(attendus)) {
      h.aller(new Date(new Date('2026-03-02T10:00:00').getTime() + Number(jours) * 86400000));
      const r = rappels.etatReprise(t.app);
      assert.equal(r.seuil, seuil, `${jours} jour(s) → seuil ${seuil}`);
      assert.doesNotMatch(r.texte, /retard|échec|dommage|honte|aurais dû/i);
      assert.ok(r.actions.some((a) => a.type === 'pause'), 'la pause choisie est toujours proposée');
    }
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Critère « Données » : export, import, suppression ; l'essentiel fonctionne hors ligne.
 * ========================================================================================= */
test('Données : export complet sans secret, import, suppression confirmée', async () => {
  const t = await lancer({ donnees: 'demo', stockage: 'chiffre' });
  try {
    await t.ok('PUT', '/api/parametres/coach', { ia: { consentement: true, cle: 'sk-ant-secret-de-test' } });
    t.inst.sauvegarder();
    const exp = await t.ok('GET', '/api/donnees/export');
    assert.equal(exp.application, 'NeuroDrive');
    assert.ok(exp.resume.sessions > 0 && exp.resume.formations > 0);
    assert.ok(!JSON.stringify(exp).includes('sk-ant-secret-de-test'), 'la clé API n’est jamais exportée');
    assert.equal((await t.ok('GET', '/api/parametres')).coach.ia.cle, '', 'ni renvoyée à l’interface');

    await t.ok('POST', '/api/donnees/reinitialiser', { mode: 'vierge' });
    assert.equal((await t.ok('GET', '/api/formations')).length, 0);
    const imp = await t.ok('POST', '/api/donnees/import', exp);
    assert.equal(imp.importe.sessions, exp.resume.sessions);
    assert.equal((await t.ok('GET', '/api/formations')).length, exp.resume.formations);
    assert.equal((await t.ok('GET', '/api/parametres')).coach.ia.cleEnregistree, true, 'la clé locale est conservée à l’import');

    assert.equal((await t.appel('POST', '/api/donnees/supprimer', { confirmation: 'oui' })).statut, 400, 'confirmation explicite exigée');
    assert.ok(fs.existsSync(path.join(t.dossier, 'neurodrive.dat')));
    await t.ok('POST', '/api/donnees/supprimer', { confirmation: 'SUPPRIMER' });
    const restants = fs.readdirSync(t.dossier).filter((f) => /neurodrive\.dat\.bak|\.illisible|cle\./.test(f) && !/^cle\.locale$/.test(f));
    assert.deepEqual(restants, [], 'sauvegardes et ancienne clé effacées');
    const acc = await t.ok('GET', '/api/accueil');
    assert.equal(acc.premierLancement, true);
    assert.equal(t.app.store.all('sessions').length, 0);
  } finally { await t.fermer(); }
});

test('Hors ligne : l’interface et le moteur n’utilisent aucune ressource externe', () => {
  const html = fs.readFileSync(path.join(RACINE, 'public', 'index.html'), 'utf8');
  assert.doesNotMatch(html, /(src|href)="https?:\/\//, 'aucun script ni style distant');
  const fichiers = [];
  const parcourir = (d) => { for (const f of fs.readdirSync(d, { withFileTypes: true })) { const p = path.join(d, f.name); if (f.isDirectory()) parcourir(p); else if (/\.(js|css)$/.test(f.name)) fichiers.push(p); } };
  parcourir(path.join(RACINE, 'public'));
  for (const f of fichiers) {
    const src = fs.readFileSync(f, 'utf8');
    assert.doesNotMatch(src, /import\s[^;]*from\s+['"]https?:/, `${path.basename(f)} : import distant`);
    assert.doesNotMatch(src, /@import\s+url\(['"]?https?:/, `${path.basename(f)} : style distant`);
    assert.doesNotMatch(src, /fetch\(\s*['"`]https?:/, `${path.basename(f)} : appel réseau externe`);
  }
  assert.ok(fs.existsSync(path.join(RACINE, 'public', 'js', 'vendor', 'vue.esm-browser.prod.js')), 'Vue est fourni localement');
});

test('Hors ligne : l’assistant IA est désactivé par défaut et exige un consentement', async () => {
  const t = await lancer();
  try {
    const p = await t.ok('GET', '/api/parametres');
    assert.equal(p.coach.ia.active, false);
    assert.equal(p.coach.ia.consentement, false);
    const r = await t.appel('PUT', '/api/parametres/coach', { ia: { active: true } });
    assert.equal(r.statut, 422, 'activation refusée sans consentement');
    const m = await t.ok('GET', '/api/coach/accueil');
    assert.notEqual(m.source, 'ia');
    assert.ok(m.texte.length > 10, 'message local disponible hors ligne');
    // Dictée du navigateur (en ligne) : jamais par défaut.
    assert.equal(p.dictee.moteur, 'windows');
    assert.equal(p.dictee.consentementEnLigne, false);
    // Observation des applications : consentement explicite requis.
    assert.equal((await t.appel('PUT', '/api/parametres/rappels', { distraction: { active: true } })).statut, 422);
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Sécurité locale et chiffrement.
 * ========================================================================================= */
test('Sécurité locale : jeton par lancement et hôte vérifié', async () => {
  const t = await lancer();
  try {
    assert.equal((await fetch(`http://127.0.0.1:${t.port}/api/etat`)).status, 403, 'jeton exigé');
    assert.equal((await fetch(`http://127.0.0.1:${t.port}/api/etat`, { headers: { 'x-neurodrive-jeton': 'mauvais' } })).status, 403);
    assert.equal((await fetch(`http://127.0.0.1:${t.port}/api/ping`)).status, 200, 'ping libre (instance unique)');
    assert.equal(await brut(t.port, '/api/ping', { host: 'attaquant.example' }), 421, 'DNS rebinding refusé');
    assert.equal(await brut(t.port, '/api/ping', { host: `localhost:${t.port}` }), 200);
    const page = await (await fetch(`http://127.0.0.1:${t.port}/`)).text();
    assert.ok(page.includes(`content="${JETON}"`), 'jeton injecté dans la page locale');
    const rep = await fetch(`http://127.0.0.1:${t.port}/`);
    assert.match(rep.headers.get('content-security-policy') || '', /default-src 'self'/);
    assert.equal(await brut(t.port, '/../server/app.js'), 404, 'pas d’accès hors du dossier public');
  } finally { await t.fermer(); }
});

test('Chiffrement : données illisibles sur disque, relues au lancement suivant', async () => {
  const dossier = fs.mkdtempSync(path.join(os.tmpdir(), 'neurodrive-chiffre-'));
  const t = await lancer({ stockage: 'chiffre', dataDir: dossier });
  try {
    await t.ok('POST', '/api/journal/executer', { intention: 'note', parametres: { texte: 'Note très personnelle 4815162342' } });
    t.inst.sauvegarder();
  } finally { await t.fermer(); }
  const brutDisque = fs.readFileSync(path.join(dossier, 'neurodrive.dat'));
  assert.ok(!brutDisque.toString('latin1').includes('4815162342'), 'le texte n’apparaît pas en clair');
  assert.ok(!brutDisque.toString('latin1').includes('Maarek'));

  const t2 = await lancer({ stockage: 'chiffre', dataDir: dossier });
  try {
    const j = await t2.ok('GET', '/api/journal');
    assert.ok(j.entrees.some((e) => e.texte.includes('4815162342')), 'données relues');
  } finally { await t2.fermer(); }

  // Fichier altéré : mis de côté (jamais supprimé) et signalé.
  const f = path.join(dossier, 'neurodrive.dat');
  const b = fs.readFileSync(f); b[b.length - 5] ^= 0xff; fs.writeFileSync(f, b);
  fs.rmSync(`${f}.bak`, { force: true });
  const t3 = await lancer({ stockage: 'chiffre', dataDir: dossier });
  try {
    const e = await t3.ok('GET', '/api/etat');
    assert.ok(e.alertes.some((a) => a.niveau === 'erreur'), 'alerte affichée');
    assert.ok(fs.readdirSync(dossier).some((x) => x.startsWith('neurodrive.dat.illisible-')), 'fichier conservé de côté');
  } finally { await t3.fermer(); }
});

/* =========================================================================================
 * SF13 : import de fiches Markdown et PDF ; cartes générées « à vérifier ».
 * ========================================================================================= */
function pdfSimple(lignes) {
  const echapper = (s) => Buffer.from(s.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)'), 'latin1').toString('latin1');
  let y = 780;
  const contenu = lignes.map((l) => { y -= 18; return `BT /F1 11 Tf 56 ${y} Td (${echapper(l)}) Tj ET`; }).join('\n');
  const flux = zlib.deflateSync(Buffer.from(contenu, 'latin1'));
  const objets = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>',
    null,
  ];
  const parties = [Buffer.from('%PDF-1.4\n', 'latin1')];
  const offsets = [];
  let pos = parties[0].length;
  objets.forEach((o, i) => {
    const b = o === null
      ? Buffer.concat([Buffer.from(`${i + 1} 0 obj\n<< /Length ${flux.length} /Filter /FlateDecode >>\nstream\n`, 'latin1'), flux, Buffer.from('\nendstream\nendobj\n', 'latin1')])
      : Buffer.from(`${i + 1} 0 obj\n${o}\nendobj\n`, 'latin1');
    offsets.push(pos); pos += b.length; parties.push(b);
  });
  const xref = `xref\n0 ${objets.length + 1}\n0000000000 65535 f \n${offsets.map((o) => `${String(o).padStart(10, '0')} 00000 n \n`).join('')}trailer\n<< /Size ${objets.length + 1} /Root 1 0 R >>\nstartxref\n${pos}\n%%EOF\n`;
  parties.push(Buffer.from(xref, 'latin1'));
  return Buffer.concat(parties);
}

test('Fiches : import Markdown et PDF, cartes générées marquées « à vérifier »', async () => {
  const t = await lancer();
  try {
    const md = [
      '# Amazon Route 53',
      '## Politiques de routage',
      '- **Pondérée** : répartit le trafic selon des poids.',
      '- **Latence** : dirige vers la région la plus rapide.',
      '- **Basculement** : actif/passif avec contrôles de santé.',
      '- **Géolocalisation** : selon la position de l’utilisateur.',
      '## Questions',
      'Q : Quelle politique pour un site de secours actif/passif ?',
      'R : Le routage par basculement (failover).',
    ].join('\n');
    const r = await t.ok('POST', '/api/cartographie/fiches', { nom: 'route53.md', format: 'md', contenu: md });
    assert.equal(r.fiche.serviceId, 'route53', 'service reconnu');
    assert.ok(r.creees >= 6);
    assert.ok(r.parType.qcm >= 1, 'des QCM sont générés à partir des définitions');
    const cartes = (await t.ok('GET', '/api/revisions?serviceId=route53'));
    const generees = cartes.cartes.filter((c) => c.source && c.source.ficheId === r.fiche.id);
    assert.ok(generees.length === r.creees);
    assert.ok(generees.every((c) => c.aVerifier && c.verification.statut === 'a_verifier'), 'toutes les cartes générées sont « à vérifier »');
    // Ré-import : pas de doublons.
    assert.equal((await t.ok('POST', '/api/cartographie/fiches', { nom: 'route53.md', format: 'md', contenu: md })).creees, 0);

    // Vérification : une URL de documentation officielle est exigée.
    const c = generees[0];
    assert.equal((await t.appel('POST', `/api/revisions/cartes/${c.id}/verification`, { statut: 'verifiee', url: 'https://blog.example.com/route53' })).statut, 400);
    const v = await t.ok('POST', `/api/revisions/cartes/${c.id}/verification`, { statut: 'verifiee', url: 'https://docs.aws.amazon.com/Route53/latest/DeveloperGuide/routing-policy.html' });
    assert.equal(v.verification.statut, 'verifiee');

    const pdf = pdfSimple([
      'Amazon EFS',
      'Système de fichiers NFS managé, accessible depuis plusieurs zones de disponibilité.',
      'Performances',
      '- Elastic : débit qui suit la charge, facturé à l’usage.',
      '- Provisioned : débit garanti indépendamment du volume stocké.',
      '- Bursting : débit proportionnel à la taille du système de fichiers.',
    ]);
    const rp = await t.ok('POST', '/api/cartographie/fiches', { nom: 'efs.pdf', format: 'pdf', base64: pdf.toString('base64') });
    assert.equal(rp.fiche.format, 'pdf');
    assert.equal(rp.fiche.serviceId, 'efs');
    assert.ok(rp.creees >= 3, `cartes créées depuis le PDF : ${rp.creees}`);
    const efs = (await t.ok('GET', '/api/cartographie')).domaines.find((d) => d.id === 'storage').services.find((s) => s.id === 'efs');
    assert.ok(efs.dimensions.performances.niveau >= 1, 'la dimension abordée passe à « Vu »');

    // PDF sans texte (numérisé) : message clair.
    const vide = pdfSimple([]);
    const rv = await t.appel('POST', '/api/cartographie/fiches', { nom: 'scan.pdf', format: 'pdf', base64: vide.toString('base64') });
    assert.equal(rv.statut, 422);
    assert.match(rv.json.erreur, /Markdown/);
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * SF15 : journal vocal — interprétation, confirmation des commandes ambiguës.
 * ========================================================================================= */
test('Journal vocal : commandes reconnues et ambiguïtés soumises à confirmation', async () => {
  const h = horloge('2026-03-02T10:00:00');
  const t = await lancer({ clock: h });
  try {
    const it = async (texte) => t.ok('POST', '/api/journal/interpreter', { texte });
    const rappel = await it('Rappelle-moi demain à 19 h de reprendre Cantrill');
    assert.equal(rappel.intention, 'rappel');
    assert.equal(rappel.aConfirmer, false);
    assert.equal(rappel.parametres.texte, 'Reprendre Cantrill');
    const quand = new Date(rappel.parametres.quand);
    assert.equal(quand.getDate(), 3);
    assert.equal(quand.getHours(), 19);

    const flou = await it('Rappelle-moi un de ces jours de revoir les SCP');
    assert.equal(flou.intention, 'rappel');
    assert.equal(flou.aConfirmer, true, 'heure incertaine : confirmation demandée');

    assert.equal((await it('Note : revoir la différence entre SCP et permission boundaries')).intention, 'note');
    const quiz = await it('Interroge-moi sur S3');
    assert.equal(quiz.intention, 'quiz');
    assert.equal(quiz.parametres.serviceId, 's3');
    const obstacle = await it('Je suis trop fatigué ce soir');
    assert.equal(obstacle.intention, 'obstacle');
    assert.equal(obstacle.parametres.cause, 'fatigue');
    const lancer2 = await it('Lance la formation de Maarek');
    assert.equal(lancer2.intention, 'lancer');
    assert.ok(lancer2.parametres.chapitreId);

    const inconnu = await it('bonjour');
    assert.equal(inconnu.intention, 'note');
    assert.equal(inconnu.aConfirmer, true, 'commande non reconnue : jamais exécutée sans confirmation');

    const chapitre = await it('J’ai terminé le chapitre EFS');
    assert.equal(chapitre.intention, 'chapitreTermine');
    if (chapitre.aConfirmer) assert.ok(chapitre.choix && chapitre.choix.length >= 1, 'choix proposés');

    // Exécution d'une commande confirmée, avec la formation choisie par l'utilisateur.
    const maarek = t.app.store.all('formations').find((f) => /Maarek/.test(f.formateur));
    const lance = await t.ok('POST', '/api/journal/executer', { intention: 'lancer', parametres: { formationId: maarek.id } });
    assert.equal(lance.session.origine, 'vocal');
    assert.equal(lance.session.activite.formationId, maarek.id);
  } finally { await t.fermer(); }
});

test('Dictée : aucun enregistrement audio conservé par l’application', () => {
  const ps = fs.readFileSync(path.join(RACINE, 'windows', 'dictee.ps1'), 'utf8');
  assert.doesNotMatch(ps, /SetOutputToWaveFile|\.wav|WaveFileWriter/i, 'aucune écriture de fichier audio');
  const serveur = fs.readFileSync(path.join(RACINE, 'server', 'plateforme', 'index.js'), 'utf8');
  assert.doesNotMatch(serveur, /\.wav/i);
});

/* =========================================================================================
 * SF09 : le coach ne pose aucun diagnostic médical.
 * ========================================================================================= */
test('Coach : aucun vocabulaire médical ou diagnostique, quel que soit le mode', async () => {
  const t = await lancer({ donnees: 'demo' });
  try {
    for (const mode of Object.keys(MODES_COACH)) {
      t.app.params().coach.mode = mode;
      for (const ctx of ['accueil', 'demarrage', 'blocage', 'finSession', 'reprise', 'flottantSession', 'flottantInactivite', 'flottantDistraction', 'pause']) {
        for (let jours = 0; jours < 3; jours++) {
          const m = coach.message(t.app, ctx, { jours: jours + 1, minutes: 12, chapitreTermine: jours >= 1, labTermine: jours === 2 });
          assert.doesNotMatch(m.texte, coach.INTERDITS, `${mode}/${ctx}`);
          assert.doesNotMatch(m.texte, /\{[a-z_]+\}/, `${mode}/${ctx} : variable non remplacée`);
        }
      }
    }
    for (const etape of ['micro', 'microObstacle', 'obstacles', 'planning', 'plan']) assert.doesNotMatch(coach.antiAbandon(etape) || '', coach.INTERDITS);
    // Une réponse IA contenant un diagnostic est écartée au profit du message local.
    t.app.params().coach.ia = { active: true, consentement: true, cle: 'x', modele: 'claude-opus-5-5' };
    const r = await coach.messageIA(t.app, 'accueil', {}, { appelerIA: async () => 'Vous avez sans doute un TDAH, voyez un médecin.' });
    assert.notEqual(r.source, 'ia');
    const ok = await coach.messageIA(t.app, 'accueil', {}, { appelerIA: async () => 'Cinq minutes suffisent pour reprendre le fil.' });
    assert.equal(ok.source, 'ia');
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * SF11 et SF05 : bénéfices futurs, planning type de la spécification.
 * ========================================================================================= */
test('Bénéfices futurs : 30 min × 5 jours × 52 semaines = 130 heures', async () => {
  const t = await lancer();
  try {
    const b = await t.ok('GET', '/api/benefices?minutesParJour=30&joursParSemaine=5&semaines=52');
    assert.equal(b.heures, 130);
    assert.match(b.formule, /130 heures/);
    assert.match(b.avertissement, /ne garantit/);
    const s = await t.ok('GET', '/api/planning');
    assert.equal(s.totalPrevu, '4 h 30', 'semaine type de la spécification');
    assert.deepEqual(s.jours.map((j) => j.typeLibelle), ['Formation', 'Révision', 'Formation approfondie', 'Quiz', 'Laboratoire', 'Formation et laboratoire', 'Bilan']);
  } finally { await t.fermer(); }
});

test('Modes Pomodoro de la spécification', async () => {
  const t = await lancer();
  try {
    const m = await t.ok('GET', '/api/sessions/modes');
    const liste = Array.isArray(m) ? m : Object.entries(m).map(([id, x]) => ({ id, ...x }));
    const parId = Object.fromEntries(liste.map((x) => [x.id, x]));
    assert.deepEqual([parId.activation.travail], [5]);
    assert.deepEqual([parId.energieFaible.travail, parId.energieFaible.pause], [10, 5]);
    assert.deepEqual([parId.leger.travail, parId.leger.pause], [15, 5]);
    assert.deepEqual([parId.classique.travail, parId.classique.pause], [25, 5]);
    assert.deepEqual([parId.approfondi.travail, parId.approfondi.pause], [50, 10]);
    assert.deepEqual([parId.laboratoire.travail, parId.laboratoire.pause], [90, 15]);
  } finally { await t.fermer(); }
});

test('Analyse comportementale : nombre d’observations et avertissement corrélation ≠ causalité', async () => {
  const t = await lancer({ donnees: 'demo' });
  try {
    const a = await t.ok('GET', '/api/analyse');
    assert.match(a.avertissement, /pas des causes/);
    for (const groupe of ['creneaux', 'durees', 'formats', 'strategies', 'jours']) {
      for (const l of a[groupe]) {
        assert.equal(typeof l.observations, 'number', `${groupe} : nombre d’observations affiché`);
        assert.equal(l.insuffisant, l.observations < a.seuil);
      }
    }
  } finally { await t.fermer(); }
});

// Garde-fou : les modules métier importés ci-dessus restent utilisables seuls.
test('Modules métier chargés', () => {
  for (const m of [planning, catalogue, revisions, progression, automatisation]) assert.equal(typeof m, 'object');
});

// Paquet Windows : scripts en CRLF (cmd.exe gère mal les sauts LF seuls) et PowerShell en UTF-8 avec BOM
// (Windows PowerShell 5.1 lit sinon les accents en ANSI).
test('Scripts Windows : fins de ligne CRLF, PowerShell en UTF-8 avec BOM', () => {
  const scripts = [
    ...fs.readdirSync(RACINE).filter((f) => /\.(bat|vbs)$/i.test(f) || f === 'LISEZMOI-INSTALLATION.txt'),
    ...fs.readdirSync(path.join(RACINE, 'windows')).filter((f) => f.endsWith('.ps1')).map((f) => `windows/${f}`),
  ];
  assert.ok(scripts.length >= 6);
  for (const rel of scripts) {
    const b = fs.readFileSync(path.join(RACINE, rel));
    const lf = b.toString('latin1').split('\n').length - 1;
    const crlf = b.toString('latin1').split('\r\n').length - 1;
    assert.equal(crlf, lf, `${rel} : toutes les lignes en CRLF`);
    if (rel.endsWith('.ps1')) assert.deepEqual([...b.subarray(0, 3)], [0xef, 0xbb, 0xbf], `${rel} : BOM UTF-8`);
    if (/\.(bat|vbs|txt)$/.test(rel)) assert.ok(b.every((o) => o < 0x80), `${rel} : ASCII uniquement (page de codes de la console)`);
  }
});

/* =========================================================================================
 * Antivirus : pas de schéma de lancement que les antivirus associent aux logiciels malveillants
 * (script VBScript qui démarre un programme, rundll32, PowerShell encodé ou à fenêtre masquée).
 * ========================================================================================= */
test('Antivirus : aucun lanceur script, aucun schéma de lancement suspect', () => {
  const lanceursScripts = (dossier) => fs.readdirSync(dossier).filter((f) => /\.(vbs|vbe|js|jse|wsf|wsh|hta)$/i.test(f));
  assert.deepEqual(lanceursScripts(RACINE), [], 'pas de script Windows Script Host à la racine');
  assert.deepEqual(lanceursScripts(path.join(RACINE, 'windows')), []);

  const sources = [
    ...fs.readdirSync(RACINE).filter((f) => f.endsWith('.bat')),
    'server/index.js', 'server/plateforme/index.js', 'server/core/chiffrement.js',
  ].map((rel) => [rel, fs.readFileSync(path.join(RACINE, rel), 'utf8')]);
  for (const [rel, texte] of sources) {
    // (en .bat, les commentaires et la suppression de l'ancien lanceur .vbs sont ignorés)
    const code = rel.endsWith('.bat') ? texte.split(/\r?\n/).filter((l) => !/^\s*rem\b/i.test(l) && !/\bdel\b[^\n]*\.vbs/i.test(l)).join('\n') : texte.replace(/\/\/.*$|\/\*[\s\S]*?\*\//gm, '');
    assert.doesNotMatch(code, /wscript\.exe|cscript\.exe|\.vbs\b/i, `${rel} : aucun lancement par Windows Script Host`);
    assert.doesNotMatch(code, /rundll32/i, `${rel} : pas de rundll32`);
    assert.doesNotMatch(code, /EncodedCommand|-enc\b/i, `${rel} : pas de commande PowerShell encodée`);
    assert.doesNotMatch(code, /WindowStyle['",\s]+Hidden/i, `${rel} : pas de PowerShell à fenêtre masquée explicite`);
  }
  // Les raccourcis démarrent node.exe (binaire officiel signé) en mode lanceur.
  const installeur = fs.readFileSync(path.join(RACINE, 'Installer NeuroDrive.bat'), 'utf8');
  assert.match(installeur, /runtime\\node\.exe/);
  assert.equal((installeur.match(/--lanceur --ouvrir/g) || []).length, 2, 'raccourcis et lancement final');
  assert.match(installeur, /--lanceur --arriere-plan/);
  assert.match(fs.readFileSync(path.join(RACINE, 'server', 'plateforme', 'index.js'), 'utf8'), /process\.execPath[\s\S]{0,200}--lanceur --arriere-plan/);
});

test('Lanceur : NeuroDrive démarre en arrière-plan et le lanceur rend la main aussitôt', async () => {
  const { spawn } = require('child_process');
  const port = await portLibre();
  const debut = Date.now();
  const lanceur = spawn(process.execPath, [path.join(RACINE, 'server', 'index.js'), '--lanceur', `--port=${port}`, '--stockage=memoire', '--simulation'], { stdio: ['ignore', 'pipe', 'pipe'] });
  let sortie = '';
  lanceur.stdout.on('data', (c) => { sortie += c; });
  const code = await new Promise((r) => lanceur.on('exit', r));
  assert.equal(code, 0);
  assert.ok(Date.now() - debut < 5000, 'le lanceur se termine sans attendre le serveur');
  const pid = Number((/processus (\d+)/.exec(sortie) || [])[1]);
  assert.ok(pid > 0, `PID du serveur annoncé : ${sortie}`);
  try {
    let reponse = null;
    for (let i = 0; i < 50 && !reponse; i++) {
      await new Promise((r) => setTimeout(r, 100));
      reponse = await fetch(`http://127.0.0.1:${port}/api/ping`).then((r) => r.json()).catch(() => null);
    }
    assert.equal(reponse && reponse.application, 'NeuroDrive', 'le serveur répond après la fin du lanceur');
  } finally {
    try { process.kill(pid); } catch { /* déjà arrêté */ }
  }
});

test('Formations : lien (URL) de la formation, complété en https:// et vérifié', async () => {
  const t = await lancer();
  try {
    const f = await t.ok('POST', '/api/formations', { titre: 'AWS SAP — cours test', url: 'udemy.com/course/aws-sap-test/' });
    assert.equal(f.url, 'https://udemy.com/course/aws-sap-test/', 'adresse sans https:// complétée');
    assert.equal((await t.ok('PUT', `/api/formations/${f.id}`, { url: ' https://skillbuilder.aws/learn/ABC ' })).url, 'https://skillbuilder.aws/learn/ABC');
    for (const mauvaise of ['pas une adresse', 'javascript:alert(1)', 'ftp://exemple.com/x', 'https://']) {
      const r = await t.appel('PUT', `/api/formations/${f.id}`, { url: mauvaise });
      assert.equal(r.statut, 400, `refusé : ${mauvaise}`);
      assert.match(r.json.erreur, /Lien de la formation invalide/);
    }
    assert.equal((await t.ok('GET', `/api/formations/${f.id}`)).url, 'https://skillbuilder.aws/learn/ABC', 'une saisie refusée ne modifie rien');
    assert.ok((await t.ok('GET', '/api/formations')).some((x) => x.id === f.id && x.url === 'https://skillbuilder.aws/learn/ABC'), 'lien présent dans la liste');
    assert.equal((await t.ok('PUT', `/api/formations/${f.id}`, { url: '' })).url, '', 'le lien peut être retiré');
    // Les autres champs restent modifiables sans toucher au lien.
    await t.ok('PUT', `/api/formations/${f.id}`, { url: 'https://www.udemy.com/course/x/' });
    assert.equal((await t.ok('PUT', `/api/formations/${f.id}`, { formateur: 'Stéphane Maarek' })).url, 'https://www.udemy.com/course/x/');
  } finally { await t.fermer(); }
});

/* =========================================================================================
 * Labs : section dédiée, au même niveau que les formations.
 * ========================================================================================= */
test('Labs : ajout avec lien et informations, modification, refus des saisies invalides', async () => {
  const t = await lancer({ donnees: 'vierge' });
  try {
    const l = await t.ok('POST', '/api/labs', {
      titre: 'Lab VPC peering', url: 'catalog.workshops.aws/vpc-peering', plateforme: 'AWS Workshop Studio', formateur: 'AWS',
      certification: 'SAP-C02', dureeMin: 75, niveau: 'avance', environnement: 'compte', cout: 'Quelques centimes',
      services: 'Amazon VPC, transit gateway, route 53, service-inconnu', nettoyage: 'Supprimer les VPC et le Transit Gateway.',
      bureauVirtuel: { numero: 3, nom: 'AWS – Labs' }, onenote: 'onenote:https://exemple/labs', notes: 'Prévoir 2 h.',
      ressources: [{ libelle: 'Console AWS', cible: 'https://console.aws.amazon.com/', type: 'lien' }],
    });
    assert.equal(l.url, 'https://catalog.workshops.aws/vpc-peering', 'adresse sans https:// complétée');
    assert.deepEqual(l.services, ['vpc', 'transit-gateway', 'route53', 'service-inconnu'], 'services rattachés à la cartographie par nom ou alias');
    assert.equal(l.statut, 'a_faire');
    assert.equal(l.bureauVirtuel.numero, 3);
    assert.equal(l.ressources.length, 1);

    const liste = await t.ok('GET', '/api/labs');
    assert.equal(liste.labs.length, 1);
    assert.equal(liste.labs[0].niveauLibelle, 'Avancé');
    assert.match(liste.labs[0].environnementLibelle, /Mon compte AWS/);
    assert.equal(liste.statistiques.total, 1);

    const m = await t.ok('PUT', `/api/labs/${l.id}`, { dureeMin: 90, url: 'https://catalog.workshops.aws/autre' });
    assert.equal(m.dureeMin, 90);
    assert.equal(m.url, 'https://catalog.workshops.aws/autre');
    assert.equal(m.titre, 'Lab VPC peering', 'les autres champs restent inchangés');

    for (const [corps, motif] of [[{ url: 'pas une adresse' }, /Lien du lab invalide/], [{ titre: '' }, /titre du lab/], [{ niveau: 'expert' }, /Niveau/], [{ environnement: 'mars' }, /Environnement/]]) {
      const r = await t.appel('PUT', `/api/labs/${l.id}`, corps);
      assert.equal(r.statut, 400, JSON.stringify(corps));
      assert.match(r.json.erreur, motif);
    }
    assert.equal((await t.appel('POST', '/api/labs', { url: 'https://x.com' })).statut, 400, 'titre obligatoire');
    assert.equal((await t.ok('GET', `/api/labs/${l.id}`)).url, 'https://catalog.workshops.aws/autre', 'une saisie refusée ne modifie rien');

    const ouvrir = await t.ok('POST', `/api/labs/${l.id}/ouvrir`);
    assert.ok(ouvrir.ok);
    assert.ok(t.inst.plateforme.actions.some((a) => a.type === 'ouvrir' && a.cible === 'https://catalog.workshops.aws/autre'), 'le lien du lab est ouvert');

    await t.ok('DELETE', `/api/labs/${l.id}`);
    assert.equal((await t.appel('GET', `/api/labs/${l.id}`)).statut, 404);
  } finally { await t.fermer(); }
});

test('Labs : session Focus sur un lab, ouverture automatique, lab terminé → points, cartographie, progrès, rappel de nettoyage', async () => {
  const t = await lancer({ donnees: 'vierge' });
  try {
    await t.ok('PUT', '/api/parametres/points', { actifs: true });
    const l = await t.ok('POST', '/api/labs', {
      titre: 'Lab EFS multi-AZ', url: 'https://console.aws.amazon.com/efs/', plateforme: 'Console AWS', dureeMin: 40,
      environnement: 'compte', services: ['efs', 'ec2'], nettoyage: 'Supprimer le système de fichiers EFS et les instances.',
      ressources: [{ libelle: 'Documentation EFS', cible: 'https://docs.aws.amazon.com/efs/', type: 'lien' }],
    });
    const avant = t.inst.plateforme.actions.length;
    const { session } = await t.ok('POST', '/api/sessions', { mode: 'laboratoire', labId: l.id, origine: 'accueil' });
    assert.equal(session.labId, l.id);
    assert.equal(session.activite.type, 'lab');
    assert.match(session.objectif, /Lab EFS multi-AZ/);
    const ouverts = t.inst.plateforme.actions.slice(avant).filter((a) => a.type === 'ouvrir').map((a) => a.cible);
    assert.ok(ouverts.includes('https://console.aws.amazon.com/efs/'), 'lien du lab ouvert au démarrage');
    assert.ok(ouverts.includes('https://docs.aws.amazon.com/efs/'), 'ressources du lab ouvertes au démarrage');
    assert.ok(session.automatisation.etapes.some((e) => e.libelle === 'Ouvrir le lab' && e.statut === 'ok'));
    assert.equal((await t.ok('GET', `/api/labs/${l.id}`)).statut, 'en_cours', 'le lab passe « en cours »');

    await t.ok('POST', '/api/sessions/active/point-arret', { note: 'Système de fichiers créé, reste le montage.' });
    assert.equal((await t.ok('GET', `/api/labs/${l.id}`)).reprise.note, 'Système de fichiers créé, reste le montage.');

    const fin = await t.ok('POST', '/api/sessions/active/terminer', { chapitreTermine: true });
    assert.match(fin.nettoyage, /supprimer les ressources/i);
    assert.match(fin.message.texte, /^Lab/, 'message du coach propre à un lab');
    const d = await t.ok('GET', `/api/labs/${l.id}`);
    assert.equal(d.statut, 'termine');
    assert.ok(d.termineLe);
    assert.equal(d.sessions.length, 1, 'la session apparaît dans l’historique du lab');

    assert.ok(t.app.store.all('points').some((p) => p.cle === `lab:${l.id}` && p.action === 'laboratoire'), 'points « laboratoire » attribués');
    const nbPoints = t.app.store.all('points').length;
    await t.ok('POST', `/api/labs/${l.id}/statut`, { statut: 'en_cours' });
    await t.ok('POST', `/api/labs/${l.id}/statut`, { statut: 'termine' });
    assert.equal(t.app.store.all('points').length, nbPoints, 'pas de double comptage');
    assert.equal(t.app.store.all('rappels').filter((r) => /EFS multi-AZ/.test(r.texte)).length, 1, 'un seul rappel de vérification du nettoyage');

    const efs = t.app.store.get('services', 'efs');
    assert.equal(efs.dimensions.laboratoires.niveau, 3, 'dimension « Laboratoires » démontrée');
    const prog = await t.ok('GET', '/api/progression');
    assert.equal(prog.competences.labs, 1, 'le lab compte dans les compétences');

    const exp = await t.ok('GET', '/api/donnees/export');
    assert.equal(exp.resume.labs, 1, 'les labs font partie de l’export');
  } finally { await t.fermer(); }
});

test('Labs : données d’exemple, planning des jours « laboratoire », suppression d’une formation liée', async () => {
  const t = await lancer();
  try {
    const { labs, desFormations } = await t.ok('GET', '/api/labs');
    assert.ok(labs.length >= 5, 'labs d’exemple présents');
    assert.ok(labs.every((l) => l.url), 'chaque lab d’exemple a un lien');
    assert.ok(desFormations.some((x) => /DEMO/.test(x.titre)), 'les labs inclus dans les formations sont aussi listés');
    assert.ok(!t.app.store.all('formations').some((f) => /Laboratoires personnels/.test(f.titre)), 'les labs personnels ne sont plus une formation');

    const modele = [0, 1, 2, 3, 4, 5, 6].map((jour) => ({ jour, repos: false, type: 'laboratoire', dureeMin: 60, heure: '19:00' }));
    await t.ok('PUT', '/api/planning/modele', { modele });
    const sem = await t.ok('GET', `/api/planning?date=${t.app.aujourdhui()}`);
    const jour = sem.jours.find((j) => j.contenu.length);
    assert.ok(jour && jour.contenu[0].labId, 'un jour « laboratoire » propose un lab de la section Labs');

    const f = await t.ok('POST', '/api/formations', { titre: 'Formation liée' });
    const l = await t.ok('POST', '/api/labs', { titre: 'Lab lié', formationId: f.id });
    assert.equal(l.formationId, f.id);
    await t.ok('DELETE', `/api/formations/${f.id}`);
    assert.equal((await t.ok('GET', `/api/labs/${l.id}`)).formationId, null, 'le lab reste, sans lien vers la formation supprimée');
  } finally { await t.fermer(); }
});
