package fr.memovocal.transcription

import fr.memovocal.donnees.Segment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Transforme les résultats JSON de Vosk en segments lisibles et horodatés. */
object AnalyseVosk {

    private data class Mot(val texte: String, val debut: Double, val fin: Double)

    private const val MOTS_MAX_PAR_SEGMENT = 35
    private const val PAUSE_COUPURE_S = 1.2
    private val MOTS_IGNORES = setOf("[unk]", "<unk>", "[noise]", "<noise>")

    /**
     * Analyse un résultat Vosk (`getResult()` / `getFinalResult()`).
     * [decalageMs] est ajouté aux horodatages (utile si l'audio a été découpé).
     */
    fun segments(resultatJson: String, decalageMs: Long = 0): List<Segment> {
        val objet = runCatching { Json.parseToJsonElement(resultatJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val mots = lireMots(objet)
        if (mots.isEmpty()) {
            // Résultat sans détail des mots : un seul segment sans horodatage précis.
            val texte = nettoyer(objet["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
            return if (texte.isBlank()) emptyList() else listOf(Segment(decalageMs, mettreEnForme(texte)))
        }
        val groupes = mutableListOf<MutableList<Mot>>()
        for (mot in mots) {
            val courant = groupes.lastOrNull()
            if (courant == null ||
                courant.size >= MOTS_MAX_PAR_SEGMENT ||
                mot.debut - courant.last().fin >= PAUSE_COUPURE_S
            ) {
                groupes += mutableListOf(mot)
            } else {
                courant.add(mot)
            }
        }
        return groupes.map { groupe ->
            Segment(
                debutMs = decalageMs + (groupe.first().debut * 1000).toLong(),
                texte = mettreEnForme(groupe.joinToString(" ") { it.texte }),
            )
        }
    }

    private fun lireMots(objet: JsonObject): List<Mot> {
        val tableau = runCatching { objet["result"]?.jsonArray }.getOrNull() ?: return emptyList()
        return tableau.mapNotNull { element ->
            val o = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val texte = o["word"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (texte.isEmpty() || texte.lowercase() in MOTS_IGNORES) return@mapNotNull null
            Mot(
                texte = texte,
                debut = o["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                fin = o["end"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            )
        }
    }

    private fun nettoyer(texte: String): String =
        texte.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in MOTS_IGNORES }.joinToString(" ")

    /** Majuscule initiale et point final : la reconnaissance ne fournit pas de ponctuation. */
    fun mettreEnForme(texte: String): String {
        val t = texte.trim()
        if (t.isEmpty()) return t
        val debut = t.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        return if (debut.last() in ".!?…") debut else "$debut."
    }
}
