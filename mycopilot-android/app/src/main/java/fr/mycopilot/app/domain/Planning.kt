package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.CheckInEntity
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.Priority
import fr.mycopilot.app.data.db.Recurrence
import fr.mycopilot.app.data.db.SupportMode
import java.time.DayOfWeek
import java.time.LocalDate

/* ============================== Planification (DASH-04, REC-02) ============================== */

data class PlanTask(
    val id: Long,
    val title: String,
    val estimateMin: Int?,
    val priority: Priority,
    val dueDate: Long?,
    val energy: Energy? = null,
    val flagged: Boolean = false,
    val postponeCount: Int = 0,
)

enum class BusyKind { EVENEMENT, PROTEGE, TRAJET }

/** Intervalle indisponible, en minutes depuis minuit. */
data class Busy(val title: String, val startMin: Int, val endMin: Int, val kind: BusyKind = BusyKind.EVENEMENT)

enum class SlotKind { FIXE, TACHE }

data class PlanSlot(val startMin: Int, val endMin: Int, val title: String, val taskId: Long?, val kind: SlotKind)

data class DayPlan(
    val slots: List<PlanSlot>,
    val priorities: List<PlanTask>,
    val unscheduled: List<PlanTask>,
    val plannedTaskMinutes: Int,
    val marginMin: Int,
) {
    val fixedMinutes: Int get() = slots.filter { it.kind == SlotKind.FIXE }.sumOf { it.endMin - it.startMin }
}

data class PlannerParams(
    val dayStartMin: Int = 8 * 60,
    val dayEndMin: Int = 18 * 60,
    val marginMin: Int = 10,
    val maxPriorities: Int = 3,
    val lightMode: Boolean = false,
    val defaultEstimateMin: Int = 25,
    /** Nombre maximal de tâches placées au-delà des priorités. */
    val extraTasks: Int = 3,
)

object Planner {

    /** Contraintes fixes avant tâches flexibles ; échéance et impact avant préférence horaire. */
    fun rank(tasks: List<PlanTask>, today: Long): List<PlanTask> = tasks.sortedWith(
        compareByDescending<PlanTask> { it.flagged }
            .thenByDescending { it.dueDate != null && it.dueDate <= today }
            .thenByDescending { it.priority.weight }
            .thenBy { it.dueDate ?: Long.MAX_VALUE }
            .thenByDescending { it.postponeCount }
            .thenBy { it.estimateMin ?: Int.MAX_VALUE }
    )

    fun plan(tasks: List<PlanTask>, busy: List<Busy>, params: PlannerParams, today: Long, nowMin: Int? = null): DayPlan {
        val eligible = if (params.lightMode) {
            tasks.filter { (it.estimateMin ?: params.defaultEstimateMin) <= 25 }
        } else tasks
        val ranked = rank(eligible, today)
        val priorities = ranked.take(params.maxPriorities.coerceAtLeast(0))
        val candidates = if (params.lightMode) priorities else ranked.take(priorities.size + params.extraTasks)

        val start = maxOf(params.dayStartMin, nowMin?.let { roundUp5(it) } ?: params.dayStartMin)
        val merged = merge(busy.filter { it.endMin > start && it.startMin < params.dayEndMin })
        val free = freeSegments(start, params.dayEndMin, merged, params.marginMin)

        val slots = mutableListOf<PlanSlot>()
        merged.forEach { slots += PlanSlot(it.startMin, it.endMin, it.title, null, SlotKind.FIXE) }
        val unscheduled = mutableListOf<PlanTask>()
        var planned = 0
        for (task in candidates) {
            val need = task.estimateMin ?: params.defaultEstimateMin
            val seg = free.firstOrNull { it.last - it.first >= need }
            if (seg == null) {
                unscheduled += task
                continue
            }
            val idx = free.indexOf(seg)
            slots += PlanSlot(seg.first, seg.first + need, task.title, task.id, SlotKind.TACHE)
            planned += need
            val newStart = seg.first + need + params.marginMin
            if (newStart < seg.last) free[idx] = newStart..seg.last else free.removeAt(idx)
        }
        unscheduled += ranked.drop(candidates.size).let { if (params.lightMode) emptyList() else it }
        return DayPlan(slots.sortedBy { it.startMin }, priorities, unscheduled, planned, params.marginMin)
    }

