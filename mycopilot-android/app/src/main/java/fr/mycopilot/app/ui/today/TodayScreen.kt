package fr.mycopilot.app.ui.today

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.data.db.DayStateEntity
import fr.mycopilot.app.data.db.SupportMode
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Busy
import fr.mycopilot.app.domain.BusyKind
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.domain.DayPlan
import fr.mycopilot.app.domain.EnergyLevel
import fr.mycopilot.app.domain.StartPlan
import fr.mycopilot.app.domain.PlanTask
import fr.mycopilot.app.domain.Planner
import fr.mycopilot.app.domain.PlannerParams
import fr.mycopilot.app.domain.SlotKind
import fr.mycopilot.app.domain.SupportModeAdvisor
import fr.mycopilot.app.focus.FocusMachine
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.activation.PendingExperiencesCard
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.ui.inbox.CaptureDialog
import kotlinx.coroutines.launch

/** DASH-01 : comment se déroule ma journée, quelle est la prochaine action utile, qu'est-ce qui attend ma décision ? */
@Composable
fun TodayScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val today = Dates.today()
    val todayEpoch = today.toEpochDay()
    val dayStart = Dates.startOfDay(today)

    val dayState by c.db.checkIns().observeDay(todayEpoch).collectAsStateWithLifecycle(null)
    val latestCheckIn by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    val tasks by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val events by c.db.events().observeBetween(dayStart, dayStart + 86_400_000L).collectAsStateWithLifecycle(emptyList())
    val upcoming by c.db.events().observeUpcoming(System.currentTimeMillis(), 1).collectAsStateWithLifecycle(emptyList())
    // Agendas du téléphone (lecture seule) : aujourd'hui pour le plan, sept jours pour le prochain rendez-vous.
    val deviceWeek by remember(todayEpoch) { c.deviceCalendar.observe(dayStart, dayStart + 7 * 86_400_000L) }.collectAsStateWithLifecycle(emptyList())
    val doneToday by c.db.tasks().observeCompletedBetween(dayStart, dayStart + 86_400_000L).collectAsStateWithLifecycle(emptyList())
    val blockers by c.db.projects().observeOpenBlockers().collectAsStateWithLifecycle(emptyList())
    val pendingDecisions by c.db.projects().observePendingDecisions().collectAsStateWithLifecycle(emptyList())
    val focus by c.focus.state.collectAsStateWithLifecycle()

    val context = dayState?.context ?: DayDefaults.contextFor(today, settings.week)
    val todayCheckIn = latestCheckIn?.takeIf { Dates.epochDayOf(it.at) == todayEpoch }
    val advice = SupportModeAdvisor.advise(todayCheckIn, settings.fatigueThreshold)
    val support = dayState?.support ?: advice.mode
    val minimum = dayState?.minimumMode == true
    val light = minimum || context == DayContext.ALLEGEE || support == SupportMode.PRESERVATION
    val maxPriorities = if (light) minOf(1, support.maxPriorities).coerceAtLeast(if (support == SupportMode.PAUSE) 0 else 1) else support.maxPriorities

    val priorities = tasks.filter { it.priorityDay == todayEpoch }.take(maxOf(maxPriorities, 1))
    val due = tasks.filter { it.priorityDay != todayEpoch && it.dueDate != null && it.dueDate <= todayEpoch && it.status != TaskStatus.EN_ATTENTE }
    val followUps = tasks.filter { it.followUpDate != null && it.followUpDate <= todayEpoch && !it.followUpSuspended }
    val blockerFollowUps = blockers.filter { (it.followUpDate ?: Long.MAX_VALUE) <= todayEpoch }

    var showCapture by remember { mutableStateOf(false) }
    val energy = EnergyLevel.from(todayCheckIn)
    // Priorités du jour exclues : leur point de reprise est déjà affiché dans la liste des priorités.
    val resumable = tasks.filter { it.resumeNote.isNotBlank() && it.status != TaskStatus.EN_ATTENTE && it.priorityDay != todayEpoch }
        .sortedByDescending { it.resumeAt ?: 0 }.take(3)

    /** Commencer en un geste : minuteur court lié à la tâche et ouverture de son kit. */
    fun start(t: TaskEntity) = scope.launch(kotlinx.coroutines.Dispatchers.Main) {
        c.activation.startTask(t, StartPlan.minutesFor(t, energy))?.let { toast(ctx, it) }
        nav.go("focus")
    }
    fun stuck(t: TaskEntity?) = nav.go("starter?taskId=${t?.id ?: 0}")
    var plan by remember { mutableStateOf<DayPlan?>(null) }
    var showClose by remember { mutableStateOf(false) }
    val worries by c.db.selfControl().observePendingCount(fr.mycopilot.app.domain.BrainDump.SOUCI_CONTEXT).collectAsStateWithLifecycle(0)
    val closeRequest by c.closeDayRequest.collectAsStateWithLifecycle()
    LaunchedEffect(closeRequest) {
        if (closeRequest) { showClose = true; c.closeDayRequest.value = false }
    }

    fun saveDay(transform: (DayStateEntity) -> DayStateEntity) = scope.launch {
        val current = c.db.checkIns().day(todayEpoch) ?: DayStateEntity(todayEpoch, context)
        c.db.checkIns().upsertDay(transform(current))
    }

    fun buildPlan(): DayPlan {
        val localUids = events.mapNotNull { it.uid }.toSet()
        val busy = events.map {
            val s = if (Dates.epochDayOf(it.start) < todayEpoch) 0 else Dates.minutesOfDay(it.start)
            val e = if (Dates.epochDayOf(it.end) > todayEpoch) 24 * 60 else Dates.minutesOfDay(it.end)
            Busy(it.title, s, e)
        }.toMutableList()
        busy += deviceWeek.filter { it.uid == null || it.uid !in localUids }.mapNotNull { it.busyOn(todayEpoch) }
        if (context == DayContext.TELETRAVAIL || context == DayContext.SUR_SITE) busy += Busy("Pause déjeuner", 12 * 60, 13 * 60, BusyKind.PROTEGE)
        if (context == DayContext.SUR_SITE) {
            busy += Busy("Trajet (indicatif)", settings.dayStartMin, settings.dayStartMin + 20, BusyKind.TRAJET)
            busy += Busy("Trajet retour (indicatif)", settings.dayEndMin - 20, settings.dayEndMin, BusyKind.TRAJET)
        }
        val planTasks = tasks.filter { it.status != TaskStatus.EN_ATTENTE }.map {
            PlanTask(it.id, it.title, it.estimateMin, it.priority, it.dueDate, it.energy, it.priorityDay == todayEpoch, it.postponeCount)
        }
        return Planner.plan(
            planTasks, busy,
            PlannerParams(settings.dayStartMin, settings.dayEndMin, maxPriorities = maxPriorities, lightMode = light),
            todayEpoch, Dates.nowMinutes(),
        )
    }

    AppScreen(
        title = "Aujourd'hui",
        actions = {
            IconButton(onClick = { nav.go("search") }) { Icon(Icons.Default.Search, "Rechercher") }
            IconButton(onClick = { nav.go("assistant?voice=true") }) { Icon(Icons.Default.Mic, "Assistant vocal") }
            IconButton(onClick = { nav.go("settings") }) { Icon(Icons.Default.Settings, "Paramètres") }
        },
        fab = {
            ExtendedFloatingActionButton(onClick = { showCapture = true }, icon = { Icon(Icons.Default.AddTask, null) }, text = { Text("Capturer") })
        },
    ) { padding ->
        ScrollColumn(padding) {
            Text(Dates.formatLongDay(today), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            ChoiceChips(DayContext.entries, context, { it.label }) { sel -> sel?.let { saveDay { d -> d.copy(context = it) } } }
            LabeledSwitch("Mode minimum", minimum, "Obligations essentielles, repos et une action courte choisie.") { on ->
                saveDay { it.copy(minimumMode = on) }
            }
            FilledTonalButton(onClick = { nav.go("braindump") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Psychology, null); Text("  Vider ma tête")
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { nav.go("fog") }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Default.FilterCenterFocus, null); Text(" Une chose à la fois", textAlign = TextAlign.Center)
                }
                OutlinedButton(onClick = { nav.go("menu") }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Default.Restaurant, null); Text(" Menu d'activités", textAlign = TextAlign.Center)
                }
            }
            if (settings.fogSuggest && !settings.fogMode && EnergyLevel.foggy(todayCheckIn)) {
                SectionCard("Tête dans le brouillard ?", container = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text("Concentration basse au check-in : laissez l'application choisir pour vous, une seule chose à la fois.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { nav.go("fog") }) { Text("Une chose à la fois") }
                        TextButton(onClick = { c.settings.update { it.copy(fogMode = true) }; nav.go("fog") }) { Text("Toute la journée") }
                    }
                }
            }
            if (minimum) {
                LabeledSwitch("Suspendre les rappels non urgents aujourd'hui", settings.isPaused()) { on ->
                    c.settings.update { it.copy(pauseUntil = if (on) Dates.startOfDay(today.plusDays(1)) else 0) }
                }
            }

            focus?.takeIf { !it.finished }?.let { f ->
                SectionCard("Focus en cours", modifier = Modifier.clickable { nav.go("focus") }) {
                    Text("${f.phase.label} · ${f.goal} · ${Dates.formatTimecode(FocusMachine.remaining(f, System.currentTimeMillis()))} restantes")
                }
            }

            // NeuroCompass : état du jour et mode d'accompagnement (DASH-03, NC-04/05/06)
            SectionCard("État du jour", trailing = { TextButton(onClick = { nav.go("checkin") }) { Text(if (todayCheckIn == null) "Check-in" else "Mettre à jour") } }) {
                if (todayCheckIn == null) EmptyHint("Bilan facultatif en quelques secondes : énergie, concentration, humeur, sommeil.")
                else Text(
                    listOfNotNull(
                        todayCheckIn.energy?.let { "Énergie $it" }, todayCheckIn.fatigue?.let { "Fatigue $it" },
                        todayCheckIn.concentration?.let { "Concentration $it" }, todayCheckIn.mood?.let { "Humeur $it" },
                        todayCheckIn.sleepQuality?.let { "Sommeil $it" },
                    ).joinToString(" · ").ifBlank { "Check-in enregistré" },
                )
                Text("Proposition : ${advice.mode.label}. ${advice.reason}", style = MaterialTheme.typography.bodySmall)
                ChoiceChips(SupportMode.entries, support, { it.label }) { sel -> sel?.let { saveDay { d -> d.copy(support = it) } } }
                Text(support.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (support == SupportMode.PAUSE) {
                    OutlinedButton(onClick = { nav.go("help") }) { Text("Besoin d'aide maintenant") }
                }
            }

            PendingExperiencesCard(compact = true)

            if (support != SupportMode.PAUSE) {
                if (resumable.isNotEmpty()) SectionCard("Où en étiez-vous ?") {
                    resumable.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { nav.go("task/${t.id}") }) {
                                Text(t.title, fontWeight = FontWeight.Medium)
                                Text("↪ ${t.resumeNote}", style = MaterialTheme.typography.bodySmall)
                                t.resumeAt?.let { Text("noté ${Dates.relativeDay(Dates.epochDayOf(it)).lowercase()} à ${Dates.formatClock(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            IconButton(onClick = { start(t) }) { Icon(Icons.Default.PlayArrow, "Reprendre ${t.title}") }
                        }
                    }
                }

                // Prochain rendez-vous
                val next = upcoming.firstOrNull()
                val nowMs = System.currentTimeMillis()
                val nextDevice = deviceWeek.firstOrNull { !it.allDay && it.start > nowMs && it.uid?.let { u -> u == next?.uid } != true }
                SectionCard("Prochain rendez-vous", trailing = { TextButton(onClick = { nav.go("agenda") }) { Text("Agenda") } }) {
                    if (nextDevice != null && (next == null || nextDevice.start < next.start)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Event, null)
                            Text("  ${Dates.relativeDay(Dates.epochDayOf(nextDevice.start))} ${Dates.formatClock(nextDevice.start)} · ${nextDevice.title}", fontWeight = FontWeight.Medium)
                        }
                        Text(listOf(nextDevice.location, nextDevice.calendarName).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    } else if (next == null) EmptyHint("Aucun rendez-vous à venir.")
                    else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Event, null)
                            Text("  ${Dates.relativeDay(Dates.epochDayOf(next.start))} ${Dates.formatClock(next.start)} · ${next.title}", fontWeight = FontWeight.Medium)
                        }
                        if (next.location.isNotBlank()) Text(next.location, style = MaterialTheme.typography.bodySmall)
                        if (next.communicationIntent.isNotBlank()) Pill("Intention : ${next.communicationIntent}")
                    }
                }

                // Priorités (3 au plus, moins en mode allégé)
                SectionCard(
                    "Priorités (${priorities.size}/${maxOf(maxPriorities, 1)})",
                    trailing = { TextButton(onClick = { plan = buildPlan() }) { Text("Proposer un plan") } },
                ) {
                    if (priorities.isEmpty()) EmptyHint("Aucune priorité choisie. « Proposer un plan » construit une proposition à partir de l'agenda et des échéances.")
                    priorities.forEach { t -> TaskLine(t, nav, onDone = { scope.launch { c.tasks.setStatus(t, TaskStatus.TERMINEE, offerUndo = true) } }, onStuck = { stuck(t) }, onStart = { start(t) }) }
                    FilledTonalButton(onClick = { stuck(priorities.firstOrNull() ?: due.firstOrNull() ?: tasks.firstOrNull()) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Block, null); Text("  Je suis bloqué")
                    }
                }

                if (!minimum) {
                    if (due.isNotEmpty()) SectionCard("Échéances du jour et en retard") {
                        due.take(8).forEach { t ->
                            TaskLine(t, nav, onDone = { scope.launch { c.tasks.setStatus(t, TaskStatus.TERMINEE, offerUndo = true) } }, onStuck = { stuck(t) }, onStart = { start(t) })
                            Row {
                                if (t.postponeCount >= 3) TextButton(onClick = { stuck(t) }) { Text("Reportée ${t.postponeCount} fois : décider") }
                                else TextButton(onClick = { scope.launch { c.tasks.postpone(t) } }) { Text("Reporter à demain") }
                                if (priorities.size < maxPriorities) TextButton(onClick = { scope.launch { c.tasks.save(t.copy(priorityDay = todayEpoch), offerUndo = true) } }) { Text("Prioriser") }
                            }
                        }
                    }
                    if (followUps.isNotEmpty() || blockerFollowUps.isNotEmpty() || pendingDecisions.isNotEmpty()) SectionCard("En attente d'une décision ou d'une relance") {
                        followUps.forEach { t ->
                            Text("Relance : ${t.title}" + (t.waitingFor.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""), modifier = Modifier.clickable { nav.go("task/${t.id}") })
                        }
                        blockerFollowUps.forEach { b -> Text("Blocage à relancer : ${b.description}", modifier = Modifier.clickable { nav.go("project/${b.projectId}") }) }
                        pendingDecisions.take(3).forEach { d -> Text("Décision proposée : ${d.subject}", modifier = Modifier.clickable { nav.go("project/${d.projectId}") }) }
                    }
                }

                SectionCard("Bilan du soir") {
                    Text("${doneToday.size} terminée(s) aujourd'hui · ${tasks.count { it.priorityDay == todayEpoch }} priorité(s) restante(s)")
                    if (dayState?.closed == true) {
                        Pill("Journée close")
                        dayState?.firstStepTomorrow?.takeIf { it.isNotBlank() }?.let { Text("Premier pas de demain : $it") }
                    } else {
                        if (worries > 0) Text(
                            (if (worries == 1) "1 souci posé" else "$worries soucis posés") + " · moment soucis à ${Dates.formatTime(settings.worryMin)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clickable { nav.go("worries") },
                        )
                        Text("Videz votre tête avant de clore : ce qui est écrit n'a plus besoin d'être retenu.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { nav.go("braindump") }) { Icon(Icons.Default.Psychology, null); Text("  Vider ma tête") }
                            OutlinedButton(onClick = { showClose = true }) { Text("Clore la journée") }
                        }
                    }
                }
            }
            Text(" ", modifier = Modifier.padding(bottom = 64.dp))
        }
    }

    if (showCapture) CaptureDialog(onDismiss = { showCapture = false })

    plan?.let { p ->
        PlanDialog(p, onDismiss = { plan = null }) {
            scope.launch {
                val previous = tasks.filter { it.priorityDay == todayEpoch || it.plannedStart != null }
                p.priorities.forEach { pt -> c.db.tasks().get(pt.id)?.let { c.db.tasks().upsert(it.copy(priorityDay = todayEpoch)) } }
                p.slots.filter { it.kind == SlotKind.TACHE }.forEach { s ->
                    c.db.tasks().get(s.taskId!!)?.let { c.db.tasks().upsert(it.copy(plannedStart = Dates.at(today, s.startMin))) }
                }
                // Retour au plan précédent possible (règles de planification).
                c.undo.offer("Plan accepté") {
                    p.priorities.forEach { pt -> c.db.tasks().get(pt.id)?.let { c.db.tasks().upsert(it.copy(priorityDay = null, plannedStart = null)) } }
                    previous.forEach { c.db.tasks().upsert(it) }
                }
            }
            plan = null
        }
    }

    if (showClose) CloseDayDialog(doneToday.map { it.title }, tasks.count { it.priorityDay == todayEpoch }, onDismiss = { showClose = false }) { firstStep ->
        saveDay { it.copy(closed = true, firstStepTomorrow = firstStep) }
        if (firstStep.isNotBlank()) scope.launch {
            c.tasks.save(TaskEntity(title = firstStep, dueDate = todayEpoch + 1, priorityDay = todayEpoch + 1, firstStep = firstStep))
        }
        showClose = false
    }
}

