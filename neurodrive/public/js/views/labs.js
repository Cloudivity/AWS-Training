// Labs : laboratoires pratiques, suivis à part des formations (lien, plateforme, durée, services,
// environnement, nettoyage), lancés dans une session Focus comme un chapitre.
import { ref, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, del, agir, aller, etat, fmt, demander, confirmer, toast, LIBELLES_STATUT } from '../lib.js';
import { Icone, Jauge } from '../composants.js';
import { demarrerSession } from '../actions.js';
import { urlCourte, texteRessources, ressourcesDepuisTexte } from './formations.js';

const NIVEAUX = [{ valeur: '', libelle: '—' }, { valeur: 'debutant', libelle: 'Débutant' }, { valeur: 'intermediaire', libelle: 'Intermédiaire' }, { valeur: 'avance', libelle: 'Avancé' }];
const ENVIRONNEMENTS = [
  { valeur: '', libelle: 'Non précisé' },
  { valeur: 'sandbox', libelle: 'Bac à sable fourni par la plateforme' },
  { valeur: 'compte', libelle: 'Mon compte AWS (ressources facturables)' },
  { valeur: 'local', libelle: 'Sur mon poste (sans compte AWS)' },
];
const ENV_COURT = { sandbox: 'Bac à sable', compte: 'Mon compte AWS', local: 'Sur mon poste' };
const FILTRES = [
  { id: 'tous', libelle: 'Tous' },
  { id: 'a_faire', libelle: 'À faire' },
  { id: 'en_cours', libelle: 'En cours' },
  { id: 'termine', libelle: 'Terminés' },
  { id: 'ignore', libelle: 'Ignorés' },
];

/** Mode Focus conseillé selon la durée : un long lab mérite le mode « Laboratoire » 90/15. */
export const modeConseille = (l) => ((l.dureeMin || 0) >= 75 ? 'laboratoire' : (l.dureeMin || 0) >= 40 ? 'approfondi' : 'classique');
const commencer = (l) => demarrerSession({ labId: l.id, mode: modeConseille(l) });
const badgeStatut = (s) => ({ en_cours: 'info', termine: 'ok', ignore: '' }[s] || '');

const champLien = (valeur = '') => ({
  cle: 'url', libelle: 'Lien (URL) du lab', valeur, indication: 'https://catalog.workshops.aws/…',
  aide: 'Page de l’énoncé (Workshop Studio, Skill Builder, Cantrill, Whizlabs…). Elle s’ouvre avec « Ouvrir le lab » et au début d’une session.',
});

function champsLab(l = {}, formations = []) {
  return [
    { cle: 'titre', libelle: 'Titre du lab', valeur: l.titre || '', requis: true, indication: 'Transit Gateway et connectivité hybride' },
    champLien(l.url || ''),
    { cle: 'plateforme', libelle: 'Plateforme', valeur: l.plateforme || '', indication: 'AWS Skill Builder, Workshop Studio, Whizlabs, Console AWS…' },
    { cle: 'formateur', libelle: 'Auteur ou formateur', valeur: l.formateur || '' },
    { cle: 'certification', libelle: 'Certification visée', valeur: l.certification || '' },
    { cle: 'dureeMin', libelle: 'Durée estimée (minutes)', type: 'number', min: 0, max: 1440, valeur: l.dureeMin !== undefined ? l.dureeMin : 60 },
    { cle: 'niveau', libelle: 'Niveau', type: 'select', valeur: l.niveau || '', options: NIVEAUX },
    { cle: 'environnement', libelle: 'Environnement', type: 'select', valeur: l.environnement || '', options: ENVIRONNEMENTS, aide: 'Dans votre propre compte AWS, NeuroDrive vous rappelle de supprimer les ressources à la fin.' },
    { cle: 'services', libelle: 'Services AWS pratiqués (séparés par des virgules)', valeur: (l.services || []).join(', '), indication: 'vpc, transit gateway, route 53', aide: 'Noms ou identifiants de la cartographie : un lab terminé fait monter la dimension « Laboratoires » de ces services.' },
    { cle: 'cout', libelle: 'Coût estimé (facultatif)', valeur: l.cout || '', indication: 'Gratuit, inclus dans l’abonnement, ≈ 1 €…' },
    { cle: 'nettoyage', libelle: 'Ressources à supprimer à la fin (facultatif)', type: 'textarea', lignes: 2, valeur: l.nettoyage || '', indication: 'Passerelle NAT, adresses IP élastiques, base RDS…' },
    { cle: 'description', libelle: 'Objectif du lab (facultatif)', type: 'textarea', lignes: 2, valeur: l.description || '', indication: 'Ce que vous allez construire ou vérifier.' },
    { cle: 'formationId', libelle: 'Formation associée (facultatif)', type: 'select', valeur: l.formationId || '', options: [{ valeur: '', libelle: 'Aucune' }, ...formations.map((f) => ({ valeur: f.id, libelle: f.titre }))] },
    { cle: 'bureauNumero', libelle: 'Bureau virtuel Windows (numéro, facultatif)', type: 'number', min: 1, max: 20, valeur: l.bureauVirtuel ? l.bureauVirtuel.numero || '' : '' },
    { cle: 'bureauNom', libelle: 'ou nom du bureau virtuel', valeur: l.bureauVirtuel ? l.bureauVirtuel.nom || '' : '' },
    { cle: 'onenote', libelle: 'Section OneNote (lien onenote: ou https://, facultatif)', valeur: l.onenote || '' },
    { cle: 'ressources', libelle: 'Ressources à ouvrir au démarrage (une par ligne : libellé | adresse ou dossier)', type: 'textarea', lignes: 3, valeur: texteRessources(l.ressources), indication: 'Console AWS | https://console.aws.amazon.com/' },
    { cle: 'notes', libelle: 'Notes', type: 'textarea', lignes: 2, valeur: l.notes || '' },
  ];
}

