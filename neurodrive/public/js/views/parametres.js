// Paramètres : profil, coach et assistant IA (consentement), messages flottants, anti-abandon, Pomodoro,
// points, automatisation Windows, dictée, démarrage automatique, données (export, import, suppression).
import { ref, computed, onMounted, watch } from '../vendor/vue.esm-browser.prod.js';
import { get, post, put, agir, demander, confirmer, telecharger, toast, etat, fmt, aujourdhui, rafraichirEtat, recharger, aller } from '../lib.js';
import { Icone } from '../composants.js';

const SECTIONS = [
  { cle: 'profil', libelle: 'Profil et accueil' },
  { cle: 'coach', libelle: 'Coach et assistant IA' },
  { cle: 'rappels', libelle: 'Messages flottants' },
  { cle: 'antiAbandon', libelle: 'Interruptions' },
  { cle: 'pomodoro', libelle: 'Durées des sessions' },
  { cle: 'points', libelle: 'Points' },
  { cle: 'automatisation', libelle: 'Automatisation Windows' },
  { cle: 'dictee', libelle: 'Dictée' },
  { cle: 'windows', libelle: 'Démarrage' },
  { cle: 'donnees', libelle: 'Données et confidentialité' },
];
const clone = (x) => JSON.parse(JSON.stringify(x));

