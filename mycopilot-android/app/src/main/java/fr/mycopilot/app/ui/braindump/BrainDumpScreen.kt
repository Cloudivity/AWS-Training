package fr.mycopilot.app.ui.braindump

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.data.db.CaptureEntity
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.EventEntity
import fr.mycopilot.app.data.db.HomeListEntity
import fr.mycopilot.app.data.db.JournalEntity
import fr.mycopilot.app.data.db.JournalKind
import fr.mycopilot.app.data.db.ListItemEntity
import fr.mycopilot.app.data.db.ListKind
import fr.mycopilot.app.data.db.NoteEntity
import fr.mycopilot.app.data.db.NoteKind
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DumpKind
import fr.mycopilot.app.domain.DumpSuggestion
import fr.mycopilot.app.domain.FrenchText
import fr.mycopilot.app.domain.ParserContext
import fr.mycopilot.app.domain.TaskProposal
import fr.mycopilot.app.domain.VoiceCommandParser
import fr.mycopilot.app.voice.rememberContinuousDictation
import fr.mycopilot.app.notify.ReminderKind
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TextInputDialog
import fr.mycopilot.app.ui.components.rememberVoiceInput
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.ui.inbox.extractUrl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Rangement des éléments du vide-tête, séparé de l'écran pour être testable.
 * Chaque action est annulable : l'élément revient alors dans la liste à trier.
 */
object BrainDumpActions {
    data class Outcome(
        val label: String,
        val message: String,
        val taskIds: List<Long> = emptyList(),
        val route: String? = null,
        val undo: suspend () -> Unit = {},
    )

    /** Découpe et enregistre immédiatement (rien n'est perdu, même si l'application est fermée). */
    suspend fun add(c: AppContainer, raw: String): List<String> {
        val parts = BrainDump.split(raw)
        parts.forEach { c.db.captures().upsert(CaptureEntity(text = it, source = CaptureSource.VIDE_TETE, url = extractUrl(it))) }
        return parts
    }

    /** Modifie un élément ; si le nouveau texte contient plusieurs choses, elles deviennent des éléments distincts. */
    suspend fun edit(c: AppContainer, cap: CaptureEntity, newText: String): Int {
        val parts = BrainDump.split(newText).ifEmpty { return 0 }
        c.db.captures().updateText(cap.id, parts.first())
        parts.drop(1).forEach { c.db.captures().upsert(CaptureEntity(text = it, source = CaptureSource.VIDE_TETE, url = extractUrl(it))) }
        return parts.size
    }

