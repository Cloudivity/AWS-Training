package com.neurocompass.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.Pomodoro
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.Task
import com.neurocompass.app.notifications.Notifier
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FocusViewModel(private val repo: Repository) : ViewModel() {

    private val controller = repo.pomodoro
    val today = repo.today()

    data class UiState(
        val s: PomodoroState,
        val remaining: Long,
        val total: Long,
        val task: Task?,
        val openTasks: List<Task>,
        val todaySessions: Int,
        val todayMinutes: Int,
        val mode: DayMode?,
    )

    private data class Context(val tasks: List<Task>, val sessions: Int, val minutes: Int, val mode: DayMode?)

    private val ticker = flow {
        while (true) {
            emit(repo.clock.nowMillis())
            delay(500)
        }
    }

    private val context = combine(
        repo.tasks(),
        repo.focusSessionsBetween(today, today),
        repo.profile,
        repo.planDay(today),
    ) { tasks, sessions, profile, pd ->
        val done = sessions.filter { it.phase == PomodoroPhase.FOCUS && it.completed }
        val mode = when {
            profile?.pauseActive == true || profile?.distressActive == true -> DayMode.PAUSE
            else -> pd?.manualMode ?: pd?.lastSuggestedMode
        }
        Context(tasks, done.size, done.sumOf { it.actualSeconds } / 60, mode)
    }

    val state: StateFlow<UiState?> = combine(controller.state, ticker, context) { s, now, c ->
        UiState(
            s = s,
            remaining = Pomodoro.remainingMillis(s, now),
            total = if (s.running || s.pausedRemainingMs != null) {
                // Durée de la phase telle qu'elle a été lancée (les réglages modifiés s'appliquent ensuite).
                maxOf(Pomodoro.durationMillis(s.phase, s), Pomodoro.remainingMillis(s, now))
            } else {
                Pomodoro.durationMillis(s.phase, s)
            },
            task = c.tasks.firstOrNull { it.id == s.taskId },
            openTasks = c.tasks.filter { it.status.isOpen && it.parentId == null },
            todaySessions = c.sessions,
            todayMinutes = c.minutes,
            mode = c.mode,
        )
    }
        .onEach { if (it.s.running && it.remaining <= 0) controller.onPhaseFinished() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun start() = viewModelScope.launch { controller.start() }
    fun pause() = viewModelScope.launch { controller.pause() }
    fun stop() = viewModelScope.launch { controller.stop() }
    fun skip() = viewModelScope.launch { controller.skip() }
    fun resetCycle() = viewModelScope.launch { controller.resetCycle() }
    fun selectTask(id: Long?) = viewModelScope.launch { controller.selectTask(id) }
    fun update(transform: (PomodoroState) -> PomodoroState) = viewModelScope.launch { controller.updateSettings(transform) }
    fun applyPreset(p: Pomodoro.Preset) = update {
        it.copy(focusMinutes = p.focus, shortBreakMinutes = p.shortBreak, longBreakMinutes = p.longBreak, sessionsBeforeLongBreak = p.every)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: FocusViewModel = viewModel { FocusViewModel(repo) }
    val ui by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var canNotify by remember { mutableStateOf(Notifier.canPost(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it }
    var pickTask by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Focus · Pomodoro") { padding ->
        val u = ui ?: return@ScreenScaffold
        val s = u.s
        val paused = !s.running && s.pausedRemainingMs != null
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (u.mode == DayMode.PAUSE) {
                InfoCard("Mode pause", "Aucune session n'est attendue aujourd'hui. Tu peux quand même en lancer une si tu le souhaites.")
            }

            Text(s.phase.label, style = MaterialTheme.typography.titleLarge, color = if (s.phase.isBreak) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
            TimerRing(remaining = u.remaining, total = u.total, phase = s.phase, status = when {
                s.running -> "en cours"
                paused -> "en pause"
                else -> "prêt"
            })
            CycleDots(done = s.completedInCycle, every = s.sessionsBeforeLongBreak)

            when {
                s.running -> {
                    BigButton("Pause", onClick = vm::pause)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LightButton("Arrêter", onClick = vm::stop)
                        SoftButton("Passer", onClick = vm::skip)
                    }
                }
                paused -> {
                    BigButton("Reprendre", onClick = vm::start)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LightButton("Arrêter", onClick = vm::stop)
                        SoftButton("Passer", onClick = vm::skip)
                    }
                }
                else -> {
                    BigButton("Démarrer · ${Pomodoro.durationMinutes(s.phase, s)} min", onClick = vm::start)
                    TextButton(onClick = vm::skip) {
                        Text(if (s.phase.isBreak) "Passer la pause" else "Passer à la pause")
                    }
                }
            }
            Text(
                "Arrêter ou passer une session ne compte jamais comme un échec. Il n'y a pas de série à tenir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            QuickCaptureCard(
                "Une pensée parasite ?",
                "Dépose-la dans le vide-tête sans quitter la session. Tu la retrouveras plus tard.",
            )

            AppCard(modifier = Modifier.clickable { pickTask = true }) {
                Text("Tâche liée", style = MaterialTheme.typography.labelLarge)
                Text(u.task?.title ?: "Aucune — session libre", style = MaterialTheme.typography.titleMedium)
                Text("Toucher pour choisir", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text(
                if (u.todaySessions == 0) "Aujourd'hui : aucune session terminée pour l'instant."
                else "Aujourd'hui : ${u.todaySessions} session(s) terminée(s) · ${u.todayMinutes} min",
                style = MaterialTheme.typography.bodyMedium,
            )

            if (!canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                AppCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("Être prévenu·e à la fin d'une session, même écran éteint ?")
                    SoftButton("Autoriser les notifications", onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) })
                }
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Durées")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pomodoro.presets.forEach { p ->
                        val selected = s.focusMinutes == p.focus && s.shortBreakMinutes == p.shortBreak &&
                            s.longBreakMinutes == p.longBreak && s.sessionsBeforeLongBreak == p.every
                        FilterChip(selected = selected, onClick = { vm.applyPreset(p) }, label = { Text(p.name) })
                    }
                }
                val suggested = u.mode?.let { Pomodoro.suggestedFocusMinutes(it) }
                if (suggested != null && suggested != s.focusMinutes && u.mode != null) {
                    AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
                        Text("Mode du jour : ${u.mode.label}. Des sessions de $suggested min sont suggérées.", style = MaterialTheme.typography.bodyMedium)
                        SoftButton("Appliquer $suggested min", onClick = { vm.update { it.copy(focusMinutes = suggested) } })
                    }
                }
                AppCard {
                    MinutesSlider("Concentration", s.focusMinutes, Pomodoro.FOCUS_RANGE, 5, "min") { v -> vm.update { it.copy(focusMinutes = v) } }
                    MinutesSlider("Pause courte", s.shortBreakMinutes, Pomodoro.SHORT_BREAK_RANGE, 1, "min") { v -> vm.update { it.copy(shortBreakMinutes = v) } }
                    MinutesSlider("Pause longue", s.longBreakMinutes, Pomodoro.LONG_BREAK_RANGE, 5, "min") { v -> vm.update { it.copy(longBreakMinutes = v) } }
                    MinutesSlider("Pause longue toutes les", s.sessionsBeforeLongBreak, Pomodoro.CYCLE_RANGE, 1, "sessions") { v -> vm.update { it.copy(sessionsBeforeLongBreak = v) } }
                    if (s.running || paused) {
                        Text("Les nouvelles durées s'appliquent à partir de la prochaine phase.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                AppCard {
                    SwitchRow("Lancer la pause automatiquement", s.autoStartBreaks) { v -> vm.update { it.copy(autoStartBreaks = v) } }
                    SwitchRow("Lancer la session suivante automatiquement", s.autoStartFocus) { v -> vm.update { it.copy(autoStartFocus = v) } }
                    SwitchRow("Alerte de fin de phase", s.alertEnabled) { v -> vm.update { it.copy(alertEnabled = v) } }
                    SwitchRow("Vibration", s.vibrate) { v -> vm.update { it.copy(vibrate = v) } }
                    Text("Pendant tes heures de repos, l'alerte reste silencieuse.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = vm::resetCycle) { Text("Recommencer le cycle") }
                }
            }
        }

        if (pickTask) {
            AlertDialog(
                onDismissRequest = { pickTask = false },
                title = { Text("Lier une tâche") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            "Aucune — session libre",
                            modifier = Modifier.fillMaxWidth().clickable { vm.selectTask(null); pickTask = false }.padding(vertical = 12.dp),
                        )
                        u.openTasks.forEach { t ->
                            Text(
                                t.title,
                                modifier = Modifier.fillMaxWidth().clickable { vm.selectTask(t.id); pickTask = false }.padding(vertical = 12.dp),
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { pickTask = false }) { Text("Fermer") } },
            )
        }
    }
}

