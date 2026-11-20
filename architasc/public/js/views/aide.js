// Guide d'utilisation et scénarios de recette A1 à A8.
import { post, get, etat, toast } from '../lib.js';
import { Encadre } from '../components/ui.js';

const PERSONAS = [
  ['cmartin', 'Claire Martin', 'Responsable de département', 'Tableau de bord, création de projet, réaffectations, arbitrages'],
  ['tbernard', 'Thomas Bernard', 'Architecte (Citrix, Messagerie)', 'Demande de TASC Citrix, réponses aux remarques, nouvelle version'],
  ['slefevre', 'Sophie Lefèvre', 'Architecte (Portail RH, Factures)', 'Seuil 79 % (A2), réserves, brouillon v2.1 et PDF publié (A8)'],
  ['jmoreau', 'Julien Moreau', 'Architecte (CRM, Mobile)', 'Publication du DAT-G CRM (A6), Pré-TASC du DAT-C'],
  ['nrousseau', 'Nadia Rousseau', 'Secrétariat TASC', 'Demandes à planifier, chevauchements, reports, tenue de séance, CR'],
  ['pgarnier', 'Philippe Garnier', 'Présidence TASC', 'Décisions, visa des CR, levée de réserves, arbitrages'],
  ['kbenali', 'Karim Benali', 'Référent SSI', 'Avis et remarques, fiches SBD, questionnaire SBD'],
  ['elaurent', 'Émilie Laurent', 'DPO', 'Fiches DPO et références (détail restreint)'],
  ['amercier', 'Antoine Mercier', 'Pair relecteur', 'Vérifier / rouvrir les réponses aux remarques'],
  ['landre', 'Laura André', 'Cheffe de projet', 'Contributeur autorisé : détail DPO masqué (A7)'],
  ['phenry', 'Paul Henry', 'Chef de projet (projet mobile seul)', 'Utilisateur hors périmètre : ne voit qu’un projet (A7)'],
  ['mdubois', 'Marc Dubois', 'Administrateur', 'Paramètres de gouvernance, annuaire, reprise Excel, incidents'],
];

const RECETTE = [
  ['A1 · Affectation', 'Claire Martin', ['Recherchez « Chevalier » : le projet Migration Citrix ressort avec son DAT-G et son DAT-D.', 'Ouvrez le DAT-D › « Réaffecter » vers Julien Moreau.', 'L’onglet Parcours conserve les titulaires successifs ; le journal trace l’ancienne et la nouvelle valeur ; Julien Moreau voit désormais le projet et pilote le DAT-D.']],
  ['A2 · Seuil', 'Sophie Lefèvre', ['Projet « Dématérialisation des factures » › DAT-G (79 %) › Demandes et passages › « Vérifier et envoyer » : l’envoi est bloqué, le seuil attendu (80 %) est affiché.', 'Déclarez 80 % puis relancez : le courriel contient la boîte TASC, les acteurs requis (chef de projet, SSI…) et les liens du dossier.']],
  ['A3 · Report', 'Nadia Rousseau', ['Séances › Demandes à planifier : confirmez la demande de TASC Citrix sur la séance du 10 décembre.', 'Ouvrez la séance › « Reporter » le point vers une autre séance (motif obligatoire).', 'La fiche projet (onglet Séances) conserve date souhaitée, créneau initial et nouveau créneau ; les invités reçoivent un courriel avec .ics ; le tableau de bord compte une seule séance à venir pour ce dossier.']],
  ['A4 · Relecture', 'Karim Benali puis Thomas Bernard', ['DAT-G Citrix › Relecture : la remarque SSI bloquante a été corrigée en v1.2 puis acceptée.', 'Sur le DAT-F « Application mobile », une remarque bloquante ouverte empêche la présentation en TASC (onglet Contrôle avant TASC).', 'Versions › « Source modifiée » : un écart est signalé, la version relue (copie figée) reste accessible ; substituez ou maintenez explicitement.']],
  ['A5 · Décisions', 'Philippe Garnier', ['Séance TASC passée : trois issues (validé, avec réserve, non validé), reproduites dans le CR PDF et ses extraits par projet.', 'Le refus conserve son motif et crée l’action « nouveau passage ».', 'Portail RH › Décisions et réserves : levez la réserve PRA (preuve soumise) ; la décision initiale reste consultable ; le PDF publié pointe sur la version examinée v1.2.']],
  ['A6 · Incident', 'Marc Dubois puis Julien Moreau', ['Administration › Simulation d’incidents : activez « Dépôt SharePoint indisponible ».', 'DAT-G CRM › Publication › « Publier » : l’écran affiche l’erreur, la décision est inchangée, une alerte unique est envoyée.', 'Désactivez l’incident puis « Reprendre la publication » : une seule édition, sans doublon de PDF ni de notification.']],
  ['A7 · Confidentialité', 'Paul Henry puis Laura André', ['Paul Henry ne voit qu’un projet : ni le portail RH ni la référence DPO-2026-0147 n’apparaissent en recherche, au tableau de bord ou dans l’export Excel.', 'Laura André voit la fiche DPO du portail RH en « accès restreint » : état visible, référence et objet masqués.']],
  ['A8 · Comptage', 'Claire Martin', ['Tableau de bord, période couvrant la TASC passée : une séance TASC et trois passages.', 'Fiches métier : les fiches non applicables sont exclues du taux (dénominateur affiché, « Sans objet » si zéro).', 'Portail RH : le brouillon v2.1 est en cours et le PDF approuvé v1.2 reste visible.']],
];

