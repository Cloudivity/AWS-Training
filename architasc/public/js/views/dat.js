// Dossier DAT : parcours d'instruction, versions, demandes, relecture, contrôle, décisions, publication.
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, confirmer, aller, fmt, etat, changerOnglet, aujourdhui, ajouterJours, toast } from '../lib.js';
import { Badge, Progression, Icone, Vide, Onglets, Encadre, Modale, Chronologie } from '../components/ui.js';

/* ------------------------------------------- Demande de passage + courriel */
const DialogueDemande = {
  components: { Modale, Encadre, Badge, Icone },
  props: { dat: Object, typeComite: String, demandeId: String, versions: Array },
  emits: ['fermer', 'fait'],
  setup(props, { emit }) {
    const etape = ref(props.demandeId ? 2 : 1);
    const equipe = ref([]);
    const f = reactive({
      versionId: props.dat.dat.versionCouranteId, nouvelle: false, numero: '', lienSource: props.dat.dat.lienWord,
      dateSouhaitee: ajouterJours(aujourdhui(), props.typeComite === 'TASC' ? 21 : 14), dureeMin: etat.session.parametres.dureesParDefaut[props.typeComite],
      ordreDuJour: props.typeComite === 'TASC' ? 'la validation du dossier après intégration des remarques de Pré-TASC' : 'la revue contradictoire du dossier par les pairs et les parties prenantes',
      relecteurIds: null, pieces: [],
    });
    const apercu = ref(null);
    const selection = reactive({ requis: [], informes: [] });
    const resultat = ref(null);
    const id = ref(props.demandeId || null);
    const libComite = etat.session.referentiels.comites[props.typeComite];
    onMounted(async () => {
      if (id.value) return chargerApercu();
      const p = await get(`/api/projets/${props.dat.projet.id}`);
      const roles = ['PAIR', 'REFERENT_SSI', 'ARCHI_ENTREPRISE', 'DPO', 'SAM', 'PRA', 'POSTE_TRAVAIL'];
      const fiches = p.fiches;
      const applicable = (t) => fiches.some((x) => x.type === t && x.statut !== 'NON_APPLICABLE');
      equipe.value = p.equipe.filter((e) => e.titulaire).map((e) => ({ id: e.titulaire.id, nom: e.titulaire.nom, detail: e.libelleRole, defaut: ['PAIR', 'REFERENT_SSI', 'ARCHI_ENTREPRISE'].includes(e.role) || (e.role === 'DPO' && applicable('DPO')) || (e.role === 'SAM' && applicable('SAM')), relecteur: roles.includes(e.role) }))
        .filter((x, i, l) => l.findIndex((y) => y.id === x.id) === i && x.relecteur);
      f.relecteurIds = equipe.value.filter((x) => x.defaut).map((x) => x.id);
    });
    const basculer = (pid) => { const i = f.relecteurIds.indexOf(pid); if (i >= 0) f.relecteurIds.splice(i, 1); else f.relecteurIds.push(pid); };
    async function chargerApercu() {
      apercu.value = await get(`/api/demandes/${id.value}/courriel`);
      selection.requis = apercu.value.courriel.requis.filter((x) => x.retenu).map((x) => x.personneId);
      selection.informes = apercu.value.courriel.informes.filter((x) => x.retenu).map((x) => x.personneId);
      etape.value = 2;
    }
    async function enregistrer() {
      const corps = {
        typeComite: props.typeComite, dateSouhaitee: f.dateSouhaitee, dureeMin: f.dureeMin, ordreDuJour: f.ordreDuJour,
        pieces: f.pieces.filter((x) => x.url), relecteurIds: props.typeComite === 'PRE_TASC' ? f.relecteurIds : undefined,
      };
      if (f.nouvelle) corps.nouvelleVersion = { numero: f.numero, lienSource: f.lienSource };
      else corps.versionId = f.versionId;
      const d = await agir(() => post(`/api/dats/${props.dat.dat.id}/demandes`, corps), 'Brouillon de demande enregistré');
      if (d) { id.value = d.id; await chargerApercu(); emit('fait'); }
    }
    const basculerSel = (liste, pid) => { const l = selection[liste]; const i = l.indexOf(pid); if (i >= 0) l.splice(i, 1); else l.push(pid); };
    async function envoyer() {
      try {
        const r = await post(`/api/demandes/${id.value}/envoi`, { confirme: true, requis: selection.requis, informes: selection.informes });
        resultat.value = r;
        if (r.ok) toast(r.doublon ? r.message : 'Demande envoyée', 'succes');
        emit('fait');
      } catch (e) { resultat.value = { ok: false, erreur: e.message, regle: true }; }
    }
    return { etape, f, equipe, basculer, apercu, selection, basculerSel, resultat, enregistrer, envoyer, libComite, fmt };
  },
  template: `<Modale :titre="'Demander une ' + libComite" taille="large" @fermer="$emit('fermer')">
    <div v-if="etape === 1">
      <Encadre type="info" style="margin-bottom:14px">La demande reprend le projet, le type de comité, la version candidate, la date souhaitée, la durée proposée et les liens vers les pièces pertinentes. Elle reste en brouillon jusqu'à votre confirmation d'envoi.</Encadre>
      <div class="champs">
        <div class="champ large"><label>Version candidate</label>
          <label class="case"><input type="radio" :value="false" v-model="f.nouvelle"> Version existante :
            <select v-model="f.versionId" :disabled="f.nouvelle" style="margin-left:6px"><option v-for="v in versions.filter(x => x.statut !== 'REMPLACEE')" :key="v.id" :value="v.id">{{ v.numero }} — {{ v.libelleStatut }}</option></select></label>
          <label class="case"><input type="radio" :value="true" v-model="f.nouvelle"> Nouvelle version identifiée :</label>
          <div v-if="f.nouvelle" class="champs"><div class="champ"><label class="requis">Numéro</label><input v-model="f.numero" placeholder="v1.3"></div><div class="champ"><label>Lien SharePoint</label><input v-model="f.lienSource"></div></div>
        </div>
        <div class="champ"><label class="requis">Date souhaitée</label><input type="date" v-model="f.dateSouhaitee"></div>
        <div class="champ"><label>Durée proposée (min)</label><input type="number" min="15" step="15" v-model.number="f.dureeMin"></div>
        <div class="champ large"><label>Ordre du jour proposé</label><textarea v-model="f.ordreDuJour"></textarea></div>
        <div class="champ large" v-if="f.relecteurIds"><label>Relecteurs attendus</label>
          <div style="max-height:170px;overflow:auto;border:1px solid var(--border);border-radius:6px;padding:6px 10px">
            <label class="case" v-for="p in equipe" :key="p.id"><input type="checkbox" :checked="f.relecteurIds.includes(p.id)" @change="basculer(p.id)"> {{ p.nom }} <span class="muted petit">{{ p.detail }}</span></label>
            <div v-if="!equipe.length" class="muted petit">Aucun pair ni référent métier dans l'équipe.</div></div>
          <span class="aide">L'absence de réponse d'un relecteur restera visible.</span></div>
        <div class="champ large"><label>Pièces complémentaires</label>
          <div v-for="(p, i) in f.pieces" :key="i" class="ligne-flex" style="margin-bottom:6px"><input v-model="p.libelle" placeholder="Libellé" style="flex:1"><input v-model="p.url" placeholder="https://…" style="flex:2"><button class="btn lien" @click="f.pieces.splice(i,1)">Retirer</button></div>
          <div><button class="btn petit" @click="f.pieces.push({ libelle: '', url: '' })">+ Ajouter un lien</button></div>
          <span class="aide">Le DAT, la synthèse de relecture et les fiches applicables sont ajoutés automatiquement.</span></div>
      </div>
    </div>
    <div v-else-if="apercu">
      <Encadre v-if="!apercu.eligibilite.ok" type="bad"><strong>Envoi impossible pour l'instant.</strong><div v-for="m in apercu.eligibilite.motifs" :key="m">{{ m }}</div></Encadre>
      <Encadre v-else type="ok">Seuil atteint : avancement {{ apercu.eligibilite.avancement }} % pour un seuil de {{ apercu.eligibilite.seuil }} %.</Encadre>
      <Encadre v-if="apercu.eligibilite.aConfirmer" type="warn">Le parcours et le seuil de ce type de DAT sont encore à confirmer (arbitrage en attente) : valeurs par défaut appliquées.</Encadre>
      <template v-if="apercu.controle">
        <Encadre v-for="(m, i) in apercu.controle.motifs" :key="i" :type="m.niveau === 'BLOQUANT' ? 'bad' : 'warn'">{{ m.niveau === 'BLOQUANT' ? 'Bloquant' : 'Vigilance' }} — {{ m.message }}</Encadre>
      </template>
      <h4 style="margin:16px 0 8px">Courriel préparé — vérifiez les destinataires et les liens</h4>
      <div class="apercu-courriel">
        <div class="ligne"><span class="muted">De</span><span>{{ apercu.courriel.de }}</span></div>
        <div class="ligne"><span class="muted">À</span><span v-for="a in apercu.courriel.a" :key="a.email">{{ a.nom }} &lt;{{ a.email }}&gt;</span></div>
        <div class="ligne"><span class="muted">Requis</span><div><label class="case" v-for="p in apercu.courriel.requis" :key="p.personneId"><input type="checkbox" :checked="selection.requis.includes(p.personneId)" @change="basculerSel('requis', p.personneId)"> {{ p.nom }} <span class="muted petit">{{ p.role }}</span></label><span v-if="!apercu.courriel.requis.length" class="muted">—</span></div></div>
        <div class="ligne"><span class="muted">Informés</span><div><label class="case" v-for="p in apercu.courriel.informes" :key="p.personneId"><input type="checkbox" :checked="selection.informes.includes(p.personneId)" @change="basculerSel('informes', p.personneId)"> {{ p.nom }} <span class="muted petit">{{ p.role }}</span></label><span v-if="!apercu.courriel.informes.length" class="muted">—</span></div></div>
        <div class="ligne"><span class="muted">Objet</span><strong>{{ apercu.courriel.objet }}</strong></div>
        <pre>{{ apercu.courriel.corps }}</pre>
      </div>
      <p class="petit muted" style="margin-top:8px"><Icone nom="verrou"/> {{ apercu.courriel.avertissement }}</p>
      <Encadre v-if="resultat && resultat.ok" type="ok"><strong>{{ resultat.doublon ? resultat.message : 'Demande envoyée.' }}</strong> Une demande envoyée ne vaut pas confirmation : le secrétariat confirmera le créneau.</Encadre>
      <Encadre v-if="resultat && !resultat.ok" type="bad"><strong>{{ resultat.regle ? 'Envoi refusé' : "Échec d'envoi" }} :</strong> {{ resultat.erreur }}<div v-if="!resultat.regle">L'échec est journalisé. Vous pouvez relancer : aucune demande en double ne sera créée.</div></Encadre>
    </div>
    <template #pied>
      <button class="btn" @click="$emit('fermer')">{{ resultat && resultat.ok ? 'Fermer' : 'Fermer (garder le brouillon)' }}</button>
      <button v-if="etape === 1" class="btn primaire" @click="enregistrer">Enregistrer et préparer le courriel</button>
      <button v-else-if="apercu && !(resultat && resultat.ok)" class="btn primaire" :disabled="!apercu.eligibilite.ok" @click="envoyer"><Icone nom="envoyer"/>{{ resultat && !resultat.ok && !resultat.regle ? "Relancer l'envoi" : "Confirmer l'envoi" }}</button>
    </template>
  </Modale>`,
};

