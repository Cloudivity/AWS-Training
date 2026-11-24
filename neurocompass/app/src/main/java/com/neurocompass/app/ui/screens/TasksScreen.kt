package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.material3.Surface
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.Importance
import com.neurocompass.app.core.Eisenhower
import com.neurocompass.app.core.ProjectDomain
import com.neurocompass.app.core.Quadrant
import com.neurocompass.app.core.Recurrence
import com.neurocompass.app.core.TaskQueries
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.core.VoiceText
import com.neurocompass.app.ui.voice.MicButton
import com.neurocompass.app.ui.voice.VoiceBanner
import com.neurocompass.app.ui.voice.rememberVoiceInput
import com.neurocompass.app.data.Project
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.ScheduleResult
import com.neurocompass.app.data.Task
import com.neurocompass.app.data.TaskFocusStat
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.navigateTab
import com.neurocompass.app.core.hhmm
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TaskMessage(val text: String, val undoTaskId: Long? = null)

/** Actions communes sur les tâches (liste, projets, fiche). */
class TasksViewModel(private val repo: Repository) : ViewModel() {
    val today = repo.today()
    val messages = MutableSharedFlow<TaskMessage>(extraBufferCapacity = 4)

    val projects = repo.projects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tasks = repo.tasks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val focusStats = repo.taskFocusStats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun quickAdd(title: String, day: Long?) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        repo.quickAddTask(title, day)
        messages.emit(TaskMessage("Tâche ajoutée."))
    }

    /** Plusieurs tâches d'un coup (utile après une dictée : « appeler X et réserver Y »). */
    fun quickAddMany(titles: List<String>, day: Long?) = viewModelScope.launch {
        titles.filter { it.isNotBlank() }.forEach { repo.quickAddTask(it, day) }
        messages.emit(TaskMessage("${titles.size} tâches ajoutées."))
    }

    fun toggleDone(task: Task) = viewModelScope.launch {
        if (task.status == TaskStatus.FAITE) {
            repo.reopenTask(task.id)
        } else {
            val next = repo.completeTask(task.id)
            messages.emit(
                TaskMessage(
                    if (next != null) "Terminée. Prochaine occurrence : ${formatDay(next, today)}." else "Terminée.",
                    undoTaskId = task.id,
                ),
            )
        }
    }

    fun undo(taskId: Long) = viewModelScope.launch { repo.reopenTask(taskId) }

    fun postpone(task: Task) = viewModelScope.launch {
        repo.postponeTask(task.id)
        messages.emit(TaskMessage("Reporté à demain. Rien n'est perdu."))
    }

    fun setDay(task: Task, day: Long?) = viewModelScope.launch {
        repo.setPlannedDay(task.id, day)
        messages.emit(TaskMessage(if (day == null) "Date retirée." else "Prévue ${formatDay(day, today)}."))
    }

    fun drop(task: Task) = viewModelScope.launch {
        repo.dropTask(task.id)
        messages.emit(TaskMessage("Tâche retirée. C'est aussi un choix valable.", undoTaskId = task.id))
    }

    fun delete(task: Task) = viewModelScope.launch { repo.deleteTask(task.id) }

    fun togglePriority(task: Task) = viewModelScope.launch {
        if (!repo.togglePriority(task.id)) messages.emit(TaskMessage("Trois priorités maximum aujourd'hui."))
    }

    fun schedule(task: Task) = viewModelScope.launch {
        when (val r = repo.scheduleTaskBlock(today, task.id, task.durationMinutes)) {
            is ScheduleResult.Scheduled -> messages.emit(TaskMessage("Planifiée aujourd'hui à ${r.start.hhmm()} dans l'agenda."))
            ScheduleResult.NoSlot -> {
                repo.scheduleTaskBlock(today + 1, task.id, task.durationMinutes)
                messages.emit(TaskMessage("Pas de créneau avant le coucher aujourd'hui : planifiée demain."))
            }
        }
    }

    fun startPomodoro(task: Task, onStarted: () -> Unit) = viewModelScope.launch {
        repo.pomodoro.startFocusFor(task.id)
        onStarted()
    }

    fun setQuadrant(task: Task, q: Quadrant?) = viewModelScope.launch { repo.saveTask(task.copy(quadrant = q)) }

    fun clearClosed() = viewModelScope.launch {
        repo.clearClosedTasks()
        messages.emit(TaskMessage("Tâches terminées effacées."))
    }

    fun saveProject(p: Project) = viewModelScope.launch { repo.saveProject(p) }
    fun deleteProject(id: Long, onDone: () -> Unit) = viewModelScope.launch {
        repo.deleteProject(id)
        onDone()
    }
}

