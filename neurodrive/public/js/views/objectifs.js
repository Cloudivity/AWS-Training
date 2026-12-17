// SF01 : objectifs hiérarchisés (ambition → certification → compétence → semaine → jour).
import { ref, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, demander, confirmer, etat, fmt } from '../lib.js';
import { Icone, Jauge } from '../composants.js';

const STATUTS = { actif: 'Actif', atteint: 'Atteint', en_pause: 'En pause' };
const ENFANT = { vision: 'certification', certification: 'competence', competence: 'semaine', semaine: 'jour', jour: 'jour' };

async function formulaire(o, { niveaux, liste, formations }) {
  const parents = liste.filter((x) => !o.id || x.id !== o.id);
  const champs = [
    { cle: 'titre', libelle: 'Titre', requis: true, valeur: o.titre || '' },
    { cle: 'niveau', libelle: 'Niveau', type: 'select', valeur: o.niveau || 'competence', options: Object.entries(niveaux).map(([valeur, libelle]) => ({ valeur, libelle })) },
    { cle: 'parentId', libelle: 'Rattaché à', type: 'select', valeur: o.parentId || '', options: [{ valeur: '', libelle: '— aucun (objectif de premier niveau)' }, ...parents.map((x) => ({ valeur: x.id, libelle: `${niveaux[x.niveau]} · ${x.titre}` }))] },
    { cle: 'benefices', libelle: 'Bénéfices attendus (pourquoi c’est important pour moi)', type: 'textarea', lignes: 3, valeur: o.benefices || '', aide: 'Rappelés au démarrage d’une session pour redonner du sens.' },
    { cle: 'criteres', libelle: 'Critères de réussite', type: 'textarea', lignes: 2, valeur: o.criteres || '' },
    { cle: 'echeance', libelle: 'Échéance (facultative)', type: 'date', valeur: o.echeance || '' },
    { cle: 'priorite', libelle: 'Priorité', type: 'select', valeur: o.priorite || 2, options: [{ valeur: 1, libelle: 'Haute' }, { valeur: 2, libelle: 'Normale' }, { valeur: 3, libelle: 'Basse' }] },
    { cle: 'volumeEstimeH', libelle: 'Volume de travail estimé (heures, facultatif)', type: 'number', min: 0, valeur: o.volumeEstimeH ?? '', aide: 'Sert à la simulation des bénéfices futurs.' },
    { cle: 'prerequis', libelle: 'Prérequis (un par ligne)', type: 'textarea', lignes: 2, valeur: (o.prerequis || []).join('\n') },
    { cle: 'principal', libelle: 'Objectif principal affiché sur l’accueil', type: 'case', valeur: !!o.principal },
  ];
  if (formations.length) {
    champs.push({ type: 'info', cle: '_f', libelle: 'Formations associées (leur avancement alimente celui de l’objectif) :' });
    for (const f of formations) champs.push({ cle: `f_${f.id}`, libelle: `${f.titre} — ${f.formateur || ''}`, type: 'case', valeur: (o.formationIds || []).includes(f.id) });
  }
  const v = await demander({ titre: o.id ? 'Modifier l’objectif' : 'Nouvel objectif', champs, bouton: 'Enregistrer', large: true });
  if (!v) return null;
  const formationIds = formations.filter((f) => v[`f_${f.id}`]).map((f) => f.id);
  return {
    titre: v.titre, niveau: v.niveau, parentId: v.parentId || null, benefices: v.benefices, criteres: v.criteres, echeance: v.echeance,
    priorite: Number(v.priorite), volumeEstimeH: v.volumeEstimeH === '' ? null : Number(v.volumeEstimeH), prerequis: v.prerequis, principal: v.principal, formationIds,
  };
}

