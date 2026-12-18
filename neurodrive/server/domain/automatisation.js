'use strict';
/**
 * SF18 — Automatisation Windows : ouvrir le bureau virtuel et les ressources du formateur,
 * reprendre la vidéo, mettre en pause les autres instances VLC sans relancer celles déjà en
 * pause, ouvrir OneNote, afficher l'objectif et démarrer le chronomètre (bandeau de focus).
 * Chaque étape indique son résultat ; si une intégration est indisponible (ou si le mode manuel
 * est choisi), l'étape devient une consigne à réaliser soi-même.
 */
const fs = require('fs');
const { fmtPosition } = require('../core/util');
const vlc = require('../plateforme/vlc');

function etape(id, libelle, statut, detail, consigne) {
  return { etape: id, libelle, statut, detail: detail || '', consigne: consigne || '' };
}

function instancesExternes(app) {
  const h = (app.params().automatisation || {}).vlcHttp || {};
  return h.actif && h.port ? [{ cle: `http:${h.port}`, port: Number(h.port), motDePasse: h.motDePasse || '', libelle: `VLC (interface web, port ${h.port})` }] : [];
}

/** Met en pause les vidéos VLC en lecture (hors `exclure`) et signale celles qui ne sont pas pilotables. */
async function pauserAutresVideos(app, { exclure = null } = {}) {
  const pf = app.plateforme;
  const resultats = await vlc.pauserAutres(pf.vlc, { exclure, supplementaires: instancesExternes(app) });
  let nonPilotables = 0;
  try {
    const pids = await pf.processusVlc();
    const connus = new Set(pf.vlc.liste().map((i) => i.pid));
    nonPilotables = pids.filter((p) => !connus.has(p)).length - instancesExternes(app).length;
  } catch { nonPilotables = 0; }
  const misesEnPause = resultats.filter((r) => r.action === 'mise en pause').length;
  const inchangees = resultats.filter((r) => r.action === 'inchangée').length;
  const parts = [];
  if (misesEnPause) parts.push(`${misesEnPause} vidéo(s) mise(s) en pause`);
  if (inchangees) parts.push(`${inchangees} déjà en pause ou arrêtée(s), laissée(s) telle(s) quelle(s)`);
  if (!parts.length) parts.push('aucune autre vidéo pilotée en cours');
  return {
    resultats,
    nonPilotables: Math.max(0, nonPilotables),
    etape: etape('vlc', 'Mettre en pause les autres vidéos', 'ok', parts.join(' ; '), nonPilotables > 0 ? `${nonPilotables} fenêtre(s) VLC ouverte(s) hors NeuroDrive : mettez-les en pause vous-même si elles jouent.` : ''),
  };
}

/** Reprend la vidéo du chapitre : instance existante relancée, ou nouvelle instance à la bonne position. */
async function reprendreVideo(app, activite) {
  const pf = app.plateforme;
  const a = app.params().automatisation || {};
  const pos = activite.positionSec || 0;
  const reprise = pos ? ` à ${fmtPosition(pos)}` : '';
  if (activite.fichierVideo) {
    const existante = pf.vlc.parChapitre(activite.chapitreId);
    if (existante) {
      try {
        await vlc.reprendre(existante);
        return etape('video', 'Reprendre la vidéo', 'ok', 'lecture reprise dans la fenêtre VLC déjà ouverte');
      } catch { pf.vlc.retirer(existante.cle); }
    }
    const r = await pf.lancerVlc({ chemin: a.vlcChemin, fichier: activite.fichierVideo, positionSec: pos, chapitreId: activite.chapitreId, libelle: activite.titre });
    return r.ok
      ? etape('video', 'Reprendre la vidéo', 'ok', `${r.detail}${reprise}`)
      : etape('video', 'Reprendre la vidéo', 'manuel', r.detail, `Ouvrez la vidéo « ${activite.titre} »${reprise}.`);
  }
  const libelle = activite.labId ? 'Ouvrir le lab' : 'Ouvrir le cours';
  if (activite.lien) {
    const r = await pf.ouvrir(activite.lien);
    return r.ok
      ? etape('video', libelle, 'ok', `${activite.lien}`, pos ? `Reprenez la lecture${reprise}.` : '')
      : etape('video', libelle, 'manuel', r.detail, `Ouvrez ${activite.lien}${reprise}.`);
  }
  if (activite.labId) return etape('video', libelle, 'ignore', 'aucun lien renseigné pour ce lab', `Ouvrez l’énoncé du lab « ${activite.titre} ».`);
  return etape('video', 'Reprendre la vidéo', 'ignore', 'aucune vidéo ni lien renseigné pour ce chapitre', `Retrouvez « ${activite.titre} »${reprise}.`);
}

