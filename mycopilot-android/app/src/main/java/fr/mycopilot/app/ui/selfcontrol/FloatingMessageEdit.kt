package fr.mycopilot.app.ui.selfcontrol

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

private val WEEKDAYS = DayOfWeek.entries.take(5).toSet()
private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/** Les N prochains passages, pour vérifier les réglages avant d'enregistrer. */
fun upcomingFloating(
    m: FloatingMessageEntity, week: Map<DayOfWeek, DayContext>, from: Long, count: Int = 5,
    wholeDay: List<TimeWindow> = FloatingSchedule.ALL_HOURS,
): List<Long> {
    val days = FloatingSchedule.parseDays(m.days)
    val windows = FloatingSchedule.windowsOf(m.windows, m.timeMinutes, m.jitterMin)
    val out = mutableListOf<Long>()
    var t = from
    while (out.size < count) {
        val next = FloatingSchedule.next(
            m.id, days, windows, m.intervalMin, m.randomize, t,
            allowedOn = { d: LocalDate -> m.contextFilter.isBlank() || DayDefaults.contextFor(d, week).name == m.contextFilter },
            wholeDay = wholeDay,
        ) ?: break
        out += next
        t = next
    }
    return out
}

/**
 * Ligne de l'éditeur : un créneau et sa fréquence telle que saisie (le texte peut être incomplet pendant la saisie).
 * [previous] garde les heures d'une plage passée en journée entière, pour les retrouver si on décoche.
 */
private data class Slot(val key: Int, val w: TimeWindow, val repeat: Boolean = false, val everyText: String = "30", val previous: TimeWindow? = null) {
    val everyOk: Boolean get() = w.isFixed || !repeat || FloatingSchedule.isValidInterval(everyText.toIntOrNull())
    fun toWindow(): TimeWindow =
        if (w.isFixed) w.copy(intervalMin = null)
        else w.copy(intervalMin = if (repeat) everyText.toIntOrNull()?.coerceIn(FloatingSchedule.MIN_INTERVAL, FloatingSchedule.MAX_INTERVAL) ?: 0 else 0)
}

private val QUICK_INTERVALS = listOf(15, 30, 45, 60, 90)

/**
 * FLOAT-01/02/04/05 : texte, catégorie, jours, heures fixes, plages horaires ou journée entière (une fois ou à une
 * fréquence en minutes propre à chaque plage, moment légèrement variable), contexte, et affichage en bannière,
 * notification, ou les deux.
 */
