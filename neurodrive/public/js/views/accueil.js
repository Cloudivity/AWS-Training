// Accueil (une seule priorité, deux actions centrales), évaluation facultative et premier lancement.
import { ref, reactive, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, aller, etat, fmt, parler, toast } from '../lib.js';
import { Icone, Jauge } from '../composants.js';
import { demarrerSession, executerAction, pauseChoisie } from '../actions.js';

/* ------------------------------------------------ SF03 : évaluation facultative */
const EvaluationDisponibilite = {
  components: { Icone },
  props: { modeConseille: String },
  emits: ['fermer'],
  setup(props, { emit }) {
    const r = reactive({ energie: null, motivation: null, concentration: null, temps: null });
    const proposition = ref(null);
    const enCours = ref(false);
    const curseurs = [
      { cle: 'energie', libelle: 'Énergie' },
      { cle: 'motivation', libelle: 'Motivation' },
      { cle: 'concentration', libelle: 'Concentration' },
    ];
    const toucher = (cle, e) => { r[cle] = Number(e.target.value); };
    async function passer() {
      enCours.value = true;
      const p = await agir(() => post('/api/checkin/passer'));
      if (p) await demarrerSession({ mode: props.modeConseille || 'classique', origine: 'accueil', checkinId: p.checkinId });
      enCours.value = false;
      emit('fermer');
    }
    async function proposer() {
      proposition.value = await agir(() => post('/api/checkin', { ...r }));
    }
    async function lancer(mode) {
      const p = proposition.value;
      enCours.value = true;
      await demarrerSession({ mode, origine: 'accueil', checkinId: p.checkinId, revision: p.revision ? 'Révision espacée des cartes' : undefined });
      enCours.value = false;
      emit('fermer');
    }
    const renseigne = computed(() => r.energie !== null || r.motivation !== null || r.concentration !== null || r.temps !== null);
    return { r, curseurs, toucher, passer, proposer, lancer, proposition, renseigne, enCours, emit };
  },
  template: `
  <div class="voile" @mousedown.self="emit('fermer')">
    <div class="dialogue" role="dialog" aria-modal="true" aria-label="Comment vous sentez-vous ?">
      <div class="dialogue-tete"><div><h2>Où en êtes-vous maintenant ?</h2><div class="doux petit">Facultatif : passez directement si vous préférez.</div></div><button class="fermer" @click="emit('fermer')" aria-label="Fermer">×</button></div>
      <div class="dialogue-corps" v-if="!proposition">
        <div v-for="c in curseurs" :key="c.cle" style="margin-bottom:12px">
          <div class="ligne entre petit"><span>{{ c.libelle }}</span><span class="chiffre" :class="r[c.cle] === null ? 'tres-doux' : 'gras'">{{ r[c.cle] === null ? 'non renseigné' : r[c.cle] + ' / 10' }}</span></div>
          <input type="range" min="0" max="10" step="1" :value="r[c.cle] === null ? 5 : r[c.cle]" @input="toucher(c.cle, $event)" :aria-label="c.libelle">
        </div>
        <div class="petit doux" style="margin-bottom:6px">Temps disponible</div>
        <div class="choix"><button v-for="t in [5, 15, 30, 60]" :key="t" class="puce" :class="{actif: r.temps === t}" @click="r.temps = r.temps === t ? null : t">{{ t }} min</button></div>
      </div>
      <div class="dialogue-corps" v-else>
        <div class="bandeau-info"><div class="gras">{{ proposition.titre }}</div><div>{{ proposition.texte }}</div></div>
        <p v-if="proposition.activite" class="petit doux" style="margin-top:10px">Activité : {{ proposition.activite.titre }} — {{ proposition.activite.formation }}</p>
      </div>
      <div class="dialogue-pied">
        <template v-if="!proposition">
          <button class="btn" :disabled="enCours" @click="passer">Passer et commencer</button>
          <button class="btn principal" :disabled="!renseigne || enCours" @click="proposer">Voir ma proposition</button>
        </template>
        <template v-else-if="proposition.type === 'repos'">
          <button class="btn" @click="emit('fermer')">Me reposer, sans culpabilité</button>
          <button class="btn principal" :disabled="enCours" @click="lancer('activation')">Plutôt 5 minutes</button>
        </template>
        <template v-else>
          <button class="btn" @click="proposition = null">Modifier</button>
          <button class="btn principal" :disabled="enCours" @click="lancer(proposition.mode)">Commencer</button>
        </template>
      </div>
    </div>
  </div>`,
};

