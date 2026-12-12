package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.DayContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Dates {
    val FR: Locale = Locale.FRANCE
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", FR)
    private val longDayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM", FR)
    private val dateTimeFmt = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", FR)

    fun zone(): ZoneId = ZoneId.systemDefault()
    fun today(): LocalDate = LocalDate.now(zone())
    fun todayEpoch(): Long = today().toEpochDay()
    fun nowMinutes(): Int = LocalTime.now(zone()).let { it.hour * 60 + it.minute }

    fun startOfDay(day: LocalDate): Long = day.atStartOfDay(zone()).toInstant().toEpochMilli()
    fun startOfDay(epochDay: Long): Long = startOfDay(LocalDate.ofEpochDay(epochDay))
    fun at(day: LocalDate, minutes: Int): Long =
        day.atStartOfDay(zone()).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()

    fun localDateTime(millis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone())
    fun epochDayOf(millis: Long): Long = localDateTime(millis).toLocalDate().toEpochDay()
    fun minutesOfDay(millis: Long): Int = localDateTime(millis).let { it.hour * 60 + it.minute }

    fun formatDay(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayFmt)
    fun formatLongDay(day: LocalDate): String = day.format(longDayFmt).replaceFirstChar { it.uppercase() }
    fun formatDateTime(millis: Long): String = localDateTime(millis).format(dateTimeFmt)

    fun formatTime(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0) "$h h" else "$h h ${m.toString().padStart(2, '0')}"
    }

    fun formatClock(millis: Long): String = formatTime(minutesOfDay(millis))

    fun relativeDay(epochDay: Long, today: Long = todayEpoch()): String = when (epochDay - today) {
        0L -> "Aujourd'hui"
        1L -> "Demain"
        -1L -> "Hier"
        else -> formatDay(epochDay)
    }

    fun formatDuration(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> "$h h ${m.toString().padStart(2, '0')}"
            m > 0 -> "$m min" + if (s > 0 && m < 10) " ${s.toString().padStart(2, '0')} s" else ""
            else -> "$s s"
        }
    }

    fun formatTimecode(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

/** EXEC-05 / FLOAT-05 : télétravail lundi, mercredi, vendredi ; site mardi, jeudi (modifiable). */
object DayDefaults {
    val DEFAULT_WEEK: Map<DayOfWeek, DayContext> = mapOf(
        DayOfWeek.MONDAY to DayContext.TELETRAVAIL,
        DayOfWeek.TUESDAY to DayContext.SUR_SITE,
        DayOfWeek.WEDNESDAY to DayContext.TELETRAVAIL,
        DayOfWeek.THURSDAY to DayContext.SUR_SITE,
        DayOfWeek.FRIDAY to DayContext.TELETRAVAIL,
        DayOfWeek.SATURDAY to DayContext.WEEK_END,
        DayOfWeek.SUNDAY to DayContext.WEEK_END,
    )

    fun contextFor(date: LocalDate, week: Map<DayOfWeek, DayContext> = DEFAULT_WEEK): DayContext =
        week[date.dayOfWeek] ?: DayContext.WEEK_END

    fun encode(week: Map<DayOfWeek, DayContext>): String =
        DayOfWeek.entries.joinToString(",") { "${it.value}:${(week[it] ?: DEFAULT_WEEK.getValue(it)).name}" }

    fun decode(s: String?): Map<DayOfWeek, DayContext> {
        if (s.isNullOrBlank()) return DEFAULT_WEEK
        val parsed = s.split(',').mapNotNull { part ->
            val (d, c) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val dow = d.toIntOrNull()?.takeIf { it in 1..7 }?.let { DayOfWeek.of(it) } ?: return@mapNotNull null
            val ctx = runCatching { DayContext.valueOf(c) }.getOrNull() ?: return@mapNotNull null
            dow to ctx
        }.toMap()
        return DEFAULT_WEEK + parsed
    }
}
