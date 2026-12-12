package fr.mycopilot.app.ui.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch
import java.time.LocalDate

/** DASH-06 : bilan (jour / semaine), sans dette de productivité. */
@Composable
fun ReviewScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var week by remember { mutableStateOf(false) }
    val todayEpoch = Dates.todayEpoch()
    val fromDay = if (week) todayEpoch - 6 else todayEpoch
    val from = Dates.at(LocalDate.ofEpochDay(fromDay), 0)
    val to = Dates.at(LocalDate.ofEpochDay(todayEpoch + 1), 0)
    val done by remember(week) { c.db.tasks().observeCompletedBetween(from, to) }.collectAsStateWithLifecycle(emptyList())
    val focus by remember(week) { c.db.focus().observeSince(from) }.collectAsStateWithLifecycle(emptyList())
    val open by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val blockers by c.db.projects().observeOpenBlockers().collectAsStateWithLifecycle(emptyList())
    val checkIns by remember(week) { c.db.checkIns().observeSince(from) }.collectAsStateWithLifecycle(emptyList())
    val dayState by c.db.checkIns().observeDay(todayEpoch).collectAsStateWithLifecycle(null)
    var note by remember(dayState?.closingNote) { mutableStateOf(dayState?.closingNote.orEmpty()) }
    var firstStep by remember(dayState?.firstStepTomorrow) { mutableStateOf(dayState?.firstStepTomorrow.orEmpty()) }

    AppScreen("Bilan") { padding ->
        ScrollColumn(padding) {
            ChoiceChips(listOf(false, true), week, { if (it) "7 derniers jours" else "Aujourd'hui" }) { it?.let { w -> week = w } }

            SectionCard("Ce qui a été fait") {
                if (done.isEmpty()) EmptyHint("Aucune tâche terminée sur la période — ce n'est pas une dette.")
                done.forEach { t -> Text("✓ ${t.title}", Modifier.clickable { nav.go("task/${t.id}") }) }
            }

            SectionCard("Concentration") {
                val finished = focus.filter { it.status != FocusStatus.EN_COURS }
                val minutes = finished.sumOf { it.focusSeconds } / 60
                KeyValue("Sessions", "${finished.size}")
                KeyValue("Temps de concentration réel", Dates.formatDuration(minutes * 60))
                KeyValue("Prévu", Dates.formatDuration(finished.sumOf { it.plannedFocusMin.toLong() * it.plannedCycles } * 60))
                val interruptions = finished.sumOf { it.interruptions }
                if (interruptions > 0) KeyValue("Distractions capturées", "$interruptions")
                finished.mapNotNull { it.nextStep.ifBlank { null } }.lastOrNull()?.let { KeyValue("Dernier point de reprise", it) }
            }

            SectionCard("Engagements ouverts") {
                val waiting = open.filter { it.status == TaskStatus.EN_ATTENTE }
                val overdue = open.filter { (it.dueDate ?: Long.MAX_VALUE) < todayEpoch }
                val postponed = open.filter { it.postponeCount >= 3 }
                KeyValue("En attente d'un tiers", "${waiting.size}")
                waiting.take(5).forEach { Text("• ${it.title}" + if (it.waitingFor.isNotBlank()) " (${it.waitingFor})" else "", Modifier.clickable { nav.go("task/${it.id}") }) }
                if (overdue.isNotEmpty()) KeyValue("Échéance dépassée", "${overdue.size} — à replanifier ou abandonner sans culpabilité")
                if (postponed.isNotEmpty()) {
                    Text("Reportées 3 fois ou plus : découper, déléguer ou abandonner ?", style = MaterialTheme.typography.bodySmall)
                    postponed.take(5).forEach { Text("• ${it.title}", Modifier.clickable { nav.go("task/${it.id}") }) }
                }
                if (blockers.isNotEmpty()) KeyValue("Blocages projet ouverts", "${blockers.size}")
            }

            if (checkIns.isNotEmpty()) SectionCard("État déclaré") {
                fun avg(get: (CheckInEntity) -> Int?) = checkIns.mapNotNull(get).takeIf { it.isNotEmpty() }?.average()
                avg { it.energy }?.let { KeyValue("Énergie moyenne", "%.1f / 10".format(it)) }
                avg { it.fatigue }?.let { KeyValue("Fatigue moyenne", "%.1f / 10".format(it)) }
                avg { it.mood }?.let { KeyValue("Humeur moyenne", "%.1f / 10".format(it)) }
            }

            if (!week) SectionCard("Clôturer la journée") {
                if (dayState?.closed == true) Text("Journée clôturée.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Field(note, { note = it }, "Une phrase sur la journée (facultatif)", singleLine = false)
                Field(firstStep, { firstStep = it }, "Premier pas de demain (facultatif)")
                Button(onClick = {
                    scope.launch {
                        val cur = c.db.checkIns().day(todayEpoch) ?: DayStateEntity(todayEpoch, DayDefaults.contextFor(Dates.today(), c.settings.value.week))
                        c.db.checkIns().upsertDay(cur.copy(closed = true, closingNote = note, firstStepTomorrow = firstStep))
                        if (firstStep.isNotBlank() && cur.firstStepTomorrow != firstStep) {
                            c.tasks.save(TaskEntity(title = firstStep, dueDate = todayEpoch + 1, priorityDay = todayEpoch + 1, firstStep = firstStep))
                        }
                        toast(nav.context, "Bonne soirée")
                    }
                }) { Text(if (dayState?.closed == true) "Mettre à jour" else "Clôturer") }
            }
            OutlinedButton(onClick = { nav.go("activity") }) { Text("Journal des actions automatiques") }
        }
    }
}
