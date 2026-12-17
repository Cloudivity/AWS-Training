// Services partagés de l'interface : état global, appels API (jeton local), navigation, formats, voix.
import { reactive } from './vendor/vue.esm-browser.prod.js';

const JETON = (document.querySelector('meta[name="neurodrive-jeton"]') || {}).content || '';

export const etat = reactive({
  route: { chemin: '/', query: {} },
  general: null, // /api/etat : session active, messages en attente, plateforme, référentiels
  toasts: [],
  dialogue: null,
  version: 0, // incrémenté pour recharger la vue courante
  voix: false,
  messagesMasques: {},
});

/* ---------------------------------------------------------------- API */
export async function api(methode, url, corps) {
  const opts = { method: methode, headers: { 'x-neurodrive-jeton': JETON } };
  if (corps !== undefined) { opts.headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(corps); }
  let rep;
  try { rep = await fetch(url, opts); } catch {
    const e = new Error('NeuroDrive ne répond plus : relancez-le depuis son raccourci.');
    e.status = 0;
    throw e;
  }
  const data = await rep.json().catch(() => ({}));
  if (!rep.ok) {
    const e = new Error(data.erreur || `Erreur ${rep.status}`);
    e.status = rep.status;
    e.details = data.details;
    throw e;
  }
  return data;
}
const qs = (q) => (q ? `?${new URLSearchParams(Object.entries(q).filter(([, v]) => v !== '' && v !== null && v !== undefined))}` : '');
export const get = (u, q) => api('GET', `${u}${qs(q)}`);
export const post = (u, b = {}) => api('POST', u, b);
export const put = (u, b = {}) => api('PUT', u, b);
export const del = (u, q) => api('DELETE', `${u}${qs(q)}`);

/** Exécute une action ; affiche le succès éventuel ou l'erreur (sans jargon). */
export async function agir(fn, succes) {
  try {
    const r = await fn();
    if (succes) toast(typeof succes === 'function' ? succes(r) : succes, 'succes');
    rafraichirEtat();
    return r;
  } catch (e) {
    toast(e.message, 'erreur', 7000);
    return undefined;
  }
}

export function toast(texte, type = 'info', duree = 4200) {
  const id = Math.random().toString(36).slice(2);
  etat.toasts.push({ id, texte, type });
  setTimeout(() => { const i = etat.toasts.findIndex((t) => t.id === id); if (i >= 0) etat.toasts.splice(i, 1); }, duree);
}

export function recharger() { etat.version++; }

export async function rafraichirEtat() {
  try { etat.general = await get('/api/etat'); } catch { /* silencieux : nouvel essai au prochain cycle */ }
}

/**
 * Boîte de dialogue (formulaire). Résout avec les valeurs saisies, ou null si annulée.
 * champs : [{ cle, libelle, type: text|textarea|number|time|date|url|password|select|case|info, options:[{valeur, libelle}], aide, valeur, requis }]
 */
export function demander(opts) {
  return new Promise((resolve) => {
    const valeurs = {};
    for (const c of opts.champs || []) valeurs[c.cle] = c.valeur !== undefined ? c.valeur : c.type === 'case' ? false : '';
    etat.dialogue = { ...opts, valeurs, resolve };
  });
}
export const confirmer = (message, titre = 'Confirmation', bouton = 'Confirmer') => demander({ titre, message, bouton });

export function lireFichier(file) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(String(r.result).split(',')[1] || '');
    r.onerror = reject;
    r.readAsDataURL(file);
  });
}

