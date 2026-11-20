package com.neurocompass.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.Exporter
import com.neurocompass.app.core.WeeklyReport
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.WeeklyReflection
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.FileExport
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

class ReportViewModel(private val repo: Repository) : ViewModel() {
    val today = repo.today()
    var weekOffset by mutableIntStateOf(0)
        private set
    var report by mutableStateOf<WeeklyReport?>(null)
        private set
    var reflection by mutableStateOf<WeeklyReflection?>(null)
        private set
    var trendDays by mutableIntStateOf(7)

    val checkIns28 = repo.checkInsBetween(today - 27, today).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val weekStart: LocalDate
        get() = LocalDate.ofEpochDay(today).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(weekOffset.toLong())

    init {
        load()
    }

    fun shift(delta: Int) {
        weekOffset = (weekOffset + delta).coerceAtMost(0)
        load()
    }

    fun load() = viewModelScope.launch {
        report = repo.weeklyReport(weekStart)
        reflection = repo.reflection(weekStart.toEpochDay())
    }

    fun saveReflection(obstacles: String, accepted: Boolean?) = viewModelScope.launch {
        val r = report ?: return@launch
        val updated = WeeklyReflection(weekStart.toEpochDay(), obstacles.trim(), r.proposedChange, accepted)
        repo.saveReflection(updated)
        reflection = updated
    }

    suspend fun healthCsv(): String = repo.checkInsCsv() + "\n" + repo.experiencesCsv() + "\n" + repo.intakesCsv()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: ReportViewModel = viewModel { ReportViewModel(repo) }
    val checkIns by vm.checkIns28.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val r = vm.report
        if (uri != null && r != null) scope.launch {
            val ok = FileExport.writePdf(context, uri, Exporter.weeklyReportText(r))
            Toast.makeText(context, if (ok) "Bilan PDF exporté." else "Export impossible.", Toast.LENGTH_SHORT).show()
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val ok = FileExport.writeText(context, uri, vm.healthCsv())
            Toast.makeText(context, if (ok) "CSV exporté." else "Export impossible.", Toast.LENGTH_SHORT).show()
        }
    }

    ScreenScaffold(title = "Bilan", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Semaine précédente") }
                Text(
                    "Semaine du ${vm.weekStart.dayOfMonth}/${vm.weekStart.monthValue}",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.shift(1) }, enabled = vm.weekOffset < 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Semaine suivante") }
            }

            val r = vm.report
            if (r != null) {
                AppCard {
                    Text("${r.daysWithImportantAction} jour(s) avec au moins une action importante démarrée", style = MaterialTheme.typography.titleMedium)
                    Text("Repère descriptif, sans objectif obligatoire. ${r.checkInDays} check-in(s) cette semaine.", style = MaterialTheme.typography.bodySmall)
                }

                SectionTitle("Tendances (états déclarés)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 28).forEach { d -> FilterChip(selected = vm.trendDays == d, onClick = { vm.trendDays = d }, label = { Text("$d jours") }) }
                }
                TrendChart(checkIns, vm.today, vm.trendDays)

                SectionTitle("Activités")
                AppCard {
                    Text("Utiles : ${r.useful.joinToString().ifBlank { "—" }}")
                    Text("Neutres : ${r.neutral.joinToString().ifBlank { "—" }}")
                    Text("Coûteuses : ${r.costly.joinToString().ifBlank { "—" }}")
                    Text("Classement selon tes retours facultatifs, indépendamment de la réussite.", style = MaterialTheme.typography.bodySmall)
                }

                if (r.modeStats.isNotEmpty()) {
                    SectionTitle("Modes de la semaine")
                    AppCard {
                        r.modeStats.forEach { s ->
                            Text(
                                "${s.mode.label} : ${s.days} j" +
                                    (s.avgFatigue?.let { " · fatigue moy. ${"%.1f".format(it)}" } ?: "") +
                                    (s.avgMotivation?.let { " · envie moy. ${"%.1f".format(it)}" } ?: ""),
                            )
                        }
                        Text("Comparaison descriptive : elle ne dit pas qu'un mode « marche mieux ».", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (r.supplementsPlanned > 0) {
                    SectionTitle("Compléments")
                    Text("${r.supplementsTaken} prise(s) confirmée(s) sur ${r.supplementsPlanned} prévue(s). Repère descriptif, sans objectif.")
                }

                if (r.reviews > 0) {
                    SectionTitle("Apprentissage")
                    Text("${r.reviews} carte(s) révisée(s) · réussite ${r.reviewSuccessRate ?: 0} %")
                }

                SectionTitle("Obstacles et modification proposée")
                AppCard {
                    if (r.obstacles.isNotEmpty()) r.obstacles.forEach { Text("• $it") } else Text("Aucun obstacle particulier relevé.")
                    var obstacles by remember(vm.reflection) { mutableStateOf(vm.reflection?.obstacles.orEmpty()) }
                    OutlinedTextField(
                        value = obstacles,
                        onValueChange = { obstacles = it.take(500) },
                        label = { Text("Obstacles rencontrés (facultatif)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Une seule modification pour la semaine suivante :", style = MaterialTheme.typography.labelLarge)
                    Text(r.proposedChange, style = MaterialTheme.typography.titleSmall)
                    Text(r.proposedChangeReason, style = MaterialTheme.typography.bodySmall)
                    val accepted = vm.reflection?.changeAccepted
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton(if (accepted == true) "Retenue ✓" else "Je la retiens", onClick = { vm.saveReflection(obstacles, true) })
                        TextButton(onClick = { vm.saveReflection(obstacles, false) }) { Text(if (accepted == false) "Écartée ✓" else "Pas cette fois") }
                    }
                }

                r.caveats.forEach { InfoCard("Interprétation", it) }

                SectionTitle("Export pour un professionnel de santé (facultatif)")
                Text(
                    "Ces fichiers contiennent des données de bien-être. Partage-les seulement si tu le souhaites.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Bilan PDF", onClick = { pdfLauncher.launch("neurocompass-bilan-${r.weekStart}.pdf") })
                    SoftButton("Données CSV", onClick = { csvLauncher.launch("neurocompass-sante-${vm.today}.csv") })
                }
            }
        }
    }
}

