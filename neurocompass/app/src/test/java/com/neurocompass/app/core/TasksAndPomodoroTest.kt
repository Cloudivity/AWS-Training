package com.neurocompass.app.core

import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.data.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PomodoroRulesTest {
    @Test
    fun `phase suivante et pause longue`() {
        assertEquals(PomodoroPhase.SHORT_BREAK, Pomodoro.nextPhase(PomodoroPhase.FOCUS, 1, 4))
        assertEquals(PomodoroPhase.LONG_BREAK, Pomodoro.nextPhase(PomodoroPhase.FOCUS, 4, 4))
        assertEquals(PomodoroPhase.FOCUS, Pomodoro.nextPhase(PomodoroPhase.LONG_BREAK, 4, 4))
    }

    @Test
    fun `temps restant selon l etat`() {
        val idle = PomodoroState(focusMinutes = 20)
        assertEquals(20 * 60_000L, Pomodoro.remainingMillis(idle, 0))
        val running = idle.copy(running = true, endsAt = 100_000)
        assertEquals(40_000L, Pomodoro.remainingMillis(running, 60_000))
        assertEquals(0L, Pomodoro.remainingMillis(running, 500_000))
        assertEquals(5_000L, Pomodoro.remainingMillis(idle.copy(pausedRemainingMs = 5_000), 0))
        assertEquals("1:05", Pomodoro.format(65_000))
    }

    @Test
    fun `duree suggeree selon le mode`() {
        assertEquals(10, Pomodoro.suggestedFocusMinutes(DayMode.PRESERVATION))
        assertNull(Pomodoro.suggestedFocusMinutes(DayMode.PAUSE))
        Pomodoro.presets.forEach { p ->
            val s = Pomodoro.sanitize(PomodoroState(focusMinutes = p.focus, shortBreakMinutes = p.shortBreak, longBreakMinutes = p.longBreak, sessionsBeforeLongBreak = p.every))
            assertEquals("préréglage ${p.name} dans les bornes", p.focus, s.focusMinutes)
        }
    }
}

class TaskQueriesTest {
    private val today = LocalDate.of(2026, 11, 18).toEpochDay() // mercredi

    private fun t(id: Long, title: String, planned: Long? = null, importance: Int = 2, status: TaskStatus = TaskStatus.A_FAIRE, deadline: Long? = null, notes: String = "") =
        Task(id = id, title = title, plannedDay = planned, importance = importance, status = status, deadlineDay = deadline, notes = notes, createdAt = id)

    private val tasks = listOf(
        t(1, "Ancienne", planned = today - 3),
        t(2, "Du jour", planned = today),
        t(3, "Demain", planned = today + 1),
        t(4, "Lointaine", planned = today + 20),
        t(5, "Sans date"),
        t(6, "Échéance du jour", deadline = today),
        t(7, "Faite", planned = today, status = TaskStatus.FAITE),
        t(8, "Haute", planned = today, importance = 3),
    )

    @Test
    fun `vue aujourd hui avec section a reprendre neutre`() {
        val s = TaskQueries.sections(tasks, TaskQueries.View.AUJOURDHUI, today)
        assertEquals(listOf(TaskQueries.SECTION_TO_RESUME, "Aujourd'hui"), s.map { it.title })
        assertEquals(listOf(1L), s[0].tasks.map { it.id })
        assertEquals("la tâche importante passe en premier", 8L, s[1].tasks.first().id)
        assertTrue(s[1].tasks.any { it.id == 6L })
        assertTrue(s.none { sec -> sec.title.contains("retard", ignoreCase = true) })
    }

    @Test
    fun `vues a venir, sans date, terminees et recherche`() {
        val upcoming = TaskQueries.sections(tasks, TaskQueries.View.A_VENIR, today)
        assertEquals(listOf("Demain", "Plus tard"), upcoming.map { it.title })
        assertEquals(listOf(5L), TaskQueries.sections(tasks, TaskQueries.View.SANS_DATE, today).single().tasks.map { it.id })
        assertEquals(listOf(7L), TaskQueries.sections(tasks, TaskQueries.View.TERMINEES, today).single().tasks.map { it.id })
        val found = TaskQueries.sections(tasks + t(9, "Rédiger", notes = "synthèse DAT-G"), TaskQueries.View.TOUTES, today, query = "synthese")
        assertEquals(listOf(9L), found.flatMap { it.tasks }.map { it.id })
    }

    @Test
    fun `recurrence et occurrence suivante`() {
        val friday = LocalDate.of(2026, 11, 20).toEpochDay()
        assertEquals(LocalDate.of(2026, 11, 23).toEpochDay(), TaskQueries.nextOccurrence(friday, Recurrence.JOURS_OUVRES))
        assertEquals(friday + 7, TaskQueries.nextOccurrence(friday, Recurrence.HEBDOMADAIRE))
        assertNull(TaskQueries.nextOccurrence(friday, Recurrence.AUCUNE))
        val weekly = Task(id = 3, title = "Point hebdo", plannedDay = today, deadlineDay = today + 1, recurrence = Recurrence.HEBDOMADAIRE, status = TaskStatus.FAITE, postponeCount = 2)
        val next = TaskQueries.nextInstance(weekly, today, 99)!!
        assertEquals(0L, next.id)
        assertEquals(today + 7, next.plannedDay)
        assertEquals(today + 8, next.deadlineDay)
        assertEquals(TaskStatus.A_FAIRE, next.status)
        assertEquals(0, next.postponeCount)
    }
}
