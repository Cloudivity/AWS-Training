package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.AdaptiveEngine
import com.neurocompass.app.core.HabitOutcome
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.core.SuggestionKind
import com.neurocompass.app.core.TaskQueries
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.navigateTab
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * Rituels guidés de 2 minutes (§07 « clôture cognitive », « préparer la prochaine action »).
 * Chaque étape est facultative et peut être passée.
 */
class RitualViewModel(private val repo: Repository, val morning: Boolean) : ViewModel() {

    val today = repo.today()
    var step by mutableIntStateOf(0)

    data class Day(
        val wellbeingConsent: Boolean,
        val bedtime: Int,
        val openTasks: List<com.neurocompass.app.data.Task>,
        val inProgress: List<com.neurocompass.app.data.Task>,
        val doneToday: List<String>,
        val focusSessions: Int,
        val focusMinutes: Int,
        val habitsDone: List<String>,
        val moments: List<String>,
        val notesToSort: Int,
    )

    val day = combine(
        combine(repo.profile, repo.tasks(), repo.notes()) { p, t, n -> Triple(p, t, n) },
        repo.focusSessionsBetween(today, today),
        repo.habitLogsBetween(today, today),
        repo.habitDefinitions(),
        repo.experiencesBetween(today, today),
    ) { (profile, tasks, notes), sessions, logs, defs, experiences ->
        val zone = ZoneId.systemDefault()
        fun isToday(ms: Long?) = ms != null && Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay() == today
        val focus = sessions.filter { it.phase == PomodoroPhase.FOCUS && it.completed }
        Day(
            wellbeingConsent = profile?.wellbeingConsent == true,
            bedtime = profile?.bedtimeMinutes ?: 22 * 60,
            openTasks = tasks.filter { it.status.isOpen && it.parentId == null }.sortedWith(TaskQueries.comparator(TaskQueries.Sort.PRIORITE, today)),
            inProgress = tasks.filter { it.status == TaskStatus.EN_COURS && it.parentId == null },
            doneToday = tasks.filter { it.status == TaskStatus.FAITE && isToday(it.completedAt) }.map { it.title },
            focusSessions = focus.size,
            focusMinutes = focus.sumOf { it.actualSeconds } / 60,
            habitsDone = logs.filter { it.outcome != HabitOutcome.PAS_AUJOURDHUI }.mapNotNull { l -> defs.firstOrNull { it.id == l.habitId }?.name }.distinct(),
            moments = experiences.filter { it.taskId == null }.map { it.label }.distinct(),
            notesToSort = notes.count { it.status == NoteStatus.A_TRIER },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Matin
    var checkIn by mutableStateOf(DailyCheckIn(epochDay = today))
    var decision by mutableStateOf<AdaptiveEngine.Decision?>(null)
        private set

    // Soir
    val resumeNotes = mutableStateMapOf<Long, String>()
    var tomorrowTaskId by mutableStateOf<Long?>(null)
    var tomorrowFirstStep by mutableStateOf("")

    init {
        viewModelScope.launch {
            repo.checkIn(today).first()?.let { checkIn = it }
        }
    }

    fun saveCheckIn() = viewModelScope.launch {
        if (!checkIn.isEmpty) repo.saveCheckIn(checkIn)
        step++
    }

    fun togglePriority(id: Long, day: Long = today, onLimit: () -> Unit = {}) = viewModelScope.launch {
        if (!repo.togglePriority(id, day)) onLimit()
    }

    fun computeDecision() = viewModelScope.launch { decision = repo.currentDecision() }

    fun saveResumeNotes() = viewModelScope.launch {
        resumeNotes.forEach { (id, note) -> repo.saveResumeNote(id, note.trim()) }
        step++
    }

    fun saveTomorrow() = viewModelScope.launch {
        tomorrowTaskId?.let { id ->
            val task = repo.getTask(id)
            if (task != null && task.priorityDay != today + 1) repo.togglePriority(id, today + 1)
            if (tomorrowFirstStep.isNotBlank()) repo.setFirstStep(id, tomorrowFirstStep.trim())
            repo.setPlannedDay(id, today + 1)
        }
        step++
    }

    fun finish(onDone: () -> Unit) = viewModelScope.launch {
        repo.markRitualDone(today, morning)
        onDone()
    }

    fun startPomodoro(taskId: Long?, onStarted: () -> Unit) = viewModelScope.launch {
        repo.markRitualDone(today, morning)
        repo.pomodoro.startFocusFor(taskId)
        onStarted()
    }
}

@Composable
fun RitualScreen(nav: NavController, morning: Boolean) {
    val repo = LocalAppContainer.current.repository
    val vm: RitualViewModel = viewModel(key = "ritual-$morning") { RitualViewModel(repo, morning) }
    val d by vm.day.collectAsStateWithLifecycle()
    var limitMessage by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(title = if (morning) "Démarrer ma journée" else "Clôturer ma journée", onBack = { nav.popBackStack() }) { padding ->
        val day = d ?: return@ScreenScaffold
        val steps = if (morning) {
            listOfNotNull(if (day.wellbeingConsent) "checkin" else null, "priorites", "action")
        } else {
            listOf("fait", "reprise", "demain", "vide-tete", "fin")
        }
        val current = steps.getOrNull(vm.step)
        LaunchedEffect(current) { if (current == "action" && vm.decision == null) vm.computeDecision() }
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (current != null) {
                Text("Étape ${vm.step + 1} sur ${steps.size} · 2 minutes, tout est facultatif", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { (vm.step + 1f) / steps.size }, modifier = Modifier.fillMaxWidth())
            }
            when (current) {
                // ---------------- Matin ----------------
                "checkin" -> {
                    Text("Comment ça va ce matin ?", style = MaterialTheme.typography.headlineSmall)
                    AppCard {
                        OptionalScale("Envie d'agir", vm.checkIn.motivation, { v -> vm.checkIn = vm.checkIn.copy(motivation = v) })
                        OptionalScale("Plaisir ressenti", vm.checkIn.pleasure, { v -> vm.checkIn = vm.checkIn.copy(pleasure = v) })
                        OptionalScale("Fatigue", vm.checkIn.fatigue, { v -> vm.checkIn = vm.checkIn.copy(fatigue = v) })
                        OptionalScale("Concentration", vm.checkIn.attention, { v -> vm.checkIn = vm.checkIn.copy(attention = v) })
                        OptionalScale("Qualité du sommeil", vm.checkIn.sleepQuality, { v -> vm.checkIn = vm.checkIn.copy(sleepQuality = v) })
                    }
                    BigButton("Continuer", onClick = { vm.saveCheckIn() })
                    TextButton(onClick = { vm.step++ }) { Text("Passer cette étape") }
                }
                "priorites" -> {
                    Text("Ce qui compte aujourd'hui", style = MaterialTheme.typography.headlineSmall)
                    Text("Trois priorités maximum. Une seule suffit, surtout les jours difficiles.", style = MaterialTheme.typography.bodyMedium)
                    if (day.openTasks.isEmpty()) EmptyHint("Aucune tâche ouverte : la journée peut rester légère.")
                    day.openTasks.take(10).forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.togglePriority(t.id) { limitMessage = "Trois priorités maximum." } }) {
                            Checkbox(checked = t.priorityDay == vm.today, onCheckedChange = { vm.togglePriority(t.id) { limitMessage = "Trois priorités maximum." } })
                            Text(t.title)
                        }
                    }
                    limitMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    BigButton("Continuer", onClick = { vm.step++; vm.computeDecision() })
                }
                "action" -> {
                    val decision = vm.decision
                    if (decision != null) {
                        Text("Mode du jour : ${decision.mode.label}", style = MaterialTheme.typography.titleMedium)
                        val next = decision.nextAction
                        if (next != null) {
                            AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
                                Text("Prochaine action", style = MaterialTheme.typography.labelLarge)
                                Text(next.title, style = MaterialTheme.typography.titleLarge)
                                Text(next.reason, style = MaterialTheme.typography.bodySmall)
                            }
                            if (next.kind == SuggestionKind.TACHE || next.kind == SuggestionKind.RECUPERATION) {
                                BigButton("Commencer maintenant", onClick = {
                                    vm.finish {
                                        nav.navigate(if (next.taskId != null) Routes.start(next.taskId) else Routes.start(text = next.title)) {
                                            popUpTo(Routes.TODAY)
                                        }
                                    }
                                })
                                if (next.taskId != null) {
                                    SoftButton("Lancer un pomodoro", onClick = { vm.startPomodoro(next.taskId) { nav.navigateTab(Routes.FOCUS) } }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                        SoftButton("Plus tard, terminer le rituel", onClick = { vm.finish { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth())
                    }
                }

                // ---------------- Soir ----------------
                "fait" -> {
                    Text("Ce que tu as fait aujourd'hui", style = MaterialTheme.typography.headlineSmall)
                    val any = day.doneToday.isNotEmpty() || day.focusSessions > 0 || day.habitsDone.isNotEmpty() || day.moments.isNotEmpty()
                    if (!any) {
                        InfoCard("Aujourd'hui", "Rien de noté aujourd'hui, et c'est permis. Le repos et ce qui n'est pas noté comptent aussi.")
                    } else {
                        AppCard {
                            day.doneToday.forEach { Text("• $it") }
                            if (day.focusSessions > 0) Text("• ${day.focusSessions} session(s) de concentration (${day.focusMinutes} min)")
                            day.habitsDone.forEach { Text("• $it") }
                            day.moments.forEach { Text("• $it") }
                        }
                        Text("Une simple liste, sans score ni objectif.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BigButton("Continuer", onClick = { vm.step++ })
                }
                "reprise" -> {
                    Text("Points de reprise", style = MaterialTheme.typography.headlineSmall)
                    if (day.inProgress.isEmpty()) {
                        EmptyHint("Aucune tâche en cours à reprendre demain.")
                    } else {
                        Text("Où en es-tu ? Une phrase suffit pour reprendre facilement.", style = MaterialTheme.typography.bodyMedium)
                        day.inProgress.forEach { t ->
                            OutlinedTextField(
                                value = vm.resumeNotes[t.id] ?: t.resumeNote,
                                onValueChange = { vm.resumeNotes[t.id] = it.take(300) },
                                label = { Text(t.title) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    BigButton("Continuer", onClick = { vm.saveResumeNotes() })
                }
                "demain" -> {
                    Text("Demain, je commence par…", style = MaterialTheme.typography.headlineSmall)
                    Text("Choisir maintenant évite d'avoir à décider demain matin.", style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.tomorrowTaskId = null }) {
                        RadioButton(selected = vm.tomorrowTaskId == null, onClick = { vm.tomorrowTaskId = null })
                        Text("Rien de prévu, je verrai demain")
                    }
                    day.openTasks.take(8).forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.tomorrowTaskId = t.id }) {
                            RadioButton(selected = vm.tomorrowTaskId == t.id, onClick = { vm.tomorrowTaskId = t.id })
                            Text(t.title)
                        }
                    }
                    if (vm.tomorrowTaskId != null) {
                        OutlinedTextField(
                            value = vm.tomorrowFirstStep,
                            onValueChange = { vm.tomorrowFirstStep = it.take(120) },
                            label = { Text("Toute première étape (facultatif)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BigButton("Continuer", onClick = { vm.saveTomorrow() })
                }
                "vide-tete" -> {
                    Text("Vider sa tête", style = MaterialTheme.typography.headlineSmall)
                    QuickCaptureCard("Quelque chose te trotte dans la tête ?", "Pose-le ici pour ne pas l'emporter dans la nuit.")
                    if (day.notesToSort > 0) {
                        Text("${day.notesToSort} pensée(s) à trier. Facultatif, et peut attendre.", style = MaterialTheme.typography.bodyMedium)
                        SoftButton("Trier maintenant", onClick = { nav.navigate(Routes.triage()) }, modifier = Modifier.fillMaxWidth())
                    }
                    BigButton("Continuer", onClick = { vm.step++ })
                }
                "fin" -> {
                    Text("La journée est close.", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Coucher prévu à ${day.bedtime.hhmm()}. Diminuer les écrans 30 minutes avant aide à préparer le sommeil.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    BigButton("Terminer", onClick = { vm.finish { nav.popBackStack() } })
                }
                else -> {
                    Text("Rituel terminé.", style = MaterialTheme.typography.headlineSmall)
                    BigButton("Retour", onClick = { vm.finish { nav.popBackStack() } })
                }
            }
        }
    }
}
