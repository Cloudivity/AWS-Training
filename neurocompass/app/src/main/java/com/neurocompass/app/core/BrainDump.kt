package com.neurocompass.app.core

/**
 * Vide-tête : capture sans friction de ce qui occupe l'esprit, puis tri facultatif.
 * Logique pure (découpage, suggestion de tâche).
 */
object BrainDump {

    /** Les pensées non triées depuis ce délai passent en archives (sans suppression). */
    const val ARCHIVE_AFTER_DAYS = 30

    private val prefixes = listOf(
        "ne pas oublier de ", "ne pas oublier d'", "n'oublie pas de ", "n'oublie pas d'", "noublie pas de ",
        "penser à ", "penser a ", "pense à ", "pense a ",
        "il faut que je ", "il faudrait que je ", "faut que je ", "faudrait que je ",
        "il faut ", "il faudrait ", "faut ", "je dois ", "je devrais ",
        "à faire : ", "a faire : ", "à faire ", "todo : ", "todo ", "rappel : ", "rappel ",
    )

    /** Une ligne = une pensée ; les puces et lignes vides sont ignorées. */
    fun splitLines(text: String): List<String> =
        text.lines()
            .map { it.trim().trimStart('-', '*', '•', '·', '–').trim() }
            .filter { it.isNotEmpty() }
            .map { it.take(500) }

    /** « Penser à appeler le plombier » → « Appeler le plombier ». */
    fun cleanTitle(text: String): String {
        var t = text.trim().lines().first().trim().trimEnd('.', '!', ';', ',')
        var changed = true
        while (changed) {
            changed = false
            val lower = t.lowercase()
            for (p in prefixes) {
                if (lower.startsWith(p) && t.length > p.length) {
                    t = t.substring(p.length).trim()
                    changed = true
                    break
                }
            }
        }
        return t.take(120).replaceFirstChar { it.uppercase() }
    }

    data class TaskDraft(val title: String, val firstStep: String, val notes: String, val isProfessional: Boolean)

    /** Proposition de tâche à partir d'une pensée (tout reste modifiable avant création). */
    fun suggestTask(text: String, sphere: Sphere?): TaskDraft {
        val title = cleanTitle(text)
        val notes = if (text.trim().length > title.length + 15 || text.trim().lines().size > 1) text.trim() else ""
        return TaskDraft(
            title = title,
            firstStep = TaskShrinker.ladder(title).twoMinutes,
            notes = notes,
            isProfessional = sphere == Sphere.PRO,
        )
    }

    /** Propose un découpage en plusieurs tâches : lignes, puis « et » / « puis » / « ; ». */
    fun suggestSplit(text: String): List<String> {
        val lines = splitLines(text)
        val parts = if (lines.size > 1) lines else {
            text.split(Regex("""\s*(?:;|,?\s+puis\s+|,?\s+et\s+(?=[a-zàâéèêîôûç]+er\b|[a-zàâéèêîôûç]+ir\b|[a-zàâéèêîôûç]+re\b))\s*""", RegexOption.IGNORE_CASE))
        }
        return parts.map { cleanTitle(it) }.filter { it.isNotBlank() }.distinct()
    }
}
