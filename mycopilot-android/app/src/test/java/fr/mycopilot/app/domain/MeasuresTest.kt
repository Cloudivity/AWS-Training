package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.WeightEntity
import fr.mycopilot.app.ui.health.niceTicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuresTest {

    @Test
    fun numbersAreReadAndWrittenTheFrenchWay() {
        assertEquals(72.4, Num.parse("72,4")!!, 1e-9)
        assertEquals(72.4, Num.parse(" 72.4 ")!!, 1e-9)
        assertEquals(1250.0, Num.parse("1 250")!!, 1e-9)
        assertEquals(1250.0, Num.parse("1 250")!!, 1e-9)
        assertNull(Num.parse(""))
        assertNull(Num.parse("abc"))
        assertNull(Num.parse("12,3,4"))

        assertEquals("72,4", Num.format(72.4))
        assertEquals("1", Num.format(1.0))
        assertEquals("0,95", Num.format(0.95))
        assertEquals("1,234", Num.format(1.2341, 3))
        assertEquals("1,23", Num.format(1.2341))
        assertEquals("0", Num.format(-0.001))

        assertEquals("+0,8", Num.signed(0.8))
        assertEquals("−1,2", Num.signed(-1.24))
        assertEquals("0", Num.signed(0.01))
    }

    @Test
    fun weightKeepsTheLastWeighInOfTheDayAndAveragesOverSevenDays() {
        val entries = listOf(
            WeightEntity(day = 10, kg = 73.0, at = 1),
            WeightEntity(day = 10, kg = 72.0, at = 2), // pesée plus récente le même jour : c'est elle qui compte
            WeightEntity(day = 12, kg = 74.0, at = 3),
            WeightEntity(day = 20, kg = 70.0, at = 4),
        )
        val daily = WeightStats.daily(entries)
        assertEquals(listOf(10L, 12L, 20L), daily.map { it.day })
        assertEquals(72.0, daily.first().kg, 1e-9)

        val avg = WeightStats.movingAverage(daily)
        assertEquals(72.0, avg[0].kg, 1e-9)
        assertEquals(73.0, avg[1].kg, 1e-9) // jours 10 et 12
        assertEquals(70.0, avg[2].kg, 1e-9) // jour 20 seul : les jours 10 et 12 sont hors fenêtre
    }

    @Test
    fun changeNeedsEnoughHistory() {
        val points = (0L..40L).map { WeightPoint(it, 80.0 - it * 0.1) }
        val change = WeightStats.change(points)!!
        assertEquals(-3.0, change, 1e-6)
        assertNull(WeightStats.change(points.take(20)))
        assertNull(WeightStats.change(emptyList()))
        assertTrue(WeightStats.isPlausible(72.4))
        assertFalse(WeightStats.isPlausible(724.0))
        assertFalse(WeightStats.isPlausible(7.24))
    }

    @Test
    fun labResultsAreComparedToTheReportRangeWithoutInterpretation() {
        assertEquals(LabStatus.DANS, LabRanges.status(50.0, 20.0, 200.0))
        assertEquals(LabStatus.DANS, LabRanges.status(20.0, 20.0, 200.0)) // bornes incluses
        assertEquals(LabStatus.EN_DESSOUS, LabRanges.status(15.0, 20.0, 200.0))
        assertEquals(LabStatus.AU_DESSUS, LabRanges.status(250.0, 20.0, 200.0))
        assertEquals(LabStatus.AU_DESSUS, LabRanges.status(6.0, null, 5.0))
        assertEquals(LabStatus.DANS, LabRanges.status(40.0, 30.0, null))
        assertEquals(LabStatus.SANS, LabRanges.status(40.0, null, null))

        assertEquals("20 – 200 µg/L", LabRanges.label(20.0, 200.0, "µg/L"))
        assertEquals("≤ 5 mg/L", LabRanges.label(null, 5.0, "mg/L"))
        assertEquals("≥ 30", LabRanges.label(30.0, null))
        assertEquals("0,4 – 4,05 mUI/L", LabRanges.label(0.4, 4.05, "mUI/L"))
        assertNull(LabRanges.label(null, null, "g/L"))
        assertTrue(LabRanges.isValid(1.0, 1.0))
        assertTrue(LabRanges.isValid(null, 1.0))
        assertFalse(LabRanges.isValid(2.0, 1.0))
        assertEquals("1,234 mUI/L", LabRanges.value(1.234, "mUI/L"))
        assertEquals("5,6", LabRanges.value(5.6, ""))
    }

    @Test
    fun suggestionsSkipAnalysesAlreadyFollowedIgnoringCaseAndAccents() {
        assertEquals(LabSuggestions.ALL.size, LabSuggestions.ALL.map { it.name }.toSet().size)
        val left = LabSuggestions.notYetAdded(listOf("ferritine", "HEMOGLOBINE", "Mon analyse"))
        assertFalse(left.any { it.name == "Ferritine" || it.name == "Hémoglobine" })
        assertEquals(LabSuggestions.ALL.size - 2, left.size)
    }

    @Test
    fun chartTicksAreRoundAndCoverTheData() {
        val t = niceTicks(71.3, 74.8)
        assertEquals(listOf(70.0, 72.0, 74.0, 76.0), t)
        val step = t[1] - t[0]
        assertTrue(t.zipWithNext().all { (a, b) -> kotlin.math.abs(b - a - step) < 1e-9 })
        assertTrue(t.size in 3..7)
        // Valeur unique : une échelle quand même.
        val single = niceTicks(15.0, 15.0)
        assertTrue(single.first() <= 15.0 && single.last() >= 15.0 && single.size >= 2)
        val small = niceTicks(0.4, 4.05)
        assertTrue(small.first() <= 0.4 && small.last() >= 4.05)
    }
}
