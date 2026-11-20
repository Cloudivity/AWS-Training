// Suivi transverse : réserves, actions, publications.
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, fmt, etat, changerOnglet, aller, toast } from '../lib.js';
import { Badge, Icone, Vide, Onglets, Encadre } from '../components/ui.js';

export const VueReserves = {
  components: { Badge, Icone, Vide, Onglets, Encadre },
  setup() {
    const onglet = ref(etat.route.query.onglet || 'reserves');
    const reserves = ref([]);
    const actions = ref([]);
    const filtres = reactive({ statut: 'NON_LEVEES', echues: '', mes: '' });
    const filtresA = reactive({ statut: 'OUVERTE', mes: '' });
    const charger = async () => {
      [reserves.value, actions.value] = await Promise.all([get('/api/reserves', filtres), get('/api/actions', filtresA)]);
    };
    onMounted(charger);
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const onglets = computed(() => [{ cle: 'reserves', libelle: 'Réserves', nb: reserves.value.length }, { cle: 'actions', libelle: 'Actions', nb: actions.value.length }]);
    const r = async (fn, msg) => { const x = await agir(fn, msg); if (x !== undefined) charger(); };
    async function preuve(res) {
      const v = await demander({ titre: 'Soumettre la preuve de levée', message: res.libelle, champs: [{ cle: 'texte', libelle: 'Description de la preuve', type: 'textarea', requis: true }, { cle: 'lien', libelle: 'Lien (facultatif)', large: true }] });
      if (v) r(() => post(`/api/reserves/${res.id}/preuve`, { ...v, _rev: res._rev }), 'Preuve soumise');
    }
    async function statuer(res, accepte) {
      const v = await demander({ titre: accepte ? 'Accepter la levée' : 'Refuser la levée', message: `${res.libelle}\n\nPreuve : ${(res.preuves[res.preuves.length - 1] || {}).texte || ''}`, champs: [{ cle: 'commentaire', libelle: 'Commentaire', type: 'textarea', requis: !accepte }], bouton: accepte ? 'Lever' : 'Refuser', danger: !accepte });
      if (v) r(() => post(`/api/reserves/${res.id}/levee`, { accepte, ...v, _rev: res._rev }), accepte ? 'Réserve levée' : 'Levée refusée');
    }
    async function majAction(a) {
      const v = await demander({ titre: 'Renseigner l’action', message: a.libelle, champs: [
        { cle: 'statut', libelle: 'État', type: 'select', sansVide: true, valeur: a.statut, options: Object.entries(etat.session.referentiels.statutsAction).map(([k, l]) => ({ v: k, l })) },
        { cle: 'echeance', libelle: 'Échéance', type: 'date', valeur: a.echeance }, { cle: 'commentaire', libelle: 'Commentaire', type: 'textarea' }] });
      if (v) r(() => put(`/api/actions/${a.id}`, { ...v, _rev: a._rev }), 'Action mise à jour');
    }
    return { onglet, onglets, changer, reserves, actions, filtres, filtresA, charger, preuve, statuer, majAction, fmt, aller };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Réserves et actions</h1><div class="sous-titre">Chaque réserve porte un libellé, un responsable, une échéance, une preuve et une autorité de levée.</div></div></div>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>
    <template v-if="onglet === 'reserves'">
      <div class="filtres"><div class="champ"><label>État</label><select v-model="filtres.statut" @change="charger"><option value="NON_LEVEES">Non levées</option><option value="OUVERTE">Ouvertes</option><option value="PREUVE_SOUMISE">Preuve soumise</option><option value="LEVEE">Levées</option><option value="">Toutes</option></select></div>
        <label class="case"><input type="checkbox" v-model="filtres.echues" true-value="1" false-value="" @change="charger"> Échéance dépassée</label>
        <label class="case"><input type="checkbox" v-model="filtres.mes" true-value="1" false-value="" @change="charger"> Me concernant</label></div>
      <div class="carte"><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Projet</th><th>Réserve</th><th>Responsable</th><th>Échéance</th><th>Autorité de levée</th><th>État</th><th></th></tr></thead><tbody>
        <tr v-for="x in reserves" :key="x.id" :class="{ retard: x.enRetard }">
          <td><span class="etiquette">{{ x.projet.id }}</span><div class="petit"><a :href="'#/dats/' + x.dat.id + '?onglet=decisions'">{{ x.dat.libelle }}</a> · {{ x.projet.intitule }}</div></td>
          <td>{{ x.libelle }}<div v-for="(p, i) in x.preuves" :key="i" class="petit muted">Preuve : {{ p.texte }}</div></td><td>{{ x.responsable }}</td>
          <td class="nowrap">{{ fmt.date(x.echeance) }}<div class="petit" :class="x.enRetard ? 'drapeau' : 'muted'">{{ fmt.relatif(x.echeance) }}</div></td><td>{{ x.autorite }}</td>
          <td><Badge :code="x.statut" :libelle="x.libelleStatut"/></td>
          <td class="nowrap"><button v-if="x.droits.preuve" class="btn petit primaire" @click="preuve(x)">Preuve</button><template v-if="x.droits.statuer"><button class="btn petit succes" @click="statuer(x, true)">Lever</button><button class="btn petit danger" @click="statuer(x, false)">Refuser</button></template></td></tr>
        <tr v-if="!reserves.length"><td colspan="7"><Vide/></td></tr></tbody></table></div></div>
    </template>
    <template v-else>
      <div class="filtres"><div class="champ"><label>État</label><select v-model="filtresA.statut" @change="charger"><option value="OUVERTE">Ouvertes</option><option value="FAITE">Faites</option><option value="">Toutes</option></select></div>
        <label class="case"><input type="checkbox" v-model="filtresA.mes" true-value="1" false-value="" @change="charger"> Mes actions</label></div>
      <div class="carte"><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Projet</th><th>Action</th><th>Responsable</th><th>Échéance</th><th>État</th><th></th></tr></thead><tbody>
        <tr v-for="a in actions" :key="a.id" :class="{ retard: a.enRetard }"><td><a :href="'#/projets/' + a.projetId" class="etiquette">{{ a.projetId }}</a><div class="petit muted">{{ a.origine }}</div></td>
          <td>{{ a.libelle }}<div v-for="(c, i) in a.commentaires" :key="i" class="petit muted">{{ c.parNom }} ({{ fmt.date(c.date) }}) : {{ c.texte }}</div></td><td>{{ a.responsable }}</td>
          <td class="nowrap">{{ fmt.date(a.echeance) }}<div v-if="a.enRetard" class="drapeau petit">en retard</div></td><td><Badge :code="a.statut" :libelle="a.libelleStatut"/></td>
          <td><button v-if="a.droits.modifier" class="btn petit" @click="majAction(a)">Renseigner</button></td></tr>
        <tr v-if="!actions.length"><td colspan="6"><Vide/></td></tr></tbody></table></div></div>
    </template>
  </div>`,
};

export const VuePublications = {
  components: { Badge, Icone, Vide, Encadre },
  setup() {
    const liste = ref([]);
    const statut = ref('');
    const charger = async () => { liste.value = await get('/api/publications', { statut: statut.value }); };
    onMounted(charger);
    async function publier(p) {
      const x = await agir(() => post(`/api/publications/${p.id}/publication`));
      if (x) { toast(x.ok ? (x.dejaPublie ? 'Déjà publié' : 'PDF publié') : `Publication en erreur : ${x.erreur}`, x.ok ? 'succes' : 'erreur', 7000); charger(); }
    }
    return { liste, statut, charger, publier, fmt, etat };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Publications des DAT validés</h1><div class="sous-titre">États : à publier, en cours, publié, en erreur — distincts de la décision. Le PDF de référence identifie projet, type, version, décision et date.</div></div></div>
    <Encadre v-if="etat.session.parametres.simulation.echecSharePoint" type="warn" style="margin-bottom:12px">Incident simulé actif : la bibliothèque SharePoint des publications est indisponible (Administration › Simulation d'incidents).</Encadre>
    <div class="filtres"><div class="champ"><label>État</label><select v-model="statut" @change="charger"><option value="">Tous</option><option value="A_PUBLIER,EN_ERREUR,EN_COURS,EN_ATTENTE_LEVEE">À traiter</option><option v-for="(l, k) in etat.session.referentiels.statutsPublication" :key="k" :value="k">{{ l }}</option></select></div></div>
    <div class="carte"><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Projet</th><th>Livrable</th><th>Décision</th><th>État</th><th>Édition courante</th><th></th></tr></thead><tbody>
      <tr v-for="p in liste" :key="p.id"><td><span class="etiquette">{{ p.projet.id }}</span><div class="petit">{{ p.projet.intitule }}</div></td>
        <td><a :href="'#/dats/' + p.dat.id + '?onglet=publication'">{{ p.dat.libelle }} {{ p.version }}</a><div class="petit muted">{{ p.dat.titre }}</div></td>
        <td><Badge :code="p.decision.issue" :libelle="p.decision.libelle"/><div class="petit muted">{{ fmt.date(p.decision.date) }}</div></td>
        <td><Badge :code="p.statut" :libelle="p.libelleStatut"/><div v-if="p.erreur" class="petit drapeau">{{ p.erreur }}</div></td>
        <td><template v-if="p.editions.length"><a :href="p.editions[p.editions.length - 1].document.lien" target="_blank"><Icone nom="fichier"/> Édition {{ p.editions[p.editions.length - 1].numero }}</a><div class="petit muted">{{ fmt.dateHeure(p.editions[p.editions.length - 1].date) }}</div></template><span v-else class="muted">—</span></td>
        <td><button v-if="p.droits.publier" class="btn petit primaire" @click="publier(p)">{{ p.statut === 'EN_ERREUR' ? 'Reprendre' : 'Publier' }}</button></td></tr>
      <tr v-if="!liste.length"><td colspan="6"><Vide/></td></tr></tbody></table></div></div>
  </div>`,
};
