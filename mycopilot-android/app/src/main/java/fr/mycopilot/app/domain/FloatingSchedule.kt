package fr.mycopilot.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random

/**
 * Créneau d'un message flottant : heure fixe (fin ≤ début), plage horaire, ou journée entière (en dehors des heures
 * silencieuses). Une plage a sa propre fréquence [intervalMin] en minutes (0 = une fois) ; null = celle du message (v2).
 */
data class TimeWindow(val startMin: Int, val endMin: Int, val intervalMin: Int? = null, val allDay: Boolean = false) {
    val isFixed: Boolean get() = !allDay && endMin <= startMin
    fun label(): String = when {
        allDay -> "Journée entière"
        isFixed -> Dates.formatTime(startMin)
        else -> "${Dates.formatTime(startMin)}–${Dates.formatTime(endMin)}"
    }

    companion object {
        fun wholeDay(intervalMin: Int? = null) = TimeWindow(0, FloatingSchedule.LAST_MIN, intervalMin, allDay = true)
    }
}

/**
 * Calcul des passages d'un message flottant (FLOAT-04) : jours, heures fixes, plages horaires ou journée entière, une
 * fois ou à une fréquence en minutes propre à chaque plage, avec un décalage semi-aléatoire. Le hasard est déterministe
 * pour un message et un jour donnés : reprogrammer (redémarrage, modification) ne crée jamais de passage supplémentaire.
 */
object FloatingSchedule {
    const val LAST_MIN = 24 * 60 - 1

    /** Fréquence dans une plage, en minutes. */
    const val MIN_INTERVAL = 5
    const val MAX_INTERVAL = 720

    /** Code d'une journée entière dans [FloatingMessageEntity.windows]. */
    private const val ALL_DAY = "J"

    /** Toute la journée, quand aucune heure silencieuse n'est réglée. */
    val ALL_HOURS = listOf(TimeWindow(0, LAST_MIN))

    /** « une fois », « toutes les 20 min », « toutes les heures », « toutes les 2 h ». */
    fun frequencyLabel(min: Int): String = when {
        min <= 0 -> "une fois"
        min == 60 -> "toutes les heures"
        min % 60 == 0 -> "toutes les ${min / 60} h"
        else -> "toutes les $min min"
    }

    fun isValidInterval(min: Int?): Boolean = min != null && min in MIN_INTERVAL..MAX_INTERVAL

