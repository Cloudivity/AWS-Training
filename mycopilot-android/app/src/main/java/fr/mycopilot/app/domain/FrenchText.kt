package fr.mycopilot.app.domain

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Outils de compréhension du français pour la dictée (VOICE-02) : nombres en toutes lettres,
 * dates relatives et heures. Toutes les recherches se font sur un texte normalisé
 * (minuscules, sans accents) de même longueur que l'original, pour pouvoir découper l'original.
 */
object FrenchText {

    fun normalize(s: String): String {
        val lower = s.lowercase(Dates.FR).replace('’', '\'')
        val stripped = Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return if (stripped.length == lower.length) stripped else lower
    }

    /** Version de [s] dont la longueur correspond à [normalize] (pour découper le texte d'origine). */
    fun aligned(s: String): String {
        val withQuotes = s.replace('’', '\'')
        val norm = normalize(withQuotes)
        return if (norm.length == withQuotes.length) withQuotes else norm
    }

    /* ---------------------------------- Nombres ---------------------------------- */

    private val units = listOf(
        "zero", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix",
        "onze", "douze", "treize", "quatorze", "quinze", "seize",
    )
    private val tens = mapOf(20 to "vingt", 30 to "trente", 40 to "quarante", 50 to "cinquante", 60 to "soixante")

    private fun word(n: Int): List<String> = when {
        n <= 16 -> listOf(units[n])
        n < 20 -> listOf("dix-" + units[n - 10])
        n < 70 -> {
            val t = (n / 10) * 10
            val u = n % 10
            when (u) {
                0 -> listOf(tens.getValue(t))
                1 -> listOf("${tens.getValue(t)}-et-un", "${tens.getValue(t)} et un")
                else -> listOf("${tens.getValue(t)}-${units[u]}")
            }
        }
        n < 80 -> {
            val r = n - 60
            if (r == 11) listOf("soixante-et-onze", "soixante et onze") else word(r).map { "soixante-$it" }
        }
        n == 80 -> listOf("quatre-vingts", "quatre-vingt")
        n < 100 -> word(n - 80).map { "quatre-vingt-$it" }
        n == 100 -> listOf("cent")
        else -> emptyList()
    }

    val NUMBER_WORDS: Map<String, Int> = buildMap {
        for (n in 0..100) for (w in word(n)) {
            put(w, n)
            put(w.replace('-', ' '), n)
        }
        put("une", 1)
    }

    /**
     * Motif d'un nombre (chiffres ou lettres, 0–100), le plus long d'abord. Un nombre en lettres ne peut pas
     * être suivi d'une lettre (« sept » ≠ « septembre ») ; un nombre en chiffres peut l'être (« 9h30 »).
     */
    val NUM: String = "(?:\\d+(?:[.,]\\d+)?|(?:" +
        NUMBER_WORDS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")(?!\\p{L}))"

    fun parseNumber(token: String): Double? {
        val t = normalize(token.trim())
        t.replace(',', '.').toDoubleOrNull()?.let { return it }
        return NUMBER_WORDS[t]?.toDouble()
    }

    fun parseInt(token: String): Int? = parseNumber(token)?.toInt()

    /* ---------------------------------- Jours ---------------------------------- */

    val WEEKDAYS: Map<String, DayOfWeek> = mapOf(
        "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
        "jeudi" to DayOfWeek.THURSDAY, "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY,
        "dimanche" to DayOfWeek.SUNDAY,
    )

    private val MONTHS = listOf(
        "janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre",
    )

    data class DateMatch(val date: LocalDate, val range: IntRange, val note: String? = null, val ambiguous: Boolean = false)
    data class TimeMatch(val time: LocalTime, val range: IntRange)

    private fun r(p: String) = Regex("(?<![\\p{L}\\d])$p(?![\\p{L}\\d])")

