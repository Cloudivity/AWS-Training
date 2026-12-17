'use strict';
/**
 * Paramètres : lecture (sans secret) et mise à jour validée. Les consentements (surveillance des
 * applications, assistant IA, dictée en ligne) sont explicites et désactivés par défaut.
 */
const { err, assert, minutesDe, clone } = require('../core/util');
const { MODES_FOCUS, MODES_COACH, BAREME_DEFAUT, LIBELLES_POINTS } = require('./referentiel');
const ia = require('./ia');

/** Paramètres renvoyés à l'interface : la clé API n'est jamais renvoyée, seulement sa présence. */
function lire(app) {
  const p = clone(app.paramsComplets());
  p.coach.ia.cleEnregistree = !!p.coach.ia.cle;
  p.coach.ia.cle = '';
  p.automatisation.vlcHttp.motDePasseEnregistre = !!p.automatisation.vlcHttp.motDePasse;
  p.automatisation.vlcHttp.motDePasse = '';
  return {
    ...p,
    referentiels: {
      modesFocus: MODES_FOCUS,
      modesCoach: MODES_COACH,
      bareme: BAREME_DEFAUT,
      libellesPoints: LIBELLES_POINTS,
      modelesIA: ia.MODELES,
      iaDisponible: ia.disponible(),
    },
  };
}

const heure = (v, defaut) => (minutesDe(v) !== null ? v : defaut);
const entier = (v, min, max, defaut) => { const n = Math.round(Number(v)); return Number.isFinite(n) ? Math.max(min, Math.min(max, n)) : defaut; };

