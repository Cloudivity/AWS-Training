package fr.mycopilot.app.ui.health

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch

/** HEALTH-01/02/04/05 : carnet privé, protégé, sans interprétation médicale. */
@Composable
fun HealthScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by c.db.health().observe().collectAsStateWithLifecycle(emptyList())
    val treatments by c.db.health().observeTreatments().collectAsStateWithLifecycle(emptyList())
    val weights by c.db.measures().observeWeights().collectAsStateWithLifecycle(emptyList())
    val labTests by c.db.measures().observeTests().collectAsStateWithLifecycle(emptyList())
    val panels by c.db.measures().observePanels().collectAsStateWithLifecycle(emptyList())
    var filter by remember { mutableStateOf<HealthType?>(null) }
    var entryDialog by remember { mutableStateOf<HealthEntryEntity?>(null) }
    var treatmentDialog by remember { mutableStateOf<TreatmentEntity?>(null) }

    AppScreen("Carnet santé", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { nav.go("help") }) { Icon(Icons.Default.LocalHospital, "Aide immédiate") }
    }, fab = {
        ExtendedFloatingActionButton(onClick = { entryDialog = HealthEntryEntity(type = HealthType.NOTE, label = "") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Entrée") })
    }) { padding ->
        SensitiveGate("Santé") {
            ScrollColumn(padding) {
                Text("Carnet personnel : aucune interprétation médicale, aucune suggestion de dose. En cas d'urgence, appelez le 15 ou le 112.", style = MaterialTheme.typography.bodySmall)
                SectionCard("Suivi") {
                    TrackingRow(Icons.Default.MonitorWeight, "Poids",
                        weights.firstOrNull()?.let { "${fr.mycopilot.app.domain.Num.format(it.kg, 1)} kg · ${listDate(it.day)}" } ?: "Aucune pesée") { nav.go("weight") }
                    TrackingRow(Icons.Default.Bloodtype, "Analyses de sang",
                        listOfNotNull(
                            if (labTests.isEmpty()) "Aucune analyse suivie" else if (labTests.size == 1) "1 analyse suivie" else "${labTests.size} analyses suivies",
                            panels.firstOrNull()?.let { "dernière prise de sang : ${listDate(it.day)}" },
                        ).joinToString(" · ")) { nav.go("labs") }
                }
                SectionCard("Traitements prescrits", trailing = {
                    IconButton(onClick = { treatmentDialog = TreatmentEntity(name = "") }) { Icon(Icons.Default.Add, "Ajouter un traitement") }
                }) {
                    if (treatments.isEmpty()) EmptyHint("Aucun traitement enregistré.")
                    treatments.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.name, fontWeight = FontWeight.SemiBold)
                                if (t.prescriberInstructions.isNotBlank()) Text("Consigne du prescripteur : ${t.prescriberInstructions}", style = MaterialTheme.typography.bodySmall)
                                t.reminderTime?.let { Text("Rappel ${Dates.formatTime(it)}", style = MaterialTheme.typography.bodySmall) }
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    c.db.health().upsert(HealthEntryEntity(type = HealthType.PRISE, label = t.name))
                                    toast(ctx, "Prise confirmée")
                                }
                            }) { Icon(Icons.Default.Check, "Confirmer la prise") }
                            IconButton(onClick = { treatmentDialog = t }) { Icon(Icons.Default.Edit, "Modifier") }
                        }
                    }
                }
                ChoiceChips(HealthType.entries, filter, { it.label }, allowDeselect = true) { filter = it }
                val visible = entries.filter { filter == null || it.type == filter }
                if (visible.isEmpty()) EmptyHint("Aucune entrée.")
                visible.take(200).forEach { e ->
                    SectionCard(e.label.ifBlank { e.type.label }, trailing = { Pill(e.type.label) }) {
                        Text(Dates.formatDateTime(e.at) + (e.value?.let { " · ${it.toString().removeSuffix(".0")} ${e.unit}" } ?: "") + " · ${e.provenance.label}", style = MaterialTheme.typography.bodySmall)
                        if (e.context.isNotBlank()) Text("Contexte : ${e.context}", style = MaterialTheme.typography.bodySmall)
                        if (e.note.isNotBlank()) Text(e.note)
                        Row {
                            TextButton(onClick = { entryDialog = e }) { Text("Modifier") }
                            TextButton(onClick = { scope.launch { c.db.health().delete(e); c.undo.offer("Entrée supprimée") { c.db.health().upsert(e) } } }) { Text("Supprimer") }
                        }
                    }
                }
                Spacer(Modifier.height(72.dp))
            }
        }
    }

    entryDialog?.let { e ->
        var cur by remember(e) { mutableStateOf(e) }
        var valueText by remember(e) { mutableStateOf(e.value?.toString()?.removeSuffix(".0") ?: "") }
        AlertDialog(
            onDismissRequest = { entryDialog = null },
            title = { Text(if (e.id == 0L) "Nouvelle entrée" else "Modifier l'entrée") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScrollState(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChips(HealthType.entries, cur.type, { it.label }) { it?.let { t -> cur = cur.copy(type = t) } }
                    OutlinedTextField(cur.label, { cur = cur.copy(label = it) }, label = { Text("Libellé (ex. maux de tête, tension…)") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(valueText, { valueText = it.replace(',', '.') }, Modifier.weight(1f), label = { Text("Valeur") }, singleLine = true)
                        OutlinedTextField(cur.unit, { cur = cur.copy(unit = it) }, Modifier.weight(1f), label = { Text("Unité") }, singleLine = true)
                    }
                    OutlinedTextField(cur.context, { cur = cur.copy(context = it) }, label = { Text("Contexte") })
                    OutlinedTextField(cur.note, { cur = cur.copy(note = it) }, label = { Text("Note") })
                }
            },
            confirmButton = {
                TextButton(enabled = cur.label.isNotBlank() || cur.note.isNotBlank(), onClick = {
                    scope.launch { c.db.health().upsert(cur.copy(value = valueText.toDoubleOrNull(), label = cur.label.ifBlank { cur.type.label })) }
                    entryDialog = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { entryDialog = null }) { Text("Annuler") } },
        )
    }

    treatmentDialog?.let { t ->
        var cur by remember(t) { mutableStateOf(t) }
        AlertDialog(
            onDismissRequest = { treatmentDialog = null },
            title = { Text(if (t.id == 0L) "Nouveau traitement" else "Traitement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cur.name, { cur = cur.copy(name = it) }, label = { Text("Nom (tel que prescrit)") })
                    OutlinedTextField(cur.prescriberInstructions, { cur = cur.copy(prescriberInstructions = it) }, label = { Text("Consigne du prescripteur") })
                    TimeButton("Heure du rappel", cur.reminderTime) { cur = cur.copy(reminderTime = it) }
                    LabeledSwitch("Actif", cur.active) { cur = cur.copy(active = it) }
                    Text("L'application ne propose ni dose ni modification de traitement.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = cur.name.isNotBlank(), onClick = {
                    scope.launch {
                        val id = c.db.health().upsertTreatment(cur).let { if (it <= 0) cur.id else it }
                        c.reminders.scheduleTreatment(cur.copy(id = id))
                    }
                    treatmentDialog = null
                }) { Text("Enregistrer") }
            },
            dismissButton = {
                Row {
                    if (t.id != 0L) TextButton(onClick = {
                        scope.launch { c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.TREATMENT, t.id); c.db.health().deleteTreatment(t) }
                        treatmentDialog = null
                    }) { Text("Supprimer") }
                    TextButton(onClick = { treatmentDialog = null }) { Text("Annuler") }
                }
            },
        )
    }
}

