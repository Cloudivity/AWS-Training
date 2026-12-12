package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus

/** Une ligne du widget « Tâches du jour ». */
data class WidgetTask(val id: Long, val title: String, val detail: String, val masked: Boolean)

/**
 * Contenu des widgets de l'écran d'accueil. L'écran d'accueil se voit sans déverrouiller l'application :
 * les espaces sensibles sont masqués et les soucis ne sont jamais affichés, seulement comptés.
 */
object WidgetContent {
    /**
     * Tâches du jour, dans l'ordre d'Aujourd'hui : priorités du jour, échéances dépassées ou du jour, tâches en cours,
     * puis tâches avec un point de reprise. Sans les sous-tâches ni les tâches en attente d'un tiers.
     */
    fun tasks(open: List<TaskEntity>, todayEpoch: Long, maskSensitive: Boolean): List<WidgetTask> {
        val candidates = open.filter { it.status.isOpen && it.status != TaskStatus.EN_ATTENTE && it.parentId == null }
        val seen = mutableSetOf<Long>()
        val ordered = mutableListOf<TaskEntity>()
        fun take(list: List<TaskEntity>) = list.forEach { if (seen.add(it.id)) ordered += it }
        take(candidates.filter { it.priorityDay == todayEpoch }.sortedBy { it.plannedStart ?: Long.MAX_VALUE })
        take(
            candidates.filter { it.dueDate != null && it.dueDate <= todayEpoch }
                .sortedWith(compareBy<TaskEntity> { it.dueDate }.thenByDescending { it.priority.weight }.thenBy { it.dueTime ?: Int.MAX_VALUE }),
        )
        take(candidates.filter { it.status == TaskStatus.EN_COURS }.sortedByDescending { it.updatedAt })
        take(candidates.filter { it.resumeNote.isNotBlank() }.sortedByDescending { it.resumeAt ?: 0 })
        return ordered.map { t ->
            val masked = maskSensitive && t.space.sensitive
            WidgetTask(
                id = t.id,
                title = displayTitle(t, maskSensitive),
                detail = detail(t, todayEpoch, masked),
                masked = masked,
            )
        }
    }

    /** Titre affichable sur l'écran d'accueil : masqué pour les espaces santé, finances et coaching si demandé. */
    fun displayTitle(t: TaskEntity, maskSensitive: Boolean): String =
        if (maskSensitive && t.space.sensitive) "Tâche privée (${t.space.label})" else t.title

    private fun detail(t: TaskEntity, todayEpoch: Long, masked: Boolean): String {
        val reason = when {
            t.dueDate != null && t.dueDate < todayEpoch -> {
                val days = todayEpoch - t.dueDate
                if (days == 1L) "En retard d'un jour" else "En retard de $days jours"
            }
            t.dueDate == todayEpoch -> "Aujourd'hui" + (t.dueTime?.let { " à ${Dates.formatTime(it)}" } ?: "")
            t.priorityDay == todayEpoch -> "Priorité du jour"
            t.status == TaskStatus.EN_COURS -> "En cours"
            else -> "À reprendre"
        }
        // Le point de reprise dit quoi faire : plus utile que la raison, sauf pour une tâche masquée.
        return if (!masked && t.resumeNote.isNotBlank()) "↪ ${t.resumeNote}" else reason
    }

    fun brainDumpLine(pending: Int): String = when (pending) {
        0 -> "Rien à trier : la tête est vide"
        1 -> "1 élément à trier"
        else -> "$pending éléments à trier"
    }

    /**
     * Ligne d'état du moment soucis. [nowMin] et [worryMin] en minutes depuis minuit.
     * Jamais le contenu des soucis : seulement leur nombre et l'heure de relecture.
     */
    fun worryLine(pending: Int, worryMin: Int, durationMin: Int, enabled: Boolean, nowMin: Int): String {
        if (pending == 0) return "Aucun souci en attente"
        val count = if (pending == 1) "1 souci en attente" else "$pending soucis en attente"
        if (!enabled) return "$count · relecture quand vous voulez"
        val time = Dates.formatTime(worryMin)
        return when {
            nowMin < worryMin -> "$count · relecture à $time"
            nowMin < worryMin + durationMin -> "$count · c'est le moment : $durationMin min pour relire"
            else -> "$count · relecture demain à $time"
        }
    }
}
