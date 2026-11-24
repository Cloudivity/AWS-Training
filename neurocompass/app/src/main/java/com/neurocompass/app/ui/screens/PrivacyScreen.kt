package com.neurocompass.app.ui.screens

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.core.Exporter
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.FileExport
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Demande la permission de notification (Android 13+) avant d'activer les rappels. */
@Composable
fun rememberNotificationToggle(repo: Repository): (Boolean) -> Unit {
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scope.launch { repo.setConsent(ConsentType.NOTIFICATIONS, granted) }
    }
    return { enable ->
        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            scope.launch { repo.setConsent(ConsentType.NOTIFICATIONS, enable) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivacyScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val consents by repo.consents().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toggleNotifications = rememberNotificationToggle(repo)
    var confirmWipe by remember { mutableStateOf(false) }
    var confirmHealthExport by remember { mutableStateOf(false) }

    fun toast(ok: Boolean) = Toast.makeText(context, if (ok) "Export enregistré." else "Export impossible.", Toast.LENGTH_SHORT).show()

    val fullJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch { toast(FileExport.writeText(context, uri, Exporter.snapshotJson(repo.snapshot(includeHealth = true)))) }
    }
    val noHealthJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch { toast(FileExport.writeText(context, uri, Exporter.snapshotJson(repo.snapshot(includeHealth = false)))) }
    }
    val proCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch { toast(FileExport.writeText(context, uri, repo.professionalCsv())) }
    }

    ScreenScaffold(title = "Confidentialité", onBack = { nav.popBackStack() }) { padding ->
        val p = profile ?: return@ScreenScaffold
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                InfoCard(
                    "Où sont mes données ?",
                    "Uniquement sur cet appareil, dans une base chiffrée (SQLCipher, clé protégée par l'Android Keystore). " +
                        "L'application ne demande pas l'accès à Internet : rien n'est envoyé à un serveur ni à un service d'IA. " +
                        "Les données sont exclues des sauvegardes cloud et des transferts automatiques. " +
                        "Le micro n'est utilisé que pendant une dictée que tu lances, et l'audio n'est jamais enregistré.",
                )
            }
            item { SectionTitle("Autorisations") }
            item {
                AppCard {
                    ConsentRow(ConsentType.BIEN_ETRE, p.wellbeingConsent) { scope.launch { repo.setConsent(ConsentType.BIEN_ETRE, it) } }
                    ConsentRow(ConsentType.TRACABILITE_DETAILLEE, p.detailedAuditConsent) { scope.launch { repo.setConsent(ConsentType.TRACABILITE_DETAILLEE, it) } }
                    ConsentRow(ConsentType.NOTIFICATIONS, p.notificationsEnabled) { toggleNotifications(it) }
                    ConsentRow(ConsentType.VOIX_EN_LIGNE, p.voiceOnlineAllowed) { scope.launch { repo.setConsent(ConsentType.VOIX_EN_LIGNE, it) } }
                    ConsentRow(ConsentType.IA, false, enabled = false) {}
                }
            }
            item {
                Text("Conservation de la traçabilité des recommandations", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 90, 365).forEach { d ->
                        FilterChip(
                            selected = p.auditRetentionDays == d,
                            onClick = { scope.launch { repo.updateProfile { it.copy(auditRetentionDays = d) }; repo.dailyRollover() } },
                            label = { Text("$d jours") },
                        )
                    }
                }
                LightButton("Journal des recommandations", onClick = { nav.navigate(Routes.AUDIT) }, modifier = Modifier.fillMaxWidth())
            }
            item { SectionTitle("Sauvegarde") }
            item {
                SoftButton("Sauvegarde chiffrée et restauration", onClick = { nav.navigate(Routes.BACKUP) }, modifier = Modifier.fillMaxWidth())
            }
            item { SectionTitle("Exporter mes données") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Export professionnel (CSV, sans aucune donnée de santé)", onClick = { proCsv.launch("neurocompass-projets.csv") }, modifier = Modifier.fillMaxWidth())
                    SoftButton("Toutes mes données sauf santé (JSON)", onClick = { noHealthJson.launch("neurocompass-sans-sante.json") }, modifier = Modifier.fillMaxWidth())
                    SoftButton("Toutes mes données, santé incluse (JSON)", onClick = { confirmHealthExport = true }, modifier = Modifier.fillMaxWidth())
                }
            }
            item { SectionTitle("Historique des consentements") }
            if (consents.isEmpty()) item { EmptyHint("Aucun changement enregistré.") }
            items(consents.take(30), key = { it.id }) { c ->
                val date = Instant.ofEpochMilli(c.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
                Text("$date — ${c.type.label} : ${if (c.granted) "accordé" else "retiré"}", style = MaterialTheme.typography.bodySmall)
            }
            item { SectionTitle("Suppression") }
            item {
                LightButton("Supprimer toutes mes données", onClick = { confirmWipe = true }, modifier = Modifier.fillMaxWidth())
                Text("Profil, check-ins, tâches, habitudes, historique et traçabilité seront effacés de cet appareil.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (confirmWipe) {
        ConfirmDialog(
            "Tout supprimer ?",
            "Cette action est définitive. L'application reviendra à son état initial.",
            "Supprimer",
            onConfirm = { scope.launch { repo.wipeAll() } },
            onDismiss = { confirmWipe = false },
        )
    }
    if (confirmHealthExport) {
        ConfirmDialog(
            "Exporter des données de santé ?",
            "Le fichier contiendra tes check-ins (humeur, fatigue, sommeil) en clair. Garde-le en lieu sûr et ne le partage que si tu le souhaites.",
            "Exporter",
            onConfirm = { fullJson.launch("neurocompass-complet.json") },
            onDismiss = { confirmHealthExport = false },
        )
    }
}

@Composable
private fun ConsentRow(type: ConsentType, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(type.label, style = MaterialTheme.typography.titleSmall)
            Text(type.purpose, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun AuditScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val audits by repo.audits(300).collectAsStateWithLifecycle(initialValue = emptyList())
    ScreenScaffold(title = "Journal des recommandations", onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "Chaque recommandation conserve : règle, version du moteur, action proposée et ta réponse. " +
                        "Les données utilisées ne sont gardées que si tu as activé la traçabilité détaillée.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (audits.isEmpty()) item { EmptyHint("Aucune recommandation enregistrée.") }
            items(audits, key = { it.id }) { a ->
                val date = Instant.ofEpochMilli(a.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                AppCard {
                    Text("$date · ${a.recommendation}", style = MaterialTheme.typography.titleSmall)
                    Text("Règle(s) : ${a.ruleIds} · moteur v${a.engineVersion}", style = MaterialTheme.typography.bodySmall)
                    if (a.reason.isNotBlank()) Text(a.reason, style = MaterialTheme.typography.bodySmall)
                    Text("Réponse : ${a.response?.label ?: "—"}${if (a.feedback.isNotBlank()) " · ${a.feedback}" else ""}", style = MaterialTheme.typography.bodySmall)
                    if (a.inputSummary.isNotBlank()) Text("Données : ${a.inputSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
