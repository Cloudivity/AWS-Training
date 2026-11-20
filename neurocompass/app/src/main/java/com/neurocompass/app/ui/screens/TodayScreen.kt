package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.AdaptiveEngine
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.HabitPlanStatus
import com.neurocompass.app.core.RecResponse
import com.neurocompass.app.core.SuggestionKind
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitPlan
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.PlanDay
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.SupplementSchedule
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.Task
import com.neurocompass.app.data.UserProfile
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.WhyDialog
import com.neurocompass.app.ui.navigateTab
import com.neurocompass.app.ui.theme.modeContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class TodayViewModel(private val repo: Repository) : ViewModel() {

    val today = repo.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    data class State(
        val profile: UserProfile,
        val planDay: PlanDay?,
        val checkIn: DailyCheckIn?,
        val decision: AdaptiveEngine.Decision,
        val priorities: List<Task>,
        val openTasks: List<Task>,
        val essentials: List<PlanBlock>,
        val ra04: List<Pair<HabitPlan, HabitDefinition>>,
        val dueCards: Int,
        val pomodoro: PomodoroState,
        val doses: List<SupplementSchedule.Dose>,
        val notesToSort: Int,
    )

    private val ticker = flow {
        while (true) {
            emit(repo.clock.nowMinutes())
            delay(60_000)
        }
    }.distinctUntilChanged()

    private val dayFlow = combine(repo.profile.filterNotNull(), repo.planDay(today), repo.checkIn(today), repo.notes()) { p, d, c, notes ->
        DayInputs(p, d, c, notes.count { it.status == NoteStatus.A_TRIER })
    }

    private data class DayInputs(val profile: UserProfile, val planDay: PlanDay?, val checkIn: DailyCheckIn?, val notesToSort: Int)

    private val workFlow = combine(
        repo.tasks(),
        repo.habitCandidates(today),
        repo.blocks(today),
        repo.dismissedKeys(today).distinctUntilChanged(),
    ) { t, h, b, dis -> WorkInputs(t, h, b, dis) }

    private val ra04Flow = combine(
        repo.habitPlans(),
        repo.habitDefinitions(),
        repo.pomodoro.state,
        repo.supplements.supplements(),
        repo.supplements.intakes(today, today),
    ) { plans, defs, pomodoro, supplements, intakes ->
        Extras(
            ra04 = plans.filter { it.status == HabitPlanStatus.ACTIVE && it.ignoredInARow >= 3 }
                .mapNotNull { plan -> defs.firstOrNull { it.id == plan.habitId }?.let { plan to it } },
            pomodoro = pomodoro,
            doses = SupplementSchedule.dosesFor(today, supplements, intakes),
        )
    }

    private data class Extras(
        val ra04: List<Pair<HabitPlan, HabitDefinition>>,
        val pomodoro: PomodoroState,
        val doses: List<SupplementSchedule.Dose>,
    )

    private data class WorkInputs(
        val tasks: List<Task>,
        val habits: List<AdaptiveEngine.HabitCandidate>,
        val blocks: List<PlanBlock>,
        val dismissed: Set<String>,
    )

    val state: StateFlow<State?> = combine(dayFlow, workFlow, ticker, ra04Flow, repo.dueCardCount()) { day, work, now, extras, due ->
        val ra04 = extras.ra04
        val pomodoro = extras.pomodoro
        val (profile, planDay, checkIn) = day
        val input = AdaptiveEngine.Input(
            today = today,
            nowMinutes = now,
            dayType = planDay?.dayType ?: DayType.TELETRAVAIL,
            checkIn = if (profile.wellbeingConsent) checkIn else null,
            manualMode = planDay?.manualMode,
            pauseActive = profile.pauseActive,
            distressActive = profile.distressActive,
            bedtimeMinutes = profile.bedtimeMinutes,
            tasks = work.tasks,
            habits = work.habits,
            dismissedKeys = work.dismissed,
        )
        State(
            profile = profile,
            planDay = planDay,
            checkIn = checkIn,
            decision = AdaptiveEngine.decide(input),
            priorities = work.tasks.filter { it.priorityDay == today && it.status != TaskStatus.ABANDONNEE },
            openTasks = work.tasks.filter { it.status.isOpen },
            essentials = work.blocks.filter { it.isEssential },
            ra04 = ra04,
            dueCards = due,
            pomodoro = pomodoro,
            doses = if (profile.wellbeingConsent) extras.doses else emptyList(),
            notesToSort = day.notesToSort,
        )
    }
        .onEach { st -> if (st.planDay != null) repo.recordSuggestedMode(today, st.decision) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            repo.ensurePlanDay(today)
            repo.ensureBlocks(today)
        }
    }

    fun setMode(mode: DayMode?) = viewModelScope.launch {
        if (mode == DayMode.PAUSE) {
            repo.setPause(true)
        } else {
            repo.setManualMode(today, mode)
        }
        state.value?.decision?.let { repo.audit(today, it, null, RecResponse.ACCEPTEE, "Mode choisi : ${mode?.label ?: "automatique"}") }
    }

    fun setPause(on: Boolean) = viewModelScope.launch { repo.setPause(on) }

    fun setDayType(type: DayType) = viewModelScope.launch { repo.setDayType(today, type) }

    fun skipCheckIn() = viewModelScope.launch {
        repo.skipCheckIn(today)
        messages.emit("Check-in passé. Aucune conséquence.")
    }

    fun respond(s: AdaptiveEngine.Suggestion, response: RecResponse) = viewModelScope.launch {
        val d = state.value?.decision ?: return@launch
        repo.audit(today, d, s, response)
        when {
            s.taskId != null && response == RecResponse.REPORTEE -> {
                repo.postponeTask(s.taskId)
                messages.emit("Reporté à demain. Rien n'est perdu.")
            }
            s.habitId != null && response == RecResponse.ACCEPTEE ->
                repo.logHabit(s.habitId, com.neurocompass.app.core.HabitOutcome.FAIT, s.minutes, null, null)
            s.habitId != null && (response == RecResponse.REFUSEE || response == RecResponse.REPORTEE) -> {
                repo.logHabit(s.habitId, com.neurocompass.app.core.HabitOutcome.PAS_AUJOURDHUI, null, null, null)
                messages.emit("D'accord, pas aujourd'hui.")
            }
            response == RecResponse.REFUSEE -> messages.emit("Suggestion retirée, sans pénalité.")
        }
    }

    fun togglePriority(task: Task) = viewModelScope.launch {
        if (!repo.togglePriority(task.id, today)) {
            messages.emit("Trois priorités maximum : retire-en une pour en choisir une autre.")
        }
    }

    fun toggleDone(task: Task) = viewModelScope.launch {
        if (task.status == TaskStatus.FAITE) repo.reopenTask(task.id) else repo.completeTask(task.id)
    }

    fun ra04Stop(habitId: Long) = viewModelScope.launch {
        repo.setHabitStatus(habitId, HabitPlanStatus.EN_PAUSE)
        messages.emit("Habitude mise en pause. Tu peux la reprendre quand tu veux.")
    }

    fun ra04Reduce(habitId: Long) = viewModelScope.launch {
        repo.reduceHabitFrequency(habitId)
        messages.emit("Fréquence réduite.")
    }

    fun ra04Keep(habitId: Long) = viewModelScope.launch { repo.keepHabit(habitId) }

    fun nowMinutes(): Int = repo.clock.nowMinutes()

    fun confirmDose(dose: SupplementSchedule.Dose, status: IntakeStatus?) = viewModelScope.launch {
        repo.supplements.confirm(SupplementSchedule.Slot(dose.supplement.id, dose.epochDay, dose.timeMinutes), status)
    }

    fun dismissBrainDumpPrompt() = viewModelScope.launch { repo.dismissBrainDumpPrompt(today) }

    fun openReview(onProject: (Long) -> Unit) = viewModelScope.launch { repo.projectWithMostDueCards()?.let(onProject) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: TodayViewModel = viewModel { TodayViewModel(repo) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    var whyFor by remember { mutableStateOf<AdaptiveEngine.Suggestion?>(null) }
    var showModeWhy by remember { mutableStateOf(false) }
    var showModePicker by remember { mutableStateOf(false) }
    var showPriorityPicker by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Aujourd'hui", snackbar = snackbar) { padding ->
        val st = state ?: return@ScreenScaffold
        val d = st.decision
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val date = LocalDate.ofEpochDay(vm.today).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH))
                Text(date.replaceFirstChar { it.titlecase(Locale.FRENCH) }, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.size(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayType.entries.forEach { t ->
                        FilterChip(selected = st.planDay?.dayType == t, onClick = { vm.setDayType(t) }, label = { Text(t.label) })
                    }
                }
            }

            if (d.showHelpResources) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text("Ta sécurité d'abord", style = MaterialTheme.typography.titleMedium)
                        Text("Les conseils de productivité sont suspendus. Une aide humaine est disponible à tout moment.")
                        BigButton("Voir les ressources d'aide", onClick = { nav.navigate(Routes.PAUSE) })
                    }
                }
            }

            item {
                ModeCard(
                    decision = d,
                    onWhy = { showModeWhy = true },
                    onChange = { showModePicker = true },
                    onPreservation = { vm.setMode(DayMode.PRESERVATION) },
                    onPause = { vm.setMode(DayMode.PAUSE) },
                    onResume = { vm.setPause(false) },
                    onHelp = { nav.navigate(Routes.PAUSE) },
                    pauseActive = st.profile.pauseActive,
                )
            }

            if (d.notes.isNotEmpty()) {
                item { InfoCard("À noter", d.notes.joinToString("\n")) }
            }

            if (st.doses.isNotEmpty()) {
                item {
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Compléments du jour", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { nav.navigate(Routes.SUPPLEMENTS) }) { Text("Gérer") }
                        }
                        st.doses.forEach { dose -> DoseRow(dose, vm.today, vm.nowMinutes()) { s -> vm.confirmDose(dose, s) } }
                    }
                }
            }

            // Vide-tête : proposer (une fois par jour) de transformer les pensées en tâches.
            if (st.notesToSort > 0 && st.planDay?.brainDumpPromptDismissed != true &&
                d.mode != DayMode.PAUSE && d.mode != DayMode.PRESERVATION
            ) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.surfaceContainer) {
                        Text(
                            "${st.notesToSort} pensée${if (st.notesToSort > 1) "s" else ""} dans ton vide-tête. Les transformer en tâches ?",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text("Une à une, avec la matrice d'Eisenhower si tu veux.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("Trier maintenant", onClick = { nav.navigate(Routes.triage()) })
                            TextButton(onClick = vm::dismissBrainDumpPrompt, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pas aujourd'hui") }
                        }
                    }
                }
            }

            // Rituels guidés : proposés au bon moment, jamais imposés.
            val nowMin = vm.nowMinutes()
            val showMorning = st.planDay?.morningRitualDone != true && nowMin < 12 * 60 && d.mode != DayMode.PAUSE
            val showEvening = st.planDay?.eveningRitualDone != true && nowMin >= 17 * 60 && nowMin < st.profile.bedtimeMinutes
            if (showMorning || showEvening) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.clickable { nav.navigate(Routes.ritual(showMorning)) }) {
                        Text(if (showMorning) "Démarrer ma journée (2 min)" else "Clôturer ma journée (2 min)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (showMorning) "Check-in, une priorité, et la première action prête. Facultatif."
                            else "Ce que tu as fait, où reprendre, par quoi commencer demain. Facultatif.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            val pomo = st.pomodoro
            if (pomo.running || pomo.pausedRemainingMs != null) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.clickable { nav.navigateTab(Routes.FOCUS) }) {
                        Text("Pomodoro · ${pomo.phase.label}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (pomo.running && pomo.endsAt != null) {
                                "En cours, fin prévue à ${java.time.Instant.ofEpochMilli(pomo.endsAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { "%02d:%02d".format(it.hour, it.minute) }}"
                            } else {
                                "En pause. Toucher pour reprendre ou arrêter."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            val needsCheckIn = st.profile.wellbeingConsent && (st.checkIn == null || st.checkIn.isEmpty) &&
                st.planDay?.checkInSkipped != true && d.mode != DayMode.PAUSE
            if (needsCheckIn) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.surfaceContainer) {
                        Text("Check-in facultatif (moins de 60 s)", style = MaterialTheme.typography.titleMedium)
                        Text("Il aide à adapter la journée. L'application fonctionne aussi sans.", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("Faire le check-in", onClick = { nav.navigate(Routes.CHECKIN) })
                            TextButton(onClick = vm::skipCheckIn, modifier = Modifier.heightIn(min = 48.dp)) { Text("Passer aujourd'hui") }
                        }
                    }
                }
            }

            d.nextAction?.let { next ->
                item {
                    NextActionCard(
                        s = next,
                        onStart = {
                            vm.respond(next, RecResponse.ACCEPTEE)
                            when {
                                next.kind == SuggestionKind.AIDE -> nav.navigate(Routes.PAUSE)
                                next.taskId != null -> nav.navigate(Routes.start(next.taskId))
                                next.kind == SuggestionKind.HABITUDE -> Unit
                                next.kind == SuggestionKind.REPOS -> Unit
                                else -> nav.navigate(Routes.start(text = next.title))
                            }
                        },
                        onSmaller = {
                            vm.respond(next, RecResponse.REDUITE)
                            nav.navigate(Routes.start(next.taskId, if (next.taskId == null) next.title else null))
                        },
                        onLater = { vm.respond(next, RecResponse.REPORTEE) },
                        onNo = { vm.respond(next, RecResponse.REFUSEE) },
                        onWhy = { whyFor = next },
                    )
                }
            }

            val others = d.suggestions.drop(1)
            if (others.isNotEmpty()) {
                item { SectionTitle("Autres suggestions (facultatives)") }
                items(others, key = { it.key }) { s ->
                    SuggestionRow(
                        s = s,
                        onDo = {
                            vm.respond(s, RecResponse.ACCEPTEE)
                            if (s.taskId != null) nav.navigate(Routes.start(s.taskId))
                        },
                        onNo = { vm.respond(s, RecResponse.REFUSEE) },
                        onWhy = { whyFor = s },
                    )
                }
            }

            if (d.mode != DayMode.PAUSE) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Mes priorités (3 maximum)", Modifier.weight(1f))
                        TextButton(onClick = { showPriorityPicker = true }) { Text("Choisir") }
                    }
                    if (st.priorities.isEmpty()) {
                        Text(
                            "Aucune priorité choisie. Ce n'est pas un problème : la prochaine action suffit.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(st.priorities, key = { "p${it.id}" }) { t ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { nav.navigate(Routes.start(t.id)) }) {
                        Checkbox(checked = t.status == TaskStatus.FAITE, onCheckedChange = { vm.toggleDone(t) })
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            if (t.resumeNote.isNotBlank()) {
                                Text("Reprise : ${t.resumeNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            if (st.essentials.isNotEmpty()) {
                item { SectionTitle("Rendez-vous essentiels") }
                items(st.essentials, key = { "e${it.id}" }) { b ->
                    Text("${b.startMinutes.hhmm()} · ${b.title}", style = MaterialTheme.typography.bodyLarge)
                }
            }

            items(st.ra04, key = { "ra04-${it.first.id}" }) { (plan, def) ->
                AppCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("« ${def.name} »", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Cette habitude a été proposée ${plan.ignoredInARow} fois sans réponse. " +
                            "Faut-il la mettre en pause ou diminuer sa fréquence ? (aucune pénalité)",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton("Mettre en pause", onClick = { vm.ra04Stop(def.id) })
                        SoftButton("Moins souvent", onClick = { vm.ra04Reduce(def.id) })
                        TextButton(onClick = { vm.ra04Keep(def.id) }) { Text("Garder") }
                    }
                }
            }

            item {
                SectionTitle("Raccourcis")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Aide-moi à commencer", onClick = { nav.navigate(Routes.start()) })
                    SoftButton("Check-in", onClick = { nav.navigate(Routes.CHECKIN) })
                    SoftButton("Coach", onClick = { nav.navigate(Routes.COACH) })
                    SoftButton("Vider ma tête", onClick = { nav.navigate(Routes.CAPTURE) })
                    SoftButton("Pomodoro", onClick = { nav.navigateTab(Routes.FOCUS) })
                    SoftButton("Habitudes", onClick = { nav.navigate(Routes.HABITS) })
                    if (st.dueCards > 0) SoftButton("Réviser (${st.dueCards})", onClick = { vm.openReview { nav.navigate(Routes.review(it)) } })
                }
            }
        }

        if (showModeWhy) {
            WhyDialog("Pourquoi ce mode ?", d.modeReasons, d.firedRules, d.engineVersion) { showModeWhy = false }
        }
        whyFor?.let { s ->
            WhyDialog("Pourquoi cette suggestion ?", listOf(s.reason, s.detail), listOf(s.ruleId), d.engineVersion) { whyFor = null }
        }
        if (showModePicker) {
            ModePickerDialog(
                current = st.planDay?.manualMode,
                suggested = d.suggestedMode,
                onPick = { vm.setMode(it); showModePicker = false },
                onDismiss = { showModePicker = false },
            )
        }
        if (showPriorityPicker) {
            PriorityPickerDialog(
                tasks = st.openTasks,
                today = vm.today,
                onToggle = vm::togglePriority,
                onDismiss = { showPriorityPicker = false },
            )
        }
    }
}

