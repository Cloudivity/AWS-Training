package fr.mycopilot.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch

/** HOME-02 : listes du foyer. */
@Composable
fun HomeListsScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val lists by c.db.home().observeLists().collectAsStateWithLifecycle(emptyList())
    var newList by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(ListKind.COURSES) }

    AppScreen("Foyer", onBack = { nav.popBackStack() }, actions = {
        TextButton(onClick = { nav.go("expenses") }) { Text("Dépenses") }
    }, fab = {
        ExtendedFloatingActionButton(onClick = { newList = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Liste") })
    }) { padding ->
        ScrollColumn(padding) {
            if (lists.isEmpty()) EmptyHint("Aucune liste.")
            lists.forEach { l ->
                SectionCard(l.name, modifier = Modifier.clickable { nav.go("list/${l.id}") }, trailing = { Pill(l.kind.label) }) {}
            }
            OutlinedButton(onClick = { nav.go("agenda") }) { Icon(Icons.Default.Event, null); Text(" Événements familiaux (agenda)") }
            Spacer(Modifier.height(72.dp))
        }
    }
    if (newList) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newList = false },
            title = { Text("Nouvelle liste") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true)
                    ChoiceChips(ListKind.entries, kind, { it.label }) { it?.let { k -> kind = k } }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { val id = c.db.home().upsertList(HomeListEntity(name = name.trim(), kind = kind)); nav.go("list/$id") }
                    newList = false
                }) { Text("Créer") }
            },
            dismissButton = { TextButton(onClick = { newList = false }) { Text("Annuler") } },
        )
    }
}

@Composable
fun ListDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<HomeListEntity?>(null) }
    val items by c.db.home().observeItems(id).collectAsStateWithLifecycle(emptyList())
    var text by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { list = c.db.home().list(id) }

    fun add(raw: String) {
        // « lait, pain et œufs » → trois éléments
        val parts = raw.split(',', ';', '\n').flatMap { it.split(Regex("\\s+et\\s+")) }.map { it.trim() }.filter { it.isNotEmpty() }
        scope.launch { parts.forEach { c.db.home().upsertItem(ListItemEntity(listId = id, text = it.replaceFirstChar { ch -> ch.uppercase() })) } }
    }

    AppScreen(list?.name ?: "Liste", onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer la liste") }
    }) { padding ->
        ScrollColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(text, { text = it }, "Ajouter (séparer par des virgules)", Modifier.weight(1f))
                MicButton("Que faut-il ajouter ?") { add(it) }
                IconButton(enabled = text.isNotBlank(), onClick = { add(text); text = "" }) { Icon(Icons.Default.Add, "Ajouter") }
            }
            if (items.isEmpty()) EmptyHint("Liste vide.")
            items.forEach { i ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i.done, { d -> scope.launch { c.db.home().upsertItem(i.copy(done = d)) } })
                    Text(i.text, Modifier.weight(1f), textDecoration = if (i.done) TextDecoration.LineThrough else null)
                    IconButton(onClick = { scope.launch { c.db.home().deleteItem(i); c.undo.offer("Élément retiré") { c.db.home().upsertItem(i) } } }) { Icon(Icons.Default.Close, "Retirer") }
                }
            }
            if (items.any { it.done }) TextButton(onClick = {
                scope.launch {
                    val done = items.filter { it.done }
                    done.forEach { c.db.home().deleteItem(it) }
                    c.undo.offer("${done.size} élément(s) retiré(s)") { done.forEach { c.db.home().upsertItem(it) } }
                }
            }) { Text("Retirer les éléments cochés") }
        }
    }
    if (confirmDelete) list?.let { l ->
        ConfirmDialog("Supprimer « ${l.name} » ?", "La liste et ses éléments seront supprimés.", "Supprimer", onConfirm = {
            scope.launch { c.db.home().deleteItemsOf(l.id); c.db.home().deleteList(l); nav.popBackStack() }
        }, onDismiss = { confirmDelete = false })
    }
}

