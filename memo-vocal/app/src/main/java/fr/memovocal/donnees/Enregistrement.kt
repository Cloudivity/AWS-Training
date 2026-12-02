package fr.memovocal.donnees

import kotlinx.serialization.Serializable

/** Un passage de la transcription, horodaté depuis le début de l'enregistrement. */
@Serializable
data class Segment(
    val debutMs: Long,
    val texte: String,
)

@Serializable
data class Transcription(
    /** Code de langue du modèle utilisé (ex. « fr »). */
    val langue: String,
    /** Nom du modèle de reconnaissance vocale. */
    val modele: String,
    val segments: List<Segment>,
    val creeLe: Long,
) {
    val texte: String get() = segments.joinToString("\n") { it.texte }
    val estVide: Boolean get() = segments.all { it.texte.isBlank() }
}

@Serializable
data class Resume(
    /** Identifiant du [fr.memovocal.resume.FormatResume] demandé. */
    val format: String,
    val texte: String,
    val modele: String,
    val creeLe: Long,
    /** Vrai si la réponse a été coupée (limite de longueur atteinte). */
    val tronque: Boolean = false,
)

@Serializable
data class Enregistrement(
    val id: String,
    val titre: String,
    val creeLe: Long,
    val dureeMs: Long,
    /** Nom du fichier audio, relatif au dossier des enregistrements. */
    val fichierAudio: String,
    val tailleOctets: Long = 0,
    val transcription: Transcription? = null,
    val resume: Resume? = null,
)