    private fun roundUp5(m: Int) = ((m + 4) / 5) * 5

    private fun merge(busy: List<Busy>): List<Busy> {
        val sorted = busy.sortedBy { it.startMin }
        val out = mutableListOf<Busy>()
        for (b in sorted) {
            val last = out.lastOrNull()
            if (last != null && b.startMin <= last.endMin) {
                out[out.lastIndex] = last.copy(
                    endMin = maxOf(last.endMin, b.endMin),
                    title = if (b.endMin > last.endMin) "${last.title} / ${b.title}" else last.title,
                )
            } else out += b
        }
        return out
    }

    /** Créneaux libres ; une marge est préservée avant et après chaque contrainte fixe. */
    private fun freeSegments(start: Int, end: Int, busy: List<Busy>, margin: Int): MutableList<IntRange> {
        val out = mutableListOf<IntRange>()
        var cursor = start
        for (b in busy) {
            val segEnd = b.startMin - margin
            if (segEnd > cursor) out += cursor..segEnd
            cursor = maxOf(cursor, b.endMin + margin)
        }
        if (end > cursor) out += cursor..end
        return out
    }
}

/* ============================== NeuroCompass : règles explicables (NC-05) ============================== */

data class SupportAdvice(val mode: SupportMode, val reason: String, val blocks: String)

object SupportModeAdvisor {
    /** Seuil indicatif, non médical, paramétrable. */
    const val DEFAULT_FATIGUE_THRESHOLD = 8

    fun advise(c: CheckInEntity?, fatigueThreshold: Int = DEFAULT_FATIGUE_THRESHOLD): SupportAdvice {
        if (c == null) return SupportAdvice(
            SupportMode.PROGRESSION_DOUCE,
            "Aucun check-in aujourd'hui : proposition par défaut, modifiable.",
            "Blocs de 10 à 25 min et récupération.",
        )
        val fatigue = c.fatigue
        val sleep = c.sleepQuality
        if (fatigue != null && fatigue >= fatigueThreshold) return SupportAdvice(
            SupportMode.PRESERVATION,
            "Fatigue déclarée $fatigue/10 (seuil indicatif $fatigueThreshold, non médical).",
            "Une seule obligation facultative ; le sommeil n'est jamais compressé.",
        )
        if (sleep != null && sleep <= 3) return SupportAdvice(
            SupportMode.PRESERVATION,
            "Nuit perçue comme mauvaise (sommeil $sleep/10).",
            "Une seule obligation facultative ; récupération protégée.",
        )
        val availability = listOfNotNull(c.energy, c.concentration, c.motivation).takeIf { it.isNotEmpty() }?.average()
        if (availability != null && availability >= 7 && (fatigue ?: 0) <= 4) return SupportAdvice(
            SupportMode.CONSOLIDATION,
            "Disponibilité déclarée élevée (moyenne ${"%.1f".format(availability)}/10).",
            "1 à 2 blocs de 25 à 45 min et pauses ; pas de dette de productivité.",
        )
        return SupportAdvice(
            SupportMode.PROGRESSION_DOUCE,
            if (availability != null) "Énergie intermédiaire (moyenne ${"%.1f".format(availability)}/10)." else "Données partielles : proposition prudente.",
            "Bloc de 10 à 25 min puis récupération.",
        )
    }

