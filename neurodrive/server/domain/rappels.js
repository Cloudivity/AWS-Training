'use strict';
/**
 * SF10 — Messages flottants (Windows) : lors d'une session prévue, d'une inactivité ou de
 * l'ouverture d'une application distrayante (avec consentement). Actions : commencer cinq
 * minutes, reporter, ignorer. Fréquence, horaires silencieux et désactivation configurables.
 *
 * SF17 — Anti-abandon : après une interruption, rappel discret, micro-session, analyse des
 * obstacles puis révision du planning, selon des seuils configurables (1, 2, 3, 5, 7, 14 jours).
 * Tout est suspendu pendant les congés ou pauses choisies.
 */
const { id: nouvelId, isoDate, diffDays, minutesDe, dansPlage, normalize, err, assert, pad } = require('../core/util');
const coach = require('./coach');
const planning = require('./planning');
const catalogue = require('./catalogue');

const ETAPES_ABANDON = ['rappel', 'micro', 'microObstacle', 'obstacles', 'planning', 'plan'];
const BOUTONS = [
  { id: 'commencer', libelle: 'Commencer 5 min' },
  { id: 'reporter', libelle: 'Reporter' },
  { id: 'ignorer', libelle: 'Ignorer' },
];
const INTERVALLE_DISTRACTION_MIN = 10;

function etatInterne(app) {
  let e = app.store.singleton('etatRappels');
  const jour = app.aujourdhui();
  if (!e) e = app.store.setSingleton('etatRappels', { jour, ignores: {}, reportes: {}, antiAbandonNotifie: null });
  if (e.jour !== jour) { e.jour = jour; e.ignores = {}; }
  e.reportes = e.reportes || {};
  return e;
}

function minutesMaintenant(d) {
  return d.getHours() * 60 + d.getMinutes();
}

/** Les messages automatiques sont-ils autorisés maintenant ? (désactivation, suspension, congés, silence) */
function autorisation(app, maintenant = app.maintenant()) {
  const r = app.params().rappels;
  if (!r.actifs) return { actif: false, raison: 'Messages désactivés dans les paramètres.' };
  if (r.suspenduJusqu && new Date(r.suspenduJusqu) > maintenant) return { actif: false, raison: `Messages suspendus jusqu’à ${pad(new Date(r.suspenduJusqu).getHours())}:${pad(new Date(r.suspenduJusqu).getMinutes())}.` };
  const pause = planning.enPause(app, isoDate(maintenant));
  if (pause) return { actif: false, raison: `Pause en cours (${pause.motif}) jusqu’au ${pause.fin}.` };
  if (r.silence && dansPlage(minutesMaintenant(maintenant), r.silence.debut, r.silence.fin)) return { actif: false, raison: `Horaires silencieux (${r.silence.debut} – ${r.silence.fin}).` };
  return { actif: true, raison: null };
}

function messagesDuJour(app) {
  const j = app.aujourdhui();
  return app.store.all('messages').filter((m) => isoDate(m.date) === j && m.declencheur !== 'rappel');
}

function dernierMessage(app) {
  const l = app.store.all('messages');
  return l.length ? l[l.length - 1] : null;
}

/** SF17 : état de reprise après une interruption (null si rien à proposer). */
function etatReprise(app) {
  const p = app.params();
  if (!p.antiAbandon || !p.antiAbandon.actif) return null;
  const aujourd = app.aujourdhui();
  if (planning.enPause(app, aujourd)) return null;
  const sessions = app.store.all('sessions').filter((s) => s.etat === 'terminee').sort((a, b) => String(a.debut).localeCompare(String(b.debut)));
  const derniere = sessions.length ? isoDate(sessions[sessions.length - 1].debut) : (p.installeLe ? isoDate(p.installeLe) : aujourd);
  // Une pause terminée remet le compteur à sa date de fin.
  const finPause = (p.pauses || []).filter((x) => x.fin < aujourd && x.fin >= derniere).map((x) => x.fin).sort().pop();
  const reference = finPause && finPause > derniere ? finPause : derniere;
  const jours = diffDays(reference, aujourd);
  const seuils = (p.antiAbandon.seuils || []).map(Number).filter((x) => x > 0).sort((a, b) => a - b);
  let index = -1;
  seuils.forEach((s, i) => { if (jours >= s) index = i; });
  if (index < 0) return null;
  const etape = ETAPES_ABANDON[Math.min(index, ETAPES_ABANDON.length - 1)];
  const actions = [];
  if (['micro', 'microObstacle', 'obstacles', 'plan'].includes(etape)) actions.push({ id: 'micro', libelle: 'Faire 5 minutes maintenant', type: 'session', mode: 'activation' });
  if (['microObstacle', 'obstacles', 'plan'].includes(etape)) actions.push({ id: 'obstacle', libelle: 'Dire ce qui bloque', type: 'obstacle' });
  if (['planning', 'plan'].includes(etape)) actions.push({ id: 'alleger', libelle: 'Alléger le planning une semaine', type: 'alleger' });
  actions.push({ id: 'pause', libelle: 'Je fais une pause choisie', type: 'pause' });
  return { jours, seuil: seuils[index], reference, etape, texte: coach.antiAbandon(etape), actions, sessionsPassees: sessions.length };
}