/* ------------------------------------------------------ Premier lancement */
const Bienvenue = {
  emits: ['fait'],
  setup(_, { emit }) {
    const prenom = ref('');
    const donnees = ref('exemple');
    const evaluation = ref(true);
    const enCours = ref(false);
    const options = [
      { id: 'exemple', titre: 'Partir de l’exemple AWS Solutions Architect Professional', texte: 'Catalogue type (Maarek, Cantrill, Neal Davis, Whizlabs…), objectifs et cartes de révision à adapter. Aucun historique.' },
      { id: 'demo', titre: 'Explorer avec cinq semaines de démonstration', texte: 'Le même exemple avec un historique fictif, pour voir les progrès et l’analyse. Réinitialisable à tout moment.' },
      { id: 'vierge', titre: 'Partir d’une page blanche', texte: 'Vous saisissez vous-même objectifs et formations.' },
    ];
    async function commencer() {
      enCours.value = true;
      const r = await agir(() => post('/api/bienvenue', { prenom: prenom.value, donnees: donnees.value }));
      if (r) {
        await agir(() => put('/api/parametres/accueil', { evaluationAuDemarrage: evaluation.value }));
        emit('fait');
      }
      enCours.value = false;
    }
    return { prenom, donnees, evaluation, options, commencer, enCours };
  },
  template: `
  <div class="etroit">
    <div class="carte" style="padding:30px 32px">
      <div class="ligne" style="gap:14px; margin-bottom:10px"><img src="/img/icone.svg" alt="" width="48" height="48"><div><h1 style="margin:0">Bienvenue dans NeuroDrive</h1><div class="doux">Un assistant pour commencer, reprendre et persévérer, sans culpabilité.</div></div></div>
      <hr class="separateur">
      <label class="champ"><span>Votre prénom (facultatif)</span><input type="text" v-model="prenom" maxlength="40" autofocus></label>
      <div class="petit doux" style="margin-bottom:6px">Pour démarrer</div>
      <div class="pile">
        <label v-for="o in options" :key="o.id" class="case carte" style="margin:0; padding:12px 14px; box-shadow:none" :style="donnees === o.id ? 'border-color:#0f7c7e' : ''">
          <input type="radio" name="donnees" :value="o.id" v-model="donnees"><span><span class="gras">{{ o.titre }}</span><div class="petit doux">{{ o.texte }}</div></span>
        </label>
      </div>
      <label class="case" style="margin-top:14px"><input type="checkbox" v-model="evaluation"><span>Me proposer d’évaluer mon énergie avant une session (toujours facultatif)</span></label>
      <div class="bandeau-info petit" style="margin-top:12px">Vos données restent sur ce poste, chiffrées. Les messages flottants respectent des horaires silencieux ; la surveillance des applications et l’assistant IA sont désactivés tant que vous ne les autorisez pas.</div>
      <div class="ligne" style="justify-content:flex-end; margin-top:18px"><button class="btn principal grand" :disabled="enCours" @click="commencer">Commencer</button></div>
    </div>
  </div>`,
};

