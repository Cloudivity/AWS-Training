package fr.mycopilot.app.ui.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.NoteEntity
import fr.mycopilot.app.data.db.NoteKind
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.launch

/** SERV-01 : base de connaissances personnelle. */
@Composable
fun NotesScreen(nav: NavController) {
    val c = LocalContainer.current
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<NoteKind?>(null) }
    var showSensitive by remember { mutableStateOf(false) }
    val spaces = Space.entries.filter { showSensitive || !it.sensitive }
    val notes by remember(query, showSensitive) {
        if (query.isBlank()) c.db.notes().observe(spaces) else c.db.notes().search(query, spaces)
    }.collectAsStateWithLifecycle(emptyList())

    AppScreen("Notes", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { nav.go("note/0") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Note") })
    }) { padding ->
        ScrollColumn(padding) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Rechercher") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
            ChoiceChips(NoteKind.entries, kind, { it.label }, allowDeselect = true) { kind = it }
            FilterChip(showSensitive, { showSensitive = !showSensitive }, label = { Text("Inclure les espaces sensibles") }, leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.size(16.dp)) })
            val visible = notes.filter { kind == null || it.kind == kind }
            if (visible.isEmpty()) EmptyHint("Aucune note.")
            val body: @Composable () -> Unit = {
                visible.forEach { n ->
                    SectionCard(n.title.ifBlank { "Sans titre" }, modifier = Modifier.clickable { nav.go("note/${n.id}") }, trailing = { Pill(n.kind.label) }) {
                        if (n.body.isNotBlank()) Text(n.body, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Text("${n.space.label} · ${Dates.formatDateTime(n.updatedAt)}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (showSensitive) SensitiveGate("Notes sensibles") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { body() } } else body()
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
fun NoteEditScreen(nav: NavController, id: Long, projectId: Long?) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val projects by c.db.projects().observe(false).collectAsStateWithLifecycle(emptyList())
    var n by remember { mutableStateOf<NoteEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        n = if (id != 0L) c.db.notes().get(id) else NoteEntity(title = "", projectId = projectId, space = if (projectId != null) Space.TRAVAIL else Space.PERSONNEL)
    }
    AppScreen(if (id == 0L) "Nouvelle note" else "Note", onBack = { nav.popBackStack() }, actions = {
        if (id != 0L) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Supprimer") }
    }) { padding ->
        val cur = n ?: return@AppScreen
        val content: @Composable () -> Unit = {
            ScrollColumn(padding) {
                Field(cur.title, { n = cur.copy(title = it) }, "Titre")
                Row {
                    Field(cur.body, { n = cur.copy(body = it) }, "Contenu", Modifier.weight(1f), singleLine = false, minLines = 6)
                    MicButton("Dictez votre note") { s -> n = cur.copy(body = (cur.body + if (cur.body.isBlank()) "" else "\n") + s) }
                }
                ChoiceChips(NoteKind.entries, cur.kind, { it.label }) { it?.let { k -> n = cur.copy(kind = k) } }
                Text("Espace", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(Space.entries, cur.space, { it.label + if (it.sensitive) " 🔒" else "" }) { it?.let { s -> n = cur.copy(space = s) } }
                Dropdown("Projet", projects, projects.firstOrNull { it.id == cur.projectId }, { it.name }, noneLabel = "Aucun") { n = cur.copy(projectId = it?.id) }
                Field(cur.source, { n = cur.copy(source = it) }, "Source (lien, livre, réunion…)")
                Button(enabled = cur.title.isNotBlank() || cur.body.isNotBlank(), onClick = {
                    scope.launch {
                        c.db.notes().upsert(cur.copy(title = cur.title.ifBlank { cur.body.lineSequence().first().take(60) }, updatedAt = System.currentTimeMillis()))
                        nav.popBackStack()
                    }
                }) { Text("Enregistrer") }
            }
        }
        if (cur.space.sensitive && id != 0L) SensitiveGate(cur.space.label) { content() } else content()
        if (confirmDelete) ConfirmDialog("Supprimer la note ?", "Action annulable quelques secondes.", "Supprimer", onConfirm = {
            scope.launch { c.db.notes().delete(cur); nav.popBackStack(); c.undo.offer("Note supprimée") { c.db.notes().upsert(cur) } }
        }, onDismiss = { confirmDelete = false })
    }
}