    suspend fun classify(c: AppContainer, cap: CaptureEntity, kind: DumpKind, s: DumpSuggestion?): Outcome {
        val db = c.db
        val text = cap.text.trim()
        val norm = FrenchText.normalize(text)
        val restore: suspend () -> Unit = { db.captures().upsert(cap.copy(processed = false)) }
        suspend fun done() = db.captures().markProcessed(cap.id)
        return when (kind) {
            DumpKind.TACHE -> {
                val proposals = s?.tasks?.takeIf { it.isNotEmpty() }
                    ?: listOf(TaskProposal(title = text, space = VoiceCommandParser.guessSpace(norm), reason = ""))
                val ids = proposals.map { p ->
                    c.tasks.save(
                        TaskEntity(
                            title = p.title.ifBlank { text }.take(200),
                            dueDate = p.dueDate?.toEpochDay(),
                            dueTime = p.dueTime?.let { it.hour * 60 + it.minute },
                            space = p.space,
                            description = cap.url ?: "",
                        ),
                    )
                }
                done()
                val due = proposals.first().dueDate?.let { " pour " + Dates.relativeDay(it.toEpochDay()).replaceFirstChar { ch -> ch.lowercase() } } ?: ""
                Outcome(DumpKind.TACHE.label, if (ids.size > 1) "${ids.size} tâches créées$due" else "Tâche créée$due", ids) {
                    ids.forEach { id -> db.tasks().get(id)?.let { c.tasks.delete(it) } }
                    restore()
                }
            }
            DumpKind.RDV -> {
                val e = s?.event
                val date = e?.date
                val time = e?.time
                if (e != null && date != null && time != null) {
                    val minutes = time.hour * 60 + time.minute
                    val start = Dates.at(date, minutes)
                    val entity = EventEntity(title = e.title, start = start, end = start + e.durationMin * 60_000L, space = e.space)
                    val id = db.events().upsert(entity)
                    c.reminders.scheduleEvent(entity.copy(id = id))
                    done()
                    Outcome(DumpKind.RDV.label, "Rendez-vous ajouté : ${Dates.relativeDay(date.toEpochDay())} à ${Dates.formatTime(minutes)}") {
                        db.events().get(id)?.let { db.events().delete(it) }
                        c.reminders.cancel(ReminderKind.EVENT, id)
                        restore()
                    }
                } else {
                    // Date ou heure inconnue : l'agenda s'ouvre prérempli, l'utilisateur complète.
                    done()
                    val day = date?.toEpochDay() ?: -1
                    val min = time?.let { it.hour * 60 + it.minute } ?: -1
                    Outcome(DumpKind.RDV.label, "Complétez la date et l'heure", route = "event/0?day=$day&title=${enc(e?.title ?: text)}&min=$min") { restore() }
                }
            }
            DumpKind.COURSES -> {
                val items = BrainDump.shoppingItems(text)
                val lists = db.home().observeLists().first()
                val listId = (lists.firstOrNull { it.kind == ListKind.COURSES } ?: lists.firstOrNull { it.name.equals("Courses", ignoreCase = true) })?.id
                    ?: db.home().upsertList(HomeListEntity(name = "Courses", kind = ListKind.COURSES))
                val ids = items.map { db.home().upsertItem(ListItemEntity(listId = listId, text = it)) }
                done()
                Outcome(DumpKind.COURSES.label, "Ajouté aux courses : ${items.joinToString(", ")}") {
                    ids.forEach { id -> db.home().deleteItem(ListItemEntity(id = id, listId = listId, text = "")) }
                    restore()
                }
            }
            DumpKind.NOTE, DumpKind.IDEE -> {
                val idea = kind == DumpKind.IDEE
                val id = db.notes().upsert(
                    NoteEntity(
                        title = text.lineSequence().first().take(80), body = text, kind = if (idea) NoteKind.IDEE else NoteKind.NOTE,
                        space = VoiceCommandParser.guessSpace(norm), source = "Vide-tête",
                    ),
                )
                done()
                Outcome(kind.label, if (idea) "Idée gardée dans les notes" else "Note enregistrée") {
                    db.notes().get(id)?.let { db.notes().delete(it) }
                    restore()
                }
            }
            DumpKind.SOUCI -> {
                val id = db.selfControl().upsertJournal(JournalEntity(kind = JournalKind.COACHING, context = SOUCI_CONTEXT, note = text))
                done()
                Outcome(DumpKind.SOUCI.label, "Souci posé : vous le relirez au moment soucis") {
                    db.selfControl().journal(id)?.let { db.selfControl().deleteJournal(it) }
                    restore()
                }
            }
            DumpKind.ASSISTANT -> {
                done()
                Outcome(DumpKind.ASSISTANT.label, "Analyse par l'assistant", route = "assistant?text=${enc(text)}") { restore() }
            }
            DumpKind.A_TRIER -> Outcome("Plus tard", "Reste dans la boîte de réception")
        }
    }

    suspend fun drop(c: AppContainer, cap: CaptureEntity): Outcome {
        c.db.captures().delete(cap)
        return Outcome("Lâché", "Lâché : plus besoin d'y penser") { c.db.captures().upsert(cap) }
    }

    /** Ajoute des tâches aux priorités du jour (3 au plus au total, contrôlé par l'écran). */
    suspend fun prioritize(c: AppContainer, ids: Collection<Long>, today: LocalDate = Dates.today()): Int =
        ids.count { id -> c.db.tasks().get(id)?.let { c.tasks.save(it.copy(priorityDay = today.toEpochDay())); true } ?: false }

