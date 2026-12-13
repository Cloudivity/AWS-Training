package fr.mycopilot.app.ui.activation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.ActivityCategory
import fr.mycopilot.app.data.db.ActivityEntity
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.domain.ActivityPicker
import fr.mycopilot.app.domain.ActivityStats
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.EnergyLevel
import fr.mycopilot.app.domain.ExperienceInsights
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val DURATIONS = listOf(1, 5, 15)

fun statsLine(s: ActivityStats?): String = when {
    s == null || s.avgActual == null -> "Jamais noté : à découvrir"
    else -> "Vécu en moyenne ${ExperienceInsights.fmt(s.avgActual)}/10 (${s.count} fois)"
}

/**
 * Menu d'activités : de petites choses classées par durée et énergie, à faire même sans envie.
 * « Proposez-moi quelque chose » tire au sort en tenant compte du plaisir réellement vécu et de la nouveauté.
 */
@Composable
fun MenuScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val activities by c.db.activation().observeActivities().collectAsStateWithLifecycle(emptyList())
    val experiences by c.db.activation().observeExperiences().collectAsStateWithLifecycle(emptyList())
    val latest by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    val todayCheck = latest?.takeIf { Dates.epochDayOf(it.at) == Dates.todayEpoch() }
    val fromCheckIn = EnergyLevel.from(todayCheck)

    var energy by remember(fromCheckIn) { mutableStateOf(fromCheckIn) }
    var maxMinutes by remember { mutableStateOf<Int?>(null) }
    var category by remember { mutableStateOf<ActivityCategory?>(null) }
    var suggestion by remember { mutableStateOf<ActivityEntity?>(null) }
    val refused = remember { mutableStateOf(setOf<Long>()) }
    var betOn by remember { mutableStateOf<ActivityEntity?>(null) }
    var editing by remember { mutableStateOf<ActivityEntity?>(null) }

    val stats = remember(experiences) { ExperienceInsights.statsByActivity(experiences) }
    val shown = ActivityPicker.filter(activities, energy, maxMinutes, category)

    fun propose() {
        val next = ActivityPicker.pick(shown, stats, refused.value + listOfNotNull(suggestion?.id), System.currentTimeMillis())
        if (next == null) toast(ctx, "Aucune activité avec ces filtres : élargissez-les.") else suggestion = next
    }

    AppScreen(
        "Menu d'activités", onBack = { nav.popBackStack() },
        actions = { IconButton(onClick = { nav.go("experiences") }) { Icon(Icons.Default.Insights, "Prévu / vécu") } },
        fab = { FloatingActionButton(onClick = { editing = ActivityEntity(title = "") }) { Icon(Icons.Default.Add, "Nouvelle activité") } },
    ) { padding ->
        ScrollColumn(padding) {
            Text("De petites choses, même sans envie : l'envie vient souvent après avoir commencé, pas avant.", style = MaterialTheme.typography.bodyMedium)
            PendingExperiencesCard(compact = true)

            SectionCard("Ce qui vous va maintenant") {
                Text("Énergie" + (fromCheckIn?.let { " (check-in : ${it.label.lowercase()})" } ?: ""), style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Energy.entries, energy, { it.label }, allowDeselect = true) { energy = it }
                Text("Durée", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(DURATIONS, maxMinutes, { if (it == 1) "1 min" else "≤ $it min" }, allowDeselect = true) { maxMinutes = it }
                Text("Envie de…", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(ActivityCategory.entries, category, { it.label }, allowDeselect = true) { category = it }
            }

            Button(onClick = { propose() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Default.Casino, null); Text("  Proposez-moi quelque chose")
            }

            suggestion?.let { s ->
                SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
                    Text("${s.category.label} · ${s.minutes} min", style = MaterialTheme.typography.labelLarge)
                    Text(s.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (s.hint.isNotBlank()) Text(s.hint)
                    Text(statsLine(stats[s.id]), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { betOn = s }) { Text("Je le fais") }
                        OutlinedButton(onClick = { refused.value = refused.value + s.id; propose() }) { Text("Pas ça") }
                    }
                }
            }

            SectionCard("Activités (${shown.size})") {
                if (activities.isEmpty()) {
                    EmptyHint("Le menu est vide.")
                    TextButton(onClick = { scope.launch(Dispatchers.Main) { toast(ctx, "${c.activation.restoreDefaultActivities()} activité(s) ajoutée(s)") } }) { Text("Ajouter les suggestions de départ") }
                } else if (shown.isEmpty()) EmptyHint("Aucune activité avec ces filtres.")
                shown.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { betOn = a }.heightIn(min = 44.dp), verticalArrangement = Arrangement.Center) {
                            Text(a.title, fontWeight = FontWeight.Medium)
                            Text("${a.minutes} min · ${a.category.label} · ${statsLine(stats[a.id])}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editing = a }) { Icon(Icons.Default.Edit, "Modifier ${a.title}") }
                    }
                }
            }
            TextButton(onClick = { scope.launch(Dispatchers.Main) { toast(ctx, "${c.activation.restoreDefaultActivities()} activité(s) ajoutée(s)") } }) {
                Text("Remettre les suggestions de départ manquantes")
            }
            Text(" ", modifier = Modifier.heightIn(min = 64.dp))
        }
    }

    betOn?.let { a ->
        BetDialog(a.title, "C'est parti", onBet = { p, e ->
            scope.launch(Dispatchers.Main) {
                c.activation.bet(a.title, p, e, a.minutes, activity = a)
                toast(ctx, "C'est parti. « Comment c'était ? » dans ${a.minutes + 2} min environ.")
            }
            betOn = null; suggestion = null
        }, onDismiss = { betOn = null })
    }
    editing?.let { a -> ActivityEditDialog(a) { editing = null } }
}

@Composable
private fun ActivityEditDialog(initial: ActivityEntity, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var a by remember { mutableStateOf(initial) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Nouvelle activité" else "Activité") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(a.title, { a = a.copy(title = it) }, "Activité", Modifier.weight(1f))
                    MicButton("Quelle activité ?") { a = a.copy(title = it) }
                }
                Text("Famille", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(ActivityCategory.entries, a.category, { it.label }) { it?.let { cat -> a = a.copy(category = cat) } }
                Text("Durée", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(1, 2, 5, 10, 15, 30), a.minutes, { "$it min" }) { it?.let { m -> a = a.copy(minutes = m) } }
                Text("Énergie nécessaire", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Energy.entries, a.energy, { it.label }) { it?.let { e -> a = a.copy(energy = e) } }
                Field(a.hint, { a = a.copy(hint = it) }, "Astuce (facultatif)")
                if (initial.id != 0L) LabeledSwitch("Masquer du menu", a.archived) { a = a.copy(archived = it) }
            }
        },
        confirmButton = {
            Button(enabled = a.title.isNotBlank(), onClick = { scope.launch(Dispatchers.Main) { c.db.activation().upsertActivity(a.copy(title = a.title.trim())); onDismiss() } }) { Text("Enregistrer") }
        },
        dismissButton = {
            Row {
                if (initial.id != 0L) TextButton(onClick = { confirmDelete = true }) { Text("Supprimer") }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        },
    )
    if (confirmDelete) ConfirmDialog("Supprimer l'activité ?", "Les expériences déjà notées restent dans l'historique.", "Supprimer",
        onConfirm = { scope.launch(Dispatchers.Main) { c.db.activation().deleteActivity(initial); onDismiss() } }, onDismiss = { confirmDelete = false })
}