/* ------------------------------------------------------------------ Accueil */
export const VueAccueil = {
  components: { Icone, Jauge, EvaluationDisponibilite, Bienvenue },
  setup() {
    const a = ref(null);
    const evaluation = ref(false);
    const charger = async () => {
      try {
        a.value = await get('/api/accueil');
        etat.voix = !!(a.value.message && a.value.message.voix);
      } catch (e) { toast(e.message, 'erreur'); }
    };
    onMounted(charger);
    watch(() => etat.version, charger);

    async function commencer() {
      if (a.value.evaluationAuDemarrage) { evaluation.value = true; return; }
      await demarrerSession({ mode: (a.value.jour && !a.value.jour.repos && a.value.jour.modeConseille) || 'classique', origine: 'accueil' });
    }
    const ecouter = () => { const v = etat.voix; etat.voix = true; parler(a.value.message.texte); etat.voix = v; };
    const echeance = computed(() => {
      const o = a.value && a.value.objectif;
      if (!o || !o.echeance) return '';
      return o.joursRestants >= 0 ? `Échéance ${fmt.date(o.echeance)} · dans ${o.joursRestants} jours` : `Échéance dépassée le ${fmt.date(o.echeance)}`;
    });
    const action = (x) => executerAction(x, { origine: 'accueil' }).then(charger);
    const STATUT_JOUR = (j) => {
      if (!j) return '';
      if (j.pause) return `Pause : ${j.pause.motif}`;
      if (j.repos) return 'Repos prévu';
      const fait = j.realise ? j.realise.minutes : 0;
      return fait ? `${fmt.duree(fait)} réalisées sur ${fmt.duree(j.dureeMin)}` : `${fmt.duree(j.dureeMin)} prévues${j.heure ? ' à ' + j.heure : ''}`;
    };
    return { a, evaluation, commencer, ecouter, echeance, fmt, aller, action, pauseChoisie, STATUT_JOUR, charger };
  },
  template: `
  <div v-if="!a" class="vide">Chargement…</div>
  <Bienvenue v-else-if="a.premierLancement" @fait="charger"/>
  <div v-else>
    <div v-if="a.reprise" class="bandeau-info attention" style="margin-bottom:16px">
      <div class="ligne entre"><div><div class="gras">{{ a.reprise.jours }} jour{{ a.reprise.jours > 1 ? 's' : '' }} depuis la dernière session</div><div>{{ a.reprise.texte }}</div></div>
      <div class="ligne"><button v-for="x in a.reprise.actions" :key="x.id" class="btn petit" :class="{principal: x.type === 'session'}" @click="action(x)">{{ x.libelle }}</button></div></div>
    </div>
    <div v-if="a.pause" class="bandeau-info" style="margin-bottom:16px">Pause choisie jusqu’au {{ fmt.date(a.pause.fin) }} ({{ a.pause.motif }}) : rappels et suivi d’interruption suspendus. Vous pouvez quand même travailler si l’envie est là.</div>

    <div class="grille g-accueil">
      <div>
        <div class="carte" style="padding:24px 26px">
          <div class="message-coach">
            <div class="avatar"><Icone nom="coach"/></div>
            <div style="flex:1">{{ a.message.texte }}</div>
            <button class="btn discret petit" title="Écouter le message" aria-label="Écouter le message" @click="ecouter"><Icone nom="haut_parleur" :taille="16"/></button>
          </div>
          <hr class="separateur">
          <template v-if="a.objectif">
            <div class="etiquette">Objectif principal</div>
            <div class="ligne entre"><h2 style="margin:0">{{ a.objectif.titre }}</h2><span class="gras chiffre" style="color:#12384a">{{ a.objectif.avancement }} %</span></div>
            <Jauge :valeur="a.objectif.avancement" style="margin:8px 0 6px"/>
            <div class="petit doux">{{ echeance }}<template v-if="a.sens && a.sens.benefice && !(a.message && a.message.texte.includes(a.sens.benefice))"> · Pour : {{ a.sens.benefice }}</template></div>
          </template>
          <div v-else class="bandeau-info petit">Aucun objectif pour l’instant. <a href="#/objectifs">Définir un objectif</a> donne du sens aux sessions.</div>

          <div v-if="a.session" class="bandeau-info" style="margin-top:18px">
            <div class="etiquette">Session en cours</div>
            <div class="gras">{{ a.session.objectif }}</div>
            <button class="btn principal" style="margin-top:10px" @click="aller('/focus')">Retourner à ma session</button>
          </div>
          <template v-else>
            <div class="etiquette" style="margin-top:20px">Prochaine activité</div>
            <div v-if="a.prochaine" class="prochaine">
              <div class="titre">{{ a.prochaine.titre }}</div>
              <div class="doux">{{ a.prochaine.formation }}<template v-if="a.prochaine.formateur"> · {{ a.prochaine.formateur }}</template> · {{ a.prochaine.typeLibelle }} · {{ fmt.duree(a.prochaine.dureeMin) }}</div>
              <div v-if="a.prochaine.positionSec" class="petit" style="margin-top:4px; color:#0b6466">Reprise à {{ a.prochaine.position }}<template v-if="a.prochaine.noteReprise"> — {{ a.prochaine.noteReprise }}</template></div>
            </div>
            <div v-else class="bandeau-info petit">Aucune activité à faire : <a href="#/formations">ajoutez une formation</a> ou ses chapitres.</div>
            <div class="actions-centrales">
              <button class="btn principal grand" @click="commencer"><Icone nom="lecture" :taille="20"/> Commencer ma session</button>
              <button class="btn bloque grand" @click="aller('/bloque')">Je n’arrive pas à commencer</button>
            </div>
            <div class="ligne" style="justify-content:center; margin-top:10px"><a class="petit" href="#/focus">Choisir une autre activité ou une autre durée</a></div>
          </template>
        </div>
      </div>

      <div class="pile">
        <div class="carte" v-if="a.jour">
          <div class="carte-titre"><h3>Aujourd’hui</h3><a class="petit" href="#/planning">Planning</a></div>
          <div class="gras" style="text-transform:capitalize">{{ a.jour.libelleJour }} · {{ a.jour.repos ? 'Repos' : a.jour.typeLibelle }}</div>
          <div class="doux petit">{{ STATUT_JOUR(a.jour) }}</div>
          <div v-if="a.jour.decale" class="petit doux">Décalé de {{ a.jour.decale.de }} ({{ a.jour.decale.motif }})</div>
          <div v-if="a.jour.allege" class="petit doux">Journée allégée</div>
        </div>
        <div class="carte">
          <div class="carte-titre"><h3>Révisions</h3><a class="petit" href="#/revisions">Réviser</a></div>
          <div v-if="a.aReviser" class="doux">{{ a.aReviser }} carte{{ a.aReviser > 1 ? 's' : '' }} à revoir aujourd’hui (rappel actif, quelques minutes).</div>
          <div v-else class="doux">Rien à revoir aujourd’hui.</div>
        </div>
        <div class="carte" v-if="a.rappels.length">
          <h3>Rappels à venir</h3>
          <ul class="liste petit"><li v-for="r in a.rappels" :key="r.id"><span class="gras">{{ fmt.dateHeure(r.quand) }}</span> · {{ r.texte }}</li></ul>
        </div>
        <div class="carte" v-if="a.points.actifs">
          <div class="carte-titre"><h3>Points</h3><a class="petit" href="#/progres">Progrès</a></div>
          <div class="ligne" style="gap:24px"><div><div class="tuile-valeur gras chiffre" style="font-size:22px; color:#12384a">{{ fmt.nombre(a.points.total) }}</div><div class="petit doux">au total</div></div><div><div class="gras chiffre" style="font-size:22px; color:#12384a">{{ fmt.nombre(a.points.semaine) }}</div><div class="petit doux">cette semaine</div></div></div>
          <div class="petit tres-doux" style="margin-top:6px">Les points ne sont jamais retirés.</div>
        </div>
        <div class="ligne" style="justify-content:center"><button class="btn discret petit" @click="pauseChoisie().then(charger)">Programmer une pause choisie</button></div>
      </div>
    </div>
    <EvaluationDisponibilite v-if="evaluation" :mode-conseille="a.jour && !a.jour.repos ? a.jour.modeConseille : 'classique'" @fermer="evaluation = false; charger()"/>
  </div>`,
};
