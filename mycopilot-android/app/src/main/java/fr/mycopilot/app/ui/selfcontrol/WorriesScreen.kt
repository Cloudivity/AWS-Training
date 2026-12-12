package fr.mycopilot.app.ui.selfcontrol

import kotlinx.coroutines.Dispatchers
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.security.findActivity
import fr.mycopilot.app.ui.components.rememberVoiceInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Mic
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.JournalEntity
import fr.mycopilot.app.data.db.JournalKind
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.FrenchText
import fr.mycopilot.app.domain.VoiceCommandParser
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.SensitiveGate
import fr.mycopilot.app.ui.components.TimeButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Moment soucis (technique de report des inquiétudes) : les soucis posés dans le vide-tête attendent ici ;
 * une fois par jour, un temps limité pour les relire et décider de chacun. En dehors, plus besoin d'y penser.
 */
@Composable
fun WorriesScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val all by c.db.selfControl().observeJournalByContext(BrainDump.SOUCI_CONTEXT).collectAsStateWithLifecycle(emptyList())
    val pending = all.filter { it.success == null }.sortedBy { it.at }
    val soothed = all.filter { it.success == true }.take(10)
    var keptToday by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var endsAt by rememberSaveable { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(endsAt) {
        while (endsAt > 0 && now < endsAt) { delay(1_000); now = System.currentTimeMillis() }
    }

    fun update(j: JournalEntity, label: String) = scope.launch {
        c.db.selfControl().upsertJournal(j)
        val previous = all.firstOrNull { it.id == j.id }
        if (previous != null) c.undo.offer(label) { c.db.selfControl().upsertJournal(previous) }
    }

    AppScreen("Moment soucis", onBack = { nav.popBackStack() }) { padding ->
        SensitiveGate("Journal") {
            ScrollColumn(padding) {
                SectionCard {
                    Text(
                        "Vos soucis sont notés ici : inutile de les garder en tête. Chaque jour à ${Dates.formatTime(settings.worryMin)}, " +
                            "prenez ${settings.worryDurationMin} minutes pour les relire. Pour chacun : apaisé, une action à faire, ou toujours là.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val remaining = endsAt - now
                    when {
                        endsAt == 0L -> Button(onClick = {
                            now = System.currentTimeMillis(); endsAt = now + settings.worryDurationMin * 60_000L
                        }) { Icon(Icons.Default.Schedule, null); Text("  Commencer (${settings.worryDurationMin} min)") }
                        remaining > 0 -> {
                            Text("Il reste ${Dates.formatDuration(remaining / 1000)}", style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(
                                progress = { 1f - remaining.toFloat() / (settings.worryDurationMin * 60_000f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> {
                            Text("Le moment soucis est terminé. Refermez le carnet : tout reste noté ici jusqu'à demain.", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { endsAt = 0L }) { Text("Recommencer") }
                        }
                    }
                }

                SectionCard("Poser un souci") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(draft, { draft = it }, "Ce qui vous inquiète", Modifier.weight(1f), singleLine = false)
                        MicButton("Quel souci voulez-vous poser ?") { draft = it }
                    }
                    Button(enabled = draft.isNotBlank(), onClick = {
                        val text = draft.trim()
                        draft = ""
                        scope.launch { c.db.selfControl().upsertJournal(JournalEntity(kind = JournalKind.COACHING, context = BrainDump.SOUCI_CONTEXT, note = text)) }
                    }) { Text("Poser") }
                }

                Text(
                    if (pending.isEmpty()) "Aucun souci en attente" else "En attente (${pending.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (pending.isEmpty()) EmptyHint("Rien à relire. Les soucis dictés dans le vide-tête arrivent ici.")
                pending.forEach { j ->
                    val kept = j.id in keptToday
                    SectionCard(
                        "Posé ${Dates.relativeDay(Dates.epochDayOf(j.at)).lowercase()} à ${Dates.formatClock(j.at)}",
                        container = if (kept) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    ) {
                        Text(j.note.ifBlank { j.thought }, style = MaterialTheme.typography.bodyLarge)
                        if (kept) {
                            Text("Gardé pour le prochain moment soucis.", style = MaterialTheme.typography.bodySmall)
                        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                update(j.copy(success = true, behaviorAdopted = "Apaisé le ${Dates.formatDateTime(System.currentTimeMillis())}"), "Souci apaisé")
                            }) { Icon(Icons.Default.Check, null); Text(" Apaisé") }
                            TextButton(onClick = {
                                scope.launch {
                                    val text = j.note.ifBlank { j.thought }.trim()
                                    val taskId = c.tasks.save(
                                        TaskEntity(
                                            title = text.lineSequence().first().take(120),
                                            description = "Depuis le moment soucis : $text",
                                            space = VoiceCommandParser.guessSpace(FrenchText.normalize(text)).takeIf { it != Space.COACHING } ?: Space.PERSONNEL,
                                        ),
                                    )
                                    c.db.selfControl().upsertJournal(j.copy(success = true, behaviorAdopted = "Transformé en tâche"))
                                    c.undo.offer("Tâche créée depuis le souci") {
                                        c.tasks.get(taskId)?.let { c.tasks.delete(it) }
                                        c.db.selfControl().upsertJournal(j)
                                    }
                                }
                            }) { Icon(Icons.Default.AddTask, null); Text(" En faire une tâche") }
                            TextButton(onClick = { keptToday = keptToday + j.id }) { Text("Toujours là") }
                        }
                    }
                }

                if (soothed.isNotEmpty()) SectionCard("Apaisés récemment") {
                    soothed.forEach { j ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(j.note.ifBlank { j.thought }, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { update(j.copy(success = null, behaviorAdopted = ""), "Souci rouvert") }) { Text("Rouvrir") }
                        }
                    }
                }

                SectionCard("Réglages") {
                    LabeledSwitch("Rappel quotidien du moment soucis", settings.worryEnabled, "Seulement s'il y a des soucis en attente ; jamais pendant les heures silencieuses.") { on ->
                        c.settings.update { it.copy(worryEnabled = on) }
                        c.reminders.scheduleDaily()
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TimeButton("Heure", settings.worryMin, Modifier.weight(1f)) { m ->
                            m?.let { v -> c.settings.update { it.copy(worryMin = v) }; c.reminders.scheduleDaily() }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Durée", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf(10, 15, 20, 30), settings.worryDurationMin, { "$it min" }) { d -> d?.let { v -> c.settings.update { it.copy(worryDurationMin = v) } } }
                    OutlinedButton(onClick = { nav.popBackStack() }) { Text("Refermer le carnet") }
                }
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

/**
 * « Poser un souci » depuis le widget : écriture seule, sans déverrouiller le journal, car rien d'existant n'est
 * affiché. Le souci rejoint le moment soucis ; « Terminé » ramène là où vous étiez.
 */
@Composable
fun WorryCaptureScreen(nav: NavController, startVoice: Boolean) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    var posted by rememberSaveable { mutableIntStateOf(0) }
    var voiceConsumed by rememberSaveable { mutableStateOf(false) }
    val listen = rememberVoiceInput("Quel souci voulez-vous poser ?") { said -> draft = if (draft.isBlank()) said else "$draft $said" }
    LaunchedEffect(Unit) { if (startVoice && !voiceConsumed) { voiceConsumed = true; listen() } }
    val whenRead = if (settings.worryEnabled) "au moment soucis de ${Dates.formatTime(settings.worryMin)}" else "au prochain moment soucis"

    fun finish() {
        if (!nav.popBackStack()) nav.go("today")
        // Ouvert depuis l'écran d'accueil : on y retourne, comme après une capture rapide.
        ctx.findActivity()?.moveTaskToBack(true)
    }

    AppScreen("Poser un souci", onBack = { finish() }) { padding ->
        ScrollColumn(padding) {
            Text(
                "Notez-le et laissez-le ici : vous le relirez $whenRead. Inutile de le garder en tête d'ici là.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(draft, { draft = it }, "Ce qui vous inquiète", Modifier.weight(1f), singleLine = false)
                IconButton(onClick = listen) { Icon(Icons.Default.Mic, "Dicter le souci") }
            }
            Button(enabled = draft.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                val text = draft.trim()
                draft = ""
                scope.launch(Dispatchers.Main) {
                    c.db.selfControl().upsertJournal(JournalEntity(kind = JournalKind.COACHING, context = BrainDump.SOUCI_CONTEXT, note = text))
                    posted++
                }
            }) { Text("Poser") }
            if (posted > 0) SectionCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    if (posted == 1) "C'est noté. Vous pouvez le laisser de côté jusqu'au moment soucis."
                    else "$posted soucis notés. Vous pouvez les laisser de côté jusqu'au moment soucis.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text("Un autre ? Écrivez-le ci-dessus. Sinon :", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { finish() }) { Text("Terminé") }
            }
        }
    }
}
