'use strict';
/**
 * Contexte applicatif partagé par les services métier : dépôt, horloge, plateforme,
 * paramètres et journal technique.
 */
const { isoDate, fusion, id: nouvelId } = require('../core/util');
const { MODES_FOCUS, BAREME_DEFAUT } = require('./referentiel');

const PARAMETRES_DEFAUT = {
  profil: { prenom: '' },
  premierLancement: true,
  accueil: { evaluationAuDemarrage: true },
  coach: {
    mode: 'bienveillant',
    voix: false,
    ia: { active: false, consentement: false, cle: '', modele: 'claude-opus-5-5' },
  },
  points: { actifs: true, bareme: { ...BAREME_DEFAUT } },
  pomodoro: Object.fromEntries(Object.entries(MODES_FOCUS).map(([k, m]) => [k, { travail: m.travail, pause: m.pause }])),
  rappels: {
    actifs: true,
    sessionPrevue: true,
    inactivite: { active: true, debut: '18:00', fin: '21:30' },
    distraction: { active: false, consentement: false, applications: ['steam', 'epicgameslauncher', 'battle.net', 'netflix', 'disneyplus'], titres: false, motsCles: ['YouTube', 'Netflix', 'Twitch'] },
    intervalleMin: 45,
    maxParJour: 4,
    silence: { debut: '22:00', fin: '08:00' },
    reportMin: 20,
    dureeAffichageSec: 90,
    suspenduJusqu: null,
  },
  antiAbandon: { actif: true, seuils: [1, 2, 3, 5, 7, 14] },
  pauses: [],
  planning: {
    modele: [
      { jour: 1, type: 'formation', dureeMin: 30, heure: '19:00', repos: false },
      { jour: 2, type: 'revision', dureeMin: 15, heure: '19:00', repos: false },
      { jour: 3, type: 'approfondie', dureeMin: 45, heure: '19:00', repos: false },
      { jour: 4, type: 'quiz', dureeMin: 15, heure: '19:00', repos: false },
      { jour: 5, type: 'laboratoire', dureeMin: 45, heure: '18:30', repos: false },
      { jour: 6, type: 'formationLabo', dureeMin: 90, heure: '10:00', repos: false },
      { jour: 0, type: 'bilan', dureeMin: 30, heure: '17:00', repos: false },
    ],
    contraintes: [],
    exceptions: {},
  },
  dictee: { moteur: 'windows', consentementEnLigne: false },
  automatisation: {
    modeManuel: false,
    pauseAutresVlc: true,
    vlcChemin: '',
    vlcHttp: { actif: false, port: 8080, motDePasse: '' },
    onenoteDefaut: '',
    bureau: { methode: 'clavier', commande: '' },
  },
  windows: { demarrageAuto: false },
};

class App {
  constructor({ store, plateforme, horloge, config = {} }) {
    this.store = store;
    this.plateforme = plateforme;
    this.horloge = horloge || null;
    this.config = config;
    this.alertes = [];
  }

  maintenant() { return this.horloge ? new Date(this.horloge().getTime()) : new Date(); }

  aujourdhui() { return isoDate(this.maintenant()); }

  params() {
    let p = this.store.singleton('parametres');
    if (!p) p = this.store.setSingleton('parametres', fusion(PARAMETRES_DEFAUT, {}));
    return p;
  }

  /** Paramètres complétés par les valeurs par défaut (nouvelles options d'une mise à jour). */
  paramsComplets() {
    const p = fusion(PARAMETRES_DEFAUT, this.store.singleton('parametres') || {});
    this.store.data.$parametres = p;
    return p;
  }

  journaliser(type, texte, extra = {}) {
    return this.store.insert('journal', { id: nouvelId('jou_'), date: this.maintenant().toISOString(), type, texte, ...extra });
  }

  technique(texte) {
    const l = this.store.coll('technique');
    l.push({ date: this.maintenant().toISOString(), texte });
    if (l.length > 300) l.splice(0, l.length - 300);
  }
}

module.exports = { App, PARAMETRES_DEFAUT };