export function telecharger(nom, contenu, type = 'application/json') {
  const url = URL.createObjectURL(new Blob([contenu], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = nom;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}

/* ---------------------------------------------------------- Navigation */
export function aller(lien) { location.hash = lien.startsWith('#') ? lien : `#${lien}`; }

export function analyserHash() {
  const h = location.hash.replace(/^#/, '') || '/';
  const [chemin, q] = h.split('?');
  etat.route = { chemin: decodeURIComponent(chemin || '/'), query: Object.fromEntries(new URLSearchParams(q || '')) };
}

/* -------------------------------------------------------------- Formats */
const MOIS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];
const MOIS_COURTS = ['janv.', 'févr.', 'mars', 'avr.', 'mai', 'juin', 'juil.', 'août', 'sept.', 'oct.', 'nov.', 'déc.'];
const JOURS = ['dimanche', 'lundi', 'mardi', 'mercredi', 'jeudi', 'vendredi', 'samedi'];
const p2 = (n) => String(n).padStart(2, '0');
const parse = (s) => {
  if (!s) return null;
  if (/^\d{4}-\d{2}-\d{2}$/.test(s)) { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); }
  return new Date(s);
};
export function aujourdhui() { return (etat.general && etat.general.aujourdhui) || isoLocal(new Date()); }
export function isoLocal(d) { return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}`; }
export function ajouterJours(iso, n) { const d = parse(iso); d.setDate(d.getDate() + n); return isoLocal(d); }
export const fmt = {
  date: (s) => { const d = parse(s); return d ? `${p2(d.getDate())}/${p2(d.getMonth() + 1)}/${d.getFullYear()}` : ''; },
  dateLongue: (s) => { const d = parse(s); return d ? `${JOURS[d.getDay()]} ${d.getDate()} ${MOIS[d.getMonth()]}` : ''; },
  jourMois: (s) => { const d = parse(s); return d ? `${d.getDate()} ${MOIS_COURTS[d.getMonth()]}` : ''; },
  heure: (s) => { const d = parse(s); return d ? `${p2(d.getHours())}:${p2(d.getMinutes())}` : ''; },
  dateHeure: (s) => { const d = parse(s); return d ? `${p2(d.getDate())}/${p2(d.getMonth() + 1)} à ${p2(d.getHours())}:${p2(d.getMinutes())}` : ''; },
  relatif: (s) => {
    if (!s) return '';
    const d = parse(String(s).slice(0, 10));
    const n = Math.round((d - parse(aujourdhui())) / 86400000);
    if (n === 0) return 'aujourd’hui';
    if (n === 1) return 'demain';
    if (n === -1) return 'hier';
    return n > 0 ? `dans ${n} j` : `il y a ${-n} j`;
  },
  duree: (min) => {
    const m = Math.round(Number(min) || 0);
    if (m < 60) return `${m} min`;
    return `${Math.floor(m / 60)} h${m % 60 ? ` ${p2(m % 60)}` : ''}`;
  },
  minuteur: (sec) => { const s = Math.max(0, Math.round(sec)); return `${p2(Math.floor(s / 60))}:${p2(s % 60)}`; },
  position: (sec) => { if (sec === null || sec === undefined) return ''; const s = Math.round(sec); const h = Math.floor(s / 3600); return h ? `${h}:${p2(Math.floor((s % 3600) / 60))}:${p2(s % 60)}` : `${Math.floor(s / 60)}:${p2(s % 60)}`; },
  nombre: (n) => (n === null || n === undefined ? '—' : Number(n).toLocaleString('fr-FR')),
};

export const LIBELLES_STATUT = { a_faire: 'À faire', en_cours: 'En cours', termine: 'Terminé', ignore: 'Ignoré' };
export const LIBELLES_ROLE = { principal: 'Parcours principal', complement: 'Complément', reserve: 'Réserve' };
export const LIBELLES_ORIGINE = { accueil: 'Accueil', blocage: 'Je n’arrive pas à commencer', flottant: 'Message flottant', planning: 'Planning', vocal: 'Commande vocale', revision: 'Révisions', zoneNotification: 'Zone de notification' };

/* ------------------------------------------------------------------ Voix */
/** Lit un message avec une voix française installée sur le poste (aucun envoi en ligne). */
export function parler(texte) {
  if (!etat.voix || !('speechSynthesis' in window) || !texte) return;
  try {
    const voix = speechSynthesis.getVoices().filter((v) => /^fr/i.test(v.lang));
    const locale = voix.find((v) => v.localService) || null;
    if (!locale) return;
    speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(texte);
    u.voice = locale;
    u.lang = locale.lang;
    u.rate = 0.98;
    speechSynthesis.speak(u);
  } catch { /* voix indisponible */ }
}