const NoeudObjectif = {
  name: 'NoeudObjectif',
  components: { Icone, Jauge },
  props: { o: Object, profondeur: { type: Number, default: 0 } },
  emits: ['action'],
  setup() { return { STATUTS, fmt }; },
  template: `
  <div class="noeud-objectif" :style="{marginLeft: profondeur ? '22px' : 0}">
    <div class="carte" :class="{'objectif-principal': o.principal}" style="padding:14px 18px" :style="{opacity: o.statut === 'en_pause' ? .72 : 1}">
      <div class="ligne entre" style="flex-wrap:nowrap; align-items:flex-start">
        <div style="min-width:0">
          <div class="ligne" style="gap:6px; margin-bottom:2px">
            <span class="badge">{{ o.niveauLibelle }}</span>
            <span v-if="o.principal" class="badge marine">Principal</span>
            <span v-if="o.statut !== 'actif'" class="badge" :class="o.statut === 'atteint' ? 'ok' : ''">{{ STATUTS[o.statut] }}</span>
            <span v-if="o.priorite === 1 && !o.principal" class="badge info">Prioritaire</span>
          </div>
          <h3 style="margin:2px 0 4px">{{ o.titre }}</h3>
        </div>
        <div class="ligne" style="gap:2px; flex:none">
          <button class="btn discret petit" title="Ajouter un sous-objectif" aria-label="Ajouter un sous-objectif" @click="$emit('action', 'ajouter', o)"><Icone nom="plus" :taille="16"/></button>
          <button class="btn discret petit" title="Modifier" aria-label="Modifier" @click="$emit('action', 'modifier', o)"><Icone nom="crayon" :taille="16"/></button>
          <button class="btn discret petit" title="Supprimer" aria-label="Supprimer" @click="$emit('action', 'supprimer', o)"><Icone nom="poubelle" :taille="16"/></button>
        </div>
      </div>
      <div class="ligne" style="flex-wrap:nowrap; margin:4px 0 6px">
        <div style="flex:1; max-width:340px"><Jauge :valeur="o.avancement" fine/></div>
        <span class="petit chiffre">{{ o.avancement }} %</span>
        <span v-if="o.echeance" class="petit doux nowrap">· échéance {{ fmt.date(o.echeance) }}<template v-if="o.joursRestants !== null && o.joursRestants >= 0"> ({{ o.joursRestants === 0 ? "aujourd’hui" : o.joursRestants + " j" }})</template></span>
      </div>
      <p v-if="o.benefices" class="petit" style="white-space:pre-line; margin:6px 0 4px"><span class="doux">Pourquoi :</span> {{ o.benefices }}</p>
      <p v-if="o.criteres" class="petit" style="margin:0 0 4px"><span class="doux">Réussite :</span> {{ o.criteres }}</p>
      <p v-if="o.prerequis && o.prerequis.length" class="petit" style="margin:0 0 4px"><span class="doux">Prérequis :</span> {{ o.prerequis.join(' · ') }}</p>
      <div class="ligne" style="margin-top:6px; gap:6px">
        <button v-if="!o.principal && o.statut === 'actif'" class="btn petit" @click="$emit('action', 'principal', o)">Définir comme principal</button>
        <button v-if="o.statut === 'actif'" class="btn petit" @click="$emit('action', 'statut', o, 'atteint')">Marquer atteint</button>
        <button v-if="o.statut === 'actif'" class="btn petit discret" @click="$emit('action', 'statut', o, 'en_pause')">Mettre en pause</button>
        <button v-if="o.statut !== 'actif'" class="btn petit" @click="$emit('action', 'statut', o, 'actif')">Réactiver</button>
      </div>
    </div>
    <div v-if="o.enfants && o.enfants.length" class="pile" style="margin-top:10px; border-left:2px solid #dbe2e6; padding-left:0">
      <NoeudObjectif v-for="e in o.enfants" :key="e.id" :o="e" :profondeur="profondeur + 1" @action="(...a) => $emit('action', ...a)"/>
    </div>
  </div>`,
};

export const VueObjectifs = {
  components: { NoeudObjectif, Icone },
  setup() {
    const d = ref(null);
    const formations = ref([]);
    async function charger() {
      d.value = await agir(() => get('/api/objectifs'));
      try { formations.value = await get('/api/formations'); } catch { formations.value = []; }
    }
    onMounted(charger);
    watch(() => etat.version, charger);

    const contexte = () => ({ niveaux: d.value.niveaux, liste: d.value.liste, formations: formations.value });
    async function ajouter(parent) {
      const v = await formulaire({ niveau: parent ? ENFANT[parent.niveau] : 'vision', parentId: parent ? parent.id : null }, contexte());
      if (v) { await agir(() => post('/api/objectifs', v), 'Objectif ajouté.'); charger(); }
    }
    async function action(type, o, valeur) {
      if (type === 'ajouter') return ajouter(o);
      if (type === 'modifier') {
        const v = await formulaire(o, contexte());
        if (v) { await agir(() => put(`/api/objectifs/${o.id}`, v), 'Objectif modifié.'); charger(); }
        return undefined;
      }
      if (type === 'supprimer') {
        const msg = o.enfants && o.enfants.length ? `Supprimer « ${o.titre} » ? Ses ${o.enfants.length} sous-objectif(s) seront rattachés au niveau supérieur.` : `Supprimer « ${o.titre} » ?`;
        if (await confirmer(msg, 'Supprimer l’objectif', 'Supprimer')) { await agir(() => del(`/api/objectifs/${o.id}`), 'Objectif supprimé.'); charger(); }
        return undefined;
      }
      if (type === 'principal') { await agir(() => put(`/api/objectifs/${o.id}`, { principal: true }), 'Objectif principal mis à jour.'); charger(); return undefined; }
      if (type === 'statut') {
        const msg = { atteint: 'Bravo ! Objectif marqué comme atteint.', en_pause: 'Objectif mis en pause, sans pénalité.', actif: 'Objectif réactivé.' }[valeur];
        await agir(() => put(`/api/objectifs/${o.id}`, { statut: valeur }), msg);
        charger();
      }
      return undefined;
    }
    const vide = computed(() => d.value && !d.value.arbre.length);
    return { d, ajouter, action, vide };
  },
  template: `
  <div class="etroit" style="max-width:900px">
    <div class="ligne entre" style="margin-bottom:12px">
      <div><h1 style="margin:0">Objectifs</h1><p class="doux" style="margin:2px 0 0">De l’ambition à l’objectif du jour. Un seul objectif principal est mis en avant sur l’accueil.</p></div>
      <button class="btn principal" @click="ajouter(null)"><Icone nom="plus" :taille="16"/>Nouvel objectif</button>
    </div>
    <div v-if="!d" class="vide">Chargement…</div>
    <div v-else-if="vide" class="carte vide">
      <p>Aucun objectif pour l’instant.</p>
      <button class="btn principal" @click="ajouter(null)">Définir mon ambition</button>
    </div>
    <div v-else class="pile">
      <NoeudObjectif v-for="o in d.arbre" :key="o.id" :o="o" @action="action"/>
    </div>
  </div>`,
};
