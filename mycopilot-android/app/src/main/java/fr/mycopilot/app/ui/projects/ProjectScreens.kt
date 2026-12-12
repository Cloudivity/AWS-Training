package fr.mycopilot.app.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** PRO-07 : vue portefeuille (échéances, blocages majeurs, décisions en attente). */
@Composable
fun ProjectsScreen(nav: NavController) {
    val c = LocalContainer.current
    var archived by remember { mutableStateOf(false) }
    val projects by c.db.projects().observe(archived).collectAsStateWithLifecycle(emptyList())
    val blockers by c.db.projects().observeOpenBlockers().collectAsStateWithLifecycle(emptyList())
    val decisions by c.db.projects().observePendingDecisions().collectAsStateWithLifecycle(emptyList())
    val tasks by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val today = Dates.todayEpoch()

    AppScreen("Projets", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { nav.go("projectEdit/0") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Projet") })
    }) { padding ->
        ScrollColumn(padding) {
            FilterChip(archived, { archived = !archived }, label = { Text("Projets archivés") })
            if (projects.isEmpty()) EmptyHint(if (archived) "Aucun projet archivé." else "Aucun projet. Créez une fiche pour suivre décisions et blocages.")
            projects.forEach { p ->
                val pTasks = tasks.filter { it.projectId == p.id }
                val overdue = pTasks.count { (it.dueDate ?: Long.MAX_VALUE) < today }
                val nextDue = pTasks.mapNotNull { it.dueDate }.filter { it >= today }.minOrNull()
                val pBlockers = blockers.filter { it.projectId == p.id }
                val major = pBlockers.count { it.criticality == Criticality.MAJEURE }
                val pDecisions = decisions.count { it.projectId == p.id }
                SectionCard(p.name, modifier = Modifier.clickable { nav.go("project/${p.id}") }, trailing = { Pill(p.status.label) }) {
                    if (p.role.isNotBlank()) Text("Rôle : ${p.role}", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Pill("${pTasks.size} tâches ouvertes")
                        if (overdue > 0) Pill("$overdue en retard", Icons.Default.Warning, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        nextDue?.let { Pill("Échéance ${Dates.relativeDay(it)}", Icons.Default.Event) }
                        if (pBlockers.isNotEmpty()) Pill("${pBlockers.size} blocage(s)" + if (major > 0) " dont $major majeur(s)" else "", Icons.Default.Block,
                            if (major > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            if (major > 0) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer)
                        if (pDecisions > 0) Pill("$pDecisions décision(s) en attente", Icons.Default.Gavel)
                    }
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
fun ProjectDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val project by c.db.projects().observeOne(id).collectAsStateWithLifecycle(null)
    val tasks by c.db.tasks().observeByProject(id).collectAsStateWithLifecycle(emptyList())
    val decisions by c.db.projects().observeDecisions(id).collectAsStateWithLifecycle(emptyList())
    val blockers by c.db.projects().observeBlockers(id).collectAsStateWithLifecycle(emptyList())
    val notes by c.db.notes().observeByProject(id).collectAsStateWithLifecycle(emptyList())
    val events by remember { c.db.events().observeUpcoming(System.currentTimeMillis()) }.collectAsStateWithLifecycle(emptyList())
    var tab by rememberSaveableInt()

    AppScreen(project?.name ?: "Projet", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { nav.go("projectEdit/$id") }) { Icon(Icons.Default.Edit, "Modifier") }
        IconButton(onClick = { nav.go("focus?projectId=$id&goal=${fr.mycopilot.app.ui.enc(project?.name)}") }) { Icon(Icons.Default.Timer, "Pomodoro") }
    }) { padding ->
        val p = project ?: return@AppScreen
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                listOf("Synthèse", "Tâches", "Décisions", "Blocages", "Notes").forEachIndexed { i, t ->
                    Tab(tab == i, { tab = i }, text = { Text(t) })
                }
            }
            ScrollColumn(PaddingValues(0.dp)) {
                when (tab) {
                    0 -> {
                        SectionCard {
                            KeyValue("Statut", p.status.label)
                            if (p.role.isNotBlank()) KeyValue("Rôle", p.role)
                            if (p.scope.isNotBlank()) KeyValue("Périmètre", p.scope)
                            if (p.stakeholders.isNotBlank()) KeyValue("Parties prenantes", p.stakeholders)
                            if (p.milestones.isNotBlank()) KeyValue("Jalons", p.milestones)
                            if (p.links.isNotBlank()) KeyValue("Liens", p.links)
                        }
                        // PRO-05 : préparation de réunion
                        val meetings = events.filter { it.projectId == id }.take(3)
                        SectionCard("Préparer la prochaine réunion") {
                            if (meetings.isEmpty()) EmptyHint("Aucune réunion liée à ce projet dans l'agenda.")
                            meetings.forEach { e -> Text("${Dates.formatDateTime(e.start)} — ${e.title}", Modifier.clickable { nav.go("event/${e.id}") }) }
                            Text("Points à aborder", style = MaterialTheme.typography.labelLarge)
                            blockers.filter { it.status.isOpen }.forEach { Text("• Blocage : ${it.description}") }
                            decisions.filter { it.status == DecisionStatus.PROPOSEE }.forEach { Text("• Décision à prendre : ${it.subject}") }
                            tasks.filter { it.status == TaskStatus.EN_ATTENTE }.forEach { Text("• Relance : ${it.title}" + if (it.waitingFor.isNotBlank()) " (${it.waitingFor})" else "") }
                        }
                    }
                    1 -> {
                        OutlinedButton(onClick = { nav.go("task/0?projectId=$id") }) { Icon(Icons.Default.Add, null); Text(" Tâche") }
                        if (tasks.isEmpty()) EmptyHint("Aucune tâche.")
                        tasks.forEach { t ->
                            Row(Modifier.fillMaxWidth().clickable { nav.go("task/${t.id}") }, verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(!t.status.isOpen, { done -> scope.launch { c.tasks.setStatus(t, if (done) TaskStatus.TERMINEE else TaskStatus.A_FAIRE, offerUndo = true) } })
                                Column(Modifier.weight(1f)) {
                                    Text(t.title)
                                    Text(t.status.label + (t.dueDate?.let { " · ${Dates.relativeDay(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    2 -> {
                        OutlinedButton(onClick = { nav.go("decision/$id/0") }) { Icon(Icons.Default.Add, null); Text(" Décision") }
                        if (decisions.isEmpty()) EmptyHint("Registre vide.")
                        decisions.forEach { d ->
                            SectionCard(d.subject, modifier = Modifier.clickable { nav.go("decision/$id/${d.id}") }, trailing = { Pill(d.status.label) }) {
                                Text(Dates.formatDay(d.date), style = MaterialTheme.typography.bodySmall)
                                if (d.decision.isNotBlank()) Text(d.decision)
                                if (d.decider.isNotBlank()) Text("Décideur : ${d.decider}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    3 -> {
                        OutlinedButton(onClick = { nav.go("blocker/$id/0") }) { Icon(Icons.Default.Add, null); Text(" Blocage") }
                        if (blockers.isEmpty()) EmptyHint("Aucun blocage.")
                        blockers.forEach { b ->
                            SectionCard(b.description, modifier = Modifier.clickable { nav.go("blocker/$id/${b.id}") }, trailing = { Pill(b.status.label) }) {
                                Text("Criticité ${b.criticality.label}" + (if (b.owner.isNotBlank()) " · ${b.owner}" else ""), style = MaterialTheme.typography.bodySmall)
                                if (b.action.isNotBlank()) Text("Action : ${b.action}")
                                b.followUpDate?.let { Text("Relance ${Dates.relativeDay(it)}", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    else -> {
                        OutlinedButton(onClick = { nav.go("note/0?projectId=$id") }) { Icon(Icons.Default.Add, null); Text(" Note") }
                        if (notes.isEmpty()) EmptyHint("Aucune note liée.")
                        notes.forEach { n ->
                            SectionCard(n.title, modifier = Modifier.clickable { nav.go("note/${n.id}") }) {
                                Text(n.body.take(160), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberSaveableInt() = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

@Composable
fun ProjectEditScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var p by remember { mutableStateOf<ProjectEntity?>(null) }
    LaunchedEffect(id) { p = if (id != 0L) c.db.projects().get(id) else ProjectEntity(name = "") }
    AppScreen(if (id == 0L) "Nouveau projet" else "Fiche projet", onBack = { nav.popBackStack() }) { padding ->
        val cur = p ?: return@AppScreen
        ScrollColumn(padding) {
            Field(cur.name, { p = cur.copy(name = it) }, "Nom")
            Field(cur.role, { p = cur.copy(role = it) }, "Mon rôle")
            Field(cur.scope, { p = cur.copy(scope = it) }, "Périmètre", singleLine = false, minLines = 2)
            Field(cur.stakeholders, { p = cur.copy(stakeholders = it) }, "Parties prenantes", singleLine = false)
            Field(cur.milestones, { p = cur.copy(milestones = it) }, "Jalons (un par ligne)", singleLine = false, minLines = 2)
            Field(cur.links, { p = cur.copy(links = it) }, "Liens et documents", singleLine = false)
            ChoiceChips(ProjectStatus.entries, cur.status, { it.label }) { it?.let { s -> p = cur.copy(status = s) } }
            LabeledSwitch("Archivé", cur.archived) { p = cur.copy(archived = it) }
            Button(enabled = cur.name.isNotBlank(), onClick = {
                scope.launch {
                    val newId = c.db.projects().upsert(cur).let { if (it <= 0) cur.id else it }
                    c.db.history().insert(HistoryEntity(entityType = "project", entityId = newId, text = if (id == 0L) "Projet créé" else "Fiche projet modifiée"))
                    nav.popBackStack()
                    if (id == 0L) nav.go("project/$newId")
                }
            }) { Text("Enregistrer") }
        }
    }
}

@Composable
fun DecisionEditScreen(nav: NavController, projectId: Long, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<DecisionEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val history by c.db.history().observe("decision", id).collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(id) { d = if (id != 0L) c.db.projects().decision(id) else DecisionEntity(projectId = projectId, date = Dates.todayEpoch(), subject = "") }
    AppScreen(if (id == 0L) "Nouvelle décision" else "Décision", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        val cur = d ?: return@AppScreen
        ScrollColumn(padding) {
            DateButton("Date", cur.date) { it?.let { v -> d = cur.copy(date = v) } }
            Field(cur.subject, { d = cur.copy(subject = it) }, "Objet")
            Field(cur.context, { d = cur.copy(context = it) }, "Contexte", singleLine = false)
            Field(cur.decision, { d = cur.copy(decision = it) }, "Décision", singleLine = false)
            Field(cur.decider, { d = cur.copy(decider = it) }, "Décideur")
            Field(cur.rationale, { d = cur.copy(rationale = it) }, "Justification", singleLine = false)
            Field(cur.impacts, { d = cur.copy(impacts = it) }, "Impacts", singleLine = false)
            Field(cur.alternatives, { d = cur.copy(alternatives = it) }, "Alternatives écartées", singleLine = false)
            Field(cur.reference, { d = cur.copy(reference = it) }, "Référence (CR, mail…)")
            ChoiceChips(DecisionStatus.entries, cur.status, { it.label }) { it?.let { s -> d = cur.copy(status = s) } }
            Button(enabled = cur.subject.isNotBlank(), onClick = {
                scope.launch {
                    val old = if (id != 0L) c.db.projects().decision(id) else null
                    val newId = c.db.projects().upsertDecision(cur).let { if (it <= 0) cur.id else it }
                    val text = if (old == null) "Décision enregistrée" else if (old.status != cur.status) "Statut : ${old.status.label} → ${cur.status.label}" else "Décision modifiée"
                    c.db.history().insert(HistoryEntity(entityType = "decision", entityId = newId, text = text))
                    nav.popBackStack()
                }
            }) { Text("Enregistrer") }
            if (history.isNotEmpty()) SectionCard("Historique") { history.forEach { h -> Text("${Dates.formatDateTime(h.at)} — ${h.text}", style = MaterialTheme.typography.bodySmall) } }
        }
        if (confirmDelete) ConfirmDialog("Supprimer la décision ?", "Elle sera retirée du registre.", "Supprimer", onConfirm = {
            scope.launch { c.db.projects().deleteDecision(cur); nav.popBackStack(); c.undo.offer("Décision supprimée") { c.db.projects().upsertDecision(cur) } }
        }, onDismiss = { confirmDelete = false })
    }
}

@Composable
fun BlockerEditScreen(nav: NavController, projectId: Long, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var b by remember { mutableStateOf<BlockerEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val history by c.db.history().observe("blocker", id).collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(id) { b = if (id != 0L) c.db.projects().blocker(id) else BlockerEntity(projectId = projectId, description = "", detectedAt = Dates.todayEpoch()) }
    AppScreen(if (id == 0L) "Nouveau blocage" else "Blocage", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        val cur = b ?: return@AppScreen
        ScrollColumn(padding) {
            Field(cur.description, { b = cur.copy(description = it) }, "Description", singleLine = false)
            Text("Criticité", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(Criticality.entries, cur.criticality, { it.label }) { it?.let { s -> b = cur.copy(criticality = s) } }
            Field(cur.impact, { b = cur.copy(impact = it) }, "Impact", singleLine = false)
            Field(cur.owner, { b = cur.copy(owner = it) }, "Responsable")
            Field(cur.action, { b = cur.copy(action = it) }, "Action de levée", singleLine = false)
            DateButton("Détecté le", cur.detectedAt) { it?.let { v -> b = cur.copy(detectedAt = v) } }
            DateButton("Échéance", cur.dueDate) { b = cur.copy(dueDate = it) }
            DateButton("Relance", cur.followUpDate) { b = cur.copy(followUpDate = it) }
            ChoiceChips(BlockerStatus.entries, cur.status, { it.label }) { it?.let { s -> b = cur.copy(status = s) } }
            Button(enabled = cur.description.isNotBlank(), onClick = {
                scope.launch {
                    val old = if (id != 0L) c.db.projects().blocker(id) else null
                    val newId = c.db.projects().upsertBlocker(cur).let { if (it <= 0) cur.id else it }
                    val text = if (old == null) "Blocage ouvert" else if (old.status != cur.status) "Statut : ${old.status.label} → ${cur.status.label}" else "Blocage modifié"
                    c.db.history().insert(HistoryEntity(entityType = "blocker", entityId = newId, text = text))
                    nav.popBackStack()
                }
            }) { Text("Enregistrer") }
            if (history.isNotEmpty()) SectionCard("Historique") { history.forEach { h -> Text("${Dates.formatDateTime(h.at)} — ${h.text}", style = MaterialTheme.typography.bodySmall) } }
        }
        if (confirmDelete) ConfirmDialog("Supprimer le blocage ?", "Il sera retiré du registre.", "Supprimer", onConfirm = {
            scope.launch { c.db.projects().deleteBlocker(cur); nav.popBackStack(); c.undo.offer("Blocage supprimé") { c.db.projects().upsertBlocker(cur) } }
        }, onDismiss = { confirmDelete = false })
    }
}
