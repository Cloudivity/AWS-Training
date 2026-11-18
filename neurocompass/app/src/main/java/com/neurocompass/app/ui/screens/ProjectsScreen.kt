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
import com.neurocompass.app.ui.navigateTab
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    val stats by tvm.focusStats.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { tvm.messages.collect { snackbar.showSnackbar(it.text) } }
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
                    TextButton(onClick = { nav.navigate(Routes.task(projectId = p.id)) }) { Text("Ajouter") }
                }
                TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "Masquer les tâches terminées" else "Afficher les tâches terminées") }
            }
            if (visible.isEmpty()) item { EmptyHint("Aucune tâche ouverte.") }
            items(visible, key = { "t${it.id}" }) { t ->
                TaskRow(
                    task = t,
                    subtasks = allTasks.filter { it.parentId == t.id },
                    today = vm.today,
                    projectName = null,
                    focus = stats[t.id],
                    onOpen = { nav.navigate(Routes.task(it.id)) },
                    onToggleDone = tvm::toggleDone,
                    actions = TaskRowActions(
                        start = { nav.navigate(Routes.start(it.id)) },
                        pomodoro = { task -> tvm.startPomodoro(task) { nav.navigateTab(Routes.FOCUS) } },
                        priority = tvm::togglePriority,
                        today = { tvm.setDay(it, vm.today) },
                        postpone = tvm::postpone,
                        noDate = { tvm.setDay(it, null) },
                        schedule = tvm::schedule,
                        drop = tvm::drop,
                    ),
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
