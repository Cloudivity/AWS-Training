package com.neurocompass.app.core

import com.neurocompass.app.data.Task
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Vues, tri, recherche et récurrence des tâches. Logique pure et testable.
 * Vocabulaire volontairement neutre : une tâche dont la date est passée est « à reprendre »,
 * jamais « en retard ».
 */
object TaskQueries {

    enum class View(val label: String) {
        AUJOURDHUI("Aujourd'hui"),
        A_VENIR("À venir"),
        SANS_DATE("Sans date"),
        TOUTES("Toutes"),
        TERMINEES("Terminées"),
    }

    enum class Sort(val label: String) {
        PRIORITE("Priorité"),
        DATE("Date"),
        DUREE("Durée"),
        CREATION("Création"),
    }

    data class Section(val title: String, val tasks: List<Task>, val hint: String? = null)

    const val SECTION_TO_RESUME = "À reprendre"

    fun sections(
        all: List<Task>,
        view: View,
        today: Long,
        sort: Sort = Sort.PRIORITE,
        projectId: Long? = null,
        query: String = "",
    ): List<Section> {
        val q = SafetyDetector.normalize(query.trim())
        val base = all.asSequence()
            .filter { it.parentId == null }
            .filter { projectId == null || it.projectId == projectId }
            .filter { q.isEmpty() || SafetyDetector.normalize(it.title + " " + it.notes).contains(q) }
            .toList()

        if (view == View.TERMINEES) {
            val done = base.filter { !it.status.isOpen }.sortedByDescending { it.completedAt ?: it.createdAt }
            return listOf(Section("Terminées ou retirées", done)).filter { it.tasks.isNotEmpty() }
        }

        val open = base.filter { it.status.isOpen }
        fun List<Task>.sorted() = sortedWith(comparator(sort, today))
        val toResume = open.filter { it.plannedDay != null && it.plannedDay < today && it.priorityDay != today }
        val todayList = open.filter {
            it !in toResume && (it.plannedDay == today || it.priorityDay == today || it.status == TaskStatus.EN_COURS ||
                (it.deadlineDay != null && it.deadlineDay <= today))
        }
        val tomorrow = open.filter { it.plannedDay == today + 1 && it !in todayList }
        val later = open.filter { it.plannedDay != null && it.plannedDay > today + 1 && it !in todayList }
        val undated = open.filter { it.plannedDay == null && it !in todayList }
        val resumeHint = "Ces tâches attendent simplement une nouvelle date. Aucune urgence imposée."

        return when (view) {
            View.AUJOURDHUI -> listOf(
                Section(SECTION_TO_RESUME, toResume.sorted(), resumeHint),
                Section("Aujourd'hui", todayList.sorted()),
            )
            View.A_VENIR -> listOf(
                Section("Demain", tomorrow.sorted()),
                Section("Cette semaine", later.filter { it.plannedDay!! <= today + 7 }.sorted()),
                Section("Plus tard", later.filter { it.plannedDay!! > today + 7 }.sorted()),
            )
            View.SANS_DATE -> listOf(Section("Sans date", undated.sorted()))
            View.TOUTES -> listOf(
                Section(SECTION_TO_RESUME, toResume.sorted(), resumeHint),
                Section("Aujourd'hui", todayList.sorted()),
                Section("Demain", tomorrow.sorted()),
                Section("Plus tard", later.sorted()),
                Section("Sans date", undated.sorted()),
            )
            View.TERMINEES -> emptyList()
        }.filter { it.tasks.isNotEmpty() }
    }

    fun comparator(sort: Sort, today: Long): Comparator<Task> = when (sort) {
        Sort.PRIORITE -> compareByDescending<Task> { it.priorityDay == today }
            .thenByDescending { it.isEssential }
            .thenBy { Quadrant.rank(it.quadrant) }
            .thenByDescending { it.importance }
            .thenBy { it.deadlineDay ?: Long.MAX_VALUE }
            .thenBy { it.plannedDay ?: Long.MAX_VALUE }
            .thenBy { it.createdAt }
        Sort.DATE -> compareBy<Task> { it.plannedDay ?: Long.MAX_VALUE }
            .thenBy { it.deadlineDay ?: Long.MAX_VALUE }
            .thenByDescending { it.importance }
            .thenBy { it.createdAt }
        Sort.DUREE -> compareBy<Task> { it.durationMinutes }.thenByDescending { it.importance }.thenBy { it.createdAt }
        Sort.CREATION -> compareByDescending { it.createdAt }
    }

    /** Date de la prochaine occurrence d'une tâche récurrente, à partir de [fromDay]. */
    fun nextOccurrence(fromDay: Long, recurrence: Recurrence): Long? {
        val d = LocalDate.ofEpochDay(fromDay)
        return when (recurrence) {
            Recurrence.AUCUNE -> null
            Recurrence.QUOTIDIENNE -> d.plusDays(1)
            Recurrence.HEBDOMADAIRE -> d.plusWeeks(1)
            Recurrence.MENSUELLE -> d.plusMonths(1)
            Recurrence.JOURS_OUVRES -> {
                var n = d.plusDays(1)
                while (n.dayOfWeek == DayOfWeek.SATURDAY || n.dayOfWeek == DayOfWeek.SUNDAY) n = n.plusDays(1)
                n
            }
        }?.toEpochDay()
    }

    /** Copie d'une tâche récurrente pour sa prochaine occurrence. */
    fun nextInstance(task: Task, today: Long, now: Long): Task? {
        val from = maxOf(task.plannedDay ?: today, today)
        val next = nextOccurrence(from, task.recurrence) ?: return null
        val shift = next - from
        return task.copy(
            id = 0,
            status = TaskStatus.A_FAIRE,
            plannedDay = next,
            deadlineDay = task.deadlineDay?.let { it + shift },
            priorityDay = null,
            postponeCount = 0,
            resumeNote = "",
            createdAt = now,
            startedAt = null,
            completedAt = null,
        )
    }
}
