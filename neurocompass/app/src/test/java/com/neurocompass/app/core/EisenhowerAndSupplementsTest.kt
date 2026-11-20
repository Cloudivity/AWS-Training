package com.neurocompass.app.core

import com.neurocompass.app.data.Supplement
import com.neurocompass.app.data.SupplementIntake
import com.neurocompass.app.data.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class EisenhowerTest {
    private val today = LocalDate.of(2026, 11, 18).toEpochDay()

    @Test
    fun `quadrants et rangs`() {
        assertEquals(Quadrant.FAIRE, Quadrant.of(urgent = true, important = true))
        assertEquals(Quadrant.PLANIFIER, Quadrant.of(urgent = false, important = true))
        assertEquals(Quadrant.DELEGUER, Quadrant.of(urgent = true, important = false))
        assertEquals(Quadrant.ABANDONNER, Quadrant.of(urgent = false, important = false))
        assertTrue(Quadrant.rank(Quadrant.PLANIFIER) < Quadrant.rank(null))
        assertTrue(Quadrant.rank(null) < Quadrant.rank(Quadrant.DELEGUER))
        assertEquals(0, Eisenhower.suggestedDayOffset(Quadrant.FAIRE))
        assertNull(Eisenhower.suggestedDayOffset(Quadrant.ABANDONNER))
    }

    @Test
    fun `suggestion seulement s'il y a des indices`() {
        assertNull(Eisenhower.suggest(Task(title = "Rien de particulier"), today))
        assertEquals(Quadrant.FAIRE, Eisenhower.suggest(Task(title = "x", deadlineDay = today + 1, importance = Importance.HAUTE), today))
        assertEquals(Quadrant.PLANIFIER, Eisenhower.suggest(Task(title = "x", isEssential = true), today))
        assertEquals(Quadrant.DELEGUER, Eisenhower.suggest(Task(title = "x", plannedDay = today), today))
    }

    @Test
    fun `matrice et priorite du moteur`() {
        val tasks = listOf(
            Task(id = 1, title = "Abandon", quadrant = Quadrant.ABANDONNER, createdAt = 1),
            Task(id = 2, title = "Planifier", quadrant = Quadrant.PLANIFIER, createdAt = 2),
            Task(id = 3, title = "Libre", createdAt = 3),
            Task(id = 4, title = "Faire", quadrant = Quadrant.FAIRE, createdAt = 4),
            Task(id = 5, title = "Faite", quadrant = Quadrant.FAIRE, status = TaskStatus.FAITE),
        )
        val m = Eisenhower.matrix(tasks, today)
        assertEquals(listOf(4L), m[Quadrant.FAIRE]!!.map { it.id })
        assertEquals(listOf(3L), m[null]!!.map { it.id })
        val order = AdaptiveEngine.candidateTasks(AdaptiveEngine.Input(today = today, nowMinutes = 600, dayType = DayType.TELETRAVAIL, checkIn = null, tasks = tasks)).map { it.id }
        assertEquals(listOf(4L, 2L, 3L, 1L), order)
    }
}

class SupplementScheduleTest {
    private val zone = ZoneId.systemDefault()
    private val wednesday = LocalDate.of(2026, 11, 18)
    private val day = wednesday.toEpochDay()
    private fun ms(d: LocalDate, m: Int) = d.atStartOfDay(zone).plusMinutes(m.toLong()).toInstant().toEpochMilli()

    private val vitD = Supplement(id = 1, name = "Vitamine D", times = "480")
    private val mag = Supplement(id = 2, name = "Magnésium", times = "480,1200", days = "MONDAY,FRIDAY")

    @Test
    fun `prises du jour et statuts`() {
        val doses = SupplementSchedule.dosesFor(day, listOf(vitD, mag), emptyList())
        assertEquals("magnésium seulement lundi et vendredi", listOf("Vitamine D"), doses.map { it.supplement.name })
        assertEquals(SupplementSchedule.DoseStatus.A_VENIR, doses[0].status(day, 7 * 60))
        assertEquals(SupplementSchedule.DoseStatus.A_CONFIRMER, doses[0].status(day, 9 * 60))
        val taken = SupplementSchedule.dosesFor(day, listOf(vitD), listOf(SupplementIntake(supplementId = 1, epochDay = day, timeMinutes = 480, status = IntakeStatus.PRIS, confirmedAt = 0)))
        assertEquals(SupplementSchedule.DoseStatus.PRIS, taken[0].status(day, 9 * 60))
        assertEquals("lun ven", SupplementSchedule.daysLabel(mag))
        assertEquals("tous les jours", SupplementSchedule.daysLabel(vitD))
    }

    @Test
    fun `prochain rappel en sautant les jours non prevus`() {
        val next = SupplementSchedule.nextReminder(listOf(mag), emptyList(), ms(wednesday, 600), zone)!!
        val friday = wednesday.plusDays(2)
        assertEquals(ms(friday, 480), next.first)
        assertEquals(listOf(SupplementSchedule.Slot(2, friday.toEpochDay(), 480)), next.second)
        assertNull(SupplementSchedule.nextReminder(listOf(vitD.copy(remindersEnabled = false)), emptyList(), ms(wednesday, 0), zone))
        val together = SupplementSchedule.nextReminder(listOf(vitD, mag.copy(days = "")), emptyList(), ms(wednesday, 0), zone)!!
        assertEquals("deux compléments à la même heure", 2, together.second.size)
    }

    @Test
    fun `repere descriptif sur la periode`() {
        val intakes = listOf(
            SupplementIntake(supplementId = 1, epochDay = day - 1, timeMinutes = 480, status = IntakeStatus.PRIS, confirmedAt = 0),
            SupplementIntake(supplementId = 1, epochDay = day, timeMinutes = 480, status = IntakeStatus.NON_PRIS, confirmedAt = 0),
        )
        assertEquals(1 to 3, SupplementSchedule.adherence(day - 2, day, listOf(vitD), intakes))
        assertEquals(listOf(480, 1200), SupplementSchedule.parseTimes("1200, 480,abc,9999,480"))
    }
}
