package com.neurocompass.app.ui.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neurocompass.app.R
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.ui.LocalAppContainer
import kotlinx.coroutines.launch

// --- Moteur de reconnaissance (abstrait pour les tests) ------------------------------------------

interface SpeechEvents {
    fun onPartial(text: String)
    fun onFinal(text: String)
    fun onError(code: Int)
    fun onLevel(rmsDb: Float)
}

interface SpeechEngine {
    fun start(events: SpeechEvents)
    fun stop()
    fun cancel()
    fun destroy()
    fun downloadModel()
}

/** Codes d'erreur de SpeechRecognizer (valeurs stables du SDK). */
object SpeechErrors {
    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val BUSY = 8
    const val PERMISSIONS = 9
    const val LANGUAGE_NOT_SUPPORTED = 12
    const val LANGUAGE_UNAVAILABLE = 13
}

sealed interface DictationState {
    data object Idle : DictationState
    data class Listening(val partial: String, val level: Float, val onDevice: Boolean) : DictationState
    data class Problem(val message: String, val canUseOnline: Boolean = false) : DictationState
}

/**
 * Dictée continue : après chaque phrase reconnue, l'écoute reprend jusqu'à ce que l'utilisateur
 * termine (ou après deux silences consécutifs). Chaque segment final est transmis à l'écran.
 */
class DictationController(private val engineFactory: (onDevice: Boolean) -> SpeechEngine) {

    var state: DictationState by mutableStateOf(DictationState.Idle)
        private set

    private var engine: SpeechEngine? = null
    private var onSegment: ((String) -> Unit)? = null
    private var continuous = false
    private var onDevice = true
    private var silences = 0
    private var heardSomething = false

    val isListening: Boolean get() = state is DictationState.Listening

    fun start(onDevice: Boolean, onSegment: (String) -> Unit) {
        release()
        this.onDevice = onDevice
        this.onSegment = onSegment
        continuous = true
        silences = 0
        heardSomething = false
        state = DictationState.Listening("", 0f, onDevice)
        engine = engineFactory(onDevice).also { it.start(events) }
    }

    /** Terminer : le dernier segment reconnu est transmis puis l'écoute s'arrête. */
    fun finish() {
        continuous = false
        engine?.stop()
    }

    fun cancel() {
        continuous = false
        engine?.cancel()
        state = DictationState.Idle
    }

    fun showProblem(message: String, canUseOnline: Boolean = false) {
        release()
        state = DictationState.Problem(message, canUseOnline)
    }

    fun dismissProblem() {
        if (state is DictationState.Problem) state = DictationState.Idle
    }

    fun release() {
        continuous = false
        engine?.destroy()
        engine = null
        if (state is DictationState.Listening) state = DictationState.Idle
    }

    private fun restart() {
        state = DictationState.Listening("", 0f, onDevice)
        engine?.start(events)
    }

    private val events = object : SpeechEvents {
        override fun onPartial(text: String) {
            (state as? DictationState.Listening)?.let { state = it.copy(partial = text) }
        }

        override fun onLevel(rmsDb: Float) {
            (state as? DictationState.Listening)?.let { state = it.copy(level = rmsDb) }
        }

        override fun onFinal(text: String) {
            if (text.isNotBlank()) {
                heardSomething = true
                silences = 0
                onSegment?.invoke(text)
            }
            if (continuous) restart() else state = DictationState.Idle
        }

        override fun onError(code: Int) {
            when (code) {
                SpeechErrors.NO_MATCH, SpeechErrors.SPEECH_TIMEOUT -> when {
                    continuous && silences < 1 -> {
                        silences++
                        restart()
                    }
                    heardSomething -> {
                        continuous = false
                        state = DictationState.Idle
                    }
                    else -> {
                        continuous = false
                        state = DictationState.Problem("Je n'ai rien entendu. Réessaie en parlant près du micro.")
                    }
                }
                SpeechErrors.CLIENT -> if (!continuous) state = DictationState.Idle
                SpeechErrors.LANGUAGE_UNAVAILABLE -> {
                    engine?.downloadModel()
                    continuous = false
                    state = DictationState.Problem(
                        "Le français hors ligne n'est pas encore installé : le téléphone le télécharge. Réessaie dans quelques minutes.",
                        canUseOnline = onDevice,
                    )
                }
                SpeechErrors.LANGUAGE_NOT_SUPPORTED -> {
                    continuous = false
                    state = DictationState.Problem("La reconnaissance hors ligne de ce téléphone ne gère pas le français.", canUseOnline = onDevice)
                }
                else -> {
                    continuous = false
                    state = DictationState.Problem(messageFor(code), canUseOnline = onDevice && code in setOf(SpeechErrors.SERVER, SpeechErrors.BUSY))
                }
            }
        }
    }

    private fun messageFor(code: Int): String = when (code) {
        SpeechErrors.NETWORK, SpeechErrors.NETWORK_TIMEOUT -> "Le service vocal n'a pas pu se connecter. Vérifie la connexion du téléphone."
        SpeechErrors.AUDIO -> "Le micro n'a pas pu être utilisé."
        SpeechErrors.BUSY -> "Le service vocal est occupé. Réessaie dans un instant."
        SpeechErrors.PERMISSIONS -> "L'autorisation du micro est nécessaire pour dicter."
        else -> "La dictée a été interrompue. Tu peux réessayer."
    }
}

// --- Implémentation Android ----------------------------------------------------------------------

