package fr.memovocal.transcription

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException

/**
 * Décode un fichier audio compressé (AAC/M4A, MP3, OGG…) en PCM 16 bits mono,
 * morceau par morceau, sans charger tout le fichier en mémoire.
 */
class DecodeurAudio(private val fichier: File) {

    /**
     * @param surFormat appelé une fois, avant le premier morceau, avec la fréquence d'échantillonnage.
     * @param surPcm appelé pour chaque morceau : échantillons mono, nombre d'échantillons utiles,
     *               position du morceau dans le fichier (µs).
     */
    fun decoder(
        estAnnule: () -> Boolean,
        surFormat: (frequence: Int) -> Unit,
        surPcm: (echantillons: ShortArray, nombre: Int, positionUs: Long) -> Unit,
    ) {
        val extracteur = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extracteur.setDataSource(fichier.absolutePath)
            val piste = (0 until extracteur.trackCount).firstOrNull { i ->
                extracteur.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Aucune piste audio dans le fichier.")
            extracteur.selectTrack(piste)
            val formatEntree = extracteur.getTrackFormat(piste)
            val mime = formatEntree.getString(MediaFormat.KEY_MIME)!!

            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(formatEntree, null, null, 0)
            c.start()

            var frequence = formatEntree.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var canaux = formatEntree.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encodage = AudioFormat.ENCODING_PCM_16BIT
            var formatAnnonce = false
            val info = MediaCodec.BufferInfo()
            var finEntree = false
            var finSortie = false

            while (!finSortie) {
                if (estAnnule()) throw CancellationException("Transcription annulée")

                if (!finEntree) {
                    val index = c.dequeueInputBuffer(ATTENTE_US)
                    if (index >= 0) {
                        val tampon = c.getInputBuffer(index)!!
                        val taille = extracteur.readSampleData(tampon, 0)
                        if (taille < 0) {
                            c.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finEntree = true
                        } else {
                            c.queueInputBuffer(index, 0, taille, extracteur.sampleTime, 0)
                            extracteur.advance()
                        }
                    }
                }

                val sortie = c.dequeueOutputBuffer(info, ATTENTE_US)
                when {
                    sortie == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = c.outputFormat
                        frequence = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        canaux = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encodage = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    sortie >= 0 -> {
                        if (info.size > 0) {
                            val tampon = c.getOutputBuffer(sortie)!!
                            tampon.position(info.offset)
                            tampon.limit(info.offset + info.size)
                            val mono = versMono(tampon, encodage, canaux)
                            if (!formatAnnonce) {
                                surFormat(frequence)
                                formatAnnonce = true
                            }
                            surPcm(mono, mono.size, info.presentationTimeUs)
                        }
                        c.releaseOutputBuffer(sortie, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finSortie = true
                    }
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extracteur.release()
        }
    }

    private fun versMono(tampon: ByteBuffer, encodage: Int, canaux: Int): ShortArray {
        val ordonne = tampon.slice().order(ByteOrder.nativeOrder())
        return if (encodage == AudioFormat.ENCODING_PCM_FLOAT) {
            val flottants = ordonne.asFloatBuffer()
            val tableau = FloatArray(flottants.remaining())
            flottants.get(tableau)
            ConversionPcm.flottantsVersMono(tableau, canaux)
        } else {
            val courts = ordonne.asShortBuffer()
            val tableau = ShortArray(courts.remaining())
            courts.get(tableau)
            ConversionPcm.versMono(tableau, canaux)
        }
    }

    private companion object {
        const val ATTENTE_US = 10_000L
    }
}

/** Conversions d'échantillons PCM (sans dépendance Android, testables). */
object ConversionPcm {

    /** Mélange des canaux entrelacés en un seul canal (moyenne). */
    fun versMono(entrelaces: ShortArray, canaux: Int): ShortArray {
        if (canaux <= 1) return entrelaces
        val trames = entrelaces.size / canaux
        return ShortArray(trames) { t ->
            var somme = 0
            for (c in 0 until canaux) somme += entrelaces[t * canaux + c]
            (somme / canaux).toShort()
        }
    }

    fun flottantsVersMono(entrelaces: FloatArray, canaux: Int): ShortArray {
        val n = maxOf(1, canaux)
        val trames = entrelaces.size / n
        return ShortArray(trames) { t ->
            var somme = 0f
            for (c in 0 until n) somme += entrelaces[t * n + c]
            ((somme / n).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
