package fr.mycopilot.app.ui.focus

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.SupportMode
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.SupportModeAdvisor
import fr.mycopilot.app.focus.FocusMachine
import fr.mycopilot.app.focus.FocusProfile
import fr.mycopilot.app.focus.FocusTimerState
import fr.mycopilot.app.focus.Phase
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.ScaleInput
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** §18 Focus : démarrage sans tâche obligatoire, minuteur, distractions, bilan sans sanction. */
@Composable
fun FocusScreen(nav: NavController, goal: String?, taskId: Long?, videoId: Long?, projectId: Long?, minutes: Int?) {
    val c = LocalContainer.current
    val state by c.focus.state.collectAsStateWithLifecycle()
    val s = state
    var fullscreen by remember { mutableStateOf(false) }

    AppScreen(
        "Focus", onBack = { nav.popBackStack() },
        actions = {
            if (s != null && !s.finished) IconButton(onClick = { fullscreen = !fullscreen }) {
                Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Plein écran")
            }
        },
    ) { padding ->
        ScrollColumn(padding) {
            when {
                s != null && !s.finished -> RunningTimer(s, fullscreen)
                s != null && s.finished -> Summary(s)
                else -> Setup(goal, taskId, videoId, projectId, minutes)
            }
        }
    }
}

@Composable
private fun Setup(goal: String?, taskId: Long?, videoId: Long?, projectId: Long?, minutes: Int?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val latest by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    val recent by c.db.focus().observeRecent().collectAsStateWithLifecycle(emptyList())
    val dayState by c.db.checkIns().observeDay(Dates.todayEpoch()).collectAsStateWithLifecycle(null)
    var objective by remember { mutableStateOf(goal ?: "") }
    var profile by remember { mutableStateOf(if (minutes != null && minutes <= 2) FocusProfile.MICRO else if (minutes != null) FocusProfile.LIBRE else FocusProfile.CLASSIQUE) }
    var focusMin by remember { mutableStateOf((minutes ?: settings.focusMin).toString()) }
    var breakMin by remember { mutableStateOf(settings.shortBreakMin.toString()) }
    var cycles by remember { mutableStateOf((if (minutes != null) 1 else settings.cycles).toString()) }
    var autoNext by remember { mutableStateOf(settings.autoStartNext) }
    val todayCheck = latest?.takeIf { Dates.epochDayOf(it.at) == Dates.todayEpoch() }
    val mode = dayState?.support ?: SupportModeAdvisor.advise(todayCheck, settings.fatigueThreshold).mode
    val suggested = SupportModeAdvisor.suggestedFocusMinutes(mode)

    SectionCard("Objectif unique") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(objective, { objective = it }, "Sur quoi ? (facultatif)", modifier = Modifier.weight(1f))
            MicButton { objective = it }
        }
    }
    SectionCard("Profil") {
        ChoiceChips(FocusProfile.entries, profile, { it.label }) { p ->
            p?.let {
                profile = it
                focusMin = it.focusMin.toString(); breakMin = it.shortBreakMin.toString(); cycles = it.cycles.toString()
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(focusMin, { focusMin = it.filter(Char::isDigit) }, "Concentration (min)", Modifier.weight(1f), number = true)
            Field(breakMin, { breakMin = it.filter(Char::isDigit) }, "Pause (min)", Modifier.weight(1f), number = true)
            Field(cycles, { cycles = it.filter(Char::isDigit) }, "Cycles", Modifier.weight(1f), number = true)
        }
        LabeledSwitch("Enchaîner automatiquement", autoNext, "Désactivé par défaut : chaque phase attend votre feu vert.") { autoNext = it }
        if (suggested.isNotEmpty()) Text("Suggestion selon l'état du jour (${mode.label}) : ${suggested.joinToString(" à ")} min.", style = MaterialTheme.typography.bodySmall)
        if (mode == SupportMode.PAUSE) Text("Mode Pause actif : aucune obligation de démarrer.", color = MaterialTheme.colorScheme.tertiary)
    }
    Button(modifier = Modifier.fillMaxWidth(), onClick = {
        val f = focusMin.toIntOrNull()?.coerceIn(1, 180) ?: 25
        val config = settings.focusConfig().copy(
            focusMin = f, shortBreakMin = breakMin.toIntOrNull()?.coerceIn(0, 60) ?: 5,
            longBreakMin = if (profile == FocusProfile.CLASSIQUE) settings.longBreakMin else profile.longBreakMin,
            totalCycles = cycles.toIntOrNull()?.coerceIn(1, 12) ?: 1, autoStartNext = autoNext,
        )
        c.focus.start(objective, profile.name, config, taskId, videoId, projectId)
        if (!c.notifier.canPost()) toast(ctx, "Notifications désactivées : le minuteur fonctionne, sans alerte de fin de phase.")
    }) { Text("Démarrer") }
    OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, modifier = Modifier.fillMaxWidth()) {
        Text("Mode Ne pas déranger du système (facultatif)")
    }
    SectionCard("Sessions récentes") {
        if (recent.isEmpty()) EmptyHint("Aucune session.")
        recent.take(6).forEach { r ->
            Text("${Dates.formatDateTime(r.startedAt)} · ${r.goal} · ${Dates.formatDuration(r.focusSeconds)} · ${r.status.label}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RunningTimer(s: FocusTimerState, fullscreen: Boolean) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val view = LocalView.current
    DisposableEffect(fullscreen) { view.keepScreenOn = fullscreen; onDispose { view.keepScreenOn = false } }
    val remaining = FocusMachine.remaining(s, now)
    var distraction by remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${s.phase.label} · cycle ${s.cycle}/${s.config.totalCycles}", style = MaterialTheme.typography.titleMedium)
        Text(s.goal, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { FocusMachine.progress(s, now) }, modifier = Modifier.size(if (fullscreen) 280.dp else 220.dp), strokeWidth = 10.dp)
            Text(
                Dates.formatTimecode(remaining), fontSize = if (fullscreen) 64.sp else 48.sp, fontWeight = FontWeight.Light,
                modifier = Modifier.semantics { contentDescription = "Temps restant ${Dates.formatDuration(remaining / 1000)}" },
            )
        }
        when {
            s.awaitingNext -> {
                Text(if (s.phase == Phase.FOCUS) "Pause terminée. Prêt pour le cycle suivant ?" else "Bloc terminé. ${s.phase.label} proposée.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.focus.startNext() }) { Text(if (s.phase == Phase.FOCUS) "Démarrer le cycle" else "Démarrer la pause") }
                    if (s.phase != Phase.FOCUS) OutlinedButton(onClick = { c.focus.skipBreak() }) { Text("Passer la pause") }
                }
            }
            s.running -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { c.focus.pause() }) { Text("Pause") }
                OutlinedButton(onClick = { c.focus.addTime(5) }) { Text("+5 min") }
                if (s.phase != Phase.FOCUS) OutlinedButton(onClick = { c.focus.skipBreak() }) { Text("Passer") }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { c.focus.resume() }) { Text("Reprendre") }
                OutlinedButton(onClick = { c.focus.addTime(5) }) { Text("+5 min") }
            }
        }
        TextButton(onClick = { c.focus.stop() }) { Text("Terminer maintenant (sans pénalité)") }
        s.taskId?.let { fr.mycopilot.app.ui.activation.LaunchKitChips(it) }
    }
    if (!fullscreen) SectionCard("Une pensée parasite ?") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(distraction, { distraction = it }, "La noter et revenir à la tâche", modifier = Modifier.weight(1f))
            MicButton { distraction = it }
        }
        FilledTonalButton(enabled = distraction.isNotBlank(), onClick = {
            c.focus.captureDistraction(distraction); distraction = ""
            toast(ctx, "Rangée dans la boîte de réception ; le chronomètre continue.")
        }) { Text("Ranger dans la boîte de réception") }
        Text("Interruptions notées : ${s.interruptions}", style = MaterialTheme.typography.bodySmall)
        Text("Rappels ordinaires et messages flottants sont différés pendant le bloc.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Summary(s: FocusTimerState) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var effort by remember { mutableStateOf<Int?>(null) }
    var concentration by remember { mutableStateOf<Int?>(null) }
    var next by remember { mutableStateOf("") }
    // Pari prévu / vécu fait avant cette session (démarreur) : noté ici, sans attendre la notification.
    var bet by remember { mutableStateOf<fr.mycopilot.app.data.db.ExperienceEntity?>(null) }
    var lived by remember { mutableStateOf<Int?>(null) }
    var livedEffort by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(s.taskId) { bet = s.taskId?.let { c.db.activation().pendingForTask(it) } }
    SectionCard("Bilan de la session") {
        Text(s.goal, fontWeight = FontWeight.SemiBold)
        Text("Concentration : ${Dates.formatDuration(s.focusAccumulatedMs / 1000)} · cycles terminés : ${s.completedCycles}/${s.config.totalCycles} · interruptions : ${s.interruptions}")
        Text("Une session partielle compte : aucune sanction pour un arrêt.", style = MaterialTheme.typography.bodySmall)
        ScaleInput("Effort perçu", effort) { effort = it }
        ScaleInput("Concentration perçue", concentration) { concentration = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(next, { next = it }, "Où en êtes-vous ? (prochaine étape)", Modifier.weight(1f), singleLine = false)
            MicButton("Où en êtes-vous ?") { next = it }
        }
        if (s.taskId != null) Text("Elle s'affichera quand vous reprendrez la tâche.", style = MaterialTheme.typography.bodySmall)
        bet?.let { b ->
            Text("Votre pari : " + listOfNotNull(b.expectedPleasure?.let { "plaisir $it" }, b.expectedEffort?.let { "effort $it" }).joinToString(", "), fontWeight = FontWeight.Medium)
            fr.mycopilot.app.ui.activation.PleasureScore("Plaisir vécu", lived) { lived = it }
            fr.mycopilot.app.ui.activation.EffortScore("Effort vécu", livedEffort) { livedEffort = it }
        }
        Button(onClick = {
            scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                c.db.focus().get(s.sessionId)?.let { c.db.focus().upsert(it.copy(effort = effort, concentration = concentration, nextStep = next)) }
                if (next.isNotBlank()) s.taskId?.let { c.tasks.setResumeNote(it, next) }
                bet?.let { b -> if (lived != null || livedEffort != null) android.widget.Toast.makeText(ctx, fr.mycopilot.app.domain.ExperienceInsights.feedback(c.activation.rate(b, lived, livedEffort)), android.widget.Toast.LENGTH_LONG).show() }
                s.videoId?.let { vid -> if (next.isNotBlank()) c.db.videos().get(vid)?.let { v -> c.db.videos().upsert(v.copy(manualMarker = next)) } }
                c.focus.dismissSummary()
            }
        }) { Text("Enregistrer et fermer") }
        TextButton(onClick = { c.focus.dismissSummary() }) { Text("Fermer sans bilan") }
    }
}