function correspondDistraction(cfg, activite) {
  if (!activite) return null;
  const proc = normalize(activite.processus || '').replace(/\.exe$/, '');
  if (proc && (cfg.applications || []).some((a) => normalize(a).replace(/\.exe$/, '') === proc)) return activite.processus;
  if (cfg.titres && activite.titre) {
    const t = normalize(activite.titre);
    const mot = (cfg.motsCles || []).find((m) => m && t.includes(normalize(m)));
    if (mot) return mot;
  }
  return null;
}

/**
 * Cherche le message à afficher maintenant. `activite` : dernière observation du compagnon Windows
 * ({ inactifSec, processus, titre }) ou null si indisponible.
 */
function evaluer(app, activite = null) {
  const maintenant = app.maintenant();
  const r = app.params().rappels;
  const e = etatInterne(app);
  const auto = autorisation(app, maintenant);
  const minutes = minutesMaintenant(maintenant);
  const focus = require('./focus').active(app);
  const prevu = planning.jourPlanifie(app, app.aujourdhui());
  const fait = planning.realise(app, app.aujourdhui());
  const reporte = (cle) => e.reportes[cle] && new Date(e.reportes[cle]) > maintenant;
  const candidats = [];

  if (!auto.actif) return null;
  // Rappels personnels (créés par l'utilisateur) : hors limites de fréquence, mais jamais en horaires silencieux.
  for (const rp of app.store.all('rappels')) {
    if (rp.fait || rp.notifie || new Date(rp.quand) > maintenant) continue;
    candidats.push({ declencheur: 'rappel', cle: `rappel:${rp.id}`, rappelId: rp.id, titre: 'Rappel', texte: rp.texte });
  }

  const total = messagesDuJour(app).length;
  const dernier = dernierMessage(app);
  const depuisDernier = dernier ? (maintenant - new Date(dernier.date)) / 60000 : Infinity;
  const libreFrequence = total < (r.maxParJour || 4) && depuisDernier >= (r.intervalleMin || 45);

  // 1. Session prévue
  if (r.sessionPrevue && !focus && prevu.heure && !prevu.repos && fait.sessions === 0 && !e.ignores.sessionPrevue && !reporte('sessionPrevue')) {
    const h = minutesDe(prevu.heure);
    if (minutes >= h && minutes < h + 90 && (libreFrequence || e.reportes.sessionPrevue)) {
      candidats.push({ declencheur: 'sessionPrevue', cle: `sessionPrevue:${app.aujourdhui()}`, titre: `Session prévue — ${prevu.typeLibelle}`, texte: coach.message(app, 'flottantSession').texte });
    }
  }
  // 2. Application distrayante (consentement explicite requis)
  const d = r.distraction || {};
  if (d.active && d.consentement && activite && !e.ignores.distraction && !reporte('distraction')) {
    const motif = correspondDistraction(d, activite);
    const h = minutesDe(prevu.heure);
    const dansCreneau = !prevu.repos && h !== null && minutes >= h && minutes <= h + prevu.dureeMin + 30;
    const recent = app.store.all('messages').some((m) => m.declencheur === 'distraction' && (maintenant - new Date(m.date)) / 60000 < INTERVALLE_DISTRACTION_MIN);
    if (motif && ((focus && focus.etat === 'travail') || dansCreneau) && !recent && total < (r.maxParJour || 4)) {
      candidats.push({ declencheur: 'distraction', cle: `distraction:${maintenant.toISOString().slice(0, 16)}`, titre: 'Retour au créneau prévu ?', texte: coach.message(app, 'flottantDistraction').texte, motif });
    }
  }
  // 3. Anti-abandon : une seule fois par seuil atteint depuis la dernière session
  const rep = etatReprise(app);
  const dejaNotifie = rep && e.antiAbandonNotifie && e.antiAbandonNotifie.seuil === rep.seuil && e.antiAbandonNotifie.reference === rep.reference;
  if (rep && !focus && libreFrequence && !dejaNotifie && !reporte('antiAbandon') && !e.ignores.antiAbandon) {
    candidats.push({ declencheur: 'antiAbandon', cle: `antiAbandon:${rep.reference}:${rep.seuil}`, titre: rep.jours > 1 ? `${rep.jours} jours sans session` : 'Un petit signe', texte: rep.texte, seuil: rep.seuil, reference: rep.reference });
  }
  // 4. Inactivité : pas de session aujourd'hui pendant la plage choisie, personne présente au poste
  const ina = r.inactivite || {};
  if (ina.active && !focus && fait.sessions === 0 && !prevu.pause && !e.ignores.inactivite && !reporte('inactivite') && libreFrequence && dansPlage(minutes, ina.debut, ina.fin)) {
    const present = !activite || activite.inactifSec === undefined || activite.inactifSec < 180;
    if (present) candidats.push({ declencheur: 'inactivite', cle: `inactivite:${app.aujourdhui()}`, titre: 'Cinq minutes aujourd’hui ?', texte: coach.message(app, 'flottantInactivite').texte });
  }
  const dejaAffiches = new Set(app.store.all('messages').map((m) => m.cle));
  return candidats.find((c) => !dejaAffiches.has(c.cle)) || null;
}

