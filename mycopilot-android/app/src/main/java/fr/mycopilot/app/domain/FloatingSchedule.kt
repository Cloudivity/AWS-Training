package fr.mycopilot.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random

/** Créneau d'un message flottant : heure fixe (fin ≤ début) ou plage horaire. */
data class TimeWindow(val startMin: Int, val endMin: Int) {
    val isFixed: Boolean get() = endMin <= startMin
    fun label(): String = if (isFixed) Dates.formatTime(startMin) else "${Dates.formatTime(startMin)}–${Dates.formatTime(endMin)}"
}

/**
 * Calcul des passages d'un message flottant (FLOAT-04) : jours, heures fixes, plages horaires une fois ou à
 * intervalle borné, avec un décalage semi-aléatoire. Le hasard est déterministe pour un message et un jour donnés :
 * reprogrammer (redémarrage, modification) ne crée jamais de passage supplémentaire.
 */
object FloatingSchedule {
    val INTERVALS = listOf(0, 30, 60, 90, 120, 180)

    fun intervalLabel(min: Int): String = when {
        min <= 0 -> "Une fois par plage"
        min < 60 -> "Toutes les $min min"
        min % 60 == 0 -> if (min == 60) "Toutes les heures" else "Toutes les ${min / 60} h"
        else -> "Toutes les ${min / 60} h ${min % 60}"
    }

    fun parseDays(s: String): Set<DayOfWeek> =
        s.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in 1..7 }?.let { d -> DayOfWeek.of(d) } }.toSet()

    fun formatDays(days: Set<DayOfWeek>): String = days.map { it.value }.sorted().joinToString(",")

    fun parseWindows(s: String): List<TimeWindow> = s.split(';').mapNotNull { part ->
        val p = part.trim()
        if (p.isEmpty()) return@mapNotNull null
        val a = p.substringBefore('-').trim().toIntOrNull() ?: return@mapNotNull null
        val b = p.substringAfter('-', "").trim().toIntOrNull() ?: a
        if (a !in 0 until 24 * 60) null else TimeWindow(a, b.coerceIn(0, 24 * 60 - 1))
    }.sortedBy { it.startMin }

    fun formatWindows(list: List<TimeWindow>): String =
        list.sortedBy { it.startMin }.joinToString(";") { if (it.isFixed) "${it.startMin}" else "${it.startMin}-${it.endMin}" }

    /** Créneaux effectifs, avec reprise de l'ancienne heure fixe + fenêtre aléatoire (v1). */
    fun windowsOf(windows: String, legacyTime: Int?, legacyJitter: Int): List<TimeWindow> {
        val parsed = parseWindows(windows)
        if (parsed.isNotEmpty() || legacyTime == null) return parsed
        return listOf(TimeWindow(legacyTime, if (legacyJitter > 0) legacyTime + legacyJitter else legacyTime))
    }

    private fun rnd(id: Long, day: LocalDate, w: Int, k: Int) = Random(id * 1_000_003L + day.toEpochDay() * 10_007L + w * 101L + k)

    /** Minutes de la journée où le message passe, dans l'ordre. */
    fun occurrences(id: Long, day: LocalDate, windows: List<TimeWindow>, intervalMin: Int, randomize: Boolean): List<Int> =
        windows.flatMapIndexed { wi, w ->
            when {
                w.isFixed -> listOf(w.startMin)
                intervalMin <= 0 -> listOf(if (randomize) w.startMin + rnd(id, day, wi, 0).nextInt(0, w.endMin - w.startMin + 1) else w.startMin)
                else -> generateSequence(0) { it + 1 }
                    .map { k -> k to w.startMin + k * intervalMin }
                    .takeWhile { (_, base) -> base <= w.endMin }
                    .map { (k, base) ->
                        if (!randomize) base
                        else base + rnd(id, day, wi, k).nextInt(0, minOf(intervalMin / 2, w.endMin - base) + 1)
                    }.toList()
            }
        }.distinct().sorted()

    /** Prochain passage strictement après [now] (horodatage), sur 8 jours au plus. */
    fun next(
        id: Long, days: Set<DayOfWeek>, windows: List<TimeWindow>, intervalMin: Int, randomize: Boolean,
        now: Long, today: LocalDate = Dates.today(), allowedOn: (LocalDate) -> Boolean = { true },
    ): Long? {
        if (days.isEmpty() || windows.isEmpty()) return null
        var day = today
        repeat(8) {
            if (day.dayOfWeek in days && allowedOn(day)) {
                occurrences(id, day, windows, intervalMin, randomize).map { Dates.at(day, it) }.firstOrNull { it > now }?.let { return it }
            }
            day = day.plusDays(1)
        }
        return null
    }

    /** Résumé lisible : « Lun., mar. · 9:00–12:00 toutes les heures · 14:30 ». */
    fun describe(days: Set<DayOfWeek>, windows: List<TimeWindow>, intervalMin: Int): String {
        val d = when (days) {
            DayOfWeek.entries.toSet() -> "Tous les jours"
            DayOfWeek.entries.take(5).toSet() -> "En semaine"
            setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "Le week-end"
            else -> days.sorted().joinToString(", ") { SHORT_DAYS[it.value - 1] }
        }
        val w = windows.joinToString(", ") { if (it.isFixed) it.label() else "${it.label()} " + intervalLabel(intervalMin).lowercase() }
        return listOf(d, w.ifBlank { "aucun horaire" }).joinToString(" · ")
    }

    val SHORT_DAYS = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
}
