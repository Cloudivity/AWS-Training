// Point d'entrée de l'interface : coquille (en-tête, navigation, bouton « Je n'arrive pas à commencer » permanent),
// routage par ancre, messages flottants de secours, alertes système et synchronisation avec le serveur local.
import { createApp, computed, ref, onMounted, onBeforeUnmount, watch } from './vendor/vue.esm-browser.prod.js';
import { etat, get, post, agir, aller, analyserHash, rafraichirEtat, fmt, toast, parler } from './lib.js';
import { Icone, Dialogue } from './composants.js';
import { VueAccueil } from './views/accueil.js';
import { VueFocus } from './views/focus.js';
import { VueBloque } from './views/bloque.js';
import { VueFormations, VueFormation } from './views/formations.js';
import { VueLabs, VueLab } from './views/labs.js';
import { VueProgres } from './views/progres.js';
import { VueJournal } from './views/journal.js';
import { VueObjectifs } from './views/objectifs.js';
import { VuePlanning } from './views/planning.js';
import { VueRevisions } from './views/revisions.js';
import { VueCartographie } from './views/cartographie.js';
import { VueParametres } from './views/parametres.js';

const ROUTES = [
  { motif: /^\/$/, vue: VueAccueil, titre: 'Accueil' },
  { motif: /^\/focus$/, vue: VueFocus, titre: 'Focus' },
  { motif: /^\/bloque$/, vue: VueBloque, titre: 'Je n’arrive pas à commencer' },
  { motif: /^\/formations$/, vue: VueFormations, titre: 'Formations' },
  { motif: /^\/formations\/([\w-]+)$/, vue: VueFormation, titre: 'Formation', props: (m) => ({ id: m[1] }) },
  { motif: /^\/labs$/, vue: VueLabs, titre: 'Labs' },
  { motif: /^\/labs\/([\w-]+)$/, vue: VueLab, titre: 'Lab', props: (m) => ({ id: m[1] }) },
  { motif: /^\/progres$/, vue: VueProgres, titre: 'Progrès' },
  { motif: /^\/journal$/, vue: VueJournal, titre: 'Journal' },
  { motif: /^\/objectifs$/, vue: VueObjectifs, titre: 'Objectifs' },
  { motif: /^\/planning$/, vue: VuePlanning, titre: 'Planning' },
  { motif: /^\/revisions$/, vue: VueRevisions, titre: 'Révisions' },
  { motif: /^\/cartographie$/, vue: VueCartographie, titre: 'Cartographie' },
  { motif: /^\/parametres$/, vue: VueParametres, titre: 'Paramètres' },
];
const NAV = [
  { lien: '/', libelle: 'Accueil' },
  { lien: '/formations', libelle: 'Formations' },
  { lien: '/labs', libelle: 'Labs' },
  { lien: '/focus', libelle: 'Focus' },
  { lien: '/progres', libelle: 'Progrès' },
  { lien: '/journal', libelle: 'Journal' },
];
const SOUS_NAV = [
  { lien: '/objectifs', libelle: 'Objectifs' },
  { lien: '/planning', libelle: 'Planning' },
  { lien: '/revisions', libelle: 'Révisions' },
  { lien: '/cartographie', libelle: 'Cartographie' },
  { lien: '/parametres', libelle: 'Paramètres' },
];

const Introuvable = { template: '<div class="carte vide"><h2>Page introuvable</h2><a class="btn principal" href="#/">Retour à l’accueil</a></div>' };