function versLab(v) {
  return {
    titre: v.titre, url: v.url, plateforme: v.plateforme, formateur: v.formateur, certification: v.certification,
    dureeMin: v.dureeMin, niveau: v.niveau, environnement: v.environnement, services: v.services, cout: v.cout,
    nettoyage: v.nettoyage, description: v.description, formationId: v.formationId, onenote: v.onenote, notes: v.notes,
    bureauVirtuel: { numero: v.bureauNumero, nom: v.bureauNom },
    ressources: ressourcesDepuisTexte(v.ressources),
  };
}

/**
 * Formulaire complet du lab (ajout ou modification). En cas d'erreur (lien invalide…), le formulaire
 * est reproposé avec la saisie.
 */
async function editerLab(l = null) {
  const formations = await get('/api/formations').catch(() => []);
  let saisie = l || {};
  for (;;) {
    const v = await demander({ titre: l ? 'Modifier le lab' : 'Nouveau lab', champs: champsLab(saisie, formations), bouton: l ? 'Enregistrer' : 'Ajouter', large: true });
    if (!v) return null;
    const corps = versLab(v);
    saisie = { ...saisie, ...corps, services: String(v.services || '').split(',').map((x) => x.trim()).filter(Boolean) };
    const r = await agir(() => (l ? put(`/api/labs/${l.id}`, corps) : post('/api/labs', corps)), l ? 'Lab enregistré.' : 'Lab ajouté.');
    if (r) return r;
  }
}

/** Ajoute ou modifie seulement le lien. */
async function demanderLien(l) {
  let valeur = l.url || '';
  for (;;) {
    const v = await demander({ titre: l.url ? 'Lien du lab' : 'Ajouter le lien du lab', message: l.titre, champs: [champLien(valeur)], bouton: 'Enregistrer' });
    if (!v) return false;
    valeur = v.url;
    if (await agir(() => put(`/api/labs/${l.id}`, { url: v.url }), String(v.url || '').trim() ? 'Lien enregistré.' : 'Lien retiré.')) return true;
  }
}

async function changerStatut(l, statut) {
  const r = await agir(() => post(`/api/labs/${l.id}/statut`, { statut }), statut === 'termine' ? 'Lab terminé : bravo pour la pratique !' : `Statut : ${LIBELLES_STATUT[statut]}.`);
  if (r && statut === 'termine' && r.environnement === 'compte') {
    toast(`Pensez à supprimer les ressources AWS du lab${r.nettoyage ? ` : ${r.nettoyage.split('\n')[0].trim().replace(/[.\s]*$/, '')}.` : '.'} Un rappel de vérification est programmé dans 2 heures.`, 'info', 9000);
  }
  return r;
}

