package com.neurocompass.app.core

import com.neurocompass.app.data.ActivityExperience
import com.neurocompass.app.data.BrainNote
import com.neurocompass.app.data.ConsentRecord
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.FocusSession
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitLog
import com.neurocompass.app.data.HabitPlan
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.PlanDay
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.data.Project
import com.neurocompass.app.data.RecommendationAudit
import com.neurocompass.app.data.RevisionCard
import com.neurocompass.app.data.Supplement
import com.neurocompass.app.data.SupplementIntake
import com.neurocompass.app.data.Task
import com.neurocompass.app.data.TaskFocusStat
import com.neurocompass.app.data.UserProfile
import com.neurocompass.app.data.WeeklyReflection
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Instantané complet des données locales (export / portabilité, SEC-02). */
@Serializable
data class DataSnapshot(
    val exportedAt: String,
    val appVersion: String,
    val includesHealthData: Boolean,
    val profile: UserProfile?,
    val checkIns: List<DailyCheckIn> = emptyList(),
    val planDays: List<PlanDay> = emptyList(),
    val projects: List<Project> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val habitPlans: List<HabitPlan> = emptyList(),
    val habitLogs: List<HabitLog> = emptyList(),
    val customHabits: List<HabitDefinition> = emptyList(),
    val experiences: List<ActivityExperience> = emptyList(),
    val blocks: List<PlanBlock> = emptyList(),
    val audits: List<RecommendationAudit> = emptyList(),
    val consents: List<ConsentRecord> = emptyList(),
    val cards: List<RevisionCard> = emptyList(),
    val reflections: List<WeeklyReflection> = emptyList(),
    val pomodoro: PomodoroState? = null,
    val focusSessions: List<FocusSession> = emptyList(),
    /** Toutes les fiches d'habitudes (sauvegarde complète). */
    val allHabits: List<HabitDefinition> = emptyList(),
    val brainNotes: List<BrainNote> = emptyList(),
    val supplements: List<Supplement> = emptyList(),
    val supplementIntakes: List<SupplementIntake> = emptyList(),
)

/**
 * Exports CSV / JSON.
 *
 * Règle d'acceptation : une donnée de santé n'apparaît JAMAIS dans un export professionnel.
 * L'export professionnel est construit à partir d'une liste blanche de champs non sensibles.
 */
object Exporter {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun checkInsCsv(checkIns: List<DailyCheckIn>): String = csv(
        listOf("date", "envie_agir", "plaisir_ressenti", "fatigue", "concentration", "sommeil_qualite", "sommeil_heures", "note"),
        checkIns.sortedBy { it.epochDay }.map {
            listOf(
                LocalDate.ofEpochDay(it.epochDay).toString(),
                it.motivation?.toString().orEmpty(),
                it.pleasure?.toString().orEmpty(),
                it.fatigue?.toString().orEmpty(),
                it.attention?.toString().orEmpty(),
                it.sleepQuality?.toString().orEmpty(),
                it.sleepHours?.toString().orEmpty(),
                it.note,
            )
        },
    )

    fun intakesCsv(supplements: List<Supplement>, intakes: List<SupplementIntake>): String = csv(
        listOf("date", "heure_prevue", "complement", "dose", "statut"),
        intakes.sortedWith(compareBy({ it.epochDay }, { it.timeMinutes })).map { i ->
            val s = supplements.firstOrNull { it.id == i.supplementId }
            listOf(LocalDate.ofEpochDay(i.epochDay).toString(), i.timeMinutes.hhmm(), s?.name ?: "?", s?.dose.orEmpty(), i.status.label)
        },
    )

    fun experiencesCsv(list: List<ActivityExperience>): String = csv(
        listOf("date", "activite", "categorie", "plaisir_anticipe", "effort_attendu", "pertinence", "plaisir_reel", "effort_reel", "sens_apaisement", "arretee_en_cours"),
        list.sortedBy { it.createdAt }.map {
            listOf(
                LocalDate.ofEpochDay(it.epochDay).toString(),
                it.label,
                it.category.label,
                it.anticipatedPleasure?.toString().orEmpty(),
                it.expectedEffort?.toString().orEmpty(),
                it.relevance?.toString().orEmpty(),
                it.actualPleasure?.toString().orEmpty(),
                it.actualEffort?.toString().orEmpty(),
                it.meaning?.toString().orEmpty(),
                if (it.stoppedEarly) "oui" else "non",
            )
        },
    )

