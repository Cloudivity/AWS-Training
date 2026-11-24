package com.neurocompass.app.core

/** Mise en forme du texte dicté (logique pure). */
object VoiceText {

    /** Nettoie un segment reconnu : espaces, majuscule initiale. */
    fun normalize(segment: String): String =
        segment.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }

    /**
     * Ajoute un segment dicté au texte existant : sur une nouvelle ligne (vide-tête : chaque pause
     * devient une pensée) ou à la suite, séparé par une espace.
     */
    fun append(current: String, segment: String, newLine: Boolean): String {
        val s = normalize(segment)
        if (s.isEmpty()) return current
        val base = current.trimEnd()
        return when {
            base.isEmpty() -> s
            newLine -> base + "\n" + s
            else -> base + " " + s.replaceFirstChar { if (base.endsWith('.') || base.endsWith('!') || base.endsWith('?')) it else it.lowercaseChar() }
        }
    }

    /** Découpe un texte (souvent dicté) en intitulés de tâches. */
    fun toTaskTitles(text: String): List<String> =
        BrainDump.splitLines(text)
            .flatMap { it.split(Regex("(?<=[.!?])\\s+")) }
            .flatMap { BrainDump.suggestSplit(it) }
            .map { it.trimEnd('.', '!', '?').trim() }
            .filter { it.isNotBlank() }
            .distinct()
}