export const VueAide = {
  components: { Encadre },
  setup() {
    async function incarner(id) {
      await post('/api/session', { personneId: id });
      etat.session = await get('/api/session');
      toast(`Vous êtes ${etat.session.utilisateur.nom}`, 'succes');
    }
    return { PERSONAS, RECETTE, incarner, etat };
  },
  template: `<div>
    <div class="entete"><div class="titres"><h1>Guide et recette</h1><div class="sous-titre">Prototype local ArchiTASC — conduite d'un dossier depuis l'affectation jusqu'à la publication de la décision TASC.</div></div></div>
    <div class="grille g2">
      <div class="carte"><div class="carte-entete"><h3>Parcours d'instruction</h3></div><div class="carte-corps"><ol class="recette">
        <li><strong>Rédaction</strong> — l'architecte crée le DAT, renseigne type et lien SharePoint, déclare l'avancement (auteur et date conservés).</li>
        <li><strong>Demande de Pré-TASC</strong> — possible dès le seuil (80 % pour un DAT-G) ; courriel prérempli vérifié avant envoi.</li>
        <li><strong>Pré-TASC</strong> — le secrétariat confirme ; les relecteurs saisissent remarques ou « Sans remarque » ; l'absence de réponse reste visible.</li>
        <li><strong>Traitement</strong> — réponse à chaque remarque (corrigée / non reprise) avec version corrigée ; acceptation ou réouverture.</li>
        <li><strong>Passage en TASC</strong> — contrôle de la version candidate, des avis et des remarques ; une remarque bloquante ouverte empêche la présentation.</li>
        <li><strong>Décision</strong> — Validé, Validé avec réserve ou Non validé, par version examinée ; l'ajournement reste sans décision.</li>
        <li><strong>Suites</strong> — publication du PDF de référence, réserves et levées tracées, nouveau passage sur version corrigée.</li></ol></div></div>
      <div class="carte"><div class="carte-entete"><h3>Prise en main</h3></div><div class="carte-corps">
        <p>Le sélecteur en haut à droite permet d'endosser chaque rôle pour tester les habilitations (prototype : pas d'authentification).</p>
        <p>Les données sont conservées en mémoire et enregistrées à chaque modification dans <code>data/architasc-base.xml</code> (ou un classeur Excel). Les PDF, copies figées et comptes rendus sont « déposés » dans <code>data/sharepoint/</code>.</p>
        <p>Les courriels ne partent pas réellement : ils sont consultables dans « Courriels envoyés » et téléchargeables en .eml (avec invitation .ics).</p>
        <p>Les tests automatisés des scénarios A1 à A8 se lancent avec <code>npm test</code>.</p></div></div>
    </div>
    <div class="carte"><div class="carte-entete"><h3>Comptes de démonstration</h3></div><div class="tableau-conteneur"><table class="tableau"><thead><tr><th>Personne</th><th>Rôle</th><th>À essayer</th><th></th></tr></thead><tbody>
      <tr v-for="p in PERSONAS" :key="p[0]"><td class="gras">{{ p[1] }}</td><td>{{ p[2] }}</td><td class="petit">{{ p[3] }}</td><td><button class="btn petit" :disabled="etat.session.utilisateur.id === p[0]" @click="incarner(p[0])">Incarner</button></td></tr></tbody></table></div></div>
    <div class="carte"><div class="carte-entete"><h3>Scénarios de recette métier (chapitre 7)</h3></div><div class="carte-corps">
      <div v-for="r in RECETTE" :key="r[0]" style="margin-bottom:14px"><div class="ligne-flex"><strong>{{ r[0] }}</strong><span class="muted petit">— avec {{ r[1] }}</span></div><ol style="margin:4px 0 0;padding-left:20px"><li v-for="(e, i) in r[2]" :key="i" class="petit">{{ e }}</li></ol></div>
      <Encadre type="info">« Réinitialiser les données de démonstration » (Administration › Données) remet le jeu d'essai dans son état initial, recalculé à la date du jour.</Encadre></div></div>
  </div>`,
};