@Composable
private fun ModeCard(
    decision: AdaptiveEngine.Decision,
    pauseActive: Boolean,
    onWhy: () -> Unit,
    onChange: () -> Unit,
    onPreservation: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onHelp: () -> Unit,
) {
    AppCard(container = modeContainer(decision.mode)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mode du jour", style = MaterialTheme.typography.labelMedium)
                Text(decision.mode.label, style = MaterialTheme.typography.headlineSmall)
            }
            IconButton(onClick = onWhy) { Icon(Icons.Filled.Info, contentDescription = "Pourquoi ce mode ?") }
        }
        Text(decision.mode.description, style = MaterialTheme.typography.bodyMedium)
        if (decision.modeReasons.isNotEmpty()) {
            Text(decision.modeReasons.first(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (decision.mode == DayMode.PAUSE) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pauseActive) SoftButton("Reprendre", onClick = onResume)
                LightButton("Aide humaine", onClick = onHelp)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (decision.mode != DayMode.PRESERVATION) SoftButton("Préservation", onClick = onPreservation)
                SoftButton("Pause", onClick = onPause)
                TextButton(onClick = onChange, modifier = Modifier.heightIn(min = 48.dp)) { Text("Changer") }
            }
        }
    }
}

@Composable
private fun NextActionCard(
    s: AdaptiveEngine.Suggestion,
    onStart: () -> Unit,
    onSmaller: () -> Unit,
    onLater: () -> Unit,
    onNo: () -> Unit,
    onWhy: () -> Unit,
) {
    AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Prochaine action", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onWhy) { Text("Pourquoi ?") }
        }
        Text(s.title, style = MaterialTheme.typography.titleLarge)
        Text(s.detail, style = MaterialTheme.typography.bodyMedium)
        s.minutes?.let { Text("≈ $it min", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) }
        val startLabel = when (s.kind) {
            SuggestionKind.HABITUDE -> "C'est fait"
            SuggestionKind.REPOS -> "D'accord"
            SuggestionKind.AIDE -> "Voir l'aide"
            else -> "Commencer"
        }
        BigButton(startLabel, onClick = onStart)
        if (s.kind == SuggestionKind.TACHE || s.kind == SuggestionKind.HABITUDE || s.kind == SuggestionKind.RECUPERATION) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (s.kind != SuggestionKind.HABITUDE) TextButton(onClick = onSmaller, modifier = Modifier.heightIn(min = 48.dp)) { Text("Plus petit") }
                TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text("Plus tard") }
                TextButton(onClick = onNo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Non merci") }
            }
        }
    }
}