/* ------------------------------------------------------------- Liste */
export const VueLabs = {
  components: { Icone, Jauge },
  setup() {
    const donnees = ref(null);
    const filtre = ref(etat.route.query.statut || 'tous');
    const charger = async () => { donnees.value = await get('/api/labs'); };
    onMounted(charger);
    watch(() => etat.version, charger);

    const labs = computed(() => (donnees.value ? donnees.value.labs : []));
    const filtres = computed(() => FILTRES.filter((f) => f.id === 'tous' || f.id !== 'ignore' || labs.value.some((l) => l.statut === 'ignore'))
      .map((f) => ({ ...f, nombre: f.id === 'tous' ? labs.value.filter((l) => l.statut !== 'ignore').length : labs.value.filter((l) => l.statut === f.id).length })));
    const visibles = computed(() => labs.value.filter((l) => (filtre.value === 'tous' ? l.statut !== 'ignore' : l.statut === filtre.value)));
    const stats = computed(() => (donnees.value ? donnees.value.statistiques : null));
    const progression = computed(() => (stats.value && stats.value.total ? Math.round((stats.value.termines / stats.value.total) * 100) : 0));

    async function ajouter() {
      const l = await editerLab();
      if (l) aller(`/labs/${l.id}`);
    }
    const ouvrir = (l) => agir(() => post(`/api/labs/${l.id}/ouvrir`));
    const modifierLien = async (l) => { if (await demanderLien(l)) charger(); };
    return { donnees, labs, filtre, filtres, visibles, stats, progression, ajouter, ouvrir, modifierLien, commencer, urlCourte, badgeStatut, fmt, aller, LIBELLES_STATUT, ENV_COURT, demarrerSession };
  },
  template: `
  <div>
    <div class="ligne entre" style="margin-bottom:14px"><h1 style="margin:0">Labs</h1><button class="btn principal" @click="ajouter"><Icone nom="plus" :taille="16"/> Ajouter un lab</button></div>
    <div v-if="!donnees" class="vide">Chargement…</div>
    <template v-else>
      <div class="grille g4" style="margin-bottom:16px">
        <div class="tuile"><div class="valeur">{{ stats.termines }} / {{ stats.total }}</div><div class="libelle">labs terminés</div><Jauge :valeur="progression" fine style="margin-top:8px"/></div>
        <div class="tuile"><div class="valeur">{{ stats.enCours }}</div><div class="libelle">en cours</div></div>
        <div class="tuile"><div class="valeur">{{ fmt.duree(stats.minutesFaites) }}</div><div class="libelle">de pratique sur {{ fmt.duree(stats.minutesTotal) }} prévues</div></div>
        <div class="tuile"><div class="valeur">{{ stats.services }}</div><div class="libelle">service(s) AWS pratiqué(s)</div></div>
      </div>

      <div class="ligne" style="margin-bottom:14px; gap:6px" role="group" aria-label="Filtrer les labs">
        <button v-for="f in filtres" :key="f.id" class="puce" :class="{actif: filtre === f.id}" :aria-pressed="filtre === f.id" @click="filtre = f.id">{{ f.libelle }} <span class="chiffre">({{ f.nombre }})</span></button>
      </div>

      <div v-if="!labs.length" class="carte vide">
        <p>Aucun lab pour l’instant.</p>
        <p class="petit">Ajoutez vos laboratoires pratiques : AWS Skill Builder, Workshop Studio, Cantrill, Whizlabs, ou un exercice dans votre compte AWS de test.</p>
        <button class="btn principal" @click="ajouter"><Icone nom="plus" :taille="16"/> Ajouter un lab</button>
      </div>
      <div v-else-if="!visibles.length" class="carte vide">Aucun lab dans cette catégorie.</div>
      <div class="grille g2">
        <div v-for="l in visibles" :key="l.id" class="carte carte-lab" style="margin:0">
          <div class="ligne entre"><span class="badge" :class="badgeStatut(l.statut)">{{ LIBELLES_STATUT[l.statut] }}</span><span class="petit doux">{{ l.plateforme }}</span></div>
          <h3 style="margin:8px 0 2px"><a :href="'#/labs/' + l.id">{{ l.titre }}</a></h3>
          <div class="petit doux"><template v-if="l.formateur">{{ l.formateur }}</template><template v-if="l.formateur && l.certification"> · </template>{{ l.certification }}</div>
          <div class="ligne petit" style="margin-top:10px; gap:6px">
            <span class="chiffre">{{ fmt.duree(l.dureeMin) }}</span>
            <span v-if="l.niveauLibelle" class="doux">· {{ l.niveauLibelle }}</span>
            <span v-if="l.environnement" class="badge" :class="l.environnement === 'compte' ? 'attention' : 'info'" :title="l.environnementLibelle">{{ ENV_COURT[l.environnement] }}</span>
          </div>
          <div v-if="l.servicesNoms.length" class="services-lab"><span v-for="s in l.servicesNoms" :key="s.id" class="badge">{{ s.nom }}</span></div>
          <div v-if="l.statut === 'en_cours' && l.reprise && l.reprise.note" class="petit" style="margin-top:8px; color:#0b6466">Où vous en étiez : {{ l.reprise.note }}</div>
          <div class="ligne" style="margin-top:12px">
            <button v-if="l.statut !== 'termine'" class="btn principal petit" @click="commencer(l)"><Icone nom="lecture" :taille="14"/> {{ l.statut === 'en_cours' ? 'Reprendre' : 'Commencer' }}</button>
            <button v-if="l.url" class="btn petit" @click="ouvrir(l)" :title="l.url">Ouvrir le lab <Icone nom="externe" :taille="14"/></button>
            <button v-else class="btn discret petit" @click="modifierLien(l)"><Icone nom="plus" :taille="14"/> Ajouter le lien</button>
            <button class="btn discret petit" @click="aller('/labs/' + l.id)">Fiche</button>
          </div>
        </div>
      </div>

      <div v-if="donnees.desFormations.length" class="carte" style="margin-top:18px">
        <div class="carte-titre"><h3>Labs inclus dans vos formations</h3><span class="petit doux">{{ donnees.desFormations.length }} chapitre(s) de type laboratoire</span></div>
        <table class="tableau"><tbody>
          <tr v-for="c in donnees.desFormations" :key="c.chapitreId">
            <td><div>{{ c.titre }}</div><div class="petit doux"><a :href="'#/formations/' + c.formationId">{{ c.formation }}</a></div></td>
            <td class="num petit">{{ fmt.duree(c.dureeMin) }}</td>
            <td><span class="badge" :class="badgeStatut(c.statut)">{{ LIBELLES_STATUT[c.statut] }}</span></td>
            <td class="droite"><button v-if="c.statut !== 'termine'" class="btn discret petit" title="Commencer ce laboratoire" aria-label="Commencer ce laboratoire" @click="demarrerSession({ chapitreId: c.chapitreId, mode: c.dureeMin >= 75 ? 'laboratoire' : 'approfondi' })"><Icone nom="lecture" :taille="15"/></button></td>
          </tr>
        </tbody></table>
      </div>
    </template>
  </div>`,
};

