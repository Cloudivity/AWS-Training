// Tableau de bord départemental : vue à date du portefeuille et vue par période.
import { ref, reactive, onMounted, computed } from '../vendor/vue.esm-browser.prod.js';
import { get, fmt, aujourdhui, ajouterJours, etat } from '../lib.js';
import { Modale, ListeElements, Icone, Encadre } from '../components/ui.js';

const Tuile = {
  props: { libelle: String, valeur: [Number, String], note: String, cle: String, alerte: Boolean, vigilance: Boolean },
  emits: ['ouvrir'],
  template: `<button class="tuile" :class="{ alerte: alerte && valeur, vigilance: vigilance && valeur }" @click="$emit('ouvrir', cle)" :title="'Ouvrir la liste détaillée : ' + libelle">
    <div class="libelle">{{ libelle }}</div><div class="valeur">{{ valeur === null || valeur === undefined ? '—' : valeur }}</div><div class="note" v-if="note">{{ note }}</div></button>`,
};

const Barres = {
  props: { lignes: Array },
  emits: ['ouvrir'],
  computed: { max() { return Math.max(1, ...this.lignes.map((l) => l.valeur)); } },
  template: `<div class="barres"><div v-for="l in lignes" :key="l.cle" class="barre" @click="$emit('ouvrir', l.cle)" :title="l.libelle + ' : ' + l.valeur + ' DAT — cliquer pour la liste'">
    <span class="lib">{{ l.libelle }}</span><span class="piste"><span class="remplissage" :style="{ width: (l.valeur / max * 100) + '%', display: l.valeur ? 'block' : 'none' }"></span></span><span class="n">{{ l.valeur }}</span></div></div>`,
};

