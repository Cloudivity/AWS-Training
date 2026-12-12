package fr.mycopilot.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Messages flottants : jours, heures fixes, plages horaires, fréquence et hasard borné. */
class FloatingScheduleTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val weekdays = DayOfWeek.entries.take(5).toSet()

    @Test fun parsesAndFormatsWindows() {
        val w = FloatingSchedule.parseWindows("870;540-720; ;abc")
        assertEquals(listOf(TimeWindow(540, 720), TimeWindow(870, 870)), w)
        assertEquals("540-720;870", FloatingSchedule.formatWindows(w))
        assertTrue(w[1].isFixed)
    }

    @Test fun legacyFixedTimeAndJitterBecomeAWindow() {
        assertEquals(listOf(TimeWindow(840, 870)), FloatingSchedule.windowsOf("", 840, 30))
        assertEquals(listOf(TimeWindow(600, 600)), FloatingSchedule.windowsOf("", 600, 0))
        assertEquals(listOf(TimeWindow(60, 60)), FloatingSchedule.windowsOf("60", 600, 30))
    }

    @Test fun rangeWithIntervalStaysInsideTheRange() {
        val occ = FloatingSchedule.occurrences(7, monday, listOf(TimeWindow(540, 720)), 60, randomize = true)
        assertEquals(4, occ.size) // 9 h, 10 h, 11 h, 12 h (+ décalage)
        occ.forEachIndexed { k, t -> assertTrue("$t", t in (540 + k * 60)..minOf(540 + k * 60 + 30, 720)) }
        assertEquals(listOf(540, 600, 660, 720), FloatingSchedule.occurrences(7, monday, listOf(TimeWindow(540, 720)), 60, randomize = false))
    }

    @Test fun onceInARangeIsStableForTheSameDay() {
        val a = FloatingSchedule.occurrences(3, monday, listOf(TimeWindow(840, 1020)), 0, true)
        val b = FloatingSchedule.occurrences(3, monday, listOf(TimeWindow(840, 1020)), 0, true)
        assertEquals(1, a.size)
        assertEquals(a, b) // reprogrammer ne crée pas de passage supplémentaire
        assertTrue(a.single() in 840..1020)
    }

    @Test fun nextRespectsDaysAndSkipsPastTimes() {
        val windows = listOf(TimeWindow(600, 600), TimeWindow(900, 900))
        // Lundi 11 h → lundi 15 h
        assertEquals(at(monday, 15), FloatingSchedule.next(1, weekdays, windows, 0, false, at(monday, 11), today = monday))
        // Vendredi 16 h → lundi suivant 10 h (pas le week-end)
        val friday = monday.plusDays(4)
        assertEquals(at(monday.plusDays(7), 10), FloatingSchedule.next(1, weekdays, windows, 0, false, at(friday, 16), today = friday))
        // Week-end seulement
        assertEquals(at(monday.plusDays(5), 10), FloatingSchedule.next(1, setOf(DayOfWeek.SATURDAY), windows, 0, false, at(monday, 8), today = monday))
    }

    @Test fun nextRespectsContextFilterAndEmptySettings() {
        val windows = listOf(TimeWindow(600, 600))
        val onlyThursday = { d: LocalDate -> d.dayOfWeek == DayOfWeek.THURSDAY }
        assertEquals(at(monday.plusDays(3), 10), FloatingSchedule.next(1, weekdays, windows, 0, false, at(monday, 8), today = monday, allowedOn = onlyThursday))
        assertNull(FloatingSchedule.next(1, emptySet(), windows, 0, false, at(monday, 8), today = monday))
        assertNull(FloatingSchedule.next(1, weekdays, emptyList(), 0, false, at(monday, 8), today = monday))
    }

    @Test fun describesSchedule() {
        assertEquals("En semaine · 9 h–12 h toutes les heures, 14 h 30",
            FloatingSchedule.describe(weekdays, listOf(TimeWindow(540, 720), TimeWindow(870, 870)), 60))
        assertEquals("mar., jeu. · 9 h 20", FloatingSchedule.describe(setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), listOf(TimeWindow(560, 560)), 0))
    }
}
