package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.BlockKind
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayPlanner
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.PlanDay
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.ScheduleResult
import com.neurocompass.app.data.Task
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.TimeField
import com.neurocompass.app.ui.navigateTab
import com.neurocompass.app.ui.theme.modeContainer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AgendaMessage(val text: String, val proposeTomorrowFor: Long? = null, val taskForTomorrow: Pair<Long, Int>? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class AgendaViewModel(private val repo: Repository) : ViewModel() {

    val today = repo.today()
    val day = MutableStateFlow(today)
    val messages = MutableSharedFlow<AgendaMessage>(extraBufferCapacity = 4)

    data class State(val day: Long, val planDay: PlanDay?, val blocks: List<PlanBlock>, val tasks: List<Task>, val mode: DayMode, val pause: Boolean)

    val state = day.flatMapLatest { d ->
        combine(repo.planDay(d), repo.blocks(d), repo.tasks(), repo.profile) { pd, blocks, tasks, profile ->
            val pause = profile?.pauseActive == true || profile?.distressActive == true
            State(
                day = d,
                planDay = pd,
                blocks = blocks,
                tasks = tasks.filter { it.status.isOpen },
                mode = if (pause) DayMode.PAUSE else pd?.manualMode ?: pd?.lastSuggestedMode ?: DayMode.PROGRESSION_DOUCE,
                pause = pause,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        day.onEach { repo.ensureBlocks(it) }.launchInScope()
    }

    private fun <T> kotlinx.coroutines.flow.Flow<T>.launchInScope() = viewModelScope.launch { collect { } }

    fun shiftDay(delta: Long) {
        day.value = day.value + delta
    }

    fun setDayType(type: DayType) = viewModelScope.launch { repo.setDayType(day.value, type) }

    fun replan() = viewModelScope.launch {
        repo.regenerateBlocks(day.value)
        messages.emit(AgendaMessage("Journée replanifiée selon le mode. Aucun retard n'est comptabilisé."))
    }

    fun postpone(block: PlanBlock) = viewModelScope.launch {
        when (val r = repo.postponeBlock(block.id, 30)) {
            is DayPlanner.MoveResult.Moved -> messages.emit(AgendaMessage("Déplacé à ${r.start.hhmm()}."))
            is DayPlanner.MoveResult.ProposeTomorrow -> messages.emit(AgendaMessage(r.reason, proposeTomorrowFor = block.id))
            is DayPlanner.MoveResult.NotMovable -> messages.emit(AgendaMessage(r.reason))
        }
    }

    fun tomorrow(blockId: Long) = viewModelScope.launch {
        repo.moveBlockToTomorrow(blockId)
        messages.emit(AgendaMessage("Déplacé à demain, sans pénalité."))
    }

    fun toggleDone(block: PlanBlock) = viewModelScope.launch { repo.toggleBlockDone(block.id) }

    fun pomodoro(taskId: Long?, onStarted: () -> Unit) = viewModelScope.launch {
        repo.pomodoro.startFocusFor(taskId)
        onStarted()
    }

    fun delete(block: PlanBlock) = viewModelScope.launch { repo.deleteBlock(block.id) }

    fun addAppointment(title: String, start: Int, end: Int, essential: Boolean) = viewModelScope.launch {
        repo.addAppointment(day.value, title, start, end, essential)
    }

    fun scheduleTask(task: Task, minutes: Int, targetDay: Long = day.value) = viewModelScope.launch {
        when (val r = repo.scheduleTaskBlock(targetDay, task.id, minutes)) {
            is ScheduleResult.Scheduled -> messages.emit(AgendaMessage("« ${task.title} » planifiée à ${r.start.hhmm()}."))
            ScheduleResult.NoSlot -> messages.emit(
                AgendaMessage(
                    "Aucun créneau libre avant l'heure du coucher : le sommeil reste protégé. Proposer demain ?",
                    taskForTomorrow = task.id to minutes,
                ),
            )
        }
    }

    fun scheduleTaskTomorrow(taskId: Long, minutes: Int) = viewModelScope.launch {
        val task = repo.getTask(taskId) ?: return@launch
        scheduleTask(task, minutes, day.value + 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgendaScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: AgendaViewModel = viewModel { AgendaViewModel(repo) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showAdd by remember { mutableStateOf(false) }
    var showTaskPicker by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<PlanBlock?>(null) }

    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            val action = if (m.proposeTomorrowFor != null || m.taskForTomorrow != null) "Demain" else null
            val res = snackbar.showSnackbar(m.text, actionLabel = action, duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (res == SnackbarResult.ActionPerformed) {
                m.proposeTomorrowFor?.let { vm.tomorrow(it) }
                m.taskForTomorrow?.let { (id, min) -> vm.scheduleTaskTomorrow(id, min) }
            }
        }
    }

    ScreenScaffold(
        title = "Agenda",
        snackbar = snackbar,
        actions = { IconButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, contentDescription = "Ajouter un rendez-vous") } },
    ) { padding ->
        val st = state ?: return@ScreenScaffold
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.shiftDay(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Jour précédent") }
                    val date = LocalDate.ofEpochDay(st.day)
                    val label = when (st.day - vm.today) {
                        0L -> "Aujourd'hui"
                        1L -> "Demain"
                        -1L -> "Hier"
                        else -> date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)).replaceFirstChar { it.titlecase(Locale.FRENCH) }
                    }
                    Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.shiftDay(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Jour suivant") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayType.entries.forEach { t ->
                        FilterChip(selected = st.planDay?.dayType == t, onClick = { vm.setDayType(t) }, label = { Text(t.label) })
                    }
                }
                Surface(color = modeContainer(st.mode), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Mode : ${st.mode.label}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Gabarit indicatif, raccourci selon le mode. Les blocs facultatifs peuvent être ignorés sans conséquence.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = vm::replan) { Text("Replanifier sans sanction") }
                    TextButton(onClick = { showTaskPicker = true }) { Text("Planifier une tâche") }
                }
            }
            items(st.blocks, key = { it.id }) { b ->
                BlockRow(b, onClick = { selected = b }, onToggle = { vm.toggleDone(b) })
            }
            if (st.planDay?.dayType == DayType.REPOS) {
                item {
                    InfoCard("Jour de repos", "Les tâches professionnelles non réalisées ne sont pas transférées automatiquement ici.")
                }
            }
        }
    }

    selected?.let { b ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(b.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${b.startMinutes.hhmm()} – ${b.endMinutes.hhmm()} · ${b.kind.label}")
                    if (b.intention.isNotBlank()) Text("Intention : ${b.intention}")
                    if (b.optional) Text("Bloc facultatif.", style = MaterialTheme.typography.bodySmall)
                    if (b.kind == BlockKind.SOMMEIL) Text("Le sommeil est protégé : jamais déplacé ni compressé.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Column {
                    if (b.kind != BlockKind.SOMMEIL) {
                        TextButton(onClick = { vm.postpone(b); selected = null }) { Text("Reporter de 30 min") }
                        TextButton(onClick = { vm.tomorrow(b.id); selected = null }) { Text("Déplacer à demain") }
                        TextButton(onClick = { vm.delete(b); selected = null }) { Text("Retirer de la journée") }
                    }
                    if (b.taskId != null) TextButton(onClick = { selected = null; nav.navigate(Routes.start(b.taskId)) }) { Text("Aide-moi à commencer") }
                    if (b.kind in setOf(BlockKind.FOCUS, BlockKind.TACHE, BlockKind.APPRENTISSAGE, BlockKind.TRAVAIL)) {
                        TextButton(onClick = { selected = null; vm.pomodoro(b.taskId) { nav.navigateTab(Routes.FOCUS) } }) { Text("Lancer un pomodoro") }
                    }
                    TextButton(onClick = { selected = null }) { Text("Fermer") }
                }
            },
        )
    }

    if (showAdd) AddAppointmentDialog(onAdd = { t, s, e, ess -> vm.addAppointment(t, s, e, ess); showAdd = false }, onDismiss = { showAdd = false })
    if (showTaskPicker) {
        val tasks = state?.tasks.orEmpty()
        AlertDialog(
            onDismissRequest = { showTaskPicker = false },
            title = { Text("Planifier une tâche") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Le premier créneau libre avant l'heure du coucher est proposé.", style = MaterialTheme.typography.bodySmall)
                    if (tasks.isEmpty()) Text("Aucune tâche ouverte.")
                    tasks.forEach { t ->
                        Text(
                            "${t.title} (${t.durationMinutes} min)",
                            modifier = Modifier.fillMaxWidth().clickable { vm.scheduleTask(t, t.durationMinutes); showTaskPicker = false }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTaskPicker = false }) { Text("Fermer") } },
        )
    }
}

