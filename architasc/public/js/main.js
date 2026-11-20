// Point d'entrée : coquille de l'application, routage, sélection de l'utilisateur.
import { createApp, computed, ref, onMounted, watch } from './vendor/vue.esm-browser.prod.js';
import { etat, get, post, agir, analyserHash, aller, rafraichirCompteurs, fmt, initiales, toast } from './lib.js';
import { Icone, Dialogue } from './components/ui.js';
import { VueTableau } from './views/tableau.js';
import { VueEspace } from './views/espace.js';
import { VueProjets, VueProjet } from './views/projets.js';
import { VueDat } from './views/dat.js';
import { VueFiche } from './views/fiche.js';
import { VueSeances, VueSeance } from './views/seances.js';
import { VueReserves, VuePublications } from './views/suivi.js';
import { VueRecherche, VueCourriels, VueJournal } from './views/outils.js';
import { VueAdmin } from './views/admin.js';
import { VueAide } from './views/aide.js';

const ROUTES = [
  [/^\/$/, VueTableau, []],
  [/^\/espace$/, VueEspace, []],
  [/^\/projets$/, VueProjets, []],
  [/^\/projets\/([^/]+)$/, VueProjet, ['id']],
  [/^\/dats\/([^/]+)$/, VueDat, ['id']],
  [/^\/fiches\/([^/]+)$/, VueFiche, ['id']],
  [/^\/seances$/, VueSeances, []],
  [/^\/seances\/([^/]+)$/, VueSeance, ['id']],
  [/^\/reserves$/, VueReserves, []],
  [/^\/publications$/, VuePublications, []],
  [/^\/recherche$/, VueRecherche, []],
  [/^\/courriels$/, VueCourriels, []],
  [/^\/courriels\/([^/]+)$/, VueCourriels, ['id']],
  [/^\/journal$/, VueJournal, []],
  [/^\/admin$/, VueAdmin, []],
  [/^\/aide$/, VueAide, []],
];

const GROUPES_ROLES = [
  ['RESP_DEPT', 'Responsable de département'], ['ARCHITECTE', 'Architectes'], ['SECRETARIAT', 'Secrétariat TASC'], ['PRESIDENCE', 'Présidence'],
  ['SSI', 'Métiers (SSI, DPO, SAM, PRA…)'], ['CDP', 'Chefs de projet et responsables solution'], ['ADMIN', 'Administration'],
];
const groupeDe = (p) => {
  const r = p.roles;
  if (r.includes('RESP_DEPT')) return 'RESP_DEPT';
  if (r.includes('SECRETARIAT')) return 'SECRETARIAT';
  if (r.includes('PRESIDENCE')) return 'PRESIDENCE';
  if (r.includes('ADMIN')) return 'ADMIN';
  if (r.includes('ARCHITECTE')) return 'ARCHITECTE';
  if (r.some((x) => ['CDP', 'RESP_SOLUTION'].includes(x))) return 'CDP';
  return 'SSI';
};