/* ------------------------------------------------ Pastille de session active */
const PastilleSession = {
  components: { Icone },
  setup() {
    const maintenant = ref(Date.now());
    const minuterie = setInterval(() => { maintenant.value = Date.now(); }, 1000);
    onBeforeUnmount(() => clearInterval(minuterie));
    const s = computed(() => etat.general && etat.general.session);
    const reste = computed(() => {
      const x = s.value;
      if (!x) return 0;
      return x.finMs ? Math.max(0, (x.finMs - maintenant.value) / 1000) : x.resteSec;
    });
    const libelle = computed(() => {
      const x = s.value;
      if (!x) return '';
      if (x.etat === 'suspendue') return 'En pause';
      if (x.etat === 'attente') return 'Cycle terminé';
      if (x.etat === 'pause') return 'Pause';
      return 'Focus';
    });
    return { s, reste, libelle, fmt };
  },
  template: `
  <a v-if="s" class="pastille-session" href="#/focus" :title="s.activite ? s.activite.titre : 'Session en cours'">
    <Icone :nom="s.etat === 'suspendue' ? 'pause' : 'lecture'" :taille="14"/>
    <span>{{ libelle }}</span><span v-if="s.etat === 'travail' || s.etat === 'pause'">{{ fmt.minuteur(reste) }}</span>
  </a>`,
};

/* ------------------------- Messages flottants affichés dans l'application (secours) */
const FlottantsInternes = {
  setup() {
    const compagnonActif = computed(() => etat.general && etat.general.plateforme && etat.general.plateforme.compagnon === 'actif');
    const messages = computed(() => (etat.general && !compagnonActif.value ? (etat.general.messages || []).filter((m) => !etat.messagesMasques[m.id]).slice(-3) : []));
    const lus = new Set();
    watch(messages, (l) => { for (const m of l) if (!lus.has(m.id)) { lus.add(m.id); parler(m.texte); } });
    async function repondre(m, bouton) {
      etat.messagesMasques[m.id] = true;
      const r = await agir(() => post(`/api/messages/${m.id}/reponse`, { bouton }));
      if (!r) return;
      if (bouton === 'commencer') { aller('/focus'); if (!r.session) toast('Une session est déjà en cours : la voici.'); }
      else if (bouton === 'reporter') toast('C’est noté, je vous le reproposerai plus tard.');
    }
    return { messages, repondre };
  },
  template: `
  <div class="flottants" v-if="messages.length" aria-live="polite">
    <div v-for="m in messages" :key="m.id" class="flottant" role="dialog" :aria-label="m.titre">
      <div class="ligne entre" style="flex-wrap:nowrap; align-items:flex-start"><h4>{{ m.titre }}</h4><button class="fermer" style="font-size:18px" @click="repondre(m, 'ignorer')" aria-label="Ignorer">×</button></div>
      <p>{{ m.texte }}</p>
      <div class="ligne" style="gap:6px">
        <button class="btn principal petit" @click="repondre(m, 'commencer')">Commencer 5 min</button>
        <button class="btn petit" @click="repondre(m, 'reporter')">Reporter</button>
        <button class="btn discret petit" @click="repondre(m, 'ignorer')">Ignorer</button>
      </div>
    </div>
  </div>`,
};