export const VueParametres = {
  components: { Icone },
  setup() {
    const section = ref(SECTIONS.some((s) => s.cle === etat.route.query.section) ? etat.route.query.section : 'profil');
    const p = ref(null);
    const f = ref(null); // copie modifiable
    const diag = ref(null);
    const enCours = ref(false);
    const cleIA = ref('');
    const vlcMdp = ref('');
    const general = computed(() => etat.general || {});

    async function charger() {
      const r = await agir(() => get('/api/parametres'));
      if (!r) return;
      p.value = r;
      f.value = clone(r);
      f.value.rappels.distraction.applicationsTexte = r.rappels.distraction.applications.join(', ');
      f.value.rappels.distraction.motsClesTexte = r.rappels.distraction.motsCles.join(', ');
      f.value.antiAbandon.seuilsTexte = r.antiAbandon.seuils.join(', ');
      cleIA.value = '';
      vlcMdp.value = '';
    }
    onMounted(charger);
    watch(() => etat.version, charger);
    function choisir(s) {
      section.value = s;
      history.replaceState(null, '', `#/parametres?section=${s}`);
      if (s === 'automatisation' && !diag.value) diagnostiquer();
    }
    onMounted(() => { if (section.value === 'automatisation') diagnostiquer(); });

    async function enregistrer(sec, corps, message = 'Paramètres enregistrés.') {
      enCours.value = true;
      const r = await agir(() => put(`/api/parametres/${sec}`, corps), message);
      enCours.value = false;
      if (r) await charger();
      return r;
    }
    const x = () => f.value;
    const sauver = {
      profil: async () => {
        await enregistrer('profil', { prenom: x().profil.prenom });
        await enregistrer('accueil', { evaluationAuDemarrage: x().accueil.evaluationAuDemarrage });
      },
      coach: () => {
        const ia = { consentement: x().coach.ia.consentement, active: x().coach.ia.active && x().coach.ia.consentement, modele: x().coach.ia.modele };
        if (cleIA.value.trim()) ia.cle = cleIA.value.trim();
        etat.voix = !!x().coach.voix;
        return enregistrer('coach', { mode: x().coach.mode, voix: x().coach.voix, ia });
      },
      rappels: () => {
        const r = x().rappels;
        return enregistrer('rappels', {
          actifs: r.actifs, sessionPrevue: r.sessionPrevue, inactivite: r.inactivite, intervalleMin: r.intervalleMin, maxParJour: r.maxParJour,
          silence: r.silence, reportMin: r.reportMin, dureeAffichageSec: r.dureeAffichageSec,
          distraction: { consentement: r.distraction.consentement, active: r.distraction.active && r.distraction.consentement, titres: r.distraction.titres, applications: r.distraction.applicationsTexte, motsCles: r.distraction.motsClesTexte },
        });
      },
      antiAbandon: () => enregistrer('antiAbandon', { actif: x().antiAbandon.actif, seuils: x().antiAbandon.seuilsTexte }),
      pomodoro: () => enregistrer('pomodoro', x().pomodoro),
      points: () => enregistrer('points', { actifs: x().points.actifs, bareme: x().points.bareme }),
      automatisation: async () => {
        const a = x().automatisation;
        const vlcHttp = { ...a.vlcHttp };
        delete vlcHttp.motDePasseEnregistre;
        vlcHttp.motDePasse = vlcMdp.value;
        await enregistrer('automatisation', { modeManuel: a.modeManuel, pauseAutresVlc: a.pauseAutresVlc, vlcChemin: a.vlcChemin, onenoteDefaut: a.onenoteDefaut, vlcHttp, bureau: a.bureau });
        diagnostiquer();
      },
      dictee: () => enregistrer('dictee', { moteur: x().dictee.moteur, consentementEnLigne: x().dictee.consentementEnLigne }),
    };

    async function effacerCle() {
      if (await confirmer('Effacer la clé API enregistrée ? L’assistant IA sera inutilisable jusqu’à la saisie d’une nouvelle clé.', 'Clé API', 'Effacer')) {
        await enregistrer('coach', { ia: { effacerCle: true, active: false } }, 'Clé effacée.');
      }
    }
    async function retirerConsentementIA() {
      await enregistrer('coach', { ia: { consentement: false, active: false } }, 'Consentement retiré : plus aucune donnée n’est envoyée à l’assistant IA.');
    }
    async function testerMessage() {
      await agir(() => post('/api/messages/tester'), 'Message de test envoyé.');
    }
    async function suspendre(minutes) {
      const r = await agir(() => post('/api/messages/suspendre', { minutes }), minutes ? `Messages suspendus ${minutes >= 60 ? `${minutes / 60} h` : `${minutes} min`}.` : 'Messages réactivés.');
      if (r) charger();
    }
    async function diagnostiquer() { diag.value = await agir(() => get('/api/automatisation/diagnostic')); }
    async function testerBureau() {
      const r = await agir(() => post('/api/automatisation/bureau', { numero: 2, nom: 'Formation' }));
      if (r) toast(r.ok ? `Bureau virtuel : ${r.detail || 'basculé'}` : `Bureau virtuel : ${r.detail || 'échec'}`, r.ok ? 'succes' : 'info', 6000);
    }
    async function testerVideos() {
      const r = await agir(() => post('/api/automatisation/pauser-videos'));
      if (r) toast(`${r.etape.detail}${r.etape.consigne ? ` ${r.etape.consigne}` : ''}`, 'info', 7000);
    }
    async function demarrageAuto(v) {
      const r = await enregistrer('windows', { demarrageAuto: v }, null);
      if (r && r.resultat) toast(r.resultat.ok ? (v ? 'NeuroDrive démarrera avec Windows (en arrière-plan).' : 'Démarrage automatique désactivé.') : (r.resultat.detail || 'Modification impossible.'), r.resultat.ok ? 'succes' : 'erreur', 6000);
    }

    /* ---------------------------------------------------------------- données */
    async function exporter() {
      const d = await agir(() => get('/api/donnees/export'));
      if (d) telecharger(`neurodrive-export-${aujourdhui()}.json`, JSON.stringify(d, null, 2));
    }
    async function importer(e) {
      const fichier = e.target.files[0];
      e.target.value = '';
      if (!fichier) return;
      let contenu;
      try { contenu = JSON.parse(await fichier.text()); } catch { toast('Ce fichier n’est pas un export NeuroDrive valide.', 'erreur'); return; }
      const r = contenu.resume ? Object.entries(contenu.resume).map(([k, v]) => `${k} : ${v}`).join(', ') : '';
      if (!(await confirmer(`Remplacer toutes les données actuelles par celles de ce fichier (export du ${fmt.date(contenu.exporteLe)}) ?\n\n${r}\n\nPensez à exporter les données actuelles avant si besoin.`, 'Importer des données', 'Remplacer mes données'))) return;
      const res = await agir(() => post('/api/donnees/import', contenu), 'Données importées.');
      if (res) { await rafraichirEtat(); recharger(); charger(); }
    }
    async function reinitialiser(mode) {
      const libelles = { exemple: 'le catalogue d’exemple (formations AWS, sans historique)', demo: 'les données de démonstration (5 semaines d’historique fictif)', vierge: 'un espace vierge' };
      if (!(await confirmer(`Remplacer vos données par ${libelles[mode]} ? Vos paramètres sont conservés. Exportez d’abord vos données si vous voulez les garder.`, 'Réinitialiser', 'Réinitialiser'))) return;
      const r = await agir(() => post('/api/donnees/reinitialiser', { mode }), 'Données réinitialisées.');
      if (r) { await rafraichirEtat(); recharger(); aller('/'); }
    }
    async function supprimerTout() {
      const v = await demander({
        titre: 'Supprimer toutes mes données',
        message: 'Toutes vos données (objectifs, sessions, journal, cartes, paramètres, clé API) seront définitivement effacées de ce poste, sauvegardes comprises. Cette action est irréversible.',
        champs: [{ cle: 'confirmation', libelle: 'Tapez SUPPRIMER pour confirmer', requis: true }],
        bouton: 'Supprimer définitivement', danger: true,
      });
      if (!v) return;
      if (v.confirmation !== 'SUPPRIMER') { toast('Suppression annulée : le mot de confirmation ne correspond pas.', 'info'); return; }
      const r = await agir(() => post('/api/donnees/supprimer', { confirmation: 'SUPPRIMER' }), 'Toutes les données ont été supprimées.');
      if (r) { await rafraichirEtat(); recharger(); aller('/'); }
    }

    const modesFocus = computed(() => (p.value ? p.value.referentiels.modesFocus : {}));
    const stockage = computed(() => general.value.stockage || {});
    const LIB_PROTECTION = { dpapi: 'clé protégée par Windows (DPAPI, liée à votre session)', locale: 'clé locale (DPAPI indisponible)' };

    return {
      SECTIONS, section, choisir, p, f, enCours, sauver, cleIA, vlcMdp, effacerCle, retirerConsentementIA, testerMessage, suspendre,
      diag, diagnostiquer, testerBureau, testerVideos, demarrageAuto, exporter, importer, reinitialiser, supprimerTout, modesFocus, stockage, general, fmt, LIB_PROTECTION,
    };
  },
  template: `
  <div>
    <h1>Paramètres</h1>
    <div v-if="!f" class="vide">Chargement…</div>
    <div v-else class="parametres">
      <nav class="parametres-menu" aria-label="Sections des paramètres">
        <button v-for="s in SECTIONS" :key="s.cle" :class="{actif: section === s.cle}" @click="choisir(s.cle)">{{ s.libelle }}</button>
      </nav>

      <div class="parametres-corps">
        <!-- ========================================================= Profil -->
        <div v-if="section === 'profil'" class="carte">
          <h2>Profil et accueil</h2>
          <label class="champ"><span>Prénom (utilisé par le coach)</span><input type="text" v-model="f.profil.prenom" maxlength="40" style="max-width:320px"></label>
          <label class="case"><input type="checkbox" v-model="f.accueil.evaluationAuDemarrage"><span>Proposer l’évaluation « Comment vous sentez-vous ? » avant de commencer<div class="aide">Toujours facultative : un bouton permet de la passer et de démarrer directement.</div></span></label>
          <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.profil">Enregistrer</button></div>
        </div>

        <!-- ========================================================= Coach -->
        <div v-else-if="section === 'coach'" class="pile">
          <div class="carte">
            <h2>Coach</h2>
            <label class="champ"><span>Ton des messages</span>
              <select v-model="f.coach.mode" style="max-width:320px"><option v-for="(l, k) in p.referentiels.modesCoach" :key="k" :value="k">{{ l }}</option></select>
            </label>
            <label class="case"><input type="checkbox" v-model="f.coach.voix"><span>Lire les messages à voix haute<div class="aide">Utilise une voix française installée sur ce poste, sans envoi en ligne.</div></span></label>
            <p class="petit doux">Le coach encourage et propose ; il ne pose aucun diagnostic médical ou psychologique.</p>
            <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.coach">Enregistrer</button></div>
          </div>
          <div class="carte">
            <h2>Assistant IA (facultatif)</h2>
            <p class="doux">Sans assistant IA, NeuroDrive fonctionne entièrement hors ligne avec ses messages intégrés. L’assistant IA (Claude, d’Anthropic) peut personnaliser les messages et expliquer des notions.</p>
            <div class="bandeau-info attention petit" style="margin-bottom:12px">
              Si vous l’activez, chaque demande envoie à l’API d’Anthropic uniquement : le type de message (démarrage, fin de session, reprise…), le titre de votre objectif principal, la prochaine activité et sa durée, le nombre de minutes ou de jours concernés, et pour une explication le nom du service. Jamais votre prénom, vos notes de journal, vos rappels, vos évaluations ni votre historique.
            </div>
            <label class="case"><input type="checkbox" v-model="f.coach.ia.consentement"><span>J’accepte l’envoi de ces données à l’assistant IA lorsque je l’utilise</span></label>
            <label class="case"><input type="checkbox" v-model="f.coach.ia.active" :disabled="!f.coach.ia.consentement"><span>Activer l’assistant IA</span></label>
            <div class="grille g2" style="margin-top:8px">
              <label class="champ"><span>Clé API Anthropic</span>
                <input type="password" v-model="cleIA" autocomplete="off" :placeholder="p.coach.ia.cleEnregistree ? 'Clé enregistrée (masquée) — saisir pour remplacer' : 'sk-ant-…'">
                <div class="aide">Stockée chiffrée sur ce poste, jamais affichée ni exportée.</div>
              </label>
              <label class="champ"><span>Modèle</span>
                <select v-model="f.coach.ia.modele"><option v-for="m in p.referentiels.modelesIA" :key="m.id" :value="m.id">{{ m.libelle }}</option></select>
              </label>
            </div>
            <div v-if="!p.referentiels.iaDisponible" class="petit doux">Le module de connexion à l’IA n’est pas présent dans cette installation : les messages intégrés sont utilisés.</div>
            <div class="ligne entre" style="margin-top:8px">
              <div class="ligne">
                <button v-if="p.coach.ia.cleEnregistree" class="btn petit danger" @click="effacerCle">Effacer la clé</button>
                <button v-if="p.coach.ia.consentement" class="btn petit" @click="retirerConsentementIA">Retirer mon consentement</button>
              </div>
              <button class="btn principal" :disabled="enCours" @click="sauver.coach">Enregistrer</button>
            </div>
          </div>
        </div>

        <!-- ========================================================= Rappels -->
        <div v-else-if="section === 'rappels'" class="pile">
          <div class="carte">
            <h2>Messages flottants</h2>
            <p class="doux">Petites fenêtres en bas à droite de l’écran, avec trois choix : Commencer 5 minutes, Reporter, Ignorer. Elles ne prennent jamais le focus.</p>
            <div v-if="general.autorisation && !general.autorisation.actif" class="bandeau-info attention petit" style="margin-bottom:10px">{{ general.autorisation.raison }}</div>
            <label class="case"><input type="checkbox" v-model="f.rappels.actifs"><span class="gras">Afficher des messages flottants</span></label>
            <fieldset :disabled="!f.rappels.actifs" style="border:0; padding:0; margin:0">
              <label class="case"><input type="checkbox" v-model="f.rappels.sessionPrevue"><span>À l’heure d’une séance prévue au planning</span></label>
              <label class="case"><input type="checkbox" v-model="f.rappels.inactivite.active"><span>Si aucune séance n’a été faite dans la plage horaire
                <span class="ligne" style="margin-top:4px; gap:6px"><input type="time" v-model="f.rappels.inactivite.debut" style="width:110px"> – <input type="time" v-model="f.rappels.inactivite.fin" style="width:110px"></span></span></label>
              <div class="grille g2" style="margin-top:8px">
                <label class="champ"><span>Horaires silencieux : de</span><input type="time" v-model="f.rappels.silence.debut"></label>
                <label class="champ"><span>à</span><input type="time" v-model="f.rappels.silence.fin"></label>
                <label class="champ"><span>Intervalle minimal entre deux messages (min)</span><input type="number" min="5" max="600" v-model.number="f.rappels.intervalleMin"></label>
                <label class="champ"><span>Nombre maximal par jour</span><input type="number" min="0" max="30" v-model.number="f.rappels.maxParJour"></label>
                <label class="champ"><span>« Reporter » repousse de (min)</span><input type="number" min="5" max="240" v-model.number="f.rappels.reportMin"></label>
                <label class="champ"><span>Durée d’affichage (secondes)</span><input type="number" min="10" max="600" v-model.number="f.rappels.dureeAffichageSec"></label>
              </div>
            </fieldset>
            <div class="ligne entre">
              <div class="ligne">
                <button class="btn petit" @click="testerMessage">Afficher un message de test</button>
                <template v-if="p.rappels.suspenduJusqu && new Date(p.rappels.suspenduJusqu) > new Date()"><span class="petit doux">Suspendus jusqu’à {{ fmt.heure(p.rappels.suspenduJusqu) }}</span><button class="btn petit" @click="suspendre(0)">Réactiver</button></template>
                <template v-else><button class="btn petit" @click="suspendre(60)">Suspendre 1 h</button><button class="btn petit" @click="suspendre(240)">Suspendre 4 h</button></template>
              </div>
              <button class="btn principal" :disabled="enCours" @click="sauver.rappels">Enregistrer</button>
            </div>
          </div>
          <div class="carte">
            <h2>Détection des distractions (facultatif)</h2>
            <p class="doux">Avec votre accord, NeuroDrive regarde le nom de l’application au premier plan (par exemple un jeu ou un site vidéo) pour proposer, au plus une fois par intervalle, de revenir à la formation. Rien n’est enregistré : seule une association « distraction détectée → message » est comptée.</p>
            <label class="case"><input type="checkbox" v-model="f.rappels.distraction.consentement"><span>J’autorise NeuroDrive à observer l’application au premier plan sur ce poste</span></label>
            <fieldset :disabled="!f.rappels.distraction.consentement" style="border:0; padding:0; margin:0">
              <label class="case"><input type="checkbox" v-model="f.rappels.distraction.active"><span>Activer la détection</span></label>
              <label class="champ"><span>Applications considérées comme distrayantes (noms de processus)</span><textarea v-model="f.rappels.distraction.applicationsTexte" rows="2"></textarea></label>
              <label class="case"><input type="checkbox" v-model="f.rappels.distraction.titres"><span>Lire aussi le titre de la fenêtre (pour reconnaître un site dans le navigateur)</span></label>
              <label class="champ" v-if="f.rappels.distraction.titres"><span>Mots-clés recherchés dans le titre</span><input type="text" v-model="f.rappels.distraction.motsClesTexte"></label>
            </fieldset>
            <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.rappels">Enregistrer</button></div>
          </div>
        </div>

        <!-- ========================================================= Anti-abandon -->
        <div v-else-if="section === 'antiAbandon'" class="carte">
          <h2>Interruptions</h2>
          <p class="doux">Après quelques jours sans session, NeuroDrive propose une reprise très courte, sans reproche ni rattrapage. Ces messages sont suspendus pendant les pauses choisies.</p>
          <label class="case"><input type="checkbox" v-model="f.antiAbandon.actif"><span>Proposer une reprise après une interruption</span></label>
          <label class="champ"><span>Seuils (jours sans session)</span><input type="text" v-model="f.antiAbandon.seuilsTexte" style="max-width:320px" :disabled="!f.antiAbandon.actif"><div class="aide">Par défaut : 1, 2, 3, 5, 7, 14.</div></label>
          <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.antiAbandon">Enregistrer</button></div>
        </div>

        <!-- ========================================================= Pomodoro -->
        <div v-else-if="section === 'pomodoro'" class="carte">
          <h2>Durées des sessions</h2>
          <table class="tableau">
            <thead><tr><th>Mode</th><th class="num">Travail (min)</th><th class="num">Pause (min)</th></tr></thead>
            <tbody>
              <tr v-for="(m, k) in modesFocus" :key="k">
                <td>{{ m.libelle }}<div class="petit doux">{{ m.description }}</div></td>
                <td class="num"><input type="number" min="1" max="240" v-model.number="f.pomodoro[k].travail" style="width:80px"></td>
                <td class="num"><input type="number" min="0" max="60" v-model.number="f.pomodoro[k].pause" style="width:80px"></td>
              </tr>
            </tbody>
          </table>
          <div class="ligne" style="justify-content:flex-end; margin-top:10px"><button class="btn principal" :disabled="enCours" @click="sauver.pomodoro">Enregistrer</button></div>
        </div>

        <!-- ========================================================= Points -->
        <div v-else-if="section === 'points'" class="carte">
          <h2>Points</h2>
          <label class="case"><input type="checkbox" v-model="f.points.actifs"><span>Afficher les points<div class="aide">Désactivés, ils ne sont plus montrés ; ceux déjà gagnés sont conservés. Aucun point n’est jamais retiré.</div></span></label>
          <table class="tableau" style="margin-top:6px">
            <thead><tr><th>Action</th><th class="num">Points</th></tr></thead>
            <tbody><tr v-for="(l, k) in p.referentiels.libellesPoints" :key="k"><td>{{ l }}</td><td class="num"><input type="number" min="0" max="10000" v-model.number="f.points.bareme[k]" style="width:90px" :disabled="!f.points.actifs"></td></tr></tbody>
          </table>
          <div class="ligne" style="justify-content:flex-end; margin-top:10px"><button class="btn principal" :disabled="enCours" @click="sauver.points">Enregistrer</button></div>
        </div>

        <!-- ========================================================= Automatisation -->
        <div v-else-if="section === 'automatisation'" class="pile">
          <div class="carte">
            <h2>Préparation automatique des sessions</h2>
            <p class="doux">Au démarrage d’une session : bascule sur le bureau virtuel de la formation, ouverture des ressources, reprise de la vidéo au bon moment, mise en pause des autres vidéos VLC en lecture (celles déjà en pause le restent), ouverture de la page OneNote.</p>
            <label class="case"><input type="checkbox" v-model="f.automatisation.modeManuel"><span class="gras">Mode manuel<div class="aide">NeuroDrive n’ouvre rien et ne touche à aucune fenêtre : il affiche seulement la liste des étapes à faire vous-même.</div></span></label>
            <fieldset :disabled="f.automatisation.modeManuel" style="border:0; padding:0; margin:0">
              <label class="case"><input type="checkbox" v-model="f.automatisation.pauseAutresVlc"><span>Mettre en pause les autres vidéos VLC en cours de lecture</span></label>
              <label class="champ"><span>Chemin de VLC (vide = détection automatique)</span><input type="text" v-model="f.automatisation.vlcChemin" placeholder="C:\\Program Files\\VideoLAN\\VLC\\vlc.exe"></label>
              <label class="case"><input type="checkbox" v-model="f.automatisation.vlcHttp.actif"><span>Piloter aussi un VLC ouvert manuellement (interface web de VLC)<div class="aide">Dans VLC : Outils › Préférences › Tout afficher › Interface › Interfaces principales › cocher « Web », puis Lua › mot de passe.</div></span></label>
              <div class="grille g2" v-if="f.automatisation.vlcHttp.actif">
                <label class="champ"><span>Port</span><input type="number" min="1" max="65535" v-model.number="f.automatisation.vlcHttp.port"></label>
                <label class="champ"><span>Mot de passe Lua de VLC</span><input type="password" v-model="vlcMdp" autocomplete="off" :placeholder="p.automatisation.vlcHttp.motDePasseEnregistre ? 'Enregistré (masqué)' : ''"></label>
              </div>
              <label class="champ"><span>Page OneNote par défaut (lien onenote: ou https:)</span><input type="text" v-model="f.automatisation.onenoteDefaut" placeholder="onenote:https://…"></label>
              <label class="champ"><span>Changement de bureau virtuel</span>
                <select v-model="f.automatisation.bureau.methode" style="max-width:420px"><option value="clavier">Raccourcis clavier de Windows (Ctrl + Windows + flèches)</option><option value="commande">Commande personnalisée (outil tiers)</option></select>
              </label>
              <label class="champ" v-if="f.automatisation.bureau.methode === 'commande'"><span>Commande ({numero} et {nom} sont remplacés)</span><input type="text" v-model="f.automatisation.bureau.commande" placeholder="VirtualDesktop11.exe /Switch:{numero}"></label>
            </fieldset>
            <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.automatisation">Enregistrer</button></div>
          </div>
          <div class="carte">
            <div class="carte-titre"><h2>Diagnostic</h2><button class="btn petit" @click="diagnostiquer">Actualiser</button></div>
            <ul v-if="diag" class="etapes-auto">
              <li v-for="l in diag.lignes" :key="l.integration"><span class="statut-ico" :class="l.ok ? 'ok' : 'manuel'">{{ l.ok ? '✓' : '!' }}</span><span style="flex:1">{{ l.integration }}<div class="petit doux">{{ l.detail }}</div></span></li>
            </ul>
            <div class="ligne" style="margin-top:10px">
              <button class="btn petit" @click="testerBureau" :disabled="f.automatisation.modeManuel">Tester le bureau virtuel n° 2</button>
              <button class="btn petit" @click="testerVideos" :disabled="f.automatisation.modeManuel">Mettre en pause les vidéos en lecture</button>
            </div>
          </div>
        </div>

        <!-- ========================================================= Dictée -->
        <div v-else-if="section === 'dictee'" class="carte">
          <h2>Dictée du journal</h2>
          <label class="case"><input type="radio" value="windows" v-model="f.dictee.moteur"><span class="gras">Reconnaissance vocale de Windows (recommandé)<div class="aide">Locale et hors ligne. Nécessite la langue « Français » avec la reconnaissance vocale installée dans Windows.</div></span></label>
          <label class="case"><input type="radio" value="navigateur" v-model="f.dictee.moteur"><span class="gras">Dictée du navigateur<div class="aide">Plus précise, mais l’audio est transmis au service de reconnaissance de l’éditeur du navigateur (Microsoft ou Google).</div></span></label>
          <label class="case" v-if="f.dictee.moteur === 'navigateur'"><input type="checkbox" v-model="f.dictee.consentementEnLigne"><span>J’accepte que l’audio de mes dictées soit transmis à ce service en ligne</span></label>
          <p class="petit doux">Dans tous les cas, le micro n’est ouvert que pendant la dictée et aucun enregistrement audio n’est conservé par NeuroDrive.</p>
          <div class="ligne" style="justify-content:flex-end"><button class="btn principal" :disabled="enCours" @click="sauver.dictee">Enregistrer</button></div>
        </div>

        <!-- ========================================================= Windows -->
        <div v-else-if="section === 'windows'" class="carte">
          <h2>Démarrage</h2>
          <label class="case"><input type="checkbox" :checked="p.windows.demarrageAuto" :disabled="general.plateforme && general.plateforme.plateforme !== 'windows'" @change="demarrageAuto($event.target.checked)">
            <span>Lancer NeuroDrive à l’ouverture de session Windows<div class="aide">En arrière-plan, dans la zone de notification : nécessaire pour les messages flottants et les rappels.</div></span></label>
          <p v-if="general.plateforme && general.plateforme.plateforme !== 'windows'" class="petit doux">Disponible uniquement sous Windows.</p>
          <hr class="separateur">
          <div class="petit doux">
            <div>Version {{ general.version }}</div>
            <div>Compagnon Windows : {{ general.plateforme ? general.plateforme.detail : '—' }}</div>
          </div>
        </div>

        <!-- ========================================================= Données -->
        <div v-else-if="section === 'donnees'" class="pile">
          <div class="carte">
            <h2>Où sont mes données ?</h2>
            <ul class="liste petit">
              <li class="ligne entre"><span>Stockage</span><span class="gras">{{ stockage.mode === 'chiffre' ? 'Chiffré (AES-256-GCM)' : stockage.mode === 'clair' ? 'Non chiffré' : 'En mémoire (non conservé)' }}</span></li>
              <li v-if="stockage.protection" class="ligne entre"><span>Protection de la clé</span><span>{{ LIB_PROTECTION[stockage.protection] || stockage.protection }}</span></li>
              <li v-if="stockage.dossier" class="ligne entre" style="flex-wrap:nowrap"><span>Dossier</span><span class="petit" style="word-break:break-all; text-align:right">{{ stockage.dossier }}</span></li>
              <li v-if="stockage.derniereSauvegarde" class="ligne entre"><span>Dernier enregistrement</span><span>{{ fmt.dateHeure(stockage.derniereSauvegarde) }}</span></li>
            </ul>
            <p class="petit doux" style="margin:10px 0 0">Tout reste sur ce poste. Rien n’est envoyé en ligne, sauf si vous activez l’assistant IA ou la dictée du navigateur, chacun avec votre consentement.</p>
          </div>
          <div class="carte">
            <h2>Exporter et importer</h2>
            <p class="doux petit">L’export est un fichier JSON lisible contenant toutes vos données (la clé API n’y figure pas). Il permet une sauvegarde ou un transfert vers un autre poste.</p>
            <div class="ligne">
              <button class="btn principal" @click="exporter">Exporter mes données</button>
              <label class="btn">Importer un export…<input type="file" accept=".json,application/json" class="cache" @change="importer"></label>
            </div>
          </div>
          <div class="carte">
            <h2>Réinitialiser</h2>
            <div class="ligne">
              <button class="btn" @click="reinitialiser('exemple')">Catalogue d’exemple</button>
              <button class="btn" @click="reinitialiser('demo')">Données de démonstration</button>
              <button class="btn" @click="reinitialiser('vierge')">Espace vierge</button>
            </div>
          </div>
          <div class="carte" style="border-color:#f0c8c3">
            <h2>Supprimer toutes mes données</h2>
            <p class="doux petit">Efface définitivement les données, les sauvegardes et la clé de chiffrement de ce poste.</p>
            <button class="btn danger" @click="supprimerTout">Supprimer toutes mes données…</button>
          </div>
        </div>
      </div>
    </div>
  </div>`,
};