@Composable
private fun SuggestionRow(s: AdaptiveEngine.Suggestion, onDo: () -> Unit, onNo: () -> Unit, onWhy: () -> Unit) {
    AppCard {
        Text(s.title, style = MaterialTheme.typography.titleSmall)
        Text(s.detail, style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = onDo) {
                Text(
                    when (s.kind) {
                        SuggestionKind.HABITUDE -> "Fait"
                        SuggestionKind.TACHE -> "Commencer"
                        else -> "D'accord"
                    },
                )
            }
            if (s.kind != SuggestionKind.REPOS) TextButton(onClick = onNo) { Text("Pas aujourd'hui") }
            TextButton(onClick = onWhy) { Text("Pourquoi ?") }
        }
    }
}

@Composable
private fun ModePickerDialog(current: DayMode?, suggested: DayMode, onPick: (DayMode?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choisir le mode du jour") },
        text = {
            Column {
                ModeOption("Automatique (suggéré : ${suggested.label})", current == null) { onPick(null) }
                HorizontalDivider()
                DayMode.entries.forEach { m ->
                    ModeOption("${m.label} — ${m.description}", current == m) { onPick(m) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun ModeOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PriorityPickerDialog(tasks: List<Task>, today: Long, onToggle: (Task) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mes priorités du jour") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Trois maximum. Une seule suffit les jours difficiles.", style = MaterialTheme.typography.bodySmall)
                if (tasks.isEmpty()) Text("Aucune tâche ouverte. Ajoute-en depuis l'onglet Projets.")
                tasks.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onToggle(t) }) {
                        Checkbox(checked = t.priorityDay == today, onCheckedChange = { onToggle(t) })
                        Text(t.title)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Terminé") } },
    )
}