fun formatDay(day: Long, today: Long): String = when (day - today) {
    0L -> "aujourd'hui"
    1L -> "demain"
    -1L -> "hier"
    else -> "le " + LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH))
}

/** Onglet « Tâches » : gestion des tâches et espaces projets. */
@Composable
fun TasksScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: TasksViewModel = viewModel { TasksViewModel(repo) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            val r = snackbar.showSnackbar(m.text, actionLabel = if (m.undoTaskId != null) "Annuler" else null, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) m.undoTaskId?.let { vm.undo(it) }
        }
    }

    ScreenScaffold(
        title = "Tâches",
        snackbar = snackbar,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.CAPTURE) }) { Icon(Icons.Filled.Create, contentDescription = "Vider ma tête") }
            IconButton(onClick = { nav.navigate(Routes.task()) }) { Icon(Icons.Filled.Add, contentDescription = "Nouvelle tâche détaillée") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Mes tâches") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Matrice") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Projets") })
            }
            when (tab) {
                0 -> TaskListContent(nav, vm)
                1 -> MatrixContent(nav, vm)
                else -> ProjectsContent(nav, vm)
            }
        }
    }
}

@Composable
private fun TaskListContent(nav: NavController, vm: TasksViewModel) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val projects by vm.projects.collectAsStateWithLifecycle()
    val stats by vm.focusStats.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(TaskQueries.View.AUJOURDHUI) }
    var sort by rememberSaveable { mutableStateOf(TaskQueries.Sort.PRIORITE) }
    var projectFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var newTitle by rememberSaveable { mutableStateOf("") }
    var newDay by rememberSaveable { mutableStateOf<Int?>(0) }
    var sortMenu by remember { mutableStateOf(false) }
    var projectMenu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val voice = rememberVoiceInput { segment -> newTitle = VoiceText.append(newTitle, segment, newLine = false).take(400) }

    val sections = TaskQueries.sections(tasks, view, vm.today, sort, projectFilter, query)

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            // Ajout rapide : une ligne suffit (capture sans friction).
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it.take(400) },
                    placeholder = { Text("Ajouter une tâche…") },
                    singleLine = true,
                    trailingIcon = { MicButton(voice) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        vm.quickAdd(newTitle, newDay?.let { vm.today + it })
                        newTitle = ""
                    }),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { vm.quickAdd(newTitle, newDay?.let { vm.today + it }); newTitle = "" },
                    enabled = newTitle.isNotBlank(),
                ) { Icon(Icons.Filled.Add, contentDescription = "Ajouter") }
            }
            VoiceBanner(voice, hint = "Dis une ou plusieurs tâches, par exemple « appeler le plombier et réserver le restaurant ».")
            val split = VoiceText.toTaskTitles(newTitle)
            if (split.size > 1) {
                TextButton(onClick = { vm.quickAddMany(split, newDay?.let { vm.today + it }); newTitle = "" }) {
                    Text("Créer ${split.size} tâches séparées : ${split.joinToString(" · ")}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf<Pair<String, Int?>>("Aujourd'hui" to 0, "Demain" to 1, "Sans date" to null).forEach { (label, d) ->
                    FilterChip(selected = newDay == d, onClick = { newDay = d }, label = { Text("Nouvelle : $label") })
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TaskQueries.View.entries.forEach { v ->
                    FilterChip(selected = view == v, onClick = { view = v }, label = { Text(v.label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(onClick = { projectMenu = true }) {
                        Text("Projet : " + (projects.firstOrNull { it.id == projectFilter }?.name ?: "tous"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                        DropdownMenuItem(text = { Text("Tous") }, onClick = { projectFilter = null; projectMenu = false })
                        projects.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = { projectFilter = p.id; projectMenu = false })
                        }
                    }
                }
                Box {
                    TextButton(onClick = { sortMenu = true }) { Text("Tri : ${sort.label.lowercase()}") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        TaskQueries.Sort.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label) }, onClick = { sort = s; sortMenu = false })
                        }
                    }
                }
                IconButton(onClick = { showSearch = !showSearch; if (!showSearch) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = "Rechercher")
                }
            }
            if (showSearch) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(60) },
                    placeholder = { Text("Rechercher dans les tâches") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (sections.isEmpty()) {
            item {
                EmptyHint(
                    when (view) {
                        TaskQueries.View.AUJOURDHUI -> "Rien de prévu aujourd'hui. C'est permis : la prochaine action de l'accueil suffit."
                        TaskQueries.View.TERMINEES -> "Aucune tâche terminée pour l'instant."
                        else -> "Aucune tâche ici."
                    },
                )
            }
        }
        sections.forEach { section ->
            item(key = "s-${section.title}") {
                SectionTitle("${section.title} (${section.tasks.size})")
                section.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(section.tasks, key = { "t${it.id}" }) { t ->
                TaskRow(
                    task = t,
                    subtasks = tasks.filter { it.parentId == t.id },
                    today = vm.today,
                    projectName = projects.firstOrNull { it.id == t.projectId }?.name,
                    focus = stats[t.id],
                    onOpen = { nav.navigate(Routes.task(it.id)) },
                    onToggleDone = vm::toggleDone,
                    actions = TaskRowActions(
                        start = { nav.navigate(Routes.start(it.id)) },
                        pomodoro = { task -> vm.startPomodoro(task) { nav.navigateTab(Routes.FOCUS) } },
                        priority = vm::togglePriority,
                        today = { vm.setDay(it, vm.today) },
                        postpone = vm::postpone,
                        noDate = { vm.setDay(it, null) },
                        schedule = vm::schedule,
                        drop = vm::drop,
                    ),
                )
            }
        }
        if (view == TaskQueries.View.TERMINEES && sections.isNotEmpty()) {
            item { TextButton(onClick = { confirmClear = true }) { Text("Effacer les tâches terminées ou retirées") } }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            "Effacer les tâches terminées ?",
            "Elles seront supprimées définitivement. Les sessions et bilans passés ne sont pas modifiés.",
            "Effacer",
            onConfirm = vm::clearClosed,
            onDismiss = { confirmClear = false },
        )
    }
}

