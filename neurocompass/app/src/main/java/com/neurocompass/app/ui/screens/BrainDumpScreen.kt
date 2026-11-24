package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.BrainDump
import com.neurocompass.app.core.VoiceText
import com.neurocompass.app.ui.voice.MicButton
import com.neurocompass.app.ui.voice.VoiceBanner
import com.neurocompass.app.ui.voice.rememberVoiceInput
import com.neurocompass.app.core.Eisenhower
import com.neurocompass.app.core.Quadrant
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.Sphere
import com.neurocompass.app.data.BrainNote
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.Task
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.navigateTab
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Saisie rapide d'une pensée, réutilisée dans le minuteur (sans quitter la session). */
class CaptureViewModel(private val repo: Repository) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    var showHelpOffer by mutableStateOf(false)
    /** Après un dépôt : proposer de transformer les pensées en tâches (sans insister). */
    var askToSort by mutableStateOf(false)

    fun capture(text: String, sphere: Sphere?, onDone: () -> Unit = {}) = viewModelScope.launch {
        val r = repo.captureNotes(text, sphere)
        if (r.count == 0) return@launch
        messages.emit(if (r.count == 1) "Pensée déposée. Tu peux la laisser là pour l'instant." else "${r.count} pensées déposées. Tu peux les laisser là pour l'instant.")
        if (r.mayIndicateDistress) showHelpOffer = true else askToSort = true
        onDone()
    }
}

class BrainDumpViewModel(private val repo: Repository) : ViewModel() {
    val notes = repo.notes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun setStatus(note: BrainNote, status: NoteStatus) = viewModelScope.launch { repo.setNoteStatus(note.id, status) }
    fun delete(note: BrainNote) = viewModelScope.launch { repo.deleteNote(note.id) }
}

private enum class NoteFilter(val label: String, val statuses: Set<NoteStatus>) {
    A_TRIER("À trier", setOf(NoteStatus.A_TRIER)),
    PLUS_TARD("Un jour peut-être", setOf(NoteStatus.PLUS_TARD)),
    TRAITEES("Traitées", setOf(NoteStatus.TRANSFORMEE, NoteStatus.REGLEE)),
    ARCHIVES("Archives", setOf(NoteStatus.ARCHIVEE)),
}

