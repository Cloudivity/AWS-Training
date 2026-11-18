package com.neurocompass.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.ActivityCategory
import com.neurocompass.app.core.TaskShrinker
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.Task
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import com.neurocompass.app.ui.navigateTab
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class StartViewModel(private val repo: Repository, taskId: Long?, initialText: String) : ViewModel() {

    enum class Phase { CHOIX, EN_COURS, RETOUR, TERMINE }

    var task by mutableStateOf<Task?>(null)
        private set
    var freeText by mutableStateOf(initialText)
    var level by mutableIntStateOf(0)
    var phase by mutableStateOf(Phase.CHOIX)
        private set
    var timerSeconds by mutableStateOf<Int?>(STEP_DEFAULT)
    var remaining by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var focus by mutableStateOf(true)
    var chosenStep by mutableStateOf("")
        private set
    var stoppedEarly by mutableStateOf(false)
        private set

    var anticipated by mutableStateOf<Int?>(null)
    var expectedEffort by mutableStateOf<Int?>(null)
    var relevance by mutableStateOf<Int?>(null)
    var actualEffort by mutableStateOf<Int?>(null)
    var actualPleasure by mutableStateOf<Int?>(null)
    var meaning by mutableStateOf<Int?>(null)
    var resumeNote by mutableStateOf("")

    private var experienceId: Long? = null
    private var timerJob: Job? = null

    init {
        if (taskId != null) {
            viewModelScope.launch {
                task = repo.getTask(taskId)
                resumeNote = task?.resumeNote.orEmpty()
            }
        }
    }

    val subject: String? get() = task?.title ?: freeText.trim().takeIf { it.isNotBlank() }

    val ladder: TaskShrinker.Ladder? get() = subject?.let { TaskShrinker.ladder(it) }

    /** EF-03 : 2 minutes, puis 30 secondes, puis une simple préparation. */
    fun steps(): List<Pair<String, Int>> {
        val l = ladder ?: return emptyList()
        val custom = task?.firstStep?.takeIf { it.isNotBlank() }
        return listOf(
            (custom ?: l.twoMinutes) to 120,
            l.thirtySeconds to 30,
            l.preparation to 30,
        )
    }

    fun smaller() {
        if (level < 2) level++
    }

    fun start(step: String, defaultSeconds: Int) {
        chosenStep = step
        stoppedEarly = false
        phase = Phase.EN_COURS
        val seconds = timerSeconds?.let { if (it == STEP_DEFAULT) defaultSeconds else it }
        viewModelScope.launch {
            experienceId = repo.startExperience(
                label = task?.title ?: step,
                category = ActivityCategory.TACHE,
                taskId = task?.id,
                anticipatedPleasure = anticipated,
                expectedEffort = expectedEffort,
                relevance = relevance,
            )
            task?.let { repo.startTask(it.id) }
            if (focus) repo.startFocus(maxOf(5, (seconds ?: 600) / 60 + 1))
        }
        if (seconds != null) runTimer(seconds)
    }

    private fun runTimer(seconds: Int) {
        timerJob?.cancel()
        total = seconds
        remaining = seconds
        timerJob = viewModelScope.launch {
            while (remaining > 0) {
                delay(1_000)
                remaining--
            }
        }
    }

    fun extend(seconds: Int) {
        if (timerJob?.isActive == true) {
            remaining += seconds
            total += seconds
        } else {
            runTimer(seconds)
        }
    }

    fun stop(early: Boolean) {
        timerJob?.cancel()
        stoppedEarly = early
        phase = Phase.RETOUR
        viewModelScope.launch { repo.stopFocus() }
    }

    fun finish(markDone: Boolean) = viewModelScope.launch {
        experienceId?.let { repo.finishExperience(it, stoppedEarly, actualEffort, actualPleasure, meaning) }
        task?.let { t ->
            if (resumeNote != t.resumeNote) repo.saveResumeNote(t.id, resumeNote.trim())
            if (markDone) repo.completeTask(t.id)
        }
        phase = Phase.TERMINE
    }

    fun again() {
        phase = Phase.CHOIX
        actualEffort = null
        actualPleasure = null
        meaning = null
    }

    fun saveFirstStep(step: String) = viewModelScope.launch {
        task?.let { repo.setFirstStep(it.id, step) }
    }

    fun pomodoro(onStarted: () -> Unit) = viewModelScope.launch {
        repo.pomodoro.startFocusFor(task?.id)
        onStarted()
    }

    fun split(titles: List<String>, onDone: () -> Unit) = viewModelScope.launch {
        task?.let { repo.addSubtasks(it.id, titles) }
        onDone()
    }

    override fun onCleared() {
        timerJob?.cancel()
    }

    companion object {
        /** Durée par défaut de l'étape choisie. */
        const val STEP_DEFAULT = -1
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartHelperScreen(nav: NavController, taskId: Long?, text: String) {
    val repo = LocalAppContainer.current.repository
    val vm: StartViewModel = viewModel(key = "start-$taskId-$text") { StartViewModel(repo, taskId, text) }
    var showSplit by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Aide-moi à commencer", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (vm.phase) {
                StartViewModel.Phase.CHOIX -> {
                    val t = vm.task
                    if (t == null) {
                        Text("Qu'est-ce qui est difficile à commencer ?", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = vm.freeText,
                            onValueChange = { vm.freeText = it.take(120); vm.level = 0 },
                            placeholder = { Text("ex. : lire 60 pages de DAT-G") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    } else {
                        Text(t.title, style = MaterialTheme.typography.headlineSmall)
                        if (t.resumeNote.isNotBlank()) {
                            InfoCard("Point de reprise", t.resumeNote, container = MaterialTheme.colorScheme.secondaryContainer)
                        }
                    }

                    val steps = vm.steps()
                    if (steps.isNotEmpty()) {
                        val (step, seconds) = steps[vm.level]
                        AppCard(container = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                when (vm.level) {
                                    0 -> "Version 2 minutes"
                                    1 -> "Version 30 secondes"
                                    else -> "Simple préparation"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(step, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Rien de plus n'est attendu. Tu peux t'arrêter à tout moment, sans sanction.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            BigButton("Je commence", onClick = { vm.start(step, seconds) })
                            Row {
                                if (vm.level < 2) TextButton(onClick = vm::smaller) { Text("Encore plus petit") }
                                if (vm.level > 0) TextButton(onClick = { vm.level-- }) { Text("Revenir") }
                            }
                        }
                        vm.ladder?.reduced?.let { reduced ->
                            Text("Version réduite possible : $reduced", style = MaterialTheme.typography.bodyMedium)
                        }

                        SectionTitle("Minuteur (facultatif)")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf<Pair<String, Int?>>(
                                "Durée de l'étape" to StartViewModel.STEP_DEFAULT,
                                "Sans minuteur" to null,
                                "10 min" to 600,
                                "25 min" to 1500,
                            ).forEach { (label, v) ->
                                FilterChip(selected = vm.timerSeconds == v, onClick = { vm.timerSeconds = v }, label = { Text(label) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = vm.focus, onCheckedChange = { vm.focus = it })
                            Text("Session de concentration : rappels suspendus pendant l'étape")
                        }
                        Text(
                            "Pour réduire les distractions : mode « Ne pas déranger », un seul onglet ouvert, téléphone retourné.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        var showBefore by remember { mutableStateOf(false) }
                        TextButton(onClick = { showBefore = !showBefore }) {
                            Text(if (showBefore) "Masquer « avant »" else "Avant de commencer (facultatif)")
                        }
                        if (showBefore) {
                            AppCard {
                                OptionalScale("Envie anticipée", vm.anticipated, { vm.anticipated = it })
                                OptionalScale("Effort attendu", vm.expectedEffort, { vm.expectedEffort = it })
                                OptionalScale("Pertinence pour moi", vm.relevance, { vm.relevance = it })
                            }
                        }

                        if (t != null) {
                            SectionTitle("Ajuster la tâche")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SoftButton("Garder cette étape comme 1re étape", onClick = { vm.saveFirstStep(step) })
                                SoftButton("Découper en sous-étapes", onClick = { showSplit = true })
                                SoftButton("Lancer un pomodoro", onClick = { vm.pomodoro { nav.navigateTab(Routes.FOCUS) } })
                                SoftButton("Fiche de la tâche", onClick = { nav.navigate(Routes.task(t.id)) })
                            }
                        }
                    }
                }

                StartViewModel.Phase.EN_COURS -> {
                    Text("En cours", style = MaterialTheme.typography.labelLarge)
                    Text(vm.chosenStep, style = MaterialTheme.typography.headlineSmall)
                    if (vm.total > 0) {
                        Text(
                            "%d:%02d".format(vm.remaining / 60, vm.remaining % 60),
                            fontSize = 56.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LinearProgressIndicator(
                            progress = { if (vm.total == 0) 0f else 1f - vm.remaining.toFloat() / vm.total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (vm.remaining == 0) {
                            Text("Temps écoulé. Tu peux t'arrêter ici, ou continuer si tu en as envie.", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    BigButton("J'ai fait l'étape", onClick = { vm.stop(early = false) })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton("+5 min", onClick = { vm.extend(300) })
                        LightButton("Arrêter (sans sanction)", onClick = { vm.stop(early = true) })
                    }
                }

                StartViewModel.Phase.RETOUR -> {
                    Text(
                        if (vm.stoppedEarly) "Arrêter est un choix valable." else "Étape faite.",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text("Retour facultatif, indépendant de la réussite :", style = MaterialTheme.typography.bodyMedium)
                    AppCard {
                        OptionalScale("Effort réel", vm.actualEffort, { vm.actualEffort = it })
                        OptionalScale("Plaisir réel", vm.actualPleasure, { vm.actualPleasure = it })
                        OptionalScale("Apaisement ou sens", vm.meaning, { vm.meaning = it })
                    }
                    if (vm.task != null) {
                        OutlinedTextField(
                            value = vm.resumeNote,
                            onValueChange = { vm.resumeNote = it.take(300) },
                            label = { Text("Point de reprise : où j'en suis, prochaine étape") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BigButton("Enregistrer", onClick = { vm.finish(markDone = false) })
                    if (vm.task != null) SoftButton("La tâche est terminée", onClick = { vm.finish(markDone = true) }, modifier = Modifier.fillMaxWidth())
                }

                StartViewModel.Phase.TERMINE -> {
                    Text("C'est enregistré.", style = MaterialTheme.typography.headlineSmall)
                    Text("Tu peux t'arrêter là. Démarrer comptait plus que terminer.", style = MaterialTheme.typography.bodyLarge)
                    BigButton("Retour à l'accueil", onClick = { nav.navigateTab(Routes.TODAY) })
                    SoftButton("Encore une petite étape", onClick = vm::again, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (showSplit) {
        val l = vm.ladder
        SplitDialog(
            initial = listOfNotNull(l?.preparation, l?.thirtySeconds, l?.twoMinutes),
            onConfirm = { titles -> vm.split(titles) { showSplit = false } },
            onDismiss = { showSplit = false },
        )
    }
}

@Composable
private fun SplitDialog(initial: List<String>, onConfirm: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val fields = remember { mutableStateListOf<String>().apply { addAll(initial); while (size < 3) add("") } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Découper en sous-étapes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Des étapes très courtes, dans l'ordre. Modifie-les librement.", style = MaterialTheme.typography.bodySmall)
                fields.forEachIndexed { i, v ->
                    OutlinedTextField(value = v, onValueChange = { fields[i] = it.take(120) }, label = { Text("Étape ${i + 1}") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(fields.filter { it.isNotBlank() }) }) { Text("Créer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
