// Chapitre 3 : planification des séances, tenue de séance, décisions et compte rendu.
import { ref, reactive, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, aller, fmt, etat, changerOnglet, aujourdhui, ajouterJours, toast } from '../lib.js';
import { Badge, Icone, Vide, Onglets, Encadre, Modale, ChoixPersonne, ListeElements } from '../components/ui.js';

/* ---------------------------------------------- Confirmation d'un créneau */
const DialogueConfirmation = {
  components: { Modale, Encadre, ChoixPersonne },
  props: { demande: Object, seances: Array },
  emits: ['fermer', 'fait'],
  setup(props, { emit }) {
    const candidates = computed(() => props.seances.filter((s) => s.type === props.demande.typeComite && s.statut === 'PLANIFIEE' && s.date >= aujourdhui()));
    const proche = candidates.value.find((s) => s.date === props.demande.dateSouhaitee);
    const f = reactive({ mode: proche ? 'existante' : 'nouvelle', seanceId: proche ? proche.id : (candidates.value[0] || {}).id, date: props.demande.dateSouhaitee >= aujourdhui() ? props.demande.dateSouhaitee : ajouterJours(aujourdhui(), 7), heure: props.demande.typeComite === 'TASC' ? '14:00' : '10:00', dureeMin: props.demande.typeComite === 'TASC' ? 120 : 90, lieu: etat.session.parametres.lieuParDefaut, delegataireId: null });
    const alertes = ref([]);
    const verifier = async () => {
      const corps = f.mode === 'existante' ? { seanceId: f.seanceId } : { date: f.date, heure: f.heure, dureeMin: f.dureeMin };
      alertes.value = (await post(`/api/demandes/${props.demande.id}/verification-creneau`, corps)).alertes;
    };
    watch(f, verifier, { deep: true, immediate: true });
    const confirmer = async () => {
      const corps = f.mode === 'existante' ? { seanceId: f.seanceId } : { date: f.date, heure: f.heure, dureeMin: f.dureeMin, lieu: f.lieu, delegataireId: f.delegataireId || undefined };
      const r = await agir(() => post(`/api/demandes/${props.demande.id}/confirmation`, corps), 'Créneau confirmé : la fiche est mise à jour et les destinataires informés');
      if (r) { emit('fait'); emit('fermer'); }
    };
    return { f, candidates, alertes, confirmer, fmt };
  },
  template: `<Modale :titre="'Confirmer le créneau — ' + demande.projet.intitule" taille="large" @fermer="$emit('fermer')">
    <p><strong>{{ demande.libelleComite }}</strong> · {{ demande.dat.libelleType }} {{ demande.version.numero }} · date souhaitée <strong>{{ fmt.dateLongue(demande.dateSouhaitee) }}</strong> · {{ demande.dureeMin }} min · architecte {{ demande.dat.proprietaire }}</p>
    <label class="case"><input type="radio" value="existante" v-model="f.mode" :disabled="!candidates.length"> Affecter à une séance existante</label>
    <div v-if="f.mode === 'existante'" class="champ" style="margin-left:24px"><select v-model="f.seanceId"><option v-for="s in candidates" :key="s.id" :value="s.id">{{ s.libelleType }} du {{ fmt.date(s.date) }} à {{ s.heure }} — {{ s.lieu }} ({{ s.nbPoints }} point(s))</option></select></div>
    <label class="case"><input type="radio" value="nouvelle" v-model="f.mode"> Créer une nouvelle séance</label>
    <div v-if="f.mode === 'nouvelle'" class="champs" style="margin-left:24px">
      <div class="champ"><label>Date</label><input type="date" v-model="f.date"></div><div class="champ"><label>Heure</label><input type="time" v-model="f.heure"></div>
      <div class="champ"><label>Durée (min)</label><input type="number" step="15" v-model.number="f.dureeMin"></div><div class="champ"><label>Lieu</label><input v-model="f.lieu"></div>
      <div class="champ" v-if="demande.typeComite === 'TASC'"><label>Délégataire de la présidence</label><ChoixPersonne v-model="f.delegataireId" vide="Aucun"/></div>
    </div>
    <h4 style="margin:14px 0 6px">Chevauchements connus</h4>
    <Encadre v-for="(a, i) in alertes" :key="i" :type="a.niveau === 'ATTENTION' ? 'warn' : 'info'">{{ a.message }}</Encadre>
    <Encadre v-if="!alertes.length" type="ok">Aucun chevauchement détecté.</Encadre>
    <template #pied><button class="btn" @click="$emit('fermer')">Annuler</button><button class="btn primaire" @click="confirmer">Confirmer le créneau</button></template>
  </Modale>`,
};