/** Enregistre et diffuse un message (fenêtre flottante Windows + affichage dans l'application). */
function afficher(app, c) {
  const r = app.params().rappels;
  const e = etatInterne(app);
  const m = app.store.insert('messages', {
    id: nouvelId('msg_'),
    date: app.maintenant().toISOString(),
    declencheur: c.declencheur,
    cle: c.cle,
    titre: c.titre,
    texte: c.texte,
    rappelId: c.rappelId || null,
    motif: c.motif || null,
    reponse: null,
    reponduLe: null,
  });
  if (c.rappelId) { const rp = app.store.get('rappels', c.rappelId); if (rp) rp.notifie = true; }
  if (c.declencheur === 'antiAbandon') e.antiAbandonNotifie = { seuil: c.seuil, reference: c.reference };
  if (e.reportes[c.declencheur]) delete e.reportes[c.declencheur];
  app.store.changed();
  app.plateforme.afficherMessage({ id: m.id, titre: m.titre, texte: m.texte, boutons: BOUTONS, duree: r.dureeAffichageSec || 90, voix: !!(app.params().coach || {}).voix });
  return m;
}

/** Évalue et affiche si nécessaire (appelé par la boucle de l'application). */
function verifier(app, activite) {
  const c = evaluer(app, activite);
  return c ? afficher(app, c) : null;
}

/** Réponse à un message : commencer 5 minutes, reporter, ignorer (ou expiration sans réponse). */
async function repondre(app, id, bouton) {
  const m = app.store.get('messages', id);
  assert(m, err.notFound('Message introuvable.'));
  assert(['commencer', 'reporter', 'ignorer', 'expire'].includes(bouton), err.badRequest('Réponse inconnue.'));
  if (m.reponse) return { message: m, deja: true };
  const e = etatInterne(app);
  const r = app.params().rappels;
  m.reponse = bouton;
  m.reponduLe = app.maintenant().toISOString();
  let session = null;
  if (bouton === 'reporter') {
    const quand = new Date(app.maintenant().getTime() + (r.reportMin || 20) * 60000);
    if (m.rappelId) require('./journal').creerRappel(app, { quand: quand.toISOString(), texte: m.texte });
    else e.reportes[m.declencheur] = quand.toISOString();
    // La clé du message reporté est libérée pour pouvoir le proposer à nouveau.
    m.cle = `${m.cle}:reporte:${m.id}`;
  } else if (bouton === 'ignorer') {
    if (m.declencheur !== 'rappel') e.ignores[m.declencheur] = true;
  } else if (bouton === 'commencer') {
    const focus = require('./focus');
    if (!focus.active(app)) session = await focus.demarrer(app, { mode: 'activation', origine: 'flottant', messageId: m.id });
  }
  if (m.rappelId && bouton !== 'reporter') { const rp = app.store.get('rappels', m.rappelId); if (rp) rp.fait = true; }
  app.plateforme.fermerMessage(m.id);
  app.store.changed();
  return { message: m, session };
}

function enAttente(app) {
  const limite = app.maintenant().getTime() - 15 * 60000;
  return app.store.all('messages').filter((m) => !m.reponse && new Date(m.date).getTime() > limite);
}

/** Suspension rapide depuis la zone de notification (1 h par défaut) ou reprise. */
function suspendre(app, minutes) {
  const r = app.params().rappels;
  r.suspenduJusqu = minutes ? new Date(app.maintenant().getTime() + minutes * 60000).toISOString() : null;
  app.store.changed();
  return r.suspenduJusqu;
}

function statistiques(app) {
  const l = app.store.all('messages');
  const par = (k) => l.filter((m) => m.reponse === k).length;
  return { total: l.length, commencer: par('commencer'), reporter: par('reporter'), ignorer: par('ignorer'), sansReponse: par('expire') + l.filter((m) => !m.reponse).length, derniers: l.slice(-15).reverse() };
}

function prochaineActiviteTexte(app) {
  const a = catalogue.prochaineActivite(app);
  return a ? a.titre : null;
}

module.exports = { autorisation, etatReprise, evaluer, afficher, verifier, repondre, enAttente, suspendre, statistiques, correspondDistraction, prochaineActiviteTexte, BOUTONS };
