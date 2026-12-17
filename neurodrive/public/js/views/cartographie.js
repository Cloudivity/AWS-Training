// SF13 : cartographie Cloud par service × 8 dimensions, import de fiches (Markdown/PDF) et cartes générées « à vérifier ».
import { ref, reactive, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, demander, confirmer, lireFichier, etat, fmt } from '../lib.js';
import { Icone, Jauge } from '../composants.js';
import { executerAction } from '../actions.js';

const COURTS = { principes: 'Principes', performances: 'Perf.', hauteDisponibilite: 'Haute dispo.', securite: 'Sécurité', quotas: 'Quotas', connectivitePrivee: 'Connect. privée', patterns: 'Patterns', laboratoires: 'Labos' };

export const VueCartographie = {
  components: { Icone, Jauge },
  setup() {
    const onglet = ref(etat.route.query.onglet === 'fiches' ? 'fiches' : 'matrice');
    const c = ref(null);
    const domaine = ref('');
    const selection = ref(etat.route.query.service || null);
    const imp = reactive({ fichier: null, serviceId: '', enCours: false, resultat: null });

    async function charger() { c.value = await agir(() => get('/api/cartographie')); }
    onMounted(charger);
    watch(() => etat.version, charger);

    const services = computed(() => (c.value ? c.value.domaines.flatMap((d) => d.services) : []));
    const service = computed(() => services.value.find((s) => s.id === selection.value) || null);
    const domainesVisibles = computed(() => (c.value ? c.value.domaines.filter((d) => !domaine.value || d.id === domaine.value) : []));

    async function cycler(s, dim) {
      const n = (s.dimensions[dim.id].niveau + 1) % 4;
      s.dimensions[dim.id].niveau = n; // retour immédiat, confirmé par le serveur
      const r = await agir(() => put(`/api/cartographie/services/${s.id}/dimensions/${dim.id}`, { niveau: n }));
      if (!r) charger();
      else if (selection.value === s.id) charger();
    }
    async function noter(s, dim) {
      const v = await demander({
        titre: `${s.nom} — ${dim.libelle}`,
        champs: [
          { cle: 'niveau', libelle: 'Niveau', type: 'select', valeur: s.dimensions[dim.id].niveau, options: c.value.niveaux.map((l, i) => ({ valeur: i, libelle: l })) },
          { cle: 'note', libelle: 'Notes personnelles', type: 'textarea', lignes: 4, valeur: s.dimensions[dim.id].note || '' },
        ],
        bouton: 'Enregistrer',
      });
      if (v) { await agir(() => put(`/api/cartographie/services/${s.id}/dimensions/${dim.id}`, { niveau: Number(v.niveau), note: v.note }), 'Enregistré.'); charger(); }
    }
    function ouvrir(s) { selection.value = selection.value === s.id ? null : s.id; }
    async function ajouterService() {
      const v = await demander({
        titre: 'Ajouter un service',
        champs: [
          { cle: 'nom', libelle: 'Nom', requis: true, indication: 'ex. Amazon MQ' },
          { cle: 'domaine', libelle: 'Domaine', type: 'select', valeur: domaine.value || 'compute', options: c.value.domaines.map((d) => ({ valeur: d.id, libelle: d.libelle })) },
          { cle: 'docUrl', libelle: 'Documentation officielle', type: 'url', indication: 'https://docs.aws.amazon.com/…' },
          { cle: 'alias', libelle: 'Autres noms (séparés par des virgules)', aide: 'Servent à reconnaître le service dans les fiches et les commandes vocales.' },
        ],
        bouton: 'Ajouter',
      });
      if (v) { await agir(() => post('/api/cartographie/services', { ...v, alias: String(v.alias || '').split(',').map((x) => x.trim()).filter(Boolean) }), 'Service ajouté.'); charger(); }
    }
    const expliquer = (s) => executerAction({ type: 'expliquer', service: s.id });

    function choisirFichier(e) { imp.fichier = e.target.files[0] || null; imp.resultat = null; }
    async function importer() {
      if (!imp.fichier) return;
      if (imp.fichier.size > 15 * 1024 * 1024) { agir(() => Promise.reject(new Error('Fichier trop volumineux (15 Mo au plus).'))); return; }
      imp.enCours = true;
      const base64 = await lireFichier(imp.fichier);
      const format = /\.pdf$/i.test(imp.fichier.name) ? 'pdf' : 'md';
      imp.resultat = await agir(() => post('/api/cartographie/fiches', { nom: imp.fichier.name, format, base64, serviceId: imp.serviceId || undefined }));
      imp.enCours = false;
      charger();
    }
    async function supprimerFiche(f) {
      const v = await demander({
        titre: 'Supprimer la fiche',
        message: `Supprimer « ${f.titre} » ?`,
        champs: f.cartes ? [{ cle: 'avecCartes', libelle: `Supprimer aussi les ${f.cartes} carte(s) générée(s) depuis cette fiche`, type: 'case', valeur: false }] : [],
        bouton: 'Supprimer', danger: true,
      });
      if (!v) return;
      await agir(() => del(`/api/cartographie/fiches/${f.id}`, { avecCartes: v.avecCartes ? '1' : '' }), 'Fiche supprimée.');
      charger();
    }
    function choisirOnglet(o) { onglet.value = o; history.replaceState(null, '', `#/cartographie?onglet=${o}`); }
    const nomService = (id) => (services.value.find((s) => s.id === id) || {}).nom || '—';

    return { onglet, choisirOnglet, c, domaine, domainesVisibles, selection, service, services, COURTS, cycler, noter, ouvrir, ajouterService, expliquer, imp, choisirFichier, importer, supprimerFiche, fmt, nomService };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:6px">
      <div><h1 style="margin:0">Cartographie Cloud</h1><p class="doux" style="margin:2px 0 0">Chaque service selon huit dimensions. Cliquez sur une case pour changer son niveau.</p></div>
      <button class="btn" @click="ajouterService" v-if="c"><Icone nom="plus" :taille="16"/>Ajouter un service</button>
    </div>
    <div class="onglets" role="tablist">
      <button role="tab" :class="{actif: onglet === 'matrice'}" :aria-selected="onglet === 'matrice'" @click="choisirOnglet('matrice')">Matrice</button>
      <button role="tab" :class="{actif: onglet === 'fiches'}" :aria-selected="onglet === 'fiches'" @click="choisirOnglet('fiches')">Fiches et import</button>
    </div>
    <div v-if="!c" class="vide">Chargement…</div>

    <template v-else-if="onglet === 'matrice'">
      <div class="ligne entre" style="margin-bottom:12px">
        <div class="choix">
          <button class="puce petit" :class="{actif: !domaine}" @click="domaine = ''">Tous les domaines</button>
          <button v-for="d in c.domaines" :key="d.id" class="puce petit" :class="{actif: domaine === d.id}" @click="domaine = d.id">{{ d.libelle }}</button>
        </div>
        <div class="legende" style="margin:0">
          <span v-for="(n, i) in c.niveaux" :key="i"><i :class="'niv n' + i" style="width:14px; height:14px; display:inline-block; border-radius:3px"></i>{{ n }}</span>
        </div>
      </div>

      <div class="grille" :class="service ? 'g-carto' : ''">
        <div class="pile">
          <div v-for="d in domainesVisibles" :key="d.id" class="carte" style="padding:14px 16px; overflow-x:auto">
            <div class="ligne entre" style="margin-bottom:6px">
              <h3 style="margin:0">{{ d.libelle }}</h3>
              <span class="petit doux">consulté {{ d.exposition }} % · évalué {{ d.maitrise }} %</span>
            </div>
            <table class="matrice">
              <colgroup><col :style="{width: service ? '132px' : '190px'}"><col v-for="dim in c.dimensions" :key="dim.id"></colgroup>
              <thead><tr><th></th><th v-for="dim in c.dimensions" :key="dim.id" :title="dim.libelle">{{ COURTS[dim.id] || dim.libelle }}</th></tr></thead>
              <tbody>
                <tr v-for="s in d.services" :key="s.id">
                  <th class="service" :title="s.nom"><a href="#" @click.prevent="ouvrir(s)" :class="{gras: selection === s.id}">{{ s.nom.replace(/^(Amazon|AWS) /, '') }}</a></th>
                  <td v-for="dim in c.dimensions" :key="dim.id">
                    <button class="niv" :class="'n' + s.dimensions[dim.id].niveau" @click="cycler(s, dim)" @contextmenu.prevent="noter(s, dim)"
                      :title="s.nom + ' · ' + dim.libelle + ' : ' + c.niveaux[s.dimensions[dim.id].niveau] + (s.dimensions[dim.id].note ? ' — ' + s.dimensions[dim.id].note : '') + ' (clic droit : notes)'"
                      :aria-label="s.nom + ', ' + dim.libelle + ' : ' + c.niveaux[s.dimensions[dim.id].niveau]">{{ s.dimensions[dim.id].niveau ? s.dimensions[dim.id].niveau : '' }}<template v-if="s.dimensions[dim.id].note">•</template></button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div v-if="service" class="carte" style="position:sticky; top:118px">
          <div class="ligne entre"><div class="etiquette" style="margin:0">{{ (c.domaines.find(d => d.id === service.domaine) || {}).libelle }}</div><button class="fermer" @click="selection = null" aria-label="Fermer">×</button></div>
          <h2>{{ service.nom }}</h2>
          <div class="petit doux">Contenu consulté</div>
          <div class="ligne" style="flex-wrap:nowrap"><div style="flex:1"><Jauge :valeur="service.mesures.exposition" couleur="#1b6f9e"/></div><span class="petit chiffre">{{ service.mesures.exposition }} %</span></div>
          <div class="petit doux" style="margin-top:6px">Compétence évaluée</div>
          <div class="ligne" style="flex-wrap:nowrap"><div style="flex:1"><Jauge :valeur="service.mesures.maitrise" couleur="#e8833a"/></div><span class="petit chiffre">{{ service.mesures.maitrise }} %</span></div>
          <ul class="liste petit" style="margin-top:8px">
            <li class="ligne entre"><span>Chapitres vus</span><span>{{ service.mesures.chapitresVus }} / {{ service.mesures.chapitres }}</span></li>
            <li class="ligne entre"><span>Dimensions démontrées</span><span>{{ service.mesures.dimensionsDemontrees }} / 8</span></li>
            <li class="ligne entre"><span>Cartes de révision</span><span>{{ service.cartes }} ({{ service.mesures.cartesEvaluees }} évaluée{{ service.mesures.cartesEvaluees > 1 ? 's' : '' }})</span></li>
            <li v-if="service.maitriseLe" class="ligne entre"><span>Maîtrisé depuis</span><span>{{ fmt.date(service.maitriseLe) }}</span></li>
          </ul>
          <div class="pile" style="margin-top:10px">
            <div v-for="dim in c.dimensions" :key="dim.id" class="ligne entre petit" style="flex-wrap:nowrap">
              <span>{{ dim.libelle }}<div v-if="service.dimensions[dim.id].note" class="tres-doux">{{ service.dimensions[dim.id].note }}</div></span>
              <button class="btn discret petit nowrap" @click="noter(service, dim)">{{ c.niveaux[service.dimensions[dim.id].niveau] }}</button>
            </div>
          </div>
          <div class="ligne" style="margin-top:14px">
            <button class="btn principal petit" @click="expliquer(service)"><Icone nom="coach" :taille="16"/>Notions clés</button>
            <a class="btn petit" :href="'#/revisions?mode=quiz&service=' + service.id">Quiz</a>
            <a v-if="service.docUrl" class="btn petit" :href="service.docUrl" target="_blank" rel="noopener noreferrer"><Icone nom="externe" :taille="14"/>Documentation</a>
          </div>
        </div>
      </div>
      <p class="petit tres-doux" style="margin-top:12px">« Vu » est renseigné automatiquement quand un chapitre est terminé ; « Démontré » quand des cartes du service sont réussies. Un service est considéré comme maîtrisé lorsque ses dimensions sont démontrées.</p>
    </template>

    <div v-else class="grille g-accueil">
      <div>
        <div class="carte">
          <h3>Importer une fiche</h3>
          <p class="doux petit">Markdown (.md) ou PDF texte. Chaque section à puces devient une carte, les définitions « **Terme** : définition » deviennent des cartes et des QCM, les paires « Q : … / R : … » sont reprises telles quelles. Toutes les cartes générées sont marquées « à vérifier ».</p>
          <div class="grille g2">
            <label class="champ"><span>Fichier</span><input type="file" accept=".md,.markdown,.txt,.pdf,text/markdown,application/pdf" @change="choisirFichier"></label>
            <label class="champ"><span>Service (facultatif, détecté sinon)</span><select v-model="imp.serviceId"><option value="">Détection automatique</option><option v-for="s in services" :key="s.id" :value="s.id">{{ s.nom }}</option></select></label>
          </div>
          <button class="btn principal" :disabled="!imp.fichier || imp.enCours" @click="importer">{{ imp.enCours ? 'Import en cours…' : 'Importer et générer les cartes' }}</button>
          <div v-if="imp.resultat" class="bandeau-info" style="margin-top:14px">
            <div class="gras">« {{ imp.resultat.fiche.titre }} » importée{{ imp.resultat.fiche.service ? ' pour ' + imp.resultat.fiche.service : '' }}.</div>
            <div>{{ imp.resultat.creees }} carte(s) créée(s) : {{ imp.resultat.parType.carte }} question(s), {{ imp.resultat.parType.qcm }} QCM, {{ imp.resultat.parType.scenario }} scénario(s).</div>
            <div v-if="imp.resultat.avertissement" class="petit" style="margin-top:4px">{{ imp.resultat.avertissement }}</div>
            <a class="petit" href="#/revisions?onglet=cartes">Voir et vérifier les cartes</a>
          </div>
        </div>
        <div class="carte">
          <h3>Fiches importées</h3>
          <div v-if="!c.fiches.length" class="petit doux">Aucune fiche importée.</div>
          <table v-else class="tableau">
            <thead><tr><th>Fiche</th><th>Service</th><th class="num">Cartes</th><th>Importée le</th><th></th></tr></thead>
            <tbody>
              <tr v-for="f in c.fiches" :key="f.id">
                <td>{{ f.titre }}<div class="petit doux">{{ f.nom }} · {{ f.format === 'pdf' ? 'PDF' : 'Markdown' }}</div></td>
                <td class="petit">{{ nomService(f.serviceId) }}</td>
                <td class="num">{{ f.cartes || 0 }}</td>
                <td class="petit">{{ fmt.date(f.importeLe) }}</td>
                <td><button class="btn discret petit" @click="supprimerFiche(f)" aria-label="Supprimer la fiche"><Icone nom="poubelle" :taille="16"/></button></td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
      <div class="carte">
        <h3>Bon format de fiche</h3>
        <pre class="petit" style="white-space:pre-wrap; background:#f4f6f7; padding:10px; border-radius:8px; margin:0"># Amazon EFS
## Principes
- **Mount target** : point d’accès NFS dans une zone de disponibilité.
- **Access point** : point d’entrée applicatif avec identité POSIX imposée.
## Performances
- **Elastic** : débit qui suit la charge, facturé à l’usage.
- **Provisioned** : débit garanti indépendamment du volume stocké.
## Questions
Q : Quel mode choisir pour un débit élevé et constant ?
R : Provisioned Throughput.</pre>
        <p class="petit doux" style="margin:10px 0 0">Les sections dont le titre évoque une dimension (performances, sécurité, quotas…) font passer cette dimension à « Vu ».</p>
      </div>
    </div>
  </div>`,
};
