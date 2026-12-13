package fr.mycopilot.app.ui.activation

import android.content.Intent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.mycopilot.app.data.Launchers
import fr.mycopilot.app.data.db.ExperienceEntity
import fr.mycopilot.app.data.db.LauncherKind
import fr.mycopilot.app.data.db.TaskLauncherEntity
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.ExperienceInsights
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.TextInputDialog
import fr.mycopilot.app.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

/** Échelle 0–10 en un geste : onze pastilles, toucher à nouveau efface (« non renseigné » ≠ 0). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScoreRow(label: String, value: Int?, low: String, high: String, onChange: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(value?.let { "$it/10" } ?: "—", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (0..10).forEach { n ->
                val sel = value == n
                Surface(
                    shape = CircleShape,
                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    contentColor = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(40.dp).clickable { onChange(if (sel) null else n) }
                        .semantics { role = Role.RadioButton; selected = sel; contentDescription = "$label : $n sur 10" },
                ) { Box(contentAlignment = Alignment.Center) { Text("$n", fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) } }
            }
        }
        Row {
            Text("0 = $low", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("10 = $high", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun PleasureScore(label: String, value: Int?, onChange: (Int?) -> Unit) = ScoreRow(label, value, "aucun", "énorme", onChange)

@Composable
fun EffortScore(label: String, value: Int?, onChange: (Int?) -> Unit) = ScoreRow(label, value, "aucun effort", "épuisant", onChange)

/** Le pari avant d'agir : plaisir et effort attendus. Facultatif, mais c'est lui qui rend l'écart visible. */
@Composable
fun BetDialog(title: String, confirmLabel: String, onBet: (Int?, Int?) -> Unit, onDismiss: () -> Unit, askEffort: Boolean = true) {
    var pleasure by remember { mutableStateOf<Int?>(null) }
    var effort by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Votre pari") },
        text = {
            // Défilant : sur un petit écran ou en grands caractères, les deux échelles ne tiennent pas.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text("Sans réfléchir : combien pensez-vous en tirer ? On comparera après.", style = MaterialTheme.typography.bodySmall)
                PleasureScore("Plaisir attendu", pleasure) { pleasure = it }
                if (askEffort) EffortScore("Effort attendu", effort) { effort = it }
            }
        },
        confirmButton = { Button(onClick = { onBet(pleasure, effort) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** « Comment c'était ? » : plaisir et effort vécus, puis l'écart avec le pari. */
@Composable
fun RateDialog(e: ExperienceEntity, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var pleasure by remember { mutableStateOf<Int?>(null) }
    var effort by remember { mutableStateOf<Int?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    if (feedback != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Prévu / vécu") },
            text = { Text(feedback!!) },
            confirmButton = { Button(onClick = onDismiss) { Text("Fermer") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comment c'était ?") },
        text = {
            // Défilant : sur un petit écran ou en grands caractères, les deux échelles ne tiennent pas.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(e.title, fontWeight = FontWeight.SemiBold)
                val bet = listOfNotNull(e.expectedPleasure?.let { "plaisir $it" }, e.expectedEffort?.let { "effort $it" })
                if (bet.isNotEmpty()) Text("Votre pari : " + bet.joinToString(", ") + ".", style = MaterialTheme.typography.bodySmall)
                PleasureScore("Plaisir vécu", pleasure) { pleasure = it }
                EffortScore("Effort vécu", effort) { effort = it }
            }
        },
        confirmButton = {
            Button(enabled = pleasure != null || effort != null, onClick = {
                scope.launch(Dispatchers.Main) { feedback = ExperienceInsights.feedback(c.activation.rate(e, pleasure, effort)) }
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { scope.launch(Dispatchers.Main) { c.activation.skip(e); onDismiss() } }) { Text("Pas fait") }
                TextButton(onClick = onDismiss) { Text("Plus tard") }
            }
        },
    )
}

/** Expériences pariées qui attendent leur « Comment c'était ? » (48 dernières heures). */
@Composable
fun PendingExperiencesCard(compact: Boolean = false) {
    val c = LocalContainer.current
    val pending by c.db.activation().observePendingExperiences().collectAsStateWithLifecycle(emptyList())
    val now = System.currentTimeMillis()
    val shown = pending.filter { now - it.plannedAt < 48 * 3_600_000L }
    var rating by remember { mutableStateOf<ExperienceEntity?>(null) }
    if (shown.isEmpty()) return
    SectionCard("Comment c'était ?") {
        if (!compact) Text("Notez ce que vous avez vécu : c'est ce qui montre l'écart avec l'envie à l'avance.", style = MaterialTheme.typography.bodySmall)
        shown.take(if (compact) 2 else 6).forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.title, fontWeight = FontWeight.Medium)
                    Text(
                        (if (e.dueAt > now) "en cours · " else "") + "pari à ${Dates.formatClock(e.plannedAt)}" +
                            (e.expectedPleasure?.let { " · plaisir prévu $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { rating = e }) { Text("Noter") }
            }
        }
    }
    rating?.let { RateDialog(it) { rating = null } }
}

/** Lecture à voix haute sur demande (jamais en mode professionnel confidentiel). */
@Composable
fun rememberSpeaker(): (String) -> Unit {
    val ctx = LocalContext.current
    val c = LocalContainer.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { holder[0]?.stop(); holder[0]?.shutdown(); holder[0] = null } }
    return { text ->
        if (c.settings.value.confidentialPro) {
            Toast.makeText(ctx, "Mode professionnel confidentiel : lecture à voix haute désactivée.", Toast.LENGTH_SHORT).show()
        } else {
            val existing = holder[0]
            if (existing != null) existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fog")
            else {
                var tts: TextToSpeech? = null
                tts = TextToSpeech(ctx.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        tts?.language = Locale.FRANCE
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fog")
                    } else Toast.makeText(ctx, "Synthèse vocale indisponible sur cet appareil.", Toast.LENGTH_SHORT).show()
                }
                holder[0] = tts
            }
        }
    }
}

private fun iconOf(kind: LauncherKind): ImageVector = when (kind) {
    LauncherKind.LIEN -> Icons.Default.Link
    LauncherKind.FICHIER -> Icons.Default.Description
    LauncherKind.APPLI -> Icons.Default.Apps
    LauncherKind.TELEPHONE -> Icons.Default.Phone
}

/** Kit de démarrage d'une tâche : ce qui s'ouvre quand on touche « Commencer ». */
@Composable
fun LaunchKitSection(taskId: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launchers by remember(taskId) { c.db.activation().observeLaunchers(taskId) }.collectAsStateWithLifecycle(emptyList())
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<LauncherKind?>(null) }
    var pickApp by remember { mutableStateOf(false) }

    fun add(kind: LauncherKind, target: String, label: String = "") = scope.launch(Dispatchers.Main) {
        c.db.activation().upsertLauncher(TaskLauncherEntity(taskId = taskId, kind = kind, target = target, label = label, position = launchers.size))
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
            }.getOrNull()
            add(LauncherKind.FICHIER, uri.toString(), name ?: "")
        }
    }

    SectionCard("Pour commencer en un geste", trailing = {
        Box {
            TextButton(onClick = { menu = true }) { Icon(Icons.Default.Add, null); Text(" Ajouter") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Un lien (site, document en ligne)") }, leadingIcon = { Icon(Icons.Default.Link, null) }, onClick = { menu = false; ask = LauncherKind.LIEN })
                DropdownMenuItem(text = { Text("Un fichier du téléphone") }, leadingIcon = { Icon(Icons.Default.Description, null) }, onClick = { menu = false; pickFile.launch(arrayOf("*/*")) })
                DropdownMenuItem(text = { Text("Une application") }, leadingIcon = { Icon(Icons.Default.Apps, null) }, onClick = { menu = false; pickApp = true })
                DropdownMenuItem(text = { Text("Un numéro à composer") }, leadingIcon = { Icon(Icons.Default.Phone, null) }, onClick = { menu = false; ask = LauncherKind.TELEPHONE })
            }
        }
    }) {
        if (launchers.isEmpty()) EmptyHint("Ce qu'il faut ouvrir pour commencer (site, fichier, application, numéro) : « Commencer » l'ouvre directement avec le minuteur.")
        launchers.forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(iconOf(l.kind), null)
                Column(Modifier.weight(1f).clickable { Launchers.open(ctx, l)?.let { toast(ctx, it) } }.heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                    Text("  " + Launchers.describe(l), maxLines = 1)
                    Text("  ${l.kind.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { Launchers.open(ctx, l)?.let { toast(ctx, it) } }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Ouvrir ${Launchers.describe(l)}") }
                IconButton(onClick = { scope.launch(Dispatchers.Main) { c.db.activation().deleteLauncher(l) } }) { Icon(Icons.Default.Close, "Retirer ${Launchers.describe(l)}") }
            }
        }
    }

    when (ask) {
        LauncherKind.LIEN -> TextInputDialog("Lien à ouvrir", "Adresse (ex. docs.aws.amazon.com)", singleLine = true, confirmLabel = "Ajouter", onConfirm = { v ->
            val url = Launchers.normalizeUrl(v)
            if (url == null) toast(ctx, "Adresse non reconnue : utilisez une adresse web (https://…).") else add(LauncherKind.LIEN, url)
        }, onDismiss = { ask = null })
        LauncherKind.TELEPHONE -> TextInputDialog("Numéro à composer", "Numéro (rien n'est appelé sans vous)", singleLine = true, confirmLabel = "Ajouter", onConfirm = { v ->
            val n = Launchers.normalizePhone(v)
            if (n == null) toast(ctx, "Numéro non reconnu.") else add(LauncherKind.TELEPHONE, n)
        }, onDismiss = { ask = null })
        else -> Unit
    }
    if (pickApp) {
        val apps = remember { Launchers.installedApps(ctx) }
        AlertDialog(
            onDismissRequest = { pickApp = false },
            title = { Text("Application à ouvrir") },
            text = {
                if (apps.isEmpty()) EmptyHint("Aucune application trouvée.")
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        Text(app.label, modifier = Modifier.fillMaxWidth().clickable { add(LauncherKind.APPLI, app.packageName, app.label); pickApp = false }.heightIn(min = 44.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickApp = false }) { Text("Fermer") } },
        )
    }
}

/** Boutons du kit pendant un minuteur : rouvrir ce qu'il faut sans chercher. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaunchKitChips(taskId: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val launchers by remember(taskId) { c.db.activation().observeLaunchers(taskId) }.collectAsStateWithLifecycle(emptyList())
    if (launchers.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        launchers.forEach { l ->
            OutlinedButton(onClick = { Launchers.open(ctx, l)?.let { toast(ctx, it) } }) {
                Icon(iconOf(l.kind), null, Modifier.size(18.dp)); Text(" " + Launchers.describe(l), maxLines = 1)
            }
        }
    }
}