/* --------------------------------------------------------------- Vue DAT */
export const VueDat = {
  props: { id: String },
  components: { Badge, Progression, Icone, Vide, Onglets, Encadre, Modale, Chronologie, DialogueDemande },
  setup(props) {
    const d = ref(null);
    const reg = ref(null);
    const onglet = ref(etat.route.query.onglet || 'parcours');
    const filtres = reactive({ domaine: '', statut: '' });
    const dialogueDemande = ref(null);
    const ouverte = ref(null);
    const charger = async () => {
      d.value = await get(`/api/dats/${props.id}`);
      reg.value = await get(`/api/dats/${props.id}/registre`, filtres);
    };
    onMounted(() => charger().catch((e) => { d.value = { erreur: e.message }; }));
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const S = computed(() => etat.session);
    const onglets = computed(() => d.value && d.value.dat ? [
      { cle: 'parcours', libelle: 'Parcours' },
      { cle: 'versions', libelle: 'Versions', nb: d.value.versions.length },
      { cle: 'passages', libelle: 'Demandes et passages', nb: d.value.passages.length },
      { cle: 'relecture', libelle: 'Relecture', nb: reg.value ? `${reg.value.totaux.ouvertes} ouverte(s)` : null },
      { cle: 'controle', libelle: 'Contrôle avant TASC' },
      { cle: 'decisions', libelle: 'Décisions et réserves', nb: d.value.decisions.length },
      { cle: 'publication', libelle: 'Publication', nb: d.value.publications.length },
    ] : []);
    const indexParcours = computed(() => {
      if (!d.value || !d.value.dat) return 0;
      const e = d.value.dat.etape;
      const p = S.value.referentiels.parcours.find((x) => x.etapes.includes(e));
      if (['VALIDE', 'VALIDE_RESERVE'].includes(e)) return d.value.publications.some((x) => x.statut === 'PUBLIE') ? 7 : 6;
      return p ? p.code : 1;
    });
    const r = async (fn, msg) => { const x = await agir(fn, msg); if (x !== undefined) await charger(); return x; };

    async function avancement() {
      const v = await demander({ titre: "Déclarer l'avancement", message: `Seuil Pré-TASC : ${d.value.parcours.seuilPreTasc} % · seuil TASC : ${d.value.parcours.seuilTasc} %. L'auteur et la date de l'estimation sont conservés.`, champs: [
        { cle: 'valeur', libelle: 'Avancement (%)', type: 'number', min: 0, max: 100, valeur: d.value.dat.avancement, requis: true },
        { cle: 'commentaire', libelle: 'Commentaire', type: 'textarea' }] });
      if (v) r(() => post(`/api/dats/${props.id}/avancement`, { valeur: Number(v.valeur), commentaire: v.commentaire, _rev: d.value.dat._rev }), 'Avancement enregistré');
    }
    async function modifierDat() {
      const v = await demander({ titre: 'Modifier le DAT', champs: [{ cle: 'titre', libelle: 'Titre', valeur: d.value.dat.titre, requis: true, large: true }, { cle: 'lienWord', libelle: 'Lien SharePoint (Word)', valeur: d.value.dat.lienWord, large: true }] });
      if (v) r(() => put(`/api/dats/${props.id}`, { ...v, _rev: d.value.dat._rev }), 'DAT mis à jour');
    }
    async function reaffecter() {
      const v = await demander({ titre: 'Réaffecter le DAT', message: "L'historique des titulaires est conservé ; les corrections attendues suivent le nouveau titulaire.", champs: [
        { cle: 'personneId', libelle: 'Nouvel architecte propriétaire', type: 'personne', role: 'ARCHITECTE', requis: true }, { cle: 'motif', libelle: 'Motif', type: 'textarea' }] });
      if (v) r(() => post(`/api/dats/${props.id}/reaffectation`, { ...v, _rev: d.value.dat._rev }), 'DAT réaffecté');
    }
    async function nouvelleVersion() {
      const v = await demander({ titre: 'Nouvelle version', message: 'Une nouvelle version démarre en brouillon : la dernière version validée et son PDF restent la référence.', champs: [
        { cle: 'numero', libelle: 'Numéro', requis: true, placeholder: 'v1.3' }, { cle: 'identifiantSource', libelle: 'Identifiant de version SharePoint', placeholder: 'ex. 7.0' },
        { cle: 'lienSource', libelle: 'Lien SharePoint', valeur: d.value.dat.lienWord, large: true }, { cle: 'commentaire', libelle: 'Commentaire', type: 'textarea' }] });
      if (v) r(() => post(`/api/dats/${props.id}/versions`, v), 'Version créée');
    }
    async function joindre(v) {
      const x = await demander({ titre: `Copie figée de la version ${v.numero}`, message: 'Constitue une copie figée lorsque le dépôt SharePoint ne permet pas de référencer durablement la version exacte. Formats : .docx (converti en PDF), .doc (ancien, non convertible par le prototype) ou .pdf.', champs: [{ cle: 'fichier', libelle: 'Fichier', type: 'fichier', accept: '.docx,.doc,.pdf', requis: true }] });
      if (x) r(() => post(`/api/versions/${v.id}/fichier`, x.fichier), 'Copie figée déposée');
    }
    async function ecart(v) {
      const x = await demander({ titre: 'Signaler une modification de la source', message: 'Simule la détection d’une modification du Word dans SharePoint après soumission : une substitution explicite (ou un maintien motivé) sera exigée et les relecteurs informés.', champs: [
        { cle: 'identifiantActuel', libelle: 'Identifiant de version SharePoint actuel', placeholder: 'ex. 7.0' }, { cle: 'commentaire', libelle: 'Commentaire', type: 'textarea' }], bouton: 'Signaler l’écart' });
      if (x) r(() => post(`/api/versions/${v.id}/ecart-source`, x), 'Écart signalé');
    }
    // Demandes
    const demanderPassage = (typeComite) => { dialogueDemande.value = { typeComite }; };
    const reprendreDemande = (p) => { dialogueDemande.value = { typeComite: p.typeComite, demandeId: p.id }; };
    async function annulerDemande(p) {
      const envoyee = !['BROUILLON', 'A_ENVOYER'].includes(p.statut);
      const v = await demander({ titre: 'Annuler la demande', message: envoyee ? "Le dossier est retiré de l'ordre du jour et les invités sont avertis." : 'Le brouillon sera abandonné.', champs: envoyee ? [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }] : [], bouton: 'Annuler la demande', danger: true, annuler: 'Retour' });
      if (v) r(() => post(`/api/demandes/${p.id}/annulation`, v === true ? {} : v), 'Demande annulée');
    }
    async function substituer(p) {
      const autres = d.value.versions.filter((x) => x.id !== p.version.id && x.statut !== 'REMPLACEE');
      const v = await demander({ titre: 'Substituer la version candidate', message: `La version ${p.version.numero} sera marquée « remplacée » ; elle et ses remarques restent consultables. Les relecteurs sont informés.`, champs: [
        { cle: 'versionId', libelle: 'Nouvelle version', type: 'select', options: autres.map((x) => ({ v: x.id, l: `${x.numero} — ${x.libelleStatut}` })), aide: 'Ou créez une nouvelle version ci-dessous.' },
        { cle: 'numero', libelle: 'ou nouveau numéro', placeholder: 'v1.3' },
        { cle: 'motif', libelle: 'Motif de la substitution', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/demandes/${p.id}/substitution`, { versionId: v.versionId || undefined, nouvelleVersion: v.numero ? { numero: v.numero } : undefined, motif: v.motif }), 'Version substituée');
    }
    async function maintenir(p) {
      const v = await demander({ titre: 'Maintenir la version soumise', message: 'La copie figée de la version soumise fait foi ; la modification de la source est ignorée pour ce passage.', champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/demandes/${p.id}/maintien-version`, v), 'Version maintenue');
    }
    const accepterDate = (p) => r(() => post(`/api/demandes/${p.id}/acceptation-date`), 'Date proposée acceptée');
    const reinscrire = (p) => r(() => post(`/api/demandes/${p.id}/reinscription`, {}), 'Point réinscrit : en attente de planification');
    // Relecture
    const chargerRegistre = async () => { reg.value = await get(`/api/dats/${props.id}/registre`, filtres); };
    async function ajouterRemarque(rv) {
      const v = await demander({ titre: `Remarque sur la version ${rv.version}`, champs: [
        { cle: 'domaine', libelle: 'Domaine', type: 'select', requis: true, options: reg.value.domaines.map((x) => ({ v: x, l: x })) },
        { cle: 'section', libelle: 'Section ou page', placeholder: '§4.2 / p. 12' },
        { cle: 'texte', libelle: 'Remarque', type: 'textarea', requis: true },
        { cle: 'bloquant', libelle: 'Remarque bloquante', type: 'case' },
        { cle: 'echeance', libelle: 'Échéance de traitement', type: 'date' }] });
      if (v) r(() => post(`/api/demandes/${rv.demandeId}/remarques`, { ...v, echeance: v.echeance || undefined }), 'Remarque enregistrée');
    }
    async function sansRemarque(rv) {
      const v = await demander({ titre: 'Rendre un avis « Sans remarque »', message: 'Votre avis explicite sera visible du secrétariat et de la présidence.', champs: [{ cle: 'commentaire', libelle: 'Commentaire (facultatif)', type: 'textarea' }] });
      if (v) r(() => post(`/api/demandes/${rv.demandeId}/avis`, { statut: 'SANS_REMARQUE', ...v }), 'Avis enregistré');
    }
    async function repondre(m) {
      const v = await demander({ titre: `Répondre à ${m.id}`, message: m.texte, champs: [
        { cle: 'type', libelle: 'Réponse', type: 'select', requis: true, sansVide: true, valeur: 'CORRIGEE', options: [{ v: 'CORRIGEE', l: 'Corrigée' }, { v: 'NON_REPRISE', l: 'Non reprise (motif)' }] },
        { cle: 'versionCorrigeeId', libelle: 'Version corrigée', type: 'select', options: reg.value.versions.map((x) => ({ v: x.id, l: x.numero })), valeur: d.value.dat.versionCouranteId },
        { cle: 'texte', libelle: 'Correction apportée ou motif de non-reprise', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/remarques/${m.id}/reponse`, { ...v, _rev: m._rev }), 'Réponse enregistrée');
    }
    const accepterRem = (m) => r(() => post(`/api/remarques/${m.id}/acceptation`, { _rev: m._rev }), 'Réponse acceptée : remarque close');
    async function rouvrir(m) {
      const v = await demander({ titre: `Rouvrir ${m.id}`, champs: [{ cle: 'commentaire', libelle: 'Pourquoi le point est-il rouvert ?', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/remarques/${m.id}/reouverture`, { ...v, _rev: m._rev }), 'Point rouvert');
    }
    async function ecarter(m) {
      const v = await demander({ titre: `Écarter ${m.id} par arbitrage`, message: 'Une remarque écartée exige un arbitrage motivé et tracé.', champs: [{ cle: 'motif', libelle: "Motif de l'arbitrage", type: 'textarea', requis: true }], bouton: 'Écarter', danger: true });
      if (v) r(() => post(`/api/remarques/${m.id}/arbitrage`, { ...v, _rev: m._rev }), 'Remarque écartée par arbitrage');
    }
    // Réserves et publication
    async function preuve(res) {
      const v = await demander({ titre: 'Soumettre la preuve de levée', message: res.libelle, champs: [{ cle: 'texte', libelle: 'Description de la preuve', type: 'textarea', requis: true }, { cle: 'lien', libelle: 'Lien (facultatif)', large: true }] });
      if (v) r(() => post(`/api/reserves/${res.id}/preuve`, { ...v, _rev: res._rev }), 'Preuve soumise');
    }
    async function statuer(res, accepte) {
      const v = await demander({ titre: accepte ? 'Accepter la levée' : 'Refuser la levée', message: res.libelle, champs: [{ cle: 'commentaire', libelle: 'Commentaire', type: 'textarea', requis: !accepte }], bouton: accepte ? 'Lever la réserve' : 'Refuser', danger: !accepte });
      if (v) r(() => post(`/api/reserves/${res.id}/levee`, { accepte, ...v, _rev: res._rev }), accepte ? 'Réserve levée' : 'Levée refusée');
    }
    async function publier(p) {
      const x = await agir(() => post(`/api/publications/${p.id}/publication`));
      if (x) { if (x.ok) toast(x.dejaPublie ? 'Déjà publié : aucune nouvelle édition.' : 'PDF de référence publié', 'succes'); else toast(`Publication en erreur : ${x.erreur}`, 'erreur', 8000); await charger(); }
    }
    async function rectificatif(p) {
      const v = await demander({ titre: 'Publier un rectificatif', message: "Crée une nouvelle édition reliée à la précédente, avec motif et auteur. Un changement d'architecture suit le circuit d'une nouvelle version du DAT.", champs: [{ cle: 'motif', libelle: 'Motif du rectificatif', type: 'textarea', requis: true }] });
      if (v) r(() => post(`/api/publications/${p.id}/rectificatif`, v), 'Rectificatif publié');
    }
    const niveau = (n) => ({ BLOQUANT: 'bad', AVERTISSEMENT: 'warn', INFO: 'info' }[n]);
    const suggestion = computed(() => {
      if (!d.value || !d.value.dat) return null;
      const e = d.value.dat.etape;
      if (!d.value.parcours.preTascObligatoire) return 'TASC';
      return ['TRAITEMENT', 'AJOURNE', 'NON_VALIDE'].includes(e) ? 'TASC' : 'PRE_TASC';
    });
    const demandeActive = (type) => d.value.passages.find((p) => p.typeComite === type && ['BROUILLON', 'A_ENVOYER', 'ENVOYEE', 'CONTRE_PROPOSITION', 'CONFIRMEE'].includes(p.statut));
    return {
      d, reg, onglet, onglets, changer, S, fmt, aller, indexParcours, filtres, chargerRegistre, ouverte, dialogueDemande, charger,
      avancement, modifierDat, reaffecter, nouvelleVersion, joindre, ecart, demanderPassage, reprendreDemande, annulerDemande, substituer, maintenir, accepterDate, reinscrire,
      ajouterRemarque, sansRemarque, repondre, accepterRem, rouvrir, ecarter, preuve, statuer, publier, rectificatif, niveau, demandeActive, suggestion,
    };
  },
  template: `<div>
    <Encadre v-if="d && d.erreur" type="bad">{{ d.erreur }}</Encadre>
    <template v-if="d && d.dat">
    <div class="fil"><a href="#/projets">Portefeuille</a> › <a :href="'#/projets/' + d.projet.id + '?onglet=livrables'">{{ d.projet.id }} — {{ d.projet.intitule }}</a> › {{ d.dat.libelleType }}</div>
    <div class="entete">
      <div class="titres"><h1><span class="etiquette type" style="font-size:15px;vertical-align:3px">{{ d.dat.libelleType }}</span> {{ d.dat.titre }}</h1>
        <div class="sous-titre ligne-flex"><Badge :code="d.dat.etape" :libelle="d.dat.libelleEtape"/><span>Propriétaire : {{ d.dat.proprietaire.nom }}</span><span class="sep">·</span><span style="width:160px;display:inline-block"><Progression :valeur="d.dat.avancement" :seuil="d.parcours.seuilPreTasc"/></span>
          <a v-if="d.dat.lienWord" :href="d.dat.lienWord" target="_blank" rel="noopener" class="petit"><Icone nom="externe"/> Document Word (SharePoint)</a></div></div>
      <div class="actions" v-if="d.droits.piloter">
        <button class="btn" @click="avancement">Déclarer l'avancement</button>
        <button class="btn" @click="nouvelleVersion">Nouvelle version</button>
        <template v-if="!demandeActive('PRE_TASC') && !demandeActive('TASC')">
          <button class="btn" :class="{ primaire: suggestion === 'PRE_TASC' }" v-if="d.parcours.preTascObligatoire" @click="demanderPassage('PRE_TASC')">Demander une Pré-TASC</button>
          <button class="btn" :class="{ primaire: suggestion === 'TASC' }" @click="demanderPassage('TASC')">Demander une TASC</button>
        </template>
      </div>
    </div>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>

    <!-- Parcours -->
    <template v-if="onglet === 'parcours'">
      <div class="carte"><div class="carte-corps">
        <div class="frise"><div v-for="p in S.referentiels.parcours" :key="p.code" class="etape" :data-n="p.code" :class="{ faite: p.code < indexParcours, courante: p.code === indexParcours }">{{ p.libelle }}</div></div>
        <Encadre v-if="d.parcours.aConfirmer" type="warn" style="margin-top:12px">Parcours {{ d.parcours.libelleType }} à confirmer (arbitrage en attente) : Pré-TASC {{ d.parcours.preTascObligatoire ? 'obligatoire' : 'facultative' }}, seuils {{ d.parcours.seuilPreTasc }} % / {{ d.parcours.seuilTasc }} % appliqués par défaut.</Encadre>
      </div></div>
      <div class="grille g21" style="margin-top:16px">
        <div>
          <div class="carte"><div class="carte-entete"><h3>Synthèse du livrable</h3><button v-if="d.droits.piloter" class="btn petit" @click="modifierDat">Modifier</button><button v-if="d.droits.reaffecter" class="btn petit" @click="reaffecter">Réaffecter</button></div><div class="carte-corps"><dl class="kv">
            <dt>Étape</dt><dd><Badge :code="d.dat.etape" :libelle="d.dat.libelleEtape"/></dd>
            <dt>Version de travail</dt><dd><template v-if="d.ligne.versionCourante">{{ d.ligne.versionCourante.numero }} <Badge :code="d.ligne.versionCourante.statut" :libelle="d.ligne.versionCourante.libelleStatut"/></template></dd>
            <dt>Version de référence</dt><dd><template v-if="d.ligne.reference"><strong>{{ d.ligne.reference.numero }}</strong> — <a v-if="d.ligne.reference.pdf" :href="d.ligne.reference.pdf.lien" target="_blank">PDF publié<span v-if="d.ligne.reference.edition"> (édition {{ d.ligne.reference.edition }})</span></a><div v-if="d.ligne.brouillon" class="petit muted">Le brouillon {{ d.ligne.brouillon.numero }} ne remplace pas la référence tant qu'il n'est pas validé.</div></template><span v-else class="muted">Aucune version publiée</span></dd>
            <dt>Dernière décision</dt><dd><template v-if="d.ligne.derniereDecision"><Badge :code="d.ligne.derniereDecision.issue" :libelle="d.ligne.derniereDecision.libelle"/> le {{ fmt.date(d.ligne.derniereDecision.date) }} ({{ d.ligne.derniereDecision.version }})</template><span v-else class="muted">Jamais examiné</span></dd>
            <dt>Demande en cours</dt><dd><template v-if="d.ligne.demandeActive">{{ S.referentiels.comites[d.ligne.demandeActive.type] }} — <Badge :code="d.ligne.demandeActive.statut" :libelle="d.ligne.demandeActive.libelleStatut"/> <span class="petit muted">souhaitée {{ fmt.date(d.ligne.demandeActive.dateSouhaitee) }}<span v-if="d.ligne.demandeActive.dateConfirmee"> · confirmée {{ fmt.date(d.ligne.demandeActive.dateConfirmee) }}</span></span></template><span v-else class="muted">Aucune</span></dd>
            <dt>Seuils</dt><dd>Pré-TASC {{ d.parcours.seuilPreTasc }} % · TASC {{ d.parcours.seuilTasc }} %</dd>
          </dl></div></div>
          <div class="carte"><div class="carte-entete"><h3>Historique des avancements</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
            <tr v-for="(a, i) in d.dat.avancements" :key="i"><td class="num etroit gras">{{ a.valeur }} %</td><td>{{ a.commentaire || '—' }}</td><td class="petit nowrap">{{ a.parNom }}<br><span class="muted">{{ fmt.dateHeure(a.date) }}</span></td></tr>
            <tr v-if="!d.dat.avancements.length"><td class="muted">Aucune estimation déclarée.</td></tr></tbody></table></div></div>
        </div>
        <div>
          <div class="carte"><div class="carte-entete"><h3>Ce qui empêche le prochain passage</h3></div><div class="carte-corps">
            <div v-if="!d.obstacles.length" class="encadre ok"><div class="corps">Aucun obstacle.</div></div>
            <ul class="liste-simple"><li v-for="(o, i) in d.obstacles" :key="i"><Badge :tonForce="niveau(o.niveau)" :libelle="o.niveau === 'BLOQUANT' ? 'Bloquant' : o.niveau === 'INFO' ? 'Suite' : 'Vigilance'"/> {{ o.message }}</li></ul></div></div>
          <div class="carte"><div class="carte-entete"><h3>Titulaires successifs</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
            <tr v-for="(p, i) in d.dat.proprietaires" :key="i"><td>{{ p.nom }}<div class="petit muted">{{ p.motif }}</div></td><td class="petit nowrap">du {{ fmt.date(p.debut) }}<br>{{ p.fin ? 'au ' + fmt.date(p.fin) : 'en cours' }}</td></tr></tbody></table></div></div>
        </div>
      </div>
    </template>

    <!-- Versions -->
    <div v-if="onglet === 'versions'" class="carte"><div class="carte-entete"><h3>Versions du dossier</h3><span class="muted petit">À la soumission, la version exacte est identifiée ou une copie figée est constituée.</span><button v-if="d.droits.piloter" class="btn primaire" @click="nouvelleVersion"><Icone nom="plus"/>Nouvelle version</button></div>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Version</th><th>Statut</th><th>Identification</th><th>Copie figée</th><th>Créée</th><th>Traçabilité</th><th></th></tr></thead>
        <tbody><tr v-for="v in d.versions.slice().reverse()" :key="v.id" :class="{ attenue: v.statut === 'REMPLACEE' }">
          <td class="gras">{{ v.numero }}<div v-if="v.id === d.dat.versionReferenceId"><Badge code="PUBLIE" libelle="Référence publiée"/></div><div class="petit muted">{{ v.commentaire }}</div></td>
          <td><Badge :code="v.statut" :libelle="v.libelleStatut"/></td>
          <td class="petit"><div v-if="v.identifiantSource">SharePoint : version {{ v.identifiantSource }}</div><div v-if="v.figeeLe">Figée le {{ fmt.dateHeure(v.figeeLe) }}</div><div v-if="v.empreinte" class="mono muted">{{ v.empreinte.slice(0, 24) }}</div><a v-if="v.lienSource" :href="v.lienSource" target="_blank" rel="noopener">Source Word</a></td>
          <td class="petit"><a v-if="v.document" :href="v.document.lien" target="_blank"><Icone nom="fichier"/> {{ v.nomFichier || v.document.nom }}</a><span v-else class="muted">—</span></td>
          <td class="petit nowrap">{{ v.creePar }}<br><span class="muted">{{ fmt.date(v.creeLe) }}</span></td>
          <td class="petit"><Encadre v-if="v.ecartSource" type="warn">Source modifiée le {{ fmt.dateHeure(v.ecartSource.date) }} ({{ v.ecartSource.identifiantActuel || 'nouvelle version' }}) : substitution explicite requise.</Encadre>
            <div v-for="(s, i) in v.substitutions" :key="i">{{ s.sens === 'REMPLACEE_PAR' ? 'Remplacée par ' + s.nouvelle : 'Remplace ' + s.ancienne }} — {{ s.motif }} <span class="muted">({{ s.parNom }}, {{ fmt.date(s.date) }})</span></div></td>
          <td class="nowrap"><template v-if="d.droits.piloter"><button v-if="!v.document || v.statut === 'BROUILLON'" class="btn petit" @click="joindre(v)">Copie figée</button>
            <button v-if="['SOUMISE'].includes(v.statut) && !v.ecartSource" class="btn petit" @click="ecart(v)" title="Simuler la modification du Word dans SharePoint">Source modifiée</button></template></td>
        </tr></tbody></table></div></div>

    <!-- Passages -->
    <div v-if="onglet === 'passages'">
      <div v-if="!d.passages.length" class="carte"><Vide texte="Aucune demande de passage."/></div>
      <div v-for="p in d.passages" :key="p.id" class="carte">
        <div class="carte-entete"><h3>{{ p.libelleComite }} — {{ p.version ? p.version.numero : '' }} <span class="muted petit">({{ p.id }})</span></h3><Badge :code="p.statut" :libelle="p.libelleStatut"/></div>
        <div class="carte-corps">
          <Encadre v-if="p.dernierEchec" type="bad">Échec d'envoi le {{ fmt.dateHeure(p.dernierEchec.date) }} : {{ p.dernierEchec.erreur }}. Relancez l'envoi : aucune demande en double ne sera créée.</Encadre>
          <Encadre v-if="p.ecartSource" type="warn">La source de la version soumise a changé avant la séance : choisissez explicitement de substituer la version ou de maintenir la copie figée.</Encadre>
          <Encadre v-if="p.statut === 'ENVOYEE'" type="info">Demande envoyée — en attente de confirmation du secrétariat (une demande envoyée seule ne vaut pas confirmation).</Encadre>
          <Encadre v-if="p.statut === 'CONTRE_PROPOSITION'" type="warn">Le secrétariat propose le {{ fmt.dateLongue(p.dateProposee) }}. {{ p.commentaireProposition }}</Encadre>
          <div class="grille g3" style="margin-top:10px">
            <dl class="kv"><dt>Date souhaitée</dt><dd>{{ fmt.date(p.dateSouhaitee) }}</dd><dt>Date confirmée</dt><dd><a v-if="p.seance && p.dateConfirmee" :href="'#/seances/' + p.seance.id">{{ fmt.date(p.dateConfirmee) }} {{ p.seance.heure }}</a><span v-else class="muted">—</span></dd><dt>Date effective</dt><dd>{{ fmt.date(p.dateEffective) || '—' }}</dd></dl>
            <dl class="kv"><dt>Demandée le</dt><dd>{{ fmt.date(p.dateDemande) || '—' }}</dd><dt>Confirmée le</dt><dd>{{ fmt.date(p.dateConfirmation) || '—' }}<span v-if="p.delaiReservation !== null" class="muted"> ({{ p.delaiReservation }} j)</span></dd><dt>Durée</dt><dd>{{ p.dureeMin }} min</dd></dl>
            <dl class="kv"><dt>Résultat</dt><dd><Badge v-if="p.decision" :code="p.decision.issue" :libelle="p.decision.libelle"/><span v-else-if="p.ajournement">Ajourné : {{ p.ajournement.motif }}<br><span class="muted">Suite : {{ p.ajournement.suite }}</span></span><span v-else-if="p.retrait">Retiré : {{ p.retrait.motif }}</span><span v-else-if="p.motifAnnulation" class="muted">Annulée : {{ p.motifAnnulation }}</span><span v-else class="muted">—</span></dd>
              <dt v-if="p.origineId">Réinscription de</dt><dd v-if="p.origineId">{{ p.origineId }}</dd></dl>
          </div>
          <div v-if="p.reports.length" style="margin-top:8px"><h4 style="margin-bottom:4px">Reports</h4><div v-for="(x, i) in p.reports" :key="i" class="petit">Créneau du {{ fmt.date(x.ancienneDate) }} {{ x.ancienneHeure }} → {{ x.nouvelleDate ? fmt.date(x.nouvelleDate) + ' ' + x.nouvelleHeure : 'à replanifier' }} — <em>{{ x.motif }}</em> <span class="muted">({{ x.parNom }}, {{ fmt.date(x.date) }})</span></div></div>
          <div v-if="p.substitutions.length" style="margin-top:8px"><h4 style="margin-bottom:4px">Substitutions de version</h4><div v-for="(x, i) in p.substitutions" :key="i" class="petit">{{ x.ancienne }} → {{ x.nouvelle }} — {{ x.motif }} <span class="muted">({{ x.parNom }})</span></div></div>
          <div class="actions" style="margin-top:12px">
            <button v-if="p.droits.envoyer" class="btn primaire" @click="reprendreDemande(p)">{{ p.statut === 'A_ENVOYER' ? "Relancer l'envoi" : 'Vérifier et envoyer' }}</button>
            <button v-if="p.droits.accepterProposition" class="btn primaire" @click="accepterDate(p)">Accepter la date proposée</button>
            <button v-if="p.droits.substituer" class="btn" @click="substituer(p)">Substituer la version</button>
            <button v-if="p.droits.substituer && p.ecartSource && p.version && p.version.document" class="btn" @click="maintenir(p)">Maintenir la copie figée</button>
            <a v-if="p.droits.planifier" class="btn" href="#/seances?onglet=demandes">Planifier</a>
            <button v-if="p.droits.reinscrire" class="btn" @click="reinscrire(p)">Réinscrire</button>
            <button v-if="p.droits.annuler" class="btn danger" @click="annulerDemande(p)">Annuler</button>
          </div>
        </div>
      </div>
    </div>

    <!-- Relecture -->
    <div v-if="onglet === 'relecture' && reg">
      <div class="grille g21">
        <div class="carte"><div class="carte-entete"><h3>Revues Pré-TASC et avis</h3></div><div class="carte-corps">
          <Vide v-if="!reg.revues.length" texte="Aucune revue : la relecture s'ouvre à l'envoi de la demande de Pré-TASC."/>
          <div v-for="rv in reg.revues" :key="rv.demandeId" style="margin-bottom:14px">
            <div class="ligne-flex"><strong>Version {{ rv.version }}</strong><Badge :code="rv.statut" :libelle="rv.libelleStatut"/><span v-if="rv.seance" class="muted petit">séance du {{ fmt.date(rv.seance) }}</span>
              <a v-if="rv.versionDoc" :href="rv.versionDoc.lien" target="_blank" class="petit">Copie figée</a><a v-if="rv.lienSource" :href="rv.lienSource" target="_blank" rel="noopener" class="petit">Version soumise (SharePoint)</a>
              <span class="ecart"></span><button v-if="rv.peutRelire" class="btn petit primaire" @click="ajouterRemarque(rv)">+ Remarque</button><button v-if="rv.peutRendreSansRemarque" class="btn petit" @click="sansRemarque(rv)">Sans remarque</button></div>
            <table class="tableau" style="margin-top:6px"><tbody><tr v-for="a in rv.avis" :key="a.id"><td>{{ a.relecteur ? a.relecteur.nom : '' }} <span class="muted petit">{{ a.libelleRole }}</span></td><td><Badge :code="a.statut" :libelle="a.libelleStatut"/></td><td class="petit muted">{{ a.date ? fmt.date(a.date) : 'attendu depuis le ' + fmt.date(a.attenduDepuis) }}<div v-if="a.commentaire">{{ a.commentaire }}</div></td></tr></tbody></table>
          </div></div></div>
        <div class="carte"><div class="carte-entete"><h3>Synthèse par domaine</h3><a class="btn petit" :href="'/api/dats/' + d.dat.id + '/registre.xlsx'"><Icone nom="telecharger"/>Excel</a></div><div class="carte-corps serre">
          <table class="tableau"><thead><tr><th>Domaine</th><th class="num">Ouvertes</th><th class="num">dont bloq.</th><th class="num">Closes</th></tr></thead><tbody>
            <tr v-for="s in reg.synthese" :key="s.domaine" class="cliquable" @click="filtres.domaine = s.domaine; chargerRegistre()"><td>{{ s.domaine }}</td><td class="num">{{ s.ouvertes }}</td><td class="num"><span :class="s.bloquantesOuvertes ? 'drapeau' : ''">{{ s.bloquantesOuvertes }}</span></td><td class="num">{{ s.closes }}</td></tr>
            <tr v-if="!reg.synthese.length"><td colspan="4" class="muted">Aucune remarque.</td></tr></tbody></table></div></div>
      </div>
      <div class="carte"><div class="carte-entete"><h3>Registre des remarques</h3>
        <select v-model="filtres.domaine" @change="chargerRegistre"><option value="">Tous domaines</option><option v-for="x in reg.domaines" :key="x">{{ x }}</option></select>
        <select v-model="filtres.statut" @change="chargerRegistre"><option value="">Tous statuts</option><option value="OUVERTES">Non soldées</option><option v-for="(l, k) in S.referentiels.statutsRemarque" :key="k" :value="k">{{ l }}</option></select></div>
        <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>N°</th><th>Domaine · section</th><th>Remarque</th><th>Auteur</th><th>Version</th><th>Statut</th><th>Responsable · échéance</th><th></th></tr></thead>
          <tbody><template v-for="m in reg.remarques" :key="m.id"><tr :class="{ retard: m.enRetard }">
            <td class="nowrap"><a href="#" @click.prevent="ouverte = ouverte === m.id ? null : m.id">{{ m.id }}</a><div v-if="m.bloquant" class="drapeau">bloquante</div></td>
            <td>{{ m.domaine }}<div class="petit muted">{{ m.section }}</div></td><td>{{ m.texte }}<div v-if="m.reponses.length" class="petit" style="margin-top:4px"><strong>{{ m.reponses[m.reponses.length-1].type === 'CORRIGEE' ? 'Corrigée' : 'Non reprise' }}</strong><span v-if="m.reponses[m.reponses.length-1].versionCorrigee"> en {{ m.reponses[m.reponses.length-1].versionCorrigee }}</span> : {{ m.reponses[m.reponses.length-1].texte }}</div><div v-if="m.arbitrage" class="petit"><strong>Arbitrage</strong> ({{ m.arbitrage.parNom }}) : {{ m.arbitrage.motif }}</div></td>
            <td>{{ m.auteur }}</td><td>{{ m.version }}</td><td><Badge :code="m.statut" :libelle="m.libelleStatut"/><div v-if="m.reouvertures.length" class="petit muted">{{ m.reouvertures.length }} réouverture(s)</div></td>
            <td class="petit">{{ m.responsable }}<br><span :class="m.enRetard ? 'drapeau' : 'muted'">{{ fmt.date(m.echeance) }}</span></td>
            <td class="nowrap"><button v-if="m.droits.repondre" class="btn petit primaire" @click="repondre(m)">Répondre</button><button v-if="m.droits.accepter" class="btn petit succes" @click="accepterRem(m)">Accepter</button><button v-if="m.droits.rouvrir" class="btn petit" @click="rouvrir(m)">Rouvrir</button><button v-if="m.droits.ecarter" class="btn petit danger" @click="ecarter(m)">Écarter</button></td>
          </tr><tr v-if="ouverte === m.id"><td colspan="8" style="background:var(--surface-2)"><ul class="chrono"><li v-for="(h, i) in m.historique" :key="i"><div class="quand">{{ fmt.dateHeure(h.date) }}</div><div><strong>{{ h.parNom }}</strong> — {{ h.action }} <span class="muted">{{ h.detail }}</span></div></li></ul></td></tr></template>
          <tr v-if="!reg.remarques.length"><td colspan="8"><Vide texte="Aucune remarque pour ces critères."/></td></tr></tbody></table></div></div>
    </div>

    <!-- Contrôle -->
    <div v-if="onglet === 'controle'" class="grille g2">
      <div class="carte"><div class="carte-entete"><h3>Contrôle avant passage en TASC</h3><Badge :tonForce="d.controle.ok ? 'ok' : 'bad'" :libelle="d.controle.ok ? 'Présentable' : 'Non présentable'"/></div><div class="carte-corps">
        <p class="petit muted">Règle retenue : {{ d.controle.regle === 'EMPECHE' ? 'une remarque bloquante ouverte empêche la présentation' : 'une remarque bloquante ouverte génère un avertissement' }}.</p>
        <dl class="kv" v-if="d.controle.version"><dt>Version candidate</dt><dd>{{ d.controle.version.numero }} <Badge :code="d.controle.version.statut" :libelle="S.referentiels.statutsVersion[d.controle.version.statut]"/></dd></dl>
        <div style="margin-top:10px"><Encadre v-for="(m, i) in d.controle.motifs" :key="i" :type="m.niveau === 'BLOQUANT' ? 'bad' : 'warn'">{{ m.message }}</Encadre>
          <Encadre v-if="!d.controle.motifs.length" type="ok">Tous les contrôles sont satisfaits.</Encadre></div></div></div>
      <div><div class="carte"><div class="carte-entete"><h3>Avis attendus (dernière Pré-TASC)</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
        <tr v-for="a in d.controle.avis" :key="a.id"><td>{{ a.relecteur ? a.relecteur.nom : '' }}<div class="petit muted">{{ a.libelleRole }}</div></td><td><Badge :code="a.statut" :libelle="a.libelleStatut"/></td></tr>
        <tr v-if="!d.controle.avis.length"><td class="muted">Aucune Pré-TASC.</td></tr></tbody></table></div></div>
        <div class="carte"><div class="carte-entete"><h3>Remarques restantes</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
          <tr v-for="m in d.controle.remarquesRestantes" :key="m.id"><td class="nowrap">{{ m.id }}<div v-if="m.bloquant" class="drapeau">bloquante</div></td><td>{{ m.texte }}<div class="petit muted">{{ m.domaine }} · {{ m.auteur }}</div></td><td><Badge :code="m.statut" :libelle="m.libelleStatut"/></td></tr>
          <tr v-if="!d.controle.remarquesRestantes.length"><td class="muted">Aucune remarque ouverte.</td></tr></tbody></table></div></div></div>
    </div>

    <!-- Décisions -->
    <div v-if="onglet === 'decisions'">
      <div v-if="!d.decisions.length" class="carte"><Vide texte="Aucune décision TASC pour ce DAT."/></div>
      <div v-for="dec in d.decisions" :key="dec.id" class="carte">
        <div class="carte-entete"><h3>Décision du {{ fmt.dateLongue(dec.date) }} — version {{ dec.version }}</h3><Badge :code="dec.issue" :libelle="dec.libelle"/></div>
        <div class="carte-corps">
          <dl class="kv"><dt>Décideur</dt><dd>{{ dec.decideur }} ({{ dec.qualite }}) — enregistrée le {{ fmt.dateHeure(dec.enregistreLe) }}</dd><dt>Motifs</dt><dd>{{ dec.motifs || '—' }}</dd><dt>Suite à donner</dt><dd>{{ dec.suite || '—' }}</dd>
            <dt>Séance</dt><dd><a v-if="dec.seanceId" :href="'#/seances/' + dec.seanceId">Voir la séance et le compte rendu</a><span v-else class="muted">Décision reprise de l'historique</span></dd>
            <dt>Publication</dt><dd><Badge v-if="dec.publication" :code="dec.publication.statut" :libelle="dec.publication.libelleStatut"/><span v-else class="muted">—</span></dd></dl>
          <template v-if="dec.reserves.length"><h4 style="margin:14px 0 6px">Réserves</h4>
            <table class="tableau"><thead><tr><th>Réserve</th><th>Responsable</th><th>Échéance</th><th>Autorité de levée</th><th>État</th><th></th></tr></thead><tbody>
              <tr v-for="res in dec.reserves" :key="res.id" :class="{ retard: res.enRetard }"><td>{{ res.libelle }}<div v-for="(p, i) in res.preuves" :key="i" class="petit muted">Preuve ({{ fmt.date(p.date) }}) : {{ p.texte }} <a v-if="p.lien" :href="p.lien" target="_blank" rel="noopener">lien</a></div>
                <div v-for="(h, i) in res.historique.filter(x => x.action === 'REFUS_LEVEE')" :key="'r'+i" class="petit drapeau">Levée refusée : {{ h.detail }}</div></td>
                <td>{{ res.responsable }}</td><td class="nowrap">{{ fmt.date(res.echeance) }}<div v-if="res.enRetard" class="drapeau petit">échue</div></td><td>{{ res.autorite }}</td>
                <td><Badge :code="res.statut" :libelle="res.libelleStatut"/><div v-if="res.leveeLe" class="petit muted">le {{ fmt.date(res.leveeLe) }} par {{ res.leveePar }}</div></td>
                <td class="nowrap"><button v-if="res.droits.preuve" class="btn petit primaire" @click="preuve(res)">Soumettre la preuve</button><template v-if="res.droits.statuer"><button class="btn petit succes" @click="statuer(res, true)">Lever</button><button class="btn petit danger" @click="statuer(res, false)">Refuser</button></template></td></tr></tbody></table></template>
          <details v-if="dec.snapshot && dec.snapshot.fiches" style="margin-top:14px"><summary class="gras" style="cursor:pointer">Synthèse présentée en séance (valeurs figées)</summary>
            <div class="grille g2" style="margin-top:10px">
              <div><h4>Fiches métier</h4><ul class="liste-simple"><li v-for="f in dec.snapshot.fiches" :key="f.id">{{ f.libelleType }} : <Badge :code="f.statut" :libelle="f.libelleStatut"/> <span v-if="f.type === 'DPO'" class="petit"><span v-if="f.masque" class="muted">détail restreint</span><span v-else>{{ f.data.referenceDpo || 'en attente de référence' }}</span></span><span v-if="f.data && f.data.avis" class="petit muted"> — avis {{ f.data.avis }}</span></li></ul></div>
              <div><h4>Relecture</h4><p class="petit">{{ dec.snapshot.remarques.total }} remarque(s), {{ dec.snapshot.remarques.acceptees }} acceptée(s), {{ dec.snapshot.remarques.ouvertes }} ouverte(s), {{ dec.snapshot.remarques.ecartees.length }} écartée(s) par arbitrage.</p>
                <ul class="liste-simple"><li v-for="(a, i) in dec.snapshot.avis" :key="i" class="petit">{{ a.relecteur }} ({{ a.role }}) : {{ a.statut }}</li></ul></div></div></details>
        </div></div>
    </div>

    <!-- Publication -->
    <div v-if="onglet === 'publication'">
      <Encadre type="info" style="margin-bottom:12px">L'état de publication est distinct de la décision. En cas d'échec de conversion ou de dépôt, la décision est conservée, le responsable alerté, et la reprise ne duplique ni le PDF ni les notifications.</Encadre>
      <div v-if="!d.publications.length" class="carte"><Vide texte="Aucune publication : elle est créée à la validation (simple ou avec réserve)."/></div>
      <div v-for="p in d.publications" :key="p.id" class="carte">
        <div class="carte-entete"><h3>PDF de référence — version {{ p.version }}</h3><Badge :code="p.statut" :libelle="p.libelleStatut"/>
          <button v-if="p.droits.publier" class="btn primaire" @click="publier(p)">{{ p.statut === 'EN_ERREUR' ? 'Reprendre la publication' : 'Publier' }}</button>
          <button v-if="p.droits.rectifier" class="btn" @click="rectificatif(p)">Rectificatif</button></div>
        <div class="carte-corps">
          <Encadre v-if="p.erreur" type="bad"><strong>{{ p.etapeErreur === 'DEPOT' ? 'Dépôt SharePoint' : 'Conversion' }} en erreur :</strong> {{ p.erreur }}</Encadre>
          <dl class="kv" style="margin:10px 0"><dt>Décision</dt><dd><Badge :code="p.decision.issue" :libelle="p.decision.libelle"/> du {{ fmt.date(p.decision.date) }}</dd></dl>
          <table class="tableau" v-if="p.editions.length"><thead><tr><th>Édition</th><th>Document</th><th>Motif</th><th>Publiée</th></tr></thead><tbody>
            <tr v-for="e in p.editions.slice().reverse()" :key="e.numero" :class="{ attenue: !e.courante }"><td class="gras">{{ e.numero }} <Badge v-if="e.courante" code="PUBLIE" libelle="courante"/><span v-else-if="e.precedente === null" class="muted petit"></span></td>
              <td><a :href="e.document.lien" target="_blank"><Icone nom="fichier"/> {{ e.document.nom }}</a><div class="petit muted">{{ e.document.url }}</div><div class="petit muted mono">SHA-256 {{ e.document.sha256.slice(0, 20) }}…</div></td>
              <td>{{ e.motif }}<div v-if="e.precedente" class="petit muted">reliée à l'édition {{ e.precedente }}</div></td><td class="petit nowrap">{{ e.parNom }}<br>{{ fmt.dateHeure(e.date) }}</td></tr></tbody></table>
          <details v-if="p.tentatives.length" style="margin-top:10px"><summary class="petit" style="cursor:pointer">Tentatives ({{ p.tentatives.length }})</summary><ul class="liste-simple"><li v-for="(t, i) in p.tentatives" :key="i" class="petit">{{ t.libelleDate }} — {{ t.parNom }} — <Badge :code="t.resultat === 'SUCCES' ? 'PUBLIE' : 'EN_ERREUR'" :libelle="t.resultat === 'SUCCES' ? 'succès' : 'échec'"/> {{ t.erreur || '' }}</li></ul></details>
        </div></div>
    </div>

    <DialogueDemande v-if="dialogueDemande" :dat="d" :versions="d.versions" :type-comite="dialogueDemande.typeComite" :demande-id="dialogueDemande.demandeId" @fermer="dialogueDemande = null; charger()" @fait="charger()"/>
    </template>
  </div>`,
};