const Coquille = {
  components: { Icone, Dialogue },
  setup() {
    const recherche = ref('');
    const menuUtilisateur = ref(false);
    const menuNotif = ref(false);
    const vue = computed(() => {
      for (const [re, comp, cles] of ROUTES) {
        const m = re.exec(etat.route.chemin);
        if (m) { const props = {}; cles.forEach((k, i) => { props[k] = m[i + 1]; }); return { comp, props }; }
      }
      return { comp: VueTableau, props: {} };
    });
    const cleVue = computed(() => `${etat.route.chemin}|${etat.version}|${etat.session && etat.session.utilisateur.id}`);
    const s = computed(() => etat.session);
    const actif = (prefixe) => (prefixe === '/' ? etat.route.chemin === '/' : etat.route.chemin.startsWith(prefixe));
    const groupes = computed(() => {
      const l = (etat.session && etat.session.personnes) || [];
      return GROUPES_ROLES.map(([code, libelle]) => ({ code, libelle, personnes: l.filter((p) => groupeDe(p) === code) })).filter((g) => g.personnes.length);
    });
    const libRoles = (p) => p.roles.map((r) => etat.session.referentiels.roles[r]).join(', ');
    async function changerUtilisateur(id) {
      menuUtilisateur.value = false;
      await post('/api/session', { personneId: id });
      await chargerSession();
      toast(`Vous êtes connecté(e) en tant que ${etat.session.utilisateur.nom}`, 'succes');
    }
    function rechercher() { if (recherche.value.trim()) aller(`/recherche?q=${encodeURIComponent(recherche.value.trim())}`); }
    async function ouvrirNotif(n) {
      menuNotif.value = false;
      if (!n.lu) await agir(() => post('/api/notifications/lues', { ids: [n.id] }));
      if (n.lien) aller(n.lien);
    }
    const toutLu = () => agir(() => post('/api/notifications/lues', {}));
    document.addEventListener('click', (e) => {
      if (!e.target.closest('.utilisateur')) menuUtilisateur.value = false;
      if (!e.target.closest('.cloche')) menuNotif.value = false;
    });
    return { etat, s, vue, cleVue, actif, recherche, rechercher, menuUtilisateur, menuNotif, groupes, libRoles, changerUtilisateur, ouvrirNotif, toutLu, initiales, fmt };
  },
  template: `<div class="shell" v-if="s">
    <aside class="nav">
      <div class="nav-logo"><div class="logo">A</div><div><strong>ArchiTASC</strong><small>{{ s.parametres.organisation }}</small></div></div>
      <div class="nav-section">Pilotage</div>
      <a href="#/" :class="{ actif: actif('/') }"><Icone nom="tableau"/>Tableau de bord</a>
      <a href="#/espace" :class="{ actif: actif('/espace') }"><Icone nom="espace"/>Mon travail<span class="compteur" v-if="etat.compteurEspace">{{ etat.compteurEspace }}</span></a>
      <div class="nav-section">Dossiers</div>
      <a href="#/projets" :class="{ actif: actif('/projets') || actif('/dats') || actif('/fiches') }"><Icone nom="dossier"/>Portefeuille</a>
      <a href="#/recherche" :class="{ actif: actif('/recherche') }"><Icone nom="loupe"/>Recherche</a>
      <div class="nav-section">Comités</div>
      <a href="#/seances" :class="{ actif: actif('/seances') }"><Icone nom="calendrier"/>Séances et planification</a>
      <a href="#/reserves" :class="{ actif: actif('/reserves') }"><Icone nom="bouclier"/>Réserves et actions</a>
      <a href="#/publications" :class="{ actif: actif('/publications') }"><Icone nom="fichier"/>Publications</a>
      <div class="nav-section">Traçabilité</div>
      <a href="#/courriels" :class="{ actif: actif('/courriels') }"><Icone nom="courriel"/>Courriels envoyés</a>
      <a href="#/journal" :class="{ actif: actif('/journal') }"><Icone nom="journal"/>Journal d'audit</a>
      <div class="nav-section">Référentiels</div>
      <a href="#/admin" :class="{ actif: actif('/admin') }"><Icone nom="reglages"/>Administration</a>
      <a href="#/aide" :class="{ actif: actif('/aide') }"><Icone nom="aide"/>Guide et recette</a>
      <div class="nav-pied">Prototype local v{{ s.systeme.version }}<br>Stockage : {{ s.systeme.stockage }}<span v-if="s.systeme.fichier"> ({{ s.systeme.fichier.split(/[\\/\\\\]/).pop() }})</span><br>
        <span v-if="s.parametres.simulation.echecCourriel || s.parametres.simulation.echecSharePoint" style="color:#f3b35b">⚠ Incident simulé actif</span></div>
    </aside>
    <div class="main">
      <header class="topbar">
        <form class="recherche" @submit.prevent="rechercher"><Icone nom="loupe"/>
          <input v-model="recherche" type="search" placeholder="Rechercher un projet, un code, une personne, une référence DPO…" aria-label="Recherche"></form>
        <div class="espaceur"></div>
        <div class="cloche">
          <button class="icone-btn" @click="menuNotif = !menuNotif" aria-label="Notifications"><Icone nom="cloche"/></button>
          <span class="pastille" v-if="etat.notifications.nonLues">{{ etat.notifications.nonLues }}</span>
          <div class="panneau" v-if="menuNotif">
            <div class="ligne-flex" style="padding:10px 14px;border-bottom:1px solid var(--border)"><strong class="ecart">Notifications</strong><button class="btn lien petit" @click="toutLu">Tout marquer comme lu</button></div>
            <div v-if="!etat.notifications.items.length" class="vide">Aucune notification.</div>
            <div v-for="n in etat.notifications.items" :key="n.id" class="item" :class="{ nonlu: !n.lu }" @click="ouvrirNotif(n)">
              <div>{{ n.texte }}</div><div class="petit muted">{{ fmt.dateHeure(n.date) }}</div></div>
          </div>
        </div>
        <div class="utilisateur" @click="menuUtilisateur = !menuUtilisateur" title="Changer d'utilisateur (prototype)">
          <div class="avatar">{{ initiales(s.utilisateur.nom) }}</div>
          <div><div class="nom">{{ s.utilisateur.nom }}</div><div class="roles">{{ s.utilisateur.libellesRoles.join(', ') }}</div></div>
          <div class="selecteur" v-if="menuUtilisateur" @click.stop>
            <div style="padding:6px 14px 8px" class="petit muted">Prototype : choisissez l'utilisateur pour tester les habilitations de chaque rôle.</div>
            <template v-for="g in groupes" :key="g.code">
              <div class="groupe">{{ g.libelle }}</div>
              <div v-for="p in g.personnes" :key="p.id" class="choix" :class="{ courant: p.id === s.utilisateur.id }" @click="changerUtilisateur(p.id)">
                <div class="avatar">{{ initiales(p.nomComplet) }}</div><div><div class="gras">{{ p.nomComplet }}</div><div class="petit muted">{{ libRoles(p) }}</div></div>
              </div>
            </template>
          </div>
        </div>
      </header>
      <main class="contenu"><component :is="vue.comp" v-bind="vue.props" :key="cleVue"/></main>
    </div>
    <Dialogue/>
    <div class="toasts"><div v-for="t in etat.toasts" :key="t.id" class="toast" :class="t.type">{{ t.texte }}</div></div>
  </div>
  <div v-else class="demarrage">Chargement d'ArchiTASC…</div>`,
};

async function chargerSession() {
  etat.session = await get('/api/session');
  rafraichirCompteurs();
}

window.addEventListener('hashchange', () => { analyserHash(); window.scrollTo(0, 0); });
analyserHash();
const app = createApp(Coquille);
app.config.errorHandler = (e) => { console.error(e); toast(`Erreur d'affichage : ${e.message}`, 'erreur'); };
chargerSession().then(() => app.mount('#app')).catch((e) => { document.getElementById('app').innerHTML = `<div class="demarrage">Serveur ArchiTASC injoignable : ${e.message}</div>`; });
setInterval(rafraichirCompteurs, 30000);
export { chargerSession };
