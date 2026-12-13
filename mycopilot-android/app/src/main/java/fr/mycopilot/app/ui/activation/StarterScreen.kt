package fr.mycopilot.app.ui.activation

import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.BlockReason
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.Remedy
import fr.mycopilot.app.data.db.StarterLogEntity
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.FirstSteps
import fr.mycopilot.app.domain.StarterAdvisor
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.DateButton
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TimeButton
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class Stage { DECIDER, RAISON, REMEDE }

private val COMPANIONS = listOf("Musique", "Podcast", "Boisson chaude", "Près d'une fenêtre", "En visio avec quelqu'un")

/**
 * Démarreur : « qu'est-ce qui bloque ? », puis un remède adapté et un contrat de quelques minutes.
 * Après trois reports, la tâche n'est plus relancée de la même façon : on décide autrement.
 */
@Composable
fun StarterScreen(nav: NavController, taskId: Long?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val open by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val logs by c.db.activation().observeStarterLogs().collectAsStateWithLifecycle(emptyList())
    val sessions by c.db.focus().observeRecent().collectAsStateWithLifecycle(emptyList())
    val tally = remember(logs, sessions) { StarterAdvisor.tally(logs, sessions.associateBy { it.id }) }

    var task by remember { mutableStateOf<TaskEntity?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(taskId) {
        task = taskId?.let { c.tasks.get(it) }?.takeIf { it.status.isOpen }
        loaded = true
    }
    LaunchedEffect(open, loaded) { if (loaded && task == null) task = open.firstOrNull { it.status != TaskStatus.EN_ATTENTE && it.parentId == null } }
    val t = task
    var stage by remember(t?.id) { mutableStateOf(if (StarterAdvisor.isStalled(t)) Stage.DECIDER else Stage.RAISON) }
    var reason by remember { mutableStateOf<BlockReason?>(null) }

    AppScreen("Démarreur", onBack = { if (stage == Stage.REMEDE) stage = Stage.RAISON else nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            if (t != null) {
                Text(t.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                if (open.size > 1 && stage != Stage.REMEDE) {
                    var picking by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { picking = true }) { Text("Choisir une autre tâche"); Icon(Icons.Default.ArrowDropDown, null) }
                        DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                            open.filter { it.parentId == null && it.id != t.id }.forEach { o ->
                                DropdownMenuItem(text = { Text(o.title) }, onClick = { picking = false; task = o; reason = null })
                            }
                        }
                    }
                }
            } else if (loaded) {
                EmptyHint("Aucune tâche ouverte : le démarreur fonctionne aussi pour une action libre.")
            }
            when (stage) {
                Stage.DECIDER -> if (t != null) DecideOtherwise(t, onTryAnyway = { stage = Stage.RAISON }, onCutUp = { reason = BlockReason.TROP_GROS; stage = Stage.REMEDE }, onDone = { nav.popBackStack() })
                Stage.RAISON -> {
                    Text("Qu'est-ce qui bloque ?", style = MaterialTheme.typography.titleLarge)
                    Text("Pas de bonne ou de mauvaise réponse : chaque blocage a son remède.", style = MaterialTheme.typography.bodySmall)
                    BlockReason.entries.forEach { r ->
                        val helped = StarterAdvisor.remediesFor(r).mapNotNull { rem -> tally[rem]?.let { "${rem.label.lowercase()} ${StarterAdvisor.tallyText(it)}" } }
                        Card(
                            Modifier.fillMaxWidth().clickable { reason = r; stage = Stage.REMEDE },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        ) {
                            Column(Modifier.padding(14.dp).heightIn(min = 32.dp)) {
                                Text(r.label, style = MaterialTheme.typography.titleMedium)
                                Text(r.hint, style = MaterialTheme.typography.bodySmall)
                                if (helped.isNotEmpty()) Text("Pour vous : " + helped.joinToString(" ; "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                Stage.REMEDE -> reason?.let { r ->
                    RemedyStep(t, r, onStarted = { nav.popBackStack(); nav.go("focus") }, onLeave = { msg -> toast(ctx, msg); nav.popBackStack() })
                }
            }
        }
    }
}

/** Après trois reports : découper, fixer un créneau précis, confier, ou lâcher sans culpabilité. */
@Composable
private fun DecideOtherwise(t: TaskEntity, onTryAnyway: () -> Unit, onCutUp: () -> Unit, onDone: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf<String?>(null) }
    var day by remember { mutableStateOf<Long?>(Dates.todayEpoch() + 1) }
    var time by remember { mutableStateOf<Int?>(10 * 60) }
    var who by remember { mutableStateOf("") }
    var confirmDrop by remember { mutableStateOf(false) }

    SectionCard("Reportée ${t.postponeCount} fois", container = MaterialTheme.colorScheme.tertiaryContainer) {
        Text("La relancer encore ne servirait à rien. Décidons autrement, sans culpabilité.")
    }
    OutlinedButton(onClick = onCutUp, modifier = Modifier.fillMaxWidth()) { Text("La découper en morceaux") }
    OutlinedButton(onClick = { choice = "creneau" }, modifier = Modifier.fillMaxWidth()) { Text("Lui donner un créneau précis") }
    if (choice == "creneau") SectionCard {
        DateButton("Jour", day) { day = it }
        TimeButton("Heure", time, clearable = false) { time = it }
        Text("Un rappel sera envoyé à cette heure-là.", style = MaterialTheme.typography.bodySmall)
        Button(enabled = day != null && time != null, onClick = {
            scope.launch(Dispatchers.Main) {
                c.tasks.save(t.copy(dueDate = day, dueTime = time, postponeCount = 0, priorityDay = null))
                c.db.history().insert(HistoryEntity(entityType = "task", entityId = t.id, text = "Créneau fixé après ${t.postponeCount} reports"))
                toast(ctx, "Créneau fixé : ${Dates.relativeDay(day!!)} à ${Dates.formatTime(time!!)}.")
                onDone()
            }
        }) { Text("Fixer ce créneau") }
    }
    OutlinedButton(onClick = { choice = "confier" }, modifier = Modifier.fillMaxWidth()) { Text("La confier à quelqu'un") }
    if (choice == "confier") SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(who, { who = it }, "À qui ?", Modifier.weight(1f))
            MicButton("À qui la confier ?") { who = it }
        }
        Text("La tâche passe « En attente » avec une relance dans trois jours.", style = MaterialTheme.typography.bodySmall)
        Button(enabled = who.isNotBlank(), onClick = {
            scope.launch(Dispatchers.Main) {
                c.tasks.save(t.copy(status = TaskStatus.EN_ATTENTE, waitingFor = who.trim(), followUpDate = Dates.todayEpoch() + 3, postponeCount = 0, priorityDay = null))
                toast(ctx, "Confiée à ${who.trim()} : relance dans trois jours.")
                onDone()
            }
        }) { Text("Confier") }
    }
    OutlinedButton(onClick = { confirmDrop = true }, modifier = Modifier.fillMaxWidth()) { Text("La lâcher, sans culpabilité") }
    TextButton(onClick = onTryAnyway, modifier = Modifier.fillMaxWidth()) { Text("Essayer quand même") }

    if (confirmDrop) ConfirmDialog(
        "Lâcher cette tâche ?",
        "Lâcher une tâche est une décision, pas un échec. Elle reste dans l'historique et vous pourrez la rouvrir.",
        "La lâcher",
        onConfirm = {
            scope.launch(Dispatchers.Main) {
                c.tasks.setStatus(t, TaskStatus.ANNULEE, offerUndo = true)
                c.db.history().insert(HistoryEntity(entityType = "task", entityId = t.id, text = "Lâchée consciemment après ${t.postponeCount} reports"))
                toast(ctx, "C'est décidé. Une chose de moins à porter.")
                onDone()
            }
        },
        onDismiss = { confirmDrop = false },
    )
}

@Composable
private fun RemedyStep(t: TaskEntity?, reason: BlockReason, onStarted: () -> Unit, onLeave: (String) -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val remedies = StarterAdvisor.remediesFor(reason)
    var remedy by remember(reason) { mutableStateOf(remedies.first()) }
    var minutes by remember(remedy) { mutableIntStateOf(StarterAdvisor.defaultMinutes(remedy)) }
    val title = t?.title ?: ""
    var freeGoal by remember { mutableStateOf("") }
    var firstStep by remember(t?.id) { mutableStateOf(t?.firstStep?.takeIf { it.isNotBlank() } ?: FirstSteps.suggest(title.ifBlank { "action" })) }
    val pieces = remember(t?.id) { mutableStateListOf("", "", "") }
    var companion by remember { mutableStateOf<String?>(null) }
    var enough by remember { mutableStateOf("") }
    var laterTime by remember { mutableStateOf<Int?>(null) }
    var pleasure by remember { mutableStateOf<Int?>(null) }
    var effort by remember { mutableStateOf<Int?>(null) }

    Text(reason.label, style = MaterialTheme.typography.titleLarge)
    if (remedies.size > 1) ChoiceChips(remedies, remedy, { it.label }) { it?.let { r -> remedy = r } }
    SectionCard(remedy.label) {
        Text(StarterAdvisor.explain(remedy))
        when (remedy) {
            Remedy.PREMIER_GESTE -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(firstStep, { firstStep = it }, "Le tout premier geste", Modifier.weight(1f))
                    MicButton("Quel est le premier geste ?") { firstStep = it }
                }
                FirstSteps.graded(title.ifBlank { "action" }).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            Remedy.DECOUPER -> {
                pieces.indices.forEach { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(pieces[i], { pieces[i] = it }, "Morceau ${i + 1}" + if (i == 0) " (pour maintenant)" else "", Modifier.weight(1f))
                        MicButton("Morceau ${i + 1}") { pieces[i] = it }
                    }
                }
                if (title.isNotBlank()) TextButton(onClick = {
                    FirstSteps.subtasks(title).take(3).forEachIndexed { i, s -> if (pieces[i].isBlank()) pieces[i] = s }
                }) { Text("Proposer des morceaux") }
            }
            Remedy.PLAISIR_ASSOCIE -> ChoiceChips(COMPANIONS, companion, { it }, allowDeselect = true) { companion = it }
            Remedy.DEFI_CHRONO -> Text("Votre pari : en combien de minutes ? Choisissez ci-dessous, puis battez le chrono.", style = MaterialTheme.typography.bodySmall)
            Remedy.BROUILLON -> Row(verticalAlignment = Alignment.CenterVertically) {
                Field(enough, { enough = it }, "« Suffisant », c'est quand…", Modifier.weight(1f))
                MicButton("Suffisant, c'est quand ?") { enough = it }
            }
            Remedy.DEUX_MINUTES -> if (t != null) {
                Text("Ou bien, sans culpabilité :", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { scope.launch(Dispatchers.Main) { c.tasks.postpone(t); onLeave("Reportée à demain. Reposez-vous.") } }) { Text("Demain") }
                    TimeButton("Plus tard", laterTime, Modifier.weight(1f), clearable = false) { m ->
                        laterTime = m
                        scope.launch(Dispatchers.Main) {
                            c.tasks.save(t.copy(dueDate = Dates.todayEpoch(), dueTime = m))
                            onLeave("Rappel à ${Dates.formatTime(m!!)}.")
                        }
                    }
                }
            }
            Remedy.PARI -> {
                PleasureScore("Plaisir attendu", pleasure) { pleasure = it }
                EffortScore("Effort attendu", effort) { effort = it }
            }
            Remedy.CINQ_MINUTES -> Unit
        }
    }
    if (t == null) Row(verticalAlignment = Alignment.CenterVertically) {
        Field(freeGoal, { freeGoal = it }, "Sur quoi ? (facultatif)", Modifier.weight(1f))
        MicButton { freeGoal = it }
    }

    SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Text("Je fais juste $minutes minutes.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text("J'ai le droit d'arrêter ensuite.")
        ChoiceChips(listOf(2, 5, 10, 15, 25), minutes, { "$it min" }) { it?.let { m -> minutes = m } }
        Button(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), onClick = {
            scope.launch(Dispatchers.Main) {
                var goal = when {
                    t == null -> freeGoal.ifBlank { "Micro-action" }
                    remedy == Remedy.DECOUPER -> pieces.firstOrNull { it.isNotBlank() } ?: title
                    remedy == Remedy.PREMIER_GESTE && firstStep.isNotBlank() -> "${title} : ${firstStep.trim()}"
                    remedy == Remedy.DEFI_CHRONO -> "Défi : $title en $minutes min"
                    remedy == Remedy.BROUILLON -> "Brouillon : $title"
                    else -> title
                }
                companion?.let { goal += " (avec ${it.lowercase()})" }
                if (t != null) {
                    when (remedy) {
                        Remedy.PREMIER_GESTE -> if (firstStep.isNotBlank() && firstStep != t.firstStep) c.tasks.save(t.copy(firstStep = firstStep.trim()))
                        Remedy.DECOUPER -> pieces.filter { it.isNotBlank() }.forEach { p ->
                            c.tasks.save(TaskEntity(title = p.trim(), parentId = t.id, space = t.space, projectId = t.projectId))
                        }
                        Remedy.BROUILLON -> if (enough.isNotBlank()) c.tasks.save(t.copy(description = (t.description + "\nSuffisant : " + enough.trim()).trim()))
                        else -> Unit
                    }
                    if (pleasure != null || effort != null) c.activation.bet(t.title, pleasure, effort, minutes, taskId = t.id)
                }
                val logId = c.activation.logStarter(StarterLogEntity(taskId = t?.id, reason = reason, remedy = remedy, minutes = minutes))
                val error = if (t != null) {
                    c.tasks.get(t.id)?.let { fresh -> c.activation.startTask(fresh, minutes, goal) { sid -> c.db.activation().linkSession(logId, sid) } }
                } else {
                    c.activation.startTimer(goal, minutes) { sid -> c.db.activation().linkSession(logId, sid) }; null
                }
                error?.let { toast(ctx, it) }
                onStarted()
            }
        }) { Text("C'est parti") }
    }
}
