package fr.mycopilot.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Import/export manuel au format iCalendar (RFC 5545), §13 « V1 : calendrier au format ICS ». */
object Ics {
    data class IcsEvent(
        val uid: String,
        val title: String,
        val start: Long,
        val end: Long,
        val location: String = "",
        val description: String = "",
    )

    private val utcFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val localFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val dateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun escape(s: String): String = s
        .replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
        .replace("\r\n", "\\n").replace("\n", "\\n")

    fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    /** Pliage des lignes à 75 caractères. */
    private fun fold(line: String): String {
        if (line.length <= 75) return line
        val sb = StringBuilder(line.substring(0, 75))
        var i = 75
        while (i < line.length) {
            val end = minOf(i + 74, line.length)
            sb.append("\r\n ").append(line, i, end)
            i = end
        }
        return sb.toString()
    }

    fun export(events: List<IcsEvent>, now: Long = System.currentTimeMillis()): String {
        val lines = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//MY COPILOT//Agenda local//FR", "CALSCALE:GREGORIAN")
        for (e in events) {
            lines += "BEGIN:VEVENT"
            lines += "UID:${e.uid}"
            lines += "DTSTAMP:${utcFmt.format(Instant.ofEpochMilli(now))}"
            lines += "DTSTART:${utcFmt.format(Instant.ofEpochMilli(e.start))}"
            lines += "DTEND:${utcFmt.format(Instant.ofEpochMilli(e.end))}"
            lines += "SUMMARY:${escape(e.title)}"
            if (e.location.isNotBlank()) lines += "LOCATION:${escape(e.location)}"
            if (e.description.isNotBlank()) lines += "DESCRIPTION:${escape(e.description)}"
            lines += "END:VEVENT"
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n") { fold(it) } + "\r\n"
    }

    fun parse(content: String, zone: ZoneId = ZoneId.systemDefault()): List<IcsEvent> {
        val unfolded = content.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").split('\n')
        val out = mutableListOf<IcsEvent>()
        var inEvent = false
        var props = mutableMapOf<String, Pair<Map<String, String>, String>>()
        for (raw in unfolded) {
            val line = raw.trimEnd()
            when {
                line.equals("BEGIN:VEVENT", true) -> { inEvent = true; props = mutableMapOf() }
                line.equals("END:VEVENT", true) -> {
                    inEvent = false
                    toEvent(props, zone)?.let { out += it }
                }
                inEvent && line.contains(':') -> {
                    val head = line.substringBefore(':')
                    val value = line.substringAfter(':')
                    val name = head.substringBefore(';').uppercase()
                    val params = head.split(';').drop(1).mapNotNull { p ->
                        p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].uppercase() to it[1] }
                    }.toMap()
                    props[name] = params to value
                }
            }
        }
        return out
    }

    private fun parseTime(params: Map<String, String>, value: String, zone: ZoneId): Long? = runCatching {
        when {
            params["VALUE"] == "DATE" || value.length == 8 ->
                LocalDate.parse(value, dateFmt).atStartOfDay(zone).toInstant().toEpochMilli()
            value.endsWith("Z") -> Instant.from(utcFmt.parse(value)).toEpochMilli()
            else -> {
                val tz = params["TZID"]?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone
                LocalDateTime.parse(value, localFmt).atZone(tz).toInstant().toEpochMilli()
            }
        }
    }.getOrNull()

    private fun toEvent(props: Map<String, Pair<Map<String, String>, String>>, zone: ZoneId): IcsEvent? {
        val (sp, sv) = props["DTSTART"] ?: return null
        val start = parseTime(sp, sv, zone) ?: return null
        val end = props["DTEND"]?.let { (p, v) -> parseTime(p, v, zone) }
            ?: if (sp["VALUE"] == "DATE" || sv.length == 8) start + 24 * 3600_000L else start + 3600_000L
        return IcsEvent(
            uid = props["UID"]?.second ?: "import-$start",
            title = unescape(props["SUMMARY"]?.second ?: "(sans titre)"),
            start = start,
            end = end,
            location = unescape(props["LOCATION"]?.second ?: ""),
            description = unescape(props["DESCRIPTION"]?.second ?: ""),
        )
    }
}