    /** Cherche une date relative ou explicite dans un texte normalisé. */
    fun findDate(norm: String, today: LocalDate): DateMatch? {
        r("(?:aujourd'hui|aujourd hui|ce soir|ce matin|cet apres-midi|cet apres midi)").find(norm)?.let {
            return DateMatch(today, it.range)
        }
        r("apres-?\\s?demain").find(norm)?.let { return DateMatch(today.plusDays(2), it.range) }
        r("demain").find(norm)?.let { return DateMatch(today.plusDays(1), it.range) }
        r("dans ($NUM) jours?").find(norm)?.let { m ->
            val n = parseInt(m.groupValues[1]) ?: return@let
            return DateMatch(today.plusDays(n.toLong()), m.range)
        }
        r("(?:la semaine prochaine|semaine prochaine)").find(norm)?.let {
            return DateMatch(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), it.range, "« semaine prochaine » interprété comme lundi prochain.")
        }
        r("cette semaine").find(norm)?.let {
            val friday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
            val d = if (today.dayOfWeek.value > DayOfWeek.FRIDAY.value) today else friday
            return DateMatch(d, it.range, "« cette semaine » interprété comme ${Dates.formatDay(d.toEpochDay())}.")
        }
        r("(?:le |l')?($NUM|1er|premier) (${MONTHS.joinToString("|")})(?: ($NUM|\\d{4}))?").find(norm)?.let { m ->
            val dayNum = m.groupValues[1].let { if (it == "1er" || it == "premier") 1 else parseInt(it) } ?: return@let
            val month = MONTHS.indexOf(m.groupValues[2]) + 1
            val year = m.groupValues[3].takeIf { it.isNotBlank() }?.let { parseInt(it) }
            val candidate = runCatching { LocalDate.of(year ?: today.year, month, dayNum) }.getOrNull() ?: return@let
            val d = if (year == null && candidate.isBefore(today)) candidate.plusYears(1) else candidate
            return DateMatch(d, m.range)
        }
        r("(${WEEKDAYS.keys.joinToString("|")})( prochain)?").find(norm)?.let { m ->
            val dow = WEEKDAYS.getValue(m.groupValues[1])
            val next = m.groupValues[2].isNotBlank()
            return if (dow == today.dayOfWeek && !next) {
                DateMatch(today, m.range, "« ${m.groupValues[1]} » = aujourd'hui ? À confirmer.", ambiguous = true)
            } else {
                DateMatch(today.with(TemporalAdjusters.next(dow)), m.range)
            }
        }
        r("le (1er|$NUM)").find(norm)?.let { m ->
            val dayNum = m.groupValues[1].let { if (it == "1er") 1 else parseInt(it) } ?: return@let
            if (dayNum !in 1..31) return@let
            var d = runCatching { today.withDayOfMonth(dayNum) }.getOrNull()
            if (d == null || d.isBefore(today)) d = runCatching { today.plusMonths(1).withDayOfMonth(dayNum) }.getOrNull() ?: return@let
            return DateMatch(d, m.range)
        }
        return null
    }

    /** « à 9 h 30 », « 9h30 », « 14 h », « 9:30 », « à midi », « neuf heures trente ». */
    fun findTime(norm: String): TimeMatch? {
        r("(?:a |vers |pour )?midi").find(norm)?.let { return TimeMatch(LocalTime.NOON, it.range) }
        r("(?:a |vers |pour |des )?(\\d{1,2}|$NUM)\\s*(?:h|heures?|:)\\s*(\\d{2}|$NUM)?(?:\\s*min(?:utes)?)?").find(norm)?.let { m ->
            val h = parseInt(m.groupValues[1]) ?: return@let
            val min = m.groupValues[2].takeIf { it.isNotBlank() }?.let { parseInt(it) } ?: 0
            if (h !in 0..23 || min !in 0..59) return@let
            return TimeMatch(LocalTime.of(h, min), m.range)
        }
        return null
    }

    /** Supprime des plages d'un texte et nettoie les espaces/ponctuation résiduels. */
    fun removeRanges(text: String, ranges: List<IntRange>): String {
        val sb = StringBuilder(text)
        ranges.filter { it.first >= 0 && it.last < text.length }.sortedByDescending { it.first }.forEach { sb.delete(it.first, it.last + 1) }
        return tidy(sb.toString())
    }

    fun tidy(s: String): String = s
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([,;.:!?])"), "$1")
        .replace(Regex("(?i)\\s+(?:pour|a|à|de|le|d'ici|avant)\\s*$"), "")
        .trim(' ', ',', ';', ':', '-', '.')
        .trim()

    fun capitalize(s: String): String = s.replaceFirstChar { it.titlecase(Dates.FR) }

    /** Heuristique : le mot ressemble-t-il à un verbe à l'infinitif ? */
    fun looksLikeInfinitive(word: String): Boolean {
        val w = normalize(word).trim(' ', ',', '.')
        if (w.length < 3) return false
        if (w in setOf("faire", "dire", "lire", "ecrire", "voir", "boire", "prendre", "mettre", "rendre", "suivre", "revoir", "relire")) return true
        return w.endsWith("er") || w.endsWith("ir") || w.endsWith("re") || w.endsWith("oir")
    }
}