/** Source des réglages d'ouverture (bureau virtuel, ressources, OneNote) : le lab, sinon la formation. */
function source(app, activite) {
  if (activite.labId) return app.store.get('labs', activite.labId);
  return activite.formationId ? app.store.get('formations', activite.formationId) : null;
}

/** Déroule toutes les étapes d'ouverture d'une session pour une activité du catalogue ou un lab. */
async function preparerSession(app, activite) {
  const a = app.params().automatisation || {};
  const f = source(app, activite);
  const pf = app.plateforme;
  const etapes = [];
  const manuel = !!a.modeManuel;
  const reprise = activite.positionSec ? ` (reprise à ${fmtPosition(activite.positionSec)})` : '';

  if (manuel) {
    if (f && f.bureauVirtuel) etapes.push(etape('bureau', 'Bureau virtuel', 'manuel', '', `Passez sur le bureau ${f.bureauVirtuel.nom ? `« ${f.bureauVirtuel.nom} »` : `n° ${f.bureauVirtuel.numero}`} (Ctrl + Windows + flèches).`));
    if (a.pauseAutresVlc) etapes.push(etape('vlc', 'Autres vidéos', 'manuel', '', 'Mettez en pause les autres vidéos en cours (sans relancer celles déjà en pause).'));
    for (const r of (f && f.ressources) || []) if (r.auto) etapes.push(etape('ressource', r.libelle, 'manuel', r.cible, `Ouvrez ${r.libelle}.`));
    etapes.push(etape('video', activite.labId ? 'Lab' : 'Vidéo', 'manuel', activite.lien || activite.fichierVideo || '', activite.labId ? `Ouvrez le lab « ${activite.titre} ».` : `Lancez « ${activite.titre} »${reprise}.`));
    if ((f && f.onenote) || a.onenoteDefaut) etapes.push(etape('onenote', 'OneNote', 'manuel', (f && f.onenote) || a.onenoteDefaut, 'Ouvrez votre carnet OneNote.'));
    etapes.push(etape('objectif', 'Objectif et chronomètre', 'ok', 'affichés dans NeuroDrive'));
    return { mode: 'manuel', etapes };
  }

  // 1. Bureau virtuel du formateur
  if (f && f.bureauVirtuel && (f.bureauVirtuel.numero || f.bureauVirtuel.nom)) {
    const r = await pf.basculerBureau(f.bureauVirtuel, a.bureau || {});
    const nomBureau = f.bureauVirtuel.nom ? `« ${f.bureauVirtuel.nom} »` : `n° ${f.bureauVirtuel.numero}`;
    etapes.push(r.ok ? etape('bureau', 'Bureau virtuel', 'ok', `bureau ${nomBureau} affiché`) : etape('bureau', 'Bureau virtuel', 'manuel', r.detail, `Passez sur le bureau ${nomBureau} (Ctrl + Windows + flèches).`));
  }
  // 2. Autres vidéos VLC : pause forcée des seules vidéos en lecture
  if (a.pauseAutresVlc !== false) {
    const existante = activite.chapitreId ? pf.vlc.parChapitre(activite.chapitreId) : null;
    etapes.push((await pauserAutresVideos(app, { exclure: existante ? existante.cle : null })).etape);
  }
  // 3. Ressources du formateur
  for (const r of (f && f.ressources) || []) {
    if (!r.auto) continue;
    const res = await pf.ouvrir(r.cible);
    etapes.push(res.ok ? etape('ressource', r.libelle, 'ok', r.cible) : etape('ressource', r.libelle, 'manuel', res.detail, `Ouvrez ${r.libelle} : ${r.cible}`));
  }
  // 4. Vidéo ou page du chapitre, à la position enregistrée
  etapes.push(await reprendreVideo(app, activite));
  // 5. OneNote
  const onenote = (f && f.onenote) || a.onenoteDefaut || '';
  if (onenote) {
    const r = await pf.ouvrir(onenote);
    etapes.push(r.ok ? etape('onenote', 'OneNote', 'ok', 'carnet ouvert') : etape('onenote', 'OneNote', 'manuel', r.detail, 'Ouvrez votre carnet OneNote.'));
  }
  // 6. Objectif affiché, chronomètre démarré (bandeau de focus Windows ou écran Focus)
  const compagnon = pf.etat().compagnon;
  etapes.push(etape('objectif', 'Objectif et chronomètre', 'ok', compagnon === 'actif' ? 'bandeau de focus affiché au premier plan' : 'affichés dans l’écran Focus'));
  app.technique(`Automatisation : ${etapes.map((e) => `${e.etape}=${e.statut}`).join(', ')}`);
  return { mode: 'auto', etapes };
}

