'use strict';
/**
 * Persistance du dépôt :
 *  - « chiffre » (défaut) : data/neurodrive.dat, JSON chiffré AES-256-GCM (clé protégée par DPAPI sous Windows) ;
 *  - « clair »   : data/neurodrive.json, utile pour le développement ;
 *  - « memoire » : rien n'est écrit.
 * Écriture atomique (fichier temporaire puis renommage) et copie .bak de la version précédente.
 */
const fs = require('fs');
const path = require('path');
const { chiffrer, dechiffrer } = require('../core/chiffrement');

class DonneesIllisibles extends Error {}

function ecrireAtomique(fichier, contenu) {
  const tmp = `${fichier}.tmp`;
  fs.writeFileSync(tmp, contenu);
  if (fs.existsSync(fichier)) fs.copyFileSync(fichier, `${fichier}.bak`);
  fs.renameSync(tmp, fichier);
}

function createPersistence(kind, { dossier, cle }) {
  if (kind === 'memoire') return { kind, file: null, load: () => null, save: () => {} };
  if (kind === 'clair') {
    const file = path.join(dossier, 'neurodrive.json');
    return {
      kind, file,
      load() {
        if (!fs.existsSync(file)) return null;
        try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch (e) { throw new DonneesIllisibles(e.message); }
      },
      save(snap) { ecrireAtomique(file, JSON.stringify(snap, null, 1)); },
    };
  }
  if (kind !== 'chiffre') throw new Error(`Stockage inconnu « ${kind} » : utilisez chiffre, clair ou memoire.`);
  const file = path.join(dossier, 'neurodrive.dat');
  return {
    kind, file,
    load() {
      if (!fs.existsSync(file)) return null;
      try {
        const enveloppe = JSON.parse(fs.readFileSync(file, 'utf8'));
        return JSON.parse(dechiffrer(enveloppe, cle).toString('utf8'));
      } catch (e) {
        throw new DonneesIllisibles(e.message);
      }
    },
    save(snap) { ecrireAtomique(file, JSON.stringify(chiffrer(Buffer.from(JSON.stringify(snap), 'utf8'), cle))); },
  };
}

module.exports = { createPersistence, DonneesIllisibles };