@Composable
private fun TimerRing(remaining: Long, total: Long, phase: PomodoroPhase, status: String) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val color = if (phase.isBreak) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val progress = if (total <= 0) 0f else (remaining.toFloat() / total).coerceIn(0f, 1f)
    val label = Pomodoro.format(remaining)
    Box(
        Modifier.size(250.dp).semantics { contentDescription = "${phase.label}, $label restantes, $status" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(250.dp)) {
            val stroke = 18.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 56.sp, style = MaterialTheme.typography.displayMedium)
            Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CycleDots(done: Int, every: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(every) { i ->
                Surface(
                    shape = CircleShape,
                    color = if (i < done % every || (done > 0 && done % every == 0)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(12.dp),
                ) {}
            }
        }
        Text("Pause longue toutes les $every sessions", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Curseur de durée : la valeur n'est enregistrée qu'au relâchement. */
@Composable
private fun MinutesSlider(label: String, value: Int, range: IntRange, step: Int, unit: String, onCommit: (Int) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val positions = (range.last - range.first) / step
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("${local.toInt()} $unit", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = local,
            onValueChange = { local = (Math.round(it / step) * step).toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()) },
            onValueChangeFinished = { onCommit(local.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (positions - 1).coerceAtLeast(0),
            modifier = Modifier.semantics { contentDescription = "$label : ${local.toInt()} $unit" },
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