/** Position actuelle de la vidéo VLC d'un chapitre (null si inconnue). */
async function lirePositionVideo(app, chapitreId) {
  const inst = app.plateforme.vlc.parChapitre(chapitreId);
  if (!inst) return null;
  try {
    const s = await vlc.statut(inst);
    return s.position > 0 ? s.position : null;
  } catch {
    app.plateforme.vlc.retirer(inst.cle);
    return null;
  }
}

/** Ouvre la plateforme du formateur (micro-action SF04). */
async function ouvrirPlateforme(app, activite) {
  const f = source(app, activite);
  const cible = (f && (f.url || ((f.ressources || [])[0] || {}).cible)) || activite.lien;
  if (!cible) return etape('plateforme', 'Plateforme', 'manuel', 'aucune adresse renseignée', `Ouvrez ${activite.plateforme || activite.formation}.`);
  const r = await app.plateforme.ouvrir(cible);
  return r.ok ? etape('plateforme', 'Plateforme', 'ok', cible) : etape('plateforme', 'Plateforme', 'manuel', r.detail, `Ouvrez ${cible}.`);
}

/** Lance la vidéo du chapitre (micro-action SF04) en mettant d'abord les autres en pause. */
async function lancerVideo(app, activite) {
  if ((app.params().automatisation || {}).pauseAutresVlc !== false) await pauserAutresVideos(app, { exclure: (app.plateforme.vlc.parChapitre(activite.chapitreId) || {}).cle || null });
  return reprendreVideo(app, activite);
}

/** Diagnostic des intégrations (Paramètres › Automatisation). */
async function diagnostic(app) {
  const pf = app.plateforme;
  const a = app.params().automatisation || {};
  const e = pf.etat();
  const vlcChemin = await pf.trouverVlc(a.vlcChemin);
  const lignes = [
    { integration: 'Compagnon Windows (zone de notification, messages flottants, bandeau)', ok: e.compagnon === 'actif', detail: e.detail || e.compagnon },
    { integration: 'VLC', ok: !!vlcChemin, detail: vlcChemin || (pf.nom === 'windows' ? 'non trouvé : indiquez le chemin de vlc.exe' : 'Windows uniquement') },
    { integration: 'Instances VLC pilotées par NeuroDrive', ok: true, detail: `${pf.vlc.liste().length} instance(s)` },
    { integration: 'Bureaux virtuels', ok: pf.nom === 'windows', detail: a.bureau && a.bureau.methode === 'commande' ? 'commande personnalisée' : 'raccourcis Ctrl + Windows + flèches' },
    { integration: 'OneNote', ok: !!a.onenoteDefaut || [...app.store.all('formations'), ...app.store.all('labs')].some((f) => f.onenote), detail: a.onenoteDefaut ? 'lien par défaut renseigné' : 'aucun lien OneNote renseigné' },
    { integration: 'Mode manuel', ok: true, detail: a.modeManuel ? 'activé : aucune action automatique' : 'désactivé' },
  ];
  if (a.vlcChemin && !fs.existsSync(a.vlcChemin) && pf.nom === 'windows') lignes[1].detail = `chemin indiqué introuvable : ${a.vlcChemin}`;
  return { plateforme: pf.nom, lignes };
}

module.exports = { preparerSession, pauserAutresVideos, reprendreVideo, lirePositionVideo, ouvrirPlateforme, lancerVideo, diagnostic };