    fun suggestedFocusMinutes(mode: SupportMode): List<Int> = when (mode) {
        SupportMode.PRESERVATION -> listOf(2, 10)
        SupportMode.PROGRESSION_DOUCE -> listOf(10, 25)
        SupportMode.CONSOLIDATION -> listOf(25, 45)
        SupportMode.PAUSE -> emptyList()
    }
}

/* ============================== Récurrence (TASK-07) ============================== */

object RecurrenceRules {
    fun next(from: LocalDate, r: Recurrence): LocalDate? = when (r) {
        Recurrence.AUCUNE -> null
        Recurrence.QUOTIDIENNE -> from.plusDays(1)
        Recurrence.HEBDOMADAIRE -> from.plusWeeks(1)
        Recurrence.MENSUELLE -> from.plusMonths(1)
        Recurrence.JOURS_OUVRES -> {
            var d = from.plusDays(1)
            while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
            d
        }
    }
}

/* ============================== Aide au démarrage (TASK-05, EXEC-01, NC-03) ============================== */

object FirstSteps {
    private data class Rule(val pattern: Regex, val step: String, val subtasks: List<String>)

    private val rules = listOf(
        Rule(Regex("dat|document|rediger|rapport|dossier|synthese|compte rendu|cr "),
            "Ouvrir le document et écrire trois points.",
            listOf("Ouvrir le document", "Lister trois points clés", "Rédiger le premier paragraphe", "Relire et envoyer pour revue")),
        Rule(Regex("relance|mail|courriel|demander|repondre|ecrire a|message"),
            "Ouvrir un brouillon et écrire la première phrase.",
            listOf("Retrouver le contexte", "Écrire le brouillon", "Vérifier le destinataire", "Envoyer après relecture")),
        Rule(Regex("aws|revis|cours|certif|formation|video|lab|examen|quiz"),
            "Ouvrir le cours et regarder 5 minutes.",
            listOf("Ouvrir la ressource", "Faire une session de 25 min", "Noter une question à revoir")),
        Rule(Regex("appel|telephon|contacter"),
            "Trouver le numéro et le noter.",
            listOf("Trouver le numéro", "Noter l'objet de l'appel", "Appeler", "Noter la suite à donner")),
        Rule(Regex("rendez-vous|rdv|medecin|bilan|analyse"),
            "Noter les trois questions à poser.",
            listOf("Rassembler les documents", "Noter les questions", "Prévoir le trajet")),
        Rule(Regex("ranger|nettoy|menage|trier"),
            "Choisir une seule surface et la dégager pendant 2 minutes.",
            listOf("Choisir une zone", "Trier 2 minutes", "Jeter ou ranger", "Faire une pause")),
        Rule(Regex("reunion|preparer|presentation|atelier"),
            "Ouvrir l'ordre du jour et noter la décision attendue.",
            listOf("Relire l'ordre du jour", "Noter les questions", "Lister les décisions attendues", "Rappeler les actions antérieures")),
    )

    private fun norm(s: String) = FrenchText.normalize(s)

    fun suggest(title: String): String =
        rules.firstOrNull { it.pattern.containsMatchIn(norm(title)) }?.step
            ?: "Écrire en une phrase ce que serait « terminé »."

    /** Pas gradués : moins de 2 minutes, puis 30 secondes, puis la simple préparation. */
    fun graded(title: String): List<String> {
        val first = suggest(title)
        return listOf(
            "2 minutes : $first",
            "30 secondes : " + when {
                norm(title).contains(Regex("dat|document|rediger|rapport")) -> "ouvrir le fichier."
                norm(title).contains(Regex("mail|relance|message")) -> "ouvrir la messagerie."
                else -> "poser le matériel devant soi."
            },
            "Préparation seulement : s'installer, sans obligation de commencer.",
        )
    }

    fun subtasks(title: String): List<String> =
        rules.firstOrNull { it.pattern.containsMatchIn(norm(title)) }?.subtasks
            ?: listOf("Définir le résultat attendu", "Identifier la première action", "Réaliser un premier bloc de 10 min")
}
