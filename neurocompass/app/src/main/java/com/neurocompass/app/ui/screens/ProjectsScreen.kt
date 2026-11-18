package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.ProjectDomain
import com.neurocompass.app.core.ProjectStatus
import com.neurocompass.app.core.TaskContext
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.data.Project
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.RevisionCard
import com.neurocompass.app.data.Task
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// --- ViewModel partagé pour les tâches ----------------------------------------------------------

class TasksViewModel(private val repo: Repository) : ViewModel() {
    val today = repo.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val projects = repo.projects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tasks = repo.tasks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveTask(task: Task) = viewModelScope.launch { repo.saveTask(task) }
    fun deleteTask(task: Task) = viewModelScope.launch { repo.deleteTask(task.id) }
    fun toggleDone(task: Task) = viewModelScope.launch {
        if (task.status == TaskStatus.FAITE) repo.reopenTask(task.id) else repo.completeTask(task.id)
    }
    fun postpone(task: Task) = viewModelScope.launch {
        repo.postponeTask(task.id)
        messages.emit("Reporté à demain. Rien n'est perdu.")
    }
    fun drop(task: Task) = viewModelScope.launch {
        repo.dropTask(task.id)
        messages.emit("Tâche retirée. C'est aussi un choix valable.")
    }
    fun togglePriority(task: Task) = viewModelScope.launch {
        if (!repo.togglePriority(task.id)) messages.emit("Trois priorités maximum aujourd'hui.")
    }
    fun saveProject(p: Project) = viewModelScope.launch { repo.saveProject(p) }
    fun deleteProject(id: Long, onDone: () -> Unit) = viewModelScope.launch {
        repo.deleteProject(id)
        onDone()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectsScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: TasksViewModel = viewModel { TasksViewModel(repo) }
    val projects by vm.projects.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var editTask by remember { mutableStateOf<Task?>(null) }
    var editProject by remember { mutableStateOf<Project?>(null) }

    ScreenScaffold(
        title = "Projets et tâches",
        snackbar = snackbar,
        actions = {
            IconButton(onClick = { editTask = Task(title = "") }) { Icon(Icons.Filled.Add, contentDescription = "Nouvelle tâche") }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Espaces projets", Modifier.weight(1f))
                    TextButton(onClick = { editProject = Project(name = "", domain = ProjectDomain.PROFESSIONNEL) }) { Text("Nouveau projet") }
                }
            }
            items(projects, key = { "proj${it.id}" }) { p ->
                val open = tasks.count { it.projectId == p.id && it.status.isOpen }
                AppCard(modifier = Modifier.clickable { nav.navigate(Routes.project(p.id)) }) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    Text("${p.domain.label} · ${p.status.label} · $open tâche(s) ouverte(s)", style = MaterialTheme.typography.bodySmall)
                    if (p.objective.isNotBlank()) Text(p.objective, style = MaterialTheme.typography.bodyMedium)
                }
            }
            val inbox = tasks.filter { it.projectId == null && it.parentId == null && it.status != TaskStatus.ABANDONNEE }
            item { SectionTitle("Tâches sans projet") }
            if (inbox.isEmpty()) item { EmptyHint("Aucune tâche libre. Le bouton + permet d'en ajouter une.") }
            items(inbox, key = { "t${it.id}" }) { t ->
                TaskRow(
                    task = t,
                    subtasks = tasks.filter { it.parentId == t.id },
                    today = vm.today,
                    onStart = { nav.navigate(Routes.start(it.id)) },
                    onToggleDone = vm::toggleDone,
                    onEdit = { editTask = it },
                    onPostpone = vm::postpone,
                    onDrop = vm::drop,
                    onPriority = vm::togglePriority,
                )
            }
        }
    }

    editTask?.let { t ->
        TaskEditDialog(
            initial = t,
            projects = projects,
            onSave = { vm.saveTask(it); editTask = null },
            onDelete = if (t.id != 0L) ({ vm.deleteTask(t); editTask = null }) else null,
            onDismiss = { editTask = null },
        )
    }
    editProject?.let { p ->
        ProjectEditDialog(initial = p, onSave = { vm.saveProject(it); editProject = null }, onDismiss = { editProject = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskRow(
    task: Task,
    subtasks: List<Task>,
    today: Long,
    onStart: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onEdit: (Task) -> Unit,
    onPostpone: (Task) -> Unit,
    onDrop: (Task) -> Unit,
    onPriority: (Task) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.status == TaskStatus.FAITE, onCheckedChange = { onToggleDone(task) })
            Column(Modifier.weight(1f).clickable { onStart(task) }) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (task.status == TaskStatus.FAITE) TextDecoration.LineThrough else null,
                )
                val info = buildList {
                    add("${task.durationMinutes} min")
                    if (task.priorityDay == today) add("priorité du jour")
                    if (task.isEssential) add("essentielle")
                    if (task.status == TaskStatus.REPORTEE) add("reportée")
                    if (task.status == TaskStatus.EN_COURS) add("en cours")
                }.joinToString(" · ")
                Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.firstStep.isNotBlank()) Text("1re étape : ${task.firstStep}", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Edit, contentDescription = "Actions") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Aide-moi à commencer") }, onClick = { menu = false; onStart(task) })
                DropdownMenuItem(text = { Text(if (task.priorityDay == today) "Retirer des priorités" else "Priorité du jour") }, onClick = { menu = false; onPriority(task) })
                DropdownMenuItem(text = { Text("Reporter à demain") }, onClick = { menu = false; onPostpone(task) })
                DropdownMenuItem(text = { Text("Modifier") }, onClick = { menu = false; onEdit(task) })
                DropdownMenuItem(text = { Text("Retirer (sans culpabilité)") }, onClick = { menu = false; onDrop(task) })
            }
        }
        subtasks.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp)) {
                Checkbox(checked = s.status == TaskStatus.FAITE, onCheckedChange = { onToggleDone(s) })
                Text(
                    s.title,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (s.status == TaskStatus.FAITE) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f).clickable { onStart(s) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskEditDialog(
    initial: Task,
    projects: List<Project>,
    onSave: (Task) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var t by remember { mutableStateOf(initial) }
    var projectMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Nouvelle tâche" else "Modifier la tâche") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = t.title, onValueChange = { t = t.copy(title = it.take(120)) }, label = { Text("Intitulé") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = t.firstStep, onValueChange = { t = t.copy(firstStep = it.take(120)) }, label = { Text("Toute première étape (facultatif)") }, modifier = Modifier.fillMaxWidth())
                Text("Durée", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2, 10, 25, 45).forEach { m -> FilterChip(selected = t.durationMinutes == m, onClick = { t = t.copy(durationMinutes = m) }, label = { Text("$m min") }) }
                }
                Text("Contexte", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TaskContext.entries.forEach { c -> FilterChip(selected = t.context == c, onClick = { t = t.copy(context = c) }, label = { Text(c.label) }) }
                }
                Box {
                    TextButton(onClick = { projectMenu = true }) {
                        Text("Projet : " + (projects.firstOrNull { it.id == t.projectId }?.name ?: "aucun"))
                    }
                    DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                        DropdownMenuItem(text = { Text("Aucun") }, onClick = { t = t.copy(projectId = null); projectMenu = false })
                        projects.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = {
                                t = t.copy(projectId = p.id, isProfessional = p.domain == ProjectDomain.PROFESSIONNEL)
                                projectMenu = false
                            })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = t.isEssential, onCheckedChange = { t = t.copy(isEssential = it) })
                    Text("Essentielle (à protéger même les jours difficiles)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = t.isProfessional, onCheckedChange = { t = t.copy(isProfessional = it) })
                    Text("Professionnelle")
                }
                OptionalScale("Difficulté perçue", t.difficulty, { t = t.copy(difficulty = it) }, "facile", "très difficile")
                if (onDelete != null) TextButton(onClick = { confirmDelete = true }) { Text("Supprimer définitivement") }
            }
        },
        confirmButton = { TextButton(enabled = t.title.isNotBlank(), onClick = { onSave(t.copy(title = t.title.trim())) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (confirmDelete && onDelete != null) {
        ConfirmDialog("Supprimer la tâche ?", "La tâche et ses sous-étapes seront supprimées.", "Supprimer", onDelete) { confirmDelete = false }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectEditDialog(initial: Project, onSave: (Project) -> Unit, onDismiss: () -> Unit) {
    var p by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Nouveau projet" else "Modifier le projet") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = p.name, onValueChange = { p = p.copy(name = it.take(80)) }, label = { Text("Nom") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = p.objective, onValueChange = { p = p.copy(objective = it.take(300)) }, label = { Text("Objectif") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = p.horizon, onValueChange = { p = p.copy(horizon = it.take(40)) }, label = { Text("Horizon (ex. trimestre)") }, modifier = Modifier.fillMaxWidth())
                Text("Domaine", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectDomain.entries.forEach { d -> FilterChip(selected = p.domain == d, onClick = { p = p.copy(domain = d) }, label = { Text(d.label) }) }
                }
                Text("État", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProjectStatus.entries.forEach { s -> FilterChip(selected = p.status == s, onClick = { p = p.copy(status = s) }, label = { Text(s.label) }) }
                }
                Text("Importance", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "Faible", 2 to "Moyenne", 3 to "Haute").forEach { (v, l) -> FilterChip(selected = p.importance == v, onClick = { p = p.copy(importance = v) }, label = { Text(l) }) }
                }
            }
        },
        confirmButton = { TextButton(enabled = p.name.isNotBlank(), onClick = { onSave(p.copy(name = p.name.trim())) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// --- Détail d'un projet --------------------------------------------------------------------------

class ProjectViewModel(private val repo: Repository, val projectId: Long) : ViewModel() {
    val project = repo.project(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val cards = repo.cards(projectId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val today = repo.today()

    fun addCard(q: String, a: String) = viewModelScope.launch { repo.addCard(projectId, q, a) }
    fun deleteCard(c: RevisionCard) = viewModelScope.launch { repo.deleteCard(c) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectDetailScreen(nav: NavController, projectId: Long) {
    val repo = LocalAppContainer.current.repository
    val tvm: TasksViewModel = viewModel { TasksViewModel(repo) }
    val vm: ProjectViewModel = viewModel(key = "project-$projectId") { ProjectViewModel(repo, projectId) }
    val project by vm.project.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val allTasks by tvm.tasks.collectAsStateWithLifecycle()
    val projects by tvm.projects.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { tvm.messages.collect { snackbar.showSnackbar(it) } }
    var editTask by remember { mutableStateOf<Task?>(null) }
    var editProject by remember { mutableStateOf(false) }
    var addCard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDone by remember { mutableStateOf(false) }

    val p = project
    ScreenScaffold(
        title = p?.name ?: "Projet",
        onBack = { nav.popBackStack() },
        snackbar = snackbar,
        actions = {
            IconButton(onClick = { editProject = true }) { Icon(Icons.Filled.Edit, contentDescription = "Modifier le projet") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer le projet") }
        },
    ) { padding ->
        if (p == null) return@ScreenScaffold
        val tasks = allTasks.filter { it.projectId == p.id && it.parentId == null }
        val visible = tasks.filter { showDone || (it.status != TaskStatus.FAITE && it.status != TaskStatus.ABANDONNEE) }
        val due = cards.count { it.dueDay <= vm.today }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text("${p.domain.label} · ${p.status.label}${if (p.horizon.isNotBlank()) " · horizon : ${p.horizon}" else ""}", style = MaterialTheme.typography.bodyMedium)
                if (p.objective.isNotBlank()) Text(p.objective, style = MaterialTheme.typography.bodyLarge)
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Tâches et prochaines actions", Modifier.weight(1f))
                    TextButton(onClick = { editTask = Task(title = "", projectId = p.id, isProfessional = p.domain == ProjectDomain.PROFESSIONNEL) }) { Text("Ajouter") }
                }
                TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "Masquer les tâches terminées" else "Afficher les tâches terminées") }
            }
            if (visible.isEmpty()) item { EmptyHint("Aucune tâche ouverte.") }
            items(visible, key = { "t${it.id}" }) { t ->
                TaskRow(
                    task = t,
                    subtasks = allTasks.filter { it.parentId == t.id },
                    today = vm.today,
                    onStart = { nav.navigate(Routes.start(it.id)) },
                    onToggleDone = tvm::toggleDone,
                    onEdit = { editTask = it },
                    onPostpone = tvm::postpone,
                    onDrop = tvm::drop,
                    onPriority = tvm::togglePriority,
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Révisions espacées (rappel actif)", Modifier.weight(1f))
                    TextButton(onClick = { addCard = true }) { Text("Ajouter") }
                }
                if (cards.isEmpty()) {
                    EmptyHint("Aucune carte. Ajoute une question et sa réponse pour t'entraîner au rappel actif.")
                } else {
                    Text("${cards.size} carte(s), $due à réviser aujourd'hui.", style = MaterialTheme.typography.bodyMedium)
                    if (due > 0) {
                        BigButton("Micro-séance de révision", onClick = { nav.navigate(Routes.review(p.id)) })
                    }
                }
            }
            items(cards, key = { "c${it.id}" }) { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.question, style = MaterialTheme.typography.bodyMedium)
                        Text("Boîte ${c.box + 1} · prochaine révision : ${if (c.dueDay <= vm.today) "aujourd'hui" else java.time.LocalDate.ofEpochDay(c.dueDay).toString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.deleteCard(c) }) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer la carte") }
                }
            }
        }
    }

    editTask?.let { t ->
        TaskEditDialog(
            initial = t,
            projects = projects,
            onSave = { tvm.saveTask(it); editTask = null },
            onDelete = if (t.id != 0L) ({ tvm.deleteTask(t); editTask = null }) else null,
            onDismiss = { editTask = null },
        )
    }
    if (editProject && p != null) {
        ProjectEditDialog(initial = p, onSave = { tvm.saveProject(it); editProject = false }, onDismiss = { editProject = false })
    }
    if (addCard) {
        var q by remember { mutableStateOf("") }
        var a by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addCard = false },
            title = { Text("Nouvelle carte de révision") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = q, onValueChange = { q = it.take(200) }, label = { Text("Question") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = a, onValueChange = { a = it.take(400) }, label = { Text("Réponse") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(enabled = q.isNotBlank() && a.isNotBlank(), onClick = { vm.addCard(q, a); addCard = false }) { Text("Ajouter") } },
            dismissButton = { TextButton(onClick = { addCard = false }) { Text("Annuler") } },
        )
    }
    if (confirmDelete && p != null) {
        ConfirmDialog(
            "Supprimer « ${p.name} » ?",
            "Le projet, ses tâches et ses cartes de révision seront supprimés.",
            "Supprimer",
            onConfirm = { tvm.deleteProject(p.id) { nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
    }
}

// --- Révision -------------------------------------------------------------------------------------

class ReviewViewModel(private val repo: Repository, private val projectId: Long) : ViewModel() {
    var queue by mutableStateOf<List<RevisionCard>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var revealed by mutableStateOf(false)
    var successes by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            queue = repo.dueCards(projectId).take(5)
            loaded = true
        }
    }

    val current: RevisionCard? get() = queue.getOrNull(index)

    fun answer(success: Boolean) = viewModelScope.launch {
        current?.let { repo.reviewCard(it, success) }
        if (success) successes++
        revealed = false
        index++
    }

    fun stop() {
        index = queue.size
    }
}

@Composable
fun ReviewScreen(nav: NavController, projectId: Long) {
    val repo = LocalAppContainer.current.repository
    val vm: ReviewViewModel = viewModel(key = "review-$projectId") { ReviewViewModel(repo, projectId) }
    ScreenScaffold(title = "Micro-séance de révision", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val c = vm.current
            when {
                !vm.loaded -> Unit
                c == null -> {
                    Text("Séance terminée", style = MaterialTheme.typography.headlineSmall)
                    if (vm.queue.isNotEmpty()) Text("${vm.index.coerceAtMost(vm.queue.size)} carte(s) vue(s). Chaque carte revue renforce la mémoire, réussie ou non.")
                    else Text("Aucune carte à réviser aujourd'hui.")
                    BigButton("Terminer", onClick = { nav.popBackStack() })
                }
                else -> {
                    Text("Carte ${vm.index + 1} / ${vm.queue.size}", style = MaterialTheme.typography.labelLarge)
                    AppCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(c.question, style = MaterialTheme.typography.titleLarge)
                    }
                    Text("Essaie de répondre de mémoire avant de regarder.", style = MaterialTheme.typography.bodySmall)
                    if (!vm.revealed) {
                        BigButton("Voir la réponse", onClick = { vm.revealed = true })
                    } else {
                        AppCard { Text(c.answer, style = MaterialTheme.typography.bodyLarge) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("Je savais", onClick = { vm.answer(true) }, modifier = Modifier.weight(1f))
                            SoftButton("À revoir", onClick = { vm.answer(false) }, modifier = Modifier.weight(1f))
                        }
                    }
                    TextButton(onClick = vm::stop) { Text("M'arrêter ici (c'est suffisant)") }
                }
            }
        }
    }
}
