package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.CheckInEntity
import fr.mycopilot.app.data.db.Priority
import fr.mycopilot.app.data.db.Recurrence
import fr.mycopilot.app.data.db.SupportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanningTest {
    private val today = LocalDate.of(2026, 12, 15).toEpochDay()

    /** REC-02 : dix tâches et un agenda chargé → trois priorités au plus, aucun chevauchement. */
    @Test fun recette02() {
        val tasks = (1..10).map { i ->
            PlanTask(i.toLong(), "Tâche $i", estimateMin = listOf(15, 25, 45, 60)[i % 4],
                priority = if (i % 3 == 0) Priority.HAUTE else Priority.NORMALE, dueDate = if (i % 2 == 0) today else null)
        }
        val busy = listOf(
            Busy("Réunion projet", 9 * 60, 10 * 60),
            Busy("Comité", 10 * 60 + 30, 12 * 60),
            Busy("Déjeuner", 12 * 60, 13 * 60, BusyKind.PROTEGE),
            Busy("Atelier", 14 * 60, 16 * 60),
            Busy("Point équipe", 16 * 60 + 15, 17 * 60),
        )
        val plan = Planner.plan(tasks, busy, PlannerParams(dayStartMin = 8 * 60, dayEndMin = 18 * 60), today)
        assertTrue(plan.priorities.size <= 3)
        val sorted = plan.slots.sortedBy { it.startMin }
        for (i in 1 until sorted.size) assertTrue("chevauchement ${sorted[i - 1]} / ${sorted[i]}", sorted[i].startMin >= sorted[i - 1].endMin)
        // Marges préservées autour des réunions
        plan.slots.filter { it.kind == SlotKind.TACHE }.forEach { t ->
            busy.forEach { b -> assertFalse(t.startMin < b.endMin + 10 && t.endMin > b.startMin - 10) }
        }
    }

    @Test fun lightModeKeepsShortActionsOnly() {
        val tasks = listOf(
            PlanTask(1, "Long", 90, Priority.CRITIQUE, today),
            PlanTask(2, "Court", 10, Priority.NORMALE, null),
        )
        val plan = Planner.plan(tasks, emptyList(), PlannerParams(maxPriorities = 1, lightMode = true), today)
        assertEquals(listOf(2L), plan.priorities.map { it.id })
    }

    @Test fun overdueAndFlaggedFirst() {
        val ranked = Planner.rank(listOf(
            PlanTask(1, "A", 25, Priority.CRITIQUE, null),
            PlanTask(2, "B", 25, Priority.BASSE, today - 2),
            PlanTask(3, "C", 25, Priority.BASSE, null, flagged = true),
        ), today)
        assertEquals(listOf(3L, 2L, 1L), ranked.map { it.id })
    }

    /** Recette additionnelle §25 : fatigue 9/10 → Préservation suggérée. */
    @Test fun fatigueNineSuggestsPreservation() {
        val advice = SupportModeAdvisor.advise(CheckInEntity(fatigue = 9))
        assertEquals(SupportMode.PRESERVATION, advice.mode)
        assertEquals(1, advice.mode.maxPriorities)
    }

    @Test fun missingValuesAreNotZero() {
        val advice = SupportModeAdvisor.advise(CheckInEntity(energy = 8, concentration = 8))
        assertEquals(SupportMode.CONSOLIDATION, advice.mode)
    }

    @Test fun recurrence() {
        val fri = LocalDate.of(2026, 12, 18)
        assertEquals(LocalDate.of(2026, 12, 21), RecurrenceRules.next(fri, Recurrence.JOURS_OUVRES))
        assertEquals(LocalDate.of(2027, 1, 18), RecurrenceRules.next(fri, Recurrence.MENSUELLE))
    }

    @Test fun firstStepForDat() {
        assertEquals("Ouvrir le document et écrire trois points.", FirstSteps.suggest("Terminer le DAT"))
        assertEquals(3, FirstSteps.graded("Terminer le DAT").size)
    }

    @Test fun icsRoundTrip() {
        val e = Ics.IcsEvent("u1", "Réunion; projet, Citrix", 1_765_789_200_000, 1_765_792_800_000, "Salle 2", "Ligne 1\nLigne 2")
        val parsed = Ics.parse(Ics.export(listOf(e))).single()
        assertEquals(e, parsed)
    }

    @Test fun dayDefaults() {
        val week = DayDefaults.decode(DayDefaults.encode(DayDefaults.DEFAULT_WEEK))
        assertEquals(DayDefaults.DEFAULT_WEEK, week)
        assertEquals(fr.mycopilot.app.data.db.DayContext.SUR_SITE, DayDefaults.contextFor(LocalDate.of(2026, 12, 15)))
    }
}
