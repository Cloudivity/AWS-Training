package com.neurocompass.app.ui.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.neurocompass.app.MainActivity
import com.neurocompass.app.core.BrainDump
import com.neurocompass.app.core.VoiceText
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.voice.MicButton
import com.neurocompass.app.ui.voice.VoiceBanner
import com.neurocompass.app.ui.voice.rememberVoiceInput
import com.neurocompass.app.widget.CaptureTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface Phase {
    data object Loading : Phase
    data object NeedsSetup : Phase
    data object Edit : Phase
    data class Saved(val message: String, val offerHelp: Boolean) : Phase
}

@Composable
fun VoiceCaptureScreen(target: CaptureTarget, onClose: () -> Unit, onOpenApp: (String) -> Unit) {
    val repo = LocalAppContainer.current.repository
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<Phase>(Phase.Loading) }
    var text by rememberSaveable { mutableStateOf("") }
    var dayOffset by rememberSaveable { mutableStateOf<Int?>(0) }
    var saveRequested by remember { mutableStateOf(false) }
    val voice = rememberVoiceInput { segment ->
        text = VoiceText.append(text, segment, newLine = target == CaptureTarget.NOTE).take(4000)
    }

    suspend fun save() {
        val content = text.trim()
        if (content.isEmpty()) return
        phase = when (target) {
            CaptureTarget.NOTE -> {
                val r = repo.captureNotes(content, null)
                Phase.Saved(
                    if (r.count == 1) "✓ 1 pensée déposée dans le vide-tête." else "✓ ${r.count} pensées déposées dans le vide-tête.",
                    offerHelp = r.mayIndicateDistress,
                )
            }
            CaptureTarget.TASK -> {
                val titles = VoiceText.toTaskTitles(content).ifEmpty { listOf(BrainDump.cleanTitle(content)) }
                val day = dayOffset?.let { repo.today() + it }
                titles.forEach { repo.quickAddTask(it, day) }
                val when_ = when (dayOffset) {
                    0 -> " pour aujourd'hui"
                    1 -> " pour demain"
                    else -> ""
                }
                Phase.Saved(
                    (if (titles.size == 1) "✓ Tâche ajoutée$when_ : " else "✓ ${titles.size} tâches ajoutées$when_ : ") + titles.joinToString(" · "),
                    offerHelp = false,
                )
            }
        }
        text = ""
    }

    // Au lancement : vérifier que l'application est configurée, puis écouter tout de suite.
    LaunchedEffect(Unit) {
        if (!repo.profileNow().onboardingDone) {
            phase = Phase.NeedsSetup
        } else {
            phase = Phase.Edit
            voice.toggle()
        }
    }

    // « Enregistrer » pendant l'écoute : on attend la dernière phrase, puis on enregistre.
    LaunchedEffect(saveRequested, voice.listening) {
        if (!saveRequested) return@LaunchedEffect
        if (voice.listening) {
            delay(4_000)
            if (saveRequested && voice.listening) voice.cancel()
            return@LaunchedEffect
        }
        saveRequested = false
        save()
    }

    // Confirmation brève, puis fermeture automatique.
    LaunchedEffect(phase) {
        val p = phase
        if (p is Phase.Saved && !p.offerHelp) {
            delay(2_500)
            onClose()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (text.isBlank() && !voice.listening) onClose()
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .imePadding(),
        ) {
            Column(
                Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(target.title, style = MaterialTheme.typography.titleLarge)
                when (val p = phase) {
                    Phase.Loading -> Unit
                    Phase.NeedsSetup -> {
                        Text("NeuroCompass n'est pas encore configurée. Ouvre l'application une première fois.", style = MaterialTheme.typography.bodyLarge)
                        BigButton("Ouvrir NeuroCompass", onClick = { onOpenApp(android.content.Intent.ACTION_MAIN) })
                    }
                    is Phase.Saved -> {
                        Text(p.message, style = MaterialTheme.typography.bodyLarge)
                        if (p.offerHelp) {
                            Text(
                                "Ce que tu as dit semble lourd à porter. Si tu traverses une détresse importante, une aide humaine est disponible.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            SoftButton("Voir l'aide", onClick = { onOpenApp(MainActivity.ACTION_HELP) }, modifier = Modifier.fillMaxWidth())
                        }
                        Row {
                            TextButton(onClick = {
                                onOpenApp(if (target == CaptureTarget.NOTE) MainActivity.ACTION_CAPTURE else MainActivity.ACTION_TASKS)
                            }) { Text(if (target == CaptureTarget.NOTE) "Voir le vide-tête" else "Voir mes tâches") }
                            TextButton(onClick = onClose) { Text("Fermer") }
                        }
                    }
                    Phase.Edit -> {
                        VoiceBanner(
                            voice,
                            hint = if (target == CaptureTarget.NOTE) "Parle librement : chaque pause devient une nouvelle pensée."
                            else "Dis une ou plusieurs tâches, par exemple « appeler le plombier et réserver le restaurant ».",
                        )
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it.take(4000) },
                            label = { Text("Texte dicté (modifiable)") },
                            minLines = 3,
                            trailingIcon = { MicButton(voice) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (target == CaptureTarget.TASK) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf<Pair<String, Int?>>("Aujourd'hui" to 0, "Demain" to 1, "Sans date" to null).forEach { (label, d) ->
                                    FilterChip(selected = dayOffset == d, onClick = { dayOffset = d }, label = { Text(label) })
                                }
                            }
                            val titles = VoiceText.toTaskTitles(text)
                            if (titles.size > 1) {
                                Text("Sera enregistré en ${titles.size} tâches : ${titles.joinToString(" · ")}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        BigButton(
                            "Enregistrer",
                            enabled = text.isNotBlank() || voice.listening,
                            onClick = {
                                if (voice.listening) {
                                    saveRequested = true
                                    voice.toggle()
                                } else {
                                    scope.launch { save() }
                                }
                            },
                        )
                        TextButton(onClick = { voice.cancel(); onClose() }) { Text("Annuler") }
                    }
                }
            }
        }
    }
}