    fun parseDays(s: String): Set<DayOfWeek> =
        s.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in 1..7 }?.let { d -> DayOfWeek.of(d) } }.toSet()

    fun formatDays(days: Set<DayOfWeek>): String = days.map { it.value }.sorted().joinToString(",")

    /** « 540-720/30;870;J/60 » : plage de 9 h à 12 h toutes les 30 min, 14 h 30, journée entière toutes les heures. */
    fun parseWindows(s: String): List<TimeWindow> = s.split(';').mapNotNull { part ->
        val p = part.trim()
        if (p.isEmpty()) return@mapNotNull null
        val every = p.substringAfter('/', "").trim().toIntOrNull()?.coerceIn(0, MAX_INTERVAL)
        val core = p.substringBefore('/').trim()
        if (core.equals(ALL_DAY, ignoreCase = true)) return@mapNotNull TimeWindow.wholeDay(every)
        val a = core.substringBefore('-').trim().toIntOrNull() ?: return@mapNotNull null
        val b = core.substringAfter('-', "").trim().toIntOrNull() ?: a
        if (a !in 0..LAST_MIN) null else TimeWindow(a, b.coerceIn(0, LAST_MIN), every.takeIf { b > a })
    }.sortedBy { it.startMin }

    fun formatWindows(list: List<TimeWindow>): String = list.sortedBy { it.startMin }.joinToString(";") { w ->
        val core = when {
            w.allDay -> ALL_DAY
            w.isFixed -> "${w.startMin}"
            else -> "${w.startMin}-${w.endMin}"
        }
        if (!w.isFixed && w.intervalMin != null) "$core/${w.intervalMin}" else core
    }

    /** Créneaux effectifs, avec reprise de l'ancienne heure fixe + fenêtre aléatoire (v1). */
    fun windowsOf(windows: String, legacyTime: Int?, legacyJitter: Int): List<TimeWindow> {
        val parsed = parseWindows(windows)
        if (parsed.isNotEmpty() || legacyTime == null) return parsed
        return listOf(TimeWindow(legacyTime, if (legacyJitter > 0) legacyTime + legacyJitter else legacyTime))
    }

    /**
     * Heures d'éveil d'une « journée entière » : tout ce qui n'est pas une heure silencieuse (les messages flottants y
     * sont abandonnés). Sans heures silencieuses, de 0 h à 23 h 59.
     */
    fun wakingHours(quietStartMin: Int, quietEndMin: Int): List<TimeWindow> = when {
        quietStartMin == quietEndMin -> ALL_HOURS
        quietStartMin > quietEndMin -> listOf(TimeWindow(quietEndMin, quietStartMin - 1))
        else -> listOfNotNull(
            TimeWindow(0, quietStartMin - 1).takeIf { quietStartMin > 0 },
            TimeWindow(quietEndMin, LAST_MIN).takeIf { quietEndMin <= LAST_MIN },
        )
    }

    /** Ce que couvre une journée entière avec ces heures silencieuses : « De 7 h à 21 h 30, en dehors des heures silencieuses ». */
    fun wakingLabel(quietStartMin: Int, quietEndMin: Int): String = when {
        quietStartMin == quietEndMin -> "De 0 h à minuit"
        quietStartMin > quietEndMin -> "De ${Dates.formatTime(quietEndMin)} à ${Dates.formatTime(quietStartMin)}, en dehors des heures silencieuses"
        else -> "En dehors des heures silencieuses (${Dates.formatTime(quietStartMin)}–${Dates.formatTime(quietEndMin)})"
    }

    private fun rnd(id: Long, day: LocalDate, w: Int, k: Int) = Random(id * 1_000_003L + day.toEpochDay() * 10_007L + w * 101L + k)

    /**
     * Minutes de la journée où le message passe, dans l'ordre. [intervalMin] est la fréquence des plages qui n'ont pas
     * la leur (messages v2) ; une journée entière couvre [wholeDay].
     */
    fun occurrences(
        id: Long, day: LocalDate, windows: List<TimeWindow>, intervalMin: Int, randomize: Boolean,
        wholeDay: List<TimeWindow> = ALL_HOURS,
    ): List<Int> =
        windows.flatMap { w -> if (w.allDay) wholeDay.map { it.copy(intervalMin = w.intervalMin) } else listOf(w) }
            .flatMapIndexed { wi, w ->
                val every = w.intervalMin ?: intervalMin
                when {
                    w.isFixed -> listOf(w.startMin)
                    every <= 0 -> listOf(if (randomize) w.startMin + rnd(id, day, wi, 0).nextInt(0, w.endMin - w.startMin + 1) else w.startMin)
                    else -> generateSequence(0) { it + 1 }
                        .map { k -> k to w.startMin + k * every }
                        .takeWhile { (_, base) -> base <= w.endMin }
                        .map { (k, base) ->
                            if (!randomize) base
                            else base + rnd(id, day, wi, k).nextInt(0, minOf(every / 2, w.endMin - base) + 1)
                        }.toList()
                }
            }.distinct().sorted()

    /** Nombre de passages prévus dans une journée, et plus petit écart entre deux passages (minutes, null si un seul). */
    fun dailyLoad(windows: List<TimeWindow>, intervalMin: Int, wholeDay: List<TimeWindow> = ALL_HOURS): Pair<Int, Int?> {
        val occ = occurrences(0, LocalDate.of(2000, 1, 1), windows, intervalMin, randomize = false, wholeDay = wholeDay)
        return occ.size to occ.zipWithNext { a, b -> b - a }.minOrNull()
    }

    /** Prochain passage strictement après [now] (horodatage), sur 8 jours au plus. */
    fun next(
        id: Long, days: Set<DayOfWeek>, windows: List<TimeWindow>, intervalMin: Int, randomize: Boolean,
        now: Long, today: LocalDate = Dates.today(), allowedOn: (LocalDate) -> Boolean = { true },
        wholeDay: List<TimeWindow> = ALL_HOURS,
    ): Long? {
        if (days.isEmpty() || windows.isEmpty()) return null
        var day = today
        repeat(8) {
            if (day.dayOfWeek in days && allowedOn(day)) {
                occurrences(id, day, windows, intervalMin, randomize, wholeDay).map { Dates.at(day, it) }.firstOrNull { it > now }?.let { return it }
            }
            day = day.plusDays(1)
        }
        return null
    }

    /** Résumé lisible : « En semaine · 9 h–12 h toutes les 30 min, 14 h 30 » ou « Tous les jours · journée entière toutes les heures ». */
    fun describe(days: Set<DayOfWeek>, windows: List<TimeWindow>, intervalMin: Int): String {
        val d = when (days) {
            DayOfWeek.entries.toSet() -> "Tous les jours"
            DayOfWeek.entries.take(5).toSet() -> "En semaine"
            setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "Le week-end"
            else -> days.sorted().joinToString(", ") { SHORT_DAYS[it.value - 1] }
        }
        val w = windows.joinToString(", ") {
            when {
                it.isFixed -> it.label()
                it.allDay -> "journée entière " + frequencyLabel(it.intervalMin ?: intervalMin)
                else -> "${it.label()} " + frequencyLabel(it.intervalMin ?: intervalMin)
            }
        }
        return listOf(d, w.ifBlank { "aucun horaire" }).joinToString(" · ")
    }

    val SHORT_DAYS = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
}
