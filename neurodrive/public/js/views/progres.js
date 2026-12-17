// SF07, SF08, SF11, SF16 : progression (exposition ≠ maîtrise), points, bénéfices futurs, analyse comportementale.
import { ref, reactive, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, agir, etat, fmt, aller } from '../lib.js';
import { Jauge, GraphiqueColonnes, GraphiqueComparaison } from '../composants.js';

const ONGLETS = [
  { cle: 'ensemble', libelle: 'Vue d’ensemble' },
  { cle: 'points', libelle: 'Points' },
  { cle: 'benefices', libelle: 'Bénéfices futurs' },
  { cle: 'analyse', libelle: 'Ce qui m’aide' },
];

/* ------------------------------------------------------ Tableau d'analyse */
const TableAnalyse = {
  props: { titre: String, lignes: Array, seuil: Number },
  template: `
  <div>
    <h4 style="margin-top:6px">{{ titre }}</h4>
    <table class="tableau" v-if="lignes && lignes.length">
      <thead><tr><th>Situation</th><th class="num">Sessions observées</th><th class="num">Durée moyenne</th><th class="num">Menées à terme</th><th></th></tr></thead>
      <tbody>
        <tr v-for="l in lignes" :key="l.cle">
          <td>{{ l.libelle }}</td>
          <td class="num">{{ l.observations }}</td>
          <td class="num">{{ l.minutesMoyennes }} min</td>
          <td class="num">{{ l.tauxMenees }} %</td>
          <td><span v-if="l.insuffisant" class="badge" :title="'Moins de ' + seuil + ' observations : tendance non interprétable'">Trop peu de données</span></td>
        </tr>
      </tbody>
    </table>
    <div v-else class="petit doux">Aucune observation pour l’instant.</div>
  </div>`,
};

