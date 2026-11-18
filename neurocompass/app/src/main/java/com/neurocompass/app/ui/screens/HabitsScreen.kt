package com.neurocompass.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.Cadence
import com.neurocompass.app.core.Energy
import com.neurocompass.app.core.EvidenceLevel
import com.neurocompass.app.core.HabitOutcome
import com.neurocompass.app.core.HabitPlanStatus
import com.neurocompass.app.core.Place
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitLog
import com.neurocompass.app.data.HabitPlan
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.EvidenceBadge
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.KeyValue
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class HabitsViewModel(private val repo: Repository) : ViewModel() {
    val defs = repo.habitDefinitions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val plans = repo.habitPlans().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    var evidence by mutableStateOf<EvidenceLevel?>(null)
    var maxMinutes by mutableStateOf<Int?>(null)
    var energy by mutableStateOf<Energy?>(null)
    var place by mutableStateOf<Place?>(null)
    var tab by mutableIntStateOf(0)

    fun filter(list: List<HabitDefinition>): List<HabitDefinition> = list.filter { h ->
        (evidence == null || h.evidence == evidence) &&
            (maxMinutes == null || h.minMinutes <= maxMinutes!!) &&
            (energy == null || h.energy == energy) &&
            (place == null || h.contexts.split(',').contains(place!!.name))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitsScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: HabitsViewModel = viewModel { HabitsViewModel(repo) }
    val defs by vm.defs.collectAsStateWithLifecycle()
    val plans by vm.plans.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Habitudes", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(selectedTabIndex = vm.tab) {
                Tab(selected = vm.tab == 0, onClick = { vm.tab = 0 }, text = { Text("Catalogue") })
                Tab(selected = vm.tab == 1, onClick = { vm.tab = 1 }, text = { Text("Mes essais") })
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (vm.tab == 0) {
                    item {
                        Text(
                            "Les pratiques sont classées par niveau de preuve. Une habitude ne devient pas « scientifique » parce qu'une personnalité l'adopte.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                EvidenceLevel.entries.forEach { e ->
                                    FilterChip(selected = vm.evidence == e, onClick = { vm.evidence = if (vm.evidence == e) null else e }, label = { Text("${e.code} · ${e.label}") })
                                }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(2, 5, 10).forEach { m ->
                                    FilterChip(selected = vm.maxMinutes == m, onClick = { vm.maxMinutes = if (vm.maxMinutes == m) null else m }, label = { Text("dès ≤ $m min") })
                                }
                                Energy.entries.forEach { e ->
                                    FilterChip(selected = vm.energy == e, onClick = { vm.energy = if (vm.energy == e) null else e }, label = { Text("Énergie ${e.label.lowercase()}") })
                                }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Place.entries.forEach { p ->
                                    FilterChip(selected = vm.place == p, onClick = { vm.place = if (vm.place == p) null else p }, label = { Text(p.label) })
                                }
                            }
                        }
                    }
                    val list = vm.filter(defs)
                    if (list.isEmpty()) item { EmptyHint("Aucune habitude ne correspond à ces filtres.") }
                    items(list, key = { it.id }) { h -> HabitCard(h, plans.firstOrNull { it.habitId == h.id }) { nav.navigate(Routes.habit(h.id)) } }
                } else {
                    val mine = plans.filter { it.status == HabitPlanStatus.ACTIVE || it.status == HabitPlanStatus.EN_PAUSE }
                    if (mine.isEmpty()) item { EmptyHint("Aucune habitude en essai. Choisis-en une dans le catalogue, en version minimale.") }
                    items(mine, key = { it.id }) { plan ->
                        defs.firstOrNull { it.id == plan.habitId }?.let { h -> HabitCard(h, plan) { nav.navigate(Routes.habit(h.id)) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun HabitCard(h: HabitDefinition, plan: HabitPlan?, onClick: () -> Unit) {
    AppCard(modifier = Modifier.clickable(onClick = onClick)) {
        Text(h.name, style = MaterialTheme.typography.titleMedium)
        EvidenceBadge(h.evidence)
        Text("${h.minMinutes}–${h.maxMinutes} min · énergie ${h.energy.label.lowercase()} · ${h.domain}", style = MaterialTheme.typography.bodySmall)
        plan?.let { Text("Statut : ${it.status.label}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
    }
}

// --- Fiche d'habitude ---------------------------------------------------------------------------

class HabitDetailViewModel(private val repo: Repository, val habitId: Long) : ViewModel() {
    val habit = repo.habit(habitId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val plan = repo.planForHabit(habitId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val logs = repo.habitLogs(habitId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun adopt(trigger: String, cadence: Cadence, minutes: Int) = viewModelScope.launch {
        repo.adoptHabit(habitId, trigger, cadence, minutes)
        messages.emit("Essai commencé. Tu peux l'arrêter à tout moment.")
    }

    fun setStatus(status: HabitPlanStatus) = viewModelScope.launch {
        repo.setHabitStatus(habitId, status)
        messages.emit(
            when (status) {
                HabitPlanStatus.REFUSEE -> "Noté : pas pour toi. Aucune pénalité."
                HabitPlanStatus.EN_PAUSE -> "Habitude en pause."
                HabitPlanStatus.ARRETEE -> "Habitude arrêtée. C'est une décision valable."
                HabitPlanStatus.ACTIVE -> "Habitude reprise."
            },
        )
    }

    fun log(outcome: HabitOutcome, minutes: Int?, usefulness: Int?, effort: Int?) = viewModelScope.launch {
        repo.logHabit(habitId, outcome, minutes, usefulness, effort)
        messages.emit("Enregistré.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitDetailScreen(nav: NavController, habitId: Long) {
    val repo = LocalAppContainer.current.repository
    val vm: HabitDetailViewModel = viewModel(key = "habit-$habitId") { HabitDetailViewModel(repo, habitId) }
    val h by vm.habit.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var showAdopt by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    ScreenScaffold(title = h?.name ?: "Habitude", onBack = { nav.popBackStack() }, snackbar = snackbar) { padding ->
        val def = h ?: return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EvidenceBadge(def.evidence)
            Text(def.evidence.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(def.description, style = MaterialTheme.typography.bodyLarge)
            AppCard {
                KeyValue("Domaine", def.domain)
                KeyValue("Source", def.source)
                KeyValue("Déclencheur", def.trigger)
                KeyValue("Durées", "min ${def.minMinutes} · standard ${def.stdMinutes} · max ${def.maxMinutes} min")
                KeyValue("Énergie requise", def.energy.label)
                KeyValue("Contextes", def.contexts.split(',').mapNotNull { c -> Place.entries.firstOrNull { it.name == c }?.label }.joinToString())
                KeyValue("Coût", def.cost)
                KeyValue("Obstacles possibles", def.obstacles)
                KeyValue("Bénéfices recherchés", def.benefits)
            }
            InfoCard("Précautions", def.precautions)
            InfoCard("Option de substitution", def.substitution)

            val p = plan
            SectionTitle("Mon essai")
            if (p == null || p.status == HabitPlanStatus.REFUSEE || p.status == HabitPlanStatus.ARRETEE) {
                p?.let { Text("Statut actuel : ${it.status.label}", style = MaterialTheme.typography.bodyMedium) }
                BigButton("Essayer (version minimale)", onClick = { showAdopt = true })
                if (p?.status != HabitPlanStatus.REFUSEE) LightButton("Pas pour moi", onClick = { vm.setStatus(HabitPlanStatus.REFUSEE) })
            } else {
                Text("${p.status.label} · ${p.cadence.label} · ${p.targetMinutes} min · déclencheur : ${p.trigger.ifBlank { def.trigger }}", style = MaterialTheme.typography.bodyMedium)
                BigButton("Noter un essai", onClick = { showLog = true })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Ajuster", onClick = { showAdopt = true })
                    if (p.status == HabitPlanStatus.ACTIVE) SoftButton("Mettre en pause", onClick = { vm.setStatus(HabitPlanStatus.EN_PAUSE) })
                    else SoftButton("Reprendre", onClick = { vm.setStatus(HabitPlanStatus.ACTIVE) })
                    LightButton("Arrêter", onClick = { vm.setStatus(HabitPlanStatus.ARRETEE) })
                }
            }

            val usefulness = logs.mapNotNull { it.usefulness }
            if (usefulness.size >= 3) {
                val avg = usefulness.average()
                Text("Utilité personnelle moyenne : ${"%.1f".format(avg)} / 10 sur ${usefulness.size} essais", style = MaterialTheme.typography.bodyMedium)
                if (avg <= 3) {
                    InfoCard(
                        "Adaptation suggérée",
                        "Cette habitude semble peu utile ou coûteuse pour toi en ce moment. Tu peux essayer une version plus courte, changer de déclencheur ou l'arrêter.",
                        container = MaterialTheme.colorScheme.secondaryContainer,
                    )
                }
            }
            SectionTitle("Historique des essais")
            if (logs.isEmpty()) EmptyHint("Aucun essai enregistré. Il n'y a pas de série à tenir.")
            logs.take(20).forEach { LogRow(it) }
        }
    }

    if (showAdopt) {
        h?.let { def -> AdoptDialog(def, plan, onConfirm = { t, c, m -> vm.adopt(t, c, m); showAdopt = false }, onDismiss = { showAdopt = false }) }
    }
    if (showLog) {
        h?.let { def -> LogDialog(def, onConfirm = { o, m, u, e -> vm.log(o, m, u, e); showLog = false }, onDismiss = { showLog = false }) }
    }
}

@Composable
private fun LogRow(l: HabitLog) {
    val extra = buildList {
        l.minutes?.let { add("$it min") }
        l.usefulness?.let { add("utilité $it/10") }
        l.effort?.let { add("effort $it/10") }
    }.joinToString(" · ")
    Text("${LocalDate.ofEpochDay(l.epochDay)} — ${l.outcome.label}${if (extra.isNotBlank()) " · $extra" else ""}", style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdoptDialog(def: HabitDefinition, plan: HabitPlan?, onConfirm: (String, Cadence, Int) -> Unit, onDismiss: () -> Unit) {
    var trigger by remember { mutableStateOf(plan?.trigger?.ifBlank { def.trigger } ?: def.trigger) }
    var cadence by remember { mutableStateOf(plan?.cadence ?: Cadence.QUOTIDIENNE) }
    var minutes by remember { mutableIntStateOf(plan?.targetMinutes ?: def.minMinutes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Essayer « ${def.name} »") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = trigger, onValueChange = { trigger = it.take(80) }, label = { Text("Déclencheur (« après … »)") }, modifier = Modifier.fillMaxWidth())
                Text("Fréquence", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Cadence.entries.forEach { c -> FilterChip(selected = cadence == c, onClick = { cadence = c }, label = { Text(c.label) }) }
                }
                Text("Durée visée", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(def.minMinutes, def.stdMinutes, def.maxMinutes).distinct().forEach { m ->
                        FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text("$m min") })
                    }
                }
                Text("Commencer par la version minimale est recommandé. Tu peux arrêter à tout moment.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(trigger, cadence, minutes) }) { Text("Commencer l'essai") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogDialog(def: HabitDefinition, onConfirm: (HabitOutcome, Int?, Int?, Int?) -> Unit, onDismiss: () -> Unit) {
    var outcome by remember { mutableStateOf(HabitOutcome.PARTIEL) }
    var usefulness by remember { mutableStateOf<Int?>(null) }
    var effort by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Noter un essai") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HabitOutcome.entries.forEach { o -> FilterChip(selected = outcome == o, onClick = { outcome = o }, label = { Text(o.label) }) }
                }
                if (outcome != HabitOutcome.PAS_AUJOURDHUI) {
                    OptionalScale("Utilité pour moi", usefulness, { usefulness = it }, "aucune", "grande")
                    OptionalScale("Effort ressenti", effort, { effort = it }, "aucun", "très élevé")
                }
                Text("Aucune série, aucun classement : seulement des repères pour toi.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minutes = when (outcome) {
                    HabitOutcome.FAIT -> def.stdMinutes
                    HabitOutcome.PARTIEL -> def.minMinutes
                    HabitOutcome.PAS_AUJOURDHUI -> null
                }
                onConfirm(outcome, minutes, usefulness, effort)
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
