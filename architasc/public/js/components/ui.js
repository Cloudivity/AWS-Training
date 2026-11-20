// Composants d'interface réutilisables.
import { computed } from '../vendor/vue.esm-browser.prod.js';
import { etat, ton, fmt, lireFichier } from '../lib.js';

const ICONES = {
  tableau: '<rect x="3" y="3" width="7" height="9" rx="1"/><rect x="14" y="3" width="7" height="5" rx="1"/><rect x="14" y="12" width="7" height="9" rx="1"/><rect x="3" y="16" width="7" height="5" rx="1"/>',
  espace: '<path d="M22 12h-6l-2 3h-4l-2-3H2"/><path d="M5.5 5.1 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.5-6.9A2 2 0 0 0 16.8 4H7.2a2 2 0 0 0-1.7 1.1z"/>',
  dossier: '<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  loupe: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  calendrier: '<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M16 3v4M8 3v4M3 10h18"/>',
  bouclier: '<path d="M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z"/><path d="m9 12 2 2 4-4"/>',
  fichier: '<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5M9 13h6M9 17h6"/>',
  courriel: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="m3 7 9 6 9-6"/>',
  journal: '<path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"/>',
  reglages: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>',
  aide: '<circle cx="12" cy="12" r="9"/><path d="M9.1 9a3 3 0 0 1 5.8 1c0 2-3 3-3 3M12 17h.01"/>',
  cloche: '<path d="M18 8a6 6 0 1 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.7 21a2 2 0 0 1-3.4 0"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  telecharger: '<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3"/>',
  externe: '<path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6M15 3h6v6M10 14 21 3"/>',
  alerte: '<path d="M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/><path d="M12 9v4M12 17h.01"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 16v-4M12 8h.01"/>',
  ok: '<circle cx="12" cy="12" r="9"/><path d="m8 12 3 3 5-6"/>',
  fermer: '<path d="M18 6 6 18M6 6l12 12"/>',
  haut: '<path d="m18 15-6-6-6 6"/>',
  bas: '<path d="m6 9 6 6 6-6"/>',
  envoyer: '<path d="M22 2 11 13M22 2l-7 20-4-9-9-4z"/>',
  utilisateur: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  verrou: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
};

