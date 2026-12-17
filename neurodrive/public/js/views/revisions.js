// SF14 : répétition espacée (cartes, QCM, scénarios), quiz et vérification des réponses contre la documentation officielle.
import { ref, reactive, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, aller, demander, confirmer, etat, fmt, aujourdhui, toast } from '../lib.js';
import { Icone } from '../composants.js';

const ONGLETS = [
  { cle: 'reviser', libelle: 'Réviser' },
  { cle: 'quiz', libelle: 'Quiz' },
  { cle: 'cartes', libelle: 'Mes cartes' },
];
const NOTES = [
  { cle: 'oublie', libelle: 'Oublié', aide: 'revue demain' },
  { cle: 'difficile', libelle: 'Difficile', aide: 'revue bientôt' },
  { cle: 'correct', libelle: 'Correct', aide: 'intervalle allongé' },
  { cle: 'facile', libelle: 'Facile', aide: 'intervalle très allongé' },
];
const VERIF = { a_verifier: { libelle: 'À vérifier', classe: 'attention' }, verifiee: { libelle: 'Vérifiée', classe: 'ok' }, corrigee: { libelle: 'Corrigée', classe: 'info' } };

/* --------------------------------------------- Déroulé d'une série de cartes */
const Serie = {
  components: { Icone },
  props: { cartes: Array, titre: String, nomServices: Object, mode: { type: String, default: 'revision' } },
  emits: ['fin', 'verifier'],
  setup(props, { emit }) {
    const i = ref(0);
    const visible = ref(false);
    const resultat = ref(null);
    const choixFait = ref(null);
    const bilan = reactive({ justes: 0, total: 0 });
    const carte = computed(() => props.cartes[i.value] || null);
    const fini = computed(() => i.value >= props.cartes.length);

    async function noter(note) {
      const r = await agir(() => post(`/api/revisions/cartes/${carte.value.id}/reponse`, { note }));
      if (!r) return;
      bilan.total += 1; if (r.juste) bilan.justes += 1;
      suivante();
    }
    async function choisir(idx) {
      if (resultat.value) return;
      choixFait.value = idx;
      const r = await agir(() => post(`/api/revisions/cartes/${carte.value.id}/reponse`, { choix: idx }));
      if (!r) { choixFait.value = null; return; }
      bilan.total += 1; if (r.juste) bilan.justes += 1;
      resultat.value = r;
    }
    function suivante() {
      resultat.value = null; choixFait.value = null; visible.value = false;
      i.value += 1;
      if (fini.value) emit('fin', { ...bilan });
    }
    watch(() => props.cartes, () => { i.value = 0; visible.value = false; resultat.value = null; choixFait.value = null; bilan.justes = 0; bilan.total = 0; });
    return { i, visible, resultat, choixFait, carte, fini, noter, choisir, suivante, NOTES, bilan, VERIF, emit };
  },
  template: `
  <div>
    <div v-if="!cartes.length" class="carte vide">Aucune carte ici pour l’instant.</div>
    <template v-else-if="!fini && carte">
      <div class="ligne entre petit doux" style="margin-bottom:8px">
        <span>{{ titre }} · carte {{ i + 1 }} sur {{ cartes.length }}</span>
        <span class="ligne" style="gap:6px">
          <span v-if="carte.serviceId" class="badge">{{ nomServices[carte.serviceId] || carte.serviceId }}</span>
          <span v-if="carte.aVerifier" class="badge attention" title="Réponse non encore contrôlée dans la documentation officielle">À vérifier</span>
        </span>
      </div>
      <div class="pas" style="justify-content:flex-start; margin:0 0 12px"><span v-for="(c, k) in cartes" :key="c.id" :class="{fait: k < i}" :style="{width: Math.max(6, Math.min(28, 520 / cartes.length)) + 'px'}"></span></div>
      <div class="carte flash">
        <div class="etiquette">{{ carte.type === 'qcm' ? 'QCM' : carte.type === 'scenario' ? 'Scénario' : 'Question' }}</div>
        <div class="question">{{ carte.question }}</div>

        <template v-if="carte.type === 'qcm'">
          <div class="qcm-choix">
            <button v-for="(c, k) in carte.choix" :key="k" class="btn"
              :class="{juste: resultat && k === carte.bonne, faux: resultat && k === choixFait && !resultat.juste}"
              :disabled="!!resultat" @click="choisir(k)">{{ String.fromCharCode(65 + k) }}. {{ c }}</button>
          </div>
          <div v-if="resultat" class="reponse">
            <div class="gras" :style="{color: resultat.juste ? '#2e7d5b' : '#b42318'}">{{ resultat.juste ? 'Juste.' : 'Pas cette fois : la bonne réponse est « ' + resultat.bonneReponse + ' ».' }}</div>
            <div class="petit doux">Prochaine révision dans {{ resultat.prochaineDans }} jour{{ resultat.prochaineDans > 1 ? 's' : '' }}.</div>
            <button class="btn principal" style="margin-top:12px" @click="suivante">Continuer</button>
          </div>
        </template>

        <template v-else>
          <div v-if="visible" class="reponse" style="white-space:pre-line">{{ carte.reponse }}</div>
          <div style="margin-top:18px">
            <button v-if="!visible" class="btn principal grand" @click="visible = true">Afficher la réponse</button>
            <div v-else>
              <div class="petit doux" style="margin-bottom:8px">Comment ça s’est passé ?</div>
              <div class="ligne" style="justify-content:center">
                <button v-for="n in NOTES" :key="n.cle" class="btn" :class="{principal: n.cle === 'correct'}" @click="noter(n.cle)" :title="n.aide">{{ n.libelle }}</button>
              </div>
            </div>
          </div>
        </template>
      </div>
      <div class="ligne entre petit" style="margin-top:8px">
        <a v-if="carte.verification && carte.verification.url" :href="carte.verification.url" target="_blank" rel="noopener noreferrer" class="ligne" style="gap:4px"><Icone nom="externe" :taille="14"/>Documentation officielle</a>
        <span v-else></span>
        <button v-if="carte.aVerifier" class="btn discret petit" @click="emit('verifier', carte)">Marquer comme vérifiée…</button>
      </div>
    </template>
  </div>`,
};

