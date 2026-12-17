// SF15 : journal vocal. Dictée locale (Windows) ou clavier, transcription modifiable,
// confirmation des commandes ambiguës, aucun enregistrement audio conservé.
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, del, agir, aller, etat, fmt, confirmer, toast, recharger } from '../lib.js';
import { Icone } from '../composants.js';
import { executerAction } from '../actions.js';

const EXEMPLES = [
  'Rappelle-moi demain à 19 h de reprendre Cantrill',
  'Note : revoir la différence entre SCP et permission boundaries',
  'J’ai terminé le chapitre EFS',
  'Interroge-moi sur S3',
  'Lance la formation de Maarek',
  'Je bloque, je suis trop fatigué',
];
const TYPES = [
  { cle: '', libelle: 'Tout' },
  { cle: 'note', libelle: 'Notes' },
  { cle: 'rappel', libelle: 'Rappels' },
  { cle: 'chapitre', libelle: 'Chapitres' },
  { cle: 'obstacle', libelle: 'Obstacles' },
];
const LIBELLE_TYPE = { note: 'Note', rappel: 'Rappel', chapitre: 'Chapitre', obstacle: 'Obstacle' };

/** Valeur pour <input type="datetime-local"> à partir d'une date ISO. */
function versLocal(iso) {
  const d = new Date(iso);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

export const VueJournal = {
  components: { Icone },
  setup() {
    const texte = ref('');
    const ecoute = ref(false);
    const proposition = ref(null);
    const edition = reactive({ quand: '', texte: '', choix: null, cause: null });
    const reponse = ref(null);
    const donnees = ref(null);
    const filtre = ref('');
    const dictee = ref({ moteur: 'windows', consentementEnLigne: false });
    const plateforme = computed(() => (etat.general && etat.general.plateforme) || {});
    let reconnaissance = null;

    const navigateurPossible = computed(() => dictee.value.moteur === 'navigateur' && dictee.value.consentementEnLigne && !!(window.SpeechRecognition || window.webkitSpeechRecognition));
    const windowsPossible = computed(() => dictee.value.moteur === 'windows' && plateforme.value.plateforme === 'windows');

    async function charger() {
      donnees.value = await agir(() => get('/api/journal', { type: filtre.value }));
    }
    onMounted(async () => {
      charger();
      try { dictee.value = (await get('/api/parametres')).dictee || dictee.value; } catch { /* valeurs par défaut */ }
    });
    watch(filtre, charger);
    watch(() => etat.version, charger);
    onBeforeUnmount(() => { if (reconnaissance) try { reconnaissance.abort(); } catch { /* déjà arrêtée */ } });

    /* ---------------------------------------------------------- dictée */
    async function dicterWindows() {
      ecoute.value = true;
      try {
        const r = await post('/api/journal/dictee', { duree: 15 });
        if (r.ok && r.texte) { texte.value = r.texte; await interpreter(); } else toast(r.detail || 'Rien n’a été reconnu. Réessayez ou tapez la commande.', 'info', 6000);
      } catch (e) { toast(e.message, 'erreur', 6000); }
      ecoute.value = false;
    }
    function dicterNavigateur() {
      const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
      reconnaissance = new SR();
      reconnaissance.lang = 'fr-FR';
      reconnaissance.interimResults = true;
      reconnaissance.maxAlternatives = 1;
      reconnaissance.onresult = (e) => { texte.value = Array.from(e.results).map((x) => x[0].transcript).join(' '); };
      reconnaissance.onerror = (e) => { toast(e.error === 'not-allowed' ? 'Micro refusé par le navigateur.' : 'Dictée interrompue.', 'info'); };
      reconnaissance.onend = () => { ecoute.value = false; reconnaissance = null; if (texte.value.trim()) interpreter(); };
      ecoute.value = true;
      reconnaissance.start();
    }
    function arreterEcoute() { if (reconnaissance) reconnaissance.stop(); }
    function dicter() {
      if (ecoute.value) return arreterEcoute();
      if (windowsPossible.value) return dicterWindows();
      if (navigateurPossible.value) return dicterNavigateur();
      return undefined;
    }

    /* --------------------------------------------------- interprétation */
    async function interpreter() {
      if (!texte.value.trim()) return;
      reponse.value = null;
      const p = await agir(() => post('/api/journal/interpreter', { texte: texte.value }));
      if (!p) return;
      proposition.value = p;
      edition.quand = p.parametres && p.parametres.quand ? versLocal(p.parametres.quand) : '';
      edition.texte = (p.parametres && p.parametres.texte) || '';
      edition.choix = null;
      edition.cause = (p.parametres && p.parametres.cause) || null;
    }
    const peutConfirmer = computed(() => {
      const p = proposition.value;
      if (!p) return false;
      if (p.intention === 'chapitreTermine') return !!(p.parametres.chapitreId || edition.choix);
      if (p.intention === 'rappel') return !!edition.quand && !!edition.texte.trim();
      if (p.intention === 'note') return !!edition.texte.trim();
      return true;
    });

    async function executer(forcerNote = false) {
      const p = proposition.value;
      const intention = forcerNote ? 'note' : p.intention;
      let parametres = { ...(p.parametres || {}) };
      if (forcerNote) parametres = { texte: texte.value.trim() };
      else if (intention === 'rappel') parametres = { quand: new Date(edition.quand).toISOString(), texte: edition.texte.trim() };
      else if (intention === 'note') parametres = { texte: edition.texte.trim() };
      else if (intention === 'obstacle') parametres = { cause: edition.cause, texte: texte.value.trim() };
      else if (edition.choix) Object.assign(parametres, edition.choix);
      if (intention === 'lancer' && edition.choix && edition.choix.formationId) delete parametres.chapitreId; // le serveur reprend la formation choisie
      const r = await agir(() => post('/api/journal/executer', { intention, parametres, transcription: texte.value.trim() }));
      if (!r) return;
      proposition.value = null;
      texte.value = '';
      if (r.intention === 'lancer') { aller('/focus'); return; }
      if (r.intention === 'quiz') { aller(`/revisions?mode=quiz${parametres.serviceId ? `&service=${parametres.serviceId}` : ''}`); return; }
      if (r.intention === 'obstacle' && r.reponse) reponse.value = r.reponse;
      toast({ note: 'Note ajoutée au journal.', rappel: 'Rappel enregistré.', chapitreTermine: 'Chapitre marqué comme terminé.', obstacle: 'Obstacle noté, sans jugement.' }[r.intention] || 'Fait.', 'succes');
      charger();
      recharger();
    }
    function annuler() { proposition.value = null; }

    async function supprimer(e) {
      if (!(await confirmer('Supprimer définitivement cette entrée du journal ?', 'Supprimer', 'Supprimer'))) return;
      await agir(() => del(`/api/journal/${e.id}`));
      charger();
    }
    async function fait(r) { await agir(() => post(`/api/rappels/${r.id}/fait`), 'Rappel terminé.'); charger(); }
    function essayer(x) { texte.value = x; interpreter(); }
    const appliquer = (a) => executerAction(a, { origine: 'vocal' });

    return {
      texte, ecoute, proposition, edition, reponse, donnees, filtre, TYPES, LIBELLE_TYPE, EXEMPLES, dictee,
      windowsPossible, navigateurPossible, dicter, interpreter, executer, annuler, peutConfirmer, supprimer, fait, essayer, appliquer, fmt, plateforme,
    };
  },
  template: `
  <div class="grille g-accueil">
    <div>
      <h1>Journal</h1>
      <p class="doux">Dictez ou tapez une note, un rappel, un chapitre terminé ou un obstacle. Rien n’est exécuté sans votre confirmation quand la commande est ambiguë, et aucun son n’est conservé.</p>

      <div class="carte dictee-zone">
        <div class="ligne entre" style="margin-bottom:10px">
          <h3 style="margin:0">Nouvelle entrée</h3>
          <span class="petit doux" v-if="ecoute"><span class="enregistrement"></span>Écoute en cours…</span>
        </div>
        <textarea v-model="texte" placeholder="Par exemple : « Rappelle-moi demain à 19 h de reprendre Cantrill »" aria-label="Transcription modifiable" @keydown.ctrl.enter="interpreter"></textarea>
        <div class="ligne entre" style="margin-top:10px">
          <div class="ligne">
            <button v-if="windowsPossible || navigateurPossible" class="btn" :class="ecoute ? 'danger' : 'marine'" @click="dicter" :disabled="ecoute && windowsPossible">
              <Icone :nom="ecoute ? 'stop' : 'micro'"/>{{ ecoute ? (windowsPossible ? 'J’écoute (15 s max)…' : 'Arrêter') : 'Dicter' }}
            </button>
            <span v-else class="petit doux">
              <template v-if="dictee.moteur === 'windows'">Dictée Windows disponible une fois NeuroDrive lancé sous Windows.</template>
              <template v-else>Dictée du navigateur : consentement requis dans <a href="#/parametres?section=dictee">Paramètres</a>.</template>
            </span>
          </div>
          <button class="btn principal" @click="interpreter" :disabled="!texte.trim()">Interpréter</button>
        </div>
        <div v-if="!texte && !proposition" class="choix" style="margin-top:12px">
          <button v-for="x in EXEMPLES" :key="x" class="puce petit" @click="essayer(x)">{{ x }}</button>
        </div>
      </div>

      <div v-if="proposition" class="carte" style="border-color:#0f7c7e">
        <div class="etiquette">{{ proposition.libelle }}</div>
        <h3>{{ proposition.resume }}</h3>
        <p v-if="proposition.question" class="bandeau-info attention petit">{{ proposition.question }}</p>

        <template v-if="proposition.intention === 'rappel'">
          <div class="grille g2">
            <label class="champ"><span>Quand</span><input type="datetime-local" v-model="edition.quand"></label>
            <label class="champ"><span>Quoi</span><input type="text" v-model="edition.texte"></label>
          </div>
        </template>
        <label v-else-if="proposition.intention === 'note'" class="champ"><span>Texte de la note</span><textarea v-model="edition.texte" rows="3"></textarea></label>
        <div v-else-if="proposition.intention === 'obstacle' && proposition.choix" class="choix" style="margin-bottom:12px">
          <button v-for="c in proposition.choix" :key="c.cause" class="puce" :class="{actif: edition.cause === c.cause}" @click="edition.cause = edition.cause === c.cause ? null : c.cause">{{ c.libelle }}</button>
        </div>
        <div v-else-if="proposition.choix" class="pile" style="margin-bottom:12px">
          <label v-for="(c, i) in proposition.choix" :key="i" class="case"><input type="radio" name="choix-commande" :value="c" v-model="edition.choix"><span>{{ c.libelle }}</span></label>
        </div>

        <div class="ligne" style="justify-content:flex-end">
          <button class="btn discret" @click="annuler">Annuler</button>
          <button v-if="proposition.intention !== 'note'" class="btn" @click="executer(true)">Enregistrer comme note</button>
          <button class="btn principal" :disabled="!peutConfirmer" @click="executer(false)">Confirmer</button>
        </div>
      </div>

      <div v-if="reponse" class="carte">
        <div class="etiquette">{{ reponse.libelle }}</div>
        <h3>{{ reponse.titre }}</h3>
        <p>{{ reponse.texte }}</p>
        <ol v-if="reponse.decomposition" class="petit"><li v-for="d in reponse.decomposition" :key="d.titre">{{ d.titre }} <span class="doux">({{ fmt.duree(d.dureeMin) }})</span></li></ol>
        <div class="ligne"><button v-for="x in reponse.actions.filter(x => x.type !== 'decomposer')" :key="x.id" class="btn" :class="{principal: x.type === 'session'}" @click="appliquer(x)">{{ x.libelle }}</button><button class="btn discret" @click="reponse = null">Fermer</button></div>
      </div>

      <div class="carte">
        <div class="carte-titre"><h3>Entrées</h3>
          <div class="choix"><button v-for="t in TYPES" :key="t.cle" class="puce petit" :class="{actif: filtre === t.cle}" @click="filtre = t.cle">{{ t.libelle }}</button></div>
        </div>
        <div v-if="!donnees" class="vide">Chargement…</div>
        <div v-else-if="!donnees.entrees.length" class="vide">Le journal est vide.</div>
        <ul v-else class="liste">
          <li v-for="e in donnees.entrees" :key="e.id" class="journal-entree">
            <div class="type"><span class="badge" :class="{attention: e.type === 'obstacle', ok: e.type === 'chapitre', info: e.type === 'rappel'}">{{ LIBELLE_TYPE[e.type] || e.type }}</span></div>
            <div style="flex:1; min-width:0">
              <div>{{ e.texte }}</div>
              <div class="petit tres-doux">{{ fmt.dateHeure(e.date) }}<template v-if="e.transcription"> · dicté</template></div>
            </div>
            <button class="btn discret petit" @click="supprimer(e)" aria-label="Supprimer l’entrée" title="Supprimer"><Icone nom="poubelle" :taille="16"/></button>
          </li>
        </ul>
      </div>
    </div>

    <div>
      <div class="carte">
        <h3>Rappels à venir</h3>
        <ul v-if="donnees && donnees.rappels.length" class="liste">
          <li v-for="r in donnees.rappels" :key="r.id" class="ligne entre" style="flex-wrap:nowrap">
            <span><span class="gras">{{ fmt.dateHeure(r.quand) }}</span> <span class="petit doux">({{ fmt.relatif(r.quand) }})</span><div>{{ r.texte }}</div></span>
            <button class="btn petit" @click="fait(r)"><Icone nom="ok" :taille="16"/>Fait</button>
          </li>
        </ul>
        <div v-else class="doux petit">Aucun rappel. Dites par exemple « Rappelle-moi samedi matin de faire le lab VPC ».</div>
        <p class="petit tres-doux" style="margin:10px 0 0">Un rappel s’affiche en message flottant à l’heure prévue, sauf pendant les horaires silencieux.</p>
      </div>
      <div class="carte">
        <h3>Confidentialité</h3>
        <ul class="petit doux" style="padding-left:18px; margin:0">
          <li>Dictée Windows : reconnaissance vocale locale du système, sans envoi en ligne.</li>
          <li>Le micro n’est ouvert que pendant la dictée (15 secondes au plus) ; l’audio n’est jamais enregistré.</li>
          <li>Seule la transcription que vous validez est conservée, chiffrée sur ce poste.</li>
        </ul>
      </div>
    </div>
  </div>`,
};
