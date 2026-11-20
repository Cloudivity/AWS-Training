// Services partagés du client : état global, appels API, notifications, formats.
import { reactive } from './vendor/vue.esm-browser.prod.js';

export const etat = reactive({
  session: null,
  route: { chemin: '/', segments: [], query: {} },
  toasts: [],
  dialogue: null,
  notifications: { nonLues: 0, items: [] },
  compteurEspace: 0,
  version: 0, // incrémenté pour forcer le rechargement des vues
});

/* ---------------------------------------------------------------- API */
export async function api(methode, url, corps) {
  const opts = { method: methode, credentials: 'same-origin', headers: {} };
  if (corps !== undefined) { opts.headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(corps); }
  const rep = await fetch(url, opts);
  const data = await rep.json().catch(() => ({}));
  if (!rep.ok) {
    const e = new Error(data.erreur || `Erreur ${rep.status}`);
    e.status = rep.status;
    e.details = data.details;
    throw e;
  }
  return data;
}
export const get = (u, q) => api('GET', q ? `${u}?${new URLSearchParams(Object.entries(q).filter(([, v]) => v !== '' && v !== null && v !== undefined))}` : u);
export const post = (u, b = {}) => api('POST', u, b);
export const put = (u, b = {}) => api('PUT', u, b);

/** Exécute une action, affiche un message de succès ou l'erreur métier. */
export async function agir(fn, succes) {
  try {
    const r = await fn();
    if (succes) toast(typeof succes === 'function' ? succes(r) : succes, 'succes');
    rafraichirCompteurs();
    return r;
  } catch (e) {
    if (e.status === 409 && e.details && e.details.revisionActuelle) {
      const ok = await demander({ titre: 'Modification concurrente', message: e.message, bouton: 'Recharger les données', annuler: 'Fermer' });
      if (ok) recharger();
    } else toast(e.message, 'erreur', 7000);
    return undefined;
  }
}

export function toast(texte, type = 'info', duree = 4200) {
  const id = Math.random().toString(36).slice(2);
  etat.toasts.push({ id, texte, type });
  setTimeout(() => { const i = etat.toasts.findIndex((t) => t.id === id); if (i >= 0) etat.toasts.splice(i, 1); }, duree);
}

export function recharger() { etat.version++; }

export async function rafraichirCompteurs() {
  try {
    const [n, e] = await Promise.all([get('/api/notifications'), get('/api/espace')]);
    etat.notifications = n;
    etat.compteurEspace = e.total;
  } catch { /* silencieux */ }
}

/**
 * Boîte de dialogue générique (formulaire). Retourne les valeurs saisies ou null.
 * champs : [{ cle, libelle, type: text|textarea|date|time|number|select|personne|personnes|case|fichier|info, options, requis, valeur, aide, role }]
 */
export function demander(opts) {
  return new Promise((resolve) => {
    const valeurs = {};
    for (const c of opts.champs || []) valeurs[c.cle] = c.valeur !== undefined ? c.valeur : c.type === 'case' ? false : c.type === 'personnes' ? [] : '';
    etat.dialogue = { ...opts, valeurs, resolve };
  });
}
export const confirmer = (message, titre = 'Confirmation', bouton = 'Confirmer') => demander({ titre, message, bouton });

export function lireFichier(file) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve({ nom: file.name, contenuBase64: String(r.result).split(',')[1] || '' });
    r.onerror = reject;
    r.readAsDataURL(file);
  });
}

/* ---------------------------------------------------------- Navigation */
export function aller(lien) { location.hash = lien.startsWith('#') ? lien : `#${lien}`; }

export function analyserHash() {
  const h = decodeURIComponent(location.hash.replace(/^#/, '')) || '/';
  const [chemin, qs] = h.split('?');
  const query = Object.fromEntries(new URLSearchParams(qs || ''));
  etat.route = { chemin: chemin || '/', segments: (chemin || '/').split('/').filter(Boolean), query };
}

export function changerOnglet(onglet) {
  const q = new URLSearchParams({ ...etat.route.query, onglet });
  history.replaceState(null, '', `#${etat.route.chemin}?${q}`);
  etat.route.query = { ...etat.route.query, onglet };
}

/* -------------------------------------------------------------- Formats */
const MOIS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];
const parse = (s) => { if (!s) return null; if (/^\d{4}-\d{2}-\d{2}$/.test(s)) { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); } return new Date(s); };
const p2 = (n) => String(n).padStart(2, '0');
export const fmt = {
  date: (s) => { const d = parse(s); return d ? `${p2(d.getDate())}/${p2(d.getMonth() + 1)}/${d.getFullYear()}` : ''; },
  dateLongue: (s) => { const d = parse(s); return d ? `${d.getDate()} ${MOIS[d.getMonth()]} ${d.getFullYear()}` : ''; },
  dateHeure: (s) => { const d = parse(s); return d ? `${p2(d.getDate())}/${p2(d.getMonth() + 1)}/${d.getFullYear()} ${p2(d.getHours())}:${p2(d.getMinutes())}` : ''; },
  relatif: (s) => {
    if (!s) return '';
    const d = parse(s.slice(0, 10));
    const t = parse(aujourdhui());
    const n = Math.round((d - t) / 86400000);
    if (n === 0) return "aujourd'hui";
    if (n === 1) return 'demain';
    if (n === -1) return 'hier';
    return n > 0 ? `dans ${n} j` : `il y a ${-n} j`;
  },
  taille: (n) => (n > 1048576 ? `${(n / 1048576).toFixed(1)} Mo` : `${Math.max(1, Math.round(n / 1024))} Ko`),
  pourcent: (v) => (v === null || v === undefined ? '—' : `${String(v).replace('.', ',')} %`),
};
export function aujourdhui() { return (etat.session && etat.session.aujourdhui) || new Date().toISOString().slice(0, 10); }
export function ajouterJours(iso, n) { const d = parse(iso); d.setDate(d.getDate() + n); return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}`; }
export const initiales = (nom) => String(nom || '?').split(/\s+/).map((x) => x[0]).slice(0, 2).join('').toUpperCase();

/* --------------------------------------------------------- Tonalités */
const TONS = {
  ok: ['VALIDE', 'TERMINEE', 'PUBLIE', 'ACCEPTEE', 'LEVEE', 'SANS_REMARQUE', 'TENUE', 'FAITE', 'ENVOYE', 'VALIDEE', 'VISE', 'EXAMINEE'],
  warn: ['VALIDE_RESERVE', 'VALIDEE_RESERVE', 'EN_COURS', 'SOUMISE', 'PREUVE_SOUMISE', 'CONTRE_PROPOSITION', 'REPONDUE', 'A_VISER', 'EN_ATTENTE_LEVEE', 'AJOURNE', 'AJOURNEE', 'A_ENVOYER', 'AVEC_REMARQUES', 'TRAITEMENT'],
  bad: ['NON_VALIDE', 'NON_VALIDEE', 'EN_ERREUR', 'ROUVERTE', 'ECHEC', 'OUVERTE'],
  info: ['PLANIFIEE', 'CONFIRMEE', 'ENVOYEE', 'A_PUBLIER', 'PRE_TASC_DEMANDEE', 'PRE_TASC_PLANIFIEE', 'TASC_DEMANDEE', 'TASC_PLANIFIEE', 'A_FAIRE', 'BROUILLON_CR'],
  violet: ['A_QUALIFIER'],
};
export function ton(code) {
  for (const [t, l] of Object.entries(TONS)) if (l.includes(code)) return t;
  return '';
}
