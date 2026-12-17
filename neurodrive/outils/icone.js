#!/usr/bin/env node
'use strict';
/**
 * Génère neurodrive.ico (16, 24, 32, 48, 64 et 256 px) et public/img/icone.svg :
 * carré arrondi marine, anneau de progression sarcelle et triangle « démarrer » blanc.
 *   node outils/icone.js
 */
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const MARINE = [18, 56, 74];
const SARCELLE = [32, 178, 170];
const BLANC = [255, 255, 255];

/** Couverture (0..1) d'un pixel par une forme, par sur-échantillonnage 4×4. */
function couverture(x, y, dedans) {
  let n = 0;
  for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) if (dedans(x + (i + 0.5) / 4, y + (j + 0.5) / 4)) n++;
  return n / 16;
}

function dessiner(taille) {
  const t = taille;
  const px = new Float64Array(t * t * 4); // RGBA prémultiplié non, simple composition « par-dessus »
  const peindre = (couleur, dedans) => {
    for (let y = 0; y < t; y++) for (let x = 0; x < t; x++) {
      const a = couverture(x, y, dedans);
      if (!a) continue;
      const k = (y * t + x) * 4;
      const ad = px[k + 3];
      const ao = a + ad * (1 - a);
      for (let c = 0; c < 3; c++) px[k + c] = (couleur[c] * a + px[k + c] * ad * (1 - a)) / ao;
      px[k + 3] = ao;
    }
  };
  const r = t * 0.22;
  peindre(MARINE, (x, y) => {
    const cx = Math.min(Math.max(x, r), t - r);
    const cy = Math.min(Math.max(y, r), t - r);
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r;
  });
  const c = t / 2;
  const R = t * 0.34;
  const e = Math.max(1.4, t * 0.085);
  // Anneau sur 300° (ouverture en haut à droite : le progrès continue)
  peindre(SARCELLE, (x, y) => {
    const d = Math.hypot(x - c, y - c);
    if (d < R - e / 2 || d > R + e / 2) return false;
    const ang = (Math.atan2(y - c, x - c) * 180) / Math.PI; // 0 = droite, sens horaire (y vers le bas)
    return !(ang > -75 && ang < -15);
  });
  // Triangle « démarrer »
  const h = t * 0.30;
  const x0 = c - h * 0.38;
  peindre(BLANC, (x, y) => {
    const dy = Math.abs(y - c);
    return x >= x0 && x <= x0 + h * 0.95 && dy <= (h / 2) * (1 - (x - x0) / (h * 0.95));
  });
  const out = Buffer.alloc(t * t * 4);
  for (let i = 0; i < t * t; i++) {
    out[i * 4] = Math.round(px[i * 4]);
    out[i * 4 + 1] = Math.round(px[i * 4 + 1]);
    out[i * 4 + 2] = Math.round(px[i * 4 + 2]);
    out[i * 4 + 3] = Math.round(px[i * 4 + 3] * 255);
  }
  return out;
}

/** Entrée BMP 32 bits (BGRA, de bas en haut, masque AND vide). */
function bmp(rgba, t) {
  const entete = Buffer.alloc(40);
  entete.writeUInt32LE(40, 0);
  entete.writeInt32LE(t, 4);
  entete.writeInt32LE(t * 2, 8);
  entete.writeUInt16LE(1, 12);
  entete.writeUInt16LE(32, 14);
  entete.writeUInt32LE(t * t * 4, 20);
  const pixels = Buffer.alloc(t * t * 4);
  for (let y = 0; y < t; y++) for (let x = 0; x < t; x++) {
    const s = ((t - 1 - y) * t + x) * 4;
    const d = (y * t + x) * 4;
    pixels[d] = rgba[s + 2]; pixels[d + 1] = rgba[s + 1]; pixels[d + 2] = rgba[s]; pixels[d + 3] = rgba[s + 3];
  }
  const ligneMasque = Math.ceil(t / 32) * 4;
  return Buffer.concat([entete, pixels, Buffer.alloc(ligneMasque * t)]);
}

function crc32(buf) {
  let c;
  const table = crc32.table || (crc32.table = Array.from({ length: 256 }, (_, n) => {
    c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    return c >>> 0;
  }));
  let crc = 0xffffffff;
  for (const b of buf) crc = table[(crc ^ b) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}

function png(rgba, t) {
  const bloc = (type, data) => {
    const l = Buffer.alloc(4); l.writeUInt32BE(data.length);
    const td = Buffer.concat([Buffer.from(type), data]);
    const c = Buffer.alloc(4); c.writeUInt32BE(crc32(td));
    return Buffer.concat([l, td, c]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(t, 0); ihdr.writeUInt32BE(t, 4);
  ihdr[8] = 8; ihdr[9] = 6;
  const brut = Buffer.alloc((t * 4 + 1) * t);
  for (let y = 0; y < t; y++) rgba.copy(brut, y * (t * 4 + 1) + 1, y * t * 4, (y + 1) * t * 4);
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), bloc('IHDR', ihdr), bloc('IDAT', zlib.deflateSync(brut, { level: 9 })), bloc('IEND', Buffer.alloc(0))]);
}

function ico(tailles) {
  const images = tailles.map((t) => { const r = dessiner(t); return { t, data: t >= 256 ? png(r, t) : bmp(r, t) }; });
  const entete = Buffer.alloc(6);
  entete.writeUInt16LE(1, 2);
  entete.writeUInt16LE(images.length, 4);
  let decalage = 6 + 16 * images.length;
  const repertoire = images.map(({ t, data }) => {
    const e = Buffer.alloc(16);
    e[0] = t >= 256 ? 0 : t; e[1] = t >= 256 ? 0 : t;
    e.writeUInt16LE(1, 4); e.writeUInt16LE(32, 6);
    e.writeUInt32LE(data.length, 8); e.writeUInt32LE(decalage, 12);
    decalage += data.length;
    return e;
  });
  return Buffer.concat([entete, ...repertoire, ...images.map((i) => i.data)]);
}

const racine = path.join(__dirname, '..');
fs.writeFileSync(path.join(racine, 'neurodrive.ico'), ico([16, 24, 32, 48, 64, 256]));
fs.mkdirSync(path.join(racine, 'public', 'img'), { recursive: true });
fs.writeFileSync(path.join(racine, 'public', 'img', 'icone.png'), png(dessiner(64), 64));
fs.writeFileSync(path.join(racine, 'public', 'img', 'icone.svg'), `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
  <rect width="64" height="64" rx="14" fill="#12384A"/>
  <path d="M53.1 26.4 A21.8 21.8 0 1 1 37.6 10.9" fill="none" stroke="#20B2AA" stroke-width="5.4" stroke-linecap="round"/>
  <path d="M24.7 22.4 L42.9 32 L24.7 41.6 Z" fill="#fff"/>
</svg>
`);
console.log('  neurodrive.ico, public/img/icone.png et public/img/icone.svg générés.');