/* ------------------------------------------------------------ Détail */
export const VueLab = {
  components: { Icone },
  props: { id: String },
  setup(props) {
    const l = ref(null);
    const introuvable = ref(false);
    const charger = async () => {
      try { l.value = await get(`/api/labs/${props.id}`); introuvable.value = false; } catch { l.value = null; introuvable.value = true; }
    };
    onMounted(charger);
    watch(() => [etat.version, props.id], charger);

    async function modifier() { if (await editerLab(l.value)) charger(); }
    async function supprimer() {
      if (await confirmer(`Supprimer le lab « ${l.value.titre} » ? Les sessions passées restent dans l’historique.`, 'Supprimer le lab', 'Supprimer')
        && await agir(() => del(`/api/labs/${l.value.id}`), 'Lab supprimé.')) aller('/labs');
    }
    async function statut(s) { if (await changerStatut(l.value, s)) charger(); }
    async function noterReprise() {
      const v = await demander({ titre: 'Où en êtes-vous ?', message: l.value.titre, champs: [{ cle: 'note', libelle: 'Note de reprise', type: 'textarea', lignes: 3, valeur: (l.value.reprise && l.value.reprise.note) || '', indication: 'Étape 4 terminée : VPC et sous-réseaux créés, reste la passerelle NAT…' }], bouton: 'Enregistrer' });
      if (v && await agir(() => post(`/api/labs/${l.value.id}/reprise`, v), 'Note enregistrée.')) charger();
    }
    const ouvrir = () => agir(() => post(`/api/labs/${l.value.id}/ouvrir`));
    const modifierLien = async () => { if (await demanderLien(l.value)) charger(); };
    const lancer = () => commencer(l.value);
    return { l, introuvable, modifier, supprimer, statut, noterReprise, ouvrir, modifierLien, lancer, urlCourte, badgeStatut, modeConseille, fmt, LIBELLES_STATUT, ENV_COURT };
  },
  template: `
  <div v-if="introuvable" class="carte vide"><h2>Lab introuvable</h2><a class="btn principal" href="#/labs">Retour aux labs</a></div>
  <div v-else-if="!l" class="vide">Chargement…</div>
  <div v-else>
    <a href="#/labs" class="petit">← Labs</a>
    <div class="ligne entre" style="margin:6px 0 14px; align-items:flex-start">
      <div><h1 style="margin:0">{{ l.titre }}</h1>
        <div class="doux"><template v-if="l.formateur">{{ l.formateur }}</template><template v-if="l.plateforme"><template v-if="l.formateur"> · </template>{{ l.plateforme }}</template><template v-if="l.certification"> · {{ l.certification }}</template></div>
        <div class="petit lien-formation">
          <template v-if="l.url"><a href="#" @click.prevent="ouvrir" :title="l.url">{{ urlCourte(l.url) }}</a><a href="#" class="doux" @click.prevent="modifierLien">modifier le lien</a></template>
          <a v-else href="#" @click.prevent="modifierLien">+ Ajouter le lien (URL) du lab</a>
        </div>
      </div>
      <div class="ligne">
        <span class="badge" :class="badgeStatut(l.statut)">{{ LIBELLES_STATUT[l.statut] }}</span>
        <button v-if="l.statut !== 'termine'" class="btn principal petit" @click="lancer"><Icone nom="lecture" :taille="14"/> {{ l.statut === 'en_cours' ? 'Reprendre' : 'Commencer' }}</button>
        <button v-if="l.url" class="btn petit" @click="ouvrir">Ouvrir le lab <Icone nom="externe" :taille="14"/></button>
        <button class="btn petit" @click="modifier"><Icone nom="crayon" :taille="15"/> Modifier</button>
        <button class="btn petit danger" title="Supprimer le lab" aria-label="Supprimer le lab" @click="supprimer"><Icone nom="poubelle" :taille="15"/></button>
      </div>
    </div>

    <div class="grille g3" style="margin-bottom:16px">
      <div class="tuile"><div class="valeur">{{ fmt.duree(l.dureeMin) }}</div><div class="libelle">durée estimée<template v-if="l.minutesPassees"> · {{ fmt.duree(l.minutesPassees) }} déjà passées</template></div>
        <div class="petit doux" style="margin-top:4px">Session conseillée : {{ modeConseille(l) === 'laboratoire' ? 'Laboratoire 90/15' : modeConseille(l) === 'approfondi' ? 'Approfondi 50/10' : 'Classique 25/5' }}</div></div>
      <div class="tuile"><div class="libelle">Niveau et environnement</div>
        <div class="gras">{{ l.niveauLibelle || 'Niveau non précisé' }}</div>
        <div class="petit" :style="l.environnement === 'compte' ? 'color:#9a6a12' : ''">{{ l.environnementLibelle || 'Environnement non précisé' }}</div>
        <div v-if="l.cout" class="petit doux">Coût : {{ l.cout }}</div></div>
      <div class="tuile"><div class="libelle">Statut</div>
        <div class="gras">{{ LIBELLES_STATUT[l.statut] }}<template v-if="l.termineLe"> le {{ fmt.date(l.termineLe) }}</template></div>
        <div class="ligne" style="margin-top:6px; gap:6px">
          <button v-if="l.statut !== 'termine'" class="btn petit" @click="statut('termine')"><Icone nom="ok" :taille="14"/> Marquer terminé</button>
          <button v-if="l.statut === 'termine' || l.statut === 'ignore'" class="btn discret petit" @click="statut('a_faire')">Remettre à faire</button>
          <button v-if="l.statut === 'a_faire'" class="btn discret petit" @click="statut('ignore')">Ignorer</button>
        </div></div>
    </div>

    <div class="grille g-accueil">
      <div class="pile">
        <div v-if="l.description" class="carte"><h3>Objectif du lab</h3><p style="white-space:pre-line; margin:0">{{ l.description }}</p></div>
        <div v-if="l.statut !== 'termine'" class="carte">
          <div class="carte-titre"><h3>Où j’en suis</h3><button class="btn discret petit" @click="noterReprise"><Icone nom="crayon" :taille="14"/> Noter</button></div>
          <p v-if="l.reprise && l.reprise.note" style="white-space:pre-line; margin:0">{{ l.reprise.note }}</p>
          <p v-else class="doux" style="margin:0">Aucune note. Au moment d’arrêter, notez l’étape atteinte pour reprendre sans tout relire.</p>
          <div v-if="l.reprise && l.reprise.date" class="petit tres-doux" style="margin-top:6px">Noté {{ fmt.relatif(l.reprise.date) }}</div>
        </div>
        <div v-if="l.nettoyage || l.environnement === 'compte'" class="carte">
          <h3>Nettoyage après le lab</h3>
          <div class="bandeau-info" :class="{attention: l.environnement === 'compte'}">
            <template v-if="l.environnement === 'compte'">Lab réalisé dans votre compte AWS : supprimez les ressources créées pour éviter des frais.</template>
            <div v-if="l.nettoyage" style="white-space:pre-line; margin-top:6px">{{ l.nettoyage }}</div>
          </div>
        </div>
        <div class="carte">
          <h3>Historique des sessions</h3>
          <ul v-if="l.sessions.length" class="liste petit">
            <li v-for="s in l.sessions" :key="s.id"><div class="ligne entre"><span class="gras">{{ fmt.dateHeure(s.debut) }}</span><span class="chiffre">{{ fmt.duree(Math.round(s.minutes)) }}</span></div>
              <div class="doux">{{ s.resultat === 'chapitre_termine' ? 'Lab terminé' : 'Session arrêtée' }}<template v-if="s.note"> · {{ s.note }}</template></div></li>
          </ul>
          <div v-else class="vide">Aucune session sur ce lab pour l’instant.</div>
        </div>
      </div>
      <div class="pile">
        <div class="carte">
          <h3>Services AWS pratiqués</h3>
          <div v-if="l.servicesNoms.length" class="services-lab" style="margin-top:0">
            <a v-for="s in l.servicesNoms" :key="s.id" class="badge" :class="{info: s.connu}" :href="s.connu ? '#/cartographie?service=' + s.id : null" :title="s.connu ? 'Voir dans la cartographie' : 'Service absent de la cartographie'">{{ s.nom }}</a>
          </div>
          <p v-else class="doux petit" style="margin:0">Aucun service renseigné.</p>
          <p class="petit tres-doux" style="margin:8px 0 0">Un lab terminé fait monter la dimension « Laboratoires » de ces services.</p>
        </div>
        <div class="carte">
          <h3>Au démarrage d’une session</h3>
          <ul class="liste petit">
            <li v-if="l.bureauVirtuel">Bureau virtuel : {{ l.bureauVirtuel.nom || ('n° ' + l.bureauVirtuel.numero) }}</li>
            <li v-if="l.url">Ouvrir le lab : <span class="doux">{{ urlCourte(l.url) }}</span></li>
            <li v-for="r in l.ressources" :key="r.id">{{ r.libelle }} <span class="doux">— {{ urlCourte(r.cible) }}</span></li>
            <li v-if="l.onenote">OneNote</li>
            <li class="doux">Autres vidéos VLC mises en pause, objectif et minuteur affichés</li>
          </ul>
        </div>
        <div v-if="l.formation" class="carte"><h3>Formation associée</h3><a :href="'#/formations/' + l.formation.id">{{ l.formation.titre }}</a></div>
        <div v-if="l.notes" class="carte"><h3>Notes</h3><p style="white-space:pre-line; margin:0">{{ l.notes }}</p></div>
      </div>
    </div>
  </div>`,
};
