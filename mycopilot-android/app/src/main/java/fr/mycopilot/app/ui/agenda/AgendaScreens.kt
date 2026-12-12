package fr.mycopilot.app.ui.agenda

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.EventEntity
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.Ics
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** SERV-05 : agenda local, import/export ICS manuel. */
@Composable
fun AgendaScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var start by rememberSaveable { mutableLongStateOf(Dates.todayEpoch()) }
    val from = Dates.at(LocalDate.ofEpochDay(start), 0)
    val to = Dates.at(LocalDate.ofEpochDay(start + 7), 0)
    val events by remember(start) { c.db.events().observeBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val tasks by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val device by remember(start) { c.deviceCalendar.observe(from, to) }.collectAsStateWithLifecycle(emptyList())
    val settings by c.settings.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    val parsed = Ics.parse(text)
                    val existing = c.db.events().all().mapNotNull { it.uid }.toSet()
                    var added = 0
                    parsed.filter { it.uid !in existing }.forEach { e ->
                        val id = c.db.events().upsert(EventEntity(title = e.title, start = e.start, end = e.end, location = e.location, notes = e.description, uid = e.uid, reminderMin = null))
                        added++
                        c.db.history().insert(HistoryEntity(entityType = "event", entityId = id, text = "Importé depuis un fichier ICS", automatic = true))
                    }
                    added to parsed.size - added
                }
            }
            result.onSuccess { (added, skipped) -> toast(ctx, "$added événement(s) importé(s)" + if (skipped > 0) ", $skipped déjà présent(s)" else "") }
                .onFailure { toast(ctx, "Fichier ICS illisible") }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val all = c.db.events().all().filter { !it.space.sensitive }
                    val ics = Ics.export(all.map { Ics.IcsEvent(it.uid ?: "mycopilot-${it.id}", it.title, it.start, it.end, it.location, it.notes) })
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(ics.toByteArray()) }
                }.isSuccess
            }
            toast(ctx, if (ok) "Agenda exporté (espaces sensibles exclus)" else "Export impossible")
        }
    }

    AppScreen("Agenda", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Plus") }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Importer un fichier ICS") }, onClick = { menu = false; importer.launch(arrayOf("text/calendar", "text/*", "application/octet-stream")) })
            DropdownMenuItem(text = { Text("Exporter au format ICS") }, onClick = { menu = false; exporter.launch("mycopilot-agenda.ics") })
            DropdownMenuItem(text = { Text("Agendas du téléphone (Google, Outlook…)") }, onClick = { menu = false; nav.go("deviceCalendars") })
        }
    }, fab = {
        ExtendedFloatingActionButton(onClick = { nav.go("event/0?day=$start") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Événement") })
    }) { padding ->
        ScrollColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { start -= 7 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Semaine précédente") }
                Text("Du ${Dates.formatDay(start)} au ${Dates.formatDay(start + 6)}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { start = Dates.todayEpoch() }) { Text("Aujourd'hui") }
                IconButton(onClick = { start += 7 }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Semaine suivante") }
            }
            if (!settings.deviceCalendarEnabled) {
                TextButton(onClick = { nav.go("deviceCalendars") }) { Text("Afficher aussi vos agendas Google, Outlook… (lecture seule)") }
            }
            val localUids = events.mapNotNull { it.uid }.toSet()
            val deviceShown = device.filter { it.uid == null || it.uid !in localUids }
            (0 until 7).forEach { offset ->
                val day = start + offset
                val dayStart = Dates.at(LocalDate.ofEpochDay(day), 0)
                val dayEnd = Dates.at(LocalDate.ofEpochDay(day + 1), 0)
                val dayEvents = events.filter { it.start < dayEnd && it.end >= dayStart }
                val dayTasks = tasks.filter { it.dueDate == day }
                val dayDevice = deviceShown.filter { it.occursOn(day) }
                SectionCard(Dates.formatLongDay(LocalDate.ofEpochDay(day)), trailing = {
                    IconButton(onClick = { nav.go("event/0?day=$day") }) { Icon(Icons.Default.Add, "Ajouter") }
                }) {
                    if (dayEvents.isEmpty() && dayTasks.isEmpty() && dayDevice.isEmpty()) EmptyHint("Libre")
                    dayDevice.forEach { e ->
                        Row(
                            Modifier.fillMaxWidth().clickable { runCatching { ctx.startActivity(c.deviceCalendar.viewIntent(e)) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (e.allDay) "Journée" else "${Dates.formatClock(e.start)}–${Dates.formatClock(e.end)}",
                                Modifier.width(110.dp), style = MaterialTheme.typography.labelLarge,
                            )
                            Box(Modifier.size(8.dp).background(androidx.compose.ui.graphics.Color(e.color or 0xFF000000.toInt()), androidx.compose.foundation.shape.CircleShape))
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(e.title)
                                Text(listOf(e.location, e.calendarName).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    dayEvents.forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { nav.go("event/${e.id}") }) {
                            Text("${Dates.formatClock(e.start)}–${Dates.formatClock(e.end)}", Modifier.width(110.dp), style = MaterialTheme.typography.labelLarge)
                            Column(Modifier.weight(1f)) {
                                Text(if (e.space.sensitive && c.settings.value.lockSensitive) "Rendez-vous privé" else e.title)
                                if (e.location.isNotBlank()) Text(e.location, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    dayTasks.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { nav.go("task/${t.id}") }) {
                            Text(t.dueTime?.let { Dates.formatTime(it) } ?: "Tâche", Modifier.width(110.dp), style = MaterialTheme.typography.labelLarge)
                            Text(t.title, Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
fun EventEditScreen(nav: NavController, id: Long, day: Long?, initialTitle: String? = null, initialMin: Int? = null) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val projects by c.db.projects().observe(false).collectAsStateWithLifecycle(emptyList())
    var e by remember { mutableStateOf<EventEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        e = if (id != 0L) c.db.events().get(id) else {
            val d = LocalDate.ofEpochDay(day ?: Dates.todayEpoch())
            val startMin = initialMin ?: ((Dates.nowMinutes() / 30 + 1) * 30).coerceIn(8 * 60, 20 * 60)
            EventEntity(title = initialTitle ?: "", start = Dates.at(d, startMin), end = Dates.at(d, startMin + 60), uid = UUID.randomUUID().toString())
        }
    }
    AppScreen(if (id == 0L) "Nouvel événement" else "Événement", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Annuler l'événement") }
    }) { padding ->
        val cur = e ?: return@AppScreen
        val startDay = Dates.epochDayOf(cur.start)
        val startMin = Dates.minutesOfDay(cur.start)
        val endMin = Dates.minutesOfDay(cur.end)
        ScrollColumn(padding) {
            Field(cur.title, { e = cur.copy(title = it) }, "Titre")
            DateButton("Jour", startDay) { d ->
                d?.let { val len = cur.end - cur.start; val s = Dates.at(LocalDate.ofEpochDay(it), startMin); e = cur.copy(start = s, end = s + len) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeButton("Début", startMin, Modifier.weight(1f)) { m ->
                    m?.let { val len = cur.end - cur.start; val s = Dates.at(LocalDate.ofEpochDay(startDay), it); e = cur.copy(start = s, end = s + len) }
                }
                TimeButton("Fin", endMin, Modifier.weight(1f)) { m ->
                    m?.let { var end = Dates.at(LocalDate.ofEpochDay(startDay), it); if (end <= cur.start) end += 86_400_000L; e = cur.copy(end = end) }
                }
            }
            Field(cur.location, { e = cur.copy(location = it) }, "Lieu")
            Field(cur.notes, { e = cur.copy(notes = it) }, "Notes", singleLine = false)
            Field(cur.communicationIntent, { e = cur.copy(communicationIntent = it) }, "Intention de communication (facultatif)")
            Text("Rappel", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(listOf(0, 5, 10, 15, 30, 60, 1440), cur.reminderMin, { if (it == 1440) "La veille" else if (it == 0) "À l'heure" else "$it min avant" }, allowDeselect = true) { e = cur.copy(reminderMin = it) }
            Text("Espace", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(Space.entries, cur.space, { it.label }) { it?.let { s -> e = cur.copy(space = s) } }
            Dropdown("Projet", projects, projects.firstOrNull { it.id == cur.projectId }, { it.name }, noneLabel = "Aucun") { e = cur.copy(projectId = it?.id) }
            LabeledSwitch("Horaire fixe", cur.fixed, "Non déplaçable par la proposition de plan.") { e = cur.copy(fixed = it) }
            Button(enabled = cur.title.isNotBlank() && cur.end > cur.start, onClick = {
                scope.launch {
                    val newId = c.db.events().upsert(cur).let { if (it <= 0) cur.id else it }
                    c.reminders.scheduleEvent(cur.copy(id = newId))
                    c.db.history().insert(HistoryEntity(entityType = "event", entityId = newId, text = if (id == 0L) "Événement créé" else "Événement modifié"))
                    nav.popBackStack()
                }
            }) { Text("Enregistrer") }
        }
        if (confirmDelete) ConfirmDialog("Annuler cet événement ?", "Il sera supprimé de l'agenda local.", "Supprimer", onConfirm = {
            scope.launch {
                c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.EVENT, cur.id)
                c.db.events().delete(cur)
                nav.popBackStack()
                c.undo.offer("Événement supprimé") { c.db.events().upsert(cur); c.reminders.scheduleEvent(cur) }
            }
        }, onDismiss = { confirmDelete = false })
    }
}
