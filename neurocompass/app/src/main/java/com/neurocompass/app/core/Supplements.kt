package com.neurocompass.app.core

import com.neurocompass.app.data.Supplement
import com.neurocompass.app.data.SupplementIntake
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * Compléments alimentaires : uniquement un rappel des prises définies par l'utilisateur
 * et leur confirmation. Aucun conseil de dose, d'arrêt ou d'efficacité (§09).
 */
object SupplementSchedule {

    enum class DoseStatus(val label: String) {
        A_VENIR("À venir"),
        A_CONFIRMER("À confirmer"),
        PRIS("Pris"),
        NON_PRIS("Pas aujourd'hui"),
    }

    data class Dose(val supplement: Supplement, val epochDay: Long, val timeMinutes: Int, val intake: SupplementIntake?) {
        fun status(today: Long, nowMinutes: Int): DoseStatus = when {
            intake?.status == IntakeStatus.PRIS -> DoseStatus.PRIS
            intake?.status == IntakeStatus.NON_PRIS -> DoseStatus.NON_PRIS
            epochDay < today || (epochDay == today && timeMinutes <= nowMinutes) -> DoseStatus.A_CONFIRMER
            else -> DoseStatus.A_VENIR
        }
    }

    /** Une prise à rappeler. */
    data class Slot(val supplementId: Long, val epochDay: Long, val timeMinutes: Int)

    fun parseTimes(csv: String): List<Int> =
        csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0 until 24 * 60 }.distinct().sorted()

    fun formatTimes(times: List<Int>): String = times.distinct().sorted().joinToString(",")

    fun isScheduledOn(s: Supplement, day: Long): Boolean {
        if (!s.active) return false
        val days = DayPlanner.parseDays(s.days)
        return days.isEmpty() || LocalDate.ofEpochDay(day).dayOfWeek in days
    }

    fun daysLabel(s: Supplement): String {
        val days = DayPlanner.parseDays(s.days)
        if (days.isEmpty() || days.size == 7) return "tous les jours"
        val names = mapOf(
            DayOfWeek.MONDAY to "lun", DayOfWeek.TUESDAY to "mar", DayOfWeek.WEDNESDAY to "mer", DayOfWeek.THURSDAY to "jeu",
            DayOfWeek.FRIDAY to "ven", DayOfWeek.SATURDAY to "sam", DayOfWeek.SUNDAY to "dim",
        )
        return DayOfWeek.entries.filter { it in days }.joinToString(" ") { names.getValue(it) }
    }

    fun dosesFor(day: Long, supplements: List<Supplement>, intakes: List<SupplementIntake>): List<Dose> =
        supplements.filter { isScheduledOn(it, day) }
            .flatMap { s ->
                parseTimes(s.times).map { t ->
                    Dose(s, day, t, intakes.firstOrNull { it.supplementId == s.id && it.epochDay == day && it.timeMinutes == t })
                }
            }
            .sortedWith(compareBy({ it.timeMinutes }, { it.supplement.name }))

    /**
     * Prochaine heure de rappel (strictement après [nowMillis]) et prises concernées.
     * Seules les prises non confirmées dont le rappel est activé sont considérées.
     */
    fun nextReminder(
        supplements: List<Supplement>,
        intakes: List<SupplementIntake>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        horizonDays: Int = 8,
    ): Pair<Long, List<Slot>>? {
        val withReminders = supplements.filter { it.remindersEnabled }
        if (withReminders.isEmpty()) return null
        val today = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        for (offset in 0..horizonDays) {
            val date = today.plusDays(offset.toLong())
            val day = date.toEpochDay()
            val due = dosesFor(day, withReminders, intakes)
                .filter { it.intake == null }
                .map { it to date.atStartOfDay(zone).plusMinutes(it.timeMinutes.toLong()).toInstant().toEpochMilli() }
                .filter { it.second > nowMillis }
            if (due.isNotEmpty()) {
                val first = due.minOf { it.second }
                return first to due.filter { it.second == first }.map { Slot(it.first.supplement.id, day, it.first.timeMinutes) }
            }
        }
        return null
    }

    /** Repère descriptif sur une période passée : prises confirmées et prises prévues. */
    fun adherence(from: Long, to: Long, supplements: List<Supplement>, intakes: List<SupplementIntake>): Pair<Int, Int> {
        var planned = 0
        var taken = 0
        for (d in from..to) {
            val doses = dosesFor(d, supplements, intakes)
            planned += doses.size
            taken += doses.count { it.intake?.status == IntakeStatus.PRIS }
        }
        return taken to planned
    }
}