private fun formatMoment(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.FRENCH))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrainDumpScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val capture: CaptureViewModel = viewModel(key = "capture-screen") { CaptureViewModel(repo) }
    val vm: BrainDumpViewModel = viewModel { BrainDumpViewModel(repo) }
    val notes by vm.notes.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { capture.messages.collect { snackbar.showSnackbar(it) } }
    var text by rememberSaveable { mutableStateOf("") }
    var sphere by rememberSaveable { mutableStateOf<Sphere?>(null) }
    var filter by rememberSaveable { mutableStateOf(NoteFilter.A_TRIER) }
    var selected by remember { mutableStateOf<BrainNote?>(null) }
    // Dictée : chaque pause crée une nouvelle ligne, donc une nouvelle pensée.
    val voice = rememberVoiceInput { segment -> text = VoiceText.append(text, segment, newLine = true).take(4000) }

    ScreenScaffold(title = "Vider ma tête", onBack = { nav.popBackStack() }, snackbar = snackbar) { padding ->
        val toSort = notes.count { it.status == NoteStatus.A_TRIER }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "Pose ici tout ce qui t'occupe l'esprit, perso ou pro. Une ligne = une pensée. Rien n'est à faire maintenant.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(4000) },
                    placeholder = { Text("Appeler le plombier\nIdée pour le DAT-G…\n(ou touche le micro pour dicter)") },
                    minLines = 4,
                    trailingIcon = { MicButton(voice) },
                    modifier = Modifier.fillMaxWidth(),
                )
                VoiceBanner(voice, hint = "Parle librement : chaque pause devient une nouvelle pensée. Relis avant de déposer.")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = sphere == null, onClick = { sphere = null }, label = { Text("Sans étiquette") })
                    Sphere.entries.forEach { s -> FilterChip(selected = sphere == s, onClick = { sphere = s }, label = { Text(s.label) }) }
                }
            }
            item {
                BigButton("Déposer", enabled = text.isNotBlank(), onClick = { capture.capture(text, sphere) { text = "" } })
            }
            if (capture.askToSort && toSort > 0) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
                        Text("Veux-tu transformer ces pensées en tâches maintenant ?", style = MaterialTheme.typography.titleSmall)
                        Text("Avec la matrice d'Eisenhower si tu veux : important ? urgent ? Tu peux aussi le faire plus tard.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("Oui, trier maintenant", onClick = { capture.askToSort = false; nav.navigate(Routes.triage()) })
                            TextButton(onClick = { capture.askToSort = false }) { Text("Plus tard") }
                        }
                    }
                }
            }
            if (capture.showHelpOffer) {
                item {
                    AppCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text("Ce que tu as écrit semble lourd à porter.", style = MaterialTheme.typography.titleSmall)
                        Text("Si tu traverses une détresse importante, une aide humaine est disponible à tout moment.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("Voir l'aide", onClick = { nav.navigate(Routes.PAUSE) })
                            TextButton(onClick = { capture.showHelpOffer = false }) { Text("Fermer") }
                        }
                    }
                }
            }
            item {
                if (toSort > 0) {
                    SoftButton("Trier une à une ($toSort)", onClick = { nav.navigate(Routes.triage()) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Trier est facultatif. Les pensées non triées depuis ${BrainDump.ARCHIVE_AFTER_DAYS} jours passent simplement en archives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NoteFilter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
                }
            }
            val visible = notes.filter { it.status in filter.statuses }
            if (visible.isEmpty()) item { EmptyHint("Rien ici.") }
            items(visible, key = { it.id }) { n ->
                AppCard(modifier = Modifier.clickable { selected = n }) {
                    Text(n.text, style = MaterialTheme.typography.bodyLarge)
                    val meta = listOfNotNull(n.sphere?.label, formatMoment(n.createdAt), n.status.label.takeIf { n.status != NoteStatus.A_TRIER })
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    selected?.let { n ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Que faire de cette pensée ?") },
            text = { Text(n.text) },
            confirmButton = {
                Column {
                    TextButton(onClick = { selected = null; nav.navigate(Routes.triage(n.id)) }) { Text("En faire une ou plusieurs tâches") }
                    if (n.status != NoteStatus.PLUS_TARD) TextButton(onClick = { vm.setStatus(n, NoteStatus.PLUS_TARD); selected = null }) { Text("Un jour peut-être") }
                    if (n.status != NoteStatus.REGLEE) TextButton(onClick = { vm.setStatus(n, NoteStatus.REGLEE); selected = null }) { Text("C'est réglé") }
                    if (n.status != NoteStatus.A_TRIER) TextButton(onClick = { vm.setStatus(n, NoteStatus.A_TRIER); selected = null }) { Text("Remettre à trier") }
                    TextButton(onClick = { vm.delete(n); selected = null }) { Text("Supprimer") }
                    TextButton(onClick = { selected = null }) { Text("Fermer") }
                }
            },
        )
    }
}

// --- Tri une à une -----------------------------------------------------------------------------

class TriageViewModel(private val repo: Repository, noteId: Long?) : ViewModel() {
    enum class Mode { CHOIX, UNE_TACHE, PLUSIEURS }

    val today = repo.today()
    val projects = repo.projects().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    var queue by mutableStateOf<List<BrainNote>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set
    var mode by mutableStateOf(Mode.CHOIX)
    var created by mutableIntStateOf(0)
        private set

    var title by mutableStateOf("")
    var firstStep by mutableStateOf("")
    var notes by mutableStateOf("")
    var dayOffset by mutableStateOf<Int?>(null)
    var projectId by mutableStateOf<Long?>(null)
    var professional by mutableStateOf(false)
    var lines by mutableStateOf("")
    var important by mutableStateOf<Boolean?>(null)
    var urgent by mutableStateOf<Boolean?>(null)
    var quadrant by mutableStateOf<Quadrant?>(null)
    var addToPriorities by mutableStateOf(false)
    var delegateTo by mutableStateOf("")
    var priorityLimitReached by mutableStateOf(false)
        private set

    /** Réponse à « important ? » / « urgent ? » : le quadrant en découle. */
    fun answer(important: Boolean? = this.important, urgent: Boolean? = this.urgent) {
        this.important = important
        this.urgent = urgent
        quadrant = if (important != null && urgent != null) Quadrant.of(urgent, important) else null
    }

    init {
        viewModelScope.launch {
            val all = repo.notes().first()
            queue = if (noteId != null) all.filter { it.id == noteId } else all.filter { it.status == NoteStatus.A_TRIER }.sortedBy { it.createdAt }
            loaded = true
        }
    }

    val current: BrainNote? get() = queue.getOrNull(index)

    fun oneTask() {
        val n = current ?: return
        val d = BrainDump.suggestTask(n.text, n.sphere)
        title = d.title
        firstStep = d.firstStep
        notes = d.notes
        professional = d.isProfessional
        dayOffset = Eisenhower.suggestedDayOffset(quadrant)
        addToPriorities = quadrant == Quadrant.FAIRE
        mode = Mode.UNE_TACHE
    }

    fun severalTasks() {
        val n = current ?: return
        lines = BrainDump.suggestSplit(n.text).joinToString("\n")
        professional = n.sphere == Sphere.PRO
        dayOffset = Eisenhower.suggestedDayOffset(quadrant)
        mode = Mode.PLUSIEURS
    }

    private fun base(t: String) = Task(
        title = t,
        plannedDay = dayOffset?.let { today + it },
        projectId = projectId,
        isProfessional = professional,
        quadrant = quadrant,
        durationMinutes = if (quadrant == Quadrant.DELEGUER) 10 else 25,
        importance = if (quadrant?.important == true) com.neurocompass.app.core.Importance.HAUTE else com.neurocompass.app.core.Importance.NORMALE,
    )

    private suspend fun afterCreate(ids: List<Long>) {
        created += ids.size
        if (addToPriorities && dayOffset == 0) {
            ids.forEach { if (!repo.togglePriority(it, today)) priorityLimitReached = true }
        }
        next()
    }

    fun createOne() = viewModelScope.launch {
        val n = current ?: return@launch
        if (title.isBlank()) return@launch
        val extra = delegateTo.trim().takeIf { it.isNotEmpty() && quadrant == Quadrant.DELEGUER }?.let { "À déléguer à : $it" }
        val allNotes = listOfNotNull(notes.trim().takeIf { it.isNotEmpty() }, extra).joinToString("\n")
        afterCreate(repo.noteToTasks(n.id, listOf(base(title).copy(firstStep = firstStep.trim(), notes = allNotes))))
    }

    fun createSeveral() = viewModelScope.launch {
        val n = current ?: return@launch
        afterCreate(repo.noteToTasks(n.id, BrainDump.splitLines(lines).map { base(it) }))
    }

    fun later() = viewModelScope.launch { current?.let { repo.setNoteStatus(it.id, NoteStatus.PLUS_TARD) }; next() }
    fun settled() = viewModelScope.launch { current?.let { repo.setNoteStatus(it.id, NoteStatus.REGLEE) }; next() }
    fun skip() = next()

    private fun next() {
        mode = Mode.CHOIX
        title = ""; firstStep = ""; notes = ""; lines = ""; projectId = null; dayOffset = null
        important = null; urgent = null; quadrant = null; addToPriorities = false; delegateTo = ""
        index++
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriageScreen(nav: NavController, noteId: Long? = null) {
    val repo = LocalAppContainer.current.repository
    val vm: TriageViewModel = viewModel(key = "triage-$noteId") { TriageViewModel(repo, noteId) }
    val projects by vm.projects.collectAsStateWithLifecycle()
    var projectMenu by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Trier mes pensées", onBack = { nav.popBackStack() }) { padding ->
        if (!vm.loaded) return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val n = vm.current
            if (n == null) {
                Text("Tri terminé.", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (vm.created > 0) "${vm.created} tâche(s) créée(s). Ce qui reste peut attendre." else "Ce qui reste peut attendre.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (vm.priorityLimitReached) {
                    Text("Tes 3 priorités du jour étaient déjà choisies : les nouvelles tâches sont prévues aujourd'hui, sans être prioritaires.", style = MaterialTheme.typography.bodySmall)
                }
                if (vm.created > 0) BigButton("Voir mes tâches", onClick = { nav.navigateTab(Routes.TASKS) })
                SoftButton("Retour", onClick = { nav.popBackStack() }, modifier = Modifier.fillMaxWidth())
                return@Column
            }
            if (vm.queue.size > 1) Text("Pensée ${vm.index + 1} sur ${vm.queue.size}", style = MaterialTheme.typography.labelLarge)
            AppCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                Text(n.text, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(n.sphere?.label, formatMoment(n.createdAt)).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            when (vm.mode) {
                TriageViewModel.Mode.CHOIX -> {
                    EisenhowerQuestions(vm)
                    val q = vm.quadrant
                    if (q != null) {
                        AppCard(container = quadrantColor(q)) {
                            Text(q.label, style = MaterialTheme.typography.labelLarge)
                            Text(q.action, style = MaterialTheme.typography.titleLarge)
                            Text(q.hint, style = MaterialTheme.typography.bodyMedium)
                            when (q) {
                                Quadrant.FAIRE -> BigButton("En faire une tâche pour aujourd'hui", onClick = vm::oneTask)
                                Quadrant.PLANIFIER -> BigButton("La planifier", onClick = vm::oneTask)
                                Quadrant.DELEGUER -> BigButton("Une tâche courte, ou à déléguer", onClick = vm::oneTask)
                                Quadrant.ABANDONNER -> {
                                    BigButton("Un jour peut-être", onClick = { vm.later() })
                                    TextButton(onClick = vm::oneTask) { Text("En faire quand même une tâche") }
                                }
                            }
                        }
                    } else {
                        BigButton("En faire une tâche", onClick = vm::oneTask)
                    }
                    SoftButton("En faire plusieurs tâches", onClick = vm::severalTasks, modifier = Modifier.fillMaxWidth())
                    SoftButton("Un jour peut-être", onClick = { vm.later() }, modifier = Modifier.fillMaxWidth())
                    SoftButton("C'est réglé (la noter suffisait)", onClick = { vm.settled() }, modifier = Modifier.fillMaxWidth())
                    Row {
                        TextButton(onClick = vm::skip) { Text("Passer") }
                        TextButton(onClick = { nav.popBackStack() }) { Text("Arrêter le tri") }
                    }
                }
                TriageViewModel.Mode.UNE_TACHE, TriageViewModel.Mode.PLUSIEURS -> {
                    if (vm.mode == TriageViewModel.Mode.UNE_TACHE) {
                        OutlinedTextField(value = vm.title, onValueChange = { vm.title = it.take(120) }, label = { Text("Tâche") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = vm.firstStep, onValueChange = { vm.firstStep = it.take(120) }, label = { Text("Toute première étape") }, modifier = Modifier.fillMaxWidth())
                        if (vm.notes.isNotBlank()) {
                            OutlinedTextField(value = vm.notes, onValueChange = { vm.notes = it.take(2000) }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
                        }
                    } else {
                        OutlinedTextField(
                            value = vm.lines,
                            onValueChange = { vm.lines = it.take(2000) },
                            label = { Text("Une tâche par ligne") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text("Matrice d'Eisenhower", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = vm.quadrant == null, onClick = { vm.quadrant = null }, label = { Text("Non classée") })
                        Quadrant.entries.forEach { q -> FilterChip(selected = vm.quadrant == q, onClick = { vm.quadrant = q }, label = { Text(q.action) }) }
                    }
                    if (vm.quadrant == Quadrant.DELEGUER && vm.mode == TriageViewModel.Mode.UNE_TACHE) {
                        OutlinedTextField(value = vm.delegateTo, onValueChange = { vm.delegateTo = it.take(60) }, label = { Text("À déléguer à (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    Text("Quand ?", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf<Pair<String, Int?>>("Sans date" to null, "Aujourd'hui" to 0, "Demain" to 1, "Dans 3 jours" to 3, "Dans une semaine" to 7).forEach { (label, d) ->
                            FilterChip(selected = vm.dayOffset == d, onClick = { vm.dayOffset = d }, label = { Text(label) })
                        }
                    }
                    if (vm.dayOffset == 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ajouter à mes priorités du jour (3 maximum)", modifier = Modifier.weight(1f))
                            Switch(checked = vm.addToPriorities, onCheckedChange = { vm.addToPriorities = it })
                        }
                    }
                    Box {
                        TextButton(onClick = { projectMenu = true }) { Text("Projet : " + (projects.firstOrNull { it.id == vm.projectId }?.name ?: "aucun")) }
                        DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                            DropdownMenuItem(text = { Text("Aucun") }, onClick = { vm.projectId = null; projectMenu = false })
                            projects.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { vm.projectId = p.id; projectMenu = false }) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Professionnelle", modifier = Modifier.weight(1f))
                        Switch(checked = vm.professional, onCheckedChange = { vm.professional = it })
                    }
                    if (vm.mode == TriageViewModel.Mode.UNE_TACHE) {
                        BigButton("Créer la tâche", enabled = vm.title.isNotBlank(), onClick = { vm.createOne() })
                    } else {
                        BigButton("Créer les tâches", enabled = vm.lines.isNotBlank(), onClick = { vm.createSeveral() })
                    }
                    LightButton("Retour aux choix", onClick = { vm.mode = TriageViewModel.Mode.CHOIX }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Petit encart de saisie rapide (minuteur, accueil). */
@Composable
fun QuickCaptureCard(title: String, hint: String) {
    val repo = LocalAppContainer.current.repository
    val vm: CaptureViewModel = viewModel(key = "capture-inline") { CaptureViewModel(repo) }
    var text by rememberSaveable { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.messages.collect { confirmation = it } }
    val voice = rememberVoiceInput { segment -> text = VoiceText.append(text, segment, newLine = false).take(500); confirmation = null }
    AppCard {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(500); confirmation = null },
                placeholder = { Text("Une pensée à poser…") },
                singleLine = true,
                trailingIcon = { MicButton(voice) },
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = text.isNotBlank(), onClick = { vm.capture(text, null) { text = "" } }) { Text("Déposer") }
        }
        VoiceBanner(voice)
        confirmation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun EisenhowerQuestions(vm: TriageViewModel) {
    AppCard {
        Text("Matrice d'Eisenhower (facultatif)", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Important pour toi ?", modifier = Modifier.weight(1f))
            FilterChip(selected = vm.important == true, onClick = { vm.answer(important = true) }, label = { Text("Oui") })
            FilterChip(selected = vm.important == false, onClick = { vm.answer(important = false) }, label = { Text("Non") }, modifier = Modifier.padding(start = 6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Urgent ?", modifier = Modifier.weight(1f))
            FilterChip(selected = vm.urgent == true, onClick = { vm.answer(urgent = true) }, label = { Text("Oui") })
            FilterChip(selected = vm.urgent == false, onClick = { vm.answer(urgent = false) }, label = { Text("Non") }, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Couleur douce par quadrant (aucune n'est alarmante). */
@Composable
fun quadrantColor(q: Quadrant) = when (q) {
    Quadrant.FAIRE -> MaterialTheme.colorScheme.primaryContainer
    Quadrant.PLANIFIER -> MaterialTheme.colorScheme.secondaryContainer
    Quadrant.DELEGUER -> MaterialTheme.colorScheme.tertiaryContainer
    Quadrant.ABANDONNER -> MaterialTheme.colorScheme.surfaceVariant
}
