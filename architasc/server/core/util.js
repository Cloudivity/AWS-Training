'use strict';
/**
 * Utilitaires transverses : erreurs métier, dates, empreintes.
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
  forbidden: (m = "Action non autorisée pour votre profil.") => new AppError(403, m),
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

function isoDateTime(d) {
  const x = d instanceof Date ? d : new Date(d);
  return x.toISOString();
}

function parseDate(s) {
  if (!s) return null;
  if (s instanceof Date) return s;
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(s);
  if (m && s.length === 10) return new Date(+m[1], +m[2] - 1, +m[3]);
  return new Date(s);
}

function addDays(dateStr, n) {
  const d = parseDate(dateStr);
  d.setDate(d.getDate() + n);
  return isoDate(d);
}

/** Nombre de jours entre deux dates (b - a). */
function diffDays(a, b) {
  const da = parseDate(isoDate(parseDate(a)));
  const db = parseDate(isoDate(parseDate(b)));
  return Math.round((db - da) / 86400000);
}

const MOIS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];

function fmtDate(s) {
  if (!s) return '';
  const d = parseDate(s);
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}`;
}

function fmtDateLong(s, withYear = true) {
  if (!s) return '';
  const d = parseDate(s);
  return `${d.getDate()} ${MOIS[d.getMonth()]}${withYear ? ' ' + d.getFullYear() : ''}`;
}

function fmtDateTime(s) {
  if (!s) return '';
  const d = new Date(s);
  return `${fmtDate(isoDate(d))} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

function clone(o) {
  return o === undefined ? undefined : JSON.parse(JSON.stringify(o));
}

function normalize(s) {
  return String(s || '')
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .trim();
}

function slug(s) {
  return normalize(s).replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 60);
}

function isBlank(v) {
  return v === undefined || v === null || (typeof v === 'string' && v.trim() === '') || (Array.isArray(v) && v.length === 0);
}

function uniq(arr) {
  return [...new Set(arr.filter((x) => x !== undefined && x !== null && x !== ''))];
}

module.exports = {
  AppError, err, assert, isoDate, isoDateTime, parseDate, addDays, diffDays,
  fmtDate, fmtDateLong, fmtDateTime, sha256, clone, normalize, slug, isBlank, uniq, pad, MOIS,
};