export const Icone = {
  props: { nom: String },
  computed: { svg() { return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICONES[this.nom] || ''}</svg>`; } },
  template: '<span style="display:inline-flex" v-html="svg"></span>',
};

export const Badge = {
  props: { code: String, libelle: String, tonForce: String },
  computed: { classe() { return this.tonForce || ton(this.code); } },
  template: '<span class="badge" :class="classe">{{ libelle || code }}</span>',
};

export const Progression = {
  props: { valeur: Number, seuil: Number },
  template: `<div class="progression" :title="'Avancement déclaré : ' + valeur + ' %' + (seuil ? ' (seuil ' + seuil + ' %)' : '')">
    <div class="jauge"><div :style="{ width: Math.max(0, Math.min(100, valeur || 0)) + '%' }"></div></div><span>{{ valeur || 0 }} %</span></div>`,
};

export const Encadre = {
  components: { Icone },
  props: { type: { type: String, default: 'info' } },
  computed: { icone() { return { info: 'info', warn: 'alerte', bad: 'alerte', ok: 'ok' }[this.type]; } },
  template: '<div class="encadre" :class="type"><Icone :nom="icone"/><div class="corps"><slot/></div></div>',
};

export const Modale = {
  components: { Icone },
  props: { titre: String, taille: String },
  emits: ['fermer'],
  template: `<div class="voile" @mousedown.self="$emit('fermer')">
    <div class="modale" :class="taille" role="dialog" aria-modal="true">
      <div class="modale-entete"><h2>{{ titre }}</h2><button class="icone-btn" @click="$emit('fermer')" aria-label="Fermer"><Icone nom="fermer"/></button></div>
      <div class="modale-corps"><slot/></div>
      <div class="modale-pied" v-if="$slots.pied"><slot name="pied"/></div>
    </div></div>`,
};

export const Vide = {
  props: { texte: { type: String, default: 'Aucun élément.' } },
  template: '<div class="vide">{{ texte }}</div>',
};

export const Personne = {
  props: { p: Object, vide: { type: String, default: 'À affecter' } },
  template: '<span v-if="p">{{ p.nom }}</span><span v-else class="vacant">{{ vide }}</span>',
};

export const ChoixPersonne = {
  props: { modelValue: String, role: String, vide: { type: String, default: '— Choisir —' }, requis: Boolean },
  emits: ['update:modelValue'],
  setup(props) {
    const personnes = computed(() => {
      const l = (etat.session && etat.session.personnes) || [];
      if (!props.role) return l;
      const roles = props.role.split(',');
      const prio = l.filter((p) => p.roles.some((r) => roles.includes(r)));
      const autres = l.filter((p) => !p.roles.some((r) => roles.includes(r)));
      return [...prio, { id: '__sep', nomComplet: '──────────', disabled: true }, ...autres];
    });
    return { personnes };
  },
  template: `<select :value="modelValue || ''" @change="$emit('update:modelValue', $event.target.value || null)" :required="requis">
    <option value="">{{ vide }}</option>
    <option v-for="p in personnes" :key="p.id" :value="p.id" :disabled="p.disabled">{{ p.nomComplet }}{{ p.fonction ? ' — ' + p.fonction : '' }}</option></select>`,
};

/** Dialogue générique piloté par etat.dialogue (voir demander()). */
export const Dialogue = {
  components: { Modale, ChoixPersonne, Encadre },
  setup() {
    const d = computed(() => etat.dialogue);
    const fermer = (val) => { const x = etat.dialogue; etat.dialogue = null; if (x) x.resolve(val); };
    const valider = () => {
      const x = etat.dialogue;
      for (const c of x.champs || []) {
        const v = x.valeurs[c.cle];
        if (c.requis && (v === '' || v === null || v === undefined || (Array.isArray(v) && !v.length))) { x.erreur = `« ${c.libelle} » est obligatoire.`; return; }
      }
      fermer(x.champs && x.champs.length ? { ...x.valeurs } : true);
    };
    const fichier = async (c, ev) => { const f = ev.target.files[0]; if (f) etat.dialogue.valeurs[c.cle] = await lireFichier(f); };
    const basculer = (c, id) => { const l = etat.dialogue.valeurs[c.cle]; const i = l.indexOf(id); if (i >= 0) l.splice(i, 1); else l.push(id); };
    const personnes = computed(() => (etat.session && etat.session.personnes) || []);
    return { d, fermer, valider, fichier, basculer, personnes };
  },
  template: `<Modale v-if="d" :titre="d.titre" :taille="d.taille" @fermer="fermer(null)">
    <p v-if="d.message" class="texte-pre" style="margin-bottom:12px">{{ d.message }}</p>
    <Encadre v-if="d.avertissement" type="warn" style="margin-bottom:12px">{{ d.avertissement }}</Encadre>
    <form @submit.prevent="valider" id="form-dialogue">
      <div class="champs">
        <div v-for="c in d.champs || []" :key="c.cle" class="champ" :class="{ large: c.large !== false && ['textarea','info','personnes','fichier'].includes(c.type) || c.large }">
          <label v-if="c.type !== 'case' && c.type !== 'info'" :class="{ requis: c.requis }">{{ c.libelle }}</label>
          <textarea v-if="c.type === 'textarea'" v-model="d.valeurs[c.cle]" :placeholder="c.placeholder"></textarea>
          <select v-else-if="c.type === 'select'" v-model="d.valeurs[c.cle]">
            <option v-if="!c.sansVide" value="">— Choisir —</option>
            <option v-for="o in c.options" :key="o.v" :value="o.v">{{ o.l }}</option>
          </select>
          <ChoixPersonne v-else-if="c.type === 'personne'" v-model="d.valeurs[c.cle]" :role="c.role"/>
          <div v-else-if="c.type === 'personnes'" style="max-height:200px;overflow:auto;border:1px solid var(--border);border-radius:6px;padding:6px 10px">
            <label class="case" v-for="p in (c.options || personnes)" :key="p.id"><input type="checkbox" :checked="d.valeurs[c.cle].includes(p.id)" @change="basculer(c, p.id)"> {{ p.nomComplet || p.nom }} <span class="muted petit">{{ p.detail || p.fonction }}</span></label>
          </div>
          <label v-else-if="c.type === 'case'" class="case"><input type="checkbox" v-model="d.valeurs[c.cle]"> {{ c.libelle }}</label>
          <input v-else-if="c.type === 'fichier'" type="file" :accept="c.accept" @change="fichier(c, $event)">
          <div v-else-if="c.type === 'info'" class="muted">{{ c.libelle }}</div>
          <input v-else :type="c.type || 'text'" v-model="d.valeurs[c.cle]" :min="c.min" :max="c.max" :step="c.step" :placeholder="c.placeholder">
          <span v-if="c.aide" class="aide">{{ c.aide }}</span>
        </div>
      </div>
    </form>
    <Encadre v-if="d.erreur" type="bad">{{ d.erreur }}</Encadre>
    <template #pied>
      <button class="btn" @click="fermer(null)">{{ d.annuler || 'Annuler' }}</button>
      <button class="btn" :class="d.danger ? 'danger' : 'primaire'" type="submit" form="form-dialogue">{{ d.bouton || 'Valider' }}</button>
    </template>
  </Modale>`,
};

export const Onglets = {
  props: { onglets: Array, actif: String },
  emits: ['changer'],
  template: `<nav class="onglets"><a v-for="o in onglets" :key="o.cle" href="#" :class="{ actif: o.cle === actif }" @click.prevent="$emit('changer', o.cle)">{{ o.libelle }}<span v-if="o.nb !== undefined && o.nb !== null" class="nb">{{ o.nb }}</span></a></nav>`,
};

/** Liste d'éléments génériques (tableau de bord, indicateurs). */
export const ListeElements = {
  props: { items: Array },
  methods: { fmt: (d) => fmt.date(d) },
  template: `<div v-if="!items || !items.length" class="vide">Aucun élément.</div>
    <ul v-else class="liste-simple"><li v-for="i in items" :key="i.cle">
      <a :href="i.lien" class="gras">{{ i.titre }}</a> <span v-if="i.enRetard" class="drapeau">en retard</span>
      <div class="petit muted"><template v-for="(d, k) in i.details" :key="k"><span v-if="k" class="sep">·</span>{{ d }}</template></div>
    </li></ul>`,
};

export const Chronologie = {
  props: { entrees: Array },
  methods: {
    fmt: (d) => fmt.dateHeure(d),
    paires(e) {
      const keys = [...new Set([...Object.keys(e.avant || {}), ...Object.keys(e.apres || {})])];
      return keys.map((k) => ({ k, avant: (e.avant || {})[k], apres: (e.apres || {})[k] })).filter((x) => x.avant !== undefined || x.apres !== undefined);
    },
    val: (v) => (v === null || v === undefined || v === '' ? '∅' : typeof v === 'object' ? JSON.stringify(v) : String(v)),
  },
  template: `<div v-if="!entrees || !entrees.length" class="vide">Aucun événement.</div>
    <ul v-else class="chrono"><li v-for="e in entrees" :key="e.id">
      <div class="quand">{{ fmt(e.date) }}<br><span v-if="e.sensible" class="badge warn plat" title="Changement sensible tracé">sensible</span></div>
      <div><div><strong>{{ e.auteur }}</strong> — {{ e.libelle }}</div>
        <div v-if="paires(e).length" class="diff"><div v-for="p in paires(e)" :key="p.k"><span class="muted">{{ p.k }} :</span>
          <span v-if="p.avant !== undefined" class="avant">{{ val(p.avant) }}</span> <span v-if="p.avant !== undefined">→</span> <span class="apres">{{ val(p.apres) }}</span></div></div>
      </div></li></ul>`,
};
