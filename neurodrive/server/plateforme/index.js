'use strict';
/**
 * Adaptateurs de plateforme.
 *
 *  - Windows : compagnon PowerShell (zone de notification, messages flottants, bandeau de focus,
 *    inactivité, application au premier plan, bureaux virtuels), ouverture des ressources,
 *    VLC, OneNote, fenêtre d'application Microsoft Edge, démarrage avec Windows, dictée locale.
 *  - Simulée : hors Windows (développement, tests). Les actions sont journalisées et les
 *    intégrations indisponibles passent en mode manuel, comme sous Windows en cas d'échec.
 */
const fs = require('fs');
const path = require('path');
const { spawn, execFile } = require('child_process');
const { RegistreVlc, portLibre, argumentsLancement, motDePasse, statut } = require('./vlc');

/** JSON en ASCII pur (échappements \uXXXX) : robuste quel que soit l'encodage de la console. */
function jsonAscii(obj) {
  return JSON.stringify(obj).replace(/[\u007f-\uffff]/g, (c) => `\\u${c.charCodeAt(0).toString(16).padStart(4, '0')}`);
}

function executer(cmd, args, opts = {}) {
  return new Promise((resolve) => {
    execFile(cmd, args, { windowsHide: true, timeout: 15000, encoding: 'utf8', ...opts }, (e, stdout, stderr) => resolve({ ok: !e, stdout: stdout || '', stderr: stderr || '', erreur: e }));
  });
}

const attendre = (ms) => new Promise((r) => setTimeout(r, ms));

class PlateformeBase {
  constructor({ racine, dataDir }) {
    this.racine = racine;
    this.dataDir = dataDir;
    this.vlc = new RegistreVlc();
    this.derniereActivite = null;
    this.surEvenement = () => {};
    this.actions = [];
  }

  noter(type, detail) {
    this.actions.push({ date: new Date().toISOString(), type, ...detail });
    if (this.actions.length > 200) this.actions.shift();
  }

  /** Attend qu'une instance VLC réponde sur son interface web. */
  async attendreVlc(inst, delaiMs = 8000) {
    const fin = Date.now() + delaiMs;
    while (Date.now() < fin) {
      try { await statut(inst); return true; } catch { await attendre(300); }
    }
    return false;
  }
}

/* ------------------------------------------------------------------------- Windows */

class PlateformeWindows extends PlateformeBase {
  constructor(opts) {
    super(opts);
    this.nom = 'windows';
    this.compagnon = null;
    this.etatCompagnon = 'arrete';
    this.detailCompagnon = '';
    this.relances = 0;
    this.arretDemande = false;
    this.enAttente = new Map();
    this.surveillanceCfg = null;
  }

