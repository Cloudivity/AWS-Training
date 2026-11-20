// Administration : arbitrages de gouvernance, référentiels, annuaire, questionnaire SBD, reprise Excel, données.
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, confirmer, fmt, etat, changerOnglet, lireFichier, toast, recharger } from '../lib.js';
import { Badge, Icone, Vide, Onglets, Encadre } from '../components/ui.js';

const CHAMPS_FICHES = {
  SAM: ['avis', 'dateAvis'],
  SBD: ['avisReferent', 'dateAvis', 'perimetreExamine'],
  DPO: ['dateTransmission', 'referenceDpo', 'dateRetour', 'objetSaisine', 'interlocuteurId'],
  SLR_SLA: ['accordResponsable'],
};

export const VueAdmin = {
  components: { Badge, Icone, Vide, Onglets, Encadre },
  setup() {
    const S = computed(() => etat.session);
    const admin = computed(() => S.value.droits.admin);
    const onglet = ref(etat.route.query.onglet || 'gouvernance');
    const p = ref(null);
    const personnes = ref([]);
    const matrice = ref([]);
    const questions = ref([]);
    const reprise = ref(null);
    const detailRepris = ref(false);
    const listes = reactive({ entites: '', phases: '', domainesRelecture: '' });
    const charger = async () => {
      p.value = await get('/api/parametres');
      personnes.value = await get('/api/personnes', { inactifs: 1 });
      matrice.value = (await get('/api/habilitations')).matrice;
      questions.value = JSON.parse(JSON.stringify(p.value.questionnaireSbd.questions));
      for (const k of Object.keys(listes)) listes[k] = p.value[k].join('\n');
    };
    onMounted(charger);
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const onglets = [
      { cle: 'gouvernance', libelle: 'Règles de gouvernance' }, { cle: 'referentiels', libelle: 'Référentiels' }, { cle: 'sharepoint', libelle: 'SharePoint' },
      { cle: 'sbd', libelle: 'Questionnaire SBD' }, { cle: 'annuaire', libelle: 'Annuaire' }, { cle: 'habilitations', libelle: 'Habilitations' },
      { cle: 'incidents', libelle: "Simulation d'incidents" }, { cle: 'reprise', libelle: 'Reprise Excel' }, { cle: 'donnees', libelle: 'Données' },
    ];
    const R = computed(() => S.value.referentiels);
    async function rafraichirSession() { etat.session = await get('/api/session'); }
    async function enregistrer(champs) {
      const corps = {};
      for (const c of champs) corps[c] = p.value[c];
      if (champs.includes('entites')) for (const k of Object.keys(listes)) corps[k] = listes[k].split('\n').map((x) => x.trim()).filter(Boolean);
      const r = await agir(() => put('/api/parametres', { ...corps, _rev: p.value._rev }), 'Paramètres enregistrés (changement tracé au journal)');
      if (r) { p.value = r; await rafraichirSession(); }
    }
    const basculerListe = (liste, v) => { const i = liste.indexOf(v); if (i >= 0) liste.splice(i, 1); else liste.push(v); };
    async function editerPersonne(x) {
      const v = await demander({ titre: x ? `Modifier ${x.nomComplet}` : 'Ajouter une personne', champs: [
        { cle: 'prenom', libelle: 'Prénom', valeur: x ? x.prenom : '', requis: true }, { cle: 'nom', libelle: 'Nom', valeur: x ? x.nom : '', requis: true },
        { cle: 'email', libelle: 'E-mail', valeur: x ? x.email : '', requis: true }, { cle: 'telephone', libelle: 'Téléphone', valeur: x ? x.telephone : '' },
        { cle: 'fonction', libelle: 'Fonction', valeur: x ? x.fonction : '' }, { cle: 'entite', libelle: 'Entité', valeur: x ? x.entite : '' },
        { cle: 'roles', libelle: 'Rôles applicatifs', type: 'personnes', valeur: x ? [...x.roles] : [], options: Object.entries(R.value.roles).map(([id, nom]) => ({ id, nom })) },
        { cle: 'actif', libelle: 'Compte actif', type: 'case', valeur: x ? x.actif : true }] });
      if (!v) return;
      const r = await agir(() => (x ? put(`/api/personnes/${x.id}`, { ...v, _rev: x._rev }) : post('/api/personnes', v)), 'Annuaire mis à jour');
      if (r) { await charger(); await rafraichirSession(); }
    }
    async function publierQuestionnaire() {
      const r = await agir(() => put('/api/questionnaire-sbd', { questions: questions.value }), (q) => `Questionnaire SBD v${q.version} publié`);
      if (r) charger();
    }
    async function analyser(ev) {
      const file = ev.target.files[0];
      if (!file) return;
      const f = await lireFichier(file);
      reprise.value = await agir(() => post('/api/reprise/analyse', f));
      ev.target.value = '';
    }
    async function validerReprise() {
      if (!await confirmer(`Créer ${reprise.value.resume.projetsACreer} projet(s) et ${reprise.value.resume.documentsACreer} DAT ? Les lignes ignorées ne seront pas reprises.`, 'Valider la reprise')) return;
      const r = await agir(() => post('/api/reprise/validation', { jeton: reprise.value.jeton, detailRepris: detailRepris.value }), (x) => `Reprise effectuée : ${x.projets.length} projet(s), ${x.documents} DAT`);
      if (r) reprise.value = { ...reprise.value, termine: r };
    }
    async function restaurer(ev) {
      const file = ev.target.files[0];
      if (!file) return;
      if (!await confirmer(`Remplacer toutes les données par le contenu de « ${file.name} » ?`, 'Restaurer une sauvegarde', 'Restaurer')) return;
      const f = await lireFichier(file);
      if (await agir(() => post('/api/admin/restauration', f), 'Sauvegarde restaurée')) { await rafraichirSession(); recharger(); }
    }
    async function reinitialiser() {
      if (!await demander({ titre: 'Réinitialiser les données de démonstration', message: 'Toutes les données (projets, séances, courriels, documents déposés) seront remplacées par le jeu de démonstration initial, recalculé à la date du jour.', bouton: 'Réinitialiser', danger: true })) return;
      if (await agir(() => post('/api/admin/reinitialisation'), 'Données de démonstration rechargées')) { await rafraichirSession(); recharger(); }
    }
    async function simulation(cle, val) {
      const sim = { ...p.value.simulation, [cle]: val };
      const r = await agir(() => put('/api/parametres', { simulation: sim }), val ? 'Incident simulé activé' : 'Incident simulé désactivé');
      if (r) { p.value = r; await rafraichirSession(); }
    }
    return { S, admin, onglet, onglets, changer, p, personnes, matrice, questions, reprise, detailRepris, listes, R, enregistrer, basculerListe, editerPersonne, publierQuestionnaire, analyser, validerReprise, restaurer, reinitialiser, simulation, CHAMPS_FICHES, fmt };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Administration</h1><div class="sous-titre">Les « arbitrages avant réalisation » du cahier des charges sont des paramètres : ils peuvent être ajustés sans redéveloppement.</div></div></div>
    <Encadre v-if="!admin" type="info" style="margin-bottom:12px">Consultation seule : les paramètres et référentiels sont maintenus par l'administrateur (Marc Dubois dans la démonstration).</Encadre>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>
    <template v-if="p">

    <div v-if="onglet === 'gouvernance'">
      <div class="grille g2">
        <div class="carte"><div class="carte-entete"><h3>Relecture et passage en TASC</h3></div><div class="carte-corps">
          <div class="champ"><label>Remarque bloquante ouverte</label>
            <label class="case"><input type="radio" value="EMPECHE" v-model="p.regleRemarqueBloquante" :disabled="!admin"> Empêche la présentation en TASC (proposé par défaut)</label>
            <label class="case"><input type="radio" value="AVERTIT" v-model="p.regleRemarqueBloquante" :disabled="!admin"> Avertissement seulement</label></div>
          <div class="champ"><label>Avis obligatoires avant la TASC</label><label v-for="r in R.rolesEquipe" :key="r.code" class="case"><input type="checkbox" :checked="p.avisObligatoires.includes(r.code)" @change="basculerListe(p.avisObligatoires, r.code)" :disabled="!admin"> {{ r.libelle }}</label></div>
          <div class="champ"><label class="case"><input type="checkbox" v-model="p.delegationDecision" :disabled="!admin"> Le délégataire désigné sur la séance peut entériner les décisions</label></div>
        </div></div>
        <div class="carte"><div class="carte-entete"><h3>Réserves, publication et DPO</h3></div><div class="carte-corps">
          <div class="champ"><label>Publication d'un DAT validé avec réserve</label>
            <label class="case"><input type="radio" value="IMMEDIATE" v-model="p.reglePublicationReserve" :disabled="!admin"> Publication immédiate (le PDF mentionne les réserves)</label>
            <label class="case"><input type="radio" value="APRES_LEVEE" v-model="p.reglePublicationReserve" :disabled="!admin"> Après levée de toutes les réserves</label></div>
          <div class="champ"><label class="case"><input type="checkbox" v-model="p.referenceDpoExigee" :disabled="!admin"> Référence DPO exigée pour terminer la fiche DPO</label></div>
          <div class="champ"><label>Source officielle du numéro DPO</label><input v-model="p.sourceReferenceDpo" :disabled="!admin"></div>
          <div class="champ"><label>Profil de protection du PDF</label><label class="case"><input type="checkbox" v-model="p.protectionPdf.filigrane" :disabled="!admin"> Filigrane</label>
            <input v-model="p.protectionPdf.texteFiligrane" :disabled="!admin" placeholder="Texte du filigrane"></div>
          <div class="champ"><label>Protection après téléchargement</label><input v-model="p.protectionPdf.protectionApresTelechargement" :disabled="!admin"></div>
          <div class="champ"><label class="case"><input type="checkbox" v-model="p.protectionPdf.signature" :disabled="!admin"> Signature requise</label></div>
        </div></div>
      </div>
      <div class="carte"><div class="carte-entete"><h3>Parcours par type de DAT</h3><span class="muted petit">Seuils et parcours DAT-D/C/F à définir par type (cochez « à confirmer » tant que l'arbitrage n'est pas rendu).</span></div>
        <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Type</th><th>Libellé</th><th>Pré-TASC obligatoire</th><th>Seuil Pré-TASC %</th><th>Seuil TASC %</th><th>À confirmer</th></tr></thead><tbody>
          <tr v-for="t in R.typesDat" :key="t"><td class="gras">{{ t }}</td><td><input v-model="p.typesDat[t].libelle" :disabled="!admin" style="width:110px"></td><td><input type="checkbox" v-model="p.parcours[t].preTascObligatoire" :disabled="!admin"></td>
            <td><input type="number" min="0" max="100" v-model.number="p.parcours[t].seuilPreTasc" :disabled="!admin" style="width:80px"></td><td><input type="number" min="0" max="100" v-model.number="p.parcours[t].seuilTasc" :disabled="!admin" style="width:80px"></td><td><input type="checkbox" v-model="p.parcours[t].aConfirmer" :disabled="!admin"></td></tr></tbody></table></div></div>
      <div class="grille g2">
        <div class="carte"><div class="carte-entete"><h3>Destinataires des demandes par rôle</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
          <tr v-for="r in R.rolesEquipe" :key="r.code"><td>{{ r.libelle }}</td><td><select v-model="p.destinataires[r.code]" :disabled="!admin"><option value="REQUIS">Participant requis</option><option value="INFORME">Personne informée</option><option value="SI_APPLICABLE">Requis si la fiche est applicable</option><option value="NON">Non destinataire</option></select></td></tr></tbody></table></div></div>
        <div class="carte"><div class="carte-entete"><h3>Champs obligatoires pour terminer une fiche</h3></div><div class="carte-corps">
          <div v-for="(champs, type) in CHAMPS_FICHES" :key="type" class="champ"><label>{{ R.typesFiche[type] }}</label>
            <div class="ligne-flex"><label v-for="c in champs" :key="c" class="case"><input type="checkbox" :checked="(p.champsObligatoires[type] || []).includes(c)" @change="basculerListe(p.champsObligatoires[type], c)" :disabled="!admin"> {{ R.libellesChamps[c] || c }}</label></div></div></div></div>
      </div>
      <div class="actions" v-if="admin" style="margin-top:12px"><button class="btn primaire" @click="enregistrer(['regleRemarqueBloquante','avisObligatoires','delegationDecision','reglePublicationReserve','referenceDpoExigee','sourceReferenceDpo','protectionPdf','parcours','typesDat','destinataires','champsObligatoires'])">Enregistrer les règles</button></div>
    </div>

    <div v-if="onglet === 'referentiels'" class="carte"><div class="carte-corps"><div class="champs">
      <div class="champ"><label>Organisation</label><input v-model="p.organisation" :disabled="!admin"></div>
      <div class="champ"><label>Boîte fonctionnelle TASC</label><input v-model="p.boiteTasc" :disabled="!admin"></div>
      <div class="champ"><label>URL de l'application (liens des courriels)</label><input v-model="p.urlApplication" :disabled="!admin"></div>
      <div class="champ"><label>Lieu par défaut</label><input v-model="p.lieuParDefaut" :disabled="!admin"></div>
      <div class="champ"><label>Durée par défaut Pré-TASC (min)</label><input type="number" v-model.number="p.dureesParDefaut.PRE_TASC" :disabled="!admin"></div>
      <div class="champ"><label>Durée par défaut TASC (min)</label><input type="number" v-model.number="p.dureesParDefaut.TASC" :disabled="!admin"></div>
      <div class="champ"><label>Entités (une par ligne)</label><textarea v-model="listes.entites" :disabled="!admin" style="min-height:130px"></textarea></div>
      <div class="champ"><label>Phases (une par ligne)</label><textarea v-model="listes.phases" :disabled="!admin" style="min-height:130px"></textarea></div>
      <div class="champ large"><label>Domaines de relecture (un par ligne)</label><textarea v-model="listes.domainesRelecture" :disabled="!admin" style="min-height:130px"></textarea></div>
    </div><button v-if="admin" class="btn primaire" @click="enregistrer(['organisation','boiteTasc','urlApplication','lieuParDefaut','dureesParDefaut','entites'])">Enregistrer</button></div></div>

    <div v-if="onglet === 'sharepoint'" class="carte"><div class="carte-corps">
      <Encadre type="info" style="margin-bottom:12px">Le site et la bibliothèque des DAT sont paramétrés séparément de ceux des relectures historiques. Dans le prototype, les dépôts sont simulés dans le dossier <code>data/sharepoint/</code>. Un droit dans l'application ne confère pas à lui seul un accès SharePoint.</Encadre>
      <table class="tableau"><thead><tr><th>Usage</th><th>Site</th><th>Bibliothèque</th></tr></thead><tbody>
        <tr v-for="(z, k) in p.sharepoint" :key="k"><td class="gras">{{ { dat: 'Dossiers DAT (sources Word, copies figées)', relectures: 'Relectures historiques', publications: 'DAT publiés (PDF de référence)', comptesRendus: 'Comptes rendus TASC' }[k] }}</td><td><input v-model="z.site" :disabled="!admin" style="width:100%"></td><td><input v-model="z.bibliotheque" :disabled="!admin"></td></tr></tbody></table>
      <button v-if="admin" class="btn primaire" style="margin-top:12px" @click="enregistrer(['sharepoint'])">Enregistrer</button></div></div>

    <div v-if="onglet === 'sbd'" class="carte"><div class="carte-entete"><h3>Questionnaire SBD — version {{ p.questionnaireSbd.version }}</h3><span class="muted petit">maintenu par la SSI · publié le {{ fmt.date(p.questionnaireSbd.majLe) }}</span></div>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Identifiant</th><th>Thème</th><th>Exigence / question</th><th></th></tr></thead><tbody>
        <tr v-for="(q, i) in questions" :key="i"><td><input v-model="q.id" :disabled="!S.droits.ssi" style="width:90px"></td><td><input v-model="q.theme" :disabled="!S.droits.ssi"></td><td><input v-model="q.libelle" :disabled="!S.droits.ssi" style="width:100%"></td><td><button v-if="S.droits.ssi" class="btn lien" @click="questions.splice(i, 1)">✕</button></td></tr></tbody></table></div>
      <div class="carte-corps actions" v-if="S.droits.ssi"><button class="btn" @click="questions.push({ id: '', theme: '', libelle: '' })">+ Question</button><button class="btn primaire" @click="publierQuestionnaire">Publier une nouvelle version</button>
        <span class="muted petit">Les fiches existantes conservent leur version ; elles peuvent être migrées depuis la fiche.</span></div></div>

    <div v-if="onglet === 'annuaire'" class="carte"><div class="carte-entete"><h3>Annuaire ({{ personnes.length }})</h3><button v-if="admin" class="btn primaire" @click="editerPersonne(null)"><Icone nom="plus"/>Ajouter</button></div>
      <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Nom</th><th>Fonction</th><th>E-mail</th><th>Rôles applicatifs</th><th>Actif</th><th></th></tr></thead><tbody>
        <tr v-for="x in personnes" :key="x.id" :class="{ attenue: !x.actif }"><td class="gras">{{ x.nomComplet }}<div class="petit muted mono">{{ x.id }}</div></td><td>{{ x.fonction }}<div class="petit muted">{{ x.entite }}</div></td><td class="petit">{{ x.email }}</td>
          <td><span v-for="r in x.roles" :key="r" class="chip">{{ R.roles[r] }}</span></td><td>{{ x.actif ? 'Oui' : 'Non' }}</td><td><button v-if="admin" class="btn petit" @click="editerPersonne(x)">Modifier</button></td></tr></tbody></table></div></div>

    <div v-if="onglet === 'habilitations'" class="carte"><div class="carte-entete"><h3>Matrice des habilitations</h3><span class="muted petit">Appliquée aux écrans, recherches, compteurs, exports et liens.</span></div>
      <div class="tableau-conteneur"><table class="tableau"><tbody><tr v-for="m in matrice" :key="m.role"><td class="gras" style="width:240px">{{ m.libelle }}</td><td><ul style="margin:0;padding-left:18px"><li v-for="d in m.droits" :key="d">{{ d }}</li></ul></td></tr></tbody></table></div></div>

    <div v-if="onglet === 'incidents'" class="carte"><div class="carte-entete"><h3>Simulation d'incidents (recette A6)</h3></div><div class="carte-corps">
      <p>Ces interrupteurs permettent de rejouer les cas d'échec prévus par le cahier des charges sans infrastructure réelle.</p>
      <div class="champ"><label class="case"><input type="checkbox" :checked="p.simulation.echecCourriel" @change="simulation('echecCourriel', $event.target.checked)" :disabled="!(admin || S.droits.responsable)"> Messagerie indisponible (l'envoi des demandes échoue ; la relance n'envoie pas de doublon)</label></div>
      <div class="champ"><label class="case"><input type="checkbox" :checked="p.simulation.echecSharePoint" @change="simulation('echecSharePoint', $event.target.checked)" :disabled="!(admin || S.droits.responsable)"> Dépôt SharePoint indisponible (la publication des PDF et des CR échoue ; la reprise publie une seule édition)</label></div>
    </div></div>

    <div v-if="onglet === 'reprise'">
      <div class="carte"><div class="carte-entete"><h3>Reprise des classeurs Excel existants</h3></div><div class="carte-corps">
        <ol class="recette"><li>Téléchargez le <a href="/api/reprise/modele.xlsx">modèle de reprise (.xlsx)</a> : onglets Projets et Documents, correspondance colonnes ↔ formulaires.</li>
          <li>Déposez le classeur complété : l'analyse présente doublons, références DPO manquantes, documents orphelins et personnes inconnues <strong>avant</strong> toute validation.</li>
          <li>Validez : l'original est conservé dans la bibliothèque des relectures historiques et chaque projet indique si son détail a été repris.</li></ol>
        <div class="ligne-flex" v-if="S.droits.reprise"><input type="file" accept=".xlsx" @change="analyser"></div>
        <Encadre v-else type="warn">Réservé à l'administrateur et au responsable de département.</Encadre></div></div>
      <template v-if="reprise">
        <Encadre v-if="reprise.termine" type="ok">Reprise effectuée : {{ reprise.termine.projets.join(', ') }} — original conservé : <a :href="reprise.termine.original.lien" target="_blank">{{ reprise.termine.original.nom }}</a></Encadre>
        <div class="grille g4" style="margin:16px 0">
          <div class="tuile"><div class="libelle">Projets à créer</div><div class="valeur">{{ reprise.resume.projetsACreer }}</div></div>
          <div class="tuile"><div class="libelle">DAT à créer</div><div class="valeur">{{ reprise.resume.documentsACreer }}</div></div>
          <div class="tuile alerte"><div class="libelle">Lignes ignorées</div><div class="valeur">{{ reprise.resume.ignores }}</div></div>
          <div class="tuile vigilance"><div class="libelle">Anomalies</div><div class="valeur">{{ reprise.anomalies.doublons.length + reprise.anomalies.dpoManquantes.length + reprise.anomalies.orphelins.length + reprise.anomalies.personnesInconnues.length + reprise.anomalies.bloquantes.length }}</div></div></div>
        <div class="grille g2">
          <div class="carte" v-for="(l, k) in { doublons: 'Doublons', dpoManquantes: 'Références DPO manquantes', orphelins: 'Documents orphelins', personnesInconnues: 'Personnes inconnues de l’annuaire', bloquantes: 'Anomalies bloquantes' }" :key="k"><div class="carte-entete"><h3>{{ l }}</h3><span class="badge plat">{{ reprise.anomalies[k].length }}</span></div>
            <div class="carte-corps"><ul class="liste-simple"><li v-for="(a, i) in reprise.anomalies[k]" :key="i" class="petit">{{ a }}</li><li v-if="!reprise.anomalies[k].length" class="muted petit">Aucune</li></ul></div></div></div>
        <div class="carte"><div class="carte-entete"><h3>Projets</h3></div><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Ligne</th><th>Code</th><th>Intitulé</th><th>Action</th><th>Anomalies</th></tr></thead><tbody>
          <tr v-for="x in reprise.projets" :key="x.ligne"><td>{{ x.ligne }}</td><td>{{ x.code || '(auto)' }}</td><td>{{ x.intitule }}</td><td><Badge :code="x.action === 'CREER' ? 'VALIDE' : 'ANNULEE'" :libelle="x.action === 'CREER' ? 'Créer' : 'Ignorer'"/></td><td class="petit">{{ x.anomalies.join(' · ') }}</td></tr></tbody></table></div></div>
        <div class="carte"><div class="carte-entete"><h3>Documents</h3></div><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Ligne</th><th>Projet</th><th>Type</th><th>Version</th><th>Décision</th><th>Action</th><th>Anomalies</th></tr></thead><tbody>
          <tr v-for="x in reprise.documents" :key="x.ligne"><td>{{ x.ligne }}</td><td>{{ x.code }}</td><td>{{ x.type }}</td><td>{{ x.version }}</td><td>{{ x.issue || '—' }}</td><td><Badge :code="x.action === 'CREER' ? 'VALIDE' : 'ANNULEE'" :libelle="x.action === 'CREER' ? 'Créer' : 'Ignorer'"/></td><td class="petit">{{ x.anomalies.join(' · ') }}</td></tr></tbody></table></div></div>
        <div class="actions" v-if="!reprise.termine"><label class="case"><input type="checkbox" v-model="detailRepris"> Le détail historique est repris dans ArchiTASC (sinon : « consultable dans le classeur Excel d'origine »)</label><button class="btn primaire" @click="validerReprise">Valider la reprise</button></div>
      </template>
    </div>

    <div v-if="onglet === 'donnees'" class="grille g2">
      <div class="carte"><div class="carte-entete"><h3>Stockage</h3></div><div class="carte-corps"><dl class="kv">
        <dt>Mode</dt><dd>{{ S.systeme.stockage === 'xml' ? 'Mémoire + fichier XML' : S.systeme.stockage === 'xlsx' ? 'Mémoire + classeur Excel' : 'Mémoire seule (non persistant)' }}</dd>
        <dt>Fichier</dt><dd class="mono">{{ S.systeme.fichier || '—' }}</dd><dt>Version</dt><dd>{{ S.systeme.version }}</dd></dl>
        <p class="petit muted" style="margin-top:10px">Changer de mode : <code>npm run start:xlsx</code> ou <code>npm run start:memoire</code> (voir README).</p></div></div>
      <div class="carte"><div class="carte-entete"><h3>Sauvegarde et restauration</h3></div><div class="carte-corps pile">
        <template v-if="admin"><div class="actions"><a class="btn" href="/api/admin/sauvegarde.xml"><Icone nom="telecharger"/>Sauvegarde XML</a><a class="btn" href="/api/admin/sauvegarde.xlsx"><Icone nom="telecharger"/>Sauvegarde Excel</a></div>
          <div class="champ"><label>Restaurer une sauvegarde (.xml ou .xlsx)</label><input type="file" accept=".xml,.xlsx" @change="restaurer"></div>
          <div><button class="btn danger" @click="reinitialiser">Réinitialiser les données de démonstration</button></div></template>
        <Encadre v-else type="info">Réservé à l'administrateur.</Encadre></div></div>
    </div>
    </template>
  </div>`,
};
