package fr.mycopilot.app.ui.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.GoalEntity
import fr.mycopilot.app.data.db.Priority
import fr.mycopilot.app.data.db.Recurrence
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.EnergyLevel
import fr.mycopilot.app.domain.FirstSteps
import fr.mycopilot.app.domain.StartPlan
import fr.mycopilot.app.ui.activation.LaunchKitSection
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.DateButton
import fr.mycopilot.app.ui.components.Dropdown
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TimeButton
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.ui.today.TaskLine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun TaskListScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val all by c.db.tasks().observeAll().collectAsStateWithLifecycle(emptyList())
    var status by remember { mutableStateOf<TaskStatus?>(null) }
    var space by remember { mutableStateOf<Space?>(null) }
    val shown = all.filter { (status == null && it.status.isOpen || it.status == status) && (space == null || it.space == space) }

    AppScreen(
        "Tâches", onBack = { nav.popBackStack() },
        actions = { TextButton(onClick = { nav.go("goals") }) { Text("Objectifs") } },
        fab = { FloatingActionButton(onClick = { nav.go("task/0") }) { Icon(Icons.Default.Add, "Nouvelle tâche") } },
    ) { padding ->
        ScrollColumn(padding) {
            ChoiceChips(TaskStatus.entries, status, { it.label }, allowDeselect = true) { status = it }
            ChoiceChips(Space.entries, space, { it.label }, allowDeselect = true) { space = it }
            Text(if (status == null) "Tâches ouvertes (${shown.size})" else "${status!!.label} (${shown.size})", style = MaterialTheme.typography.labelLarge)
            if (shown.isEmpty()) EmptyHint("Aucune tâche dans cette vue.")
            shown.forEach { t -> TaskLine(t, nav, onDone = { scope.launch { c.tasks.setStatus(t, TaskStatus.TERMINEE, offerUndo = true) } }) }
        }
    }
}

