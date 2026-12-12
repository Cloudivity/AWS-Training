package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.Priority
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.widget.TasksWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetContentTest {
    private val today = 20_000L

    @Test
    fun todayTasksComeInTheOrderOfTodayWithoutSubtasksOrWaitingOnes() {
        val tasks = listOf(
            TaskEntity(id = 1, title = "Sans date"),
            TaskEntity(id = 2, title = "Échéance du jour", dueDate = today, dueTime = 14 * 60 + 30),
            TaskEntity(id = 3, title = "Priorité", priorityDay = today),
            TaskEntity(id = 4, title = "En retard", dueDate = today - 3, priority = Priority.HAUTE),
            TaskEntity(id = 5, title = "En cours", status = TaskStatus.EN_COURS),
            TaskEntity(id = 6, title = "Reprise", resumeNote = "Relire le paragraphe 2", resumeAt = 5),
            TaskEntity(id = 7, title = "Sous-tâche", parentId = 3, dueDate = today),
            TaskEntity(id = 8, title = "En attente", status = TaskStatus.EN_ATTENTE, dueDate = today),
            TaskEntity(id = 9, title = "Hier", dueDate = today - 1),
            TaskEntity(id = 10, title = "Terminée", status = TaskStatus.TERMINEE, dueDate = today),
        )
        val list = WidgetContent.tasks(tasks, today, maskSensitive = true)
        assertEquals(listOf(3L, 4L, 9L, 2L, 5L, 6L), list.map { it.id })
        assertEquals(
            listOf("Priorité du jour", "En retard de 3 jours", "En retard d'un jour", "Aujourd'hui à 14 h 30", "En cours", "↪ Relire le paragraphe 2"),
            list.map { it.detail },
        )
    }

    @Test
    fun sensitiveSpacesAreMaskedOnTheHomeScreenWhenProtected() {
        val t = TaskEntity(id = 1, title = "Prise de sang", space = Space.SANTE, dueDate = today, resumeNote = "Appeler le labo")
        val masked = WidgetContent.tasks(listOf(t), today, maskSensitive = true).single()
        assertEquals("Tâche privée (Santé)", masked.title)
        assertEquals("Aujourd'hui", masked.detail)
        assertTrue(masked.masked)
        val shown = WidgetContent.tasks(listOf(t), today, maskSensitive = false).single()
        assertEquals("Prise de sang", shown.title)
        assertEquals("↪ Appeler le labo", shown.detail)
        assertFalse(WidgetContent.tasks(listOf(t.copy(space = Space.TRAVAIL)), today, true).single().masked)
    }

    @Test
    fun worryLineGivesOnlyTheCountAndWhenToReadThem() {
        assertEquals("Aucun souci en attente", WidgetContent.worryLine(0, 18 * 60, 15, true, 10 * 60))
        assertEquals("1 souci en attente · relecture à 18 h", WidgetContent.worryLine(1, 18 * 60, 15, true, 10 * 60))
        assertEquals("3 soucis en attente · c'est le moment : 15 min pour relire", WidgetContent.worryLine(3, 18 * 60, 15, true, 18 * 60 + 5))
        assertEquals("3 soucis en attente · relecture demain à 18 h", WidgetContent.worryLine(3, 18 * 60, 15, true, 20 * 60))
        assertEquals("2 soucis en attente · relecture quand vous voulez", WidgetContent.worryLine(2, 18 * 60, 15, false, 10 * 60))
    }

    @Test
    fun brainDumpLineAndRowsThatFit() {
        assertEquals("Rien à trier", WidgetContent.brainDumpLine(0))
        assertEquals("1 élément à trier", WidgetContent.brainDumpLine(1))
        assertEquals("4 éléments à trier", WidgetContent.brainDumpLine(4))
        assertEquals(1, TasksWidgetProvider.rowsFor(110, undoShown = false))
        assertEquals(3, TasksWidgetProvider.rowsFor(250, undoShown = false))
        assertEquals(2, TasksWidgetProvider.rowsFor(250, undoShown = true))
        assertEquals(8, TasksWidgetProvider.rowsFor(2_000, undoShown = false))
        // 2 × 2 : lignes compactes.
        assertTrue(TasksWidgetProvider.isCompact(TasksWidgetProvider.DEFAULT_WIDTH_DP))
        assertFalse(TasksWidgetProvider.isCompact(300))
        assertEquals(2, TasksWidgetProvider.rowsFor(180, undoShown = false, compact = true))
        assertEquals(1, TasksWidgetProvider.rowsFor(180, undoShown = true, compact = true))
        assertEquals(3, TasksWidgetProvider.rowsFor(220, undoShown = false, compact = true))
    }
}