object VoiceAvailability {
    /** Reconnaissance sur l'appareil : l'audio ne quitte pas le téléphone. */
    fun onDevice(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    fun online(context: Context): Boolean = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
}

class AndroidSpeechEngine(private val context: Context, private val onDevice: Boolean) : SpeechEngine {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private fun recognizer(): SpeechRecognizer = recognizer ?: (
        if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        ).also { recognizer = it }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_000L)
    }

    override fun start(events: SpeechEvents) {
        main.post {
            runCatching {
                val r = recognizer()
                r.setRecognitionListener(listener(events))
                r.startListening(intent())
            }.onFailure { events.onError(SpeechErrors.CLIENT) }
        }
    }

    override fun stop() {
        main.post { recognizer?.stopListening() }
    }

    override fun cancel() {
        main.post { recognizer?.cancel() }
    }

    override fun destroy() {
        main.post {
            recognizer?.destroy()
            recognizer = null
        }
    }

    override fun downloadModel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            main.post { runCatching { recognizer?.triggerModelDownload(intent()) } }
        }
    }

    private fun Bundle?.text(): String =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private fun listener(e: SpeechEvents) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = e.onLevel(rmsdB)
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onError(error: Int) = e.onError(error)
        override fun onResults(results: Bundle?) = e.onFinal(results.text())
        override fun onPartialResults(partialResults: Bundle?) = e.onPartial(partialResults.text())
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

// --- Intégration Compose --------------------------------------------------------------------------

class VoiceInput internal constructor(val controller: DictationController) {
    internal var startAction: () -> Unit = {}
    internal var onlineAction: () -> Unit = {}
    val state: DictationState get() = controller.state
    val listening: Boolean get() = controller.isListening
    fun toggle() = if (listening) controller.finish() else startAction()
    fun cancel() = controller.cancel()
    fun useOnline() = onlineAction()
    fun dismiss() = controller.dismissProblem()
}

/**
 * Prépare une dictée pour un champ. [onSegment] reçoit chaque phrase reconnue.
 * Ordre de préférence : reconnaissance hors ligne ; sinon, service en ligne avec accord explicite.
 */
@Composable
fun rememberVoiceInput(onSegment: (String) -> Unit): VoiceInput {
    val context = LocalContext.current
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val segmentHandler by rememberUpdatedState(onSegment)
    val controller = remember { DictationController { onDevice -> AndroidSpeechEngine(context.applicationContext, onDevice) } }
    val voice = remember(controller) { VoiceInput(controller) }
    var askOnline by remember { mutableStateOf(false) }
    DisposableEffect(controller) { onDispose { controller.release() } }

    fun startOnline() = controller.start(onDevice = false) { segmentHandler(it) }

    fun begin(preferOnDevice: Boolean = true) {
        val onlineAllowed = profile?.voiceOnlineAllowed == true
        when {
            preferOnDevice && VoiceAvailability.onDevice(context) -> controller.start(onDevice = true) { segmentHandler(it) }
            !VoiceAvailability.online(context) -> controller.showProblem("Aucune reconnaissance vocale n'est disponible sur ce téléphone.")
            onlineAllowed -> startOnline()
            else -> askOnline = true
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else controller.showProblem("L'autorisation du micro est nécessaire pour dicter. Tu peux la donner dans les réglages du téléphone.")
    }

    voice.startAction = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin()
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    voice.onlineAction = { begin(preferOnDevice = false) }

    if (askOnline) {
        AlertDialog(
            onDismissRequest = { askOnline = false },
            title = { Text("Utiliser le service vocal du téléphone ?") },
            text = {
                Text(
                    "La reconnaissance hors ligne n'est pas disponible ici. Le service vocal du téléphone (souvent Google) " +
                        "peut transmettre l'audio sur Internet pour le transcrire. NeuroCompass, lui, n'envoie rien et ne garde " +
                        "jamais l'audio. Tu pourras retirer cet accord dans Confidentialité.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askOnline = false
                    scope.launch { repo.setConsent(ConsentType.VOIX_EN_LIGNE, true) }
                    startOnline()
                }) { Text("Autoriser") }
            },
            dismissButton = { TextButton(onClick = { askOnline = false }) { Text("Non merci") } },
        )
    }
    return voice
}

/** Bouton micro, à placer en icône de fin d'un champ de texte. */
@Composable
fun MicButton(voice: VoiceInput, modifier: Modifier = Modifier) {
    IconButton(onClick = voice::toggle, modifier = modifier) {
        Icon(
            painterResource(R.drawable.ic_mic),
            contentDescription = if (voice.listening) "Terminer la dictée" else "Dicter",
            tint = if (voice.listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Bandeau d'écoute ou de problème, sous le champ concerné. */
@Composable
fun VoiceBanner(voice: VoiceInput, hint: String = "Parle librement ; le texte s'ajoute au champ.") {
    when (val s = voice.state) {
        is DictationState.Listening -> Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("J'écoute…", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { ((s.level + 2f) / 12f).coerceIn(0.05f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text(if (s.partial.isNotBlank()) s.partial else hint, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                Text(
                    if (s.onDevice) "Reconnaissance hors ligne : l'audio ne quitte pas le téléphone." else "Service vocal en ligne du téléphone.",
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = voice::toggle) { Text("Terminer") }
                    TextButton(onClick = voice::cancel) { Text("Annuler") }
                }
            }
        }
        is DictationState.Problem -> Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                Row {
                    if (s.canUseOnline) TextButton(onClick = voice::useOnline) { Text("Utiliser le service en ligne") }
                    TextButton(onClick = voice::dismiss) { Text("OK") }
                }
            }
        }
        DictationState.Idle -> Unit
    }
}
