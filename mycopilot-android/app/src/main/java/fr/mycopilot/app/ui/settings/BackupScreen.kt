package fr.mycopilot.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.backup.BackupCodec
import fr.mycopilot.app.data.backup.BackupException
import fr.mycopilot.app.data.backup.BackupSummary
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.ChoiceChips
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import fr.mycopilot.app.ui.components.SensitiveGate
import fr.mycopilot.app.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sauvegarde chiffrée, restauration et sauvegarde automatique hebdomadaire. */
@Composable
fun BackupScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val auto by c.backup.state.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf<String?>(null) }
    var askCreatePassword by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<ByteArray?>(null) }
    var askAutoPassword by remember { mutableStateOf(false) }
    var enableAfterSetup by remember { mutableStateOf(false) }

    val startRestore = rememberRestoreFlow(onBusy = { busy = it }) { summary ->
        toast(ctx, "Sauvegarde du ${Dates.formatDateTime(summary.createdAt)} restaurée")
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val bytes = pendingFile
        pendingFile = null
        if (uri == null || bytes == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri, "w")!!.use { it.write(bytes) } }.isSuccess
            }
            toast(ctx, if (ok) "Sauvegarde chiffrée enregistrée" else "Écriture impossible à cet emplacement")
        }
    }

    fun runAutoNow() {
        busy = "Sauvegarde en cours…"
        scope.launch {
            val msg = try {
                "Sauvegarde enregistrée : ${c.backup.runAuto(force = true)}"
            } catch (e: BackupException) {
                e.message ?: "Sauvegarde impossible"
            }
            busy = null
            toast(ctx, msg)
        }
    }

    fun finishAutoSetup() {
        val s = c.backup.state.value
        when {
            s.folder == null -> Unit
            !s.hasPassword -> askAutoPassword = true
            enableAfterSetup -> {
                enableAfterSetup = false
                c.backup.setEnabled(true)
                runAutoNow()
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) { enableAfterSetup = false; return@rememberLauncherForActivityResult }
        c.backup.setFolder(uri)
        finishAutoSetup()
    }

    AppScreen("Sauvegarde et restauration", onBack = { nav.popBackStack() }) { padding ->
        SensitiveGate("Sauvegardes") {
            ScrollColumn(padding) {
                SectionCard("Sauvegarde chiffrée") {
                    Text(
                        "Toutes vos données (y compris santé, finances et journal) et vos réglages, dans un seul fichier chiffré " +
                            "avec un mot de passe que vous choisissez. Sans ce mot de passe, le fichier est illisible : il ne peut pas être retrouvé.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Les identifiants des sites de formation ne sont jamais sauvegardés : ressaisissez-les après une restauration sur un autre téléphone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { askCreatePassword = true }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Backup, null); Text("  Créer une sauvegarde…")
                    }
                    OutlinedButton(onClick = startRestore, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Restore, null); Text("  Restaurer une sauvegarde…")
                    }
                }

                SectionCard("Sauvegarde automatique") {
                    LabeledSwitch(
                        "Chaque semaine",
                        auto.enabled,
                        "Un fichier chiffré est déposé dans le dossier choisi (carte SD, Google Drive, OneDrive…). " +
                            "Les ${auto.keep} plus récents sont conservés.",
                    ) { on ->
                        if (!on) c.backup.setEnabled(false)
                        else if (auto.folder == null) { enableAfterSetup = true; folderPicker.launch(null) }
                        else if (!auto.hasPassword) { enableAfterSetup = true; askAutoPassword = true }
                        else { c.backup.setEnabled(true); runAutoNow() }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Folder, null, Modifier.size(20.dp))
                        Text(auto.folderLabel ?: if (auto.folder != null) "Dossier choisi" else "Aucun dossier", Modifier.weight(1f))
                        TextButton(onClick = { folderPicker.launch(null) }) { Text(if (auto.folder == null) "Choisir…" else "Changer…") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (auto.hasPassword) "Mot de passe défini" else "Mot de passe non défini", Modifier.weight(1f))
                        TextButton(onClick = { askAutoPassword = true }) { Text(if (auto.hasPassword) "Modifier…" else "Définir…") }
                    }
                    Text("Fichiers conservés", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf(2, 4, 8, 12), auto.keep, { "$it" }) { it?.let(c.backup::setKeep) }
                    Text(
                        if (auto.lastAt > 0) "Dernière sauvegarde : ${Dates.formatDateTime(auto.lastAt)}" else "Aucune sauvegarde automatique pour l'instant.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    auto.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = { runAutoNow() }, enabled = auto.folder != null && auto.hasPassword) { Text("Sauvegarder maintenant") }
                }
            }
        }
    }

    if (askCreatePassword) PasswordDialog(
        title = "Mot de passe de la sauvegarde",
        confirm = true,
        onDismiss = { askCreatePassword = false },
    ) { pw ->
        askCreatePassword = false
        busy = "Chiffrement…"
        scope.launch {
            val bytes = runCatching { c.backup.create(pw) }.getOrNull()
            pw.fill('\u0000')
            busy = null
            if (bytes == null) { toast(ctx, "Sauvegarde impossible"); return@launch }
            pendingFile = bytes
            saver.launch(c.backup.suggestedName())
        }
    }

    if (askAutoPassword) PasswordDialog(
        title = "Mot de passe des sauvegardes automatiques",
        confirm = true,
        note = "Conservé chiffré sur ce téléphone pour les sauvegardes hebdomadaires. Notez-le ailleurs : il sera demandé pour restaurer.",
        onDismiss = { askAutoPassword = false; enableAfterSetup = false },
    ) { pw ->
        askAutoPassword = false
        c.backup.setPassword(pw)
        pw.fill('\u0000')
        finishAutoSetup()
    }

    busy?.let { BusyDialog(it) }
}