export const VueRevisions = {
  components: { Icone, Serie },
  setup() {
    const q = etat.route.query;
    const onglet = ref(q.mode === 'quiz' || q.service ? 'quiz' : q.onglet === 'cartes' ? 'cartes' : 'reviser');
    const d = ref(null);
    const services = ref([]);
    const dimensions = computed(() => (etat.general && etat.general.referentiels.dimensions) || []);
    const domaines = computed(() => (etat.general && etat.general.referentiels.domaines) || []);
    const nomServices = computed(() => Object.fromEntries(services.value.map((s) => [s.id, s.nom])));
    const nomDimensions = computed(() => Object.fromEntries(dimensions.value.map((x) => [x.id, x.libelle])));

    const file = ref([]);
    const finRevision = ref(null);
    const quiz = reactive({ serviceId: q.service || '', domaine: '', cartes: null, fin: null });
    const filtres = reactive({ q: '', statut: '', serviceId: '' });

    const session = computed(() => etat.general && etat.general.session);

    async function charger() {
      d.value = await agir(() => get('/api/revisions', filtres));
      if (!file.value.length && !finRevision.value) preparerFile();
    }
    async function chargerServices() {
      try { const c = await get('/api/cartographie'); services.value = c.domaines.flatMap((x) => x.services.map((s) => ({ id: s.id, nom: s.nom, domaine: x.libelle, docUrl: s.docUrl }))); } catch { /* facultatif */ }
    }
    async function preparerFile() {
      const tout = await get('/api/revisions');
      const auj = aujourdhui();
      file.value = tout.cartes.filter((c) => c.revision.prochaine <= auj)
        .sort((a, b) => (a.revision.niveau < 0) - (b.revision.niveau < 0) || String(a.revision.prochaine).localeCompare(String(b.revision.prochaine)))
        .slice(0, 20);
      finRevision.value = null;
    }
    async function lancerQuiz() {
      quiz.fin = null;
      quiz.cartes = await agir(() => get('/api/revisions/quiz', { serviceId: quiz.serviceId, domaine: quiz.domaine, n: 8 }));
    }
    onMounted(async () => { await chargerServices(); charger(); if (onglet.value === 'quiz' && quiz.serviceId) lancerQuiz(); });
    watch(() => ({ ...filtres }), charger);
    watch(() => etat.version, charger);

    function choisirOnglet(o) { onglet.value = o; history.replaceState(null, '', `#/revisions?onglet=${o}`); }
    function surFinRevision(b) { finRevision.value = b; file.value = []; charger(); }
    function surFinQuiz(b) { quiz.fin = b; charger(); }

    async function verifier(c) {
      const svc = services.value.find((s) => s.id === c.serviceId);
      const v = await demander({
        titre: 'Vérifier la réponse',
        message: `Question : ${c.question}\n\nRéponse enregistrée : ${c.reponse}${c.type === 'qcm' ? ` (${c.choix[c.bonne]})` : ''}\n\nComparez avec la documentation officielle AWS, puis indiquez la page consultée.`,
        champs: [
          { cle: 'url', libelle: 'Page de documentation consultée', type: 'url', requis: true, valeur: (c.verification && c.verification.url) || (svc && svc.docUrl) || 'https://docs.aws.amazon.com/' },
          { cle: 'statut', libelle: 'Résultat', type: 'select', valeur: 'verifiee', options: [{ valeur: 'verifiee', libelle: 'La réponse est conforme' }, { valeur: 'corrigee', libelle: 'J’ai corrigé la réponse (modifiez la carte ensuite)' }] },
        ],
        bouton: 'Enregistrer', large: true,
      });
      if (!v) return;
      const r = await agir(() => post(`/api/revisions/cartes/${c.id}/verification`, v), 'Vérification enregistrée.');
      if (r) { Object.assign(c, { verification: r.verification, aVerifier: false }); charger(); }
    }

    function champsCarte(c = {}) {
      return [
        { cle: 'type', libelle: 'Type', type: 'select', valeur: c.type || 'carte', options: [{ valeur: 'carte', libelle: 'Carte question / réponse' }, { valeur: 'qcm', libelle: 'QCM' }, { valeur: 'scenario', libelle: 'Scénario d’architecture' }] },
        { cle: 'serviceId', libelle: 'Service', type: 'select', valeur: c.serviceId || '', options: [{ valeur: '', libelle: '— aucun' }, ...services.value.map((s) => ({ valeur: s.id, libelle: `${s.nom} (${s.domaine})` }))] },
        { cle: 'dimension', libelle: 'Dimension', type: 'select', valeur: c.dimension || 'principes', options: dimensions.value.map((x) => ({ valeur: x.id, libelle: x.libelle })) },
        { cle: 'question', libelle: 'Question', type: 'textarea', lignes: 2, requis: true, valeur: c.question || '' },
        { cle: 'reponse', libelle: 'Réponse (ou explication pour un QCM)', type: 'textarea', lignes: 3, requis: true, valeur: c.reponse || '' },
        { cle: 'choix', libelle: 'QCM : propositions, une par ligne', type: 'textarea', lignes: 4, valeur: (c.choix || []).join('\n') },
        { cle: 'bonne', libelle: 'QCM : numéro de la bonne proposition (1, 2, 3…)', type: 'number', min: 1, valeur: c.bonne !== null && c.bonne !== undefined ? c.bonne + 1 : 1 },
      ];
    }
    function versCarte(v) {
      const choix = String(v.choix || '').split('\n').map((x) => x.trim()).filter(Boolean);
      return { type: v.type, serviceId: v.serviceId || null, dimension: v.dimension, question: v.question, reponse: v.reponse, choix, bonne: Number(v.bonne) - 1 };
    }
    async function ajouter() {
      const v = await demander({ titre: 'Nouvelle carte', message: 'Une carte saisie par vous est marquée « à vérifier » jusqu’à son contrôle dans la documentation officielle.', champs: champsCarte(), bouton: 'Ajouter', large: true });
      if (v) { await agir(() => post('/api/revisions/cartes', versCarte(v)), 'Carte ajoutée.'); charger(); }
    }
    async function modifier(c) {
      const v = await demander({ titre: 'Modifier la carte', champs: champsCarte(c).filter((x) => x.cle !== 'type' && x.cle !== 'serviceId'), bouton: 'Enregistrer', large: true });
      if (v) { const x = versCarte({ ...v, type: c.type }); delete x.type; delete x.serviceId; await agir(() => put(`/api/revisions/cartes/${c.id}`, x), 'Carte modifiée.'); charger(); }
    }
    async function supprimer(c) {
      if (await confirmer('Supprimer cette carte et son historique de révision ?', 'Supprimer', 'Supprimer')) { await agir(() => del(`/api/revisions/cartes/${c.id}`), 'Carte supprimée.'); charger(); }
    }

    return {
      ONGLETS, onglet, choisirOnglet, d, file, finRevision, quiz, filtres, services, domaines, nomServices, nomDimensions, VERIF, session, fmt,
      preparerFile, lancerQuiz, surFinRevision, surFinQuiz, verifier, ajouter, modifier, supprimer, aller,
    };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:6px">
      <div><h1 style="margin:0">Révisions</h1><p class="doux" style="margin:2px 0 0">Revoir au bon moment pour ancrer durablement. Les réponses générées restent « à vérifier » tant qu’elles n’ont pas été contrôlées.</p></div>
      <a v-if="session" class="btn" href="#/focus"><Icone nom="pause" :taille="16"/>Session en cours</a>
    </div>
    <div class="onglets" role="tablist">
      <button v-for="o in ONGLETS" :key="o.cle" role="tab" :aria-selected="onglet === o.cle" :class="{actif: onglet === o.cle}" @click="choisirOnglet(o.cle)">{{ o.libelle }}<template v-if="o.cle === 'reviser' && d && d.synthese.aReviser"> ({{ d.synthese.aReviser }})</template></button>
    </div>

    <div v-if="!d" class="vide">Chargement…</div>

    <!-- ===================================================== Réviser -->
    <div v-else-if="onglet === 'reviser'" class="grille g-accueil">
      <div>
        <div v-if="finRevision" class="carte centre" style="padding:34px">
          <h2>Séance terminée</h2>
          <p class="doux">{{ finRevision.total }} carte{{ finRevision.total > 1 ? 's' : '' }} revue{{ finRevision.total > 1 ? 's' : '' }}, dont {{ finRevision.justes }} réussie{{ finRevision.justes > 1 ? 's' : '' }}. Les cartes oubliées reviendront plus tôt : c’est le principe, pas un échec.</p>
          <div class="ligne" style="justify-content:center">
            <button v-if="d.synthese.aReviser" class="btn principal" @click="preparerFile">Continuer ({{ d.synthese.aReviser }} restantes)</button>
            <a v-if="session" class="btn marine" href="#/focus">Terminer la session</a>
            <a class="btn" href="#/">Retour à l’accueil</a>
          </div>
        </div>
        <Serie v-else-if="file.length" :cartes="file" titre="Révision du jour" :nom-services="nomServices" @fin="surFinRevision" @verifier="verifier"/>
        <div v-else class="carte centre" style="padding:34px">
          <h2>Rien à revoir aujourd’hui</h2>
          <p class="doux">Les prochaines cartes reviendront d’elles-mêmes. Vous pouvez faire un quiz si vous le souhaitez.</p>
          <button class="btn principal" @click="choisirOnglet('quiz')">Faire un quiz</button>
        </div>
      </div>
      <div class="carte">
        <h3>Où j’en suis</h3>
        <ul class="liste">
          <li class="ligne entre"><span>À revoir aujourd’hui</span><span class="gras chiffre">{{ d.synthese.aReviser }}</span></li>
          <li class="ligne entre"><span>Jamais revues</span><span class="gras chiffre">{{ d.synthese.nouvelles }}</span></li>
          <li class="ligne entre"><span>Ancrées (intervalle ≥ 14 j)</span><span class="gras chiffre">{{ d.synthese.ancrees }}</span></li>
          <li class="ligne entre"><span>Revues aujourd’hui</span><span class="gras chiffre">{{ d.synthese.revueesAujourdhui }}</span></li>
          <li class="ligne entre"><span>Réponses à vérifier</span><span class="gras chiffre">{{ d.synthese.aVerifier }}</span></li>
          <li class="ligne entre"><span>Total</span><span class="gras chiffre">{{ d.synthese.total }}</span></li>
        </ul>
        <p class="petit tres-doux" style="margin:10px 0 0">Intervalles : {{ d.synthese.intervalles.join(', ') }} jours. Une carte oubliée repart au début, sans pénalité.</p>
      </div>
    </div>

    <!-- ===================================================== Quiz -->
    <div v-else-if="onglet === 'quiz'" class="grille g-accueil">
      <div>
        <div class="carte" v-if="!quiz.cartes || quiz.fin">
          <template v-if="quiz.fin">
            <h2>Quiz terminé : {{ quiz.fin.justes }} / {{ quiz.fin.total }}</h2>
            <p class="doux">Chaque réponse ajuste la date de révision de la carte. Une erreur maintenant est une erreur de moins le jour de l’examen.</p>
          </template>
          <h3 v-else>Préparer un quiz</h3>
          <div class="grille g2">
            <label class="champ"><span>Service</span><select v-model="quiz.serviceId"><option value="">Services étudiés récemment</option><option v-for="s in services" :key="s.id" :value="s.id">{{ s.nom }}</option></select></label>
            <label class="champ"><span>ou domaine</span><select v-model="quiz.domaine" :disabled="!!quiz.serviceId"><option value="">Tous</option><option v-for="x in domaines" :key="x.id" :value="x.id">{{ x.libelle }}</option></select></label>
          </div>
          <button class="btn principal" @click="lancerQuiz">{{ quiz.fin ? 'Nouveau quiz' : 'Commencer le quiz' }}</button>
        </div>
        <Serie v-else :cartes="quiz.cartes" titre="Quiz" :nom-services="nomServices" mode="quiz" @fin="surFinQuiz" @verifier="verifier"/>
      </div>
      <div class="carte">
        <h3>Conseil</h3>
        <p class="doux petit">Les QCM sont corrigés automatiquement. Pour les cartes ouvertes, répondez mentalement avant d’afficher la réponse, puis évaluez-vous honnêtement : c’est ce qui règle les intervalles.</p>
        <p class="doux petit" style="margin:0">Un quiz réussi alimente la compétence évaluée du service dans la cartographie.</p>
      </div>
    </div>

    <!-- ===================================================== Mes cartes -->
    <div v-else>
      <div class="ligne entre" style="margin-bottom:12px">
        <div class="ligne">
          <input type="search" v-model.lazy="filtres.q" placeholder="Rechercher…" style="width:220px" aria-label="Rechercher une carte">
          <select v-model="filtres.serviceId" style="width:200px" aria-label="Service"><option value="">Tous les services</option><option v-for="s in services" :key="s.id" :value="s.id">{{ s.nom }}</option></select>
          <select v-model="filtres.statut" style="width:160px" aria-label="Vérification"><option value="">Toutes</option><option value="a_verifier">À vérifier</option><option value="verifiee">Vérifiées</option><option value="corrigee">Corrigées</option></select>
        </div>
        <div class="ligne"><a class="btn" href="#/cartographie?onglet=fiches">Importer une fiche</a><button class="btn principal" @click="ajouter"><Icone nom="plus" :taille="16"/>Nouvelle carte</button></div>
      </div>
      <div class="carte" style="padding:6px 10px">
        <div v-if="!d.cartes.length" class="vide">Aucune carte ne correspond.</div>
        <table v-else class="tableau">
          <thead><tr><th>Question</th><th>Service</th><th>Vérification</th><th>Prochaine révision</th><th></th></tr></thead>
          <tbody>
            <tr v-for="c in d.cartes" :key="c.id">
              <td style="max-width:440px"><div>{{ c.question }}</div><div class="petit doux">{{ c.type === 'qcm' ? 'QCM · ' : c.type === 'scenario' ? 'Scénario · ' : '' }}{{ nomDimensions[c.dimension] || c.dimension }}<template v-if="c.source && c.source.fiche"> · {{ c.source.fiche }}</template></div></td>
              <td class="petit">{{ nomServices[c.serviceId] || '—' }}</td>
              <td><span class="badge" :class="(VERIF[c.verification && c.verification.statut] || VERIF.a_verifier).classe">{{ (VERIF[c.verification && c.verification.statut] || VERIF.a_verifier).libelle }}</span></td>
              <td class="petit nowrap">{{ c.revision.niveau < 0 ? 'Nouvelle' : fmt.relatif(c.revision.prochaine) }}</td>
              <td class="nowrap droite">
                <button v-if="c.aVerifier" class="btn discret petit" @click="verifier(c)">Vérifier</button>
                <button class="btn discret petit" @click="modifier(c)" aria-label="Modifier" title="Modifier"><Icone nom="crayon" :taille="16"/></button>
                <button class="btn discret petit" @click="supprimer(c)" aria-label="Supprimer" title="Supprimer"><Icone nom="poubelle" :taille="16"/></button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>`,
};