/* ------------------------------------------------------- Liste / planning */
export const VueSeances = {
  components: { Badge, Icone, Vide, Onglets, Encadre, DialogueConfirmation },
  setup() {
    const onglet = ref(etat.route.query.onglet || (etat.session.droits.planifier ? 'demandes' : 'avenir'));
    const demandes = ref([]);
    const seances = ref([]);
    const confirmation = ref(null);
    const mois = ref(aujourdhui().slice(0, 7));
    const charger = async () => {
      [demandes.value, seances.value] = await Promise.all([get('/api/demandes', { aPlanifier: 1 }), get('/api/seances')]);
    };
    onMounted(charger);
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const T = aujourdhui();
    const avenir = computed(() => seances.value.filter((s) => s.date >= T && s.statut === 'PLANIFIEE'));
    const passees = computed(() => seances.value.filter((s) => s.date < T || s.statut !== 'PLANIFIEE').slice().reverse());
    const onglets = computed(() => [
      { cle: 'demandes', libelle: 'Demandes à planifier', nb: demandes.value.length },
      { cle: 'avenir', libelle: 'Séances à venir', nb: avenir.value.length },
      { cle: 'calendrier', libelle: 'Calendrier' },
      { cle: 'passees', libelle: 'Séances passées et annulées', nb: passees.value.length },
    ]);
    async function proposer(dm) {
      const v = await demander({ titre: 'Proposer une autre date', message: `Date souhaitée : ${fmt.dateLongue(dm.dateSouhaitee)}. L'architecte sera informé et pourra accepter la proposition.`, champs: [{ cle: 'date', libelle: 'Date proposée', type: 'date', requis: true }, { cle: 'commentaire', libelle: 'Commentaire', type: 'textarea' }] });
      if (v && await agir(() => post(`/api/demandes/${dm.id}/autre-date`, v), 'Proposition envoyée à l’architecte')) charger();
    }
    async function nouvelleSeance() {
      const v = await demander({ titre: 'Nouvelle séance', champs: [
        { cle: 'type', libelle: 'Type', type: 'select', requis: true, options: [{ v: 'PRE_TASC', l: 'Pré-TASC' }, { v: 'TASC', l: 'TASC' }] },
        { cle: 'date', libelle: 'Date', type: 'date', requis: true }, { cle: 'heure', libelle: 'Heure', type: 'time', valeur: '14:00' },
        { cle: 'dureeMin', libelle: 'Durée (min)', type: 'number', valeur: 120 }, { cle: 'lieu', libelle: 'Lieu', valeur: etat.session.parametres.lieuParDefaut },
        { cle: 'delegataireId', libelle: 'Délégataire de la présidence (TASC)', type: 'personne' }] });
      if (v) { const s = await agir(() => post('/api/seances', { ...v, dureeMin: Number(v.dureeMin), delegataireId: v.delegataireId || undefined }), 'Séance créée'); if (s) charger(); }
    }
    // Calendrier
    const grille = computed(() => {
      const [y, m] = mois.value.split('-').map(Number);
      const premier = new Date(y, m - 1, 1);
      const decal = (premier.getDay() + 6) % 7;
      const jours = [];
      for (let i = -decal; i < 42 - decal; i++) {
        const d = new Date(y, m - 1, 1 + i);
        const iso = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
        jours.push({ iso, n: d.getDate(), hors: d.getMonth() !== m - 1, evts: seances.value.filter((s) => s.date === iso) });
      }
      return jours;
    });
    const libMois = computed(() => { const [y, m] = mois.value.split('-').map(Number); return new Date(y, m - 1, 1).toLocaleDateString('fr-FR', { month: 'long', year: 'numeric' }); });
    const decaler = (n) => { const [y, m] = mois.value.split('-').map(Number); const d = new Date(y, m - 1 + n, 1); mois.value = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`; };
    return { onglet, onglets, changer, demandes, seances, avenir, passees, confirmation, charger, proposer, nouvelleSeance, fmt, aller, etat, grille, libMois, decaler, T };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Séances et planification</h1><div class="sous-titre">Le secrétariat consulte les demandes, fixe le créneau ou propose une autre date, affecte une séance et ordonne les dossiers.</div></div>
      <div class="actions"><button v-if="etat.session.droits.planifier" class="btn primaire" @click="nouvelleSeance"><Icone nom="plus"/>Nouvelle séance</button></div></div>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>

    <div v-if="onglet === 'demandes'" class="carte">
      <Encadre type="info" style="margin:12px">Une demande envoyée seule ne vaut pas confirmation : la confirmation met à jour la fiche du projet et informe les destinataires (invitation .ics).</Encadre>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Comité</th><th>Projet</th><th>Livrable</th><th>Architecte</th><th>Date souhaitée</th><th>Durée</th><th>État</th><th></th></tr></thead>
        <tbody><tr v-for="dm in demandes" :key="dm.id" :class="{ retard: dm.enRetard }">
          <td class="gras">{{ dm.libelleComite }}</td><td><span class="etiquette">{{ dm.projet.id }}</span><br>{{ dm.projet.intitule }}</td>
          <td><a :href="'#/dats/' + dm.dat.id + '?onglet=passages'">{{ dm.dat.libelleType }} {{ dm.version.numero }}</a><div class="petit muted">{{ dm.dat.titre }}</div></td><td>{{ dm.dat.proprietaire }}</td>
          <td class="nowrap">{{ fmt.date(dm.dateSouhaitee) }}<div class="petit" :class="dm.enRetard ? 'drapeau' : 'muted'">{{ dm.enRetard ? 'dépassée' : fmt.relatif(dm.dateSouhaitee) }}</div><div v-if="dm.dateProposee" class="petit muted">proposée : {{ fmt.date(dm.dateProposee) }}</div></td>
          <td>{{ dm.dureeMin }} min</td><td><Badge :code="dm.statut" :libelle="dm.libelleStatut"/><div class="petit muted">demandée le {{ fmt.date(dm.dateDemande) }}</div></td>
          <td class="nowrap"><template v-if="dm.droits.planifier"><button class="btn petit primaire" @click="confirmation = dm">Confirmer</button> <button class="btn petit" @click="proposer(dm)">Autre date</button></template></td>
        </tr><tr v-if="!demandes.length"><td colspan="8"><Vide texte="Aucune demande en attente de planification."/></td></tr></tbody></table></div>
    </div>

    <div v-if="onglet === 'avenir' || onglet === 'passees'" class="carte"><div class="tableau-conteneur"><table class="tableau">
      <thead><tr><th>Date</th><th>Comité</th><th>Lieu</th><th>Présidence</th><th class="num">Dossiers</th><th>État</th><th>Compte rendu</th></tr></thead>
      <tbody><tr v-for="s in (onglet === 'avenir' ? avenir : passees)" :key="s.id" class="cliquable" @click="aller('/seances/' + s.id)" :class="{ attenue: s.statut === 'ANNULEE' }">
        <td class="nowrap gras">{{ fmt.date(s.date) }} {{ s.heure }}<div class="petit muted">{{ fmt.relatif(s.date) }}</div></td><td>{{ s.libelleType }}</td><td>{{ s.lieu }}</td><td>{{ s.president || '—' }}</td>
        <td class="num">{{ s.nbPoints }}</td><td><Badge :code="s.statut" :libelle="s.libelleStatut"/></td><td><Badge v-if="s.statut === 'TENUE'" :code="s.crStatut === 'BROUILLON' ? 'BROUILLON_CR' : s.crStatut" :libelle="s.libelleCr"/></td>
      </tr><tr v-if="!(onglet === 'avenir' ? avenir : passees).length"><td colspan="7"><Vide/></td></tr></tbody></table></div></div>

    <div v-if="onglet === 'calendrier'" class="carte"><div class="carte-entete"><button class="btn petit" @click="decaler(-1)">‹</button><h3 style="text-align:center;text-transform:capitalize">{{ libMois }}</h3><button class="btn petit" @click="decaler(1)">›</button></div>
      <div class="calendrier"><div v-for="j in ['Lun','Mar','Mer','Jeu','Ven','Sam','Dim']" :key="j" class="jsem">{{ j }}</div>
        <div v-for="j in grille" :key="j.iso" class="jour" :class="{ hors: j.hors, aujourdhui: j.iso === T }"><div>{{ j.n }}</div>
          <a v-for="e in j.evts" :key="e.id" class="evt" :class="{ tasc: e.type === 'TASC', annulee: e.statut === 'ANNULEE' }" :href="'#/seances/' + e.id" :title="e.libelleType + ' ' + e.heure + ' — ' + e.nbPoints + ' dossier(s)'">{{ e.heure }} {{ e.libelleType }} ({{ e.nbPoints }})</a></div></div></div>

    <DialogueConfirmation v-if="confirmation" :demande="confirmation" :seances="seances" @fermer="confirmation = null" @fait="charger"/>
  </div>`,
};

/* -------------------------------------------------------- Décision TASC */
const DialogueDecision = {
  components: { Modale, Encadre, ChoixPersonne, Badge },
  props: { point: Object, seance: Object },
  emits: ['fermer', 'fait'],
  setup(props, { emit }) {
    const f = reactive({ issue: 'VALIDE', motifs: '', suite: '', reserves: [], echeanceNouveauPassage: ajouterJours(props.seance.date, 45) });
    const ajouter = () => f.reserves.push({ libelle: '', responsableId: null, echeance: ajouterJours(props.seance.date, 60), autoriteId: props.seance.presidentId || null });
    watch(() => f.issue, (v) => { if (v === 'VALIDE_RESERVE' && !f.reserves.length) ajouter(); });
    const enregistrer = async () => {
      const corps = { issue: f.issue, motifs: f.motifs, suite: f.suite, reserves: f.issue === 'VALIDE_RESERVE' ? f.reserves : [], echeanceNouveauPassage: f.echeanceNouveauPassage };
      const r = await agir(() => post(`/api/demandes/${props.point.demandeId}/decision`, corps), 'Décision enregistrée');
      if (r) { emit('fait'); emit('fermer'); }
    };
    const issues = etat.session.referentiels.issues;
    return { f, ajouter, enregistrer, issues };
  },
  template: `<Modale :titre="'Décision — ' + point.projet.intitule + ' · ' + point.dat.libelle + ' ' + point.version.numero" taille="large" @fermer="$emit('fermer')">
    <template v-if="point.controle"><Encadre v-for="(m, i) in point.controle.motifs" :key="i" :type="m.niveau === 'BLOQUANT' ? 'bad' : 'warn'">{{ m.message }}</Encadre>
      <Encadre v-if="point.controle.ok" type="ok">Contrôle avant présentation satisfait.</Encadre></template>
    <div class="champ" style="margin-top:12px"><label class="requis">Issue pour la version examinée</label>
      <div class="ligne-flex"><label class="case" v-for="(l, k) in issues" :key="k"><input type="radio" :value="k" v-model="f.issue"> {{ l }}</label></div>
      <span class="aide">Un dossier ajourné reste sans décision : utilisez « Ajourner » depuis l'ordre du jour.</span></div>
    <div class="champ"><label :class="{ requis: f.issue !== 'VALIDE' }">Motifs</label><textarea v-model="f.motifs"></textarea></div>
    <div class="champ"><label>Suite à donner</label><textarea v-model="f.suite" style="min-height:50px"></textarea></div>
    <div v-if="f.issue === 'NON_VALIDE'" class="champ"><label>Échéance du nouveau passage (action créée pour l'architecte)</label><input type="date" v-model="f.echeanceNouveauPassage"></div>
    <div v-if="f.issue === 'VALIDE_RESERVE'"><h4 style="margin:8px 0">Réserves (libellé, responsable, échéance, autorité de levée)</h4>
      <div v-for="(r, i) in f.reserves" :key="i" class="carte" style="padding:10px;margin-bottom:8px">
        <div class="champ"><label class="requis">Libellé</label><input v-model="r.libelle"></div>
        <div class="champs"><div class="champ"><label class="requis">Responsable</label><ChoixPersonne v-model="r.responsableId"/></div><div class="champ"><label class="requis">Échéance</label><input type="date" v-model="r.echeance"></div>
          <div class="champ"><label class="requis">Autorité de levée</label><ChoixPersonne v-model="r.autoriteId" role="PRESIDENCE,SSI,RESP_DEPT"/></div><div class="champ" style="justify-content:flex-end"><button class="btn lien" @click="f.reserves.splice(i, 1)">Retirer cette réserve</button></div></div></div>
      <button class="btn petit" @click="ajouter">+ Ajouter une réserve</button></div>
    <template #pied><button class="btn" @click="$emit('fermer')">Annuler</button><button class="btn primaire" @click="enregistrer">Entériner la décision</button></template>
  </Modale>`,
};

/* ---------------------------------------------------------------- Séance */
export const VueSeance = {
  props: { id: String },
  components: { Badge, Icone, Vide, Onglets, Encadre, Modale, ChoixPersonne, DialogueDecision },
  setup(props) {
    const d = ref(null);
    const onglet = ref(etat.route.query.onglet || 'odj');
    const decision = ref(null);
    const presences = reactive({});
    const observations = ref('');
    const charger = async () => {
      d.value = await get(`/api/seances/${props.id}`);
      for (const k of Object.keys(presences)) delete presences[k];
      for (const i of d.value.invites) presences[i.id] = d.value.seance.presents.includes(i.id) ? 'P' : d.value.seance.excuses.includes(i.id) ? 'E' : '';
      for (const id of [...d.value.seance.presents, ...d.value.seance.excuses]) if (!(id in presences)) presences[id] = d.value.seance.presents.includes(id) ? 'P' : 'E';
      observations.value = d.value.cr.observations;
    };
    onMounted(() => charger().catch((e) => { d.value = { erreur: e.message }; }));
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const onglets = computed(() => d.value && d.value.seance ? [
      { cle: 'odj', libelle: 'Ordre du jour', nb: d.value.points.length },
      { cle: 'presences', libelle: 'Participants', nb: d.value.seance.presents.length || null },
      { cle: 'actions', libelle: 'Actions', nb: d.value.actions.length },
      { cle: 'cr', libelle: 'Compte rendu' },
    ] : []);
    const r = async (fn, msg) => { const x = await agir(fn, msg); if (x !== undefined) await charger(); return x; };
    const ouvert = computed(() => d.value && d.value.seance.statut === 'PLANIFIEE' && d.value.droits.planifier);
    const actifs = computed(() => d.value ? d.value.points.filter((p) => p.statut === 'CONFIRMEE') : []);
    function deplacer(p, sens) {
      const ids = actifs.value.map((x) => x.demandeId);
      const i = ids.indexOf(p.demandeId);
      const j = i + sens;
      if (j < 0 || j >= ids.length) return;
      [ids[i], ids[j]] = [ids[j], ids[i]];
      r(() => post(`/api/seances/${props.id}/ordre`, { demandeIds: ids }));
    }
    const examiner = (p) => r(() => post(`/api/seances/${props.id}/points/${p.demandeId}`, { action: 'EXAMINE' }), 'Point examiné');
    async function retirer(p) {
      const v = await demander({ titre: "Retirer le point de l'ordre du jour", message: 'Le point pourra être réinscrit sans ressaisir le projet.', champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }], bouton: 'Retirer', danger: true });
      if (v) r(() => post(`/api/seances/${props.id}/points/${p.demandeId}`, { action: 'RETIRE', ...v }), 'Point retiré');
    }
    async function reporterPoint(p) {
      const v = await demander({ titre: 'Reporter le point', message: 'Le créneau initial, le motif et le nouveau créneau sont conservés ; les invités reçoivent la mise à jour.', champs: [
        { cle: 'seanceCibleId', libelle: 'Séance cible', type: 'select', options: d.value.seancesCibles.map((s) => ({ v: s.id, l: `${s.libelleType} du ${fmt.date(s.date)} ${s.heure}` })), aide: 'Laisser vide pour remettre la demande dans les demandes à planifier.' },
        { cle: 'motif', libelle: 'Motif du report', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/seances/${props.id}/points/${p.demandeId}`, { action: 'REPORTE', seanceCibleId: v.seanceCibleId || undefined, motif: v.motif }), 'Point reporté');
    }
    async function ajourner(p) {
      const v = await demander({ titre: 'Ajourner le dossier', message: 'Un dossier ajourné reste sans décision, avec motif et suite à donner.', champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }, { cle: 'suite', libelle: 'Suite à donner', type: 'textarea', requis: true }], bouton: 'Ajourner' });
      if (v) r(() => post(`/api/demandes/${p.demandeId}/ajournement`, v), 'Dossier ajourné');
    }
    const reinscrire = (p) => r(() => post(`/api/demandes/${p.demandeId}/reinscription`, {}), 'Point réinscrit dans les demandes à planifier');
    async function modifier() {
      const s = d.value.seance;
      const v = await demander({ titre: 'Modifier la séance', champs: [{ cle: 'heure', libelle: 'Heure', type: 'time', valeur: s.heure }, { cle: 'dureeMin', libelle: 'Durée (min)', type: 'number', valeur: s.dureeMin }, { cle: 'lieu', libelle: 'Lieu', valeur: s.lieu, large: true },
        { cle: 'presidentId', libelle: 'Président', type: 'personne', role: 'PRESIDENCE', valeur: s.presidentId }, { cle: 'delegataireId', libelle: 'Délégataire', type: 'personne', valeur: s.delegataireId }] });
      if (v) r(() => put(`/api/seances/${props.id}`, { ...v, dureeMin: Number(v.dureeMin), _rev: s._rev }), 'Séance modifiée');
    }
    async function reporterSeance() {
      const v = await demander({ titre: 'Reporter la séance', message: 'Chaque dossier inscrit conserve son créneau initial et le motif ; les invités reçoivent la mise à jour.', champs: [{ cle: 'date', libelle: 'Nouvelle date', type: 'date', requis: true }, { cle: 'heure', libelle: 'Heure', type: 'time', valeur: d.value.seance.heure }, { cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/seances/${props.id}/report`, v), 'Séance reportée');
    }
    async function annulerSeance() {
      const v = await demander({ titre: 'Annuler la séance', message: "Les dossiers sont retirés de l'ordre du jour, retournent dans les demandes à planifier, et les invités sont avertis.", champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }], bouton: 'Annuler la séance', danger: true, annuler: 'Retour' });
      if (v) r(() => post(`/api/seances/${props.id}/annulation`, v), 'Séance annulée');
    }
    const cloturer = () => r(() => post(`/api/seances/${props.id}/cloture`, {}), 'Séance clôturée');
    const enregistrerPresences = () => r(() => post(`/api/seances/${props.id}/presences`, { presents: Object.keys(presences).filter((k) => presences[k] === 'P'), excuses: Object.keys(presences).filter((k) => presences[k] === 'E'), _rev: d.value.seance._rev }), 'Feuille de présence enregistrée');
    const ajoutPresent = ref(null);
    const ajouterParticipant = () => { if (ajoutPresent.value) { presences[ajoutPresent.value] = 'P'; ajoutPresent.value = null; } };
    const nomDe = (id) => (etat.session.personnes.find((p) => p.id === id) || {}).nomComplet || id;
    async function nouvelleAction() {
      const projets = [...new Map(d.value.points.map((p) => [p.projet.id, p.projet])).values()];
      const v = await demander({ titre: 'Nouvelle action de séance', champs: [
        { cle: 'projetId', libelle: 'Projet', type: 'select', requis: true, options: projets.map((p) => ({ v: p.id, l: `${p.id} — ${p.intitule}` })) },
        { cle: 'responsableId', libelle: 'Responsable', type: 'personne', requis: true }, { cle: 'libelle', libelle: 'Action', type: 'textarea', requis: true }, { cle: 'echeance', libelle: 'Échéance', type: 'date', requis: true }] });
      if (v) r(() => post('/api/actions', { ...v, seanceId: props.id }), 'Action créée');
    }
    const majCR = () => r(() => put(`/api/seances/${props.id}/cr`, { observations: observations.value, _rev: d.value.seance._rev }), 'Compte rendu enregistré');
    const soumettreCR = () => r(() => post(`/api/seances/${props.id}/cr/soumission`), 'Compte rendu soumis au visa');
    const viserCR = () => r(() => post(`/api/seances/${props.id}/cr/visa`, {}), 'Compte rendu visé');
    async function renvoyerCR() {
      const v = await demander({ titre: 'Renvoyer le compte rendu au secrétariat', champs: [{ cle: 'commentaire', libelle: 'Corrections attendues', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/seances/${props.id}/cr/visa`, { refuser: true, ...v }), 'Compte rendu renvoyé');
    }
    async function publierCR() {
      const x = await agir(() => post(`/api/seances/${props.id}/cr/publication`));
      if (x) { toast(x.ok ? 'CR publié : PDF déposé et lien partagé aux personnes habilitées' : `Publication en erreur : ${x.erreur}`, x.ok ? 'succes' : 'erreur', 7000); charger(); }
    }
    const niveau = (n) => (n === 'BLOQUANT' ? 'bad' : 'warn');
    return { d, onglet, onglets, changer, decision, presences, observations, charger, ouvert, actifs, deplacer, examiner, retirer, reporterPoint, ajourner, reinscrire, modifier, reporterSeance, annulerSeance, cloturer, enregistrerPresences, ajoutPresent, ajouterParticipant, nomDe, nouvelleAction, majCR, soumettreCR, viserCR, renvoyerCR, publierCR, fmt, etat, niveau };
  },
  template: `<div>
    <Encadre v-if="d && d.erreur" type="bad">{{ d.erreur }}</Encadre>
    <template v-if="d && d.seance">
    <div class="fil"><a href="#/seances">Séances</a> › {{ d.seance.id }}</div>
    <div class="entete"><div class="titres"><h1>{{ d.seance.libelleType }} du {{ fmt.dateLongue(d.seance.date) }} à {{ d.seance.heure }}</h1>
      <div class="sous-titre ligne-flex"><Badge :code="d.seance.statut" :libelle="d.seance.libelleStatut"/><span>{{ d.seance.lieu }}</span><span class="sep">·</span><span>{{ d.seance.dureeMin }} min</span><span v-if="d.seance.president" class="sep">·</span><span v-if="d.seance.president">Présidence : {{ d.seance.president }}<span v-if="d.seance.delegataire"> (délégataire : {{ d.seance.delegataire }})</span></span>
        <span v-if="d.seance.motifAnnulation" class="drapeau">Annulée : {{ d.seance.motifAnnulation }}</span></div>
      <div v-for="(x, i) in d.seance.reports" :key="i" class="petit muted">Reportée du {{ fmt.date(x.ancienneDate) }} {{ x.ancienneHeure }} au {{ fmt.date(x.nouvelleDate) }} — {{ x.motif }}</div></div>
      <div class="actions"><a class="btn" :href="'/api/seances/' + d.seance.id + '/ics'"><Icone nom="calendrier"/>.ics</a>
        <template v-if="ouvert"><button class="btn" @click="modifier">Modifier</button><button class="btn" @click="reporterSeance">Reporter</button><button class="btn danger" @click="annulerSeance">Annuler</button><button class="btn primaire" @click="cloturer">Clôturer la séance</button></template></div></div>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>

    <div v-if="onglet === 'odj'">
      <Vide v-if="!d.points.length" texte="Aucun dossier inscrit à cette séance."/>
      <div v-for="(p, i) in d.points" :key="p.demandeId" class="point-odj">
        <div class="ligne-flex" style="align-items:flex-start">
          <div class="num">{{ p.ordre || '–' }}</div>
          <div class="ecart"><div class="gras"><a :href="'#/projets/' + p.projet.id">{{ p.projet.intitule }}</a> — <a :href="'#/dats/' + p.dat.id">{{ p.dat.libelle }} {{ p.version ? p.version.numero : '' }}</a> <span class="muted petit">{{ p.dat.titre }}</span></div>
            <div class="petit muted">Architecte : {{ p.dat.architecte }} · {{ p.dureeMin }} min · {{ p.ordreDuJour }}</div>
            <div class="petit" v-if="p.version"><a v-if="p.version.lienSource" :href="p.version.lienSource" target="_blank" rel="noopener"><Icone nom="externe"/> Version prévue (SharePoint)</a> <a v-if="p.version.document" :href="p.version.document.lien" target="_blank" style="margin-left:10px"><Icone nom="fichier"/> Copie figée</a> <span v-if="p.version.ecartSource" class="drapeau">source modifiée</span></div>
            <div v-if="p.avis.length" class="petit" style="margin-top:4px">Avis : <span v-for="a in p.avis" :key="a.id" style="margin-right:8px">{{ a.relecteur ? a.relecteur.nom : '' }} <Badge :code="a.statut" :libelle="a.libelleStatut"/></span> · {{ p.remarques }} remarque(s)</div>
            <div v-if="p.controle" style="margin-top:6px"><Badge :tonForce="p.controle.ok ? 'ok' : 'bad'" :libelle="p.controle.ok ? 'Contrôle satisfait' : 'Présentation bloquée'"/> <span v-for="(m, k) in p.controle.motifs" :key="k" class="petit" style="display:block"><Badge :tonForce="niveau(m.niveau)" :libelle="m.niveau === 'BLOQUANT' ? 'Bloquant' : 'Vigilance'"/> {{ m.message }}</span></div>
            <div v-if="p.decision" style="margin-top:6px"><Badge :code="p.decision.issue" :libelle="p.decision.libelle"/> <span class="petit">{{ p.decision.motifs }}</span><div v-for="res in p.decision.reserves" :key="res.id" class="petit muted">Réserve : {{ res.libelle }} ({{ res.responsable }}, {{ fmt.date(res.echeance) }})</div></div>
            <div v-if="p.ajournement" class="petit" style="margin-top:6px"><Badge code="AJOURNEE" libelle="Ajourné"/> {{ p.ajournement.motif }} — suite : {{ p.ajournement.suite }}</div>
            <div v-if="p.retrait" class="petit" style="margin-top:6px"><Badge code="RETIREE" libelle="Retiré"/> {{ p.retrait.motif }}</div>
            <div v-if="p.statut === 'REPORTEE'" class="petit" style="margin-top:6px"><Badge code="CONTRE_PROPOSITION" libelle="Reporté"/> {{ p.reports[p.reports.length - 1] && p.reports[p.reports.length - 1].motif }}</div>
          </div>
          <div style="text-align:right"><Badge :code="p.statut" :libelle="p.libelleStatut"/>
            <div class="actions" style="margin-top:8px;justify-content:flex-end">
              <template v-if="ouvert && p.statut === 'CONFIRMEE'">
                <button class="icone-btn" title="Monter" @click="deplacer(p, -1)"><Icone nom="haut"/></button><button class="icone-btn" title="Descendre" @click="deplacer(p, 1)"><Icone nom="bas"/></button>
                <button v-if="d.seance.type === 'PRE_TASC'" class="btn petit primaire" @click="examiner(p)">Examiné</button>
                <button v-if="d.seance.type === 'TASC' && d.droits.decider" class="btn petit primaire" @click="decision = p">Décision</button>
                <button v-if="d.seance.type === 'TASC'" class="btn petit" @click="ajourner(p)">Ajourner</button>
                <button class="btn petit" @click="reporterPoint(p)">Reporter</button><button class="btn petit danger" @click="retirer(p)">Retirer</button></template>
              <button v-if="d.seance.statut === 'PLANIFIEE' && p.statut === 'CONFIRMEE' && d.seance.type === 'TASC' && d.droits.decider && !ouvert" class="btn petit primaire" @click="decision = p">Décision</button>
              <button v-if="p.peutReinscrire" class="btn petit" @click="reinscrire(p)">Réinscrire</button>
            </div></div>
        </div></div>
    </div>

    <div v-if="onglet === 'presences'" class="carte"><div class="carte-entete"><h3>Feuille de présence</h3><button v-if="d.droits.planifier && d.seance.statut !== 'ANNULEE'" class="btn primaire" @click="enregistrerPresences">Enregistrer</button></div>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Participant</th><th>Présent</th><th>Excusé</th><th>Non renseigné</th></tr></thead><tbody>
        <tr v-for="(v, id) in presences" :key="id"><td>{{ nomDe(id) }}</td><td><input type="radio" :name="'p' + id" value="P" v-model="presences[id]" :disabled="!d.droits.planifier"></td><td><input type="radio" :name="'p' + id" value="E" v-model="presences[id]" :disabled="!d.droits.planifier"></td><td><input type="radio" :name="'p' + id" value="" v-model="presences[id]" :disabled="!d.droits.planifier"></td></tr></tbody></table></div>
      <div v-if="d.droits.planifier" class="carte-corps ligne-flex"><ChoixPersonne v-model="ajoutPresent" vide="Ajouter un participant…"/><button class="btn" @click="ajouterParticipant">Ajouter</button></div></div>

    <div v-if="onglet === 'actions'" class="carte"><div class="carte-entete"><h3>Actions décidées en séance</h3><button v-if="d.droits.planifier" class="btn primaire" @click="nouvelleAction"><Icone nom="plus"/>Nouvelle action</button></div>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Action</th><th>Projet</th><th>Responsable</th><th>Échéance</th><th>État</th></tr></thead><tbody>
        <tr v-for="a in d.actions" :key="a.id" :class="{ retard: a.enRetard }"><td>{{ a.libelle }}<div class="petit muted">{{ a.origine }}</div></td><td>{{ a.projetId }}</td><td>{{ a.responsable }}</td><td>{{ fmt.date(a.echeance) }}</td><td><Badge :code="a.statut" :libelle="a.libelleStatut"/></td></tr>
        <tr v-if="!d.actions.length"><td colspan="5"><Vide/></td></tr></tbody></table></div></div>

    <div v-if="onglet === 'cr'">
      <div class="carte"><div class="carte-entete"><h3>Compte rendu</h3><Badge :code="d.cr.statut === 'BROUILLON' ? 'BROUILLON_CR' : d.cr.statut" :libelle="d.cr.libelleStatut"/>
        <button v-if="d.cr.droits.soumettre" class="btn primaire" @click="soumettreCR">Soumettre au visa</button>
        <button v-if="d.cr.droits.viser" class="btn succes" @click="viserCR">Viser</button><button v-if="d.cr.droits.renvoyer" class="btn" @click="renvoyerCR">Renvoyer</button>
        <button v-if="d.cr.droits.publier" class="btn primaire" @click="publierCR">{{ d.cr.statut === 'EN_ERREUR' ? 'Reprendre la publication' : 'Générer le PDF et publier' }}</button></div>
        <div class="carte-corps">
          <Encadre v-if="d.seance.statut === 'PLANIFIEE'" type="info">Le compte rendu se prépare après la clôture de la séance. Il est ensuite visé par la présidence, puis publié en PDF (avec un extrait par projet lorsque les périmètres d'accès diffèrent).</Encadre>
          <Encadre v-if="d.cr.erreur" type="bad">{{ d.cr.erreur }}</Encadre>
          <div v-if="d.cr.document || d.cr.extraits.length" class="encadre ok" style="margin-bottom:12px"><div class="corps"><strong>Documents publiés</strong>
            <div v-if="d.cr.document"><a :href="d.cr.document.lien" target="_blank"><Icone nom="fichier"/> {{ d.cr.document.nom }}</a> <span class="petit muted">{{ d.cr.document.url }}</span></div>
            <div v-for="e in d.cr.extraits" :key="e.projetId"><a :href="e.document.lien" target="_blank"><Icone nom="fichier"/> Extrait {{ e.projetId }}</a></div></div></div>
          <dl class="kv"><dt>Présents</dt><dd>{{ d.cr.contenu.presents.join(', ') || '—' }}</dd><dt>Excusés</dt><dd>{{ d.cr.contenu.excuses.join(', ') || '—' }}</dd><dt v-if="d.cr.visePar">Visa</dt><dd v-if="d.cr.visePar">{{ d.cr.visePar }} le {{ fmt.dateHeure(d.cr.dateVisa) }}</dd></dl>
          <table class="tableau" style="margin-top:12px"><thead><tr><th>Projet</th><th>Livrable</th><th>Résultat</th><th>Motifs / suite</th><th>Réserves</th></tr></thead><tbody>
            <tr v-for="(p, i) in d.cr.contenu.points" :key="i"><td>{{ p.projet }}</td><td>{{ p.dat }}</td><td><Badge :code="p.issue || ''" :libelle="p.resultat"/></td><td class="petit">{{ p.motifs }}<div v-if="p.suite" class="muted">Suite : {{ p.suite }}</div></td>
              <td class="petit"><div v-for="(r, k) in p.reserves" :key="k">{{ r.libelle }} — {{ r.responsable }}, {{ fmt.date(r.echeance) }}</div></td></tr></tbody></table>
          <div class="champ" style="margin-top:14px"><label>Observations</label><textarea v-model="observations" :disabled="!d.cr.droits.modifier"></textarea></div>
          <button v-if="d.cr.droits.modifier" class="btn" @click="majCR">Enregistrer les observations</button>
          <details v-if="d.cr.historique.length" style="margin-top:12px"><summary class="petit" style="cursor:pointer">Historique du compte rendu</summary><ul class="liste-simple"><li v-for="(h, i) in d.cr.historique" :key="i" class="petit">{{ fmt.dateHeure(h.date) }} — {{ h.parNom }} — {{ h.action }} {{ h.detail }}</li></ul></details>
        </div></div>
    </div>
    <DialogueDecision v-if="decision" :point="decision" :seance="d.seance" @fermer="decision = null" @fait="charger"/>
    </template>
  </div>`,
};