/**
 * Parcours de restauration réutilisable (paramètres et premier lancement) : choix du fichier, mot de passe,
 * résumé du contenu, confirmation, puis remplacement des données. Retourne l'action qui ouvre le sélecteur.
 */
@Composable
fun rememberRestoreFlow(onBusy: (String?) -> Unit, onRestored: (BackupSummary) -> Unit): () -> Unit {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<ByteArray?>(null) }
    var opened by remember { mutableStateOf<Pair<BackupSummary, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
            when {
                bytes == null -> toast(ctx, "Lecture du fichier impossible")
                !BackupCodec.looksLikeBackup(bytes) -> toast(ctx, "Ce fichier n'est pas une sauvegarde MY COPILOT")
                else -> file = bytes
            }
        }
    }

    file?.let { bytes ->
        PasswordDialog(
            title = "Mot de passe de la sauvegarde",
            confirm = false,
            error = error,
            onDismiss = { file = null; error = null },
        ) { pw ->
            onBusy("Déchiffrement…")
            scope.launch {
                try {
                    opened = c.backup.open(bytes, pw)
                    file = null; error = null
                } catch (e: BackupException) {
                    error = e.message
                } finally {
                    pw.fill('\u0000')
                    onBusy(null)
                }
            }
        }
    }

    opened?.let { (summary, json) ->
        AlertDialog(
            onDismissRequest = { opened = null },
            title = { Text("Restaurer cette sauvegarde ?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sauvegarde du ${Dates.formatDateTime(summary.createdAt)}" + summary.appVersion.takeIf { it.isNotBlank() }?.let { " (version $it)" }.orEmpty())
                    Text(summary.describe(), style = MaterialTheme.typography.bodySmall)
                    Text("Toutes les données actuelles de l'application seront remplacées. Les identifiants des sites de formation déjà enregistrés sur ce téléphone sont conservés.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    opened = null
                    onBusy("Restauration…")
                    scope.launch {
                        val result = runCatching { c.backup.restore(json) }
                        onBusy(null)
                        result.onSuccess(onRestored).onFailure { toast(ctx, (it as? BackupException)?.message ?: "Restauration impossible : aucune donnée modifiée") }
                    }
                }) { Text("Remplacer mes données") }
            },
            dismissButton = { TextButton(onClick = { opened = null }) { Text("Annuler") } },
        )
    }

    return { picker.launch(arrayOf("*/*")) }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirm: Boolean,
    note: String? = null,
    error: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val tooShort = pw.length < BackupCodec.MIN_PASSWORD
    val mismatch = confirm && pw2 != pw
    val transform = if (visible) VisualTransformation.None else PasswordVisualTransformation()
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    pw, { pw = it }, label = { Text("Mot de passe") }, singleLine = true, visualTransformation = transform, keyboardOptions = keyboard,
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (visible) "Masquer" else "Afficher")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirm) OutlinedTextField(
                    pw2, { pw2 = it }, label = { Text("Confirmer le mot de passe") }, singleLine = true, visualTransformation = transform,
                    keyboardOptions = keyboard, isError = pw2.isNotEmpty() && mismatch, modifier = Modifier.fillMaxWidth(),
                )
                when {
                    error != null -> Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    confirm && tooShort -> Text("Au moins ${BackupCodec.MIN_PASSWORD} caractères. Une phrase courte est plus facile à retenir.", style = MaterialTheme.typography.bodySmall)
                    pw2.isNotEmpty() && mismatch -> Text("Les deux mots de passe sont différents.", style = MaterialTheme.typography.bodySmall)
                }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = {
            TextButton(enabled = !tooShort && !mismatch, onClick = { onConfirm(pw.toCharArray()); pw = ""; pw2 = "" }) { Text("Valider") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun BusyDialog(text: String) {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Text(text)
            }
        },
    )
}
