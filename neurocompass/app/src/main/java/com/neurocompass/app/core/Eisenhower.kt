package com.neurocompass.app.core

import com.neurocompass.app.data.Task

/** Outils autour de la matrice d'Eisenhower. */
object Eisenhower {

    /**
     * Suggestion de quadrant pour une tâche non classée, à partir de ses informations
     * (échéance proche ou date passée → urgent ; importance haute, essentielle ou priorité → important).
     * Retourne null s'il n'y a aucun indice : on ne devine pas.
     */
    fun suggest(task: Task, today: Long): Quadrant? {
        val urgent = (task.deadlineDay != null && task.deadlineDay <= today + 2) ||
            (task.plannedDay != null && task.plannedDay <= today)
        val important = task.importance >= Importance.HAUTE || task.isEssential || task.priorityDay != null
        if (!urgent && !important) return null
        return Quadrant.of(urgent, important)
    }

    /** Tâches ouvertes (hors sous-étapes) regroupées par quadrant ; clé null = non classées. */
    fun matrix(tasks: List<Task>, today: Long): Map<Quadrant?, List<Task>> {
        val open = tasks.filter { it.status.isOpen && it.parentId == null }
            .sortedWith(TaskQueries.comparator(TaskQueries.Sort.PRIORITE, today))
        return (Quadrant.entries.map { it as Quadrant? } + null).associateWith { q -> open.filter { it.quadrant == q } }
    }

    /** Date proposée selon le quadrant lors de la transformation d'une pensée en tâche (décalage en jours). */
    fun suggestedDayOffset(q: Quadrant?): Int? = when (q) {
        Quadrant.FAIRE, Quadrant.DELEGUER -> 0
        Quadrant.PLANIFIER -> 3
        Quadrant.ABANDONNER, null -> null
    }
}