  demarrer({ surEvenement } = {}) {
    if (surEvenement) this.surEvenement = surEvenement;
    const script = path.join(this.racine, 'windows', 'compagnon.ps1');
    if (!fs.existsSync(script)) { this.etatCompagnon = 'indisponible'; this.detailCompagnon = 'compagnon.ps1 introuvable'; return; }
    this.etatCompagnon = 'demarrage';
    const icone = path.join(this.racine, 'neurodrive.ico');
    const p = spawn('powershell.exe', ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-STA', '-WindowStyle', 'Hidden', '-File', script, '-Icone', icone], { windowsHide: true, stdio: ['pipe', 'pipe', 'pipe'] });
    this.compagnon = p;
    let tampon = '';
    let erreurs = '';
    p.stdout.setEncoding('utf8');
    p.stdout.on('data', (c) => {
      tampon += c;
      let i;
      while ((i = tampon.indexOf('\n')) >= 0) {
        const ligne = tampon.slice(0, i).trim();
        tampon = tampon.slice(i + 1);
        if (ligne) this.recevoir(ligne);
      }
    });
    p.stderr.setEncoding('utf8');
    p.stderr.on('data', (c) => { erreurs = (erreurs + c).slice(-2000); });
    p.on('error', (e) => { this.etatCompagnon = 'indisponible'; this.detailCompagnon = e.message; });
    p.on('exit', (code) => {
      this.compagnon = null;
      if (this.arretDemande) return;
      this.etatCompagnon = 'indisponible';
      this.detailCompagnon = `compagnon arrêté (code ${code})${erreurs ? ' : ' + erreurs.split('\n').filter(Boolean).slice(-2).join(' ') : ''}`;
      if (this.relances < 3) {
        this.relances += 1;
        setTimeout(() => this.demarrer(), 3000 * this.relances);
      }
    });
  }

  recevoir(ligne) {
    let m;
    try { m = JSON.parse(ligne); } catch { return; }
    if (m.evt === 'pret') {
      this.etatCompagnon = 'actif';
      this.detailCompagnon = `PowerShell ${m.ps || ''}`.trim();
      this.relances = 0;
      if (this.surveillanceCfg) this.envoyer({ cmd: 'surveillance', ...this.surveillanceCfg });
      if (this.dernierBandeau) this.envoyer(this.dernierBandeau);
    } else if (m.evt === 'activite') {
      this.derniereActivite = { inactifSec: Number(m.inactifSec), processus: m.processus || '', titre: m.titre || '', date: new Date().toISOString() };
    }
    if (m.reqId && this.enAttente.has(m.reqId)) {
      const { resolve, minuteur } = this.enAttente.get(m.reqId);
      clearTimeout(minuteur);
      this.enAttente.delete(m.reqId);
      resolve(m);
      return;
    }
    this.surEvenement(m);
  }

  envoyer(obj) {
    if (!this.compagnon || this.etatCompagnon !== 'actif') return false;
    try { this.compagnon.stdin.write(`${jsonAscii(obj)}\n`); return true; } catch { return false; }
  }

  demander(obj, delai = 10000) {
    return new Promise((resolve) => {
      if (!this.compagnon || this.etatCompagnon !== 'actif') { resolve({ ok: false, detail: 'compagnon Windows indisponible' }); return; }
      const reqId = `r${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
      const minuteur = setTimeout(() => { this.enAttente.delete(reqId); resolve({ ok: false, detail: 'pas de réponse du compagnon' }); }, delai);
      this.enAttente.set(reqId, { resolve, minuteur });
      this.envoyer({ ...obj, reqId });
    });
  }

  arreter() {
    this.arretDemande = true;
    this.envoyer({ cmd: 'quitter' });
    setTimeout(() => { try { if (this.compagnon) this.compagnon.kill(); } catch { /* déjà arrêté */ } }, 1500);
  }

  etat() {
    return { plateforme: 'windows', compagnon: this.etatCompagnon, detail: this.detailCompagnon, activite: this.derniereActivite };
  }

  async ouvrir(cible) {
    const c = String(cible || '').trim();
    if (!c) return { ok: false, detail: 'cible vide' };
    const estSchema = /^[a-z][a-z0-9+.-]+:/i.test(c) && !/^[a-z]:[\\/]/i.test(c);
    if (!estSchema && !fs.existsSync(c)) return { ok: false, detail: `introuvable : ${c}` };
    const dossier = !estSchema && fs.statSync(c).isDirectory();
    const p = dossier ? spawn('explorer.exe', [c], { detached: true, stdio: 'ignore', windowsHide: false })
      : spawn('rundll32.exe', ['url.dll,FileProtocolHandler', c], { detached: true, stdio: 'ignore', windowsHide: true });
    p.on('error', () => {});
    p.unref();
    this.noter('ouvrir', { cible: c });
    return { ok: true, detail: c };
  }

  async basculerBureau({ numero, nom }, { methode = 'clavier', commande = '' } = {}) {
    if (methode === 'commande' && commande) {
      const cmd = commande.replace(/\{numero\}/g, String(numero || '')).replace(/\{nom\}/g, String(nom || ''));
      const r = await executer('cmd.exe', ['/d', '/s', '/c', cmd]);
      return r.ok ? { ok: true, detail: `commande exécutée : ${cmd}` } : { ok: false, detail: `échec de la commande : ${(r.stderr || '').trim() || cmd}` };
    }
    const r = await this.demander({ cmd: 'bureau', numero: numero || null, nom: nom || '' }, 12000);
    return { ok: !!r.ok, detail: r.detail || '' };
  }

  async trouverVlc(chemin) {
    const candidats = [chemin, path.join(process.env.ProgramFiles || 'C:\\Program Files', 'VideoLAN', 'VLC', 'vlc.exe'), path.join(process.env['ProgramFiles(x86)'] || 'C:\\Program Files (x86)', 'VideoLAN', 'VLC', 'vlc.exe')].filter(Boolean);
    const trouve = candidats.find((c) => fs.existsSync(c));
    if (trouve) return trouve;
    for (const cle of ['HKLM\\SOFTWARE\\VideoLAN\\VLC', 'HKLM\\SOFTWARE\\WOW6432Node\\VideoLAN\\VLC']) {
      const r = await executer('reg.exe', ['query', cle, '/v', 'InstallDir']);
      const m = /InstallDir\s+REG_\w+\s+(.+)/.exec(r.stdout);
      if (m && fs.existsSync(path.join(m[1].trim(), 'vlc.exe'))) return path.join(m[1].trim(), 'vlc.exe');
    }
    return null;
  }

  async lancerVlc({ chemin, fichier, positionSec, chapitreId, libelle }) {
    const exe = await this.trouverVlc(chemin);
    if (!exe) return { ok: false, detail: 'VLC introuvable (indiquez son chemin dans Paramètres › Automatisation)' };
    if (!fs.existsSync(fichier)) return { ok: false, detail: `vidéo introuvable : ${fichier}` };
    const port = await portLibre();
    const mdp = motDePasse();
    const p = spawn(exe, argumentsLancement({ fichier, positionSec, port, motDePasse: mdp }), { detached: true, stdio: 'ignore' });
    p.on('error', () => {});
    p.unref();
    const inst = { cle: String(p.pid), pid: p.pid, port, motDePasse: mdp, fichier, chapitreId, libelle, lanceLe: new Date().toISOString() };
    this.vlc.ajouter(inst);
    const pret = await this.attendreVlc(inst);
    this.noter('vlc', { fichier, port });
    return { ok: true, pid: p.pid, pilotable: pret, detail: pret ? `VLC lancé${positionSec ? ' à la position enregistrée' : ''}` : 'VLC lancé, interface de pilotage non confirmée' };
  }

  async processusVlc() {
    const r = await executer('tasklist.exe', ['/FI', 'IMAGENAME eq vlc.exe', '/FO', 'CSV', '/NH']);
    return [...r.stdout.matchAll(/"vlc\.exe","(\d+)"/gi)].map((m) => Number(m[1]));
  }

  afficherMessage(m) { this.envoyer({ cmd: 'message', ...m }); }

  fermerMessage(id) { this.envoyer({ cmd: 'fermerMessage', id }); }

  afficherBandeau(b) {
    this.dernierBandeau = { cmd: 'bandeau', ...b };
    this.envoyer(this.dernierBandeau);
  }

  masquerBandeau() {
    this.dernierBandeau = null;
    this.envoyer({ cmd: 'bandeauMasquer' });
  }

  surveillance(cfg) {
    this.surveillanceCfg = cfg;
    this.envoyer({ cmd: 'surveillance', ...cfg });
  }

  etatRappels(suspendus) { this.envoyer({ cmd: 'rappelsSuspendus', valeur: !!suspendus }); }

  trouverNavigateur() {
    const pf86 = process.env['ProgramFiles(x86)'] || 'C:\\Program Files (x86)';
    const pf = process.env.ProgramFiles || 'C:\\Program Files';
    const local = process.env.LOCALAPPDATA || '';
    const candidats = [
      path.join(pf86, 'Microsoft', 'Edge', 'Application', 'msedge.exe'),
      path.join(pf, 'Microsoft', 'Edge', 'Application', 'msedge.exe'),
      local && path.join(local, 'Microsoft', 'Edge', 'Application', 'msedge.exe'),
      path.join(pf, 'Google', 'Chrome', 'Application', 'chrome.exe'),
      path.join(pf86, 'Google', 'Chrome', 'Application', 'chrome.exe'),
      local && path.join(local, 'Google', 'Chrome', 'Application', 'chrome.exe'),
    ].filter(Boolean);
    return candidats.find((c) => fs.existsSync(c)) || null;
  }

  /** Ouvre l'interface dans une fenêtre d'application (Edge --app), sinon le navigateur par défaut. */
  ouvrirFenetre(url) {
    const nav = this.trouverNavigateur();
    if (nav) {
      const profil = path.join(this.dataDir, 'navigateur');
      const p = spawn(nav, [`--app=${url}`, `--user-data-dir=${profil}`, '--window-size=1280,860', '--no-first-run', '--no-default-browser-check', '--disable-features=Translate'], { detached: true, stdio: 'ignore' });
      p.on('error', () => this.ouvrir(url));
      p.unref();
      return;
    }
    this.ouvrir(url);
  }

  /** Le raccourci de démarrage automatique existe-t-il (créé par l'installation ou les paramètres) ? */
  demarrageAutoActif() {
    const dossier = path.join(process.env.APPDATA || '', 'Microsoft', 'Windows', 'Start Menu', 'Programs', 'Startup');
    return process.env.APPDATA ? fs.existsSync(path.join(dossier, 'NeuroDrive.lnk')) : null;
  }

  async demarrageAuto(actif) {
    const q = (x) => String(x).replace(/'/g, "''");
    const lanceur = path.join(this.racine, 'NeuroDrive.vbs');
    const script = actif
      ? `$w=New-Object -ComObject WScript.Shell; $s=$w.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Startup')) 'NeuroDrive.lnk')); $s.TargetPath=(Join-Path $env:WINDIR 'System32\\wscript.exe'); $s.Arguments='"${q(lanceur)}" --arriere-plan'; $s.WorkingDirectory='${q(this.racine)}'; $s.IconLocation='${q(path.join(this.racine, 'neurodrive.ico'))}'; $s.Description='NeuroDrive en arriere-plan'; $s.Save()`
      : "Remove-Item -LiteralPath (Join-Path ([Environment]::GetFolderPath('Startup')) 'NeuroDrive.lnk') -ErrorAction SilentlyContinue";
    const r = await executer('powershell.exe', ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-Command', script]);
    return r.ok ? { ok: true, detail: actif ? 'NeuroDrive démarrera en arrière-plan à l’ouverture de session.' : 'Démarrage automatique désactivé.' } : { ok: false, detail: (r.stderr || 'échec').trim() };
  }

  /** Dictée locale (reconnaissance vocale Windows, hors ligne). Aucun son n'est enregistré. */
  async dicter({ dureeMax = 15, langue = 'fr-FR' } = {}) {
    const script = path.join(this.racine, 'windows', 'dictee.ps1');
    const r = await executer('powershell.exe', ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', script, '-Langue', langue, '-Duree', String(Math.max(3, Math.min(60, dureeMax)))], { timeout: (dureeMax + 15) * 1000 });
    try {
      const ligne = r.stdout.trim().split('\n').filter(Boolean).pop();
      return JSON.parse(ligne);
    } catch {
      return { ok: false, detail: 'dictée Windows indisponible sur ce poste' };
    }
  }

  alerte(texte) {
    const t = String(texte).replace(/'/g, "''");
    spawn('powershell.exe', ['-NoProfile', '-Command', `Add-Type -AssemblyName PresentationFramework; [System.Windows.MessageBox]::Show('${t}','NeuroDrive') | Out-Null`], { windowsHide: true, detached: true, stdio: 'ignore' }).unref();
  }
}

/* ------------------------------------------------------------------------- Simulée */

class PlateformeSimulee extends PlateformeBase {
  constructor(opts) {
    super(opts);
    this.nom = 'simulee';
    this.messages = [];
    this.bandeau = null;
    this.vlcExternes = [];
  }

  demarrer({ surEvenement } = {}) { if (surEvenement) this.surEvenement = surEvenement; }
  arreter() {}
  etat() { return { plateforme: 'simulee', compagnon: 'simule', detail: 'Intégrations Windows simulées (système non Windows).', activite: this.derniereActivite }; }

  async ouvrir(cible) {
    this.noter('ouvrir', { cible });
    return { ok: true, simule: true, detail: `ouverture simulée : ${cible}` };
  }

  async basculerBureau(b) {
    this.noter('bureau', b);
    return { ok: false, detail: 'bureaux virtuels disponibles sous Windows uniquement' };
  }

  async trouverVlc() { return null; }

  async lancerVlc({ fichier, positionSec, chapitreId, libelle }) {
    this.noter('vlc', { fichier, positionSec });
    if (this.fabriqueVlc) {
      const inst = await this.fabriqueVlc({ fichier, positionSec, chapitreId, libelle });
      this.vlc.ajouter(inst);
      return { ok: true, pid: inst.pid, pilotable: true, detail: 'VLC (simulé) lancé' };
    }
    return { ok: false, detail: 'VLC n’est pas piloté hors Windows' };
  }

  async processusVlc() { return [...this.vlc.liste().map((i) => i.pid).filter(Boolean), ...this.vlcExternes]; }
  afficherMessage(m) { this.messages.push(m); this.noter('message', { id: m.id, titre: m.titre }); }
  fermerMessage(id) { this.noter('fermerMessage', { id }); }
  afficherBandeau(b) { this.bandeau = b; }
  masquerBandeau() { this.bandeau = null; }
  surveillance(cfg) { this.surveillanceCfg = cfg; }
  etatRappels() {}

  ouvrirFenetre(url) {
    const cmd = process.platform === 'darwin' ? 'open' : 'xdg-open';
    try {
      const p = spawn(cmd, [url], { detached: true, stdio: 'ignore' });
      p.on('error', () => console.log(`  Ouvrez votre navigateur sur ${url}`));
      p.unref();
    } catch { console.log(`  Ouvrez votre navigateur sur ${url}`); }
  }

  async demarrageAuto() { return { ok: false, detail: 'Le démarrage automatique concerne Windows uniquement.' }; }
  async dicter() { return { ok: false, detail: 'La dictée Windows locale n’est disponible que sous Windows : utilisez la dictée du navigateur ou le clavier.' }; }
  alerte(texte) { console.error(texte); }

  /** Pour les tests : simule une observation du compagnon. */
  simulerActivite(a) { this.derniereActivite = { ...a, date: new Date().toISOString() }; }
}

function creerPlateforme({ racine, dataDir, simulation = process.platform !== 'win32' }) {
  return simulation ? new PlateformeSimulee({ racine, dataDir }) : new PlateformeWindows({ racine, dataDir });
}

module.exports = { creerPlateforme, PlateformeWindows, PlateformeSimulee, jsonAscii };
