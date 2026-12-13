package fr.mycopilot.app.ui.health

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.LabPanelEntity
import fr.mycopilot.app.data.db.LabResultEntity
import fr.mycopilot.app.data.db.LabResultWithDay
import fr.mycopilot.app.data.db.LabTestEntity
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.FrenchText
import fr.mycopilot.app.domain.LabRanges
import fr.mycopilot.app.domain.LabStatus
import fr.mycopilot.app.domain.LabSuggestions
import fr.mycopilot.app.domain.Num
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ConfirmDialog
import fr.mycopilot.app.ui.components.DateButton
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.Field
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.SensitiveGate
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val DISCLAIMER =
    "Carnet personnel : les intervalles de référence sont ceux de votre compte rendu de laboratoire. " +
        "L'application compare, elle n'interprète pas : seul votre médecin le fait."

/** Liste des analyses suivies (définies par vous) et des prises de sang. */
@Composable
fun LabsScreen(nav: NavController) {
    val c = LocalContainer.current
    val tests by c.db.measures().observeTests().collectAsStateWithLifecycle(emptyList())
    val panels by c.db.measures().observePanels().collectAsStateWithLifecycle(emptyList())
    val results by c.db.measures().observeResults().collectAsStateWithLifecycle(emptyList())
    var testDialog by remember { mutableStateOf<LabTestEntity?>(null) }
    var suggestions by remember { mutableStateOf(false) }

    AppScreen("Analyses de sang", onBack = { nav.popBackStack() }) { padding ->
        SensitiveGate("Santé") {
            ScrollColumn(padding) {
                Text(DISCLAIMER, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { nav.go("labs/panel/0") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.padding(4.dp)); Text("Nouvelle prise de sang")
                }

                SectionCard("Mes analyses", trailing = {
                    IconButton(onClick = { testDialog = LabTestEntity(name = "") }) { Icon(Icons.Default.Add, "Ajouter une analyse") }
                }) {
                    if (tests.isEmpty()) EmptyHint("Ajoutez les analyses que vous voulez suivre, telles qu'elles figurent sur votre compte rendu : nom, unité et intervalle de référence.")
                    val last = remember(results) { results.groupBy { it.result.testId }.mapValues { it.value.last() } }
                    tests.groupBy { it.category.ifBlank { "Autres" } }.forEach { (category, list) ->
                        Text(category, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        list.forEach { t -> TestRow(t, last[t.id]) { nav.go("labs/test/${t.id}") } }
                    }
                    AddTestButtons(onAdd = { testDialog = LabTestEntity(name = "") }, onSuggestions = { suggestions = true })
                }

                SectionCard("Prises de sang") {
                    if (panels.isEmpty()) EmptyHint("Aucune prise de sang enregistrée.")
                    val byPanel = remember(results) { results.groupBy { it.result.panelId } }
                    panels.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider()
                        val rs = byPanel[p.id].orEmpty()
                        val outside = rs.count { LabRanges.status(it.result.value, it.result.refLow, it.result.refHigh).let { s -> s == LabStatus.AU_DESSUS || s == LabStatus.EN_DESSOUS } }
                        Column(Modifier.fillMaxWidth().clickable { nav.go("labs/panel/${p.id}") }.padding(vertical = 6.dp)) {
                            Text(listOfNotNull(listDate(p.day), p.lab.takeIf { it.isNotBlank() }).joinToString(" · "), fontWeight = FontWeight.SemiBold)
                            Text(
                                (if (rs.size <= 1) "${rs.size} résultat" else "${rs.size} résultats") +
                                    (if (outside > 0) " · $outside hors intervalle" else ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    testDialog?.let { t -> LabTestDialog(t, tests, onDismiss = { testDialog = null }) }
    if (suggestions) LabSuggestionsDialog(tests) { suggestions = false }
}

@Composable
private fun TestRow(t: LabTestEntity, last: LabResultWithDay?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.name + if (t.active) "" else " (en pause)", fontWeight = FontWeight.SemiBold,
                color = if (t.active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                last?.let { "${LabRanges.value(it.result.value, t.unit)} · ${listDate(it.day)}" } ?: "Aucun résultat",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            last?.let { LabStatusPill(LabRanges.status(it.result.value, it.result.refLow, it.result.refHigh)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddTestButtons(onAdd: () -> Unit, onSuggestions: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onAdd) { Text("Ajouter une analyse") }
        TextButton(onClick = onSuggestions) { Text("Analyses courantes…", maxLines = 1) }
    }
}

/** Position par rapport à l'intervalle : texte et icône, jamais la couleur seule ; teintes neutres, sans alarme. */
@Composable
fun LabStatusPill(status: LabStatus) {
    when (status) {
        LabStatus.SANS -> Unit
        LabStatus.DANS -> Pill(status.label, Icons.Default.Check)
        LabStatus.AU_DESSUS -> Pill(status.label, Icons.Default.ArrowUpward, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        LabStatus.EN_DESSOUS -> Pill(status.label, Icons.Default.ArrowDownward, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
    }
}

/** Création ou modification d'une analyse : vous choisissez le nom, l'unité et l'intervalle de votre compte rendu. */
@Composable
fun LabTestDialog(initial: LabTestEntity, existing: List<LabTestEntity>, onDismiss: () -> Unit, onSaved: (Long) -> Unit = {}) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var name by remember(initial) { mutableStateOf(initial.name) }
    var unit by remember(initial) { mutableStateOf(initial.unit) }
    var low by remember(initial) { mutableStateOf(initial.refLow?.let { Num.format(it, 3) } ?: "") }
    var high by remember(initial) { mutableStateOf(initial.refHigh?.let { Num.format(it, 3) } ?: "") }
    var category by remember(initial) { mutableStateOf(initial.category) }
    var note by remember(initial) { mutableStateOf(initial.note) }
    val lowV = Num.parse(low); val highV = Num.parse(high)
    val badNumber = (low.isNotBlank() && lowV == null) || (high.isNotBlank() && highV == null)
    val badRange = !LabRanges.isValid(lowV, highV)
    val duplicate = name.isNotBlank() && existing.any { it.id != initial.id && FrenchText.normalize(it.name) == FrenchText.normalize(name) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Nouvelle analyse" else "Modifier l'analyse") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, "Nom (ex. Ferritine)")
                if (duplicate) Text("Une analyse porte déjà ce nom.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Field(unit, { unit = it }, "Unité (ex. µg/L)")
                Text("Intervalle de référence", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(low, { low = it }, "Min", Modifier.weight(1f), number = true)
                    Field(high, { high = it }, "Max", Modifier.weight(1f), number = true)
                }
                when {
                    badNumber -> Text("Saisissez des nombres, par exemple 0,45.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    badRange -> Text("Le minimum doit être inférieur ou égal au maximum.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> Text("Recopiez l'intervalle indiqué sur votre compte rendu (il varie selon les laboratoires). Une seule borne suffit ; laissez vide s'il n'y en a pas.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Field(category, { category = it }, "Catégorie (facultatif, ex. Thyroïde)")
                Field(note, { note = it }, "Note (facultatif)")
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !badNumber && !badRange && !duplicate, onClick = {
                val t = initial.copy(name = name.trim(), unit = unit.trim(), refLow = lowV, refHigh = highV, category = category.trim(), note = note.trim())
                scope.launch(Dispatchers.Main) {
                    val id = c.measures.saveTest(t)
                    onSaved(id)
                    onDismiss()
                }
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Analyses courantes à cocher : nom et unité habituels, sans intervalle (à recopier depuis votre compte rendu). */
@Composable
fun LabSuggestionsDialog(existing: List<LabTestEntity>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val available = remember(existing) { LabSuggestions.notYetAdded(existing.map { it.name }) }
    val checked = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Analyses courantes") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (available.isEmpty()) EmptyHint("Toutes les analyses courantes sont déjà dans votre liste.")
                else Text("Cochez celles qui figurent sur vos comptes rendus. Vous pourrez modifier l'unité et ajouter l'intervalle.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                available.groupBy { it.category }.forEach { (category, list) ->
                    Text(category, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    list.forEach { s ->
                        val on = s.name in checked
                        Row(Modifier.fillMaxWidth().clickable { if (on) checked.remove(s.name) else checked.add(s.name) }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, onCheckedChange = { if (on) checked.remove(s.name) else checked.add(s.name) })
                            Text(s.name, Modifier.weight(1f))
                            Text(s.unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = checked.isNotEmpty(), onClick = {
                val picked = available.filter { it.name in checked }
                scope.launch(Dispatchers.Main) {
                    c.measures.addSuggestions(picked)
                    toast(ctx, if (picked.size == 1) "1 analyse ajoutée" else "${picked.size} analyses ajoutées")
                    onDismiss()
                }
            }) { Text(if (checked.isEmpty()) "Ajouter" else "Ajouter (${checked.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/**
 * Saisie d'une prise de sang : une valeur par analyse (laisser vide ce qui n'a pas été dosé). L'intervalle de chaque
 * résultat reprend celui de l'analyse et peut être ajusté s'il diffère sur ce compte rendu.
 */
@Composable
fun LabPanelScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tests by c.db.measures().observeTests().collectAsStateWithLifecycle(emptyList())
    var panel by remember { mutableStateOf(LabPanelEntity(day = Dates.todayEpoch())) }
    var loaded by remember { mutableStateOf(id == 0L) }
    val values = remember { mutableStateMapOf<Long, String>() }
    val lows = remember { mutableStateMapOf<Long, String>() }
    val highs = remember { mutableStateMapOf<Long, String>() }
    val inPanel = remember { mutableStateListOf<Long>() }
    val editRange = remember { mutableStateListOf<Long>() }
    var testDialog by remember { mutableStateOf<LabTestEntity?>(null) }
    var suggestions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id == 0L) return@LaunchedEffect
        c.db.measures().panel(id)?.let { p ->
            panel = p
            c.db.measures().resultsOf(id).forEach { r ->
                values[r.testId] = Num.format(r.value, 3)
                lows[r.testId] = r.refLow?.let { Num.format(it, 3) } ?: ""
                highs[r.testId] = r.refHigh?.let { Num.format(it, 3) } ?: ""
                inPanel += r.testId
            }
        }
        loaded = true
    }

    fun lowOf(t: LabTestEntity) = lows[t.id] ?: t.refLow?.let { Num.format(it, 3) } ?: ""
    fun highOf(t: LabTestEntity) = highs[t.id] ?: t.refHigh?.let { Num.format(it, 3) } ?: ""
    val shown = tests.filter { it.active || it.id in inPanel }
    val badTests = shown.filter { t ->
        val v = values[t.id].orEmpty()
        (v.isNotBlank() && Num.parse(v) == null) ||
            (lowOf(t).isNotBlank() && Num.parse(lowOf(t)) == null) || (highOf(t).isNotBlank() && Num.parse(highOf(t)) == null) ||
            !LabRanges.isValid(Num.parse(lowOf(t)), Num.parse(highOf(t)))
    }
    val filled = shown.filter { Num.parse(values[it.id].orEmpty()) != null }

    AppScreen(if (id == 0L) "Nouvelle prise de sang" else "Prise de sang", onBack = { nav.popBackStack() }) { padding ->
        SensitiveGate("Santé") {
            if (!loaded) return@SensitiveGate
            ScrollColumn(padding) {
                SectionCard {
                    DateButton("Date du prélèvement", panel.day, clearable = false) { it?.let { d -> panel = panel.copy(day = d) } }
                    Field(panel.lab, { panel = panel.copy(lab = it) }, "Laboratoire (facultatif)")
                }
                SectionCard("Résultats") {
                    Text("Laissez vide ce qui n'a pas été dosé. Recopiez les valeurs dans l'unité de votre compte rendu.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (shown.isEmpty()) EmptyHint("Aucune analyse suivie pour l'instant : ajoutez celles de votre compte rendu.")
                    shown.forEach { t ->
                        ResultInput(
                            t, values[t.id].orEmpty(), lowOf(t), highOf(t), editing = t.id in editRange,
                            onValue = { values[t.id] = it },
                            onLow = { lows[t.id] = it }, onHigh = { highs[t.id] = it },
                            onToggleRange = { if (t.id in editRange) editRange.remove(t.id) else editRange.add(t.id) },
                        )
                    }
                    AddTestButtons(onAdd = { testDialog = LabTestEntity(name = "") }, onSuggestions = { suggestions = true })
                }
                SectionCard {
                    Field(panel.note, { panel = panel.copy(note = it) }, "Note (facultatif)", singleLine = false, minLines = 2)
                }
                if (badTests.isNotEmpty()) Text("À corriger : " + badTests.joinToString(", ") { it.name } + " (nombre ou intervalle illisible).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Button(
                    enabled = filled.isNotEmpty() && badTests.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val results = filled.map { t ->
                            LabResultEntity(panelId = 0, testId = t.id, value = Num.parse(values[t.id].orEmpty())!!, refLow = Num.parse(lowOf(t)), refHigh = Num.parse(highOf(t)))
                        }
                        scope.launch(Dispatchers.Main) {
                            c.measures.savePanel(panel.copy(lab = panel.lab.trim(), note = panel.note.trim()), results)
                            // Une analyse sans intervalle reprend celui saisi ici, pour les prochaines fois.
                            filled.filter { it.refLow == null && it.refHigh == null }.forEach { t ->
                                val l = Num.parse(lowOf(t)); val h = Num.parse(highOf(t))
                                if (l != null || h != null) c.measures.saveTest(t.copy(refLow = l, refHigh = h))
                            }
                            toast(ctx, "Prise de sang enregistrée")
                            nav.popBackStack()
                        }
                    },
                ) { Text(if (filled.isEmpty()) "Enregistrer" else "Enregistrer (${filled.size})") }
                if (id != 0L) TextButton(onClick = { confirmDelete = true }) { Text("Supprimer cette prise de sang") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    testDialog?.let { t -> LabTestDialog(t, tests, onDismiss = { testDialog = null }) }
    if (suggestions) LabSuggestionsDialog(tests) { suggestions = false }
    if (confirmDelete) ConfirmDialog(
        "Supprimer cette prise de sang ?", "Ses résultats seront supprimés aussi. Vous pourrez annuler juste après.", "Supprimer",
        onConfirm = {
            scope.launch(Dispatchers.Main) {
                val undo = c.measures.deletePanel(panel)
                c.undo.offer("Prise de sang supprimée", undo)
                nav.popBackStack()
            }
        },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun ResultInput(
    t: LabTestEntity, value: String, low: String, high: String, editing: Boolean,
    onValue: (String) -> Unit, onLow: (String) -> Unit, onHigh: (String) -> Unit, onToggleRange: () -> Unit,
) {
    val v = Num.parse(value)
    val l = Num.parse(low); val h = Num.parse(high)
    val range = LabRanges.label(l, h, t.unit)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value, onValueChange = onValue, label = { Text(t.name) }, singleLine = true,
            suffix = { if (t.unit.isNotBlank()) Text(t.unit) },
            isError = value.isNotBlank() && v == null,
            supportingText = { Text(range?.let { "Intervalle : $it" } ?: "Sans intervalle de référence") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (v != null) LabStatusPill(LabRanges.status(v, l, h))
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleRange) { Text(if (editing) "Fermer l'intervalle" else if (range == null) "Ajouter l'intervalle" else "Modifier l'intervalle") }
        }
        if (editing) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(low, onLow, "Min (${t.name})", Modifier.weight(1f), number = true)
            Field(high, onHigh, "Max (${t.name})", Modifier.weight(1f), number = true)
        }
    }
}

/** Une analyse dans le temps : courbe avec l'intervalle de référence, liste de tous les résultats. */
@Composable
fun LabTestScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val test by c.db.measures().observeTest(id).collectAsStateWithLifecycle(null)
    val tests by c.db.measures().observeTests().collectAsStateWithLifecycle(emptyList())
    val all by c.db.measures().observeResults().collectAsStateWithLifecycle(emptyList())
    val results = remember(all, id) { all.filter { it.result.testId == id } }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    AppScreen(test?.name ?: "Analyse", onBack = { nav.popBackStack() }, actions = {
        if (test != null) IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, "Modifier l'analyse") }
    }) { padding ->
        SensitiveGate("Santé") {
            val t = test ?: return@SensitiveGate
            ScrollColumn(padding) {
                Text(DISCLAIMER, style = MaterialTheme.typography.bodySmall)
                SectionCard {
                    val last = results.lastOrNull()
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Stat("Dernier résultat", last?.let { LabRanges.value(it.result.value, t.unit) } ?: "—", last?.let { listDate(it.day) }, Modifier.weight(1f))
                        Stat("Intervalle actuel", LabRanges.label(t.refLow, t.refHigh, t.unit) ?: "non renseigné", null, Modifier.weight(1f))
                    }
                    last?.let { LabStatusPill(LabRanges.status(it.result.value, it.result.refLow, it.result.refHigh)) }
                    if (t.note.isNotBlank()) Text(t.note, style = MaterialTheme.typography.bodyMedium)
                }
                if (results.isNotEmpty()) SectionCard("Courbe") {
                    MeasureChart(
                        points = results.map { ChartPoint(it.day, it.result.value) },
                        unit = t.unit, refLow = t.refLow, refHigh = t.refHigh, decimals = 3,
                        description = "Courbe ${t.name}, ${results.size} résultats" +
                            (LabRanges.label(t.refLow, t.refHigh, t.unit)?.let { ", intervalle $it" } ?: "") + ". La liste des résultats suit.",
                    )
                    if (t.refLow != null || t.refHigh != null) Text("Bande grise : intervalle de référence actuel de l'analyse.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SectionCard("Résultats") {
                    if (results.isEmpty()) EmptyHint("Aucun résultat pour l'instant. Ajoutez une prise de sang depuis l'écran Analyses de sang.")
                    results.asReversed().forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider()
                        Column(Modifier.fillMaxWidth().clickable { nav.go("labs/panel/${r.result.panelId}") }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(LabRanges.value(r.result.value, t.unit), fontWeight = FontWeight.SemiBold)
                            Text(listOfNotNull(listDate(r.day), r.lab.takeIf { it.isNotBlank() }, LabRanges.label(r.result.refLow, r.result.refHigh)?.let { "intervalle $it" }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LabStatusPill(LabRanges.status(r.result.value, r.result.refLow, r.result.refHigh))
                        }
                    }
                }
                SectionCard {
                    LabeledSwitch("Proposer à chaque prise de sang", t.active, "Désactivez pour une analyse ponctuelle : son historique est conservé.") { on ->
                        scope.launch { c.db.measures().upsertTest(t.copy(active = on)) }
                    }
                }
                TextButton(onClick = { confirmDelete = true }) { Text("Supprimer cette analyse") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    val t = test
    if (editing && t != null) LabTestDialog(t, tests, onDismiss = { editing = false })
    if (confirmDelete && t != null) ConfirmDialog(
        "Supprimer « ${t.name} » ?",
        when (results.size) {
            0 -> "Vous pourrez annuler juste après."
            1 -> "Son résultat sera supprimé aussi. Vous pourrez annuler juste après."
            else -> "Ses ${results.size} résultats seront supprimés aussi. Vous pourrez annuler juste après."
        },
        "Supprimer",
        onConfirm = {
            scope.launch(Dispatchers.Main) {
                val undo = c.measures.deleteTest(t)
                c.undo.offer("Analyse supprimée", undo)
                nav.popBackStack()
            }
        },
        onDismiss = { confirmDelete = false },
    )
}
