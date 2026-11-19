package com.neurocompass.app.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.neurocompass.app.core.BackupCrypto
import com.neurocompass.app.core.BackupException
import com.neurocompass.app.data.ErrorLog
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.FileExport
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Sauvegarde chiffrée et restauration (OPS-01). */
@Composable
fun BackupScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            status = try {
                val bytes = repo.createBackup(password.toCharArray())
                if (FileExport.writeBytes(context, uri, bytes)) {
                    repo.markBackupDone()
                    password = ""
                    confirm = ""
                    "Sauvegarde créée. Garde ce fichier hors du téléphone."
                } else {
                    "Impossible d'écrire le fichier."
                }
            } catch (e: Exception) {
                ErrorLog.record(context, "SAUVEGARDE", e)
                "La sauvegarde a échoué."
            }
            working = false
        }
    }

    ScreenScaffold(title = "Sauvegarde et restauration", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoCard(
                "Pourquoi sauvegarder ?",
                "Tes données ne sont que sur ce téléphone. Une sauvegarde chiffrée permet de les retrouver en cas de perte ou de " +
                    "changement de téléphone. Range le fichier hors du téléphone : ordinateur, clé USB ou espace de stockage personnel.",
            )
            val last = profile?.lastBackupAt
            Text(
                "Dernière sauvegarde : " + (last?.let {
                    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.FRENCH))
                } ?: "jamais"),
                style = MaterialTheme.typography.bodyLarge,
            )

            SectionTitle("Créer une sauvegarde")
            PasswordField("Mot de passe de la sauvegarde", password) { password = it }
            PasswordField("Confirmer le mot de passe", confirm) { confirm = it }
            val valid = password.length >= BackupCrypto.MIN_PASSWORD_LENGTH && password == confirm
            Text(
                "${BackupCrypto.MIN_PASSWORD_LENGTH} caractères minimum. Sans ce mot de passe, la sauvegarde est illisible et il ne peut pas être récupéré.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (confirm.isNotEmpty() && password != confirm) Text("Les deux mots de passe sont différents.", color = MaterialTheme.colorScheme.error)
            BigButton(
                "Choisir l'emplacement et sauvegarder",
                enabled = valid && !working,
                onClick = { create.launch("neurocompass-${LocalDate.now()}.ncbackup") },
            )
            if (working) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            status?.let { AppCard(container = MaterialTheme.colorScheme.secondaryContainer) { Text(it) } }

            SectionTitle("Restaurer une sauvegarde")
            RestoreSection(onRestored = { Toast.makeText(context, "Sauvegarde restaurée.", Toast.LENGTH_LONG).show() })
        }
    }
}

/** Restauration : utilisée ici et dans l'accueil initial (nouveau téléphone). */
@Composable
fun RestoreSection(onRestored: () -> Unit) {
    val repo = LocalAppContainer.current.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var password by remember { mutableStateOf("") }
    var confirmReplace by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            uri = picked
            error = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "La restauration remplace toutes les données actuelles de l'application par celles de la sauvegarde.",
            style = MaterialTheme.typography.bodyMedium,
        )
        SoftButton(if (uri == null) "Choisir un fichier de sauvegarde" else "Changer de fichier", onClick = { pick.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth())
        if (uri != null) {
            Text("Fichier choisi : ${uri?.lastPathSegment?.substringAfterLast('/') ?: "sauvegarde"}", style = MaterialTheme.typography.bodySmall)
            PasswordField("Mot de passe de la sauvegarde", password) { password = it; error = null }
            BigButton("Restaurer", enabled = password.isNotEmpty() && !working, onClick = { confirmReplace = true })
        }
        if (working) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    if (confirmReplace) {
        ConfirmDialog(
            "Remplacer les données actuelles ?",
            "Toutes les données présentes sur ce téléphone seront remplacées par celles de la sauvegarde.",
            "Restaurer",
            onConfirm = {
                val selected = uri ?: return@ConfirmDialog
                working = true
                scope.launch {
                    try {
                        val bytes = FileExport.readBytes(context, selected) ?: throw BackupException(BackupException.Reason.NOT_A_BACKUP)
                        repo.restoreBackup(bytes, password.toCharArray())
                        password = ""
                        uri = null
                        onRestored()
                    } catch (e: BackupException) {
                        error = e.reason.message
                    } catch (e: Exception) {
                        ErrorLog.record(context, "RESTAURATION", e)
                        error = "La restauration a échoué. Les données actuelles n'ont pas été modifiées."
                    }
                    working = false
                }
            },
            onDismiss = { confirmReplace = false },
        )
    }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(128)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Journal d'erreurs local, consultable et exportable. */
@Composable
fun ErrorLogScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(ErrorLog.read(context)) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val ok = FileExport.writeText(context, uri, text)
            Toast.makeText(context, if (ok) "Journal exporté." else "Export impossible.", Toast.LENGTH_SHORT).show()
        }
    }
    ScreenScaffold(title = "Journal des erreurs", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Informations techniques uniquement, conservées sur ce téléphone. Tu peux les exporter pour signaler un problème.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Exporter", onClick = { export.launch("neurocompass-erreurs-${LocalDate.now()}.txt") }, enabled = text.isNotEmpty())
                LightButton("Effacer", onClick = { ErrorLog.clear(context); text = "" }, enabled = text.isNotEmpty())
            }
            AppCard {
                Text(
                    text.ifEmpty { "Aucune erreur enregistrée." },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
            }
        }
    }
}
