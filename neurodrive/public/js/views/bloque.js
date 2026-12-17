// SF04 / SF12 — « Je n'arrive pas à commencer » : une micro-action à la fois, arrêt sans pénalité, obstacle facultatif.
import { ref, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, agir, aller, etat, fmt, parler } from '../lib.js';
import { executerAction, demarrerSession } from '../actions.js';

export const VueBloque = {
  setup() {
    const a = ref(null);
    const causes = ref([]);
    const voirCauses = ref(false);
    const voirReport = ref(false);
    const fin = ref(null);
    const enCours = ref(false);

    onMounted(async () => {
      const [act, c] = await Promise.all([agir(() => post('/api/activation')), get('/api/activation/causes')]);
      a.value = act;
      causes.value = c;
      voirCauses.value = etat.route.query.cause === '1';
      if (act && act.coach) parler(act.coach.texte);
    });

    async function suivant() {
      const e = a.value.etape;
      enCours.value = true;
      if (e.action === 'demarrerDeuxMinutes') {
        await demarrerSession({ mode: 'activation', travailMin: 2, origine: 'blocage', activationId: a.value.id });
      } else {
        const r = await agir(() => post(`/api/activation/${a.value.id}/etape`, { executer: true }));
        if (r) a.value = r;
      }
      enCours.value = false;
    }
    async function arreter() {
      const r = await agir(() => post(`/api/activation/${a.value.id}/arreter`));
      if (r) fin.value = r.message;
    }
    async function reporter(minutes) {
      const r = await agir(() => post(`/api/activation/${a.value.id}/reporter`, { minutes }));
      if (r) fin.value = r.message;
    }
    async function cause(id) {
      const r = await agir(() => post(`/api/activation/${a.value.id}/cause`, { cause: id }));
      if (r) { a.value = r; voirCauses.value = false; }
    }
    async function appliquer(x) {
      if (x.type === 'decomposer') return;
      const r = await executerAction(x, { origine: 'blocage', activationId: a.value.id });
      if (x.type === 'reporter' && r) fin.value = r.message;
    }
    return { a, causes, voirCauses, voirReport, fin, enCours, suivant, arreter, reporter, cause, appliquer, aller, fmt };
  },
  template: `
  <div class="etroit">
    <div v-if="!a" class="vide">…</div>
    <div v-else-if="fin" class="carte micro">
      <h1>C’est noté.</h1>
      <p class="texte">{{ fin }}</p>
      <button class="btn principal" @click="aller('/')">Revenir à l’accueil</button>
    </div>
    <template v-else>
      <div class="carte micro">
        <div class="numero">Étape {{ a.index + 1 }} sur {{ a.total }} · une seule chose à la fois</div>
        <h1>{{ a.etape.titre }}</h1>
        <p class="texte">{{ a.etape.texte }}</p>
        <button class="btn principal grand" :disabled="enCours" @click="suivant">{{ a.etape.bouton }}</button>
        <div class="pas" aria-hidden="true"><span v-for="i in a.total" :key="i" :class="{fait: i <= a.index}"></span></div>
        <div class="ligne" style="justify-content:center; margin-top:22px">
          <button class="btn discret" @click="arreter">M’arrêter là, sans pénalité</button>
          <button class="btn discret" @click="voirReport = !voirReport">Reporter</button>
          <button class="btn discret" @click="voirCauses = !voirCauses">Qu’est-ce qui bloque ?</button>
        </div>
        <div v-if="voirReport" class="choix" style="justify-content:center; margin-top:10px">
          <button class="puce" @click="reporter(15)">Dans 15 min</button><button class="puce" @click="reporter(60)">Dans 1 h</button><button class="puce" @click="reporter(180)">Dans 3 h</button>
        </div>
      </div>

      <div v-if="voirCauses" class="carte">
        <h3>Ce qui bloque, si vous voulez le dire</h3>
        <p class="petit doux">Facultatif. La réponse s’adapte à la raison ; rien n’est jugé.</p>
        <div class="choix"><button v-for="c in causes" :key="c.id" class="puce" :class="{actif: a.cause === c.id}" @click="cause(c.id)">{{ c.libelle }}</button></div>
      </div>

      <div v-if="a.reponseCause" class="carte">
        <div class="etiquette">{{ a.reponseCause.libelle }}</div>
        <h3>{{ a.reponseCause.titre }}</h3>
        <p>{{ a.reponseCause.texte }}</p>
        <ol v-if="a.reponseCause.decomposition" class="petit">
          <li v-for="d in a.reponseCause.decomposition" :key="d.titre">{{ d.titre }} <span class="doux">({{ fmt.duree(d.dureeMin) }})</span></li>
        </ol>
        <div class="ligne"><button v-for="x in a.reponseCause.actions.filter(x => x.type !== 'decomposer')" :key="x.id" class="btn" :class="{principal: x.type === 'session'}" @click="appliquer(x)">{{ x.libelle }}</button></div>
      </div>
      <p v-if="a.activite" class="centre petit doux">Activité visée : {{ a.activite.titre }} — {{ a.activite.formation }}<template v-if="a.activite.positionSec"> (reprise à {{ a.activite.position }})</template></p>
    </template>
  </div>`,
};
