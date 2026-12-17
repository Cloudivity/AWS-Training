'use strict';
/**
 * Utilitaires transverses : erreurs métier, dates locales, identifiants, textes.
 */
const crypto = require('crypto');

class AppError extends Error {
  constructor(status, message, details) {
    super(message);
    this.status = status;
    this.details = details;
  }
}

const err = {
  badRequest: (m, d) => new AppError(400, m, d),
  forbidden: (m = 'Action non autorisée.') => new AppError(403, m),
  notFound: (m = 'Élément introuvable.') => new AppError(404, m),
  conflict: (m, d) => new AppError(409, m, d),
  rule: (m, d) => new AppError(422, m, d),
  unavailable: (m, d) => new AppError(503, m, d),
};

function assert(cond, error) {
  if (!cond) throw error;
}

const pad = (n, l = 2) => String(n).padStart(l, '0');

/** Date locale au format AAAA-MM-JJ. */
function isoDate(d) {
  const x = d instanceof Date ? d : new Date(d);
  return `${x.getFullYear()}-${pad(x.getMonth() + 1)}-${pad(x.getDate())}`;
}

/** Interprète « AAAA-MM-JJ » comme une date locale (minuit), sinon une date ISO complète. */
function parseDate(s) {
  if (!s) return null;
  if (s instanceof Date) return new Date(s.getTime());
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s);
  if (m) return new Date(+m[1], +m[2] - 1, +m[3]);
  return new Date(s);
}

function addDays(dateStr, n) {
  const d = parseDate(dateStr);
  d.setDate(d.getDate() + n);
  return isoDate(d);
}

/** Nombre de jours calendaires entre deux dates (b - a). */
function diffDays(a, b) {
  const da = parseDate(isoDate(parseDate(a)));
  const db = parseDate(isoDate(parseDate(b)));
  return Math.round((db - da) / 86400000);
}

/** Lundi de la semaine contenant la date (semaine française). */
function lundi(dateStr) {
  const d = parseDate(dateStr);
  const j = (d.getDay() + 6) % 7;
  d.setDate(d.getDate() - j);
  return isoDate(d);
}

/** « HH:MM » → minutes depuis minuit (null si invalide). */
function minutesDe(hhmm) {
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(hhmm || '').trim());
  if (!m) return null;
  const h = +m[1];
  const mi = +m[2];
  if (h > 23 || mi > 59) return null;
  return h * 60 + mi;
}

function hhmm(minutes) {
  const m = ((Math.round(minutes) % 1440) + 1440) % 1440;
  return `${pad(Math.floor(m / 60))}:${pad(m % 60)}`;
}

/** Vrai si l'heure (minutes) est dans la plage [debut, fin[, plage pouvant passer minuit. */
function dansPlage(minutes, debut, fin) {
  const d = minutesDe(debut);
  const f = minutesDe(fin);
  if (d === null || f === null || d === f) return false;
  return d < f ? minutes >= d && minutes < f : minutes >= d || minutes < f;
}

const JOURS = ['dimanche', 'lundi', 'mardi', 'mercredi', 'jeudi', 'vendredi', 'samedi'];
const MOIS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];

function fmtDateLong(s) {
  const d = parseDate(s);
  return `${JOURS[d.getDay()]} ${d.getDate()} ${MOIS[d.getMonth()]}`;
}

/** 200 → « 3 h 20 », 15 → « 15 min ». */
function fmtDuree(min) {
  const m = Math.round(min || 0);
  if (m < 60) return `${m} min`;
  const h = Math.floor(m / 60);
  const r = m % 60;
  return r ? `${h} h ${pad(r)}` : `${h} h`;
}

/** 754 → « 12:34 ». */
function fmtPosition(sec) {
  const s = Math.max(0, Math.round(sec || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  return h ? `${h}:${pad(m)}:${pad(s % 60)}` : `${m}:${pad(s % 60)}`;
}

/** « 12:34 », « 1:02:03 » ou un nombre de secondes → secondes. */
function parsePosition(v) {
  if (v === null || v === undefined || v === '') return null;
  if (typeof v === 'number') return Math.max(0, Math.round(v));
  const parts = String(v).trim().split(':').map((x) => Number(x));
  if (parts.some((x) => !Number.isFinite(x) || x < 0)) return null;
  return parts.reduce((acc, x) => acc * 60 + x, 0);
}

function id(prefixe = '') {
  return `${prefixe}${Date.now().toString(36)}${crypto.randomBytes(4).toString('hex')}`;
}

function clone(o) {
  return o === undefined ? undefined : JSON.parse(JSON.stringify(o));
}

function normalize(s) {
  return String(s || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[’']/g, "'")
    .toLowerCase()
    .trim();
}

function isBlank(v) {
  return v === undefined || v === null || (typeof v === 'string' && v.trim() === '') || (Array.isArray(v) && v.length === 0);
}

function uniq(arr) {
  return [...new Set(arr.filter((x) => x !== undefined && x !== null && x !== ''))];
}

const clamp = (v, a, b) => Math.min(b, Math.max(a, v));

/** Fusion profonde : les valeurs de `src` complètent `base` (objets simples uniquement). */
function fusion(base, src) {
  if (src === undefined) return clone(base);
  if (Array.isArray(base) || Array.isArray(src) || typeof base !== 'object' || base === null || typeof src !== 'object' || src === null) return clone(src);
  const out = clone(base);
  for (const [k, v] of Object.entries(src)) out[k] = k in base ? fusion(base[k], v) : clone(v);
  return out;
}

/** Choix déterministe dans une liste à partir d'une graine texte (évite le scintillement des messages). */
function choixStable(liste, graine) {
  if (!liste.length) return undefined;
  const h = crypto.createHash('sha1').update(String(graine)).digest();
  return liste[h.readUInt32BE(0) % liste.length];
}

module.exports = {
  AppError, err, assert, pad, isoDate, parseDate, addDays, diffDays, lundi, minutesDe, hhmm, dansPlage,
  JOURS, MOIS, fmtDateLong, fmtDuree, fmtPosition, parsePosition, id, clone, normalize, isBlank, uniq, clamp, fusion, choixStable,
};