    const val SOUCI_CONTEXT = BrainDump.SOUCI_CONTEXT
}

private const val PREFS = "braindump"
private const val SESSION_KEY = "session_start"
private const val SESSION_MAX_MS = 6 * 3_600_000L
private const val MAX_CHAIN = 40

/** Séance en cours (conservée si l'application est fermée), renouvelée après six heures. */
private fun currentSession(prefs: SharedPreferences): Long {
    val now = System.currentTimeMillis()
    val saved = prefs.getLong(SESSION_KEY, 0L)
    if (saved > 0 && now - saved < SESSION_MAX_MS) return saved
    prefs.edit().putLong(SESSION_KEY, now).apply()
    return now
}

private val DumpKind.icon: ImageVector
    get() = when (this) {
        DumpKind.TACHE -> Icons.Default.TaskAlt
        DumpKind.RDV -> Icons.Default.Event
        DumpKind.COURSES -> Icons.Default.ShoppingCart
        DumpKind.NOTE -> Icons.AutoMirrored.Filled.Notes
        DumpKind.IDEE -> Icons.Default.Lightbulb
        DumpKind.SOUCI -> Icons.Default.Cloud
        DumpKind.ASSISTANT -> Icons.Default.AutoAwesome
        DumpKind.A_TRIER -> Icons.Default.HelpOutline
    }

/** Résumé lisible de ce que fera « Accepter ». */
private fun detail(s: DumpSuggestion, text: String): String = when (s.kind) {
    DumpKind.TACHE -> s.tasks.joinToString(" + ") { t ->
        "« ${t.title} »" + (t.dueDate?.let { " — ${Dates.relativeDay(it.toEpochDay())}" } ?: "") + (t.dueTime?.let { " à $it" } ?: "") + " · ${t.space.label}"
    }.ifBlank { "Tâche « $text »" }
    DumpKind.RDV -> s.event?.let { e -> "« ${e.title} » " + (e.date?.let { Dates.relativeDay(it.toEpochDay()) } ?: "") + (e.time?.let { " à $it" } ?: " (heure à préciser)") } ?: "Rendez-vous"
    DumpKind.COURSES -> "Liste de courses : " + BrainDump.shoppingItems(text).joinToString(", ")
    DumpKind.NOTE -> "Note dans la base de connaissances"
    DumpKind.IDEE -> "Idée dans les notes"
    DumpKind.SOUCI -> "Journal privé (verrouillé), sans rien à faire maintenant"
    DumpKind.ASSISTANT -> "Ouvrir dans l'assistant pour confirmer"
    DumpKind.A_TRIER -> "À clarifier"
}

/**
 * Vide-tête (TDAH) : 1. tout sortir, à la voix ou au clavier, sans trier ;
 * 2. trier un élément à la fois ; 3. choisir au plus trois priorités pour aujourd'hui.
 * La dictée est celle de la saisie des tâches (reconnaissance vocale du système, sur action explicite,
 * coupée en mode professionnel confidentiel) ; elle peut s'enchaîner jusqu'à « c'est tout ».
 */
