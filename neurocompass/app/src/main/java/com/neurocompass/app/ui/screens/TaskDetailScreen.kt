package com.neurocompass.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.Importance
import com.neurocompass.app.core.ProjectDomain
import com.neurocompass.app.core.Quadrant
import com.neurocompass.app.core.Recurrence
import com.neurocompass.app.core.TaskContext
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.core.VoiceText
import com.neurocompass.app.ui.voice.MicButton
import com.neurocompass.app.ui.voice.VoiceBanner
import com.neurocompass.app.ui.voice.rememberVoiceInput
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.ScheduleResult
import com.neurocompass.app.data.Task
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.DateField
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.navigateTab
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TaskDetailViewModel(private val repo: Repository, taskId: Long, projectId: Long?) : ViewModel() {
    val today = repo.today()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    var draft by mutableStateOf<Task?>(null)
        private set
    var savedId by mutableStateOf(taskId)
        private set

    val projects = repo.projects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val tasks = repo.tasks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val focus = repo.taskFocusStats().map { it[savedId] }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            draft = if (taskId > 0) {
                repo.getTask(taskId)
            } else {
                val project = projectId?.let { id -> repo.projects().first().firstOrNull { it.id == id } }
                Task(title = "", projectId = projectId, isProfessional = project?.domain == ProjectDomain.PROFESSIONNEL)
            }
        }
    }

    fun edit(transform: (Task) -> Task) {
        draft = draft?.let(transform)
    }

    /** Enregistre le brouillon ; retourne l'identifiant de la tâche. */
    suspend fun persist(): Long? {
        val d = draft ?: return null
        if (d.title.isBlank()) return null
        val id = repo.saveTask(d.copy(title = d.title.trim(), id = savedId.coerceAtLeast(0)))
        savedId = id
        draft = repo.getTask(id)
        return id
    }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        if (persist() != null) onDone() else messages.emit("Donne un intitulé à la tâche.")
    }

    fun addSubtask(title: String) = viewModelScope.launch {
        val id = persist() ?: return@launch messages.emit("Donne d'abord un intitulé à la tâche.")
        repo.addSubtasks(id, listOf(title))
    }

    fun toggleSubtask(t: Task) = viewModelScope.launch {
        if (t.status == TaskStatus.FAITE) repo.reopenTask(t.id) else repo.completeTask(t.id)
    }

    fun deleteSubtask(t: Task) = viewModelScope.launch { repo.deleteTask(t.id) }

    fun toggleDone(onDone: () -> Unit) = viewModelScope.launch {
        val id = persist() ?: return@launch
        val current = repo.getTask(id) ?: return@launch
        if (current.status == TaskStatus.FAITE) {
            repo.reopenTask(id)
            draft = repo.getTask(id)
        } else {
            repo.completeTask(id)
            onDone()
        }
    }

    fun schedule() = viewModelScope.launch {
        val id = persist() ?: return@launch
        val minutes = draft?.durationMinutes ?: 25
        when (val r = repo.scheduleTaskBlock(today, id, minutes)) {
            is ScheduleResult.Scheduled -> messages.emit("Planifiée aujourd'hui à ${r.start.hhmm()} dans l'agenda.")
            ScheduleResult.NoSlot -> messages.emit("Aucun créneau avant l'heure du coucher aujourd'hui. Choisis une autre date prévue.")
        }
        draft = repo.getTask(id)
    }

    fun pomodoro(onStarted: () -> Unit) = viewModelScope.launch {
        val id = persist() ?: return@launch
        repo.pomodoro.startFocusFor(id)
        onStarted()
    }

    fun withSaved(action: (Long) -> Unit) = viewModelScope.launch { persist()?.let(action) }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        if (savedId > 0) repo.deleteTask(savedId)
        onDone()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(nav: NavController, taskId: Long, projectId: Long?) {
    val repo = LocalAppContainer.current.repository
    val vm: TaskDetailViewModel = viewModel(key = "task-$taskId-$projectId") { TaskDetailViewModel(repo, taskId, projectId) }
    val projects by vm.projects.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val focus by vm.focus.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var confirmDelete by remember { mutableStateOf(false) }
    var projectMenu by remember { mutableStateOf(false) }
    var dependsMenu by remember { mutableStateOf(false) }
    var newStep by remember { mutableStateOf("") }
    val titleVoice = rememberVoiceInput { seg -> vm.edit { it.copy(title = VoiceText.append(it.title, seg, newLine = false).take(120)) } }
    val notesVoice = rememberVoiceInput { seg -> vm.edit { it.copy(notes = VoiceText.append(it.notes, seg, newLine = true).take(2000)) } }

    ScreenScaffold(
        title = if (taskId > 0) "Tâche" else "Nouvelle tâche",
        onBack = { nav.popBackStack() },
        snackbar = snackbar,
        actions = {
            IconButton(onClick = { vm.save { nav.popBackStack() } }) { Icon(Icons.Filled.Check, contentDescription = "Enregistrer") }
        },
    ) { padding ->
        val t = vm.draft ?: return@ScreenScaffold
        val subtasks = tasks.filter { it.parentId == vm.savedId && vm.savedId > 0 }
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = t.title,
                onValueChange = { v -> vm.edit { it.copy(title = v.take(120)) } },
                label = { Text("Intitulé") },
                trailingIcon = { MicButton(titleVoice) },
                modifier = Modifier.fillMaxWidth(),
            )
            VoiceBanner(titleVoice)
            OutlinedTextField(
                value = t.firstStep,
                onValueChange = { v -> vm.edit { it.copy(firstStep = v.take(120)) } },
                label = { Text("Toute première étape (facultatif)") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = t.notes,
                onValueChange = { v -> vm.edit { it.copy(notes = v.take(2000)) } },
                label = { Text("Notes") },
                minLines = 2,
                trailingIcon = { MicButton(notesVoice) },
                modifier = Modifier.fillMaxWidth(),
            )
            VoiceBanner(notesVoice, hint = "Parle librement ; chaque pause ajoute une ligne aux notes.")

            SectionTitle("Quand")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Prévue", t.plannedDay, { d -> vm.edit { it.copy(plannedDay = d, status = if (it.status == TaskStatus.REPORTEE) TaskStatus.A_FAIRE else it.status) } })
                DateField("Échéance", t.deadlineDay, { d -> vm.edit { it.copy(deadlineDay = d) } })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = t.plannedDay == vm.today, onClick = { vm.edit { it.copy(plannedDay = vm.today) } }, label = { Text("Aujourd'hui") })
                FilterChip(selected = t.plannedDay == vm.today + 1, onClick = { vm.edit { it.copy(plannedDay = vm.today + 1) } }, label = { Text("Demain") })
                FilterChip(selected = t.plannedDay == null, onClick = { vm.edit { it.copy(plannedDay = null) } }, label = { Text("Sans date") })
            }
            Text("Répétition", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Recurrence.entries.forEach { r -> FilterChip(selected = t.recurrence == r, onClick = { vm.edit { it.copy(recurrence = r) } }, label = { Text(r.label) }) }
            }

            SectionTitle("Organisation")
            Text("Durée estimée", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(2, 10, 15, 25, 45, 60, 90).forEach { m -> FilterChip(selected = t.durationMinutes == m, onClick = { vm.edit { it.copy(durationMinutes = m) } }, label = { Text("$m min") }) }
            }
            Text("Matrice d'Eisenhower", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = t.quadrant == null, onClick = { vm.edit { it.copy(quadrant = null) } }, label = { Text("Non classée") })
                Quadrant.entries.forEach { q -> FilterChip(selected = t.quadrant == q, onClick = { vm.edit { it.copy(quadrant = q) } }, label = { Text(q.action) }) }
            }
            t.quadrant?.let { Text("${it.label} — ${it.hint}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("Importance", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Importance.BASSE, Importance.NORMALE, Importance.HAUTE).forEach { v ->
                    FilterChip(selected = t.importance == v, onClick = { vm.edit { it.copy(importance = v) } }, label = { Text(Importance.label(v)) })
                }
            }
            Text("Contexte", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TaskContext.entries.forEach { c -> FilterChip(selected = t.context == c, onClick = { vm.edit { it.copy(context = c) } }, label = { Text(c.label) }) }
            }
            Box {
                TextButton(onClick = { projectMenu = true }) { Text("Projet : " + (projects.firstOrNull { it.id == t.projectId }?.name ?: "aucun")) }
                DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                    DropdownMenuItem(text = { Text("Aucun") }, onClick = { vm.edit { it.copy(projectId = null) }; projectMenu = false })
                    projects.forEach { p ->
                        DropdownMenuItem(text = { Text(p.name) }, onClick = {
                            vm.edit { it.copy(projectId = p.id, isProfessional = p.domain == ProjectDomain.PROFESSIONNEL) }
                            projectMenu = false
                        })
                    }
                }
            }
            Box {
                val candidates = tasks.filter { it.id != vm.savedId && it.parentId == null && it.status.isOpen }
                TextButton(onClick = { dependsMenu = true }) {
                    Text("Après la tâche : " + (tasks.firstOrNull { it.id == t.dependsOnTaskId }?.title ?: "aucune"))
                }
                DropdownMenu(expanded = dependsMenu, onDismissRequest = { dependsMenu = false }) {
                    DropdownMenuItem(text = { Text("Aucune") }, onClick = { vm.edit { it.copy(dependsOnTaskId = null) }; dependsMenu = false })
                    candidates.forEach { c ->
                        DropdownMenuItem(text = { Text(c.title) }, onClick = { vm.edit { it.copy(dependsOnTaskId = c.id) }; dependsMenu = false })
                    }
                }
            }
            SwitchLine("Essentielle (à protéger même les jours difficiles)", t.isEssential) { v -> vm.edit { it.copy(isEssential = v) } }
            SwitchLine("Professionnelle", t.isProfessional) { v -> vm.edit { it.copy(isProfessional = v) } }
            OptionalScale("Difficulté perçue", t.difficulty, { v -> vm.edit { it.copy(difficulty = v) } }, "facile", "très difficile")

            SectionTitle("Sous-étapes")
            subtasks.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = s.status == TaskStatus.FAITE, onCheckedChange = { vm.toggleSubtask(s) })
                    Text(
                        s.title,
                        modifier = Modifier.weight(1f),
                        textDecoration = if (s.status == TaskStatus.FAITE) TextDecoration.LineThrough else null,
                    )
                    IconButton(onClick = { vm.deleteSubtask(s) }) { Icon(Icons.Filled.Delete, contentDescription = "Supprimer l'étape") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newStep,
                    onValueChange = { newStep = it.take(120) },
                    placeholder = { Text("Ajouter une sous-étape") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(enabled = newStep.isNotBlank(), onClick = { vm.addSubtask(newStep); newStep = "" }) { Text("Ajouter") }
            }

            if (vm.savedId > 0) {
                SectionTitle("Suivi")
                AppCard {
                    Text("Statut : ${t.status.label}")
                    Text(
                        focus?.let { "Pomodoros terminés : ${it.sessions} (${it.seconds / 60} min)" } ?: "Aucun pomodoro terminé pour cette tâche.",
                    )
                    if (t.postponeCount > 0) Text("Reportée ${t.postponeCount} fois — c'est une information, pas un reproche.", style = MaterialTheme.typography.bodySmall)
                }
            }

            BigButton("Enregistrer", onClick = { vm.save { nav.popBackStack() } })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Aide-moi à commencer", onClick = { vm.withSaved { id -> nav.navigate(Routes.start(id)) } })
                SoftButton("Lancer un pomodoro", onClick = { vm.pomodoro { nav.navigateTab(Routes.FOCUS) } })
                SoftButton("Planifier dans l'agenda", onClick = vm::schedule)
                SoftButton(if (t.status == TaskStatus.FAITE) "Rouvrir" else "Terminer", onClick = { vm.toggleDone { nav.popBackStack() } })
                if (vm.savedId > 0) LightButton("Supprimer", onClick = { confirmDelete = true })
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog("Supprimer la tâche ?", "La tâche et ses sous-étapes seront supprimées.", "Supprimer", onConfirm = { vm.delete { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
