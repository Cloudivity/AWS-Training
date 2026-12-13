package fr.mycopilot.app.ui.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.data.db.CaptureEntity
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.NoteEntity
import fr.mycopilot.app.data.db.NoteKind
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.InboxProposal
import fr.mycopilot.app.domain.ParserContext
import fr.mycopilot.app.domain.VoiceCommandParser
import fr.mycopilot.app.ui.assistant.describe
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.MicButton
import fr.mycopilot.app.ui.components.MultiChips
import fr.mycopilot.app.ui.components.Pill
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.rememberVoiceInput
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val urlRegex = Regex("https?://\\S+")

fun extractUrl(text: String): String? = urlRegex.find(text)?.value?.trimEnd('.', ',', ')', ';')

/** TASK-01 : capture immédiate, même sans réseau ; aucune classification exigée. */
@Composable
fun CaptureDialog(initial: String = "", onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initial) }
    var source by remember { mutableStateOf(CaptureSource.TEXTE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Capture rapide") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Tâche, idée, lien, engagement…") },
                    trailingIcon = { MicButton { text = if (text.isBlank()) it else "$text $it"; source = CaptureSource.VOIX } },
                )
                Text("Enregistrée immédiatement ; le classement peut attendre.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = {
                val t = text.trim()
                scope.launch { c.db.captures().upsert(CaptureEntity(text = t, source = source, url = extractUrl(t))) }
                toast(ctx, "Capturé dans la boîte de réception")
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun InboxScreen(nav: NavController, startCapture: Boolean) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val items by c.db.captures().observeInbox().collectAsStateWithLifecycle(emptyList())
    var showCapture by remember { mutableStateOf(startCapture) }
    var selected by remember { mutableStateOf<CaptureEntity?>(null) }
    val today = Dates.today()

    AppScreen(
        title = "Boîte de réception",
        actions = {
            IconButton(onClick = { nav.go("braindump") }) { Icon(Icons.Default.Psychology, "Vide-tête") }
            MicButton("Dictée libre") { t -> scope.launch { c.db.captures().upsert(CaptureEntity(text = t, source = CaptureSource.VOIX, url = extractUrl(t))) } }
            IconButton(onClick = { nav.go("search") }) { Icon(Icons.Default.Search, "Rechercher") }
        },
        fab = { FloatingActionButton(onClick = { showCapture = true }) { Icon(Icons.Default.Add, "Capturer") } },
    ) { padding ->
        ScrollColumn(padding) {
            if (items.isEmpty()) EmptyHint("Boîte vide. Capturez depuis le bouton +, le widget, la dictée, le vide-tête ou le menu de partage Android.")
            items.forEach { cap ->
                val suggestion = remember(cap.id) { VoiceCommandParser.parse(cap.text, ParserContext(today)).firstOrNull() }
                SectionCard(modifier = Modifier.clickable { selected = cap }) {
                    Text(cap.text, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(cap.source.label)
                        Text(Dates.formatDateTime(cap.createdAt), style = MaterialTheme.typography.bodySmall)
                    }
                    if (suggestion != null && suggestion !is InboxProposal) Text("Suggestion : ${describe(suggestion).first}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    if (showCapture) CaptureDialog(onDismiss = { showCapture = false })

    selected?.let { cap ->
        ClassifyDialog(
            cap,
            onDismiss = { selected = null },
            onTask = {
                scope.launch {
                    val id = c.tasks.save(TaskEntity(title = cap.text.take(200), description = cap.url ?: "", status = TaskStatus.A_FAIRE, space = VoiceCommandParser.guessSpace(fr.mycopilot.app.domain.FrenchText.normalize(cap.text))))
                    c.db.captures().markProcessed(cap.id)
                    nav.go("task/$id")
                }
                selected = null
            },
            onNote = { idea ->
                scope.launch {
                    c.db.notes().upsert(NoteEntity(title = cap.text.lineSequence().first().take(80), body = cap.text, kind = if (idea) NoteKind.IDEE else NoteKind.NOTE, source = cap.url ?: "Capture"))
                    c.db.captures().markProcessed(cap.id)
                }
                toast(ctx, if (idea) "Idée enregistrée" else "Note enregistrée")
                selected = null
            },
            onVideo = { url ->
                scope.launch { c.db.captures().markProcessed(cap.id) }
                nav.go("videoEdit/0?url=${enc(url)}")
                selected = null
            },
            onAnalyze = {
                nav.go("assistant?text=${enc(cap.text)}")
                scope.launch { c.db.captures().markProcessed(cap.id) }
                selected = null
            },
            onDelete = {
                scope.launch { c.db.captures().delete(cap) }
                c.undo.offer("Capture supprimée") { c.db.captures().upsert(cap) }
                selected = null
            },
        )
    }
}

/** TASK-02 : transformer une capture en tâche, note, idée, vidéo ou laisser l'assistant proposer (rendez-vous, dépense, décision…). */
@Composable
private fun ClassifyDialog(
    cap: CaptureEntity, onDismiss: () -> Unit, onTask: () -> Unit, onNote: (Boolean) -> Unit,
    onVideo: (String) -> Unit, onAnalyze: () -> Unit, onDelete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Traiter la capture") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(cap.text, maxLines = 4)
                OutlinedButton(onClick = onTask, modifier = Modifier.fillMaxWidth()) { Text("Tâche") }
                OutlinedButton(onClick = { onNote(false) }, modifier = Modifier.fillMaxWidth()) { Text("Note") }
                OutlinedButton(onClick = { onNote(true) }, modifier = Modifier.fillMaxWidth()) { Text("Idée") }
                cap.url?.let { url -> OutlinedButton(onClick = { onVideo(url) }, modifier = Modifier.fillMaxWidth()) { Text("Vidéo / ressource") } }
                OutlinedButton(onClick = onAnalyze, modifier = Modifier.fillMaxWidth()) { Text("Analyser : rendez-vous, dépense, décision…") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Plus tard") } },
        dismissButton = { IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Supprimer") } },
    )
}

/** Contenu reçu par le menu de partage Android (TASK-01, VID-02). */
@Composable
fun ShareScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val incoming by c.incoming.collectAsStateWithLifecycle()
    val shared = incoming as? IncomingAction.Shared
    val text = shared?.text ?: ""
    val url = extractUrl(text)
    fun done() { c.incoming.value = null; nav.popBackStack() }

    AppScreen("Partage reçu", onBack = { done() }) { padding ->
        ScrollColumn(padding) {
            if (shared == null) { EmptyHint("Aucun contenu partagé."); return@ScrollColumn }
            SectionCard { Text(shared.subject?.let { "$it\n$text" } ?: text) }
            if (url != null) Button(onClick = {
                c.incoming.value = null
                nav.popBackStack()
                nav.go("videoEdit/0?url=${enc(url)}&title=${enc(shared.subject)}")
            }, modifier = Modifier.fillMaxWidth()) { Text("Ajouter à la vidéothèque") }
            OutlinedButton(onClick = {
                scope.launch { c.db.captures().upsert(CaptureEntity(text = listOfNotNull(shared.subject, text).joinToString("\n"), source = CaptureSource.PARTAGE, url = url)) }
                toast(ctx, "Capturé dans la boîte de réception")
                done()
            }, modifier = Modifier.fillMaxWidth()) { Text("Capturer dans la boîte de réception") }
            OutlinedButton(onClick = {
                c.incoming.value = null
                nav.popBackStack()
                nav.go("assistant?text=${enc(text)}")
            }, modifier = Modifier.fillMaxWidth()) { Text("Analyser avec l'assistant") }
        }
    }
}

/** TASK-10 : recherche par mots, avec résultats isolés par espace. */
@Composable
fun SearchScreen(nav: NavController) {
    val c = LocalContainer.current
    var q by remember { mutableStateOf("") }
    var spaces by remember { mutableStateOf(Space.entries.filter { !it.sensitive }.toSet()) }
    val voice = rememberVoiceInput { q = it }
    val tasks by remember(q, spaces) { if (q.length >= 2) c.db.tasks().search(q, spaces.toList()) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val notes by remember(q, spaces) { if (q.length >= 2) c.db.notes().search(q, spaces.toList()) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val videos by c.db.videos().observeAll().collectAsStateWithLifecycle(emptyList())
    val videoNotes by remember(q) { if (q.length >= 2) c.db.videos().searchNotes(q) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val nq = fr.mycopilot.app.domain.FrenchText.normalize(q)
    val matchedVideos = if (q.length < 2) emptyList() else videos.filter { v ->
        v.space in spaces && listOf(v.title, v.tags, v.collection, v.author, v.theme).any { fr.mycopilot.app.domain.FrenchText.normalize(it).contains(nq) }
    }

    AppScreen("Rechercher", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("Mots, projet, tag…") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = { IconButton(onClick = voice) { Icon(androidx.compose.material.icons.Icons.Default.Search, "Dicter la recherche") } })
            Text("Espaces inclus (les espaces sensibles ne sont inclus que sur sélection explicite)", style = MaterialTheme.typography.bodySmall)
            MultiChips(Space.entries, spaces, { it.label + if (it.sensitive) " 🔒" else "" }) { s -> spaces = if (s in spaces) spaces - s else spaces + s }
            if (tasks.isNotEmpty()) SectionCard("Tâches (${tasks.size})") {
                tasks.forEach { t -> Text("• ${t.title} — ${t.status.label}", modifier = Modifier.clickable { nav.go("task/${t.id}") }) }
            }
            if (notes.isNotEmpty()) SectionCard("Notes (${notes.size})") {
                notes.forEach { n -> Text("• ${n.title}", modifier = Modifier.clickable { nav.go("note/${n.id}") }) }
            }
            if (matchedVideos.isNotEmpty() || videoNotes.isNotEmpty()) SectionCard("Vidéothèque") {
                matchedVideos.forEach { v -> Text("• ${v.title}", fontWeight = FontWeight.Medium, modifier = Modifier.clickable { nav.go("video/${v.id}") }) }
                videoNotes.forEach { n -> Text("• Note « ${n.text} »", modifier = Modifier.clickable { nav.go("video/${n.videoId}") }) }
            }
            if (q.length >= 2 && tasks.isEmpty() && notes.isEmpty() && matchedVideos.isEmpty() && videoNotes.isEmpty()) EmptyHint("Aucun résultat dans les espaces sélectionnés.")
        }
    }
}