export const VueProgres = {
  components: { Jauge, GraphiqueColonnes, GraphiqueComparaison, TableAnalyse },
  setup() {
    const onglet = ref(ONGLETS.some((o) => o.cle === etat.route.query.onglet) ? etat.route.query.onglet : 'ensemble');
    const p = ref(null);
    const analyse = ref(null);
    const benef = ref(null);
    const sim = reactive({ minutesParJour: 30, joursParSemaine: 5, semaines: 52 });

    async function charger() {
      p.value = await agir(() => get('/api/progression'));
    }
    async function chargerAnalyse() {
      if (!analyse.value) analyse.value = await agir(() => get('/api/analyse'));
    }
    async function simuler() {
      benef.value = await agir(() => get('/api/benefices', { ...sim }));
    }
    function choisir(o) {
      onglet.value = o;
      history.replaceState(null, '', `#/progres?onglet=${o}`);
      if (o === 'analyse') chargerAnalyse();
      if (o === 'benefices' && !benef.value) simuler();
    }
    onMounted(() => { charger(); if (onglet.value !== 'ensemble') choisir(onglet.value); });
    watch(() => etat.version, () => { charger(); analyse.value = null; if (onglet.value === 'analyse') chargerAnalyse(); });
    watch(sim, simuler);

    const hebdo = computed(() => (p.value ? p.value.hebdo.map((h) => ({
      libelle: fmt.jourMois(h.debut),
      detail: `Semaine du ${fmt.jourMois(h.debut)}${h.enCours ? ' (en cours)' : ''} · ${h.sessions} session${h.sessions > 1 ? 's' : ''}`,
      valeur: h.minutes,
      accent: h.enCours,
    })) : []));
    const jours = computed(() => (p.value ? p.value.semaine.map((j) => ({
      libelle: j.jour,
      detail: `${fmt.dateLongue(j.date)}${j.futur ? ' (à venir)' : ''}`,
      valeur: j.minutes,
      accent: j.aujourdhui,
    })) : []));
    const domaines = computed(() => (p.value ? p.value.domaines.map((d) => ({ libelle: d.libelle, a: d.exposition, b: d.maitrise })) : []));
    const formatDuree = (v) => fmt.duree(v);
    const tauxMax = computed(() => (analyse.value ? Math.max(1, ...analyse.value.indicateurs.semaines.map((s) => s.tauxDemarrage)) : 1));

    return { ONGLETS, onglet, choisir, p, analyse, benef, sim, hebdo, jours, domaines, fmt, formatDuree, aller, tauxMax };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:6px">
      <div><h1 style="margin:0">Progrès</h1><p class="doux" style="margin:2px 0 0">Ce que vous avez consulté et ce que vous avez démontré sont comptés séparément.</p></div>
    </div>
    <div class="onglets" role="tablist">
      <button v-for="o in ONGLETS" :key="o.cle" role="tab" :aria-selected="onglet === o.cle" :class="{actif: onglet === o.cle}" @click="choisir(o.cle)">{{ o.libelle }}</button>
    </div>

    <div v-if="!p" class="vide">Chargement…</div>

    <!-- ===================================================== Vue d'ensemble -->
    <template v-else-if="onglet === 'ensemble'">
      <div class="grille g4">
        <div class="tuile"><div class="libelle">Temps investi au total</div><div class="valeur">{{ p.tempsTotal }}</div><div class="petit tres-doux">{{ p.sessionsTotal }} sessions</div></div>
        <div class="tuile"><div class="libelle">Cette semaine</div><div class="valeur">{{ fmt.duree(p.tempsSemaineMin) }}</div><div class="petit tres-doux">{{ p.sessionsSemaine }} session{{ p.sessionsSemaine > 1 ? 's' : '' }} · aujourd’hui {{ fmt.duree(p.tempsJourMin) }}</div></div>
        <div class="tuile"><div class="libelle">Services étudiés</div><div class="valeur">{{ p.servicesEtudies }} <span class="petit doux">/ {{ p.servicesTotal }}</span></div><div class="petit tres-doux">au moins une dimension abordée</div></div>
        <div class="tuile"><div class="libelle">Parcours principal</div><div class="valeur">{{ p.parcours.progression }} %</div><div class="petit tres-doux">{{ p.parcours.chapitresTermines }} / {{ p.parcours.chapitres }} chapitres · reste {{ fmt.duree(p.parcours.minutesRestantes) }}</div></div>
      </div>

      <div class="grille g2" style="margin-top:16px">
        <div class="carte"><GraphiqueColonnes :donnees="hebdo" titre="Temps d’étude par semaine" :format-valeur="formatDuree"/></div>
        <div class="carte"><GraphiqueColonnes :donnees="jours" titre="Cette semaine, jour par jour" :format-valeur="formatDuree"/></div>
      </div>

      <div class="grille g-accueil" style="margin-top:16px">
        <div class="carte">
          <GraphiqueComparaison :donnees="domaines" titre="Par domaine : contenu consulté et compétence évaluée"/>
          <p class="petit doux" style="margin:10px 0 0">« Contenu consulté » : part des chapitres vus sur les services du domaine. « Compétence évaluée » : uniquement ce qui a été démontré (quiz, laboratoire, examen blanc, carte ancrée, dimension notée « Démontré »). Avoir vu une vidéo ne vaut pas maîtrise.</p>
        </div>
        <div class="carte">
          <h3>Compétences démontrées</h3>
          <ul class="liste">
            <li class="ligne entre"><span>Laboratoires réalisés</span><span class="gras chiffre">{{ p.competences.labs }}</span></li>
            <li class="ligne entre"><span>Quiz terminés</span><span class="gras chiffre">{{ p.competences.quiz }}</span></li>
            <li class="ligne entre"><span>Examens blancs</span><span class="gras chiffre">{{ p.competences.examens.length }}</span></li>
            <li class="ligne entre"><span>Cartes de révision ancrées</span><span class="gras chiffre">{{ p.competences.cartesAncrees }}</span></li>
            <li class="ligne entre"><span>Dimensions démontrées (cartographie)</span><span class="gras chiffre">{{ p.competences.dimensionsDemontrees }}</span></li>
            <li class="ligne entre"><span>Services maîtrisés</span><span class="gras chiffre">{{ p.competences.servicesMaitrises.length }}</span></li>
          </ul>
          <div v-if="p.competences.examens.length" class="petit doux" style="margin-top:6px">
            Derniers scores : <span v-for="(e, i) in p.competences.examens.slice(-3)" :key="i">{{ e.score === null ? "non noté" : e.score + " %" }}<template v-if="i < Math.min(3, p.competences.examens.length) - 1"> · </template></span>
          </div>
          <div class="ligne" style="margin-top:10px"><a class="btn petit" href="#/cartographie">Cartographie</a><a class="btn petit" href="#/revisions">Révisions</a></div>
        </div>
      </div>

      <div class="carte" style="margin-top:16px">
        <div class="carte-titre"><h3>Formations</h3><a class="petit" href="#/formations">Tout le catalogue</a></div>
        <table class="tableau">
          <thead><tr><th>Formation</th><th>Rôle</th><th style="width:34%">Avancement</th><th class="num">Chapitres</th></tr></thead>
          <tbody>
            <tr v-for="f in p.formations" :key="f.id">
              <td><a :href="'#/formations/' + f.id">{{ f.titre }}</a><div class="petit doux">{{ f.formateur }}</div></td>
              <td><span class="badge" :class="{marine: f.role === 'principal'}">{{ f.role === 'principal' ? 'Principal' : f.role === 'complement' ? 'Complément' : 'Réserve' }}</span></td>
              <td><div class="ligne" style="flex-wrap:nowrap"><div style="flex:1"><Jauge :valeur="f.progression" fine/></div><span class="petit chiffre" style="width:38px; text-align:right">{{ f.progression }} %</span></div></td>
              <td class="num">{{ f.termines }} / {{ f.chapitres }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <!-- ===================================================== Points -->
    <template v-else-if="onglet === 'points'">
      <div v-if="!p.points.actifs" class="bandeau-info">Les points sont désactivés. Vous pouvez les réactiver dans <a href="#/parametres?section=points">Paramètres</a>. Ceux déjà gagnés sont conservés.</div>
      <div class="grille g-accueil" :style="{marginTop: p.points.actifs ? 0 : '16px'}">
        <div class="carte">
          <div class="ligne" style="gap:36px; margin-bottom:8px">
            <div><div class="etiquette">Total</div><div class="gras chiffre" style="font-size:30px; color:#12384a">{{ fmt.nombre(p.points.total) }}</div></div>
            <div><div class="etiquette">Cette semaine</div><div class="gras chiffre" style="font-size:30px; color:#12384a">{{ fmt.nombre(p.points.semaine) }}</div></div>
          </div>
          <p class="petit doux">Les points récompensent le fait de commencer, de reprendre et d’essayer. Ils ne sont jamais retirés, même après une pause ou une semaine difficile.</p>
          <table class="tableau" v-if="p.points.parAction.length">
            <thead><tr><th>Action</th><th class="num">Nombre</th><th class="num">Points</th></tr></thead>
            <tbody><tr v-for="a in p.points.parAction" :key="a.action"><td>{{ a.libelle }}</td><td class="num">{{ a.nombre }}</td><td class="num">{{ fmt.nombre(a.points) }}</td></tr></tbody>
          </table>
          <div v-else class="vide">Aucun point pour l’instant : le premier démarrage en rapporte.</div>
        </div>
        <div class="carte">
          <h3>Derniers points</h3>
          <ul class="liste petit" v-if="p.points.derniers.length">
            <li v-for="d in p.points.derniers" :key="d.id" class="ligne entre" style="flex-wrap:nowrap">
              <span style="min-width:0"><span class="gras">{{ d.libelle }}</span><div class="doux" style="overflow:hidden; text-overflow:ellipsis; white-space:nowrap">{{ fmt.dateHeure(d.date) }}<template v-if="d.detail && d.detail !== d.libelle"> · {{ d.detail }}</template></div></span>
              <span class="badge ok chiffre">+{{ d.points }}</span>
            </li>
          </ul>
          <div v-else class="vide">—</div>
        </div>
      </div>
    </template>

    <!-- ===================================================== Bénéfices futurs -->
    <template v-else-if="onglet === 'benefices'">
      <div class="grille g-accueil">
        <div class="carte">
          <h3>Et si je gardais ce rythme ?</h3>
          <div class="grille g3">
            <label class="champ"><span>Minutes par jour</span><select v-model.number="sim.minutesParJour"><option v-for="m in [5, 10, 15, 20, 30, 45, 60, 90]" :key="m" :value="m">{{ m }} min</option></select></label>
            <label class="champ"><span>Jours par semaine</span><select v-model.number="sim.joursParSemaine"><option v-for="j in 7" :key="j" :value="j">{{ j }}</option></select></label>
            <label class="champ"><span>Durée</span><select v-model.number="sim.semaines"><option :value="4">1 mois</option><option :value="12">3 mois</option><option :value="26">6 mois</option><option :value="52">1 an</option></select></label>
          </div>
          <template v-if="benef">
            <div class="bandeau-info" style="font-size:17px; margin:4px 0 14px"><span class="gras">{{ benef.formule }}</span></div>
            <p class="doux">Déjà investi : <span class="gras">{{ String(benef.heuresDejaInvesties).replace('.', ',') }} h</span>. Chaque petite session s’ajoute à ce total.</p>
            <table class="tableau" v-if="benef.objectifs.length">
              <thead><tr><th>Objectif</th><th class="num">Reste estimé</th><th class="num">À ce rythme</th><th>Échéance</th></tr></thead>
              <tbody>
                <tr v-for="o in benef.objectifs" :key="o.id">
                  <td>{{ o.titre }}<div class="petit doux">avancement {{ o.avancement }} % · volume estimé {{ o.volumeEstimeH }} h</div></td>
                  <td class="num">{{ o.heuresRestantes }} h</td>
                  <td class="num">{{ o.semainesNecessaires }} sem.<div class="petit doux">vers le {{ fmt.date(o.dateEstimee) }}</div></td>
                  <td>
                    <template v-if="o.echeance">{{ fmt.date(o.echeance) }}<div><span class="badge" :class="o.echeanceTenable ? 'ok' : 'attention'">{{ o.echeanceTenable ? 'Tenable à ce rythme' : 'Rythme à ajuster ou échéance à décaler' }}</span></div></template>
                    <span v-else class="doux">—</span>
                  </td>
                </tr>
              </tbody>
            </table>
            <p class="petit tres-doux" style="margin:12px 0 0">{{ benef.avertissement }}</p>
          </template>
        </div>
        <div class="carte">
          <h3>Pourquoi c’est utile</h3>
          <p class="doux">Une session courte semble négligeable, mais elle se cumule. Ajuster le rythme ici ne crée aucune obligation : c’est une projection, pas un engagement.</p>
          <p class="doux">Pour changer réellement votre semaine type, utilisez le <a href="#/planning">planning</a>. Une séance manquée n’est jamais reportée automatiquement.</p>
          <div v-if="benef" class="petit doux">Services du référentiel encore à aborder : <span class="gras">{{ benef.servicesRestants }}</span></div>
        </div>
      </div>
    </template>

    <!-- ===================================================== Analyse -->
    <template v-else-if="onglet === 'analyse'">
      <div v-if="!analyse" class="vide">Chargement…</div>
      <template v-else>
        <div class="bandeau-info attention" style="margin-bottom:16px">{{ analyse.avertissement }} Une tendance n’est affichée comme exploitable qu’à partir de {{ analyse.seuil }} observations.</div>
        <div v-if="analyse.insuffisant" class="carte vide">Pas encore assez de sessions ({{ analyse.observations }}) pour dégager des tendances. Elles apparaîtront d’elles-mêmes.</div>
        <template v-else>
          <div class="grille g4">
            <div class="tuile"><div class="libelle">Sessions observées</div><div class="valeur">{{ analyse.observations }}</div></div>
            <div class="tuile"><div class="libelle">Sessions utiles</div><div class="valeur">{{ analyse.indicateurs.sessionsUtiles }}</div><div class="petit tres-doux">au moins 10 minutes, ou un chapitre terminé</div></div>
            <div class="tuile"><div class="libelle">Reprises après interruption</div><div class="valeur">{{ analyse.indicateurs.reprises }}</div></div>
            <div class="tuile"><div class="libelle">Délai intention → action</div><div class="valeur">{{ analyse.indicateurs.delaiIntentionActionMin === null ? '—' : analyse.indicateurs.delaiIntentionActionMin + ' min' }}</div><div class="petit tres-doux">médiane, {{ analyse.indicateurs.observationsDelai }} observation{{ analyse.indicateurs.observationsDelai > 1 ? 's' : '' }}</div></div>
          </div>

          <div class="carte" style="margin-top:16px">
            <h3>Démarrages par semaine</h3>
            <table class="tableau">
              <thead><tr><th>Semaine</th><th style="width:34%">Jours démarrés / jours prévus</th><th class="num">Sessions utiles</th><th class="num">Temps</th></tr></thead>
              <tbody>
                <tr v-for="s in analyse.indicateurs.semaines" :key="s.debut">
                  <td>{{ fmt.jourMois(s.debut) }} – {{ fmt.jourMois(s.fin) }}</td>
                  <td><div class="ligne" style="flex-wrap:nowrap"><div style="flex:1"><Jauge :valeur="s.tauxDemarrage" fine/></div><span class="petit chiffre nowrap">{{ s.joursDemarres }} / {{ s.joursPrevus }}</span></div></td>
                  <td class="num">{{ s.sessionsUtiles }}</td>
                  <td class="num">{{ fmt.duree(s.minutes) }}</td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="grille g2" style="margin-top:16px">
            <div class="carte pile">
              <TableAnalyse titre="Créneaux horaires" :lignes="analyse.creneaux" :seuil="analyse.seuil"/>
              <TableAnalyse titre="Durées de session" :lignes="analyse.durees" :seuil="analyse.seuil"/>
              <TableAnalyse titre="Jours de la semaine" :lignes="analyse.jours" :seuil="analyse.seuil"/>
            </div>
            <div class="carte pile">
              <TableAnalyse titre="Formats" :lignes="analyse.formats" :seuil="analyse.seuil"/>
              <TableAnalyse titre="Façons de démarrer" :lignes="analyse.strategies" :seuil="analyse.seuil"/>
              <div>
                <h4 style="margin-top:6px">« Je n’arrive pas à commencer »</h4>
                <p class="petit" v-if="analyse.activation.observations">
                  Utilisé {{ analyse.activation.observations }} fois : {{ analyse.activation.demarrees }} démarrage{{ analyse.activation.demarrees > 1 ? 's' : '' }},
                  {{ analyse.activation.arretees }} arrêt{{ analyse.activation.arretees > 1 ? 's' : '' }} sans pénalité, {{ analyse.activation.reportees }} report{{ analyse.activation.reportees > 1 ? 's' : '' }}.
                  <span v-if="analyse.activation.insuffisant" class="badge">Trop peu de données</span>
                </p>
                <p class="petit doux" v-else>Pas encore utilisé.</p>
              </div>
              <div>
                <h4>Obstacles signalés</h4>
                <ul class="liste petit" v-if="analyse.obstacles.length">
                  <li v-for="o in analyse.obstacles" :key="o.cause" class="ligne entre"><span>{{ o.libelle }}</span><span class="doux">{{ o.observations }} fois</span></li>
                </ul>
                <p class="petit doux" v-else>Aucun obstacle signalé.</p>
              </div>
            </div>
          </div>
        </template>
      </template>
    </template>
  </div>`,
};