@Composable
fun BrainDumpScreen(nav: NavController, startVoice: Boolean, initialText: String?, startSort: Boolean = false) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val prefs = remember { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var sessionStart by remember { mutableLongStateOf(currentSession(prefs)) }
    val sessionItems by remember(sessionStart) { c.db.captures().observeSince(CaptureSource.VIDE_TETE, sessionStart) }.collectAsStateWithLifecycle(emptyList())
    val pending by remember { c.db.captures().observePending(CaptureSource.VIDE_TETE) }.collectAsStateWithLifecycle(emptyList())
    val projects by c.db.projects().observe(false).collectAsStateWithLifecycle(emptyList())
    val today = Dates.today()
    val parserCtx = remember(today, projects) { ParserContext(today, projects.map { it.name }) }

    // Depuis le widget « Trier (N) » : directement le tri, un élément à la fois.
    var step by rememberSaveable { mutableIntStateOf(if (startSort) 1 else 0) }
    val outcomes = remember { mutableStateMapOf<Long, String>() }
    val createdTasks = remember { mutableStateListOf<Long>() }
    val skipped = remember { mutableStateListOf<Long>() }
    var chain by remember { mutableStateOf(prefs.getBoolean("chain", true)) }
    var chainCount by remember { mutableIntStateOf(0) }
    var launchTick by remember { mutableIntStateOf(0) }
    var voicePrompt by remember { mutableStateOf(GENERAL_PROMPT) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    var promptIdx by rememberSaveable { mutableIntStateOf(((System.currentTimeMillis() / 60_000) % BrainDump.prompts.size).toInt()) }
    var startConsumed by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CaptureEntity?>(null) }
    val micBlocked = settings.confidentialPro || !settings.voiceEnabled
    val suggestionsOn = settings.aiLocalEnabled

    fun addText(raw: String) {
        scope.launch {
            val parts = BrainDumpActions.add(c, raw)
            feedback = when (parts.size) {
                0 -> null
                1 -> "Ajouté : ${parts.first()}"
                else -> "${parts.size} éléments ajoutés"
            }
        }
    }

    fun launchVoice(prompt: String) {
        voicePrompt = prompt
        launchTick++
    }

    // Dictée continue sans fenêtre (par défaut) ; la fenêtre du système reste le repli.
    var continuous by remember { mutableStateOf(prefs.getBoolean("continuous", true)) }
    var listeningPrompt by remember { mutableStateOf(GENERAL_PROMPT) }
    val dictation = rememberContinuousDictation { addText(it) }
    LaunchedEffect(dictation.lastStop) { dictation.lastStop?.let { feedback = it.message } }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dictation.start() else { feedback = "Micro non autorisé : la fenêtre de dictée du système prend le relais."; launchVoice(listeningPrompt) }
    }

    val voice = rememberVoiceInput(voicePrompt, onNoResult = {
        if (chainCount > 0) feedback = "Dictée terminée"
        chainCount = 0
    }) { spoken ->
        val (rest, stop) = BrainDump.stripStop(spoken)
        if (rest.isNotBlank()) addText(rest)
        if (chain && !stop && chainCount < MAX_CHAIN) {
            chainCount++
            launchVoice(NEXT_PROMPT)
        } else {
            if (stop) feedback = "Dictée terminée. Passez au tri quand vous voulez."
            chainCount = 0
        }
    }
    LaunchedEffect(launchTick) {
        if (launchTick > 0) {
            if (chainCount > 0) delay(350)
            voice()
        }
    }

    fun startDictation(prompt: String) {
        listeningPrompt = prompt
        chainCount = 0
        when {
            micBlocked -> voice() // affiche la raison (mode confidentiel ou dictée désactivée)
            !continuous || !dictation.available() -> launchVoice(prompt)
            dictation.listening -> Unit
            dictation.hasPermission() -> dictation.start()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    LaunchedEffect(Unit) {
        if (!startConsumed) {
            startConsumed = true
            if (!initialText.isNullOrBlank()) addText(initialText)
            if (startVoice) startDictation(GENERAL_PROMPT)
        }
    }

    fun newSession() {
        sessionStart = System.currentTimeMillis()
        prefs.edit().putLong(SESSION_KEY, sessionStart).apply()
        outcomes.clear(); createdTasks.clear(); skipped.clear()
        feedback = null; step = 0
    }

    fun act(cap: CaptureEntity, kind: DumpKind, s: DumpSuggestion?) {
        scope.launch {
            val o = if (kind == DumpKind.A_TRIER) null else BrainDumpActions.classify(c, cap, kind, s)
            if (o == null) { skipped += cap.id; return@launch }
            outcomes[cap.id] = o.label
            createdTasks += o.taskIds
            c.undo.offer(o.message) {
                o.undo()
                outcomes.remove(cap.id)
                createdTasks.removeAll(o.taskIds)
            }
            o.route?.let { nav.go(it) }
        }
    }

    fun drop(cap: CaptureEntity) {
        scope.launch {
            val o = BrainDumpActions.drop(c, cap)
            outcomes[cap.id] = o.label
            c.undo.offer(o.message) { o.undo(); outcomes.remove(cap.id) }
        }
    }

    AppScreen("Vide-tête", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { newSession() }) { Icon(Icons.Default.RestartAlt, "Nouvelle séance") }
    }) { padding ->
        ScrollColumn(padding) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = step == 0, onClick = { step = 0 }, label = { Text("1. Vider (${sessionItems.size})") })
                FilterChip(selected = step == 1, onClick = { skipped.clear(); step = 1 }, label = { Text("2. Trier (${pending.size})") })
                FilterChip(selected = step == 2, onClick = { step = 2 }, label = { Text("3. Choisir") })
            }
            when (step) {
                0 -> {
                    Text(
                        "Sortez tout ce qui encombre votre tête, sans trier ni juger : tâches, soucis, idées, courses… " +
                            "Le tri vient après, et rien n'est perdu.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledIconButton(
                            onClick = { if (dictation.listening) dictation.stop() else startDictation(GENERAL_PROMPT) },
                            modifier = Modifier.size(104.dp),
                        ) {
                            when {
                                dictation.listening -> Icon(Icons.Default.Stop, "Terminer la dictée", Modifier.size(52.dp))
                                micBlocked -> Icon(Icons.Default.MicOff, "Dicter le vide-tête", Modifier.size(52.dp))
                                else -> Icon(Icons.Default.Mic, "Dicter le vide-tête", Modifier.size(52.dp))
                            }
                        }
                        Text(
                            when {
                                settings.confidentialPro -> "Micro coupé (mode professionnel confidentiel) : utilisez le clavier ci-dessous."
                                !settings.voiceEnabled -> "Dictée désactivée dans les paramètres : utilisez le clavier ci-dessous."
                                dictation.listening -> "Touchez pour terminer."
                                else -> "Appuyez et parlez, comme pour dicter une tâche."
                            },
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                        )
                    }
                    if (dictation.listening) SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size((14 + 18 * dictation.level).dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                            )
                            Text("J'écoute… parlez librement", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { dictation.stop() }) { Text("Terminer") }
                        }
                        if (listeningPrompt != GENERAL_PROMPT) Text(listeningPrompt, style = MaterialTheme.typography.bodyMedium)
                        if (dictation.partial.isNotBlank()) Text(dictation.partial, fontStyle = FontStyle.Italic)
                        Text(
                            "Chaque phrase est ajoutée dès que vous marquez une pause. Dites « c'est tout » pour terminer." +
                                if (dictation.onDevice) " Reconnaissance sur le téléphone." else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!micBlocked) {
                        LabeledSwitch(
                            "Dictée continue, sans fenêtre", continuous,
                            "Le micro reste ouvert sur cet écran jusqu'à « c'est tout », un long silence ou 15 minutes.",
                        ) { on ->
                            if (!on) dictation.stop()
                            continuous = on; prefs.edit().putBoolean("continuous", on).apply()
                        }
                        if (!continuous) LabeledSwitch(
                            "Enchaîner les dictées", chain,
                            "La fenêtre de dictée se rouvre après chaque phrase. Dites « c'est tout » ou fermez-la pour arrêter.",
                        ) { chain = it; prefs.edit().putBoolean("chain", it).apply() }
                    }
                    feedback?.let { Pill(it, Icons.Default.Check) }
                    if (!dictation.listening && dictation.lastStop?.fallback == true && !micBlocked) {
                        OutlinedButton(onClick = { launchVoice(listeningPrompt) }) { Icon(Icons.Default.Mic, null); Text("  Utiliser la fenêtre de dictée") }
                    }

                    val prompt = BrainDump.prompts[promptIdx % BrainDump.prompts.size]
                    SectionCard("Piste : ${prompt.theme}", trailing = { TextButton(onClick = { promptIdx++ }) { Text("Autre piste") } }) {
                        Text(prompt.question)
                        if (!micBlocked) OutlinedButton(onClick = { startDictation(prompt.question) }) {
                            Icon(Icons.Default.Mic, null); Text("  Dicter sur ce thème")
                        }
                    }

                    OutlinedTextField(
                        value = typed, onValueChange = { typed = it }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Ou écrivez, une chose par ligne") },
                    )
                    Button(enabled = typed.isNotBlank(), onClick = { addText(typed); typed = "" }) { Text("Ajouter") }

                    SectionCard("Dans cette séance (${sessionItems.size})") {
                        if (sessionItems.isEmpty()) EmptyHint("Rien pour l'instant. Commencez par ce qui pèse le plus… ou par n'importe quoi.")
                        sessionItems.forEach { cap -> key(cap.id) {
                            DumpLine(
                                cap, outcomes[cap.id],
                                suggestion = if (suggestionsOn && !cap.processed) remember(cap.id, cap.text, parserCtx) { BrainDump.suggest(cap.text, parserCtx) } else null,
                                onEdit = { editing = cap },
                                onDelete = { drop(cap) },
                            )
                        } }
                    }
                    val older = pending.count { it.createdAt < sessionStart }
                    if (older > 0) Text("$older élément(s) d'une séance précédente attendent aussi le tri.", style = MaterialTheme.typography.bodySmall)
                    Button(enabled = pending.isNotEmpty(), onClick = { skipped.clear(); step = 1 }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (pending.isEmpty()) "Rien à trier" else "Passer au tri (${pending.size})")
                    }
                }

                1 -> {
                    val queue = pending.filter { it.id !in skipped }
                    val cap = queue.firstOrNull()
                    if (cap == null) {
                        SectionCard {
                            Text(if (pending.isEmpty()) "Tout est trié. Votre tête est plus légère." else "Le reste attend dans la boîte de réception, sans urgence.", fontWeight = FontWeight.Medium)
                        }
                        Button(onClick = { step = 2 }, modifier = Modifier.fillMaxWidth()) { Text("Choisir mes priorités du jour") }
                        if (skipped.isNotEmpty()) TextButton(onClick = { skipped.clear() }) { Text("Revoir les éléments laissés pour plus tard") }
                    } else {
                        val sorted = outcomes.size
                        LinearProgressIndicator(progress = { sorted.toFloat() / (sorted + queue.size).coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                        Text("Encore ${queue.size} élément(s) à trier · un à la fois", style = MaterialTheme.typography.bodySmall)
                        val s = if (suggestionsOn) remember(cap.id, cap.text, parserCtx) { BrainDump.suggest(cap.text, parserCtx) } else null
                        SectionCard {
                            Text(cap.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                            TextButton(onClick = { editing = cap }) { Icon(Icons.Default.Edit, null); Text("  Modifier ou scinder") }
                            if (s != null && s.kind != DumpKind.A_TRIER) {
                                Text("Suggestion : ${detail(s, cap.text)}", color = MaterialTheme.colorScheme.primary)
                                Text("Pourquoi : ${s.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick = { act(cap, s.kind, s) }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(s.kind.icon, null); Text("  Accepter : ${s.kind.label}")
                                }
                            } else {
                                Text("Qu'est-ce que c'est ?", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Text(if (s != null && s.kind != DumpKind.A_TRIER) "Ou ranger autrement :" else "Ranger comme :", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(DumpKind.TACHE, DumpKind.RDV, DumpKind.COURSES, DumpKind.NOTE, DumpKind.IDEE, DumpKind.SOUCI, DumpKind.ASSISTANT).forEach { k ->
                                OutlinedButton(onClick = { act(cap, k, s) }) { Icon(k.icon, null, Modifier.size(18.dp)); Text(" ${k.label}") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { drop(cap) }) { Icon(Icons.Default.Delete, null, Modifier.size(18.dp)); Text(" Lâcher") }
                            TextButton(onClick = { skipped += cap.id }) { Text("Plus tard") }
                        }
                        Text(
                            "« Lâcher » efface l'élément (annulable quelques secondes). « Plus tard » le laisse dans la boîte de réception.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> ChooseStep(
                    outcomes = outcomes.values.toList(),
                    createdTasks = createdTasks.toList(),
                    pendingCount = pending.size,
                    onSortMore = { skipped.clear(); step = 1 },
                    onNewSession = { newSession() },
                    onDone = { if (!nav.popBackStack("today", false)) nav.go("today") },
                )
            }
            Text(" ", modifier = Modifier.padding(bottom = 32.dp))
        }
    }

    editing?.let { cap ->
        TextInputDialog(
            title = "Modifier", label = "Une chose par ligne pour scinder", initial = cap.text,
            onConfirm = { t -> scope.launch { BrainDumpActions.edit(c, cap, t) } },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun DumpLine(cap: CaptureEntity, outcome: String?, suggestion: DumpSuggestion?, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(cap.text, style = MaterialTheme.typography.bodyLarge)
            when {
                cap.processed -> Pill("Rangé : ${outcome ?: "fait"}", Icons.Default.Check)
                suggestion != null && suggestion.kind != DumpKind.A_TRIER ->
                    Text("→ ${suggestion.kind.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (!cap.processed) {
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Modifier") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Retirer") }
        }
    }
}

@Composable
private fun ChooseStep(
    outcomes: List<String>, createdTasks: List<Long>, pendingCount: Int,
    onSortMore: () -> Unit, onNewSession: () -> Unit, onDone: () -> Unit,
) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val todayEpoch = Dates.todayEpoch()
    val open by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    var created by remember { mutableStateOf(emptyList<TaskEntity>()) }
    LaunchedEffect(createdTasks, open) {
        created = createdTasks.mapNotNull { c.db.tasks().get(it) }.filter { it.status.isOpen }
    }
    val already = open.count { it.priorityDay == todayEpoch }
    val room = (3 - already).coerceAtLeast(0)
    val picked = remember { mutableStateListOf<Long>() }

    SectionCard("Bilan de la séance") {
        val counts = outcomes.groupingBy { it }.eachCount()
        Text(if (counts.isEmpty()) "Rien n'a encore été rangé pendant cette séance." else counts.entries.joinToString(" · ") { "${it.key} : ${it.value}" })
        Text("Tout est noté quelque part : vous n'avez plus besoin de le retenir.", style = MaterialTheme.typography.bodySmall)
        if (pendingCount > 0) {
            Text("$pendingCount élément(s) attendent dans la boîte de réception.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onSortMore) { Text("Trier maintenant") }
        }
    }
    SectionCard("Qu'est-ce qui compte aujourd'hui ?") {
        when {
            created.isEmpty() -> EmptyHint("Aucune tâche créée pendant cette séance.")
            room == 0 -> Text("Vous avez déjà 3 priorités aujourd'hui : c'est assez. Le reste peut attendre.")
            else -> {
                Text("Cochez jusqu'à $room tâche(s). Le reste peut attendre sans culpabilité.", style = MaterialTheme.typography.bodySmall)
                created.forEach { t ->
                    val checked = t.id in picked || t.priorityDay == todayEpoch
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = checked,
                            enabled = t.priorityDay != todayEpoch && (t.id in picked || picked.size < room),
                            onCheckedChange = { on -> if (on) picked += t.id else picked -= t.id },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(t.title)
                            t.dueDate?.let { Text("Échéance : ${Dates.relativeDay(it)}", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                Button(enabled = picked.isNotEmpty(), onClick = {
                    scope.launch {
                        val ids = picked.toList()
                        BrainDumpActions.prioritize(c, ids)
                        picked.clear()
                        c.undo.offer("${ids.size} priorité(s) ajoutée(s) pour aujourd'hui") {
                            ids.forEach { id -> c.db.tasks().get(id)?.let { c.db.tasks().upsert(it.copy(priorityDay = null)) } }
                        }
                    }
                }) { Text("Ajouter aux priorités du jour") }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onNewSession) { Text("Nouvelle séance") }
        Button(onClick = onDone) { Text("Retour à Aujourd'hui") }
    }
}

private const val GENERAL_PROMPT = "Videz votre tête : tout ce qui vient"
private const val NEXT_PROMPT = "Autre chose ? (« c'est tout » pour finir)"
