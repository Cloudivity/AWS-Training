package fr.mycopilot.app.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.data.db.CaptureEntity
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.CheckInEntity
import fr.mycopilot.app.data.db.DayStateEntity
import fr.mycopilot.app.data.db.EventEntity
import fr.mycopilot.app.data.db.ExpenseEntity
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.JournalEntity
import fr.mycopilot.app.data.db.NoteEntity
import fr.mycopilot.app.data.db.NoteKind
import fr.mycopilot.app.data.db.ProjectEntity
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.domain.BrainDumpProposal
import fr.mycopilot.app.domain.CheckField
import fr.mycopilot.app.domain.CheckInProposal
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.domain.DayModeProposal
import fr.mycopilot.app.domain.EventProposal
import fr.mycopilot.app.domain.ExpenseProposal
import fr.mycopilot.app.domain.FocusAction
import fr.mycopilot.app.domain.FocusControlProposal
import fr.mycopilot.app.domain.FocusProposal
import fr.mycopilot.app.domain.InboxProposal
import fr.mycopilot.app.domain.JournalProposal
import fr.mycopilot.app.domain.NoteProposal
import fr.mycopilot.app.domain.ParserContext
import fr.mycopilot.app.domain.Proposal
import fr.mycopilot.app.domain.ReminderRuleProposal
import fr.mycopilot.app.domain.SupportModeAdvisor
import fr.mycopilot.app.domain.TaskProposal
import fr.mycopilot.app.domain.VideoProposal
import fr.mycopilot.app.domain.VoiceCommandParser
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.DateButton
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MultiChips
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TimeButton
import fr.mycopilot.app.ui.components.rememberVoiceInput
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Libellé de type et résumé d'une proposition. */
fun describe(p: Proposal): Pair<String, String> = when (p) {
    is TaskProposal -> "Tâche · ${p.space.label}" to (p.title + (p.dueDate?.let { " — ${Dates.relativeDay(it.toEpochDay())}" } ?: "") + (p.dueTime?.let { " à $it" } ?: ""))
    is EventProposal -> "Rendez-vous" to "${p.title} — ${p.date?.let { Dates.relativeDay(it.toEpochDay()) } ?: "?"} ${p.time ?: ""}"
    is FocusProposal -> "Pomodoro" to "${p.minutes ?: 25} min" + (p.goal?.let { " sur « $it »" } ?: "")
    is FocusControlProposal -> "Minuteur" to p.action.label
    is ExpenseProposal -> "Dépense" to "${p.amount ?: "?"} ${p.currency ?: "(devise ?)"} · ${p.category.ifBlank { "sans catégorie" }} · ${Dates.relativeDay(p.date.toEpochDay())}"
    is CheckInProposal -> "Check-in" to (p.values.entries.joinToString(", ") { "${it.key.label} ${it.value}" } + (p.sleepHours?.let { ", sommeil $it h" } ?: ""))
    is NoteProposal -> (if (p.idea) "Idée" else "Note") + (p.projectName?.let { " · projet $it" } ?: "") to p.text
    is ReminderRuleProposal -> "Rappel récurrent" to "« ${p.message} » " + p.days.sorted().joinToString(", ") { dayLabel(it) } + (p.time?.let { " à $it" } ?: "")
    is JournalProposal -> "Journal SelfControl" to p.text + (p.tension?.let { " · tension $it/10" } ?: "")
    is DayModeProposal -> "Mode de journée" to (if (p.minimum) "Mode minimum" else p.context?.label ?: "")
    is VideoProposal -> "Vidéo" to "${p.titleHint.ifBlank { "Vidéo" }} → ${p.collection}"
    is InboxProposal -> "Boîte de réception" to p.text
    is BrainDumpProposal -> "Vide-tête" to p.text.ifBlank { "Tout sortir de la tête, trier ensuite" }
}

fun dayLabel(d: DayOfWeek) = when (d) {
    DayOfWeek.MONDAY -> "lun."; DayOfWeek.TUESDAY -> "mar."; DayOfWeek.WEDNESDAY -> "mer."; DayOfWeek.THURSDAY -> "jeu."
    DayOfWeek.FRIDAY -> "ven."; DayOfWeek.SATURDAY -> "sam."; DayOfWeek.SUNDAY -> "dim."
}

/**
 * Assistant (AI-01, VOICE-02/03/05) : analyse locale de la demande, propositions expliquées et réversibles.
 * Aucune donnée n'est transmise à un service externe (AI-08, AI-09).
 */
