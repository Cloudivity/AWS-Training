package fr.mycopilot.app.voice

import fr.mycopilot.app.domain.BrainDump

/** Pourquoi la dictée continue s'est arrêtée ; [fallback] : proposer la fenêtre de dictée du système. */
enum class StopReason(val message: String, val fallback: Boolean = false) {
    USER("Dictée terminée."),
    STOP_PHRASE("« C'est tout » : dictée terminée. Passez au tri quand vous voulez."),
    SILENCE("Plus rien entendu : dictée en pause. Touchez le micro pour reprendre."),
    MAX_DURATION("15 minutes de dictée : pause. Touchez le micro pour reprendre."),
    LEFT_SCREEN("Dictée arrêtée en quittant l'écran."),
    BLOCKED("Micro coupé (mode confidentiel ou dictée désactivée)."),
    PERMISSION("Micro non autorisé : la fenêtre de dictée du système reste disponible.", fallback = true),
    UNAVAILABLE("Reconnaissance vocale continue indisponible sur ce téléphone.", fallback = true),
    NETWORK("Reconnaissance indisponible sans réseau sur ce téléphone.", fallback = true),
    ERROR("La dictée continue s'est interrompue.", fallback = true),
}

/** Codes d'erreur de android.speech.SpeechRecognizer (recopiés pour rester testables hors Android). */
object RecognizerErrors {
    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val RECOGNIZER_BUSY = 8
    const val INSUFFICIENT_PERMISSIONS = 9
    const val TOO_MANY_REQUESTS = 10
    const val SERVER_DISCONNECTED = 11
    const val LANGUAGE_NOT_SUPPORTED = 12
    const val LANGUAGE_UNAVAILABLE = 13
    const val CANNOT_CHECK_SUPPORT = 14
}

/**
 * Règles de la dictée continue, indépendantes d'Android : relance après chaque phrase, arrêt sur « c'est tout »,
 * après [maxSilences] silences d'affilée ou au bout de [maxDurationMs]. La reconnaissance sur l'appareil est
 * préférée ; si elle ne connaît pas le français, on bascule une fois sur le service standard.
 */
class DictationLoop(
    private val maxSilences: Int = 2,
    private val maxDurationMs: Long = 15 * 60_000L,
    private val maxRetries: Int = 3,
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Next {
        data object Listen : Next
        data class Retry(val delayMs: Long) : Next
        data object SwitchToStandardEngine : Next
        data class Stop(val reason: StopReason) : Next
    }

    private var startedAt = 0L
    private var silences = 0
    private var retries = 0
    var onDevice = false
        private set

    fun start(onDeviceAvailable: Boolean) {
        startedAt = now(); silences = 0; retries = 0; onDevice = onDeviceAvailable
    }

    private fun timeUp() = now() - startedAt >= maxDurationMs

    /** Phrase reconnue : texte à garder (sans la formule d'arrêt) et suite. */
    fun onFinal(text: String): Pair<String, Next> {
        silences = 0; retries = 0
        val (rest, stop) = BrainDump.stripStop(text)
        return rest to when {
            stop -> Next.Stop(StopReason.STOP_PHRASE)
            timeUp() -> Next.Stop(StopReason.MAX_DURATION)
            else -> Next.Listen
        }
    }

    fun onError(code: Int): Next = when (code) {
        RecognizerErrors.NO_MATCH, RecognizerErrors.SPEECH_TIMEOUT -> {
            silences++
            when {
                silences >= maxSilences -> Next.Stop(StopReason.SILENCE)
                timeUp() -> Next.Stop(StopReason.MAX_DURATION)
                else -> Next.Listen
            }
        }
        RecognizerErrors.RECOGNIZER_BUSY, RecognizerErrors.CLIENT, RecognizerErrors.SERVER_DISCONNECTED ->
            if (++retries <= maxRetries) Next.Retry(400L * retries) else Next.Stop(StopReason.ERROR)
        RecognizerErrors.LANGUAGE_NOT_SUPPORTED, RecognizerErrors.LANGUAGE_UNAVAILABLE, RecognizerErrors.CANNOT_CHECK_SUPPORT ->
            if (onDevice) { onDevice = false; Next.SwitchToStandardEngine } else Next.Stop(StopReason.UNAVAILABLE)
        RecognizerErrors.INSUFFICIENT_PERMISSIONS -> Next.Stop(StopReason.PERMISSION)
        RecognizerErrors.NETWORK, RecognizerErrors.NETWORK_TIMEOUT, RecognizerErrors.SERVER, RecognizerErrors.TOO_MANY_REQUESTS ->
            if (onDevice) { onDevice = false; Next.SwitchToStandardEngine } else Next.Stop(StopReason.NETWORK)
        else -> Next.Stop(StopReason.ERROR)
    }
}
