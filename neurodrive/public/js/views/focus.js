// SF06 / SF18 — Session de concentration : minuteur, objectif visible, pause sans pénalité, point d'arrêt, automatisation.
import { ref, computed, onMounted, onUnmounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, agir, aller, etat, fmt, demander, parler, toast, LIBELLES_ORIGINE } from '../lib.js';
import { Icone, Anneau } from '../composants.js';
import { demarrerSession } from '../actions.js';

const PHASES = { travail: 'Concentration', pause: 'Pause', suspendue: 'En pause', attente: 'Cycle terminé' };
const ICONES_STATUT = { ok: '✓', manuel: '!', echec: '×', ignore: '–' };

function carillon() {
  try {
    const ctx = new (window.AudioContext || window.webkitAudioContext)();
    [660, 880].forEach((f, i) => {
      const o = ctx.createOscillator();
      const g = ctx.createGain();
      o.frequency.value = f;
      o.type = 'sine';
      g.gain.setValueAtTime(0.0001, ctx.currentTime + i * 0.25);
      g.gain.exponentialRampToValueAtTime(0.12, ctx.currentTime + i * 0.25 + 0.03);
      g.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + i * 0.25 + 0.6);
      o.connect(g).connect(ctx.destination);
      o.start(ctx.currentTime + i * 0.25);
      o.stop(ctx.currentTime + i * 0.25 + 0.65);
    });
  } catch { /* son indisponible */ }
}

