package fr.mycopilot.app.ui.health

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.WeightEntity
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.Num
import fr.mycopilot.app.domain.WeightStats
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.DateButton
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.SensitiveGate
import fr.mycopilot.app.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Période affichée sur la courbe ; null = tout l'historique. */
private enum class WeightPeriod(val label: String, val days: Long?) {
    MOIS("1 mois", 31), TRIMESTRE("3 mois", 92), AN("1 an", 366), TOUT("Tout", null)
}

/**
 * Suivi du poids : saisie rapide, moyenne sur 7 jours, courbe et historique. Aucun objectif ni jugement :
 * les chiffres sont là pour vous et votre médecin, rien de plus.
 */
@Composable
fun WeightScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val weights by c.db.measures().observeWeights().collectAsStateWithLifecycle(emptyList())
    var kgText by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableLongStateOf(Dates.todayEpoch()) }
    var note by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf(WeightPeriod.TRIMESTRE) }
    var editing by remember { mutableStateOf<WeightEntity?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }

    AppScreen("Poids", onBack = { nav.popBackStack() }) { padding ->
        SensitiveGate("Santé") {
            ScrollColumn(padding) {
                Text("Carnet personnel : aucun objectif, aucune interprétation. Le poids varie naturellement d'un jour à l'autre.",
                    style = MaterialTheme.typography.bodySmall)

                SectionCard("Nouvelle pesée") {
                    val kg = Num.parse(kgText)
                    val invalid = kgText.isNotBlank() && (kg == null || !WeightStats.isPlausible(kg))
                    Field(kgText, { kgText = it }, "Poids (kg)", number = true)
                    if (invalid) Text("Saisissez un poids en kilos, par exemple 72,4.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    DateButton("Date", day, clearable = false) { it?.let { d -> day = d } }
                    Field(note, { note = it }, "Note (facultatif)")
                    Button(enabled = kg != null && !invalid, onClick = {
                        val w = WeightEntity(day = day, kg = kg ?: return@Button, note = note.trim())
                        scope.launch(Dispatchers.Main) {
                            c.db.measures().upsertWeight(w)
                            kgText = ""; note = ""; day = Dates.todayEpoch()
                            toast(ctx, "Pesée enregistrée")
                        }
                    }) { Text("Enregistrer") }
                }

                if (weights.isEmpty()) {
                    EmptyHint("Aucune pesée pour l'instant. Une pesée de temps en temps suffit : la courbe se construit toute seule.")
                } else {
                    val daily = remember(weights) { WeightStats.daily(weights) }
                    val avg = remember(daily) { WeightStats.movingAverage(daily) }
                    SectionCard("En bref") {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            val last = daily.last()
                            Stat("Dernière pesée", "${Num.format(last.kg, 1)} kg", listDate(last.day), Modifier.weight(1f))
                            Stat("Moyenne 7 jours", "${Num.format(avg.last().kg, 1)} kg", null, Modifier.weight(1f))
                            Stat("Sur 30 jours", WeightStats.change(daily)?.let { "${Num.signed(it)} kg" } ?: "—",
                                if (WeightStats.change(daily) == null) "historique trop court" else "moyenne 7 j", Modifier.weight(1f))
                        }
                    }
                    SectionCard("Courbe") {
                        ChoiceChips(WeightPeriod.entries, period, { it.label }) { it?.let { p -> period = p } }
                        val from = period.days?.let { Dates.todayEpoch() - it }
                        val shownPoints = daily.filter { from == null || it.day >= from }
                        val shownAvg = avg.filter { from == null || it.day >= from }
                        if (shownPoints.isEmpty()) EmptyHint("Aucune pesée sur cette période.")
                        else MeasureChart(
                            points = shownPoints.map { ChartPoint(it.day, it.kg) },
                            average = shownAvg.map { ChartPoint(it.day, it.kg) },
                            unit = "kg",
                            decimals = 1,
                            description = "Courbe du poids, ${shownPoints.size} pesées, moyenne sur 7 jours " +
                                "de ${Num.format(shownAvg.first().kg, 1)} à ${Num.format(shownAvg.last().kg, 1)} kg. L'historique détaillé suit.",
                        )
                    }
                    SectionCard("Historique") {
                        weights.take(if (showAll) 1000 else 20).forEachIndexed { i, w ->
                            if (i > 0) HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                    Text("${Num.format(w.kg, 1)} kg", fontWeight = FontWeight.SemiBold)
                                    Text(listOfNotNull(listDate(w.day), w.note.takeIf { it.isNotBlank() }).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { editing = w }) { Icon(Icons.Default.Edit, "Modifier la pesée du ${listDate(w.day)}") }
                            }
                        }
                        if (!showAll && weights.size > 20) TextButton(onClick = { showAll = true }) { Text("Afficher tout l'historique (${weights.size})") }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    editing?.let { w ->
        var text by remember(w) { mutableStateOf(Num.format(w.kg, 2)) }
        var d by remember(w) { mutableLongStateOf(w.day) }
        var n by remember(w) { mutableStateOf(w.note) }
        val kg = Num.parse(text)?.takeIf { WeightStats.isPlausible(it) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Modifier la pesée") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(text, { text = it }, "Poids (kg)", number = true)
                    DateButton("Date", d, clearable = false) { it?.let { x -> d = x } }
                    Field(n, { n = it }, "Note")
                }
            },
            confirmButton = {
                TextButton(enabled = kg != null, onClick = {
                    scope.launch { c.db.measures().upsertWeight(w.copy(kg = kg ?: return@launch, day = d, note = n.trim())) }
                    editing = null
                }) { Text("Enregistrer") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            c.db.measures().deleteWeight(w)
                            c.undo.offer("Pesée supprimée") { c.db.measures().upsertWeight(w) }
                        }
                        editing = null
                    }) { Text("Supprimer") }
                    TextButton(onClick = { editing = null }) { Text("Annuler") }
                }
            },
        )
    }
}

@Composable
internal fun Stat(label: String, value: String, detail: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