@Composable
private fun BlockRow(b: PlanBlock, onClick: () -> Unit, onToggle: () -> Unit) {
    val container = when {
        b.kind == BlockKind.SOMMEIL -> MaterialTheme.colorScheme.secondaryContainer
        b.isEssential -> MaterialTheme.colorScheme.tertiaryContainer
        b.optional -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(color = container, shape = MaterialTheme.shapes.medium, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Column(Modifier.width(64.dp)) {
                Text(b.startMinutes.hhmm(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(b.endMinutes.hhmm(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    b.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (b.done) TextDecoration.LineThrough else null,
                )
                val sub = buildList {
                    if (b.intention.isNotBlank()) add(b.intention)
                    if (b.optional) add("facultatif")
                    if (b.isEssential) add("essentiel")
                }.joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (b.isProtected) {
                Icon(Icons.Filled.Lock, contentDescription = "Protégé", modifier = Modifier.padding(4.dp))
            } else {
                Checkbox(checked = b.done, onCheckedChange = { onToggle() })
            }
        }
    }
}

@Composable
private fun AddAppointmentDialog(onAdd: (String, Int, Int, Boolean) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var start by remember { mutableIntStateOf(10 * 60) }
    var end by remember { mutableIntStateOf(11 * 60) }
    var essential by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter un rendez-vous") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(80) }, label = { Text("Intitulé") }, singleLine = true)
                TimeField("Début", start, { start = it; if (end <= it) end = it + 30 })
                TimeField("Fin", end, { end = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = essential, onCheckedChange = { essential = it })
                    Text("Essentiel (rappel discret 15 min avant)")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(title, start, end, essential) }) { Text("Ajouter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