@Composable
fun AssistantScreen(nav: NavController, startVoice: Boolean, initialText: String?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val projects by c.db.projects().observe(false).collectAsStateWithLifecycle(emptyList())
    var text by remember { mutableStateOf(initialText ?: "") }
    val proposals = remember { mutableStateListOf<Proposal>() }

    fun analyze() {
        proposals.clear()
        val parsed = VoiceCommandParser.parse(text, ParserContext(Dates.today(), projects.map { it.name }))
        // « Vider ma tête » ouvre directement le vide-tête (simple navigation, rien n'est créé).
        (parsed.singleOrNull() as? BrainDumpProposal)?.let { b ->
            text = ""
            nav.go(if (b.text.isBlank()) "braindump?voice=true" else "braindump?text=${enc(b.text)}")
            return
        }
        proposals.addAll(parsed)
    }

    val voice = rememberVoiceInput("Que voulez-vous faire ?") { spoken -> text = spoken; analyze() }
    LaunchedEffect(Unit) {
        if (startVoice) voice()
        if (!initialText.isNullOrBlank()) analyze()
    }
    LaunchedEffect(projects) { if (text.isNotBlank() && proposals.isEmpty() && initialText != null) analyze() }

    AppScreen("Assistant", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            if (!settings.aiLocalEnabled) {
                SectionCard { Text("L'assistant est désactivé. Toutes les fonctions de base restent utilisables (AI-09).") }
                return@ScrollColumn
            }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                label = { Text("Saisir ou dicter une demande") },
                placeholder = { Text("« Penser à demander le retour SQL jeudi »") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { analyze() }, enabled = text.isNotBlank()) { Text("Analyser") }
                FilledTonalButton(onClick = voice) { Icon(Icons.Default.Mic, null); Text("  Dicter") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                Text("  Analyse locale sur l'appareil : aucune donnée transmise. Rien n'est créé sans votre confirmation.", style = MaterialTheme.typography.bodySmall)
            }
            if (proposals.isEmpty() && text.isNotBlank()) EmptyHint("Appuyez sur « Analyser » pour obtenir des propositions.")
            if (proposals.isEmpty() && text.isBlank()) SectionCard("Exemples") {
                listOf(
                    "Fatigue huit, sommeil cinq, concentration quatre",
                    "Lance un Pomodoro de 25 minutes sur le DAT",
                    "Dépense 45 euros courses aujourd'hui",
                    "Ajoute une idée au projet Citrix : vérifier les droits SQL",
                    "Tous les mardis et jeudis, rappelle-moi de laisser parler les autres à 9 h 30",
                    "J'ai parlé trop fort en réunion ; tension six",
                    "Vider ma tête",
                ).forEach { ex -> TextButton(onClick = { text = ex; analyze() }) { Text("« $ex »") } }
            }
            proposals.toList().forEachIndexed { index, p ->
                ProposalCard(
                    p,
                    onChange = { proposals[index] = it },
                    onConfirm = {
                        scope.launch {
                            val msg = apply(c, p, nav)
                            toast(ctx, msg)
                            proposals.remove(p)
                        }
                    },
                    onDraft = {
                        scope.launch { c.db.captures().upsert(CaptureEntity(text = describe(p).second, source = CaptureSource.VOIX)) }
                        toast(ctx, "Brouillon non classé dans la boîte de réception")
                        proposals.remove(p)
                    },
                    onIgnore = { proposals.remove(p) },
                )
            }
        }
    }
}

