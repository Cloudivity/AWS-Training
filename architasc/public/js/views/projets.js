// Portefeuille et fiche projet (chapitre 1).
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, confirmer, aller, fmt, etat, changerOnglet, recharger } from '../lib.js';
import { Badge, Progression, Icone, Vide, Onglets, Encadre, Personne, ChoixPersonne, Chronologie } from '../components/ui.js';

export async function creerProjet() {
  const s = etat.session;
  const v = await demander({
    titre: 'Créer ou reprendre un projet', bouton: 'Créer le projet',
    message: "L'identifiant est stable : laissez-le vide pour qu'il soit attribué automatiquement (PRJ-année-numéro).",
    champs: [
      { cle: 'code', libelle: 'Identifiant (facultatif)', placeholder: 'PRJ-2026-060' },
      { cle: 'intitule', libelle: 'Intitulé', requis: true },
      { cle: 'entite', libelle: 'Entité', type: 'select', requis: true, options: s.parametres.entites.map((e) => ({ v: e, l: e })) },
      { cle: 'phase', libelle: 'Phase', type: 'select', valeur: 'Cadrage', options: s.parametres.phases.map((e) => ({ v: e, l: e })) },
      { cle: 'architecteReferentId', libelle: 'Architecte référent', type: 'personne', role: 'ARCHITECTE', requis: true },
      { cle: 'objectif', libelle: 'Objectif', type: 'textarea' },
    ],
  });
  if (!v) return;
  try {
    const p = await post('/api/projets', v);
    aller(`/projets/${p.id}`);
  } catch (e) {
    if (e.status === 409 && e.details && e.details.doublonId) {
      const ok = await confirmer(`${e.message}\n\nCréer malgré tout un nouveau projet ?`, 'Doublon probable', 'Créer quand même');
      if (ok) { const p = await agir(() => post('/api/projets', { ...v, forcer: true })); if (p) aller(`/projets/${p.id}`); }
    } else agir(() => Promise.reject(e));
  }
}