/** FIN-02 (sous-ensemble V1) : dépenses rapides, montant et devise toujours explicites. */
@Composable
fun ExpensesScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val expenses by c.db.home().observeExpenses().collectAsStateWithLifecycle(emptyList())
    var dialog by remember { mutableStateOf<ExpenseEntity?>(null) }
    val monthStart = Dates.today().withDayOfMonth(1).toEpochDay()

    AppScreen("Dépenses", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { dialog = ExpenseEntity(amount = 0.0, date = Dates.todayEpoch()) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Dépense") })
    }) { padding ->
        SensitiveGate("Finances") {
            ScrollColumn(padding) {
                val month = expenses.filter { it.date >= monthStart && it.status == ExpenseStatus.PAYEE }
                SectionCard("Ce mois-ci") {
                    month.groupBy { it.currency }.forEach { (cur, list) -> KeyValue("Total payé ($cur)", "%.2f".format(list.sumOf { it.amount })) }
                    month.groupBy { it.category.ifBlank { "Sans catégorie" } }.forEach { (cat, list) ->
                        Row { Text(cat, Modifier.weight(1f)); Text(list.groupBy { it.currency }.entries.joinToString { (cur, l) -> "%.2f %s".format(l.sumOf { it.amount }, cur) }) }
                    }
                    if (month.isEmpty()) EmptyHint("Aucune dépense ce mois-ci.")
                }
                expenses.take(100).forEach { e ->
                    SectionCard(modifier = Modifier.clickable { dialog = e }) {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text(e.category.ifBlank { "Dépense" }, fontWeight = FontWeight.SemiBold)
                                Text("${Dates.formatDay(e.date)} · ${e.status.label}" + if (e.note.isNotBlank()) " · ${e.note}" else "", style = MaterialTheme.typography.bodySmall)
                            }
                            Text("%.2f %s".format(e.amount, e.currency), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(72.dp))
            }
        }
    }
    dialog?.let { e ->
        var cur by remember(e) { mutableStateOf(e) }
        var amount by remember(e) { mutableStateOf(if (e.amount == 0.0) "" else e.amount.toString()) }
        var duplicate by remember(e) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (e.id == 0L) "Nouvelle dépense" else "Dépense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(amount, { amount = it.replace(',', '.') }, Modifier.weight(1f), label = { Text("Montant") }, singleLine = true)
                        OutlinedTextField(cur.currency, { cur = cur.copy(currency = it.uppercase().take(3)) }, Modifier.width(90.dp), label = { Text("Devise") }, singleLine = true)
                    }
                    OutlinedTextField(cur.category, { cur = cur.copy(category = it) }, label = { Text("Catégorie") }, singleLine = true)
                    DateButton("Date", cur.date) { it?.let { d -> cur = cur.copy(date = d) } }
                    ChoiceChips(ExpenseStatus.entries, cur.status, { it.label }) { it?.let { s -> cur = cur.copy(status = s) } }
                    OutlinedTextField(cur.note, { cur = cur.copy(note = it) }, label = { Text("Note") })
                    if (duplicate) Text("Une dépense du même montant existe déjà ce jour-là. Enregistrer quand même ?", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                val value = amount.toDoubleOrNull()
                TextButton(enabled = value != null && value > 0 && cur.currency.length == 3, onClick = {
                    scope.launch {
                        val toSave = cur.copy(amount = value!!)
                        if (!duplicate && e.id == 0L && c.db.home().sameDayAmount(toSave.date, toSave.amount).isNotEmpty()) { duplicate = true; return@launch }
                        c.db.home().upsertExpense(toSave); dialog = null
                    }
                }) { Text(if (duplicate) "Enregistrer quand même" else "Enregistrer") }
            },
            dismissButton = {
                Row {
                    if (e.id != 0L) TextButton(onClick = { scope.launch { c.db.home().deleteExpense(e); c.undo.offer("Dépense supprimée") { c.db.home().upsertExpense(e) } }; dialog = null }) { Text("Supprimer") }
                    TextButton(onClick = { dialog = null }) { Text("Annuler") }
                }
            },
        )
    }
}