@Composable
fun FloatingMessageEditScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    var m by remember { mutableStateOf<FloatingMessageEntity?>(null) }
    var slots by remember { mutableStateOf(listOf<Slot>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val loaded = if (id != 0L) c.db.selfControl().message(id) else null
        val base = loaded ?: FloatingMessageEntity(text = "", category = CATEGORIES.first(), days = "1,2,3,4,5", windows = "600")
        m = base
        slots = FloatingSchedule.windowsOf(base.windows, base.timeMinutes, base.jitterMin).mapIndexed { i, w ->
            val every = w.intervalMin ?: base.intervalMin
            Slot(i, w, repeat = !w.isFixed && every > 0, everyText = if (every > 0) "$every" else "30")
        }
    }
    fun edit(key: Int, f: (Slot) -> Slot) { slots = slots.map { if (it.key == key) f(it) else it } }
    fun add(w: TimeWindow) { slots = slots + Slot((slots.maxOfOrNull { it.key } ?: -1) + 1, w) }
    val waking = FloatingSchedule.wakingHours(settings.quietStartMin, settings.quietEndMin)

    AppScreen(if (id == 0L) "Nouveau message" else "Message flottant", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer le message") }
    }) { padding ->
        val cur = m ?: return@AppScreen
        val days = FloatingSchedule.parseDays(cur.days)
        fun setDays(d: Set<DayOfWeek>) { m = cur.copy(days = FloatingSchedule.formatDays(d)) }
        val windows = slots.map { it.toWindow() }
        val draft = cur.copy(windows = FloatingSchedule.formatWindows(windows), intervalMin = windows.firstOrNull { !it.isFixed }?.intervalMin ?: 0)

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
                if (slots.isEmpty()) EmptyHint("Ajoutez une heure fixe ou une plage horaire.")
                slots.forEach { slot ->
                    key(slot.key) {
                        if (slot.w.isFixed) Row(verticalAlignment = Alignment.CenterVertically) {
                            TimeButton("Heure", slot.w.startMin, Modifier.weight(1f), clearable = false) { v -> v?.let { t -> edit(slot.key) { s -> s.copy(w = TimeWindow(t, t)) } } }
                            IconButton(onClick = { slots = slots - slot }) { Icon(Icons.Default.Delete, "Retirer cette heure") }
                        } else RangeEditor(
                            slot, settings.quietStartMin, settings.quietEndMin, waking,
                            onChange = { f -> edit(slot.key, f) },
                            onAllDay = { on ->
                                edit(slot.key) { s ->
                                    if (on) s.copy(w = TimeWindow.wholeDay(), previous = s.w)
                                    else s.copy(w = s.previous ?: TimeWindow(settings.dayStartMin, maxOf(settings.dayEndMin, settings.dayStartMin + 60)), previous = null)
                                }
                            },
                            onRemove = { slots = slots - slot },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { val s = (windows.filter { !it.allDay }.maxOfOrNull { maxOf(it.startMin, it.endMin) } ?: 540) + 60; add(TimeWindow(s.coerceAtMost(22 * 60), s.coerceAtMost(22 * 60))) }) {
                        Icon(Icons.Default.Add, null); Text(" Heure fixe")
                    }
                    OutlinedButton(onClick = { val s = (windows.filter { !it.allDay }.maxOfOrNull { maxOf(it.startMin, it.endMin) } ?: 540).coerceAtMost(20 * 60); add(TimeWindow(s, (s + 180).coerceAtMost(23 * 60))) }) {
                        Icon(Icons.Default.Add, null); Text(" Plage")
                    }
                }
                if (windows.any { !it.isFixed }) {
                    LabeledSwitch(
                        "Moment légèrement variable", cur.randomize,
                        "Évite l'effet d'habitude : le message arrive à un moment différent, toujours à l'intérieur de la plage.",
                    ) { m = cur.copy(randomize = it) }
                }
                val (perDay, closest) = remember(windows, waking) { FloatingSchedule.dailyLoad(windows, 0, waking) }
                val cap = minOf(settings.floatingMaxPerDay, settings.maxNotificationsPerDay)
                if (perDay > cap) Text(
                    "Jusqu'à $perDay passages par jour, mais " + (
                        if (settings.floatingMaxPerDay <= settings.maxNotificationsPerDay) "$cap messages flottants au plus s'affichent par jour (réglable sur l'écran précédent)"
                        else "$cap notifications au plus s'affichent par jour (Réglages)"
                        ) + " : les suivants seront sautés.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
                if (closest != null && closest < settings.floatingMinGapMin) Text(
                    "Le délai minimum entre deux messages (${settings.floatingMinGapMin} min, réglable sur l'écran précédent) espacera certains passages.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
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
                val next = remember(draft, settings.week, waking) { upcomingFloating(draft.copy(enabled = true), settings.week, System.currentTimeMillis(), wholeDay = waking) }
                if (next.isEmpty()) EmptyHint("Aucun passage prévu dans les 8 prochains jours avec ces réglages.")
                next.forEach { t -> Text("• ${Dates.relativeDay(Dates.epochDayOf(t))} à ${Dates.formatClock(t)}") }
                Text("Les heures silencieuses, le mode Pause, le Focus et le plafond quotidien restent respectés.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(enabled = cur.text.isNotBlank() && days.isNotEmpty() && windows.isNotEmpty() && slots.all { it.everyOk }, onClick = {
                    // Reprise sur le thread principal après Room : toast et navigation.
                    scope.launch(Dispatchers.Main) {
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
            scope.launch(Dispatchers.Main) {
                c.reminders.cancel(ReminderKind.FLOAT, cur.id)
                c.db.selfControl().deleteMessage(cur)
                c.undo.offer("Message supprimé") { c.db.selfControl().upsertMessage(cur); c.reminders.scheduleFloating(cur) }
                nav.popBackStack()
            }
        }, onDismiss = { confirmDelete = false })
    }
}

/** Une plage horaire : heures de début et de fin, ou journée entière, puis sa fréquence en minutes. */
@Composable
private fun RangeEditor(
    slot: Slot, quietStartMin: Int, quietEndMin: Int, waking: List<TimeWindow>,
    onChange: ((Slot) -> Slot) -> Unit, onAllDay: (Boolean) -> Unit, onRemove: () -> Unit,
) {
    val w = slot.w
    val where = if (w.allDay) "dans la journée" else "dans la plage"
    Surface(shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (w.allDay) Column(Modifier.weight(1f)) {
                    Text("Journée entière", style = MaterialTheme.typography.titleSmall)
                    Text(FloatingSchedule.wakingLabel(quietStartMin, quietEndMin) + ".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    TimeButton("De", w.startMin, Modifier.weight(1f), clearable = false) { v ->
                        v ?: return@TimeButton
                        onChange { s -> s.copy(w = w.copy(startMin = v, endMin = maxOf(w.endMin, v + 15).coerceAtMost(FloatingSchedule.LAST_MIN))) }
                    }
                    TimeButton("À", w.endMin, Modifier.weight(1f), clearable = false) { v ->
                        // Une fin avant le début ferait de la plage une heure fixe : on garde au moins 15 minutes.
                        v ?: return@TimeButton
                        onChange { s -> s.copy(w = w.copy(endMin = if (v <= w.startMin) (w.startMin + 15).coerceAtMost(FloatingSchedule.LAST_MIN) else v)) }
                    }
                }
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Retirer cette plage") }
            }
            FilterChip(
                selected = w.allDay, onClick = { onAllDay(!w.allDay) }, label = { Text("Journée entière") },
                leadingIcon = if (w.allDay) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
            )
            Text("Fréquence $where", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !slot.repeat, onClick = { onChange { it.copy(repeat = false) } }, label = { Text("Une fois") })
                FilterChip(selected = slot.repeat, onClick = { onChange { it.copy(repeat = true) } }, label = { Text("Répéter") })
            }
            if (slot.repeat) {
                OutlinedTextField(
                    value = slot.everyText,
                    onValueChange = { t -> onChange { it.copy(everyText = t.filter(Char::isDigit).take(3)) } },
                    label = { Text("Toutes les") },
                    suffix = { Text("min") },
                    singleLine = true,
                    isError = !slot.everyOk,
                    supportingText = {
                        val count = if (slot.everyOk) FloatingSchedule.dailyLoad(listOf(slot.toWindow()), 0, waking).first else 0
                        Text(if (!slot.everyOk) "Entre ${FloatingSchedule.MIN_INTERVAL} et ${FloatingSchedule.MAX_INTERVAL} minutes" else if (count == 1) "1 passage $where" else "$count passages $where")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(240.dp),
                )
                ChoiceChips(QUICK_INTERVALS, slot.everyText.toIntOrNull(), { "$it min" }) { v -> v?.let { n -> onChange { it.copy(everyText = "$n") } } }
            }
        }
    }
}