export const VueProjets = {
  components: { Badge, Icone, Vide },
  setup() {
    const filtres = reactive({ texte: '', entite: '', architecte: '', statut: 'ACTIF' });
    const projets = ref(null);
    const charger = async () => { projets.value = await get('/api/projets', filtres); };
    onMounted(charger);
    const architectes = computed(() => etat.session.personnes.filter((p) => p.roles.includes('ARCHITECTE')));
    return { filtres, projets, charger, etat, fmt, aller, creerProjet, architectes };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Portefeuille des projets</h1><div class="sous-titre">Point d'entrée commun aux acteurs, aux DAT, aux fiches métier et au calendrier.</div></div>
      <div class="actions"><a class="btn" href="/api/exports/portefeuille.xlsx"><Icone nom="telecharger"/>Export Excel</a>
        <button v-if="etat.session.droits.responsable" class="btn primaire" @click="creerProjet"><Icone nom="plus"/>Nouveau projet</button></div></div>
    <div class="filtres">
      <div class="champ"><label>Texte</label><input v-model="filtres.texte" @input="charger" placeholder="Code, intitulé, objectif"></div>
      <div class="champ"><label>Entité</label><select v-model="filtres.entite" @change="charger"><option value="">Toutes</option><option v-for="e in etat.session.parametres.entites" :key="e">{{ e }}</option></select></div>
      <div class="champ"><label>Architecte référent</label><select v-model="filtres.architecte" @change="charger"><option value="">Tous</option><option v-for="p in architectes" :key="p.id" :value="p.id">{{ p.nomComplet }}</option></select></div>
      <div class="champ"><label>Statut</label><select v-model="filtres.statut" @change="charger"><option value="ACTIF">Actifs</option><option value="ARCHIVE">Archivés</option><option value="">Tous</option></select></div>
    </div>
    <div class="carte"><div class="tableau-conteneur">
      <Vide v-if="projets && !projets.length" texte="Aucun projet dans votre périmètre pour ces critères."/>
      <table class="tableau" v-else-if="projets"><thead><tr><th>Projet</th><th>Architecte</th><th>Chef de projet</th><th>Livrables</th><th>Prochain comité</th><th class="num">Obstacles</th><th>Mise à jour</th></tr></thead>
        <tbody><tr v-for="p in projets" :key="p.id" class="cliquable" @click="aller('/projets/' + p.id)">
          <td><span class="etiquette">{{ p.id }}</span> <span v-if="p.statut === 'ARCHIVE'" class="badge plat">Archivé</span><div class="gras">{{ p.intitule }}</div><div class="petit muted">{{ p.entite }} · {{ p.phase }}</div></td>
          <td>{{ p.architecte ? p.architecte.nom : '' }}</td>
          <td><span v-if="p.chefProjet">{{ p.chefProjet }}</span><span v-else class="vacant">À affecter</span></td>
          <td><div v-for="d in p.dats" :key="d.id" class="petit"><span class="etiquette type">{{ d.type }}</span> {{ d.libelleEtape }}</div><span v-if="!p.dats.length" class="muted">—</span></td>
          <td class="nowrap"><template v-if="p.prochainComite">{{ p.prochainComite.libelleType }} · {{ fmt.date(p.prochainComite.date) }}<div class="petit" :class="p.prochainComite.confirmee ? '' : 'muted'">{{ p.prochainComite.confirmee ? 'confirmée' : 'souhaitée' }} — {{ p.prochainComite.dat }}</div></template><span v-else class="muted">—</span></td>
          <td class="num"><span v-if="p.obstacles" class="drapeau">{{ p.obstacles }}</span><span v-else class="muted">0</span></td>
          <td class="nowrap petit">{{ fmt.date(p.derniereMaj) }}</td>
        </tr></tbody></table>
    </div></div>
  </div>`,
};

/* ------------------------------------------------------------ Fiche projet */

export const VueProjet = {
  props: { id: String },
  components: { Badge, Progression, Icone, Vide, Onglets, Encadre, Personne, ChoixPersonne, Chronologie },
  setup(props) {
    const d = ref(null);
    const onglet = ref(etat.route.query.onglet || 'synthese');
    const edition = ref(null);
    const charger = async () => { d.value = await get(`/api/projets/${props.id}`); };
    onMounted(() => charger().catch((e) => { d.value = { erreur: e.message }; }));
    const changer = (o) => { onglet.value = o; changerOnglet(o); };
    const R = computed(() => etat.session.referentiels);
    const onglets = computed(() => d.value && d.value.projet ? [
      { cle: 'synthese', libelle: 'Synthèse' },
      { cle: 'equipe', libelle: 'Équipe', nb: d.value.equipe.filter((e) => e.vacant).length ? `${d.value.equipe.filter((e) => e.vacant).length} à affecter` : null },
      { cle: 'livrables', libelle: 'Livrables', nb: d.value.livrables.length },
      { cle: 'fiches', libelle: 'Fiches métier', nb: d.value.fiches.length },
      { cle: 'seances', libelle: 'Séances', nb: d.value.passages.length },
      { cle: 'historique', libelle: 'Actions et historique', nb: d.value.aFaire.length },
    ] : []);

    async function modifier() {
      const p = d.value.projet;
      const v = await demander({ titre: 'Modifier la synthèse du projet', champs: [
        { cle: 'intitule', libelle: 'Intitulé', valeur: p.intitule, requis: true },
        { cle: 'entite', libelle: 'Entité', type: 'select', valeur: p.entite, options: etat.session.parametres.entites.map((e) => ({ v: e, l: e })) },
        { cle: 'phase', libelle: 'Phase', type: 'select', valeur: p.phase, options: etat.session.parametres.phases.map((e) => ({ v: e, l: e })) },
        { cle: 'objectif', libelle: 'Objectif', type: 'textarea', valeur: p.objectif },
        { cle: 'pointBloquant', libelle: 'Point bloquant (saisie libre)', type: 'textarea', valeur: p.pointBloquant, aide: 'Les obstacles calculés (seuils, remarques, avis) sont affichés automatiquement.' },
      ] });
      if (v && await agir(() => put(`/api/projets/${props.id}`, { ...v, _rev: p._rev }), 'Fiche projet mise à jour')) charger();
    }
    async function affecter() {
      const v = await demander({ titre: "Réaffecter l'architecte référent", message: "L'ancien titulaire et sa période de responsabilité sont conservés dans l'historique.", champs: [
        { cle: 'personneId', libelle: 'Nouvel architecte référent', type: 'personne', role: 'ARCHITECTE', requis: true },
        { cle: 'motif', libelle: 'Motif', type: 'textarea' },
      ] });
      if (v && await agir(() => post(`/api/projets/${props.id}/affectation`, { ...v, _rev: d.value.projet._rev }), 'Affectation enregistrée')) charger();
    }
    async function archiver() {
      const archive = d.value.projet.statut !== 'ARCHIVE';
      const v = await demander({ titre: archive ? 'Archiver le projet' : 'Réactiver le projet', champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea' }], bouton: archive ? 'Archiver' : 'Réactiver', danger: archive });
      if (v && await agir(() => post(`/api/projets/${props.id}/archivage`, { archive, motif: v.motif, _rev: d.value.projet._rev }), archive ? 'Projet archivé' : 'Projet réactivé')) charger();
    }
    // Équipe
    function editerEquipe() {
      edition.value = d.value.equipe.map((e) => ({ role: e.role, libelleRole: e.libelleRole, personneId: e.titulaire ? e.titulaire.id : null, suppleantId: e.suppleant ? e.suppleant.id : null }));
    }
    function ajouterPair() {
      const i = edition.value.map((e) => e.role).lastIndexOf('PAIR');
      edition.value.splice(i + 1, 0, { role: 'PAIR', libelleRole: 'Pair', personneId: null, suppleantId: null });
    }
    const roleGlobal = (code) => (R.value.rolesEquipe.find((r) => r.code === code) || {}).roleGlobal;
    async function enregistrerEquipe() {
      const ok = await agir(() => put(`/api/projets/${props.id}/equipe`, { equipe: edition.value, _rev: d.value.projet._rev }), 'Équipe enregistrée');
      if (ok) { edition.value = null; charger(); }
    }
    // Livrables
    async function nouveauDat() {
      const v = await demander({ titre: 'Créer un DAT', message: 'La rédaction reste dans Word : renseignez le lien SharePoint du document.', champs: [
        { cle: 'type', libelle: 'Type', type: 'select', requis: true, options: R.value.typesDat.map((t) => ({ v: t, l: etat.session.parametres.typesDat[t].libelle })) },
        { cle: 'numeroVersion', libelle: 'Numéro de version initial', valeur: 'v0.1' },
        { cle: 'titre', libelle: 'Titre', requis: true, large: true },
        { cle: 'proprietaireId', libelle: 'Architecte propriétaire', type: 'personne', role: 'ARCHITECTE', valeur: etat.session.utilisateur.roles.includes('ARCHITECTE') ? etat.session.utilisateur.id : d.value.projet.architecte.id },
        { cle: 'lienWord', libelle: 'Lien SharePoint du document Word', placeholder: 'https://entreprise.sharepoint.com/…', large: true },
      ] });
      if (v) { const dat = await agir(() => post(`/api/projets/${props.id}/dats`, v), 'DAT créé'); if (dat) aller(`/dats/${dat.id}`); }
    }
    async function nouvelleFiche() {
      const v = await demander({ titre: 'Créer une fiche métier', champs: [
        { cle: 'type', libelle: 'Type de fiche', type: 'select', requis: true, options: Object.entries(R.value.typesFiche).map(([k, l]) => ({ v: k, l })) },
        { cle: 'proprietaireId', libelle: 'Propriétaire', type: 'personne', aide: 'Par défaut : le référent de l’équipe pour ce domaine.' },
        { cle: 'echeance', libelle: 'Échéance', type: 'date' },
        { cle: 'perimetre', libelle: 'Périmètre' },
        { cle: 'datsCouverts', libelle: 'DAT couverts', type: 'personnes', options: d.value.livrables.map((l) => ({ id: l.id, nom: `${l.libelleType} — ${l.titre}` })) },
      ] });
      if (v) { const f = await agir(() => post(`/api/projets/${props.id}/fiches`, { ...v, proprietaireId: v.proprietaireId || undefined }), 'Fiche créée'); if (f) aller(`/fiches/${f.id}`); }
    }
    const niveau = (n) => ({ BLOQUANT: 'bad', AVERTISSEMENT: 'warn', INFO: 'info' }[n]);
    return { d, onglet, onglets, changer, R, fmt, etat, aller, modifier, affecter, archiver, edition, editerEquipe, ajouterPair, enregistrerEquipe, roleGlobal, nouveauDat, nouvelleFiche, niveau, recharger };
  },
  template: `<div>
    <Encadre v-if="d && d.erreur" type="bad">{{ d.erreur }}</Encadre>
    <template v-if="d && d.projet">
    <div class="fil"><a href="#/projets">Portefeuille</a> › {{ d.projet.id }}</div>
    <div class="entete">
      <div class="titres"><h1>{{ d.projet.intitule }}</h1>
        <div class="sous-titre ligne-flex"><span class="etiquette">{{ d.projet.id }}</span><Badge :code="d.projet.statut === 'ACTIF' ? 'TENUE' : 'ANNULEE'" :libelle="d.projet.statut === 'ACTIF' ? 'Actif' : 'Archivé'"/><span>{{ d.projet.entite }}</span><span class="sep">·</span><span>Phase : {{ d.projet.phase }}</span><span class="sep">·</span><span>Architecte : {{ d.projet.architecte.nom }}</span></div></div>
      <div class="actions">
        <button v-if="d.droits.modifier" class="btn" @click="modifier">Modifier</button>
        <button v-if="d.droits.affecter" class="btn" @click="affecter">Réaffecter l'architecte</button>
        <button v-if="d.droits.archiver" class="btn" :class="d.projet.statut === 'ACTIF' ? 'danger' : ''" @click="archiver">{{ d.projet.statut === 'ACTIF' ? 'Archiver' : 'Réactiver' }}</button>
      </div>
    </div>
    <Onglets :onglets="onglets" :actif="onglet" @changer="changer"/>

    <!-- Synthèse -->
    <div v-if="onglet === 'synthese'" class="grille g21">
      <div>
        <div class="carte"><div class="carte-entete"><h3>Synthèse</h3></div><div class="carte-corps"><dl class="kv">
          <dt>Référence</dt><dd><span class="etiquette">{{ d.projet.id }}</span></dd>
          <dt>Nom du projet</dt><dd>{{ d.projet.intitule }}</dd>
          <dt>Entité</dt><dd>{{ d.projet.entite }}</dd>
          <dt>Objectif</dt><dd>{{ d.projet.objectif || '—' }}</dd>
          <dt>Phase</dt><dd>{{ d.projet.phase }}</dd>
          <dt>Statut</dt><dd>{{ d.projet.statut === 'ACTIF' ? 'Actif' : 'Archivé' }}</dd>
          <dt>Prochain comité</dt><dd><template v-if="d.prochainComite">{{ d.prochainComite.libelleType }} du {{ fmt.dateLongue(d.prochainComite.date) }} — {{ d.prochainComite.dat }} <Badge :code="d.prochainComite.confirmee ? 'CONFIRMEE' : 'ENVOYEE'" :libelle="d.prochainComite.confirmee ? 'date confirmée' : 'date souhaitée, non confirmée'"/></template><span v-else class="muted">Aucun passage demandé</span></dd>
          <dt>Point bloquant</dt><dd>{{ d.projet.pointBloquant || '—' }}</dd>
          <dt>Dernière mise à jour</dt><dd>{{ fmt.dateHeure(d.derniereMaj) }}</dd>
        </dl></div></div>
        <div class="carte"><div class="carte-entete"><h3>Livrables</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
          <tr v-for="l in d.livrables" :key="l.id" class="cliquable" @click="aller('/dats/' + l.id)"><td class="etroit"><span class="etiquette type">{{ l.libelleType }}</span></td><td>{{ l.titre }}</td><td><Badge :code="l.etape" :libelle="l.libelleEtape"/></td><td style="width:150px"><Progression :valeur="l.avancement"/></td></tr>
          <tr v-if="!d.livrables.length"><td class="muted">Aucun DAT.</td></tr></tbody></table></div></div>
      </div>
      <div>
        <div class="carte"><div class="carte-entete"><h3>Ce qui empêche le prochain passage en comité</h3></div><div class="carte-corps">
          <div v-if="!d.obstacles.length" class="encadre ok"><div class="corps">Aucun obstacle détecté.</div></div>
          <ul v-else class="liste-simple obstacles"><li v-for="(o, i) in d.obstacles" :key="i"><Badge :tonForce="niveau(o.niveau)" :libelle="o.niveau === 'BLOQUANT' ? 'Bloquant' : o.niveau === 'INFO' ? 'Suite' : 'Vigilance'"/> <a :href="'#/dats/' + o.datId" class="etiquette">{{ o.dat }}</a> {{ o.message }}</li></ul>
        </div></div>
        <div class="carte"><div class="carte-entete"><h3>Affectations de l'architecte référent</h3></div><div class="carte-corps serre"><table class="tableau"><tbody>
          <tr v-for="(a, i) in d.projet.affectations" :key="i"><td>{{ a.nom }}<div class="petit muted">{{ a.motif }}</div></td><td class="nowrap petit">du {{ fmt.date(a.debut) }}<br>{{ a.fin ? 'au ' + fmt.date(a.fin) : 'en cours' }}</td></tr></tbody></table></div></div>
        <div class="carte" v-if="d.projet.reprise"><div class="carte-entete"><h3>Reprise de l'historique</h3></div><div class="carte-corps petit">Repris de « {{ d.projet.reprise.source }} » (ligne {{ d.projet.reprise.ligne }}) le {{ fmt.date(d.projet.reprise.date) }}.<br>{{ d.projet.reprise.mention }}</div></div>
      </div>
    </div>

    <!-- Équipe -->
    <div v-if="onglet === 'equipe'" class="carte">
      <div class="carte-entete"><h3>Équipe projet</h3><span class="muted petit">Choix dans l'annuaire · cumul de rôles possible · suppléant facultatif</span>
        <template v-if="d.droits.equipe"><button v-if="!edition" class="btn" @click="editerEquipe">Modifier l'équipe</button>
          <template v-else><button class="btn" @click="ajouterPair"><Icone nom="plus"/>Ajouter un pair</button><button class="btn" @click="edition = null">Annuler</button><button class="btn primaire" @click="enregistrerEquipe">Enregistrer</button></template></template></div>
      <div class="tableau-conteneur"><table class="tableau">
        <thead><tr><th>Rôle</th><th>Titulaire</th><th>Suppléant</th><th>Contact</th></tr></thead>
        <tbody v-if="!edition"><tr v-for="(e, i) in d.equipe" :key="i"><td class="gras">{{ e.libelleRole }}</td><td><Personne :p="e.titulaire"/></td><td><Personne :p="e.suppleant" vide="—"/></td><td class="petit">{{ e.titulaire ? e.titulaire.email : '' }}</td></tr></tbody>
        <tbody v-else><tr v-for="(e, i) in edition" :key="i"><td class="gras">{{ e.libelleRole }}</td><td><ChoixPersonne v-model="e.personneId" :role="roleGlobal(e.role)" vide="À affecter"/></td><td><ChoixPersonne v-model="e.suppleantId" :role="roleGlobal(e.role)" vide="Aucun"/></td><td><button v-if="e.role === 'PAIR'" class="btn lien petit" @click="edition.splice(i, 1)">Retirer</button></td></tr></tbody>
      </table></div>
    </div>

    <!-- Livrables -->
    <div v-if="onglet === 'livrables'" class="carte">
      <div class="carte-entete"><h3>Livrables (DAT)</h3><span class="muted petit">Un nouveau brouillon reste distinct de la dernière version validée.</span><button v-if="d.droits.creerDat" class="btn primaire" @click="nouveauDat"><Icone nom="plus"/>Nouveau DAT</button></div>
      <div class="tableau-conteneur"><table class="tableau">
        <thead><tr><th>Type</th><th>Titre</th><th>Propriétaire</th><th>Avancement</th><th>Étape</th><th>Dernière décision</th><th>Version examinée</th><th>Documents</th></tr></thead>
        <tbody><tr v-for="l in d.livrables" :key="l.id" class="cliquable" @click="aller('/dats/' + l.id)">
          <td><span class="etiquette type">{{ l.libelleType }}</span></td>
          <td class="gras">{{ l.titre }}<div v-if="l.brouillon" class="petit"><Badge code="BROUILLON" :libelle="'Brouillon ' + l.brouillon.numero + ' en cours'"/></div></td>
          <td>{{ l.proprietaire ? l.proprietaire.nom : '' }}</td>
          <td style="min-width:130px"><Progression :valeur="l.avancement"/></td>
          <td><Badge :code="l.etape" :libelle="l.libelleEtape"/></td>
          <td><template v-if="l.derniereDecision"><Badge :code="l.derniereDecision.issue" :libelle="l.derniereDecision.libelle"/><div class="petit muted">{{ fmt.date(l.derniereDecision.date) }} · {{ l.derniereDecision.version }}</div></template><span v-else class="muted">Jamais examiné</span></td>
          <td>{{ l.versionExaminee || '—' }}</td>
          <td class="petit" @click.stop>
            <div v-if="l.lienWord"><a :href="l.lienWord" target="_blank" rel="noopener"><Icone nom="externe"/> Word (SharePoint)</a></div>
            <div v-if="l.reference && l.reference.pdf"><a :href="l.reference.pdf.lien" target="_blank"><Icone nom="fichier"/> PDF publié {{ l.reference.numero }}<span v-if="l.reference.edition"> (éd. {{ l.reference.edition }})</span></a></div>
            <div v-else class="muted">Pas de PDF publié</div></td>
        </tr><tr v-if="!d.livrables.length"><td colspan="8"><Vide texte="Aucun DAT pour ce projet."/></td></tr></tbody></table></div>
    </div>

    <!-- Fiches -->
    <div v-if="onglet === 'fiches'">
      <div class="mini-tuiles" style="margin-bottom:14px">
        <div class="tuile"><div class="libelle">Faites (terminées)</div><div class="valeur">{{ d.syntheseFiches.faites }}</div></div>
        <div class="tuile"><div class="libelle">Pas faites</div><div class="valeur">{{ d.syntheseFiches.pasFaites }}</div><div class="note">à faire, en cours, soumises</div></div>
        <div class="tuile"><div class="libelle">À qualifier</div><div class="valeur">{{ d.syntheseFiches.aQualifier }}</div></div>
        <div class="tuile"><div class="libelle">Non applicables</div><div class="valeur">{{ d.syntheseFiches.nonApplicables }}</div></div>
        <div class="tuile"><div class="libelle">Taux de réalisation</div><div class="valeur">{{ d.syntheseFiches.libelleTaux }}</div><div class="note">{{ d.syntheseFiches.faites }} / {{ d.syntheseFiches.applicables }} applicable(s)</div></div>
      </div>
      <div class="carte"><div class="carte-entete"><h3>Fiches métier</h3><span class="muted petit">Remplacent les classeurs Excel SAM, SBD, DPO et SLR/SLA.</span><button v-if="d.droits.creerFiche" class="btn primaire" @click="nouvelleFiche"><Icone nom="plus"/>Créer une fiche</button></div>
        <div class="tableau-conteneur"><table class="tableau">
          <thead><tr><th>Fiche</th><th>État</th><th>Responsable</th><th>Échéance</th><th>Référence DPO</th><th>DAT couverts</th><th>Synthèse</th></tr></thead>
          <tbody><tr v-for="f in d.fiches" :key="f.id" class="cliquable" :class="{ retard: f.enRetard }" @click="aller('/fiches/' + f.id)">
            <td class="gras">{{ f.libelleType }}</td>
            <td><Badge :code="f.statut" :libelle="f.libelleStatut"/><div v-if="f.motifNA" class="petit muted">{{ f.motifNA }}</div></td>
            <td><span v-if="f.proprietaire">{{ f.proprietaire }}</span><span v-else class="vacant">À affecter</span></td>
            <td class="nowrap">{{ fmt.date(f.echeance) || '—' }}</td>
            <td><template v-if="f.type === 'DPO'"><span v-if="!f.accesDetail" class="muted"><Icone nom="verrou"/> Accès restreint</span><span v-else-if="f.referenceDpo" class="etiquette">{{ f.referenceDpo }}</span><Badge v-else-if="f.enAttenteReference" code="EN_COURS" libelle="En attente de référence"/><span v-else class="muted">—</span></template><span v-else class="muted">—</span></td>
            <td><span v-for="x in f.datsCouverts" :key="x.id" class="etiquette type" style="margin-right:4px">{{ x.libelle }}</span><span v-if="!f.datsCouverts.length" class="muted petit">Tous</span></td>
            <td class="petit">{{ f.resume }}</td></tr>
            <tr v-if="!d.fiches.length"><td colspan="7"><Vide texte="Aucune fiche métier."/></td></tr></tbody></table></div></div>
    </div>

    <!-- Séances -->
    <div v-if="onglet === 'seances'" class="carte"><div class="carte-entete"><h3>Passages en Pré-TASC et TASC</h3><span class="muted petit">Date souhaitée, date confirmée et date effective ; les reports et leurs motifs sont conservés.</span></div>
      <div class="tableau-conteneur"><table class="tableau">
        <thead><tr><th>Comité</th><th>Livrable</th><th>État</th><th>Date souhaitée</th><th>Date confirmée</th><th>Date effective</th><th>Reports</th><th>Résultat</th></tr></thead>
        <tbody><tr v-for="p in d.passages" :key="p.id" :class="{ attenue: ['ANNULEE'].includes(p.statut) }">
          <td class="gras">{{ p.libelleComite }}</td><td><a :href="'#/dats/' + p.datId + '?onglet=passages'">{{ p.dat }}</a></td>
          <td><Badge :code="p.statut" :libelle="p.libelleStatut"/></td>
          <td class="nowrap">{{ fmt.date(p.dateSouhaitee) }}<div v-if="p.dateProposee" class="petit muted">proposée : {{ fmt.date(p.dateProposee) }}</div></td>
          <td class="nowrap"><a v-if="p.seanceId && p.dateConfirmee" :href="'#/seances/' + p.seanceId">{{ fmt.date(p.dateConfirmee) }}</a><span v-else class="muted">—</span></td>
          <td class="nowrap">{{ fmt.date(p.dateEffective) || '—' }}</td>
          <td class="petit"><div v-for="(r, i) in p.reports" :key="i">{{ fmt.date(r.ancienneDate) }} → {{ r.nouvelleDate ? fmt.date(r.nouvelleDate) : 'à replanifier' }}<div class="muted">{{ r.motif }}</div></div><span v-if="!p.reports.length" class="muted">—</span></td>
          <td><Badge v-if="p.decision" :code="p.decision.issue" :libelle="p.decision.libelle"/><span v-else-if="p.ajournement" class="petit">Ajourné : {{ p.ajournement.motif }}</span><span v-else-if="p.retrait" class="petit">Retiré : {{ p.retrait.motif }}</span><span v-else-if="p.motifAnnulation" class="petit muted">Annulé : {{ p.motifAnnulation }}</span><span v-else class="muted">—</span></td>
        </tr><tr v-if="!d.passages.length"><td colspan="8"><Vide texte="Aucun passage."/></td></tr></tbody></table></div></div>

    <!-- Actions et historique -->
    <div v-if="onglet === 'historique'" class="grille g2">
      <div class="carte"><div class="carte-entete"><h3>Remarques, réserves et tâches ouvertes</h3></div>
        <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Type</th><th>Libellé</th><th>Propriétaire</th><th>Échéance</th></tr></thead>
          <tbody><tr v-for="a in d.aFaire" :key="a.id" class="cliquable" :class="{ retard: a.enRetard }" @click="aller(a.lien)"><td class="nowrap">{{ a.type }}<div v-if="a.bloquant" class="drapeau">bloquante</div></td><td>{{ a.libelle }}<div class="petit muted">{{ a.statut }}</div></td><td>{{ a.proprietaire }}</td><td class="nowrap">{{ fmt.date(a.echeance) || '—' }}<div v-if="a.enRetard" class="drapeau petit">en retard</div></td></tr>
          <tr v-if="!d.aFaire.length"><td colspan="4"><Vide texte="Rien d'ouvert."/></td></tr></tbody></table></div></div>
      <div class="carte"><div class="carte-entete"><h3>Journal chronologique</h3><a class="btn petit" :href="'#/journal?projetId=' + d.projet.id">Journal complet</a></div><div class="carte-corps"><Chronologie :entrees="d.journal.slice(0, 60)"/></div></div>
    </div>
    </template>
  </div>`,
};
