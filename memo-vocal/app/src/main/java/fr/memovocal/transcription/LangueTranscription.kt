package fr.memovocal.transcription

/**
 * Langues proposées pour la transcription hors ligne, avec le « petit » modèle Vosk
 * correspondant (conçu pour les téléphones). Le modèle est téléchargé une seule fois.
 */
enum class LangueTranscription(
    val code: String,
    val libelle: String,
    val modele: String,
    val tailleMo: Int,
) {
    FRANCAIS("fr", "Français", "vosk-model-small-fr-0.22", 41),
    ANGLAIS("en", "Anglais", "vosk-model-small-en-us-0.15", 40),
    ESPAGNOL("es", "Espagnol", "vosk-model-small-es-0.42", 39),
    ALLEMAND("de", "Allemand", "vosk-model-small-de-0.15", 45),
    ITALIEN("it", "Italien", "vosk-model-small-it-0.22", 48),
    PORTUGAIS("pt", "Portugais", "vosk-model-small-pt-0.3", 31);

    val url: String get() = "https://alphacephei.com/vosk/models/$modele.zip"

    companion object {
        fun depuisCode(code: String?): LangueTranscription =
            entries.firstOrNull { it.code == code } ?: FRANCAIS
    }
}