/* ----------------------------------------------------------------- Racine */
const Racine = {
  components: { Icone, Dialogue, PastilleSession, FlottantsInternes },
  setup() {
    const correspondance = computed(() => {
      const chemin = etat.route.chemin;
      for (const r of ROUTES) {
        const m = r.motif.exec(chemin);
        if (m) return { vue: r.vue, titre: r.titre, props: r.props ? r.props(m) : {} };
      }
      return { vue: Introuvable, titre: 'Introuvable', props: {} };
    });
    const cle = computed(() => `${etat.route.chemin}?${new URLSearchParams(etat.route.query)}`);
    watch(correspondance, (c) => { document.title = c.titre === 'Accueil' ? 'NeuroDrive' : `${c.titre} — NeuroDrive`; window.scrollTo(0, 0); }, { immediate: true });
    const actif = (lien) => (lien === '/' ? etat.route.chemin === '/' : etat.route.chemin === lien || etat.route.chemin.startsWith(`${lien}/`));
    const alertes = computed(() => (etat.general && etat.general.alertes) || []);
    async function alertesLues() { await agir(() => post('/api/alertes/lues')); }
    const horsLigne = ref(false);

    let tEtat = null;
    let tInterface = null;
    async function synchroniser() {
      try { etat.general = await get('/api/etat'); horsLigne.value = false; } catch (e) { horsLigne.value = e.status === 0; }
    }
    async function demandes() {
      try {
        const r = await get('/api/interface');
        if (r.demande) { await synchroniser(); aller(`/${r.demande}`); window.focus(); }
      } catch { /* serveur arrêté : signalé par synchroniser() */ }
    }
    const visible = () => { if (document.visibilityState === 'visible') { synchroniser(); demandes(); } };
    onMounted(async () => {
      tEtat = setInterval(synchroniser, 15000);
      tInterface = setInterval(demandes, 4000);
      document.addEventListener('visibilitychange', visible);
      window.addEventListener('focus', visible);
      demandes();
      try { etat.voix = !!(await get('/api/parametres')).coach.voix; } catch { etat.voix = false; }
    });
    onBeforeUnmount(() => { clearInterval(tEtat); clearInterval(tInterface); document.removeEventListener('visibilitychange', visible); window.removeEventListener('focus', visible); });

    const bloque = () => aller('/bloque');
    return { etat, NAV, SOUS_NAV, correspondance, cle, actif, alertes, alertesLues, bloque, horsLigne };
  },
  template: `
  <header class="entete">
    <div class="entete-int">
      <a class="logo" href="#/" aria-label="NeuroDrive, accueil"><img src="/img/icone.svg" alt="">NeuroDrive</a>
      <nav class="nav" aria-label="Navigation principale">
        <a v-for="n in NAV" :key="n.lien" :href="'#' + n.lien" :class="{actif: actif(n.lien)}" :aria-current="actif(n.lien) ? 'page' : null">{{ n.libelle }}</a>
      </nav>
      <div class="espace"></div>
      <PastilleSession/>
      <button class="bouton-bloque" @click="bloque">Je n’arrive pas à commencer</button>
      <a class="icone-bouton" href="#/parametres" title="Paramètres" aria-label="Paramètres"><Icone nom="reglages" :taille="20"/></a>
    </div>
  </header>
  <nav class="sous-nav" aria-label="Outils">
    <div class="sous-nav-int">
      <a v-for="n in SOUS_NAV" :key="n.lien" :href="'#' + n.lien" :class="{actif: actif(n.lien)}" :aria-current="actif(n.lien) ? 'page' : null">{{ n.libelle }}</a>
    </div>
  </nav>
  <div v-if="horsLigne" class="alerte-systeme"><div class="bandeau-info erreur">NeuroDrive ne répond plus. Relancez-le depuis son raccourci : vos données sont enregistrées.</div></div>
  <div v-if="alertes.length" class="alerte-systeme">
    <div class="bandeau-info" :class="alertes.some(a => a.niveau === 'erreur') ? 'erreur' : 'attention'">
      <p v-for="(a, i) in alertes" :key="i" style="margin:0 0 6px">{{ a.texte }}</p>
      <button class="btn petit" @click="alertesLues">J’ai compris</button>
    </div>
  </div>
  <main class="contenu" id="contenu">
    <component :is="correspondance.vue" v-bind="correspondance.props" :key="cle"/>
  </main>
  <FlottantsInternes/>
  <Dialogue/>
  <div class="toasts" aria-live="polite"><div v-for="t in etat.toasts" :key="t.id" class="toast" :class="t.type">{{ t.texte }}</div></div>`,
};

/* ------------------------------------------------------------- Démarrage */
async function demarrer() {
  analyserHash();
  window.addEventListener('hashchange', analyserHash);
  await rafraichirEtat();
  const app = createApp(Racine);
  app.config.errorHandler = (err) => { console.error(err); toast('Un affichage a rencontré un problème. Rechargez la page si besoin (Ctrl + R).', 'erreur', 8000); };
  app.mount('#app');
}
demarrer();
