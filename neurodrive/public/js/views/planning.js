// SF05 : planning sans dette. Semaine type, contraintes professionnelles, exceptions, allègement et pauses choisies.
import { ref, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, aller, demander, confirmer, etat, fmt, aujourdhui, ajouterJours } from '../lib.js';
import { Icone } from '../composants.js';
import { demarrerSession, pauseChoisie } from '../actions.js';

const NOMS_JOURS = ['Dimanche', 'Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi'];
const ORDRE = [1, 2, 3, 4, 5, 6, 0];
const STATUTS = {
  fait: { libelle: 'Fait', classe: 'ok' },
  partiel: { libelle: 'Commencé', classe: 'info' },
  manque: { libelle: 'Non réalisé', classe: '' },
  aujourdhui: { libelle: 'Aujourd’hui', classe: 'marine' },
  a_venir: { libelle: 'À venir', classe: '' },
  repos: { libelle: 'Repos', classe: '' },
  pause: { libelle: 'Pause', classe: 'attention' },
  avant: { libelle: 'Avant NeuroDrive', classe: '' },
};

export const VuePlanning = {
  components: { Icone },
  setup() {
    const date = ref(etat.route.query.date || aujourdhui());
    const s = ref(null);
    const params = ref(null);
    const modele = ref([]);
    const contraintes = ref([]);
    const editionModele = ref(false);
    const editionContraintes = ref(false);
    const types = computed(() => (etat.general && etat.general.referentiels.typesPlanning) || {});

    async function charger() {
      s.value = await agir(() => get('/api/planning', { date: date.value }));
      try {
        params.value = await get('/api/parametres');
        if (!editionModele.value) modele.value = ORDRE.map((j) => ({ ...(params.value.planning.modele.find((m) => m.jour === j) || { jour: j, type: 'formation', dureeMin: 0, heure: '', repos: true }) }));
        if (!editionContraintes.value) contraintes.value = (params.value.planning.contraintes || []).map((c) => ({ ...c }));
      } catch { /* paramètres indisponibles */ }
    }
    onMounted(charger);
    watch(date, charger);
    watch(() => etat.version, charger);

    const semaineCourante = computed(() => s.value && aujourdhui() >= s.value.debut && aujourdhui() <= s.value.fin);
    function decaler(n) { date.value = ajouterJours(s.value ? s.value.debut : date.value, n * 7); }
    function revenir() { date.value = aujourdhui(); }

    async function commencer(j) {
      if (j.type === 'quiz') return aller('/revisions?mode=quiz');
      if (j.type === 'bilan') return aller('/progres?onglet=analyse');
      if (j.type === 'revision') return demarrerSession({ mode: j.modeConseille, origine: 'planning', revision: 'Révision espacée des cartes' });
      const c = j.contenu[0];
      return demarrerSession({ mode: j.modeConseille, origine: 'planning', chapitreId: c && !c.labId ? c.chapitreId : undefined, labId: c && c.labId ? c.labId : undefined });
    }

    async function modifierJour(j) {
      const v = await demander({
        titre: `${fmt.dateLongue(j.date)}`,
        message: 'Modifie uniquement ce jour. La semaine type reste inchangée.',
        champs: [
          { cle: 'repos', libelle: 'Jour de repos', type: 'case', valeur: j.repos && !j.pause },
          { cle: 'type', libelle: 'Type de séance', type: 'select', valeur: j.type, options: Object.entries(types.value).map(([valeur, t]) => ({ valeur, libelle: t.libelle })) },
          { cle: 'dureeMin', libelle: 'Durée (minutes)', type: 'number', min: 0, max: 240, valeur: j.dureeMin || 30 },
          { cle: 'heure', libelle: 'Heure', type: 'time', valeur: j.heure || '19:00' },
          ...(j.modifie ? [{ cle: 'reinitialiser', libelle: 'Revenir à la semaine type pour ce jour', type: 'case', valeur: false }] : []),
        ],
        bouton: 'Enregistrer',
      });
      if (!v) return;
      const corps = v.reinitialiser ? { reinitialiser: true } : { repos: v.repos, type: v.type, dureeMin: Number(v.dureeMin), heure: v.heure };
      await agir(() => put(`/api/planning/jours/${j.date}`, corps), 'Jour mis à jour.');
      charger();
    }

    async function alleger() {
      if (!(await confirmer('Réduire de moitié la durée des séances des 7 prochains jours ? Vous pourrez rétablir le planning normal à tout moment.', 'Alléger le planning', 'Alléger'))) return;
      await agir(() => post('/api/planning/alleger', { jours: 7 }), 'Planning allégé pour 7 jours.');
      charger();
    }
    async function retablir() { await agir(() => post('/api/planning/retablir'), 'Planning normal rétabli.'); charger(); }
    async function pause() { if (await pauseChoisie()) charger(); }
    async function supprimerPause(p) {
      if (!(await confirmer(`Mettre fin à la pause « ${p.motif} » ?`, 'Pause', 'Mettre fin'))) return;
      await agir(() => del(`/api/planning/pauses/${p.id}`), 'Pause supprimée.');
      charger();
    }

    const totalModele = computed(() => modele.value.reduce((t, m) => t + (m.repos ? 0 : Number(m.dureeMin) || 0), 0));
    async function enregistrerModele() {
      const r = await agir(() => put('/api/planning/modele', { modele: modele.value.map((m) => ({ ...m, dureeMin: Number(m.dureeMin) || 0 })) }), 'Semaine type enregistrée.');
      if (r) { editionModele.value = false; charger(); }
    }
    function annulerModele() { editionModele.value = false; charger(); }
    function ajouterContrainte() { editionContraintes.value = true; contraintes.value.push({ jour: 1, debut: '09:00', fin: '18:00', libelle: 'Travail' }); }
    async function enregistrerContraintes() {
      const r = await agir(() => put('/api/planning/contraintes', { contraintes: contraintes.value.map((c) => ({ ...c, jour: Number(c.jour) })) }), 'Contraintes enregistrées.');
      if (r) { editionContraintes.value = false; charger(); }
    }
    const pauses = computed(() => (params.value ? (params.value.pauses || []).filter((p) => p.fin >= aujourdhui()) : []));
    const exceptionsAllegees = computed(() => s.value && s.value.jours.some((j) => j.allege));

    return {
      date, s, types, STATUTS, NOMS_JOURS, fmt, semaineCourante, decaler, revenir, commencer, modifierJour, alleger, retablir, pause, supprimerPause,
      modele, totalModele, editionModele, enregistrerModele, annulerModele, contraintes, editionContraintes, ajouterContrainte, enregistrerContraintes, pauses, exceptionsAllegees, aujourdhui,
    };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:14px">
      <div><h1 style="margin:0">Planning</h1><p class="doux" style="margin:2px 0 0">Une séance manquée n’est jamais reportée : le planning repart de votre progression réelle.</p></div>
      <div class="ligne">
        <button class="btn petit" @click="decaler(-1)" aria-label="Semaine précédente"><Icone nom="gauche" :taille="16"/></button>
        <span class="gras" v-if="s" style="min-width:150px; text-align:center">{{ fmt.jourMois(s.debut) }} – {{ fmt.jourMois(s.fin) }}</span>
        <button class="btn petit" @click="decaler(1)" aria-label="Semaine suivante"><Icone nom="droite" :taille="16"/></button>
        <button v-if="!semaineCourante" class="btn petit discret" @click="revenir">Cette semaine</button>
      </div>
    </div>

    <div v-if="!s" class="vide">Chargement…</div>
    <template v-else>
      <div class="ligne entre" style="margin-bottom:12px">
        <div class="ligne" style="gap:22px">
          <div><span class="etiquette">Prévu</span> <span class="gras">{{ s.totalPrevu }}</span></div>
          <div><span class="etiquette">Réalisé</span> <span class="gras">{{ s.totalRealise }}</span></div>
        </div>
        <div class="ligne">
          <button class="btn petit" @click="alleger">Alléger les 7 prochains jours</button>
          <button v-if="exceptionsAllegees" class="btn petit" @click="retablir">Rétablir le rythme normal</button>
          <button class="btn petit" @click="pause">Pause choisie</button>
        </div>
      </div>
      <div v-if="s.message" class="bandeau-info petit" style="margin-bottom:12px">{{ s.message }}</div>
      <div v-if="pauses.length" class="bandeau-info attention petit" style="margin-bottom:12px">
        <div v-for="p in pauses" :key="p.id" class="ligne entre">
          <span><span class="gras">{{ p.motif }}</span> du {{ fmt.date(p.debut) }} au {{ fmt.date(p.fin) }} : rappels et suivi d’interruption suspendus.</span>
          <button class="btn petit discret" @click="supprimerPause(p)">Mettre fin</button>
        </div>
      </div>

      <div class="semaine">
        <div v-for="j in s.jours" :key="j.date" class="jour" :class="[j.statut, {aujourdhui: j.date === aujourdhui()}]">
          <div class="ligne entre" style="gap:4px">
            <span class="nom">{{ j.libelleJour }}</span>
            <span class="petit tres-doux">{{ fmt.jourMois(j.date) }}</span>
          </div>
          <div><span class="badge" :class="STATUTS[j.statut] ? STATUTS[j.statut].classe : ''">{{ STATUTS[j.statut] ? STATUTS[j.statut].libelle : j.statut }}</span></div>
          <template v-if="j.pause"><div class="petit doux">{{ j.pause.motif }}</div></template>
          <template v-else-if="!j.repos">
            <div class="gras petit" style="color:#12384a">{{ j.typeLibelle }}</div>
            <div class="petit">{{ j.heure || 'Heure libre' }} · {{ fmt.duree(j.dureeMin) }}<span v-if="j.allege" class="tres-doux"> (allégé)</span></div>
            <div v-if="j.decale" class="petit tres-doux">Décalé de {{ j.decale.de }} ({{ j.decale.motif }})</div>
            <div class="contenu-jour">
              <div v-if="j.cible">{{ j.cible.libelle }}</div>
              <div v-for="c in j.contenu.slice(0, 2)" :key="c.labId || c.chapitreId" :title="c.titre + ' — ' + c.formation">{{ c.titre }}</div>
              <div v-if="j.contenu.length > 2" class="tres-doux">+ {{ j.contenu.length - 2 }} autre(s)</div>
            </div>
          </template>
          <div v-else class="petit doux">Pas de séance prévue.</div>
          <div v-if="j.realiseMin" class="petit" style="color:#2e7d5b">{{ fmt.duree(j.realiseMin) }} réalisée{{ j.realiseMin > 1 ? 's' : '' }}</div>
          <div v-if="j.note" class="petit tres-doux">{{ j.note }}</div>
          <div class="ligne" style="margin-top:auto; gap:4px">
            <button v-if="j.date === aujourdhui() && !j.repos && j.statut !== 'fait'" class="btn principal petit" @click="commencer(j)">Commencer</button>
            <button v-if="j.date >= aujourdhui()" class="btn discret petit" @click="modifierJour(j)" :aria-label="'Modifier ' + j.libelleJour">Modifier</button>
          </div>
        </div>
      </div>

      <div class="grille g2" style="margin-top:20px">
        <div class="carte">
          <div class="carte-titre"><h3>Semaine type</h3>
            <button v-if="!editionModele" class="btn petit" @click="editionModele = true">Modifier</button>
            <span v-else class="petit doux">Total : {{ fmt.duree(totalModele) }}</span>
          </div>
          <table class="tableau">
            <thead><tr><th>Jour</th><th>Séance</th><th class="num">Durée</th><th>Heure</th></tr></thead>
            <tbody>
              <tr v-for="m in modele" :key="m.jour">
                <td>{{ NOMS_JOURS[m.jour] }}</td>
                <template v-if="!editionModele">
                  <td>{{ m.repos || !m.dureeMin ? 'Repos' : (types[m.type] || {}).libelle }}</td>
                  <td class="num">{{ m.repos || !m.dureeMin ? '—' : fmt.duree(m.dureeMin) }}</td>
                  <td>{{ m.repos ? '' : m.heure }}</td>
                </template>
                <template v-else>
                  <td><div class="ligne" style="flex-wrap:nowrap; gap:6px"><label class="case" style="margin:0" title="Repos"><input type="checkbox" v-model="m.repos"><span class="petit">Repos</span></label>
                    <select v-model="m.type" :disabled="m.repos" style="min-width:0"><option v-for="(t, k) in types" :key="k" :value="k">{{ t.libelle }}</option></select></div></td>
                  <td class="num"><input type="number" v-model.number="m.dureeMin" min="0" max="240" step="5" :disabled="m.repos" style="width:76px"></td>
                  <td><input type="time" v-model="m.heure" :disabled="m.repos" style="width:110px"></td>
                </template>
              </tr>
            </tbody>
          </table>
          <div v-if="!editionModele" class="petit doux" style="margin-top:8px">Total hebdomadaire : <span class="gras">{{ fmt.duree(totalModele) }}</span></div>
          <div v-else class="ligne" style="justify-content:flex-end; margin-top:10px">
            <button class="btn discret" @click="annulerModele">Annuler</button>
            <button class="btn principal" @click="enregistrerModele">Enregistrer la semaine type</button>
          </div>
        </div>

        <div class="carte">
          <div class="carte-titre"><h3>Contraintes professionnelles</h3><button class="btn petit" @click="ajouterContrainte"><Icone nom="plus" :taille="16"/>Ajouter</button></div>
          <p class="petit doux">Une séance prévue pendant une contrainte est automatiquement décalée à la fin de celle-ci.</p>
          <div v-if="!contraintes.length" class="petit tres-doux">Aucune contrainte.</div>
          <table v-else class="tableau">
            <thead><tr><th>Jour</th><th>De</th><th>À</th><th>Libellé</th><th></th></tr></thead>
            <tbody>
              <tr v-for="(c, i) in contraintes" :key="i">
                <td><select v-model.number="c.jour" @change="editionContraintes = true"><option v-for="(n, k) in NOMS_JOURS" :key="k" :value="k">{{ n }}</option></select></td>
                <td><input type="time" v-model="c.debut" @input="editionContraintes = true" style="width:104px"></td>
                <td><input type="time" v-model="c.fin" @input="editionContraintes = true" style="width:104px"></td>
                <td><input type="text" v-model="c.libelle" @input="editionContraintes = true"></td>
                <td><button class="btn discret petit" aria-label="Retirer" @click="contraintes.splice(i, 1); editionContraintes = true"><Icone nom="poubelle" :taille="16"/></button></td>
              </tr>
            </tbody>
          </table>
          <div v-if="editionContraintes" class="ligne" style="justify-content:flex-end; margin-top:10px">
            <button class="btn principal" @click="enregistrerContraintes">Enregistrer les contraintes</button>
          </div>
        </div>
      </div>
    </template>
  </div>`,
};
