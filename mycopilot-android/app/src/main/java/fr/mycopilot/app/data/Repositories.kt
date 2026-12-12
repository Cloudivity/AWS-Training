package fr.mycopilot.app.data

import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.Recurrence
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.RecurrenceRules
import fr.mycopilot.app.notify.ReminderEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.time.LocalDate

/** Annulation de la dernière action (TASK-04, VOICE-04). */
data class UndoEvent(val label: String, val undo: suspend () -> Unit)

class UndoBus {
    private val _events = MutableSharedFlow<UndoEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UndoEvent> = _events.asSharedFlow()
    fun offer(label: String, undo: suspend () -> Unit) { _events.tryEmit(UndoEvent(label, undo)) }
}

/** Tâches : historique des changements, récurrence, rappels. */
class TaskRepository(private val db: AppDatabase, private val reminders: ReminderEngine, private val undo: UndoBus) {

    suspend fun get(id: Long) = db.tasks().get(id)

    suspend fun save(task: TaskEntity, offerUndo: Boolean = false): Long {
        val before = if (task.id != 0L) db.tasks().get(task.id) else null
        val now = System.currentTimeMillis()
        val note = task.resumeNote.trim()
        val resumeAt = if (note != (before?.resumeNote ?: "")) (if (note.isBlank()) null else now) else task.resumeAt
        val toSave = task.copy(updatedAt = now, title = task.title.trim(), resumeNote = note, resumeAt = resumeAt)
        val id = db.tasks().upsert(toSave).let { if (it == -1L || it == 0L) task.id else it }
        val saved = toSave.copy(id = id)
        val text = if (before == null) "Créée (${saved.status.label})" else diff(before, saved)
        if (text.isNotBlank()) db.history().insert(HistoryEntity(entityType = "task", entityId = id, text = text))
        reminders.scheduleTask(saved)
        if (offerUndo) {
            if (before == null) undo.offer("Tâche créée") { delete(saved) }
            else undo.offer("Tâche modifiée") { db.tasks().upsert(before); reminders.scheduleTask(before) }
        }
        return id
    }

    /** Change le statut ; renvoie l'identifiant de l'occurrence suivante créée (tâche récurrente terminée), s'il y en a une. */
    suspend fun setStatus(task: TaskEntity, status: TaskStatus, offerUndo: Boolean = false): Long? {
        val now = System.currentTimeMillis()
        val updated = task.copy(status = status, completedAt = if (status == TaskStatus.TERMINEE) now else null, updatedAt = now)
        db.tasks().upsert(updated)
        db.history().insert(HistoryEntity(entityType = "task", entityId = task.id, text = "Statut : ${task.status.label} → ${status.label}"))
        reminders.scheduleTask(updated)
        var nextId: Long? = null
        // TASK-07 : l'occurrence suivante est créée quand l'occurrence courante est terminée ou annulée.
        if (!status.isOpen && task.status.isOpen && task.recurrence != Recurrence.AUCUNE) {
            val base = task.dueDate?.let { LocalDate.ofEpochDay(it) } ?: Dates.today()
            RecurrenceRules.next(base, task.recurrence)?.let { next ->
                nextId = db.tasks().upsert(
                    task.copy(
                        id = 0, status = TaskStatus.A_FAIRE, dueDate = next.toEpochDay(), completedAt = null,
                        seriesId = task.seriesId ?: task.id, priorityDay = null, plannedStart = null,
                        ignoredCount = 0, postponeCount = 0, createdAt = now, updatedAt = now,
                    )
                )
                db.history().insert(HistoryEntity(entityType = "task", entityId = task.id, text = "Occurrence suivante créée pour le ${Dates.formatDay(next.toEpochDay())}", automatic = true))
                db.tasks().get(nextId!!)?.let { reminders.scheduleTask(it) }
            }
        }
        val created = nextId
        if (offerUndo) undo.offer("${status.label} : ${task.title}") { restore(task, created) }
        return created
    }

    /** Annule un changement de statut : la tâche revient telle quelle et l'occurrence suivante créée entre-temps disparaît. */
    suspend fun restore(task: TaskEntity, nextId: Long?) {
        db.tasks().upsert(task)
        nextId?.let { id -> db.tasks().get(id)?.let { db.tasks().delete(it) } }
        reminders.scheduleTask(task)
    }

    /** « Où en étais-je ? » : note la prochaine étape d'une tâche, pour la retrouver à la reprise. */
    suspend fun setResumeNote(taskId: Long, note: String) {
        val t = db.tasks().get(taskId) ?: return
        if (t.resumeNote == note.trim()) return
        save(t.copy(resumeNote = note))
    }

    /** Commencer : une tâche à faire passe « En cours » (sans changer les autres statuts). */
    suspend fun markStarted(taskId: Long) {
        val t = db.tasks().get(taskId) ?: return
        if (t.status == TaskStatus.A_FAIRE || t.status == TaskStatus.A_TRAITER) save(t.copy(status = TaskStatus.EN_COURS))
    }

    suspend fun postpone(task: TaskEntity, days: Long = 1) {
        val base = maxOf(task.dueDate ?: Dates.todayEpoch(), Dates.todayEpoch())
        save(task.copy(dueDate = base + days, postponeCount = task.postponeCount + 1, priorityDay = null), offerUndo = true)
    }

    suspend fun delete(task: TaskEntity) {
        reminders.cancel(fr.mycopilot.app.notify.ReminderKind.TASK, task.id)
        reminders.cancel(fr.mycopilot.app.notify.ReminderKind.FOLLOWUP, task.id)
        db.tasks().delete(task)
    }

    private fun diff(a: TaskEntity, b: TaskEntity): String = buildList {
        if (a.title != b.title) add("Titre modifié")
        if (a.status != b.status) add("Statut : ${a.status.label} → ${b.status.label}")
        if (a.dueDate != b.dueDate) add("Échéance : ${a.dueDate?.let { Dates.formatDay(it) } ?: "—"} → ${b.dueDate?.let { Dates.formatDay(it) } ?: "—"}")
        if (a.priority != b.priority) add("Priorité : ${a.priority.label} → ${b.priority.label}")
        if (a.projectId != b.projectId) add("Projet modifié")
        if (a.waitingFor != b.waitingFor || a.followUpDate != b.followUpDate) add("Relance : ${b.waitingFor.ifBlank { "—" }} ${b.followUpDate?.let { Dates.formatDay(it) } ?: ""}".trim())
        if (a.followUpSuspended != b.followUpSuspended) add(if (b.followUpSuspended) "Relance suspendue" else "Relance réactivée")
        if (a.priorityDay != b.priorityDay) add(if (b.priorityDay != null) "Ajoutée aux priorités du jour" else "Retirée des priorités du jour")
        if (a.recurrence != b.recurrence) add("Récurrence : ${b.recurrence.label}")
        if (a.description != b.description) add("Description modifiée")
        if (a.resumeNote != b.resumeNote) add(if (b.resumeNote.isBlank()) "Point de reprise effacé" else "Point de reprise : ${b.resumeNote}")
    }.joinToString(" ; ")
}