/** TASK-03 à TASK-08 : tâche structurée, cycle de vie, décomposition, relance, récurrence, historique. */
@Composable
fun TaskEditScreen(nav: NavController, id: Long, presetTitle: String?, projectId: Long?, goalId: Long?) {
    val c = LocalContainer.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    var task by remember { mutableStateOf<TaskEntity?>(null) }
    LaunchedEffect(id) {
        task = if (id == 0L) TaskEntity(title = presetTitle ?: "", projectId = projectId, goalId = goalId, space = if (projectId != null) Space.TRAVAIL else Space.PERSONNEL)
        else c.tasks.get(id)
    }
    val projects by c.db.projects().observe(false).collectAsStateWithLifecycle(emptyList())
    val goals by c.db.goals().observeAll().collectAsStateWithLifecycle(emptyList())
    val subtasks by remember(id) { if (id > 0) c.db.tasks().observeSubtasks(id) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val history by remember(id) { c.db.history().observe("task", id) }.collectAsStateWithLifecycle(emptyList())
    var details by remember { mutableStateOf(id != 0L) }
    var confirmDelete by remember { mutableStateOf(false) }
    val t = task

    AppScreen(
        if (id == 0L) "Nouvelle tâche" else "Tâche", onBack = { nav.popBackStack() },
        actions = {
            if (t != null && id != 0L) {
                IconButton(onClick = {
                    scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        val energy = EnergyLevel.from(latest?.takeIf { Dates.epochDayOf(it.at) == Dates.todayEpoch() })
                        c.activation.startTask(t, StartPlan.minutesFor(t, energy))?.let { toast(ctx, it) }
                        nav.go("focus")
                    }
                }) { Icon(Icons.Default.PlayArrow, "Commencer (minuteur et kit)") }
                IconButton(onClick = { nav.go("focus?goal=${enc(t.title)}&taskId=${t.id}&projectId=${t.projectId ?: 0}") }) { Icon(Icons.Default.Timer, "Lancer un Pomodoro") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
            }
        },
    ) { padding ->
        if (t == null) return@AppScreen
        fun update(f: (TaskEntity) -> TaskEntity) { task = f(t) }
        ScrollColumn(padding) {
            Field(t.title, { v -> update { it.copy(title = v) } }, "Titre (seul champ obligatoire)")
            ChoiceChips(TaskStatus.entries, t.status, { it.label }) { s -> s?.let { st -> update { it.copy(status = st) } } }
            DateButton("Échéance", t.dueDate) { d -> update { it.copy(dueDate = d) } }
            if (t.dueDate != null) TimeButton("Heure (rappel)", t.dueTime) { m -> update { it.copy(dueTime = m) } }
            LabeledSwitch("Priorité du jour", t.priorityDay == Dates.todayEpoch()) { on -> update { it.copy(priorityDay = if (on) Dates.todayEpoch() else null) } }

            if (id != 0L && t.status.isOpen && t.postponeCount >= 3) SectionCard("Reportée ${t.postponeCount} fois", container = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("Plutôt que la relancer encore : la découper, lui donner un créneau précis, la confier ou la lâcher.")
                OutlinedButton(onClick = { nav.go("starter?taskId=$id") }) { Text("Décider autrement") }
            }

            SectionCard("Premier pas") {
                Field(t.firstStep, { v -> update { it.copy(firstStep = v) } }, "Première action physique ou numérique")
                TextButton(onClick = { update { it.copy(firstStep = FirstSteps.suggest(it.title)) } }) { Text("Suggérer : « ${FirstSteps.suggest(t.title)} »") }
            }

            if (id != 0L) SectionCard("Où en étais-je ?") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(t.resumeNote, { v -> update { it.copy(resumeNote = v) } }, "Prochaine étape", Modifier.weight(1f), singleLine = false)
                    MicButton("Où en êtes-vous ?") { v -> update { it.copy(resumeNote = v) } }
                }
                t.resumeAt?.let { Text("Noté le ${Dates.formatDateTime(it)}", style = MaterialTheme.typography.bodySmall) }
            }
            if (id != 0L) LaunchKitSection(id)

            TextButton(onClick = { details = !details }) { Text(if (details) "Masquer les détails" else "Afficher les détails") }
            if (details) {
                Field(t.description, { v -> update { it.copy(description = v) } }, "Description", singleLine = false, minLines = 2)
                Field(t.context, { v -> update { it.copy(context = v) } }, "Contexte")
                ChoiceChips(Space.entries, t.space, { it.label }) { s -> s?.let { sp -> update { it.copy(space = sp) } } }
                Dropdown("Projet", projects, projects.firstOrNull { it.id == t.projectId }, { it.name }, noneLabel = "Aucun") { p -> update { it.copy(projectId = p?.id) } }
                Dropdown("Objectif", goals, goals.firstOrNull { it.id == t.goalId }, { it.title }, noneLabel = "Aucun") { g -> update { it.copy(goalId = g?.id) } }
                Text("Priorité", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Priority.entries, t.priority, { it.label }) { p -> p?.let { pr -> update { it.copy(priority = pr) } } }
                Field(t.estimateMin?.toString() ?: "", { v -> update { it.copy(estimateMin = v.toIntOrNull()) } }, "Durée estimée (min)", number = true)
                Text("Énergie requise", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Energy.entries, t.energy, { it.label }, allowDeselect = true) { e -> update { it.copy(energy = e) } }
                Text("Récurrence", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Recurrence.entries, t.recurrence, { it.label }) { r -> r?.let { rc -> update { it.copy(recurrence = rc) } } }
                Field(t.dependsOn, { v -> update { it.copy(dependsOn = v) } }, "Dépendances")

                SectionCard("Relance (TASK-06)") {
                    Field(t.waitingFor, { v -> update { it.copy(waitingFor = v) } }, "Responsable / en attente de")
                    Field(t.blockReason, { v -> update { it.copy(blockReason = v) } }, "Raison du blocage")
                    DateButton("Date de relance", t.followUpDate) { d -> update { it.copy(followUpDate = d) } }
                    LabeledSwitch("Suspendre la relance", t.followUpSuspended, "Aucune notification tant que la relance est suspendue.") { on -> update { it.copy(followUpSuspended = on) } }
                }
            }

            Button(enabled = t.title.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch {
                    val before = if (id != 0L) c.tasks.get(id) else null
                    if (before != null && before.status != t.status) c.tasks.setStatus(before, t.status)
                    val fresh = if (before != null) c.tasks.get(id)!!.let { saved -> t.copy(status = saved.status, completedAt = saved.completedAt) } else t
                    c.tasks.save(fresh, offerUndo = true)
                    nav.popBackStack()
                }
            }) { Text("Enregistrer") }

            if (id != 0L) {
                SectionCard("Sous-tâches (TASK-05)", trailing = {
                    TextButton(onClick = {
                        scope.launch { FirstSteps.subtasks(t.title).forEach { s -> c.tasks.save(TaskEntity(title = s, parentId = id, space = t.space, projectId = t.projectId)) } }
                    }) { Text("Proposer") }
                }) {
                    if (subtasks.isEmpty()) EmptyHint("Aucune sous-tâche.")
                    subtasks.forEach { s -> TaskLine(s, nav, onDone = { scope.launch { c.tasks.setStatus(s, TaskStatus.TERMINEE) } }) }
                    var newSub by remember { mutableStateOf("") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(newSub, { newSub = it }, "Nouvelle sous-tâche", modifier = Modifier.weight(1f))
                        IconButton(enabled = newSub.isNotBlank(), onClick = {
                            val title = newSub; newSub = ""
                            scope.launch { c.tasks.save(TaskEntity(title = title, parentId = id, space = t.space, projectId = t.projectId)) }
                        }) { Icon(Icons.Default.Add, "Ajouter") }
                    }
                }
                SectionCard("Historique") {
                    if (history.isEmpty()) EmptyHint("Aucun changement enregistré.")
                    history.take(20).forEach { h -> Text("${Dates.formatDateTime(h.at)} — ${h.text}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    if (confirmDelete && t != null) ConfirmDialog("Supprimer la tâche ?", "« ${t.title} » sera supprimée. Vous pourrez annuler juste après.", "Supprimer", onConfirm = {
        scope.launch {
            c.tasks.delete(t)
            c.undo.offer("Tâche supprimée") { c.tasks.save(t) }
            nav.popBackStack()
        }
    }, onDismiss = { confirmDelete = false })
}

/** TASK-08 : objectifs avec progression réelle. */
@Composable
fun GoalsScreen(nav: NavController) {
    val c = LocalContainer.current
    val goals by c.db.goals().observeAll().collectAsStateWithLifecycle(emptyList())
    AppScreen("Objectifs", onBack = { nav.popBackStack() }, fab = { FloatingActionButton(onClick = { nav.go("goal/0") }) { Icon(Icons.Default.Add, "Nouvel objectif") } }) { padding ->
        ScrollColumn(padding) {
            if (goals.isEmpty()) EmptyHint("Définissez un résultat, une échéance, des jalons et un critère d'achèvement.")
            goals.forEach { g -> GoalCard(g, nav) }
        }
    }
}

@Composable
private fun GoalCard(g: GoalEntity, nav: NavController) {
    val c = LocalContainer.current
    val tasks by remember(g.id) { c.db.tasks().observeByGoal(g.id) }.collectAsStateWithLifecycle(emptyList())
    val done = tasks.count { it.status == TaskStatus.TERMINEE }
    val milestones = g.milestones.lines().filter { it.isNotBlank() }
    val doneMilestones = milestones.count { it.trimStart().startsWith("[x]", ignoreCase = true) }
    SectionCard(g.title, modifier = Modifier.clickable { nav.go("goal/${g.id}") }, trailing = { if (g.achieved) Icon(Icons.Default.Flag, "Atteint") }) {
        if (g.outcome.isNotBlank()) Text(g.outcome, style = MaterialTheme.typography.bodySmall)
        g.dueDate?.let { Text("Échéance : ${Dates.formatDay(it)}", style = MaterialTheme.typography.bodySmall) }
        if (milestones.isNotEmpty()) {
            Text("Jalons atteints : $doneMilestones/${milestones.size}")
            LinearProgressIndicator(progress = { doneMilestones.toFloat() / milestones.size }, modifier = Modifier.fillMaxWidth())
        }
        Text("Tâches associées terminées : $done/${tasks.size}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun GoalEditScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var g by remember { mutableStateOf<GoalEntity?>(null) }
    LaunchedEffect(id) { g = if (id == 0L) GoalEntity(title = "") else c.db.goals().get(id) }
    val tasks by remember(id) { if (id > 0) c.db.tasks().observeByGoal(id) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    AppScreen(if (id == 0L) "Nouvel objectif" else "Objectif", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { scope.launch { g?.let { c.db.goals().delete(it) }; nav.popBackStack() } }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        val goal = g ?: return@AppScreen
        ScrollColumn(padding) {
            Field(goal.title, { g = goal.copy(title = it) }, "Objectif")
            Field(goal.outcome, { g = goal.copy(outcome = it) }, "Résultat attendu", singleLine = false)
            Field(goal.criterion, { g = goal.copy(criterion = it) }, "Critère d'achèvement")
            DateButton("Échéance", goal.dueDate) { g = goal.copy(dueDate = it) }
            Field(goal.milestones, { g = goal.copy(milestones = it) }, "Jalons (un par ligne, « [x] » quand atteint)", singleLine = false, minLines = 3)
            ChoiceChips(Space.entries, goal.space, { it.label }) { s -> s?.let { g = goal.copy(space = it) } }
            LabeledSwitch("Objectif atteint", goal.achieved) { g = goal.copy(achieved = it) }
            Button(enabled = goal.title.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = { scope.launch { c.db.goals().upsert(goal); nav.popBackStack() } }) { Text("Enregistrer") }
            if (id != 0L) SectionCard("Tâches associées", trailing = { TextButton(onClick = { nav.go("task/0?goalId=$id") }) { Text("Ajouter") } }) {
                if (tasks.isEmpty()) EmptyHint("Aucune tâche associée.")
                tasks.forEach { t -> TaskLine(t, nav, onDone = { scope.launch { c.tasks.setStatus(t, TaskStatus.TERMINEE) } }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { nav.go("assistant") }) { Text("Décomposer avec l'assistant") }
                MicButton { t -> g = goal.copy(outcome = (goal.outcome + " " + t).trim()) }
            }
        }
    }
}
