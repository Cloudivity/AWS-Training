package fr.mycopilot.app.ui.neuro

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.domain.SupportModeAdvisor
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch

/** NC-04/05/06/07 : modes adaptatifs explicables et tendances descriptives. */
@Composable
fun NeuroScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val todayEpoch = Dates.todayEpoch()
    val latest by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    val dayState by c.db.checkIns().observeDay(todayEpoch).collectAsStateWithLifecycle(null)
    val since = remember { System.currentTimeMillis() - 30L * 86_400_000 }
    val checkIns by remember { c.db.checkIns().observeSince(since) }.collectAsStateWithLifecycle(emptyList())
    var period by remember { mutableIntStateOf(7) }

    val todayCheckIn = latest?.takeIf { Dates.epochDayOf(it.at) == todayEpoch }
    val advice = SupportModeAdvisor.advise(todayCheckIn, settings.fatigueThreshold)

    fun setMode(mode: SupportMode?) = scope.launch {
        val cur = c.db.checkIns().day(todayEpoch) ?: DayStateEntity(todayEpoch, DayDefaults.contextFor(Dates.today(), settings.week))
        c.db.checkIns().upsertDay(cur.copy(support = mode, minimumMode = mode == SupportMode.PRESERVATION || cur.minimumMode && mode != null))
        c.db.history().insert(HistoryEntity(entityType = "day", entityId = todayEpoch, text = "Mode d'accompagnement : ${mode?.label ?: "proposition automatique"}"))
    }

    AppScreen("NeuroCompass", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard("Aujourd'hui") {
                val chosen = dayState?.support
                Text("Mode proposé : ${advice.mode.label}", fontWeight = FontWeight.SemiBold)
                Text("Pourquoi : ${advice.reason}", style = MaterialTheme.typography.bodySmall)
                Text(advice.blocks, style = MaterialTheme.typography.bodySmall)
                if (chosen != null) Text("Mode choisi : ${chosen.label} — ${chosen.description}", color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { setMode(advice.mode) }) { Text("Accepter") }
                    OutlinedButton(onClick = { setMode(SupportMode.PRESERVATION) }) { Text("Réduire") }
                    OutlinedButton(onClick = { setMode(null) }) { Text("Reporter") }
                    TextButton(onClick = { setMode(SupportMode.PROGRESSION_DOUCE.takeIf { advice.mode != it } ?: SupportMode.CONSOLIDATION) }) { Text("Refuser") }
                }
                Text("Choix manuel", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(SupportMode.entries, chosen, { it.label }, allowDeselect = true) { setMode(it) }
                if (chosen == SupportMode.PAUSE) TextButton(onClick = { nav.go("help") }) { Text("Accéder à l'aide humaine") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { nav.go("checkin") }) { Icon(Icons.Default.Add, null); Text(" Check-in") }
                OutlinedButton(onClick = { nav.go("habits") }) { Text("Habitudes") }
                SupportModeAdvisor.suggestedFocusMinutes(dayState?.support ?: advice.mode).lastOrNull()?.let { m ->
                    OutlinedButton(onClick = { nav.go("focus?minutes=$m") }) { Text("Bloc $m min") }
                }
            }

            SectionCard("Tendances (descriptives)") {
                ChoiceChips(listOf(7, 30), period, { "$it jours" }) { it?.let { p -> period = p } }
                val from = System.currentTimeMillis() - period * 86_400_000L
                val window = checkIns.filter { it.at >= from }
                Text("${window.size} check-in(s) sur $period jours", style = MaterialTheme.typography.bodySmall)
                listOf<Pair<String, (CheckInEntity) -> Number?>>(
                    "Motivation" to { it.motivation }, "Plaisir" to { it.pleasure }, "Fatigue" to { it.fatigue },
                    "Concentration" to { it.concentration }, "Énergie" to { it.energy }, "Humeur" to { it.mood },
                    "Sommeil (qualité)" to { it.sleepQuality }, "Sommeil (heures)" to { it.sleepHours }, "Tension" to { it.tension },
                ).forEach { (label, get) ->
                    val values = window.mapNotNull { get(it)?.toDouble() }
                    val missing = window.size - values.size
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        if (values.isEmpty()) Text("—", style = MaterialTheme.typography.bodySmall)
                        else {
                            LinearProgressIndicator(progress = { (values.average() / if (label == "Sommeil (heures)") 12.0 else 10.0).toFloat().coerceIn(0f, 1f) }, Modifier.width(90.dp))
                            Text("  %.1f".format(values.average()), fontWeight = FontWeight.SemiBold)
                        }
                        if (missing > 0 && values.isNotEmpty()) Text("  ($missing manquant${if (missing > 1) "s" else ""})", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text("Description de vos déclarations : aucune causalité ni diagnostic.", style = MaterialTheme.typography.bodySmall)
            }

            SectionCard("Derniers check-ins") {
                if (checkIns.isEmpty()) EmptyHint("Aucun check-in sur 30 jours.")
                checkIns.takeLast(10).reversed().forEach { ci ->
                    val parts = listOfNotNull(
                        ci.motivation?.let { "motiv. $it" }, ci.fatigue?.let { "fatigue $it" }, ci.energy?.let { "énergie $it" },
                        ci.sleepQuality?.let { "sommeil $it" }, ci.tension?.let { "tension $it" },
                    )
                    Text("${Dates.formatDateTime(ci.at)} — ${parts.joinToString(", ").ifBlank { "note seule" }}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** NC-01 : check-in en moins de 60 secondes, tous champs facultatifs (absent ≠ 0). */
@Composable
fun CheckInScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var ci by remember { mutableStateOf(CheckInEntity()) }
    var sleepHours by remember { mutableStateOf("") }
    var distress by remember { mutableStateOf(false) }

    AppScreen("Check-in", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            Text("Tout est facultatif. Touchez une valeur pour la choisir, à nouveau pour l'effacer.", style = MaterialTheme.typography.bodySmall)
            ScaleInput("Motivation", ci.motivation) { ci = ci.copy(motivation = it) }
            ScaleInput("Plaisir ressenti", ci.pleasure) { ci = ci.copy(pleasure = it) }
            ScaleInput("Fatigue", ci.fatigue) { ci = ci.copy(fatigue = it) }
            ScaleInput("Concentration", ci.concentration) { ci = ci.copy(concentration = it) }
            ScaleInput("Énergie", ci.energy) { ci = ci.copy(energy = it) }
            ScaleInput("Humeur", ci.mood) { ci = ci.copy(mood = it) }
            ScaleInput("Qualité du sommeil", ci.sleepQuality) { ci = ci.copy(sleepQuality = it) }
            Field(sleepHours, { sleepHours = it.replace(',', '.') }, "Durée de sommeil (heures)", number = true)
            ScaleInput("Récupération", ci.recovery) { ci = ci.copy(recovery = it) }
            ScaleInput("Tension", ci.tension) { ci = ci.copy(tension = it) }
            Row {
                Field(ci.note, { ci = ci.copy(note = it) }, "Note", Modifier.weight(1f), singleLine = false)
                MicButton("Comment allez-vous ?") { s -> ci = ci.copy(note = (ci.note + " " + s).trim()) }
            }
            SectionCard(container = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)) {
                LabeledSwitch("Je traverse une détresse importante", distress, "Met l'application en pause et affiche l'aide humaine disponible.") { distress = it }
            }
            Button(onClick = {
                scope.launch {
                    c.db.checkIns().upsert(ci.copy(at = System.currentTimeMillis(), sleepHours = sleepHours.toFloatOrNull()))
                    if (distress) {
                        val today = Dates.todayEpoch()
                        val cur = c.db.checkIns().day(today) ?: DayStateEntity(today, DayDefaults.contextFor(Dates.today(), c.settings.value.week))
                        c.db.checkIns().upsertDay(cur.copy(support = SupportMode.PAUSE, minimumMode = true))
                        c.settings.update { it.copy(pauseUntil = System.currentTimeMillis() + 24 * 3_600_000L) }
                        nav.popBackStack(); nav.go("help")
                    } else nav.popBackStack()
                }
            }, Modifier.fillMaxWidth()) { Text("Enregistrer") }
        }
    }
}

/** HAB-01..04 : catalogue filtrable, activation, essais journalisés, sans série punitive. */
@Composable
fun HabitsScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val habits by c.db.habits().observe().collectAsStateWithLifecycle(emptyList())
    val since = remember { System.currentTimeMillis() - 7L * 86_400_000 }
    val logs by remember { c.db.habits().observeLogsSince(since) }.collectAsStateWithLifecycle(emptyList())
    var domain by remember { mutableStateOf<String?>(null) }
    var energy by remember { mutableStateOf<Energy?>(null) }
    var evidence by remember { mutableStateOf<EvidenceLevel?>(null) }
    var maxMin by remember { mutableStateOf<Int?>(null) }
    var activeOnly by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Long?>(null) }

    AppScreen("Habitudes", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            FilterChip(activeOnly, { activeOnly = !activeOnly }, label = { Text("Mes habitudes actives") })
            ChoiceChips(habits.map { it.domain }.distinct(), domain, { it }, allowDeselect = true) { domain = it }
            ChoiceChips(Energy.entries, energy, { "Énergie " + it.label.lowercase() }, allowDeselect = true) { energy = it }
            ChoiceChips(listOf(2, 5, 15), maxMin, { "≤ $it min" }, allowDeselect = true) { maxMin = it }
            ChoiceChips(EvidenceLevel.entries, evidence, { it.label }, allowDeselect = true) { evidence = it }
            val visible = habits.filter { h ->
                (!activeOnly || h.active) && (domain == null || h.domain == domain) && (energy == null || h.energy == energy) &&
                    (evidence == null || h.evidence == evidence) && (maxMin == null || h.minMinutes <= maxMin!!)
            }
            if (visible.isEmpty()) EmptyHint("Aucune habitude ne correspond.")
            visible.forEach { h ->
                val week = logs.filter { it.habitId == h.id }
                SectionCard(h.name, modifier = Modifier.clickable { expanded = if (expanded == h.id) null else h.id }, trailing = {
                    Switch(h.active, { a ->
                        scope.launch {
                            c.db.habits().upsert(h.copy(active = a))
                            c.db.history().insert(HistoryEntity(entityType = "habit", entityId = h.id, text = if (a) "Habitude activée" else "Habitude désactivée"))
                        }
                    })
                }) {
                    Text("${h.domain} · ${h.minMinutes}–${h.maxMinutes} min · ${h.evidence.label}", style = MaterialTheme.typography.bodySmall)
                    if (expanded == h.id) {
                        if (h.description.isNotBlank()) Text(h.description)
                        KeyValue("Déclencheur", h.trigger)
                        KeyValue("Version courte", "${h.minMinutes} min")
                        KeyValue("Substitution", h.substitution)
                        KeyValue("Limites", h.limits)
                        KeyValue("Source", h.source)
                        if (h.active) {
                            Text("Cadence", style = MaterialTheme.typography.labelLarge)
                            ChoiceChips(listOf("Quotidienne", "Jours ouvrés", "3 fois / semaine", "Libre"), h.cadence.ifBlank { null }, { it }, allowDeselect = true) { cad ->
                                scope.launch { c.db.habits().upsert(h.copy(cadence = cad ?: "")) }
                            }
                            Text("Moment de la routine", style = MaterialTheme.typography.labelLarge)
                            ChoiceChips(listOf("Lever", "Préparation", "Travail", "Retour", "Famille", "Coucher"), h.routineSlot.ifBlank { null }, { it }, allowDeselect = true) { slot ->
                                scope.launch { c.db.habits().upsert(h.copy(routineSlot = slot ?: "")) }
                            }
                        }
                    }
                    if (h.active) {
                        Text("7 derniers jours : ${week.count { it.done }} essai(s)" + if (week.any { it.shortVersion }) ", dont ${week.count { it.shortVersion }} en version courte" else "",
                            style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = { scope.launch { c.db.habits().upsertLog(HabitLogEntity(habitId = h.id, done = true)) } }, label = { Text("Fait") })
                            AssistChip(onClick = { scope.launch { c.db.habits().upsertLog(HabitLogEntity(habitId = h.id, done = true, shortVersion = true)) } }, label = { Text("Version courte") })
                            AssistChip(onClick = { scope.launch { c.db.habits().upsertLog(HabitLogEntity(habitId = h.id, done = false, note = "Pas aujourd'hui")) } }, label = { Text("Pas aujourd'hui") })
                            AssistChip(onClick = {
                                scope.launch {
                                    c.db.habits().upsertLog(HabitLogEntity(habitId = h.id, done = false, note = "Inconfort : arrêt"))
                                    c.db.habits().upsert(h.copy(active = false))
                                }
                            }, label = { Text("Inconfort : arrêter") })
                        }
                    }
                }
            }
            Text("Aucune série ni pénalité : chaque essai compte, sauter un jour est normal.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