@Composable
private fun ProposalCard(p: Proposal, onChange: (Proposal) -> Unit, onConfirm: () -> Unit, onDraft: () -> Unit, onIgnore: () -> Unit) {
    val (type, summary) = describe(p)
    val c = LocalContainer.current
    var duplicate by remember(p) { mutableStateOf(false) }
    if (p is ExpenseProposal && p.amount != null) LaunchedEffect(p.amount, p.date) {
        duplicate = c.db.home().sameDayAmount(p.date.toEpochDay(), p.amount).isNotEmpty()
    }
    val canConfirm = when (p) {
        is ExpenseProposal -> p.amount != null && p.currency != null
        is ReminderRuleProposal -> p.days.isNotEmpty() && p.time != null && p.message.isNotBlank()
        is TaskProposal -> p.title.isNotBlank()
        else -> true
    }
    SectionCard(type) {
        Text(summary, fontWeight = FontWeight.Medium)
        Text("Pourquoi : ${p.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        p.warnings.forEach { w ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.tertiary)
                Text("  $w", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (duplicate) Pill("Doublon potentiel : même montant le même jour", Icons.Default.Warning, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)

        when (p) {
            is TaskProposal -> {
                Field(p.title, { onChange(p.copy(title = it)) }, "Titre")
                DateButton("Échéance", p.dueDate?.toEpochDay()) { d -> onChange(p.copy(dueDate = d?.let { LocalDate.ofEpochDay(it) })) }
                ChoiceChips(Space.entries, p.space, { it.label }) { s -> s?.let { onChange(p.copy(space = it)) } }
            }
            is EventProposal -> {
                Field(p.title, { onChange(p.copy(title = it)) }, "Titre")
                DateButton("Date", p.date?.toEpochDay()) { d -> onChange(p.copy(date = d?.let { LocalDate.ofEpochDay(it) })) }
                TimeButton("Heure", p.time?.let { it.hour * 60 + it.minute }) { m -> onChange(p.copy(time = m?.let { LocalTime.of(it / 60, it % 60) })) }
            }
            is ExpenseProposal -> {
                Field(p.amount?.toString() ?: "", { onChange(p.copy(amount = it.replace(',', '.').toDoubleOrNull())) }, "Montant", number = true)
                ChoiceChips(listOf("EUR", "USD", "GBP"), p.currency, { it }) { onChange(p.copy(currency = it)) }
                Field(p.category, { onChange(p.copy(category = it)) }, "Catégorie")
            }
            is NoteProposal -> Field(p.text, { onChange(p.copy(text = it)) }, "Texte", singleLine = false)
            is ReminderRuleProposal -> {
                Field(p.message, { onChange(p.copy(message = it)) }, "Message")
                MultiChips(DayOfWeek.entries, p.days, { dayLabel(it) }) { d -> onChange(p.copy(days = if (d in p.days) p.days - d else p.days + d)) }
                TimeButton("Heure", p.time?.let { it.hour * 60 + it.minute }) { m -> onChange(p.copy(time = m?.let { LocalTime.of(it / 60, it % 60) })) }
            }
            is JournalProposal -> Field(p.text, { onChange(p.copy(text = it)) }, "Situation", singleLine = false)
            is InboxProposal -> Field(p.text, { onChange(p.copy(text = it)) }, "Texte", singleLine = false)
            is CheckInProposal -> {
                val advice = SupportModeAdvisor.advise(
                    CheckInEntity(fatigue = p.values[CheckField.FATIGUE], sleepQuality = p.values[CheckField.SOMMEIL],
                        energy = p.values[CheckField.ENERGIE], concentration = p.values[CheckField.CONCENTRATION], motivation = p.values[CheckField.MOTIVATION]),
                    c.settings.value.fatigueThreshold,
                )
                Text("Mode proposé : ${advice.mode.label} — ${advice.reason}", style = MaterialTheme.typography.bodySmall)
            }
            else -> Unit
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = onConfirm, enabled = canConfirm) { Text(if (p is FocusProposal) "Démarrer" else "Confirmer") }
            TextButton(onClick = onDraft) { Text("Brouillon") }
            TextButton(onClick = onIgnore) { Text("Ignorer") }
        }
    }
}

/** Applique une proposition confirmée ; propose l'annulation (VOICE-04). */
private suspend fun apply(c: AppContainer, p: Proposal, nav: NavController): String {
    val db = c.db
    return when (p) {
        is TaskProposal -> {
            val id = c.tasks.save(TaskEntity(title = p.title, dueDate = p.dueDate?.toEpochDay(), dueTime = p.dueTime?.let { it.hour * 60 + it.minute }, space = p.space))
            c.undo.offer("Tâche créée") { db.tasks().get(id)?.let { c.tasks.delete(it) } }
            "Tâche créée"
        }
        is EventProposal -> {
            val day = p.date ?: Dates.today()
            val start = Dates.at(day, p.time?.let { it.hour * 60 + it.minute } ?: 9 * 60)
            val e = EventEntity(title = p.title, start = start, end = start + p.durationMin * 60_000L, space = p.space)
            val id = db.events().upsert(e)
            c.reminders.scheduleEvent(e.copy(id = id))
            c.undo.offer("Rendez-vous créé") { db.events().get(id)?.let { db.events().delete(it) } }
            "Rendez-vous ajouté à l'agenda local"
        }
        is FocusProposal -> {
            val projectId = p.projectName?.let { name -> db.projects().all().firstOrNull { it.name == name }?.id }
            val minutes = p.minutes ?: 25
            c.focus.start(p.goal ?: "Session libre", "LIBRE", c.settings.value.focusConfig().copy(focusMin = minutes, totalCycles = 1), projectId = projectId)
            nav.go("focus")
            "Pomodoro de $minutes min démarré"
        }
        is FocusControlProposal -> {
            when (p.action) { FocusAction.PAUSE -> c.focus.pause(); FocusAction.RESUME -> c.focus.resume(); FocusAction.STOP -> c.focus.stop() }
            p.action.label
        }
        is ExpenseProposal -> {
            val id = db.home().upsertExpense(ExpenseEntity(amount = p.amount ?: 0.0, currency = p.currency ?: "EUR", category = p.category, date = p.date.toEpochDay()))
            c.undo.offer("Dépense enregistrée") { db.home().deleteExpense(ExpenseEntity(id = id, amount = 0.0, date = 0)) }
            "Dépense enregistrée"
        }
        is CheckInProposal -> {
            val v = p.values
            val id = db.checkIns().upsert(
                CheckInEntity(
                    motivation = v[CheckField.MOTIVATION], pleasure = v[CheckField.PLAISIR], fatigue = v[CheckField.FATIGUE],
                    concentration = v[CheckField.CONCENTRATION], energy = v[CheckField.ENERGIE], mood = v[CheckField.HUMEUR],
                    sleepQuality = v[CheckField.SOMMEIL], recovery = v[CheckField.RECUPERATION], tension = v[CheckField.TENSION], sleepHours = p.sleepHours,
                )
            )
            c.undo.offer("Check-in enregistré") { db.checkIns().delete(CheckInEntity(id = id)) }
            "Check-in enregistré (sans diagnostic)"
        }
        is NoteProposal -> {
            var projectId: Long? = null
            if (p.projectName != null) {
                projectId = db.projects().all().firstOrNull { it.name.equals(p.projectName, ignoreCase = true) }?.id
                    ?: db.projects().upsert(ProjectEntity(name = p.projectName))
            }
            val id = db.notes().upsert(NoteEntity(title = p.text.take(80), body = p.text, kind = if (p.idea) NoteKind.IDEE else NoteKind.NOTE, space = p.space, projectId = projectId, source = "Dictée"))
            c.undo.offer(if (p.idea) "Idée enregistrée" else "Note enregistrée") { db.notes().get(id)?.let { db.notes().delete(it) } }
            if (p.idea) "Idée ajoutée" else "Note ajoutée"
        }
        is ReminderRuleProposal -> {
            val m = FloatingMessageEntity(
                text = p.message, category = "Personnalisé", enabled = true,
                timeMinutes = p.time?.let { it.hour * 60 + it.minute }, days = p.days.sorted().joinToString(",") { it.value.toString() },
            )
            val id = db.selfControl().upsertMessage(m)
            c.reminders.scheduleFloating(m.copy(id = id))
            c.undo.offer("Rappel créé") { db.selfControl().message(id)?.let { db.selfControl().deleteMessage(it); c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.FLOAT, id) } }
            "Rappel récurrent créé (désactivable dans Messages flottants)"
        }
        is JournalProposal -> {
            val id = db.selfControl().upsertJournal(JournalEntity(note = p.text, context = p.context, tension = p.tension))
            c.undo.offer("Entrée de journal créée") { db.selfControl().journal(id)?.let { db.selfControl().deleteJournal(it) } }
            "Ajouté au journal privé"
        }
        is DayModeProposal -> {
            val today = Dates.today()
            val current = db.checkIns().day(today.toEpochDay()) ?: DayStateEntity(today.toEpochDay(), DayDefaults.contextFor(today, c.settings.value.week))
            db.checkIns().upsertDay(if (p.minimum) current.copy(minimumMode = true) else current.copy(context = p.context ?: current.context))
            c.undo.offer("Mode de journée modifié") { db.checkIns().upsertDay(current) }
            "Mode de journée mis à jour"
        }
        is VideoProposal -> {
            nav.go("videoEdit/0?title=${enc(p.titleHint)}&collection=${enc(p.collection)}&review=${p.reviewDate?.toEpochDay() ?: -1}")
            "Complétez le lien de la vidéo"
        }
        is InboxProposal -> {
            db.captures().upsert(CaptureEntity(text = p.text, source = CaptureSource.VOIX))
            "Rangé dans la boîte de réception"
        }
        is BrainDumpProposal -> {
            nav.go(if (p.text.isBlank()) "braindump?voice=true" else "braindump?text=${enc(p.text)}")
            "Vide-tête ouvert"
        }
    }
}
