package com.neurocompass.app.core

import kotlinx.serialization.Serializable

/** Modes possibles du moteur adaptatif (cahier des charges §06). */
@Serializable
enum class DayMode(val label: String, val description: String) {
    PRESERVATION(
        "Préservation",
        "Une tâche essentielle facultative, soutien au repos, aucune notification insistante.",
    ),
    PROGRESSION_DOUCE(
        "Progression douce",
        "Un bloc de 10 à 25 min et une activité de récupération.",
    ),
    CONSOLIDATION(
        "Consolidation",
        "Un à deux blocs de 25 à 45 min avec une pause protégée.",
    ),
    PAUSE(
        "Pause",
        "Optimisation arrêtée. Rien à justifier : seulement l'essentiel.",
    ),
}

@Serializable
enum class DayType(val label: String) {
    TELETRAVAIL("Télétravail"),
    BUREAU("Bureau"),
    REPOS("Repos"),
}

/** Niveau de preuve d'une habitude (§05) : (a) recommandé, (b) plausible, (c) inspiration. */
@Serializable
enum class EvidenceLevel(val code: String, val label: String, val explanation: String) {
    RECOMMANDE(
        "A",
        "Appuyé par des recommandations",
        "Pratique soutenue par des recommandations cliniques ou des études. " +
            "L'efficacité individuelle n'est pas garantie.",
    ),
    PLAUSIBLE(
        "B",
        "Technique plausible",
        "Technique comportementale pragmatique et plausible, sans preuve spécifique pour ta situation.",
    ),
    INSPIRATION(
        "C",
        "Inspiration non validée",
        "Routine personnelle ou médiatique sans validation spécifique. " +
            "À expérimenter librement : ce n'est pas un traitement.",
    ),
}

@Serializable
enum class Energy(val label: String) { BASSE("Basse"), MOYENNE("Moyenne"), ELEVEE("Élevée") }

@Serializable
enum class Place(val label: String) { DOMICILE("Domicile"), BUREAU("Bureau"), TRAJET("Trajet") }

@Serializable
enum class TaskContext(val label: String) {
    PARTOUT("Partout"),
    DOMICILE("Domicile"),
    BUREAU("Bureau"),
    TRAJET("Trajet"),
}

@Serializable
enum class TaskStatus(val label: String) {
    A_FAIRE("À faire"),
    EN_COURS("En cours"),
    FAITE("Faite"),
    REPORTEE("Reportée"),
    ABANDONNEE("Retirée"),
    ;

    val isOpen: Boolean get() = this == A_FAIRE || this == EN_COURS || this == REPORTEE
}

@Serializable
enum class ProjectDomain(val label: String) {
    PROFESSIONNEL("Professionnel"),
    APPRENTISSAGE("Apprentissage"),
    PERSONNEL("Personnel"),
}

@Serializable
enum class ProjectStatus(val label: String) { ACTIF("Actif"), EN_PAUSE("En pause"), TERMINE("Terminé") }

@Serializable
enum class BlockKind(val label: String) {
    SOMMEIL("Sommeil protégé"),
    ROUTINE("Routine"),
    SANTE("Santé"),
    APPRENTISSAGE("Apprentissage"),
    FOCUS("Session focalisée"),
    PAUSE("Pause"),
    COMMUNICATION("Communication"),
    TRAVAIL("Travail"),
    TRAJET("Trajet"),
    FAMILLE("Relations"),
    DECONNEXION("Déconnexion"),
    RENDEZ_VOUS("Rendez-vous"),
    TACHE("Tâche"),
    LIBRE("Libre"),
}

@Serializable
enum class HabitPlanStatus(val label: String) {
    ACTIVE("En essai"),
    EN_PAUSE("En pause"),
    REFUSEE("Pas pour moi"),
    ARRETEE("Arrêtée"),
}

@Serializable
enum class Cadence(val label: String) {
    QUOTIDIENNE("Chaque jour"),
    JOURS_OUVRES("Jours ouvrés"),
    HEBDOMADAIRE("Une fois par semaine"),
    LIBRE("Quand je veux"),
}

@Serializable
enum class HabitOutcome(val label: String) {
    FAIT("Fait"),
    PARTIEL("Version minimale"),
    PAS_AUJOURDHUI("Pas aujourd'hui"),
}

@Serializable
enum class ActivityCategory(val label: String) {
    TACHE("Tâche"),
    HABITUDE("Habitude"),
    SANTE("Santé / activité douce"),
    PERSONNEL("Moment personnel"),
    APPRENTISSAGE("Apprentissage"),
}

