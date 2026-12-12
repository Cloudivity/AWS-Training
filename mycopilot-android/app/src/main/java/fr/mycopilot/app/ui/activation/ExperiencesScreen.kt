package fr.mycopilot.app.ui.activation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.ExperienceEntity
import fr.mycopilot.app.data.db.ExperienceStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.ExperienceInsights
import fr.mycopilot.app.domain.Gap
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.go

/** Prévu / vécu : l'écart entre l'envie à l'avance et ce qui est réellement vécu. */
@Composable
fun ExperiencesScreen(nav: NavController, rateId: Long?) {
    val c = LocalContainer.current
    val all by c.db.activation().observeExperiences().collectAsStateWithLifecycle(emptyList())
    var rating by remember { mutableStateOf<ExperienceEntity?>(null) }
    LaunchedEffect(rateId) {
        if (rateId != null) c.db.activation().experience(rateId)?.takeIf { it.status == ExperienceStatus.PREVUE }?.let { rating = it }
    }
    val pleasure = ExperienceInsights.pleasureGap(all)
    val effort = ExperienceInsights.effortGap(all)
    val byTitle = ExperienceInsights.byTitle(all)

    AppScreen("Prévu / vécu", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard("Ce que disent vos expériences") {
                if (pleasure == null && effort == null) {
                    EmptyHint("Avant une activité ou une tâche, pariez sur le plaisir et l'effort. Après, notez ce que vous avez vécu. Au fil des expériences, l'écart apparaît ici.")
                }
                pleasure?.let { g ->
                    Text(ExperienceInsights.pleasureHeadline(g))
                    GapBars("Plaisir", g)
                }
                effort?.let { g ->
                    Text(ExperienceInsights.effortHeadline(g))
                    GapBars("Effort", g)
                }
            }
            if (byTitle.isNotEmpty()) SectionCard("Activité par activité") {
                byTitle.take(8).forEach { (title, g) ->
                    Text(title, fontWeight = FontWeight.Medium)
                    val sign = if (g.delta >= 0) "+" else ""
                    Text(
                        "Prévu ${ExperienceInsights.fmt(g.expected)} · vécu ${ExperienceInsights.fmt(g.actual)} ($sign${ExperienceInsights.fmt(g.delta)}) · ${g.count} fois",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            PendingExperiencesCard()
            SectionCard("Historique") {
                val done = all.filter { it.status != ExperienceStatus.PREVUE }
                if (done.isEmpty()) EmptyHint("Aucune expérience notée pour l'instant.")
                done.take(40).forEach { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.title, fontWeight = FontWeight.Medium)
                            val detail = if (e.status == ExperienceStatus.ANNULEE) "pas faite" else listOfNotNull(
                                plaisir(e)?.let { "plaisir $it" }, effortText(e)?.let { "effort $it" },
                            ).joinToString(" · ").ifBlank { "vécue" }
                            Text("${Dates.formatDateTime(e.doneAt ?: e.plannedAt)} · $detail", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Button(onClick = { nav.go("menu") }, modifier = Modifier.fillMaxWidth()) { Text("Menu d'activités") }
        }
    }
    rating?.let { RateDialog(it) { rating = null } }
}

private fun plaisir(e: ExperienceEntity): String? = arrow(e.expectedPleasure, e.actualPleasure)
private fun effortText(e: ExperienceEntity): String? = arrow(e.expectedEffort, e.actualEffort)
private fun arrow(x: Int?, y: Int?): String? = when {
    x != null && y != null -> "$x → $y"
    y != null -> "$y"
    else -> null
}

/** Deux barres : prévu et vécu (texte toujours présent, pas la couleur seule). */
@Composable
private fun GapBars(label: String, g: Gap) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("$label prévu" to g.expected, "$label vécu" to g.actual).forEach { (name, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(110.dp))
                LinearProgressIndicator(
                    progress = { (v / 10.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = "$name ${ExperienceInsights.fmt(v)} sur 10" },
                )
                Text("  ${ExperienceInsights.fmt(v)}", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