@Composable
private fun TrendChart(checkIns: List<DailyCheckIn>, today: Long, days: Int) {
    val series = listOf<Triple<String, Color, (DailyCheckIn) -> Int?>>(
        Triple("Envie", MaterialTheme.colorScheme.primary) { it.motivation },
        Triple("Plaisir", MaterialTheme.colorScheme.tertiary) { it.pleasure },
        Triple("Fatigue", Color(0xFFC77D22)) { it.fatigue },
        Triple("Concentration", MaterialTheme.colorScheme.secondary) { it.attention },
    )
    val grid = MaterialTheme.colorScheme.outlineVariant
    val from = today - days + 1
    val byDay = checkIns.filter { it.epochDay >= from }.associateBy { it.epochDay }
    val filled = byDay.size
    Column {
        Box(
            Modifier.fillMaxWidth().height(180.dp).semantics {
                contentDescription = "Graphique des tendances sur $days jours, $filled jour(s) renseigné(s)"
            },
        ) {
            Canvas(Modifier.fillMaxWidth().height(180.dp)) {
                val w = size.width
                val h = size.height
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                listOf(0, 5, 10).forEach { v ->
                    val y = h - (v / 10f) * h
                    drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f, pathEffect = if (v == 5) dash else null)
                }
                val step = if (days <= 1) w else w / (days - 1)
                series.forEach { (_, color, value) ->
                    var prev: Offset? = null
                    for (i in 0 until days) {
                        val v = byDay[from + i]?.let(value)
                        if (v == null) {
                            prev = null
                            continue
                        }
                        val p = Offset(i * step, h - (v / 10f) * h)
                        prev?.let { drawLine(color, it, p, strokeWidth = 4f) }
                        drawCircle(color, radius = 5f, center = p)
                        prev = p
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
            series.forEach { (label, color, _) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
                    Text(" $label", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (filled == 0) {
            Text("Aucune donnée sur cette période. C'est normal : le check-in est facultatif.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
