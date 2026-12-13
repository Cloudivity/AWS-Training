package fr.mycopilot.app.data.db

/** Espaces cloisonnés (§12, SEC-01). Les espaces sensibles sont exclus des exports généraux. */
enum class Space(val label: String, val sensitive: Boolean = false) {
    TRAVAIL("Travail"),
    ETUDES("Études"),
    PERSONNEL("Personnel"),
    SANTE("Santé", sensitive = true),
    FINANCES("Finances", sensitive = true),
    FOYER("Foyer"),
    COACHING("Coaching", sensitive = true),
}

enum class TaskStatus(val label: String) {
    A_TRAITER("À traiter"), A_FAIRE("À faire"), EN_COURS("En cours"),
    EN_ATTENTE("En attente"), TERMINEE("Terminée"), ANNULEE("Annulée");

    val isOpen: Boolean get() = this != TERMINEE && this != ANNULEE
}

enum class Priority(val label: String, val weight: Int) {
    BASSE("Basse", 0), NORMALE("Normale", 1), HAUTE("Haute", 2), CRITIQUE("Critique", 3)
}

enum class Energy(val label: String) { FAIBLE("Faible"), MOYENNE("Moyenne"), ELEVEE("Élevée") }

enum class Recurrence(val label: String) {
    AUCUNE("Aucune"), QUOTIDIENNE("Quotidienne"), JOURS_OUVRES("Jours ouvrés"),
    HEBDOMADAIRE("Hebdomadaire"), MENSUELLE("Mensuelle")
}

enum class CaptureSource(val label: String) {
    TEXTE("Texte"), VOIX("Dictée"), PARTAGE("Partage"), WIDGET("Widget"), FOCUS("Distraction (focus)"), VIDE_TETE("Vide-tête")
}

/** Affichage d'un message flottant (FLOAT-02). */
enum class FloatDisplay(val label: String, val hint: String) {
    BANNIERE("Bannière", "Au-dessus des autres applications ; notification seulement si la bannière est impossible."),
    BANNIERE_NOTIFICATION("Bannière + notification", "La bannière s'affiche et le message reste aussi dans les notifications."),
    NOTIFICATION("Notification seule", "Uniquement dans les notifications, sans bannière."),
}

enum class NoteKind(val label: String) { NOTE("Note"), IDEE("Idée"), FICHE("Fiche") }

enum class ProjectStatus(val label: String) { ACTIF("Actif"), EN_PAUSE("En pause"), TERMINE("Terminé") }

enum class DecisionStatus(val label: String) {
    PROPOSEE("Proposée"), VALIDEE("Validée"), REMPLACEE("Remplacée"), ANNULEE("Annulée")
}

enum class Criticality(val label: String, val weight: Int) {
    MAJEURE("Majeure", 3), MOYENNE("Moyenne", 2), MINEURE("Mineure", 1)
}

enum class BlockerStatus(val label: String) {
    OUVERT("Ouvert"), EN_COURS("En cours"), RESOLU("Résolu"), CLOS("Clos");

    val isOpen: Boolean get() = this == OUVERT || this == EN_COURS
}

enum class DayContext(val label: String) {
    TELETRAVAIL("Télétravail"), SUR_SITE("Sur site"), WEEK_END("Week-end"),
    CONGE("Congé"), ALLEGEE("Journée allégée")
}

/** Niveaux d'accompagnement NeuroCompass (NC-04). */
enum class SupportMode(val label: String, val description: String, val maxPriorities: Int) {
    PRESERVATION("Préservation", "Une seule obligation facultative, repos protégé.", 1),
    PROGRESSION_DOUCE("Progression douce", "Blocs de 10 à 25 min et récupération.", 2),
    CONSOLIDATION("Consolidation", "1 à 2 blocs de 25 à 45 min avec pauses.", 3),
    PAUSE("Pause / sécurité", "Aucune sollicitation ; accès à l'aide humaine.", 0),
}

enum class FocusStatus(val label: String) {
    EN_COURS("En cours"), TERMINEE("Terminée"), PARTIELLE("Partielle"), ABANDONNEE("Arrêtée")
}