@Serializable
enum class RecResponse(val label: String) {
    ACCEPTEE("Acceptée"),
    REDUITE("Réduite"),
    REPORTEE("Reportée"),
    REFUSEE("Refusée"),
}

@Serializable
enum class ConsentType(val label: String, val purpose: String) {
    BIEN_ETRE(
        "Données de bien-être",
        "Enregistrer localement check-ins (motivation, plaisir, fatigue, concentration, sommeil) " +
            "pour adapter les suggestions.",
    ),
    TRACABILITE_DETAILLEE(
        "Traçabilité détaillée",
        "Conserver les données utilisées par chaque recommandation (sinon seule la règle est gardée).",
    ),
    NOTIFICATIONS(
        "Rappels",
        "Recevoir des rappels discrets, toujours suspendus pendant le repos, la pause et la concentration.",
    ),
    VOIX_EN_LIGNE(
        "Dictée en ligne",
        "Si le téléphone n'a pas de reconnaissance vocale hors ligne, utiliser son service vocal (souvent Google), " +
            "qui peut transmettre l'audio sur Internet. NeuroCompass n'envoie rien et ne garde jamais l'audio.",
    ),
    IA(
        "Coach IA distant",
        "Envoyer des messages à un service d'IA externe. Non disponible dans cette version : le coach reste local.",
    ),
}

enum class SuggestionKind { TACHE, HABITUDE, RECUPERATION, REPOS, AIDE }

enum class NotificationLevel(val label: String) {
    ESSENTIEL_SEULEMENT("Essentiel seulement"),
    MINIMAL("Minimal"),
    REDUIT("Réduit"),
    NORMAL("Normal"),
}

/** Phases du minuteur Pomodoro. */
@Serializable
enum class PomodoroPhase(val label: String) {
    FOCUS("Concentration"),
    SHORT_BREAK("Pause courte"),
    LONG_BREAK("Pause longue"),
    ;

    val isBreak: Boolean get() = this != FOCUS
}

/** Récurrence d'une tâche : à la complétion, l'occurrence suivante est créée. */
@Serializable
enum class Recurrence(val label: String) {
    AUCUNE("Aucune"),
    QUOTIDIENNE("Chaque jour"),
    JOURS_OUVRES("Jours ouvrés"),
    HEBDOMADAIRE("Chaque semaine"),
    MENSUELLE("Chaque mois"),
}

/** Importance d'une tâche (1 à 3). */
object Importance {
    const val BASSE = 1
    const val NORMALE = 2
    const val HAUTE = 3
    fun label(v: Int): String = when (v) {
        BASSE -> "Basse"
        HAUTE -> "Haute"
        else -> "Normale"
    }
}

/** Sphère d'une pensée déposée dans le vide-tête. */
@Serializable
enum class Sphere(val label: String) { PERSO("Perso"), PRO("Pro") }

/** Devenir d'une pensée du vide-tête. Déposer n'engage à rien. */
@Serializable
enum class NoteStatus(val label: String) {
    A_TRIER("À trier"),
    PLUS_TARD("Un jour peut-être"),
    TRANSFORMEE("Transformée en tâche"),
    REGLEE("Réglée"),
    ARCHIVEE("Archivée"),
}

/**
 * Matrice d'Eisenhower. « Urgent » et « important » sont des appréciations personnelles,
 * jamais des injonctions ; le dernier quadrant peut être laissé de côté sans culpabilité.
 */
@Serializable
enum class Quadrant(
    val label: String,
    val action: String,
    val hint: String,
    val short: String,
    val urgent: Boolean,
    val important: Boolean,
    val rank: Int,
) {
    FAIRE("Urgent et important", "À faire", "Aujourd'hui, en version courte si besoin.", "à faire", true, true, 0),
    PLANIFIER("Important, pas urgent", "À planifier", "Le plus précieux : lui réserver un moment.", "à planifier", false, true, 1),
    DELEGUER("Urgent, pas important", "À déléguer ou alléger", "Confier, simplifier ou faire vite.", "à alléger", true, false, 3),
    ABANDONNER("Ni urgent ni important", "À laisser de côté", "Peut attendre ou disparaître, sans culpabilité.", "facultatif", false, false, 4),
    ;

    companion object {
        fun of(urgent: Boolean, important: Boolean): Quadrant = entries.first { it.urgent == urgent && it.important == important }

        /** Rang de tri : une tâche non classée se place entre « planifier » et « alléger ». */
        fun rank(q: Quadrant?): Int = q?.rank ?: 2
    }
}

/** Confirmation d'une prise de complément. */
@Serializable
enum class IntakeStatus(val label: String) { PRIS("Pris"), NON_PRIS("Pas aujourd'hui") }