    /**
     * Export professionnel : projets et tâches uniquement, sans difficulté perçue, sans notes
     * personnelles et sans aucune donnée de bien-être ou de santé.
     */
    fun professionalCsv(
        projects: List<Project>,
        tasks: List<Task>,
        zone: ZoneId = ZoneId.systemDefault(),
        focusStats: Map<Long, TaskFocusStat> = emptyMap(),
    ): String {
        val proProjects = projects.filter { it.domain != ProjectDomain.PERSONNEL }.associateBy { it.id }
        val rows = tasks
            .filter { t -> t.isProfessional || (t.projectId != null && t.projectId in proProjects) }
            .sortedWith(compareBy({ it.projectId ?: Long.MAX_VALUE }, { it.createdAt }))
            .map { t ->
                listOf(
                    proProjects[t.projectId]?.name ?: "Sans projet",
                    t.title,
                    t.status.label,
                    t.durationMinutes.toString(),
                    t.plannedDay?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty(),
                    t.completedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }.orEmpty(),
                    t.deadlineDay?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty(),
                    (focusStats[t.id]?.sessions ?: 0).toString(),
                )
            }
        return csv(listOf("projet", "tache", "statut", "duree_min", "date_prevue", "terminee_le", "echeance", "pomodoros"), rows)
    }

    fun snapshotJson(snapshot: DataSnapshot): String = json.encodeToString(DataSnapshot.serializer(), snapshot)

    /** Retire toutes les données de bien-être / santé d'un instantané. */
    fun withoutHealthData(s: DataSnapshot): DataSnapshot = s.copy(
        includesHealthData = false,
        checkIns = emptyList(),
        experiences = emptyList(),
        habitLogs = emptyList(),
        tasks = s.tasks.map { it.copy(difficulty = null) },
        audits = s.audits.map { it.copy(inputSummary = "") },
        // Les pensées du vide-tête peuvent contenir des éléments intimes ou de santé.
        brainNotes = emptyList(),
        // Compléments et prises : données de santé.
        supplements = emptyList(),
        supplementIntakes = emptyList(),
    )

    fun weeklyReportText(r: WeeklyReport): List<String> = buildList {
        add("NeuroCompass — bilan descriptif")
        add("Semaine du ${r.weekStart} au ${r.weekEnd}")
        add("")
        add("Jours avec au moins une action importante démarrée : ${r.daysWithImportantAction} / 7 (aucun objectif imposé)")
        add("Check-ins renseignés : ${r.checkInDays}")
        add("")
        add("Activités jugées utiles : ${r.useful.joinToString().ifBlank { "—" }}")
        add("Activités neutres : ${r.neutral.joinToString().ifBlank { "—" }}")
        add("Activités coûteuses : ${r.costly.joinToString().ifBlank { "—" }}")
        add("")
        add("Modes de la semaine (comparaison descriptive) :")
        if (r.modeStats.isEmpty()) add("  —")
        r.modeStats.forEach {
            add("  ${it.mode.label} : ${it.days} jour(s) ; fatigue moy. ${it.avgFatigue.fmt()} ; envie moy. ${it.avgMotivation.fmt()} ; plaisir moy. ${it.avgPleasure.fmt()}")
        }
        add("")
        add("Principaux obstacles : ${r.obstacles.joinToString("; ").ifBlank { "—" }}")
        add("Modification proposée : ${r.proposedChange} (${r.proposedChangeReason})")
        if (r.supplementsPlanned > 0) add("Compléments : ${r.supplementsTaken} prise(s) confirmée(s) sur ${r.supplementsPlanned} prévue(s) (repère descriptif)")
        if (r.focusSessions > 0) add("Sessions de concentration terminées : ${r.focusSessions} (${r.focusMinutes} min)")
        if (r.reviews > 0) add("Révisions : ${r.reviews} carte(s), réussite ${r.reviewSuccessRate ?: 0} %")
        add("")
        add("Valeurs quotidiennes (envie / plaisir / fatigue / concentration) :")
        r.trend.forEach {
            add("  ${LocalDate.ofEpochDay(it.epochDay)} : ${it.motivation ?: "–"} / ${it.pleasure ?: "–"} / ${it.fatigue ?: "–"} / ${it.attention ?: "–"}")
        }
        add("")
        r.caveats.forEach { add("• $it") }
        add("• Document destiné à une discussion facultative avec un professionnel de santé. Aucun diagnostic.")
    }

    private fun Double?.fmt(): String = this?.let { "%.1f".format(it) } ?: "–"

    internal fun csv(header: List<String>, rows: List<List<String>>): String = buildString {
        append('\uFEFF') // BOM pour l'ouverture correcte des accents dans un tableur
        appendLine(header.joinToString(";") { escape(it) })
        rows.forEach { r -> appendLine(r.joinToString(";") { escape(it) }) }
    }

    private fun escape(v: String): String =
        if (v.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
}