enum class VideoStatus(val label: String) { A_VOIR("À voir"), EN_COURS("En cours"), VU("Vu"), A_REVOIR("À revoir") }

enum class VideoNoteKind(val label: String) { NOTE("Note"), FAVORI("Favori"), CHAPITRE("Chapitre"), IDEE("Idée") }

enum class JournalKind(val label: String) { SELFCONTROL("SelfControl"), COACHING("Coaching") }

enum class BehaviorType(val label: String) {
    STOP("STOP utilisé"), IMPULSION_MAITRISEE("Impulsion maîtrisée"),
    DIVULGATION("Divulgation non souhaitée"), INTERRUPTION("Interruption déclarée"),
    VOIX_HAUTE("Voix trop forte"), CALME("Calme utilisé"), ECOUTE("Écoute réussie")
}

enum class DeliveryOutcome(val label: String) {
    AFFICHE("Affiché"), NOTIFICATION("Notification"), FERME("Fermé"),
    REPORTE("Reporté"), STOP("STOP ouvert"), DIFFERE("Différé"), IGNORE("Ignoré")
}

enum class HealthType(val label: String) {
    SYMPTOME("Symptôme"), SOMMEIL("Sommeil"), ENERGIE("Énergie"), ACTIVITE("Activité"),
    MESURE("Mesure"), PRISE("Prise confirmée"), RENDEZ_VOUS("Rendez-vous / bilan"), NOTE("Note")
}

enum class Provenance(val label: String) { MANUELLE("Saisie manuelle"), APPAREIL("Appareil") }

enum class ListKind(val label: String) {
    COURSES("Courses"), ENTRETIEN("Entretien"), DEMARCHES("Démarches"),
    ACHATS("Achats"), LIVRAISONS("Livraisons"), AUTRE("Autre")
}

enum class ExpenseStatus(val label: String) { PREVUE("Prévue"), PAYEE("Payée"), REMBOURSEMENT("Remboursement") }

enum class EvidenceLevel(val label: String) {
    ETAYEE("Recommandation étayée"), PRAGMATIQUE("Technique pragmatique"), INSPIRATION("Inspiration personnelle")
}

/** Familles d'activités du menu. */
enum class ActivityCategory(val label: String) {
    BOUGER("Bouger"), DEHORS("Dehors"), CONTACT("Contact"), SENS("Sens"), CREER("Créer"),
    CURIOSITE("Curiosité"), SOIN("Prendre soin de soi"), ACCOMPLIR("Accomplir"),
}

enum class ExperienceStatus(val label: String) { PREVUE("Prévue"), VECUE("Vécue"), ANNULEE("Pas faite") }

enum class LauncherKind(val label: String) { LIEN("Lien"), FICHIER("Fichier"), APPLI("Application"), TELEPHONE("Téléphone") }

/** Ce qui empêche de commencer (démarreur). */
enum class BlockReason(val label: String, val hint: String) {
    FLOU("Je ne sais pas par où commencer", "C'est flou"),
    TROP_GROS("C'est trop gros", "Trop de choses à la fois"),
    ENNUI("C'est ennuyeux", "Aucun intérêt"),
    PEUR("J'ai peur de mal faire", "Perfectionnisme, jugement"),
    ENERGIE("Je n'ai pas l'énergie", "Fatigue, brouillard"),
    ENVIE("Je n'en ai aucune envie", "Rien ne donne envie"),
    AUTRE("Je ne sais pas", "Juste bloqué"),
}

/** Remèdes proposés par le démarreur. */
enum class Remedy(val label: String) {
    PREMIER_GESTE("Le premier geste"), DECOUPER("Découper"), PLAISIR_ASSOCIE("Avec quelque chose d'agréable"),
    DEFI_CHRONO("Défi chrono"), BROUILLON("Version brouillon"), DEUX_MINUTES("Juste 2 minutes"),
    PARI("Le pari prévu / vécu"), CINQ_MINUTES("Juste 5 minutes"),
}