export const VueFocus = {
  components: { Icone, Anneau },
  setup() {
    const s = ref(null);
    const charge = ref(false);
    const modes = ref([]);
    const parcours = ref([]);
    const labs = ref([]);
    const historique = ref([]);
    const choixMode = ref('classique');
    const choixChapitre = ref('');
    const resultat = ref(null);
    const maintenant = ref(Date.now());
    let minuteur = null;
    let sondage = null;

    async function charger() {
      const r = await get('/api/sessions/active').catch(() => ({ session: null }));
      const avant = s.value;
      s.value = r.session;
      if (avant && s.value && (avant.phase !== s.value.phase || avant.etat !== s.value.etat) && s.value.etat !== 'suspendue') carillon();
      if (!s.value && !modes.value.length) {
        const [m, p, h, l] = await Promise.all([get('/api/sessions/modes'), get('/api/formations/parcours'), get('/api/sessions', { limite: 8 }), get('/api/labs').catch(() => ({ labs: [] }))]);
        modes.value = m;
        parcours.value = p.filter((c) => c.statut === 'a_faire' || c.statut === 'en_cours');
        labs.value = l.labs.filter((x) => x.statut === 'a_faire' || x.statut === 'en_cours');
        historique.value = h;
      }
      charge.value = true;
    }
    onMounted(() => {
      charger();
      minuteur = setInterval(() => {
        maintenant.value = Date.now();
        if (s.value && s.value.finMs && s.value.finMs <= Date.now() && s.value.etat !== 'suspendue') charger();
      }, 1000);
      sondage = setInterval(charger, 8000);
    });
    onUnmounted(() => { clearInterval(minuteur); clearInterval(sondage); });
    watch(() => etat.version, charger);

    const resteSec = computed(() => {
      const x = s.value;
      if (!x) return 0;
      if (x.finMs && x.etat !== 'suspendue') return Math.max(0, (x.finMs - maintenant.value) / 1000);
      return x.resteSec;
    });
    const fraction = computed(() => (s.value && s.value.dureePhaseSec ? 1 - resteSec.value / s.value.dureePhaseSec : 0));
    const libellePhase = computed(() => (s.value ? (s.value.etat === 'suspendue' ? PHASES.suspendue : PHASES[s.value.etat] || PHASES[s.value.phase] || '') : ''));

    async function action(url, corps) {
      const r = await agir(() => post(url, corps));
      if (r) s.value = r;
    }
    const estLab = computed(() => !!(s.value && s.value.activite && s.value.activite.labId));
    async function pointArret() {
      const v = await demander({
        titre: 'Noter le point d’arrêt',
        champs: estLab.value
          ? [{ cle: 'note', libelle: 'Où en êtes-vous dans le lab ?', type: 'textarea', lignes: 3, indication: 'Étape 4 terminée : VPC et sous-réseaux créés, reste la passerelle NAT…' }]
          : [
            { cle: 'positionSec', libelle: 'Position dans la vidéo (mm:ss, facultatif)', indication: '12:30' },
            { cle: 'note', libelle: 'Note pour la reprise (facultatif)', type: 'textarea', lignes: 2, indication: 'Reprendre après la démonstration…' },
          ],
        bouton: 'Enregistrer',
      });
      if (v) await action('/api/sessions/active/point-arret', v);
    }
    async function terminer() {
      const chapitre = s.value.activite && s.value.activite.chapitreId;
      const champs = [];
      if (estLab.value) {
        champs.push({ cle: 'chapitreTermine', libelle: `J’ai terminé le lab « ${s.value.activite.titre} »`, type: 'case' });
        if (s.value.activite.environnement === 'compte') champs.push({ cle: 'rappel', type: 'info', libelle: 'Lab fait dans votre compte AWS : pensez à supprimer les ressources créées pour éviter des frais.' });
      } else if (chapitre) {
        champs.push({ cle: 'chapitreTermine', libelle: `J’ai terminé « ${s.value.activite.titre} »`, type: 'case' });
        if (['quiz', 'examen'].includes(s.value.activite.type)) champs.push({ cle: 'score', libelle: 'Score obtenu (%, facultatif)', type: 'number', min: 0, max: 100 });
        champs.push({ cle: 'positionSec', libelle: 'Sinon, position atteinte (mm:ss, facultatif — lue automatiquement dans VLC si possible)', indication: '7:40' });
      }
      champs.push({ cle: 'note', libelle: estLab.value ? 'Sinon, où en êtes-vous ? (facultatif)' : 'Note pour la prochaine fois (facultatif)', type: 'textarea', lignes: 2 });
      champs.push({ cle: 'ressenti', libelle: 'Ressenti (facultatif)', type: 'select', valeur: '', options: [{ valeur: '', libelle: '—' }, { valeur: 'facile', libelle: 'Plutôt facile' }, { valeur: 'normal', libelle: 'Normal' }, { valeur: 'difficile', libelle: 'Difficile' }] });
      const v = await demander({ titre: 'Terminer la session', message: 'S’arrêter maintenant n’est jamais pénalisé : le temps passé compte.', champs, bouton: 'Terminer' });
      if (!v) return;
      const r = await agir(() => post('/api/sessions/active/terminer', v));
      if (r) {
        resultat.value = r;
        s.value = null;
        parler(r.message.texte);
        modes.value = [];
      }
    }
    async function lancer() {
      const choix = choixChapitre.value || '';
      await demarrerSession({ mode: choixMode.value, chapitreId: choix && !choix.startsWith('lab:') ? choix : undefined, labId: choix.startsWith('lab:') ? choix.slice(4) : undefined, origine: 'accueil' });
      charger();
    }
    const modeChoisi = computed(() => modes.value.find((m) => m.id === choixMode.value));
    return { s, charge, modes, parcours, labs, estLab, historique, choixMode, choixChapitre, resultat, resteSec, fraction, libellePhase, action, pointArret, terminer, lancer, fmt, aller, ICONES_STATUT, modeChoisi, LIBELLES_ORIGINE };
  },
  template: `
  <div v-if="!charge" class="vide">Chargement…</div>

  <div v-else-if="resultat" class="etroit">
    <div class="carte centre" style="padding:32px">
      <div class="etiquette">Session terminée</div>
      <h1>{{ fmt.duree(Math.max(1, Math.round(resultat.session.minutesEffectives))) }} de travail</h1>
      <p style="font-size:17px">{{ resultat.message.texte }}</p>
      <p v-if="resultat.session.pointArret && resultat.session.pointArret.position" class="doux">Point d’arrêt enregistré : {{ resultat.session.pointArret.position }}</p>
      <div v-if="resultat.nettoyage" class="bandeau-info attention" style="text-align:left; margin:16px 0">{{ resultat.nettoyage }}</div>
      <div v-if="resultat.prochaine" class="bandeau-info" style="text-align:left; margin:16px 0">
        <div class="etiquette">La prochaine fois</div>
        <div class="gras">{{ resultat.prochaine.titre }}</div><div class="petit">{{ resultat.prochaine.formation }} · {{ fmt.duree(resultat.prochaine.dureeMin) }}</div>
      </div>
      <div class="ligne" style="justify-content:center"><button class="btn" @click="resultat = null">Nouvelle session</button><button class="btn principal" @click="aller('/')">Retour à l’accueil</button></div>
    </div>
  </div>

  <div v-else-if="s" class="grille g-accueil">
    <div class="carte centre" style="padding:26px">
      <div class="etiquette">{{ s.modeLibelle }} · cycle {{ s.cycle }}</div>
      <h2 style="margin-bottom:4px">{{ s.objectif }}</h2>
      <div v-if="s.sens" class="petit doux">Au service de : {{ s.sens }}</div>
      <div class="minuteur">
        <Anneau :fraction="fraction" :couleur="s.phase === 'pause' ? '#8cc8c5' : '#0f7c7e'"/>
        <div class="centre-minuteur">
          <div class="phase">{{ libellePhase }}</div>
          <div class="temps" v-if="s.etat !== 'attente'">{{ fmt.minuteur(resteSec) }}</div>
          <div class="temps" v-else>✓</div>
          <div class="petit doux">{{ fmt.duree(Math.floor(s.minutesEffectives)) }} effectives</div>
        </div>
      </div>
      <div v-if="s.etat === 'attente'" class="bandeau-info" style="margin:6px 0 14px">Cycle terminé. Vous pouvez continuer, ou vous arrêter ici : les deux sont de bons choix.</div>
      <div class="ligne" style="justify-content:center">
        <button v-if="s.etat === 'travail' || s.etat === 'pause'" class="btn" @click="action('/api/sessions/active/pause')"><Icone nom="pause" :taille="16"/> Pause</button>
        <button v-if="s.etat === 'suspendue'" class="btn principal" @click="action('/api/sessions/active/reprendre')"><Icone nom="lecture" :taille="16"/> Reprendre</button>
        <button v-if="s.etat === 'attente' || s.etat === 'pause'" class="btn principal" @click="action('/api/sessions/active/cycle')"><Icone nom="lecture" :taille="16"/> {{ s.etat === 'pause' ? 'Écourter la pause' : 'Cycle suivant' }}</button>
        <button class="btn" @click="pointArret">Point d’arrêt</button>
        <button class="btn" @click="terminer"><Icone nom="stop" :taille="16"/> Terminer</button>
      </div>
      <div v-if="s.pointArret && (s.pointArret.position || s.pointArret.note)" class="petit doux" style="margin-top:12px">Point d’arrêt : {{ s.pointArret.position }} {{ s.pointArret.note }}</div>
    </div>
    <div class="pile">
      <div class="carte" v-if="s.activite">
        <div class="etiquette">Activité</div>
        <div class="gras">{{ s.activite.titre }}</div>
        <div class="petit doux">{{ s.activite.formation }}<template v-if="s.activite.dureeMin"> · {{ fmt.duree(s.activite.dureeMin) }}</template></div>
        <div v-if="s.activite.positionSec" class="petit" style="color:#0b6466">Reprise à {{ fmt.position(s.activite.positionSec) }}</div>
        <div v-if="s.activite.noteReprise" class="petit" style="color:#0b6466">Où vous en étiez : {{ s.activite.noteReprise }}</div>
        <a v-if="s.activite.lien" class="btn petit" style="margin-top:10px" :href="s.activite.lien" target="_blank" rel="noopener">{{ estLab ? 'Ouvrir le lab' : 'Ouvrir la ressource' }} <Icone nom="externe" :taille="14"/></a>
        <div v-if="estLab && s.activite.environnement === 'compte'" class="petit" style="color:#9a6a12; margin-top:8px">Lab dans votre compte AWS : notez les ressources créées pour les supprimer à la fin.</div>
      </div>
      <div class="carte" v-if="s.automatisation">
        <div class="carte-titre"><h3>Préparation de l’environnement</h3><span class="badge" :class="s.automatisation.mode === 'manuel' ? 'attention' : 'info'">{{ s.automatisation.mode === 'manuel' ? 'Mode manuel' : 'Automatique' }}</span></div>
        <ul class="etapes-auto">
          <li v-for="e in s.automatisation.etapes" :key="e.etape"><span class="statut-ico" :class="e.statut" :title="e.statut">{{ ICONES_STATUT[e.statut] || '·' }}</span><div><div>{{ e.libelle }}</div><div v-if="e.detail" class="petit doux">{{ e.detail }}</div><div v-if="e.consigne" class="petit" style="color:#9a6a12">{{ e.consigne }}</div></div></li>
        </ul>
      </div>
      <div class="petit tres-doux centre">Un bandeau discret reste visible en haut de l’écran Windows pendant la session.</div>
    </div>
  </div>

  <div v-else class="grille g-accueil">
    <div class="carte">
      <h2>Nouvelle session</h2>
      <div class="etiquette" style="margin-top:12px">Durée</div>
      <div class="modes">
        <button v-for="m in modes" :key="m.id" class="mode" :class="{actif: choixMode === m.id}" @click="choixMode = m.id">
          <div class="gras">{{ m.libelle }}</div>
          <div class="duree chiffre">{{ m.travail }} min<template v-if="m.pause"> / {{ m.pause }}</template></div>
          <div class="petit doux">{{ m.description }}</div>
        </button>
      </div>
      <label class="champ" style="margin-top:16px"><span>Activité</span>
        <select v-model="choixChapitre">
          <option value="">Prochaine activité du parcours (recommandé)</option>
          <optgroup v-if="labs.length" label="Labs">
            <option v-for="l in labs" :key="l.id" :value="'lab:' + l.id">{{ l.titre }}<template v-if="l.plateforme"> — {{ l.plateforme }}</template> ({{ fmt.duree(l.dureeMin) }})</option>
          </optgroup>
          <optgroup label="Formations">
            <option v-for="c in parcours.slice(0, 60)" :key="c.chapitreId" :value="c.chapitreId">{{ c.titre }} — {{ c.formation }} ({{ fmt.duree(c.dureeMin) }})</option>
          </optgroup>
        </select>
      </label>
      <div class="ligne" style="justify-content:flex-end"><button class="btn principal grand" @click="lancer"><Icone nom="lecture" :taille="20"/> Commencer</button></div>
    </div>
    <div class="carte">
      <h3>Dernières sessions</h3>
      <ul class="liste petit" v-if="historique.length">
        <li v-for="h in historique" :key="h.id"><div class="ligne entre"><span class="gras">{{ fmt.dateHeure(h.debut) }}</span><span class="chiffre">{{ fmt.duree(Math.round(h.minutesEffectives)) }}</span></div>
          <div class="doux">{{ h.objectif }}</div><div class="tres-doux">{{ h.modeLibelle }} · {{ LIBELLES_ORIGINE[h.origine] || h.origine }}<template v-if="h.resultat === 'chapitre_termine'"> · {{ h.labId ? 'lab terminé' : 'chapitre terminé' }}</template></div></li>
      </ul>
      <div v-else class="vide">Aucune session pour l’instant.</div>
    </div>
  </div>`,
};