class TaskRowActions(
    val start: (Task) -> Unit,
    val pomodoro: (Task) -> Unit,
    val priority: (Task) -> Unit,
    val today: (Task) -> Unit,
    val postpone: (Task) -> Unit,
    val noDate: (Task) -> Unit,
    val schedule: (Task) -> Unit,
    val drop: (Task) -> Unit,
)

@Composable
fun TaskRow(
    task: Task,
    subtasks: List<Task>,
    today: Long,
    projectName: String?,
    focus: TaskFocusStat?,
    onOpen: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    actions: TaskRowActions,
) {
    var menu by remember { mutableStateOf(false) }
    val done = task.status == TaskStatus.FAITE
    AppCard(modifier = Modifier.clickable { onOpen(task) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = done, onCheckedChange = { onToggleDone(task) })
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (done || task.status == TaskStatus.ABANDONNEE) TextDecoration.LineThrough else null,
                )
                val meta = buildList {
                    projectName?.let { add(it) }
                    add("${task.durationMinutes} min")
                    task.plannedDay?.let { add(formatDay(it, today)) }
                    task.deadlineDay?.let { add("échéance ${formatDay(it, today)}") }
                    if (task.importance != Importance.NORMALE) add("importance ${Importance.label(task.importance).lowercase()}")
                    if (task.priorityDay == today) add("priorité du jour")
                    if (task.isEssential) add("essentielle")
                    if (task.recurrence != Recurrence.AUCUNE) add(task.recurrence.label.lowercase())
                    task.quadrant?.let { add(it.short) }
                    if (subtasks.isNotEmpty()) add("${subtasks.count { it.status == TaskStatus.FAITE }}/${subtasks.size} étapes")
                    focus?.let { add("${it.sessions} pomodoro${if (it.sessions > 1) "s" else ""}") }
                }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.resumeNote.isNotBlank() && !done) {
                    Text("Reprise : ${task.resumeNote}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (task.status.isOpen) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Actions sur ${task.title}") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Aide-moi à commencer") }, onClick = { menu = false; actions.start(task) })
                        DropdownMenuItem(text = { Text("Lancer un pomodoro") }, onClick = { menu = false; actions.pomodoro(task) })
                        DropdownMenuItem(text = { Text(if (task.priorityDay == today) "Retirer des priorités" else "Priorité du jour") }, onClick = { menu = false; actions.priority(task) })
                        if (task.plannedDay != today) DropdownMenuItem(text = { Text("Prévoir aujourd'hui") }, onClick = { menu = false; actions.today(task) })
                        DropdownMenuItem(text = { Text("Reporter à demain") }, onClick = { menu = false; actions.postpone(task) })
                        if (task.plannedDay != null) DropdownMenuItem(text = { Text("Retirer la date") }, onClick = { menu = false; actions.noDate(task) })
                        DropdownMenuItem(text = { Text("Planifier dans l'agenda") }, onClick = { menu = false; actions.schedule(task) })
                        DropdownMenuItem(text = { Text("Retirer (sans culpabilité)") }, onClick = { menu = false; actions.drop(task) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectsContent(nav: NavController, vm: TasksViewModel) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    var editProject by remember { mutableStateOf<Project?>(null) }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Espaces projets", Modifier.weight(1f))
                TextButton(onClick = { editProject = Project(name = "", domain = ProjectDomain.PROFESSIONNEL) }) { Text("Nouveau projet") }
            }
        }
        if (projects.isEmpty()) item { EmptyHint("Aucun projet.") }
        items(projects, key = { "proj${it.id}" }) { p ->
            val open = tasks.count { it.projectId == p.id && it.status.isOpen && it.parentId == null }
            AppCard(modifier = Modifier.clickable { nav.navigate(Routes.project(p.id)) }) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                Text("${p.domain.label} · ${p.status.label} · $open tâche(s) ouverte(s)", style = MaterialTheme.typography.bodySmall)
                if (p.objective.isNotBlank()) Text(p.objective, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    editProject?.let { p ->
        ProjectEditDialog(initial = p, onSave = { vm.saveProject(it); editProject = null }, onDismiss = { editProject = null })
    }
}

/** Matrice d'Eisenhower : les tâches ouvertes réparties selon « important » et « urgent ». */
@Composable
private fun MatrixContent(nav: NavController, vm: TasksViewModel) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    var classify by remember { mutableStateOf<Task?>(null) }
    val matrix = Eisenhower.matrix(tasks, vm.today)
    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                "Important pour toi, urgent ou non : à toi d'en juger. Rien n'oblige à remplir chaque case.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        listOf(Quadrant.FAIRE to Quadrant.PLANIFIER, Quadrant.DELEGUER to Quadrant.ABANDONNER).forEach { (left, right) ->
            item(key = "row-${left.name}") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    listOf(left, right).forEach { q ->
                        QuadrantCell(q, matrix[q].orEmpty(), Modifier.weight(1f).fillMaxHeight()) { classify = it }
                    }
                }
            }
        }
        val unclassified = matrix[null].orEmpty()
        item { SectionTitle("Non classées (${unclassified.size})") }
        if (unclassified.isEmpty()) item { EmptyHint("Toutes les tâches ouvertes sont classées.") }
        items(unclassified, key = { "u${it.id}" }) { t ->
            AppCard {
                Text(t.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clickable { nav.navigate(Routes.task(t.id)) })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Eisenhower.suggest(t, vm.today)?.let { q ->
                        AssistChip(onClick = { vm.setQuadrant(t, q) }, label = { Text("Suggestion : ${q.action}") })
                    }
                    TextButton(onClick = { classify = t }) { Text("Classer") }
                }
            }
        }
    }
    classify?.let { t ->
        AlertDialog(
            onDismissRequest = { classify = null },
            title = { Text(t.title) },
            text = {
                Column {
                    Quadrant.entries.forEach { q ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.setQuadrant(t, q); classify = null }) {
                            RadioButton(selected = t.quadrant == q, onClick = { vm.setQuadrant(t, q); classify = null })
                            Column {
                                Text(q.action, style = MaterialTheme.typography.bodyLarge)
                                Text(q.label, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.setQuadrant(t, null); classify = null }) {
                        RadioButton(selected = t.quadrant == null, onClick = { vm.setQuadrant(t, null); classify = null })
                        Text("Non classée")
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { classify = null; nav.navigate(Routes.task(t.id)) }) { Text("Ouvrir la fiche") }
                    TextButton(onClick = { classify = null }) { Text("Fermer") }
                }
            },
        )
    }
}

@Composable
private fun QuadrantCell(q: Quadrant, tasks: List<Task>, modifier: Modifier, onTask: (Task) -> Unit) {
    Surface(color = quadrantColor(q), shape = MaterialTheme.shapes.medium, modifier = modifier) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(q.action, style = MaterialTheme.typography.titleSmall)
            Text(q.label, style = MaterialTheme.typography.labelSmall)
            if (tasks.isEmpty()) Text("—", style = MaterialTheme.typography.bodySmall)
            tasks.take(5).forEach { t ->
                Text(
                    "• ${t.title}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable { onTask(t) }.padding(vertical = 4.dp),
                )
            }
            if (tasks.size > 5) Text("+ ${tasks.size - 5} autre(s)", style = MaterialTheme.typography.labelSmall)
        }
    }
}