@Composable
fun TaskLine(t: TaskEntity, nav: NavController, onDone: () -> Unit, onStuck: (() -> Unit)? = null, onStart: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = t.status == TaskStatus.TERMINEE, onCheckedChange = { if (it) onDone() })
        Column(Modifier.weight(1f).clickable { nav.go("task/${t.id}") }) {
            Text(t.title, fontWeight = FontWeight.Medium)
            val meta = listOfNotNull(
                t.dueDate?.let { Dates.relativeDay(it) + (t.dueTime?.let { m -> " ${Dates.formatTime(m)}" } ?: "") },
                t.estimateMin?.let { "$it min" },
                t.plannedStart?.let { "prévu ${Dates.formatClock(it)}" },
                t.status.takeIf { it != TaskStatus.A_FAIRE }?.label,
            ).joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.resumeNote.isNotBlank() && t.status.isOpen) Text("↪ ${t.resumeNote}", style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
        if (t.priority.weight >= 2) Icon(Icons.Default.Star, "Priorité ${t.priority.label}", tint = MaterialTheme.colorScheme.tertiary)
        if (onStart != null && t.status.isOpen) IconButton(onClick = onStart) { Icon(Icons.Default.PlayArrow, "Commencer ${t.title}") }
        if (onStuck != null) IconButton(onClick = onStuck) { Icon(Icons.Default.Timer, "Démarreur : je bloque sur ${t.title}") }
    }
}

