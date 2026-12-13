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

    @Test fun eachRangeHasItsOwnFrequencyInMinutes() {
        val w = FloatingSchedule.parseWindows("870/15;540-600/20;840-960;J/45")
        assertEquals(listOf(TimeWindow.wholeDay(45), TimeWindow(540, 600, 20), TimeWindow(840, 960), TimeWindow(870, 870)), w)
        assertTrue(w[0].allDay && !w[0].isFixed)
        assertEquals("J/45;540-600/20;840-960;870", FloatingSchedule.formatWindows(w))
        // La plage sans fréquence propre (v2) prend celle du message : ici toutes les heures.
        val occ = FloatingSchedule.occurrences(1, monday, w.drop(1), 60, randomize = false)
        assertEquals(listOf(540, 560, 580, 600, 840, 870, 900, 960), occ)
        // Fréquence saisie à la main : toutes les 25 minutes, décalage borné à la moitié.
        val r = FloatingSchedule.occurrences(9, monday, listOf(TimeWindow(600, 700, 25)), 0, randomize = true)
        assertEquals(5, r.size)
        r.forEachIndexed { k, t -> assertTrue("$t", t in (600 + k * 25)..minOf(600 + k * 25 + 12, 700)) }
        assertEquals("toutes les 25 min", FloatingSchedule.frequencyLabel(25))
        assertEquals("toutes les 90 min", FloatingSchedule.frequencyLabel(90))
        assertEquals("toutes les 2 h", FloatingSchedule.frequencyLabel(120))
        assertTrue(FloatingSchedule.isValidInterval(5) && FloatingSchedule.isValidInterval(720))
        assertTrue(!FloatingSchedule.isValidInterval(4) && !FloatingSchedule.isValidInterval(721) && !FloatingSchedule.isValidInterval(null))
    }

    @Test fun wholeDayCoversWakingHoursOnly() {
        val waking = FloatingSchedule.wakingHours(21 * 60 + 30, 7 * 60)
        assertEquals(listOf(TimeWindow(420, 21 * 60 + 29)), waking)
        assertEquals(FloatingSchedule.ALL_HOURS, FloatingSchedule.wakingHours(0, 0))
        assertEquals(listOf(TimeWindow(0, 779), TimeWindow(840, 1439)), FloatingSchedule.wakingHours(13 * 60, 14 * 60))
        assertEquals("De 7 h à 21 h 30, en dehors des heures silencieuses", FloatingSchedule.wakingLabel(21 * 60 + 30, 7 * 60))

        // Toutes les 3 h de 7 h à 21 h 30 : 7 h, 10 h, 13 h, 16 h, 19 h.
        val day = listOf(TimeWindow.wholeDay(180))
        assertEquals(listOf(420, 600, 780, 960, 1140), FloatingSchedule.occurrences(4, monday, day, 0, randomize = false, wholeDay = waking))
        FloatingSchedule.occurrences(4, monday, day, 0, randomize = true, wholeDay = waking).forEach { assertTrue("$it", it in 420..1289) }
        // Une fois dans la journée : un seul passage, jamais pendant les heures silencieuses.
        val once = FloatingSchedule.occurrences(4, monday, listOf(TimeWindow.wholeDay(0)), 0, randomize = true, wholeDay = waking)
        assertEquals(1, once.size)
        assertTrue(once.single() in 420..1289)
        // Lundi 22 h → mardi 7 h.
        assertEquals(at(monday.plusDays(1), 7), FloatingSchedule.next(4, weekdays, day, 0, false, at(monday, 22), today = monday, wholeDay = waking))
        assertEquals("Tous les jours · journée entière toutes les 3 h", FloatingSchedule.describe(DayOfWeek.entries.toSet(), day, 0))
        assertEquals("En semaine · 9 h–10 h toutes les 20 min, 14 h–16 h une fois",
            FloatingSchedule.describe(weekdays, listOf(TimeWindow(540, 600, 20), TimeWindow(840, 960, 0)), 60))
    }

    @Test fun dailyLoadCountsPassagesAndTheClosestGap() {
        assertEquals(7 to 30, FloatingSchedule.dailyLoad(listOf(TimeWindow(540, 720, 30)), 0))
        assertEquals(1 to null, FloatingSchedule.dailyLoad(listOf(TimeWindow(600, 600)), 0))
        assertEquals(29 to 30, FloatingSchedule.dailyLoad(listOf(TimeWindow.wholeDay(30)), 0, FloatingSchedule.wakingHours(21 * 60 + 30, 7 * 60)))
    }
}
