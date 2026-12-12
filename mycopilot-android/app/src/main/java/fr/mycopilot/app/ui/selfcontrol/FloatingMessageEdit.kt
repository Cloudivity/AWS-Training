package fr.mycopilot.app.ui.selfcontrol

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.data.db.FloatDisplay
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.domain.FloatingSchedule
import fr.mycopilot.app.domain.TimeWindow
import fr.mycopilot.app.notify.ReminderKind
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MultiChips
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TimeButton
import fr.mycopilot.app.ui.components.toast
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

private val WEEKDAYS = DayOfWeek.entries.take(5).toSet()
private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/** Les N prochains passages, pour vérifier les réglages avant d'enregistrer. */
fun upcomingFloating(m: FloatingMessageEntity, week: Map<DayOfWeek, DayContext>, from: Long, count: Int = 5): List<Long> {
    val days = FloatingSchedule.parseDays(m.days)
    val windows = FloatingSchedule.windowsOf(m.windows, m.timeMinutes, m.jitterMin)
    val out = mutableListOf<Long>()
    var t = from
    while (out.size < count) {
        val next = FloatingSchedule.next(
            m.id, days, windows, m.intervalMin, m.randomize, t,
            allowedOn = { d: LocalDate -> m.contextFilter.isBlank() || DayDefaults.contextFor(d, week).name == m.contextFilter },
        ) ?: break
        out += next
        t = next
    }
    return out
}

/**
 * FLOAT-01/02/04/05 : texte, catégorie, jours, heures fixes ou plages horaires (une fois ou à intervalle, moment
 * légèrement variable), contexte, et affichage en bannière, notification, ou les deux.
 */