@Composable
private fun PlanDialog(p: DayPlan, onDismiss: () -> Unit, onAccept: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Proposition de plan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Durée des tâches : ${Dates.formatDuration(p.plannedTaskMinutes * 60L)} · marges de ${p.marginMin} min préservées", style = MaterialTheme.typography.bodySmall)
                if (p.slots.isEmpty()) EmptyHint("Rien à planifier : profitez des marges.")
                p.slots.forEach { s ->
                    Row {
                        Text("${Dates.formatTime(s.startMin)}–${Dates.formatTime(s.endMin)}  ", style = MaterialTheme.typography.labelLarge)
                        Text((if (s.kind == SlotKind.FIXE) "▣ " else "☐ ") + s.title, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (p.priorities.isNotEmpty()) Text("Priorités : " + p.priorities.joinToString(", ") { it.title }, fontWeight = FontWeight.Medium)
                if (p.unscheduled.isNotEmpty()) Text("Non placées (reportables) : ${p.unscheduled.size}", style = MaterialTheme.typography.bodySmall)
                Row { Icon(Icons.Default.Warning, null, Modifier.padding(end = 4.dp)); Text("Un plan non accepté reste une proposition. Aucun événement fixe n'est modifié.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { Button(onClick = onAccept) { Text("Accepter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

/** DASH-06 : fermer la journée sans tout terminer. */
@Composable
private fun CloseDayDialog(done: List<String>, remaining: Int, onDismiss: () -> Unit, onClose: (String) -> Unit) {
    var firstStep by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clore la journée") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (done.isEmpty()) "Aucune tâche cochée : ce n'est pas un échec." else "Fait : " + done.joinToString(", "))
                Text("Reste : $remaining priorité(s), qui restent disponibles sans dette ni retard.")
                fr.mycopilot.app.ui.components.Field(firstStep, { firstStep = it }, "Premier pas de demain (facultatif)")
            }
        },
        confirmButton = { Button(onClick = { onClose(firstStep.trim()) }) { Text("Clore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