export const VueTableau = {
  components: { Tuile, Barres, Modale, ListeElements, Icone, Encadre },
  setup() {
    const T = aujourdhui();
    const periode = reactive({ du: ajouterJours(T, -90), au: T });
    const donnees = ref(null);
    const liste = ref(null);
    const charger = async () => { donnees.value = await get('/api/tableau-de-bord', periode); };
    const preset = (jours) => { periode.du = ajouterJours(T, -jours); periode.au = T; charger(); };
    const ouvrir = async (cle) => { liste.value = { libelle: 'Chargement…', items: [] }; liste.value = await get('/api/tableau-de-bord/liste', { cle, ...periode }); };
    onMounted(charger);
    const v = computed(() => donnees.value && donnees.value.valeurs);
    const etapes = computed(() => v.value ? v.value.portefeuille.parEtape.filter((e) => e.valeur || ['REDACTION', 'TRAITEMENT', 'VALIDE'].includes(e.code)) : []);
    return { periode, donnees, v, liste, charger, preset, ouvrir, fmt, etapes, etat };
  },
  template: `<div>
    <div class="entete">
      <div class="titres"><h1>Tableau de bord départemental</h1>
        <div class="sous-titre">Vue à date du portefeuille et activité de la période · <span class="badge info plat">{{ donnees ? donnees.perimetre : '…' }}</span></div></div>
      <div class="actions">
        <a class="btn" href="/api/exports/portefeuille.xlsx"><Icone nom="telecharger"/>Exporter en Excel</a>
      </div>
    </div>
    <div class="carte" style="margin-bottom:16px"><div class="carte-corps filtres" style="margin:0">
      <div class="champ"><label>Période du</label><input type="date" v-model="periode.du" @change="charger"></div>
      <div class="champ"><label>au</label><input type="date" v-model="periode.au" @change="charger"></div>
      <div class="actions"><button class="btn petit" @click="preset(30)">30 jours</button><button class="btn petit" @click="preset(90)">3 mois</button><button class="btn petit" @click="preset(365)">12 mois</button></div>
      <div class="muted petit ecart" style="text-align:right">Chaque chiffre ouvre sa liste détaillée, avec la même période et le même périmètre d'habilitation.</div>
    </div></div>
    <template v-if="v">
      <div class="section-titre"><h2>Portefeuille à date</h2><span class="muted petit">Les révisions successives d'un DAT comptent pour un seul livrable.</span></div>
      <div class="grille g4">
        <Tuile libelle="Projets actifs" :valeur="v.portefeuille.projets" cle="portefeuille.projets" @ouvrir="ouvrir"/>
        <Tuile libelle="DAT distincts" :valeur="v.portefeuille.dats" cle="portefeuille.dats" @ouvrir="ouvrir"/>
        <Tuile v-for="t in v.portefeuille.parType.slice(0,2)" :key="t.cle" :libelle="t.libelle" :valeur="t.valeur" :cle="t.cle" @ouvrir="ouvrir"/>
      </div>
      <div class="grille g4" style="margin-top:16px">
        <Tuile v-for="t in v.portefeuille.parType.slice(2)" :key="t.cle" :libelle="t.libelle" :valeur="t.valeur" :cle="t.cle" @ouvrir="ouvrir"/>
        <Tuile libelle="DAT jamais examinés en TASC" :valeur="v.decisions.portefeuille.JAMAIS" cle="decisions.portefeuille.JAMAIS" @ouvrir="ouvrir"/>
        <Tuile libelle="Dernière décision : non validé" :valeur="v.decisions.portefeuille.NON_VALIDE" cle="decisions.portefeuille.NON_VALIDE" vigilance @ouvrir="ouvrir"/>
      </div>
      <div class="grille g3" style="margin-top:16px">
        <div class="carte"><div class="carte-entete"><h3>DAT par étape</h3></div><div class="carte-corps"><Barres :lignes="etapes" @ouvrir="ouvrir"/></div></div>
        <div class="carte"><div class="carte-entete"><h3>DAT par architecte</h3></div><div class="carte-corps"><Barres :lignes="v.portefeuille.parArchitecte" @ouvrir="ouvrir"/></div></div>
        <div class="carte"><div class="carte-entete"><h3>DAT par entité</h3></div><div class="carte-corps"><Barres :lignes="v.portefeuille.parEntite" @ouvrir="ouvrir"/></div></div>
      </div>

      <div class="section-titre"><h2>Activité des comités</h2><span class="muted petit">Du {{ fmt.date(donnees.periode.du) }} au {{ fmt.date(donnees.periode.au) }} — séances comptées à leur date effective ; une séance examinant trois DAT = une séance et trois passages.</span></div>
      <div class="grille g4">
        <Tuile libelle="Séances Pré-TASC tenues" :valeur="v.comites.PRE_TASC.seances" cle="comites.seances.PRE_TASC" @ouvrir="ouvrir"/>
        <Tuile libelle="Passages en Pré-TASC" :valeur="v.comites.PRE_TASC.passages" cle="comites.passages.PRE_TASC" @ouvrir="ouvrir"/>
        <Tuile libelle="Séances TASC tenues" :valeur="v.comites.TASC.seances" cle="comites.seances.TASC" @ouvrir="ouvrir"/>
        <Tuile libelle="Passages en TASC" :valeur="v.comites.TASC.passages" cle="comites.passages.TASC" @ouvrir="ouvrir"/>
      </div>
      <div class="grille g4" style="margin-top:16px">
        <Tuile libelle="Décisions « Validé »" :valeur="v.decisions.periode.VALIDE" cle="decisions.periode.VALIDE" note="par date de séance" @ouvrir="ouvrir"/>
        <Tuile libelle="Décisions « Validé avec réserve »" :valeur="v.decisions.periode.VALIDE_RESERVE" cle="decisions.periode.VALIDE_RESERVE" note="par date de séance" @ouvrir="ouvrir"/>
        <Tuile libelle="Décisions « Non validé »" :valeur="v.decisions.periode.NON_VALIDE" cle="decisions.periode.NON_VALIDE" note="par date de séance" @ouvrir="ouvrir"/>
        <Tuile libelle="Dossiers ajournés (sans décision)" :valeur="v.decisions.periode.AJOURNE" cle="decisions.periode.AJOURNE" @ouvrir="ouvrir"/>
      </div>

      <div class="section-titre"><h2>Planification</h2></div>
      <div class="grille g4">
        <Tuile libelle="Demandes en attente de confirmation" :valeur="v.planification.attente" cle="planification.attente" @ouvrir="ouvrir"/>
        <Tuile libelle="Séances confirmées à venir" :valeur="v.planification.aVenir" cle="planification.aVenir" @ouvrir="ouvrir"/>
        <Tuile libelle="Dates souhaitées dépassées sans confirmation" :valeur="v.planification.depassees" cle="planification.depassees" alerte @ouvrir="ouvrir"/>
        <Tuile libelle="Délai moyen de réservation" :valeur="v.planification.delaiMoyen === null ? '—' : String(v.planification.delaiMoyen).replace('.', ',') + ' j'" :note="'confirmation − demande, sur ' + v.planification.nbConfirmations + ' confirmation(s)'" cle="planification.delai" @ouvrir="ouvrir"/>
      </div>

      <div class="section-titre"><h2>Travail restant</h2></div>
      <div class="grille g4">
        <Tuile libelle="Remarques bloquantes ouvertes" :valeur="v.travail.remarquesBloquantes" cle="travail.remarquesBloquantes" alerte @ouvrir="ouvrir"/>
        <Tuile libelle="Réserves non levées" :valeur="v.travail.reserves" cle="travail.reserves" vigilance @ouvrir="ouvrir"/>
        <Tuile libelle="dont échéance dépassée" :valeur="v.travail.reservesEchues" cle="travail.reservesEchues" alerte @ouvrir="ouvrir"/>
        <Tuile libelle="DAT validés : PDF en attente de publication" :valeur="v.travail.pdf" :note="v.travail.pdfErreur ? v.travail.pdfErreur + ' en erreur' : ''" cle="travail.pdf" vigilance @ouvrir="ouvrir"/>
      </div>

      <div class="section-titre"><h2>Fiches métier</h2><span class="muted petit">« Faite » = Terminée · taux de réalisation = terminées / fiches applicables (non applicables exclues).</span></div>
      <div class="carte"><div class="tableau-conteneur"><table class="tableau">
        <thead><tr><th>Domaine</th><th class="num">Terminées</th><th class="num">Restant à faire</th><th class="num">À qualifier</th><th class="num">Non applicables</th><th style="width:30%">Taux de réalisation</th></tr></thead>
        <tbody><tr v-for="f in v.fiches" :key="f.type">
          <td class="gras">{{ f.libelle }}</td>
          <td class="num"><a href="#" @click.prevent="ouvrir('fiches.' + f.type + '.faites')">{{ f.faites }}</a></td>
          <td class="num"><a href="#" @click.prevent="ouvrir('fiches.' + f.type + '.pasFaites')">{{ f.pasFaites }}</a></td>
          <td class="num"><a href="#" @click.prevent="ouvrir('fiches.' + f.type + '.aQualifier')">{{ f.aQualifier }}</a></td>
          <td class="num"><a href="#" @click.prevent="ouvrir('fiches.' + f.type + '.nonApplicables')">{{ f.nonApplicables }}</a></td>
          <td><div class="progression" v-if="f.applicables"><div class="jauge"><div :style="{ width: f.taux + '%' }"></div></div><span style="width:auto">{{ f.libelleTaux }}</span></div>
            <span v-else class="muted">Sans objet</span>
            <div class="petit muted">{{ f.faites }} / <a href="#" @click.prevent="ouvrir('fiches.' + f.type + '.applicables')">{{ f.applicables }} applicable(s)</a></div></td>
        </tr></tbody></table></div></div>
    </template>
    <Modale v-if="liste" :titre="liste.libelle" taille="large" @fermer="liste = null">
      <p class="muted petit" v-if="liste.periode">Période du {{ fmt.date(liste.periode.du) }} au {{ fmt.date(liste.periode.au) }} — {{ liste.items.length }} élément(s), dans votre périmètre d'habilitation.</p>
      <ListeElements :items="liste.items"/>
    </Modale>
  </div>`,
};
