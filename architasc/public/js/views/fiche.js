// Chapitre 4 : formulaires métier SAM, SBD, DPO et SLR/SLA.
import { ref, reactive, computed, onMounted } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, fmt, etat } from '../lib.js';
import { Badge, Icone, Vide, Encadre, ChoixPersonne } from '../components/ui.js';

function ecart(l) {
  const c = Number(String(l.cible ?? '').replace(',', '.'));
  const e = Number(String(l.engagement ?? '').replace(',', '.'));
  if (l.cible === '' || l.engagement === '' || l.cible == null || l.engagement == null || Number.isNaN(c) || Number.isNaN(e)) return { libelle: '—', aArbitrer: false };
  const diff = +(e - c).toFixed(4);
  const defavorable = l.sens === 'BAS' ? diff > 0 : diff < 0;
  return { libelle: diff === 0 ? 'Conforme' : `${diff > 0 ? '+' : ''}${String(diff).replace('.', ',')} ${l.unite || ''}`, aArbitrer: defavorable };
}

export const VueFiche = {
  props: { id: String },
  components: { Badge, Icone, Vide, Encadre, ChoixPersonne },
  setup(props) {
    const d = ref(null);
    const f = reactive({ data: {}, proprietaireId: null, echeance: '', perimetre: '', datsCouverts: [] });
    const modifie = ref(false);
    const charger = async () => {
      d.value = await get(`/api/fiches/${props.id}`);
      const x = d.value.fiche;
      Object.assign(f, { data: JSON.parse(JSON.stringify(x.data)), proprietaireId: x.proprietaireId, echeance: x.echeance || '', perimetre: x.perimetre || '', datsCouverts: [...x.datsCouvertsIds] });
      modifie.value = false;
    };
    onMounted(() => charger().catch((e) => { d.value = { erreur: e.message }; }));
    const ed = computed(() => d.value && d.value.droits.editer);
    const large = computed(() => d.value && d.value.fiche && ['SLR_SLA', 'SBD'].includes(d.value.fiche.type));
    const estDpo = computed(() => etat.session.utilisateur.roles.includes('DPO'));
    const enregistrer = async () => {
      const data = JSON.parse(JSON.stringify(f.data));
      if (d.value.fiche.type === 'SLR_SLA') data.lignes = (data.lignes || []).map(({ ecart: _e, ...l }) => l);
      delete data.interlocuteur;
      const r = await agir(() => put(`/api/fiches/${props.id}`, { data, proprietaireId: f.proprietaireId, echeance: f.echeance || null, perimetre: f.perimetre, datsCouverts: f.datsCouverts, _rev: d.value.fiche._rev }), 'Fiche enregistrée');
      if (r) charger();
    };
    const statut = async (statut, titre, motifRequis) => {
      if (modifie.value) { const ok = await demander({ titre: 'Modifications non enregistrées', message: 'Enregistrez d’abord vos modifications.', bouton: 'Enregistrer puis continuer' }); if (!ok) return; await enregistrer(); }
      let corps = { statut, _rev: d.value.fiche._rev };
      if (motifRequis) { const v = await demander({ titre, champs: [{ cle: 'motif', libelle: 'Motif', type: 'textarea', requis: true }] }); if (!v) return; corps = { ...corps, ...v }; }
      const r = await agir(() => post(`/api/fiches/${props.id}/statut`, corps), 'État de la fiche mis à jour');
      if (r) charger();
    };
    const complement = async () => {
      const v = await demander({ titre: 'Demander un complément', message: 'La fiche repasse « En cours » et son propriétaire est notifié.', champs: [{ cle: 'commentaire', libelle: 'Complément attendu', type: 'textarea', requis: true }] });
      if (v && await agir(() => post(`/api/fiches/${props.id}/complement`, { ...v, _rev: d.value.fiche._rev }), 'Complément demandé')) charger();
    };
    const basculerDat = (id) => { const i = f.datsCouverts.indexOf(id); if (i >= 0) f.datsCouverts.splice(i, 1); else f.datsCouverts.push(id); modifie.value = true; };
    const ajouterProduit = () => { f.data.produits.push({ solution: '', editeur: '', modeLicence: '', perimetre: '', justificatif: '', pieceJointe: '' }); modifie.value = true; };
    const ajouterLigne = () => { f.data.lignes.push({ service: '', exigence: '', plage: '', indicateur: '', unite: '', cible: '', engagement: '', sens: 'HAUT', accord: false, commentaire: '' }); modifie.value = true; };
    const majQuestionnaire = () => {
      const q = d.value.questionnaireCourant;
      const anciennes = new Map((f.data.questions || []).map((x) => [x.id, x]));
      f.data.questions = q.questions.map((x) => ({ ...x, reponse: (anciennes.get(x.id) || {}).reponse || '', ecart: (anciennes.get(x.id) || {}).ecart || '', action: (anciennes.get(x.id) || {}).action || '' }));
      f.data.questionnaireVersion = q.version;
      modifie.value = true;
    };
    return { d, f, ed, large, estDpo, modifie, enregistrer, statut, complement, basculerDat, ajouterProduit, ajouterLigne, majQuestionnaire, ecart, fmt };
  },
  template: `<div>
    <Encadre v-if="d && d.erreur" type="bad">{{ d.erreur }}</Encadre>
    <template v-if="d && d.fiche">
    <div class="fil"><a href="#/projets">Portefeuille</a> › <a :href="'#/projets/' + d.projet.id + '?onglet=fiches'">{{ d.projet.id }} — {{ d.projet.intitule }}</a> › Fiche {{ d.fiche.libelleType }}</div>
    <div class="entete"><div class="titres"><h1>Fiche {{ d.fiche.libelleType }}</h1>
      <div class="sous-titre ligne-flex"><Badge :code="d.fiche.statut" :libelle="d.fiche.libelleStatut"/><span>Propriétaire : {{ d.fiche.proprietaire || 'À affecter' }}</span><span class="sep">·</span><span>Mise à jour le {{ fmt.dateHeure(d.fiche.dateMaj) }}</span><span v-if="d.fiche.motifNA" class="muted">Non applicable : {{ d.fiche.motifNA }}</span></div></div>
      <div class="actions">
        <button v-if="d.droits.qualifier" class="btn" @click="statut('A_FAIRE')">Qualifier : applicable</button>
        <button v-if="d.droits.nonApplicable" class="btn" @click="statut('NON_APPLICABLE', 'Déclarer la fiche non applicable', true)">Non applicable…</button>
        <button v-if="d.droits.requalifier" class="btn" @click="statut('A_QUALIFIER')">Requalifier</button>
        <button v-if="d.droits.soumettre" class="btn" @click="statut('SOUMISE')">Soumettre au référent</button>
        <button v-if="d.droits.complement" class="btn" @click="complement">Demander un complément</button>
        <button v-if="d.droits.terminer" class="btn succes" @click="statut('TERMINEE')">Terminer</button>
        <button v-if="d.droits.editer" class="btn primaire" @click="enregistrer">Enregistrer</button>
      </div></div>
    <Encadre v-if="modifie" type="warn" style="margin-bottom:12px">Modifications non enregistrées.</Encadre>
    <Encadre v-if="d.champsManquants.length && !['TERMINEE','NON_APPLICABLE'].includes(d.fiche.statut)" type="info" style="margin-bottom:12px">Champs obligatoires pour terminer la fiche : {{ d.champsManquants.join(', ') }}.</Encadre>

    <div :class="large ? 'pile' : 'grille g21'" @input="modifie = true" @change="modifie = true">
      <div>
        <!-- SAM -->
        <div v-if="d.fiche.type === 'SAM'" class="carte"><div class="carte-entete"><h3>Produits et licences</h3><button v-if="ed" class="btn petit" @click="ajouterProduit">+ Produit</button></div>
          <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Solution / produit</th><th>Éditeur</th><th>Mode de licence</th><th>Périmètre / volumétrie</th><th>Justificatif</th><th>Pièce jointe (lien)</th><th></th></tr></thead><tbody>
            <tr v-for="(p, i) in f.data.produits" :key="i"><td><input v-model="p.solution" :disabled="!ed"></td><td><input v-model="p.editeur" :disabled="!ed"></td><td><input v-model="p.modeLicence" :disabled="!ed"></td><td><input v-model="p.perimetre" :disabled="!ed"></td><td><input v-model="p.justificatif" :disabled="!ed"></td><td><input v-model="p.pieceJointe" :disabled="!ed" placeholder="https://…"></td><td><button v-if="ed" class="btn lien" @click="f.data.produits.splice(i,1)">✕</button></td></tr>
            <tr v-if="!f.data.produits.length"><td colspan="7" class="muted">Aucun produit : plusieurs produits peuvent être déclarés pour un même projet.</td></tr></tbody></table></div>
          <div class="carte-corps champs">
            <div class="champ"><label>Référent SAM</label><ChoixPersonne v-model="f.data.referentSamId" role="SAM" :disabled="!ed"/></div>
            <div class="champ"><label>Avis</label><select v-model="f.data.avis" :disabled="!ed"><option value="">—</option><option>Favorable</option><option>Favorable avec réserve</option><option>Défavorable</option></select></div>
            <div class="champ"><label>Date de l'avis</label><input type="date" v-model="f.data.dateAvis" :disabled="!ed"></div>
            <div class="champ large"><label>Commentaire</label><textarea v-model="f.data.avisCommentaire" :disabled="!ed"></textarea></div></div></div>

        <!-- SBD -->
        <div v-if="d.fiche.type === 'SBD'" class="carte"><div class="carte-entete"><h3>Questionnaire SBD (v{{ f.data.questionnaireVersion }})</h3>
          <button v-if="ed && d.questionnaireCourant && d.questionnaireCourant.version !== f.data.questionnaireVersion" class="btn petit" @click="majQuestionnaire">Passer à la v{{ d.questionnaireCourant.version }}</button></div>
          <div class="carte-corps"><div class="champ"><label>Périmètre examiné</label><input v-model="f.data.perimetreExamine" :disabled="!ed"></div>
            <Encadre v-if="d.questionnaireCourant && d.questionnaireCourant.version !== f.data.questionnaireVersion" type="info">La SSI a publié la version {{ d.questionnaireCourant.version }} du questionnaire.</Encadre></div>
          <div class="tableau-conteneur"><table class="tableau"><thead><tr><th style="width:32%">Exigence / question</th><th>Réponse</th><th>Écart</th><th>Action associée</th></tr></thead><tbody>
            <tr v-for="q in f.data.questions" :key="q.id"><td><span class="etiquette">{{ q.id }}</span> <span class="muted petit">{{ q.theme }}</span><div>{{ q.libelle }}</div></td><td><textarea v-model="q.reponse" :disabled="!ed" style="min-height:52px"></textarea></td><td><textarea v-model="q.ecart" :disabled="!ed" style="min-height:52px"></textarea></td><td><textarea v-model="q.action" :disabled="!ed" style="min-height:52px"></textarea></td></tr></tbody></table></div>
          <div class="carte-corps champs"><div class="champ"><label>Avis du référent</label><select v-model="f.data.avisReferent" :disabled="!ed"><option value="">—</option><option>Favorable</option><option>Favorable avec réserve</option><option>Défavorable</option></select></div>
            <div class="champ"><label>Date de l'avis</label><input type="date" v-model="f.data.dateAvis" :disabled="!ed"></div><div class="champ large"><label>Commentaire</label><textarea v-model="f.data.avisCommentaire" :disabled="!ed"></textarea></div></div></div>

        <!-- DPO -->
        <div v-if="d.fiche.type === 'DPO'" class="carte"><div class="carte-entete"><h3>Saisine DPO</h3><span v-if="!d.droits.voirDetail" class="badge plat"><Icone nom="verrou"/> Accès restreint</span></div>
          <div class="carte-corps" v-if="!d.droits.voirDetail"><Encadre type="info">Les informations détaillées réservées au DPO restent dans l'espace habilité. Vous voyez uniquement le suivi.</Encadre>
            <dl class="kv" style="margin-top:12px"><dt>Applicabilité</dt><dd>{{ f.data.applicabilite === 'OUI' ? 'Applicable' : f.data.applicabilite === 'NON' ? 'Non applicable' : 'À déterminer' }}</dd><dt>État</dt><dd>{{ f.data.etat || '—' }}</dd><dt>Date de retour</dt><dd>{{ fmt.date(f.data.dateRetour) || '—' }}</dd><dt>Référence DPO</dt><dd><span v-if="f.data.enAttenteReference">En attente de référence</span><span v-else class="muted">attribuée (détail restreint)</span></dd></dl></div>
          <div class="carte-corps champs" v-else>
            <div class="champ"><label>Applicabilité</label><select v-model="f.data.applicabilite" :disabled="!ed"><option value="A_DETERMINER">À déterminer</option><option value="OUI">Applicable</option><option value="NON">Non applicable</option></select></div>
            <div class="champ"><label>Interlocuteur habilité</label><ChoixPersonne v-model="f.data.interlocuteurId" role="DPO" :disabled="!ed"/></div>
            <div class="champ large"><label>Objet de la saisine</label><textarea v-model="f.data.objetSaisine" :disabled="!ed"></textarea></div>
            <div class="champ"><label>Date de transmission</label><input type="date" v-model="f.data.dateTransmission" :disabled="!ed"></div>
            <div class="champ"><label>Référence attribuée par le DPO</label><input v-model="f.data.referenceDpo" :disabled="!ed || !estDpo" :placeholder="f.data.applicabilite === 'NON' ? '—' : 'En attente de référence'"><span class="aide">La référence provient du circuit DPO : seul le DPO la saisit.</span></div>
            <div class="champ"><label>État</label><input v-model="f.data.etat" :disabled="!ed"></div>
            <div class="champ"><label>Date de retour</label><input type="date" v-model="f.data.dateRetour" :disabled="!ed"></div>
            <div class="champ large"><label>Commentaire</label><textarea v-model="f.data.commentaire" :disabled="!ed"></textarea></div>
            <div class="champ large" v-if="f.data.applicabilite !== 'NON' && !f.data.referenceDpo"><Badge code="EN_COURS" libelle="En attente de référence"/></div></div></div>

        <!-- SLR / SLA -->
        <div v-if="d.fiche.type === 'SLR_SLA'" class="carte"><div class="carte-entete"><h3>Exigences de service (SLR) et engagements (SLA)</h3><button v-if="ed" class="btn petit" @click="ajouterLigne">+ Exigence</button></div>
          <div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Service</th><th>Exigence (SLR)</th><th>Plage</th><th>Indicateur</th><th>Unité</th><th>Cible</th><th>Engagement (SLA)</th><th>Sens</th><th>Écart</th><th>Accord</th><th></th></tr></thead><tbody>
            <tr v-for="(l, i) in f.data.lignes" :key="i"><td><input v-model="l.service" :disabled="!ed" style="width:130px"></td><td><input v-model="l.exigence" :disabled="!ed" style="width:150px"></td><td><input v-model="l.plage" :disabled="!ed" style="width:90px"></td><td><input v-model="l.indicateur" :disabled="!ed" style="width:100px"></td><td><input v-model="l.unite" :disabled="!ed" style="width:50px"></td>
              <td><input v-model="l.cible" :disabled="!ed" style="width:64px"></td><td><input v-model="l.engagement" :disabled="!ed" style="width:64px"></td>
              <td><select v-model="l.sens" :disabled="!ed"><option value="HAUT">↑ mieux</option><option value="BAS">↓ mieux</option></select></td>
              <td class="nowrap"><Badge :tonForce="ecart(l).aArbitrer ? 'warn' : ecart(l).libelle === '—' ? '' : 'ok'" :libelle="ecart(l).libelle + (ecart(l).aArbitrer ? ' — à arbitrer' : '')"/></td>
              <td><input type="checkbox" v-model="l.accord" :disabled="!ed"></td><td><button v-if="ed" class="btn lien" @click="f.data.lignes.splice(i,1)">✕</button></td></tr>
            <tr v-if="!f.data.lignes.length"><td colspan="11" class="muted">Exemple : disponibilité demandée 99,9 %, engagement proposé 99,5 % → écart à arbitrer.</td></tr></tbody></table></div>
          <div class="carte-corps champs"><div class="champ"><label class="case"><input type="checkbox" v-model="f.data.accordResponsable" :disabled="!ed"> Accord du responsable</label></div>
            <div class="champ"><label>Responsable de l'accord</label><ChoixPersonne v-model="f.data.responsableAccordId" role="RESP_SOLUTION" :disabled="!ed"/></div><div class="champ"><label>Date de l'accord</label><input type="date" v-model="f.data.dateAccord" :disabled="!ed"></div></div></div>
      </div>

      <div :class="large ? 'grille g2' : ''">
        <div class="carte"><div class="carte-entete"><h3>Informations communes</h3></div><div class="carte-corps">
          <div class="champ"><label>Propriétaire</label><ChoixPersonne v-model="f.proprietaireId" :disabled="!ed" vide="À affecter"/></div>
          <div class="champ"><label>Échéance</label><input type="date" v-model="f.echeance" :disabled="!ed"></div>
          <div class="champ"><label>Périmètre</label><input v-model="f.perimetre" :disabled="!ed"></div>
          <div class="champ"><label>DAT couverts</label><label v-for="x in d.dats" :key="x.id" class="case"><input type="checkbox" :checked="f.datsCouverts.includes(x.id)" @change="basculerDat(x.id)" :disabled="!ed"> {{ x.libelle }}</label><span class="aide">Aucun coché = fiche commune à tous les DAT du projet.</span></div>
        </div></div>
        <div class="carte" v-if="d.fiche.complements.length" :style="large ? 'grid-column: 1 / -1' : ''"><div class="carte-entete"><h3>Compléments demandés</h3></div><div class="carte-corps"><ul class="liste-simple"><li v-for="(c, i) in d.fiche.complements" :key="i"><strong>{{ c.parNom }}</strong> <span class="muted petit">{{ fmt.dateHeure(c.date) }}</span><div>{{ c.commentaire }}</div></li></ul></div></div>
        <div class="carte"><div class="carte-entete"><h3>Historique</h3></div><div class="carte-corps"><ul class="chrono"><li v-for="(h, i) in d.fiche.historique.slice().reverse()" :key="i"><div class="quand">{{ fmt.dateHeure(h.date) }}</div><div><strong>{{ h.parNom }}</strong> — {{ h.action }} <span class="muted">{{ h.detail }}</span></div></li></ul></div></div>
      </div>
    </div>
    </template>
  </div>`,
};