/** Met à jour une section des paramètres. */
async function modifier(app, section, d) {
  const p = app.params();
  switch (section) {
    case 'profil':
      p.profil.prenom = String(d.prenom || '').trim().slice(0, 40);
      if (d.premierLancement === false) p.premierLancement = false;
      break;
    case 'accueil':
      p.accueil.evaluationAuDemarrage = !!d.evaluationAuDemarrage;
      break;
    case 'coach': {
      if (d.mode !== undefined) { assert(MODES_COACH[d.mode], err.badRequest('Mode de coach inconnu.')); p.coach.mode = d.mode; }
      if (d.voix !== undefined) p.coach.voix = !!d.voix;
      if (d.ia) {
        const cible = p.coach.ia;
        if (d.ia.consentement !== undefined) cible.consentement = !!d.ia.consentement;
        if (d.ia.active !== undefined) {
          assert(!d.ia.active || cible.consentement, err.rule('Donnez d’abord votre consentement explicite à l’envoi de données à l’assistant IA.'));
          cible.active = !!d.ia.active;
        }
        if (!cible.consentement) cible.active = false;
        if (d.ia.modele !== undefined && ia.MODELES.some((m) => m.id === d.ia.modele)) cible.modele = d.ia.modele;
        if (d.ia.cle !== undefined && d.ia.cle !== '') cible.cle = String(d.ia.cle).trim();
        if (d.ia.effacerCle) cible.cle = '';
      }
      break;
    }
    case 'points':
      if (d.actifs !== undefined) p.points.actifs = !!d.actifs;
      if (d.bareme) for (const k of Object.keys(BAREME_DEFAUT)) if (d.bareme[k] !== undefined) p.points.bareme[k] = entier(d.bareme[k], 0, 10000, BAREME_DEFAUT[k]);
      break;
    case 'pomodoro':
      for (const k of Object.keys(MODES_FOCUS)) {
        if (!d[k]) continue;
        p.pomodoro[k] = { travail: entier(d[k].travail, 1, 240, MODES_FOCUS[k].travail), pause: entier(d[k].pause, 0, 60, MODES_FOCUS[k].pause) };
      }
      break;
    case 'rappels': {
      const r = p.rappels;
      if (d.actifs !== undefined) r.actifs = !!d.actifs;
      if (d.sessionPrevue !== undefined) r.sessionPrevue = !!d.sessionPrevue;
      if (d.inactivite) r.inactivite = { active: !!d.inactivite.active, debut: heure(d.inactivite.debut, r.inactivite.debut), fin: heure(d.inactivite.fin, r.inactivite.fin) };
      if (d.distraction) {
        const x = d.distraction;
        if (x.consentement !== undefined) r.distraction.consentement = !!x.consentement;
        if (x.active !== undefined) {
          assert(!x.active || r.distraction.consentement, err.rule('La détection des applications distrayantes nécessite votre consentement explicite.'));
          r.distraction.active = !!x.active;
        }
        if (!r.distraction.consentement) { r.distraction.active = false; r.distraction.titres = false; }
        if (x.titres !== undefined) r.distraction.titres = !!x.titres && r.distraction.consentement;
        if (x.applications !== undefined) r.distraction.applications = (Array.isArray(x.applications) ? x.applications : String(x.applications).split(/[,\n]/)).map((s) => String(s).trim()).filter(Boolean).slice(0, 50);
        if (x.motsCles !== undefined) r.distraction.motsCles = (Array.isArray(x.motsCles) ? x.motsCles : String(x.motsCles).split(/[,\n]/)).map((s) => String(s).trim()).filter(Boolean).slice(0, 50);
      }
      if (d.intervalleMin !== undefined) r.intervalleMin = entier(d.intervalleMin, 5, 600, 45);
      if (d.maxParJour !== undefined) r.maxParJour = entier(d.maxParJour, 0, 30, 4);
      if (d.silence) r.silence = { debut: heure(d.silence.debut, r.silence.debut), fin: heure(d.silence.fin, r.silence.fin) };
      if (d.reportMin !== undefined) r.reportMin = entier(d.reportMin, 5, 240, 20);
      if (d.dureeAffichageSec !== undefined) r.dureeAffichageSec = entier(d.dureeAffichageSec, 10, 600, 90);
      appliquerSurveillance(app);
      app.plateforme.etatRappels(!r.actifs || (r.suspenduJusqu && new Date(r.suspenduJusqu) > app.maintenant()));
      break;
    }
    case 'antiAbandon':
      if (d.actif !== undefined) p.antiAbandon.actif = !!d.actif;
      if (d.seuils !== undefined) {
        const s = (Array.isArray(d.seuils) ? d.seuils : String(d.seuils).split(/[,;\s]+/)).map(Number).filter((x) => Number.isInteger(x) && x > 0 && x <= 365);
        assert(s.length, err.badRequest('Indiquez au moins un seuil en jours.'));
        p.antiAbandon.seuils = [...new Set(s)].sort((a, b) => a - b);
      }
      break;
    case 'dictee':
      if (d.moteur !== undefined) p.dictee.moteur = d.moteur === 'navigateur' ? 'navigateur' : 'windows';
      if (d.consentementEnLigne !== undefined) p.dictee.consentementEnLigne = !!d.consentementEnLigne;
      break;
    case 'automatisation': {
      const a = p.automatisation;
      if (d.modeManuel !== undefined) a.modeManuel = !!d.modeManuel;
      if (d.pauseAutresVlc !== undefined) a.pauseAutresVlc = !!d.pauseAutresVlc;
      if (d.vlcChemin !== undefined) a.vlcChemin = String(d.vlcChemin || '').trim();
      if (d.onenoteDefaut !== undefined) a.onenoteDefaut = String(d.onenoteDefaut || '').trim();
      if (d.vlcHttp) a.vlcHttp = { actif: !!d.vlcHttp.actif, port: entier(d.vlcHttp.port, 1, 65535, 8080), motDePasse: d.vlcHttp.motDePasse !== undefined && d.vlcHttp.motDePasse !== '' ? String(d.vlcHttp.motDePasse) : a.vlcHttp.motDePasse };
      if (d.bureau) a.bureau = { methode: d.bureau.methode === 'commande' ? 'commande' : 'clavier', commande: String(d.bureau.commande || '').trim() };
      break;
    }
    case 'windows': {
      if (d.demarrageAuto !== undefined) {
        const r = await app.plateforme.demarrageAuto(!!d.demarrageAuto);
        if (r.ok) p.windows.demarrageAuto = !!d.demarrageAuto;
        app.store.changed();
        return { ...lire(app), resultat: r };
      }
      break;
    }
    default:
      throw err.badRequest('Section de paramètres inconnue.');
  }
  app.store.changed();
  return lire(app);
}

/** Transmet au compagnon ce qu'il a le droit d'observer (consentement). */
function appliquerSurveillance(app) {
  const r = app.params().rappels;
  const d = r.distraction || {};
  app.plateforme.surveillance({
    inactivite: !!(r.actifs && r.inactivite && r.inactivite.active),
    premierPlan: !!(r.actifs && d.active && d.consentement),
    titres: !!(r.actifs && d.active && d.consentement && d.titres),
    intervalle: 20,
  });
}

module.exports = { lire, modifier, appliquerSurveillance };
