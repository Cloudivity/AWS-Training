package fr.mycopilot.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Dictée continue sans fenêtre : le micro reste ouvert, chaque phrase est transmise dès la pause qui la suit.
 * Uniquement sur action explicite (VOICE-01), arrêtée en quittant l'écran ; aucun audio conservé (VOICE-06).
 * Reconnaissance sur l'appareil quand elle existe (VOICE-07), sinon service de reconnaissance standard.
 */
class ContinuousDictation(private val ctx: Context, private val onText: (String) -> Unit) {
    var listening by mutableStateOf(false)
        private set
    var partial by mutableStateOf("")
        private set

    /** Niveau sonore normalisé 0..1, pour montrer que le micro entend. */
    var level by mutableFloatStateOf(0f)
        private set
    var lastStop by mutableStateOf<StopReason?>(null)
        private set
    var onDevice by mutableStateOf(false)
        private set

    private val loop = DictationLoop()
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(ctx) || SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (listening) return
        if (!hasPermission()) { lastStop = StopReason.PERMISSION; return }
        if (!available()) { lastStop = StopReason.UNAVAILABLE; return }
        loop.start(SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))
        lastStop = null
        listening = true
        createRecognizer()
        listen()
    }

    fun stop(reason: StopReason = StopReason.USER) {
        main.removeCallbacksAndMessages(null)
        recognizer?.let { r -> runCatching { r.cancel() }; runCatching { r.destroy() } }
        recognizer = null
        if (listening) lastStop = reason
        listening = false
        partial = ""
        level = 0f
    }

    private fun createRecognizer() {
        recognizer?.let { runCatching { it.destroy() } }
        onDevice = loop.onDevice
        recognizer = (if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx))
            .also { it.setRecognitionListener(listener) }
    }

    private fun listen() {
        if (!listening) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
        runCatching { recognizer?.startListening(intent) }.onFailure { stop(StopReason.ERROR) }
    }

    private fun follow(next: DictationLoop.Next) {
        when (next) {
            DictationLoop.Next.Listen -> main.post { listen() }
            is DictationLoop.Next.Retry -> main.postDelayed({ listen() }, next.delayMs)
            DictationLoop.Next.SwitchToStandardEngine -> main.post { createRecognizer(); listen() }
            is DictationLoop.Next.Stop -> stop(next.reason)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { partial = "" }
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) { level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() { level = 0f }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { partial = it }
        }

        override fun onResults(results: Bundle?) {
            if (!listening) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            partial = ""
            if (text.isBlank()) { follow(loop.onError(RecognizerErrors.NO_MATCH)); return }
            val (rest, next) = loop.onFinal(text)
            if (rest.isNotBlank()) onText(rest)
            follow(next)
        }

        override fun onError(error: Int) {
            if (!listening) return
            follow(loop.onError(error))
        }
    }
}

/** Dictée continue liée à l'écran : coupée dès que l'écran n'est plus visible. */
@Composable
fun rememberContinuousDictation(onText: (String) -> Unit): ContinuousDictation {
    val ctx = LocalContext.current
    val currentOnText by rememberUpdatedState(onText)
    val dictation = remember { ContinuousDictation(ctx.applicationContext) { currentOnText(it) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) dictation.stop(StopReason.LEFT_SCREEN) }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            dictation.stop(StopReason.LEFT_SCREEN)
        }
    }
    return dictation
}
