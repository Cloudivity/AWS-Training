// Recherche, boîte d'envoi et journal d'audit.
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, fmt, etat, aller } from '../lib.js';
import { Badge, Icone, Vide, Encadre, Chronologie } from '../components/ui.js';

export const VueRecherche = {
  components: { Badge, Icone, Vide, Encadre },
  setup() {
    const q = reactive({ q: etat.route.query.q || '', typeDat: '', ficheType: '', ficheStatut: '', decision: '', du: '', au: '', archives: '' });
    const res = ref(null);
    const chercher = async () => {
      const etatFiche = q.ficheStatut ? (q.ficheType ? `${q.ficheType}:${q.ficheStatut}` : q.ficheStatut) : '';
      res.value = await get('/api/recherche', { q: q.q, typeDat: q.typeDat, etatFiche, decision: q.decision, du: q.du, au: q.au, archives: q.archives });
    };
    onMounted(chercher);
    const R = computed(() => etat.session.referentiels);
    return { q, res, chercher, R, etat };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Recherche</h1><div class="sous-titre">Par nom ou code projet, référence DPO (si habilité), responsable solution, architecte, chef de projet ou SSI. Les filtres se combinent.</div></div></div>
    <form class="carte" @submit.prevent="chercher" style="margin-bottom:16px"><div class="carte-corps">
      <div class="filtres" style="margin:0">
        <div class="champ" style="flex:1;min-width:260px"><label>Texte</label><input v-model="q.q" placeholder="ex. Citrix, PRJ-2026-014, Chevalier, Benali, DPO-2026-0147"></div>
        <div class="champ"><label>Type de DAT</label><select v-model="q.typeDat"><option value="">Tous</option><option v-for="t in R.typesDat" :key="t" :value="t">{{ etat.session.parametres.typesDat[t].libelle }}</option></select></div>
        <div class="champ"><label>Fiche</label><select v-model="q.ficheType"><option value="">Toute fiche</option><option v-for="(l, k) in R.typesFiche" :key="k" :value="k">{{ l }}</option></select></div>
        <div class="champ"><label>État de fiche</label><select v-model="q.ficheStatut"><option value="">Indifférent</option><option value="PAS_FAITE">Pas faite</option><option v-for="(l, k) in R.statutsFiche" :key="k" :value="k">{{ l }}</option></select></div>
        <div class="champ"><label>Dernière décision</label><select v-model="q.decision"><option value="">Indifférente</option><option v-for="(l, k) in R.issues" :key="k" :value="k">{{ l }}</option><option value="AUCUNE">Jamais examiné</option></select></div>
        <div class="champ"><label>Comité entre le</label><input type="date" v-model="q.du"></div><div class="champ"><label>et le</label><input type="date" v-model="q.au"></div>
        <label class="case"><input type="checkbox" v-model="q.archives" true-value="true" false-value=""> Inclure les archivés</label>
        <button class="btn primaire" type="submit"><Icone nom="loupe"/>Rechercher</button></div></div></form>
    <p v-if="res" class="muted">{{ res.total }} projet(s) trouvé(s) dans votre périmètre.</p>
    <Vide v-if="res && !res.total" texte="Aucun résultat dans votre périmètre."/>
    <div v-for="r in (res ? res.resultats : [])" :key="r.projet.id" class="carte"><div class="carte-corps">
      <div class="ligne-flex"><a :href="r.projet.lien" class="gras" style="font-size:15px">{{ r.projet.intitule }}</a><span class="etiquette">{{ r.projet.id }}</span><span v-if="r.projet.statut === 'ARCHIVE'" class="badge plat">Archivé</span><span class="muted petit">{{ r.projet.entite }} · architecte {{ r.projet.architecte }}</span></div>
      <div class="petit" style="margin:6px 0"><span v-for="x in r.raisons" :key="x" class="chip">{{ x }}</span></div>
      <div><a v-for="dt in r.dats" :key="dt.id" :href="dt.lien" class="chip"><strong>{{ dt.libelle }}</strong> · {{ dt.etape }}<span v-if="dt.decision"> · {{ dt.decision }}</span></a></div>
    </div></div>
  </div>`,
};

export const VueCourriels = {
  props: { id: String },
  components: { Badge, Icone, Vide, Encadre },
  setup(props) {
    const liste = ref([]);
    const courant = ref(null);
    const filtres = reactive({ statut: '', mes: '' });
    const charger = async () => { liste.value = await get('/api/courriels', filtres); };
    const ouvrir = async (id) => { courant.value = await get(`/api/courriels/${id}`); };
    onMounted(async () => { await charger(); if (props.id) ouvrir(props.id); });
    return { liste, courant, filtres, charger, ouvrir, fmt, aller };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Courriels envoyés</h1><div class="sous-titre">Boîte d'envoi simulée : chaque envoi ou échec est journalisé ; une relance n'envoie jamais de doublon. Les messages sont téléchargeables au format .eml.</div></div></div>
    <div class="filtres"><div class="champ"><label>État</label><select v-model="filtres.statut" @change="charger"><option value="">Tous</option><option value="ENVOYE">Envoyés</option><option value="ECHEC">En échec</option></select></div>
      <label class="case"><input type="checkbox" v-model="filtres.mes" true-value="1" false-value="" @change="charger"> Reçus par moi</label></div>
    <div class="grille g2">
      <div class="carte"><div class="tableau-conteneur" style="max-height:72vh;overflow:auto"><table class="tableau"><tbody>
        <tr v-for="c in liste" :key="c.id" class="cliquable" @click="ouvrir(c.id)" :style="courant && courant.id === c.id ? 'background:var(--primary-soft)' : ''">
          <td><div class="gras">{{ c.objet }}</div><div class="petit muted">{{ c.libelleDate }} · {{ c.type }} · {{ c.nbDestinataires }} destinataire(s)<span v-if="c.tentatives > 1"> · {{ c.tentatives }} tentatives</span></div></td>
          <td class="etroit"><Badge :code="c.statut" :libelle="c.statut === 'ENVOYE' ? 'Envoyé' : 'Échec'"/></td></tr>
        <tr v-if="!liste.length"><td><Vide/></td></tr></tbody></table></div></div>
      <div class="carte" v-if="courant"><div class="carte-entete"><h3>{{ courant.objet }}</h3><a class="btn petit" :href="'/api/courriels/' + courant.id + '/eml'"><Icone nom="telecharger"/>.eml</a></div>
        <div class="carte-corps">
          <Encadre v-if="courant.statut === 'ECHEC'" type="bad">Échec d'envoi ({{ courant.tentatives }} tentative(s)) : {{ courant.derniereErreur }}</Encadre>
          <div class="apercu-courriel"><div class="ligne"><span class="muted">De</span><span>{{ courant.de.nom }} &lt;{{ courant.de.email }}&gt; — envoyé par {{ courant.expediteur }}</span></div>
            <div class="ligne"><span class="muted">À</span><span>{{ courant.a.map(x => x.nom + ' <' + x.email + '>').join(', ') }}</span></div>
            <div class="ligne" v-if="courant.cc.length"><span class="muted">Requis (cc)</span><span>{{ courant.cc.map(x => x.nom + (x.role ? ' (' + x.role + ')' : '')).join(', ') }}</span></div>
            <div class="ligne" v-if="courant.informes.length"><span class="muted">Informés</span><span>{{ courant.informes.map(x => x.nom + (x.role ? ' (' + x.role + ')' : '')).join(', ') }}</span></div>
            <div class="ligne"><span class="muted">Date</span><span>{{ fmt.dateHeure(courant.dateEnvoi || courant.dateTentative) }}</span></div>
            <div class="ligne" v-if="courant.ics"><span class="muted">Pièce jointe</span><span><Icone nom="calendrier"/> invitation.ics</span></div>
            <pre>{{ courant.corps }}</pre></div>
          <div class="actions" style="margin-top:10px"><a v-if="courant.datId" class="btn petit" :href="'#/dats/' + courant.datId">Ouvrir le DAT</a><a v-if="courant.seanceId" class="btn petit" :href="'#/seances/' + courant.seanceId">Ouvrir la séance</a></div>
        </div></div>
      <div class="carte" v-else><Vide texte="Sélectionnez un courriel."/></div>
    </div>
  </div>`,
};

export const VueJournal = {
  components: { Chronologie, Vide },
  setup() {
    const f = reactive({ texte: '', projetId: etat.route.query.projetId || '', sensible: '' });
    const d = ref(null);
    const charger = async () => { d.value = await get('/api/journal', f); };
    onMounted(charger);
    return { f, d, charger };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Journal d'audit</h1><div class="sous-titre">Changements tracés avec auteur, rôle, date, ancienne et nouvelle valeur — filtrés selon votre périmètre.</div></div></div>
    <div class="filtres"><div class="champ"><label>Texte</label><input v-model="f.texte" @input="charger" placeholder="action, libellé, identifiant"></div>
      <div class="champ"><label>Projet</label><input v-model="f.projetId" @change="charger" placeholder="PRJ-…"></div>
      <label class="case"><input type="checkbox" v-model="f.sensible" true-value="1" false-value="" @change="charger"> Changements sensibles uniquement</label></div>
    <div class="carte"><div class="carte-entete"><h3>{{ d ? d.total : '…' }} événement(s)</h3><span class="muted petit" v-if="d && d.total > d.entrees.length">{{ d.entrees.length }} plus récents affichés</span></div>
      <div class="carte-corps"><Chronologie v-if="d" :entrees="d.entrees.map(e => ({ ...e, libelle: (e.projetId ? '[' + e.projetId + '] ' : '') + e.libelle + (e.roles ? ' (' + e.roles + ')' : '') }))"/></div></div>
  </div>`,
};