@Composable
fun FloatingMessageEditScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    var m by remember { mutableStateOf<FloatingMessageEntity?>(null) }
    var windows by remember { mutableStateOf(listOf<TimeWindow>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val loaded = if (id != 0L) c.db.selfControl().message(id) else null
        val base = loaded ?: FloatingMessageEntity(text = "", category = CATEGORIES.first(), days = "1,2,3,4,5", windows = "600")
        m = base
        windows = FloatingSchedule.windowsOf(base.windows, base.timeMinutes, base.jitterMin)
    }

    AppScreen(if (id == 0L) "Nouveau message" else "Message flottant", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer le message") }
    }) { padding ->
        val cur = m ?: return@AppScreen
        val days = FloatingSchedule.parseDays(cur.days)
        fun setDays(d: Set<DayOfWeek>) { m = cur.copy(days = FloatingSchedule.formatDays(d)) }
        val draft = cur.copy(windows = FloatingSchedule.formatWindows(windows))

        ScrollColumn(padding) {
            Field(cur.text, { if (it.length <= 80) m = cur.copy(text = it) }, "Texte court (80 caractères max)")
            ChoiceChips(CATEGORIES, cur.category, { it }) { it?.let { k -> m = cur.copy(category = k) } }

            SectionCard("Jours") {
                MultiChips(DayOfWeek.entries, days, { DAY_LABELS[it.value - 1] }) { d -> setDays(if (d in days) days - d else days + d) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { setDays(WEEKDAYS) }) { Text("En semaine") }
                    TextButton(onClick = { setDays(WEEKEND) }) { Text("Week-end") }
                    TextButton(onClick = { setDays(DayOfWeek.entries.toSet()) }) { Text("Tous") }
                }
                if (days.isEmpty()) Text("Choisissez au moins un jour.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            SectionCard("Heures et plages horaires") {
                if (windows.isEmpty()) EmptyHint("Ajoutez une heure fixe ou une plage horaire.")
                windows.forEachIndexed { i, w ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TimeButton(if (w.isFixed) "Heure" else "De", w.startMin, Modifier.weight(1f)) { v ->
                            v ?: return@TimeButton
                            windows = windows.toMutableList().also { l -> l[i] = if (w.isFixed) TimeWindow(v, v) else TimeWindow(v, maxOf(w.endMin, v + 15).coerceAtMost(23 * 60 + 59)) }
                        }
                        if (!w.isFixed) TimeButton("À", w.endMin, Modifier.weight(1f)) { v ->
                            // Sans heure de fin, la plage redevient une heure fixe.
                            windows = windows.toMutableList().also { l -> l[i] = if (v == null || v <= w.startMin) TimeWindow(w.startMin, w.startMin) else TimeWindow(w.startMin, v) }
                        }
                        IconButton(onClick = { windows = windows.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Default.Close, "Retirer ce créneau") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { val s = (windows.maxOfOrNull { maxOf(it.startMin, it.endMin) } ?: 540) + 60; windows = windows + TimeWindow(s.coerceAtMost(22 * 60), s.coerceAtMost(22 * 60)) }) {
                        Icon(Icons.Default.Add, null); Text(" Heure fixe")
                    }
                    OutlinedButton(onClick = { val s = (windows.maxOfOrNull { maxOf(it.startMin, it.endMin) } ?: 540).coerceAtMost(20 * 60); windows = windows + TimeWindow(s, (s + 180).coerceAtMost(23 * 60)) }) {
                        Icon(Icons.Default.Add, null); Text(" Plage")
                    }
                }
                if (windows.any { !it.isFixed }) {
                    Text("Dans les plages", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(FloatingSchedule.INTERVALS, cur.intervalMin, { FloatingSchedule.intervalLabel(it) }) { it?.let { v -> m = cur.copy(intervalMin = v) } }
                    LabeledSwitch(
                        "Moment légèrement variable", cur.randomize,
                        "Évite l'effet d'habitude : le message arrive à un moment différent, toujours à l'intérieur de la plage.",
                    ) { m = cur.copy(randomize = it) }
                    if (cur.intervalMin in 1 until settings.floatingMinGapMin) Text(
                        "Le délai minimum entre deux messages (${settings.floatingMinGapMin} min, réglable sur l'écran précédent) espacera certains passages.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }

            SectionCard("Affichage") {
                ChoiceChips(FloatDisplay.entries, cur.display, { it.label }) { it?.let { d -> m = cur.copy(display = d) } }
                Text(cur.display.hint, style = MaterialTheme.typography.bodySmall)
                Text("Sur l'écran verrouillé, le texte de la notification reste masqué.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SectionCard("Contexte") {
                ChoiceChips(DayContext.entries, cur.contextFilter.takeIf { it.isNotBlank() }?.let { runCatching { DayContext.valueOf(it) }.getOrNull() }, { it.label }, allowDeselect = true) {
                    m = cur.copy(contextFilter = it?.name ?: "")
                }
                Text(if (cur.contextFilter.isBlank()) "Tous les contextes." else "Seulement les jours de ce type (semaine type ou choix du jour sur « Aujourd'hui »).", style = MaterialTheme.typography.bodySmall)
            }

            SectionCard("Prochains passages") {
                val next = remember(draft, settings.week) { upcomingFloating(draft.copy(enabled = true), settings.week, System.currentTimeMillis()) }
                if (next.isEmpty()) EmptyHint("Aucun passage prévu dans les 8 prochains jours avec ces réglages.")
                next.forEach { t -> Text("• ${Dates.relativeDay(Dates.epochDayOf(t))} à ${Dates.formatClock(t)}") }
                Text("Les heures silencieuses, le mode Pause, le Focus et le plafond quotidien restent respectés.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(enabled = cur.text.isNotBlank() && days.isNotEmpty() && windows.isNotEmpty(), onClick = {
                    scope.launch {
                        val toSave = draft.copy(text = cur.text.trim(), timeMinutes = windows.first().startMin, jitterMin = 0)
                        val newId = c.db.selfControl().upsertMessage(toSave).let { if (it <= 0) toSave.id else it }
                        c.reminders.scheduleFloating(toSave.copy(id = newId))
                        toast(ctx, if (toSave.enabled) "Message enregistré" else "Message enregistré (désactivé : activez-le dans la liste)")
                        nav.popBackStack()
                    }
                }) { Text("Enregistrer") }
                OutlinedButton(enabled = cur.text.isNotBlank(), onClick = {
                    c.reminders.showFloating(cur.id.takeIf { it != 0L }, cur.text.trim(), preview = true, display = cur.display, title = cur.category)
                }) { Text("Tester") }
            }
        }
    }

    if (confirmDelete) m?.let { cur ->
        ConfirmDialog("Supprimer ce message ?", "« ${cur.text} »", "Supprimer", onConfirm = {
            scope.launch {
                c.reminders.cancel(ReminderKind.FLOAT, cur.id)
                c.db.selfControl().deleteMessage(cur)
                c.undo.offer("Message supprimé") { c.db.selfControl().upsertMessage(cur); c.reminders.scheduleFloating(cur) }
                nav.popBackStack()
            }
        }, onDismiss = { confirmDelete = false })
    }
}