@Composable
private fun TrackingRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Modifier.verticalScrollState(): Modifier = this.verticalScroll(rememberScrollState())

/** HEALTH-07 / NC-09 : aide immédiate (France). */
@Composable
fun HelpScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = LocalContainer.current
    fun dial(number: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))) }
    AppScreen("Aide immédiate", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard(container = MaterialTheme.colorScheme.errorContainer) {
                Text("Si vous êtes en danger ou pensez à vous faire du mal, contactez immédiatement de l'aide.", fontWeight = FontWeight.SemiBold)
                Text("MY COPILOT ne surveille pas en temps réel et ne peut pas détecter une urgence.", style = MaterialTheme.typography.bodySmall)
            }
            listOf(
                Triple("15", "SAMU — urgence médicale", Icons.Default.LocalHospital),
                Triple("112", "Numéro d'urgence européen", Icons.Default.Emergency),
                Triple("3114", "Prévention du suicide (24h/24, gratuit)", Icons.Default.SupportAgent),
                Triple("114", "Urgences par SMS (personnes sourdes, malentendantes ou ne pouvant parler)", Icons.Default.Sms),
            ).forEach { (num, label, icon) ->
                ElevatedButton(onClick = { dial(num) }, Modifier.fillMaxWidth()) {
                    Icon(icon, null)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(num, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            SectionCard("Mettre l'application en pause") {
                Text("Suspend rappels, messages et optimisation. Vous gardez l'accès à vos données.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    c.settings.update { it.copy(pauseUntil = System.currentTimeMillis() + 24 * 3_600_000L) }
                    toast(ctx, "Pause activée pour 24 h")
                }) { Text("Pause 24 h") }
            }
        }
    }
}
