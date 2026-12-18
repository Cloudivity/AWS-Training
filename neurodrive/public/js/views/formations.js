// SF02 — Catalogue des formations : formations, chapitres, parcours principal, redondances, point de reprise.
import { ref, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, aller, etat, fmt, demander, confirmer, LIBELLES_STATUT, LIBELLES_ROLE } from '../lib.js';
import { Icone, Jauge } from '../composants.js';
import { demarrerSession } from '../actions.js';

const ROLES = Object.entries(LIBELLES_ROLE).map(([valeur, libelle]) => ({ valeur, libelle }));
const typesChapitre = () => Object.entries((etat.general && etat.general.referentiels.typesChapitre) || { video: { libelle: 'Vidéo' } }).map(([valeur, t]) => ({ valeur, libelle: t.libelle }));

/** Lien (URL) vers la page de la formation. Saisie libre : « udemy.com/… » est complété en https://. */
const champLien = (valeur = '') => ({
  cle: 'url', libelle: 'Lien (URL) de la formation', valeur, indication: 'https://www.udemy.com/course/…',
  aide: 'Page du cours (Udemy, Skill Builder…). Elle s’ouvre avec « Ouvrir la formation » et au début d’une session, si le chapitre n’a pas de lien direct.',
});
export const urlCourte = (u) => { const t = String(u || '').replace(/^https?:\/\//i, '').replace(/\/$/, ''); return t.length > 60 ? `${t.slice(0, 57)}…` : t; };

/** Ajoute ou modifie seulement le lien ; en cas d'erreur, la saisie est reproposée. */
async function demanderLien(f) {
  let valeur = f.url || '';
  for (;;) {
    const v = await demander({ titre: f.url ? 'Lien de la formation' : 'Ajouter le lien de la formation', message: f.titre, champs: [champLien(valeur)], bouton: 'Enregistrer' });
    if (!v) return false;
    valeur = v.url;
    if (await agir(() => put(`/api/formations/${f.id}`, { url: v.url }), String(v.url || '').trim() ? 'Lien enregistré.' : 'Lien retiré.')) return true;
  }
}

function champsFormation(f = {}) {
  return [
    { cle: 'titre', libelle: 'Titre', valeur: f.titre || '', requis: true },
    champLien(f.url || ''),
    { cle: 'formateur', libelle: 'Formateur', valeur: f.formateur || '' },
    { cle: 'plateforme', libelle: 'Plateforme', valeur: f.plateforme || '', indication: 'Udemy, Skill Builder, Pluralsight…' },
    { cle: 'certification', libelle: 'Certification visée', valeur: f.certification || '' },
    { cle: 'role', libelle: 'Place dans le parcours', type: 'select', valeur: f.role || 'complement', options: ROLES },
    { cle: 'bureauNumero', libelle: 'Bureau virtuel Windows (numéro, facultatif)', type: 'number', min: 1, max: 20, valeur: f.bureauVirtuel ? f.bureauVirtuel.numero || '' : '' },
    { cle: 'bureauNom', libelle: 'ou nom du bureau virtuel', valeur: f.bureauVirtuel ? f.bureauVirtuel.nom || '' : '' },
    { cle: 'onenote', libelle: 'Section OneNote (lien onenote: ou https://, facultatif)', valeur: f.onenote || '' },
    { cle: 'ressources', libelle: 'Ressources à ouvrir au démarrage (une par ligne : libellé | adresse ou dossier)', type: 'textarea', lignes: 3, valeur: texteRessources(f.ressources) },
    { cle: 'notes', libelle: 'Notes', type: 'textarea', lignes: 2, valeur: f.notes || '' },
  ];
}
/** Ressources saisies une par ligne (« libellé | adresse ou dossier ») ⇄ liste. */
export const texteRessources = (liste) => (liste || []).map((r) => `${r.libelle} | ${r.cible}`).join('\n');
export function ressourcesDepuisTexte(texte) {
  return String(texte || '').split('\n').map((l) => l.trim()).filter(Boolean).map((l) => {
    const [libelle, ...cible] = l.split('|');
    const c = cible.length ? cible.join('|').trim() : libelle.trim();
    const type = /^onenote:/i.test(c) ? 'onenote' : /^[a-z]:[\\/]|^\\\\/i.test(c) ? (/\.[a-z0-9]{2,5}$/i.test(c) ? 'fichier' : 'dossier') : 'lien';
    return { libelle: libelle.trim(), cible: c, type, auto: true };
  });
}
function versFormation(v) {
  return {
    titre: v.titre, formateur: v.formateur, plateforme: v.plateforme, certification: v.certification, url: v.url, role: v.role, onenote: v.onenote, notes: v.notes,
    bureauVirtuel: { numero: v.bureauNumero, nom: v.bureauNom },
    ressources: ressourcesDepuisTexte(v.ressources),
  };
}
function champsChapitre(c = {}) {
  return [
    { cle: 'titre', libelle: 'Titre', valeur: c.titre || '', requis: true },
    { cle: 'type', libelle: 'Type', type: 'select', valeur: c.type || 'video', options: typesChapitre() },
    { cle: 'dureeMin', libelle: 'Durée (minutes)', type: 'number', min: 0, valeur: c.dureeMin !== undefined ? c.dureeMin : 15 },
    { cle: 'services', libelle: 'Services AWS couverts (séparés par des virgules)', valeur: (c.services || []).join(', '), indication: 'efs, s3, vpc', aide: 'Identifiants de la cartographie : ils alimentent les redondances et la progression par service.' },
    { cle: 'lien', libelle: 'Lien direct vers le chapitre (facultatif)', type: 'url', valeur: c.lien || '' },
    { cle: 'fichierVideo', libelle: 'Vidéo locale pour VLC (chemin complet, facultatif)', valeur: c.fichierVideo || '', indication: 'D:\\Formations\\SAP\\12-efs.mp4' },
    { cle: 'notes', libelle: 'Notes', type: 'textarea', lignes: 2, valeur: c.notes || '' },
    { cle: 'exercices', libelle: 'Exercices associés', type: 'textarea', lignes: 2, valeur: c.exercices || '' },
  ];
}

/* ------------------------------------------------------------- Liste */
export const VueFormations = {
  components: { Icone, Jauge },
  setup() {
    const onglet = ref(etat.route.query.onglet || 'liste');
    const formations = ref(null);
    const parcours = ref([]);
    const redondances = ref([]);
    const proposition = ref(null);
    const certification = ref('AWS Solutions Architect');
    const charger = async () => {
      const [f, p, r] = await Promise.all([get('/api/formations'), get('/api/formations/parcours'), get('/api/formations/redondances')]);
      formations.value = f;
      parcours.value = p;
      redondances.value = r;
    };
    onMounted(charger);
    watch(() => etat.version, charger);
    async function ajouter() {
      const v = await demander({ titre: 'Nouvelle formation', champs: champsFormation(), bouton: 'Ajouter', large: true });
      if (!v) return;
      const f = await agir(() => post('/api/formations', versFormation(v)), 'Formation ajoutée.');
      if (f) aller(`/formations/${f.id}`);
    }
    async function proposer() { proposition.value = await agir(() => post('/api/formations/parcours/proposer', { certification: certification.value })); }
    async function appliquer() {
      const r = await agir(() => post('/api/formations/parcours/appliquer', proposition.value.proposition), 'Parcours appliqué.');
      if (r) { proposition.value = null; charger(); }
    }
    const aFaire = computed(() => parcours.value.filter((c) => c.statut !== 'termine' && c.statut !== 'ignore'));
    const totalEconomisable = computed(() => redondances.value.reduce((s, r) => s + r.minutesEconomisables, 0));
    const ouvrir = (f) => agir(() => post(`/api/formations/${f.id}/ouvrir`));
    const modifierLien = async (f) => { if (await demanderLien(f)) charger(); };
    return { onglet, formations, parcours, aFaire, redondances, totalEconomisable, proposition, certification, ajouter, proposer, appliquer, ouvrir, modifierLien, urlCourte, fmt, aller, LIBELLES_ROLE, LIBELLES_STATUT, demarrerSession };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:14px"><h1 style="margin:0">Formations</h1><button class="btn principal" @click="ajouter"><Icone nom="plus" :taille="16"/> Ajouter une formation</button></div>
    <div class="onglets">
      <button :class="{actif: onglet === 'liste'}" @click="onglet = 'liste'">Mes formations</button>
      <button :class="{actif: onglet === 'parcours'}" @click="onglet = 'parcours'">Parcours principal</button>
      <button :class="{actif: onglet === 'redondances'}" @click="onglet = 'redondances'">Redondances<template v-if="redondances.length"> ({{ redondances.length }})</template></button>
    </div>
    <div v-if="!formations" class="vide">Chargement…</div>

    <div v-else-if="onglet === 'liste'">
      <div v-if="!formations.length" class="carte vide">Aucune formation. Ajoutez vos cours (Udemy, Skill Builder, documentation, laboratoires…).</div>
      <div class="grille g2">
        <div v-for="f in formations" :key="f.id" class="carte" style="margin:0">
          <div class="ligne entre"><span class="badge" :class="f.role === 'principal' ? 'marine' : f.role === 'complement' ? 'info' : ''">{{ LIBELLES_ROLE[f.role] }}</span><span class="petit doux">{{ f.plateforme }}</span></div>
          <h3 style="margin:8px 0 2px"><a :href="'#/formations/' + f.id">{{ f.titre }}</a></h3>
          <div class="petit doux">{{ f.formateur }}<template v-if="f.certification"> · {{ f.certification }}</template></div>
          <div class="ligne entre petit" style="margin-top:12px"><span>{{ f.termines }} / {{ f.chapitres }} chapitres</span><span class="chiffre gras">{{ f.progression }} %</span></div>
          <Jauge :valeur="f.progression" fine style="margin-top:4px"/>
          <div class="petit doux" style="margin-top:6px">{{ fmt.duree(f.minutesFaites) }} sur {{ fmt.duree(f.minutesTotal) }}<template v-if="f.reprise"> · reprise enregistrée</template></div>
          <div class="ligne" style="margin-top:12px"><button class="btn petit" @click="aller('/formations/' + f.id)">Chapitres</button><button v-if="f.url" class="btn petit" @click="ouvrir(f)" :title="f.url">Ouvrir la formation <Icone nom="externe" :taille="14"/></button><button v-else class="btn discret petit" @click="modifierLien(f)"><Icone nom="plus" :taille="14"/> Ajouter le lien</button></div>
        </div>
      </div>
    </div>

    <div v-else-if="onglet === 'parcours'" class="grille g-accueil">
      <div class="carte">
        <div class="carte-titre"><h3>Suite du parcours principal</h3><span class="petit doux">{{ aFaire.length }} chapitre(s) · {{ fmt.duree(aFaire.reduce((s, c) => s + c.dureeMin, 0)) }}</span></div>
        <table class="tableau" v-if="aFaire.length"><tbody>
          <tr v-for="(c, i) in aFaire.slice(0, 40)" :key="c.chapitreId"><td class="doux chiffre" style="width:32px">{{ i + 1 }}</td><td><div :class="{gras: i === 0}">{{ c.titre }}</div><div class="petit doux">{{ c.formation }}</div></td><td class="num petit">{{ fmt.duree(c.dureeMin) }}</td><td><span class="badge" :class="c.statut === 'en_cours' ? 'info' : ''">{{ LIBELLES_STATUT[c.statut] }}</span></td>
            <td class="droite"><button class="btn discret petit" title="Commencer ce chapitre" @click="demarrerSession({ chapitreId: c.chapitreId })"><Icone nom="lecture" :taille="15"/></button></td></tr>
        </tbody></table>
        <div v-else class="vide">Parcours principal terminé. Bravo pour la persévérance.</div>
      </div>
      <div class="carte">
        <h3>Proposer un parcours</h3>
        <p class="petit doux">NeuroDrive choisit la formation principale (la plus couvrante) et classe les autres en compléments (laboratoires, examens blancs) ou en réserve.</p>
        <label class="champ"><span>Certification</span><input type="text" v-model="certification"></label>
        <button class="btn" @click="proposer">Proposer</button>
        <div v-if="proposition" style="margin-top:14px">
          <ul class="liste petit"><li v-for="p in proposition.proposition" :key="p.formationId"><div class="ligne entre"><span class="gras">{{ p.titre }}</span><span class="badge" :class="p.role === 'principal' ? 'marine' : p.role === 'complement' ? 'info' : ''">{{ LIBELLES_ROLE[p.role] }}</span></div><div class="doux">{{ p.raison }}</div></li></ul>
          <div class="ligne" style="justify-content:flex-end"><button class="btn" @click="proposition = null">Ignorer</button><button class="btn principal" @click="appliquer">Appliquer</button></div>
        </div>
      </div>
    </div>

    <div v-else>
      <div class="bandeau-info" style="margin-bottom:14px">Les contenus qui traitent le même service sont regroupés : la référence suffit, les autres sont facultatifs (≈ {{ fmt.duree(totalEconomisable) }} évitables). Les laboratoires et quiz restent complémentaires.</div>
      <div v-if="!redondances.length" class="carte vide">Aucune redondance détectée : renseignez les services couverts par chaque chapitre.</div>
      <div class="grille g2">
        <div v-for="r in redondances" :key="r.service" class="carte" style="margin:0">
          <div class="carte-titre"><h3>{{ r.nom }}</h3><span v-if="r.minutesEconomisables" class="badge info">{{ fmt.duree(r.minutesEconomisables) }} évitables</span></div>
          <div class="petit"><span class="badge ok">Référence</span> {{ r.reference.chapitre }} <span class="doux">— {{ r.reference.formateur || r.reference.formation }}</span></div>
          <div v-for="x in r.facultatifs" :key="x.chapitreId" class="petit" style="margin-top:4px"><span class="badge">Facultatif</span> {{ x.chapitre }} <span class="doux">— {{ x.formateur || x.formation }} · {{ fmt.duree(x.dureeMin) }}</span></div>
          <div v-for="x in r.complementaires" :key="x.chapitreId" class="petit" style="margin-top:4px"><span class="badge info">Complément</span> {{ x.chapitre }} <span class="doux">— {{ x.formateur || x.formation }}</span></div>
        </div>
      </div>
    </div>
  </div>`,
};

/* ------------------------------------------------------------ Détail */
export const VueFormation = {
  components: { Icone, Jauge },
  props: { id: String },
  setup(props) {
    const f = ref(null);
    const charger = async () => { f.value = await get(`/api/formations/${props.id}`).catch(() => null); };
    onMounted(charger);
    watch(() => [etat.version, props.id], charger);
    const chapitres = computed(() => (f.value ? f.value.chapitres.slice().sort((a, b) => a.ordre - b.ordre) : []));
    const reprise = computed(() => (f.value && f.value.reprise ? chapitres.value.find((c) => c.id === f.value.reprise.chapitreId) : null));
    const typeLibelle = (t) => ((etat.general && etat.general.referentiels.typesChapitre[t]) || {}).libelle || t;

    async function modifier() {
      const v = await demander({ titre: 'Modifier la formation', champs: champsFormation(f.value), bouton: 'Enregistrer', large: true });
      if (v && await agir(() => put(`/api/formations/${f.value.id}`, versFormation(v)), 'Formation enregistrée.')) charger();
    }
    async function supprimer() {
      if (await confirmer(`Supprimer « ${f.value.titre} » et ses chapitres ? Les sessions passées restent dans l’historique.`, 'Supprimer la formation', 'Supprimer')
        && await agir(() => del(`/api/formations/${f.value.id}`), 'Formation supprimée.')) aller('/formations');
    }
    async function ajouterChapitre() {
      const v = await demander({ titre: 'Nouveau chapitre', champs: champsChapitre(), bouton: 'Ajouter', large: true });
      if (v && await agir(() => post(`/api/formations/${f.value.id}/chapitres`, v))) charger();
    }
    async function modifierChapitre(c) {
      const v = await demander({ titre: 'Modifier le chapitre', champs: [...champsChapitre(c), { cle: 'statut', libelle: 'Statut', type: 'select', valeur: c.statut, options: Object.entries(LIBELLES_STATUT).map(([valeur, libelle]) => ({ valeur, libelle })) }], bouton: 'Enregistrer', large: true });
      if (v && await agir(() => put(`/api/formations/${f.value.id}/chapitres/${c.id}`, v))) charger();
    }
    async function supprimerChapitre(c) {
      if (await confirmer(`Supprimer le chapitre « ${c.titre} » ?`, 'Supprimer', 'Supprimer') && await agir(() => del(`/api/formations/${f.value.id}/chapitres/${c.id}`))) charger();
    }
    async function statut(c) {
      const suivant = { a_faire: 'en_cours', en_cours: 'termine', termine: 'a_faire', ignore: 'a_faire' }[c.statut];
      if (await agir(() => post(`/api/formations/${f.value.id}/chapitres/${c.id}/statut`, { statut: suivant }))) charger();
    }
    async function ignorer(c) {
      if (await agir(() => post(`/api/formations/${f.value.id}/chapitres/${c.id}/statut`, { statut: c.statut === 'ignore' ? 'a_faire' : 'ignore' }))) charger();
    }
    async function deplacer(c, sens) { if (await agir(() => post(`/api/formations/${f.value.id}/chapitres/${c.id}/deplacer`, { sens }))) charger(); }
    async function noterReprise() {
      const c = reprise.value;
      const v = await demander({ titre: 'Point de reprise', champs: [
        { cle: 'chapitreId', libelle: 'Chapitre', type: 'select', valeur: c ? c.id : (chapitres.value.find((x) => x.statut !== 'termine') || {}).id, options: chapitres.value.map((x) => ({ valeur: x.id, libelle: x.titre })) },
        { cle: 'positionSec', libelle: 'Position (mm:ss)', valeur: c && c.positionSec ? fmt.position(c.positionSec) : '' },
        { cle: 'note', libelle: 'Note', type: 'textarea', lignes: 2, valeur: f.value.reprise ? f.value.reprise.note : '' },
      ], bouton: 'Enregistrer' });
      if (v && await agir(() => post(`/api/formations/${f.value.id}/chapitres/${v.chapitreId}/reprise`, v), 'Point de reprise enregistré.')) charger();
    }
    const ouvrir = () => agir(() => post(`/api/formations/${f.value.id}/ouvrir`));
    const modifierLien = async () => { if (await demanderLien(f.value)) charger(); };
    return { modifierLien, urlCourte, f, chapitres, reprise, typeLibelle, modifier, supprimer, ajouterChapitre, modifierChapitre, supprimerChapitre, statut, ignorer, deplacer, noterReprise, ouvrir, fmt, aller, LIBELLES_ROLE, LIBELLES_STATUT, demarrerSession };
  },
  template: `
  <div v-if="!f" class="vide">Chargement…</div>
  <div v-else>
    <a href="#/formations" class="petit">← Formations</a>
    <div class="ligne entre" style="margin:6px 0 14px">
      <div><h1 style="margin:0">{{ f.titre }}</h1><div class="doux">{{ f.formateur }}<template v-if="f.plateforme"> · {{ f.plateforme }}</template><template v-if="f.certification"> · {{ f.certification }}</template></div>
        <div class="petit lien-formation">
          <template v-if="f.url"><a href="#" @click.prevent="ouvrir" :title="f.url">{{ urlCourte(f.url) }}</a><a href="#" class="doux" @click.prevent="modifierLien">modifier le lien</a></template>
          <a v-else href="#" @click.prevent="modifierLien">+ Ajouter le lien (URL) de la formation</a>
        </div></div>
      <div class="ligne"><span class="badge" :class="f.role === 'principal' ? 'marine' : 'info'">{{ LIBELLES_ROLE[f.role] }}</span><button v-if="f.url" class="btn petit" @click="ouvrir">Ouvrir la formation <Icone nom="externe" :taille="14"/></button><button class="btn petit" @click="modifier"><Icone nom="crayon" :taille="15"/> Modifier</button><button class="btn petit danger" @click="supprimer"><Icone nom="poubelle" :taille="15"/></button></div>
    </div>
    <div class="grille g3" style="margin-bottom:16px">
      <div class="tuile"><div class="valeur">{{ f.stats.progression }} %</div><div class="libelle">{{ f.stats.termines }} / {{ f.stats.chapitres }} chapitres terminés</div><Jauge :valeur="f.stats.progression" fine style="margin-top:8px"/></div>
      <div class="tuile"><div class="valeur">{{ fmt.duree(f.stats.minutesTotal - f.stats.minutesFaites) }}</div><div class="libelle">restantes sur {{ fmt.duree(f.stats.minutesTotal) }}</div></div>
      <div class="tuile">
        <div class="libelle">Point de reprise</div>
        <div v-if="reprise" class="gras">{{ reprise.titre }}<span v-if="f.reprise.positionSec" class="chiffre"> · {{ fmt.position(f.reprise.positionSec) }}</span></div><div v-else class="doux">Aucun</div>
        <div v-if="f.reprise && f.reprise.note" class="petit doux">{{ f.reprise.note }}</div>
        <div class="ligne" style="margin-top:6px"><button v-if="reprise" class="btn principal petit" @click="demarrerSession({ chapitreId: reprise.id })"><Icone nom="lecture" :taille="14"/> Reprendre</button><button class="btn discret petit" @click="noterReprise">Modifier</button></div>
      </div>
    </div>
    <div class="carte">
      <div class="carte-titre"><h3>Chapitres</h3><button class="btn petit" @click="ajouterChapitre"><Icone nom="plus" :taille="15"/> Ajouter un chapitre</button></div>
      <table class="tableau" v-if="chapitres.length">
        <thead><tr><th style="width:36px"></th><th>Chapitre</th><th>Type</th><th class="num">Durée</th><th>Services</th><th></th></tr></thead>
        <tbody>
          <tr v-for="(c, i) in chapitres" :key="c.id" :class="c.statut">
            <td><button class="chapitre-statut" :class="c.statut" :title="LIBELLES_STATUT[c.statut] + ' — cliquer pour changer'" :aria-label="'Statut : ' + LIBELLES_STATUT[c.statut]" @click="statut(c)"><template v-if="c.statut === 'termine'">✓</template></button></td>
            <td class="titre-chapitre"><div>{{ c.titre }}</div><div class="petit doux"><template v-if="c.positionSec && c.statut !== 'termine'">Arrêt à {{ fmt.position(c.positionSec) }} · </template><template v-if="c.score !== undefined && c.score !== null">Score {{ c.score }} % · </template><template v-if="c.fichierVideo">Vidéo locale · </template>{{ LIBELLES_STATUT[c.statut] }}</div></td>
            <td class="petit">{{ typeLibelle(c.type) }}</td>
            <td class="num petit">{{ fmt.duree(c.dureeMin) }}</td>
            <td class="petit doux">{{ (c.services || []).join(', ') }}</td>
            <td class="droite nowrap">
              <button class="btn discret petit" title="Commencer ce chapitre" aria-label="Commencer ce chapitre" @click="demarrerSession({ chapitreId: c.id })"><Icone nom="lecture" :taille="15"/></button>
              <button class="btn discret petit" title="Monter" aria-label="Monter" :disabled="i === 0" @click="deplacer(c, 'haut')"><Icone nom="haut" :taille="15"/></button>
              <button class="btn discret petit" title="Descendre" aria-label="Descendre" :disabled="i === chapitres.length - 1" @click="deplacer(c, 'bas')"><Icone nom="bas" :taille="15"/></button>
              <button class="btn discret petit" title="Modifier" aria-label="Modifier" @click="modifierChapitre(c)"><Icone nom="crayon" :taille="15"/></button>
              <button class="btn discret petit" :title="c.statut === 'ignore' ? 'Ne plus ignorer' : 'Ignorer (redondant)'" @click="ignorer(c)">{{ c.statut === 'ignore' ? '↺' : '⊘' }}</button>
              <button class="btn discret petit" title="Supprimer" aria-label="Supprimer" @click="supprimerChapitre(c)"><Icone nom="poubelle" :taille="15"/></button>
            </td>
          </tr>
        </tbody>
      </table>
      <div v-else class="vide">Aucun chapitre. Ajoutez-les dans l’ordre du cours.</div>
    </div>
  </div>`,
};
