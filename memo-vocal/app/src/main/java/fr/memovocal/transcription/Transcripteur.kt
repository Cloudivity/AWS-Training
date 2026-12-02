package fr.memovocal.transcription

import fr.memovocal.donnees.Segment
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/** Transcrit un fichier audio hors ligne avec un modèle Vosk déjà chargé. */
class Transcripteur(private val modele: Model) {

    fun transcrire(
        fichier: File,
        dureeMs: Long,
        estAnnule: () -> Boolean,
        progression: (Float) -> Unit,
    ): List<Segment> {
        val segments = mutableListOf<Segment>()
        var reconnaisseur: Recognizer? = null
        try {
            DecodeurAudio(fichier).decoder(
                estAnnule = estAnnule,
                surFormat = { frequence ->
                    // Vosk rééchantillonne lui-même vers la fréquence du modèle (16 kHz).
                    reconnaisseur = Recognizer(modele, frequence.toFloat()).apply { setWords(true) }
                },
                surPcm = { echantillons, nombre, positionUs ->
                    val r = reconnaisseur!!
                    if (r.acceptWaveForm(echantillons, nombre)) {
                        segments += AnalyseVosk.segments(r.result)
                    }
                    if (dureeMs > 0) progression((positionUs / 1000f / dureeMs).coerceIn(0f, 1f))
                },
            )
            reconnaisseur?.let { segments += AnalyseVosk.segments(it.finalResult) }
        } finally {
            reconnaisseur?.close()
        }
        return segments
    }
}
