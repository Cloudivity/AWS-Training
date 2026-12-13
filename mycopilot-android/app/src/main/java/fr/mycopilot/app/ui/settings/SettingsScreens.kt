package fr.mycopilot.app.ui.settings

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.DataExport
import fr.mycopilot.app.data.Seed
import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.data.prefs.Module
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.format.TextStyle

@Composable
fun SettingsScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by c.settings.state.collectAsStateWithLifecycle()
    var includeSensitive by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val sensitive = includeSensitive
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = DataExport.export(c.db, sensitive)
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) }
                }.isSuccess
            }
            toast(ctx, if (ok) "Export terminé" else "Export impossible")
        }
    }

    fun update(f: (fr.mycopilot.app.data.prefs.AppSettings) -> fr.mycopilot.app.data.prefs.AppSettings, reschedule: Boolean = false) {
        c.settings.update(f)
        if (reschedule) scope.launch { c.reminders.rescheduleAll() }
    }

    AppScreen("Paramètres", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            // ------------------------------------------------------------------ Modules
            SectionCard("Modules affichés") {
                Module.entries.forEach { m ->
                    LabeledSwitch(m.label, m in s.modules, m.description) { on -> update({ it.copy(modules = if (on) it.modules + m else it.modules - m) }) }
                }
            }

            // ------------------------------------------------------------------ Semaine et journée
            SectionCard("Semaine type") {
                DayOfWeek.entries.forEach { d ->
                    Text(d.getDisplayName(TextStyle.FULL, Dates.FR).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(DayContext.entries, s.week[d], { it.label }) { ctxDay -> ctxDay?.let { v -> update({ it.copy(week = it.week + (d to v)) }) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton("Début de journée", s.dayStartMin, Modifier.weight(1f)) { m -> m?.let { v -> update({ it.copy(dayStartMin = v) }) } }
                    TimeButton("Fin de journée", s.dayEndMin, Modifier.weight(1f)) { m -> m?.let { v -> update({ it.copy(dayEndMin = v) }) } }
                }
            }

            // ------------------------------------------------------------------ Rappels
            SectionCard("Rappels et sollicitations") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton("Silence à partir de", s.quietStartMin, Modifier.weight(1f)) { m -> m?.let { v -> update({ it.copy(quietStartMin = v) }, true) } }
                    TimeButton("Jusqu'à", s.quietEndMin, Modifier.weight(1f)) { m -> m?.let { v -> update({ it.copy(quietEndMin = v) }, true) } }
                }
                Text("Notifications maximum par jour", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(3, 5, 10, 20), s.maxNotificationsPerDay, { "$it" }) { v -> v?.let { n -> update({ it.copy(maxNotificationsPerDay = n) }) } }
                LabeledSwitch("Moment soucis quotidien", s.worryEnabled, "Relire les soucis posés dans le vide-tête, à heure fixe, s'il y en a.") { on ->
                    update({ it.copy(worryEnabled = on) }, true)
                }
                if (s.worryEnabled) TimeButton("Moment soucis à", s.worryMin) { m -> m?.let { v -> update({ it.copy(worryMin = v) }, true) } }
                LabeledSwitch("Invitation du soir à vider sa tête", s.eveningDumpEnabled, "Avant de clore la journée ; rien si elle est déjà close.") { on ->
                    update({ it.copy(eveningDumpEnabled = on) }, true)
                }
                if (s.eveningDumpEnabled) TimeButton("Invitation à", s.eveningDumpMin) { m -> m?.let { v -> update({ it.copy(eveningDumpMin = v) }, true) } }
                Text("Seuil indicatif de fatigue (non médical)", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(6, 7, 8, 9), s.fatigueThreshold, { "$it/10" }) { v -> v?.let { n -> update({ it.copy(fatigueThreshold = n) }) } }
                val paused = s.isPaused()
                Text(if (paused) "Mode Pause actif jusqu'à ${Dates.formatDateTime(s.pauseUntil)}" else "Mode Pause : suspend toutes les sollicitations.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (paused) Button(onClick = { update({ it.copy(pauseUntil = 0) }, true) }) { Text("Reprendre") }
                    else listOf(1, 4, 24).forEach { h -> OutlinedButton(onClick = { update({ it.copy(pauseUntil = System.currentTimeMillis() + h * 3_600_000L) }) }) { Text("$h h") } }
                }
            }

            SectionCard("Brouillard et motivation") {
                LabeledSwitch("Ouvrir l'application en mode brouillard", s.fogMode, "« Une chose à la fois » : l'application choisit pour vous, avec de gros boutons.") { on ->
                    update({ it.copy(fogMode = on) })
                }
                LabeledSwitch("Le proposer quand la concentration est basse", s.fogSuggest, "Quand le check-in du jour indique 3/10 ou moins.") { on -> update({ it.copy(fogSuggest = on) }) }
                LabeledSwitch("Lire les suggestions à voix haute", s.fogSpeak, "Jamais en mode professionnel confidentiel.") { on -> update({ it.copy(fogSpeak = on) }) }
                LabeledSwitch("Demander « Comment c'était ? »", s.experienceAsk, "Une notification après une activité ou une tâche pariée, pour comparer prévu et vécu.") { on ->
                    update({ it.copy(experienceAsk = on) }, true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { nav.go("menu") }) { Text("Menu d'activités") }
                    OutlinedButton(onClick = { nav.go("experiences") }) { Text("Prévu / vécu") }
                }
            }

            SectionCard("Agendas du téléphone") {
                Text(
                    if (s.deviceCalendarEnabled) "Rendez-vous Google, Outlook… affichés en lecture seule." else "Afficher vos rendez-vous Google, Outlook… en lecture seule.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { nav.go("deviceCalendars") }) { Icon(Icons.Default.CalendarMonth, null); Text(" Choisir les agendas") }
            }

            // ------------------------------------------------------------------ Focus
            SectionCard("Pomodoro par défaut") {
                Text("Concentration", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(10, 15, 25, 45, 50), s.focusMin, { "$it min" }) { v -> v?.let { n -> update({ it.copy(focusMin = n) }) } }
                Text("Pause courte / longue", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(3, 5, 10), s.shortBreakMin, { "$it min" }) { v -> v?.let { n -> update({ it.copy(shortBreakMin = n) }) } }
                ChoiceChips(listOf(15, 20, 30), s.longBreakMin, { "$it min" }) { v -> v?.let { n -> update({ it.copy(longBreakMin = n) }) } }
                Text("Cycles", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(1, 2, 3, 4, 6), s.cycles, { "$it" }) { v -> v?.let { n -> update({ it.copy(cycles = n) }) } }
                LabeledSwitch("Enchaîner automatiquement", s.autoStartNext, "Désactivé par défaut : vous décidez de chaque reprise.") { v -> update({ it.copy(autoStartNext = v) }) }
                LabeledSwitch("Vibration en fin de phase", s.focusVibrate) { v -> update({ it.copy(focusVibrate = v) }) }
                LabeledSwitch("Son en fin de phase", s.focusSound) { v -> update({ it.copy(focusSound = v) }) }
            }

            // ------------------------------------------------------------------ Confidentialité
            SectionCard("Confidentialité et sécurité") {
                LabeledSwitch("Verrouiller les espaces sensibles", s.lockSensitive, "Santé, finances, journal : déverrouillage par empreinte ou code de l'appareil.") { v -> update({ it.copy(lockSensitive = v) }) }
                LabeledSwitch("Déverrouiller avant d'utiliser les identifiants des sites", s.vaultRequireUnlock, "Recommandé. Les identifiants restent chiffrés par la clé Android Keystore.") { v -> update({ it.copy(vaultRequireUnlock = v) }) }
                if (s.vaultRequireUnlock) {
                    Text("Durée de déverrouillage", style = MaterialTheme.typography.labelLarge)
                    ChoiceChips(listOf(1, 5, 15, 60), s.vaultTimeoutMin, { "$it min" }) { v -> v?.let { n -> update({ it.copy(vaultTimeoutMin = n) }) } }
                }
                OutlinedButton(onClick = { nav.go("platforms") }) { Icon(Icons.Default.Key, null); Text(" Sites de formation et identifiants") }
                LabeledSwitch("Mode professionnel confidentiel", s.confidentialPro, "Coupe le micro, masque l'espace Travail dans la vidéothèque et les rappels sensibles.") { v -> update({ it.copy(confidentialPro = v) }) }
                LabeledSwitch("Dictée vocale", s.voiceEnabled, "Uniquement sur action explicite ; transcription hors ligne privilégiée ; aucun audio conservé.") { v -> update({ it.copy(voiceEnabled = v) }) }
                LabeledSwitch("Assistant local", s.aiLocalEnabled, "Analyse des demandes sur l'appareil (règles locales). Aucun service distant n'est utilisé.") { v -> update({ it.copy(aiLocalEnabled = v) }) }
                Text("Conservation de l'historique automatique", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(30, 90, 180, 365), s.historyRetentionDays, { "$it j" }) { v -> v?.let { n -> update({ it.copy(historyRetentionDays = n) }) } }
            }

            // ------------------------------------------------------------------ Affichage
            SectionCard("Affichage") {
                ChoiceChips(listOf("SYSTEME", "CLAIR", "SOMBRE"), s.theme, { mapOf("SYSTEME" to "Système", "CLAIR" to "Clair", "SOMBRE" to "Sombre")[it]!! }) { v -> v?.let { t -> update({ it.copy(theme = t) }) } }
                if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = {
                    runCatching {
                        ctx.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                            android.content.ComponentName(ctx, fr.mycopilot.app.widget.BrainDumpTileService::class.java),
                            "Vider ma tête",
                            android.graphics.drawable.Icon.createWithResource(ctx, fr.mycopilot.app.R.drawable.ic_tile_braindump),
                            ctx.mainExecutor,
                        ) { }
                    }.onFailure { toast(ctx, "Ajoutez la tuile depuis l'édition des réglages rapides") }
                }) { Icon(Icons.Default.Psychology, null); Text(" Ajouter « Vider ma tête » aux réglages rapides") }
                else Text("Tuile « Vider ma tête » : à ajouter depuis l'édition des réglages rapides.", style = MaterialTheme.typography.bodySmall)
            }

            // ------------------------------------------------------------------ Autorisations
            key(refresh) {
                SectionCard("Autorisations Android") {
                    val notifOk = c.notifier.canPost()
                    PermissionRow("Notifications", notifOk) {
                        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else settingsLauncher.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                    }
                    val exactOk = ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
                    PermissionRow("Rappels à l'heure exacte", exactOk) {
                        settingsLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
                    }
                    PermissionRow("Affichage par-dessus les applications (messages flottants)", Settings.canDrawOverlays(ctx)) {
                        settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                    }
                    TextButton(onClick = { settingsLauncher.launch(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { Text("Ne pas déranger du système…") }
                }
            }

            // ------------------------------------------------------------------ Données
            SectionCard("Mes données") {
                Text("Toutes les données restent sur cet appareil. Sauvegarde cloud Android désactivée : utilisez la sauvegarde chiffrée pour changer de téléphone.", style = MaterialTheme.typography.bodySmall)
                LabeledSwitch("Inclure les espaces sensibles dans l'export", includeSensitive, "Santé, finances, journal. Les identifiants des sites ne sont jamais exportés.") { includeSensitive = it }
                Button(onClick = { nav.go("backup") }) { Icon(Icons.Default.Backup, null); Text(" Sauvegarde chiffrée et restauration") }
                OutlinedButton(onClick = { exporter.launch("mycopilot-export-${Dates.todayEpoch()}.json") }) { Icon(Icons.Default.Download, null); Text(" Exporter (JSON)") }
                OutlinedButton(onClick = { nav.go("activity") }) { Icon(Icons.Default.History, null); Text(" Journal des actions automatiques") }
                OutlinedButton(onClick = { c.vaultLock.lock(); c.sensitiveLock.lock(); toast(ctx, "Coffre et espaces sensibles verrouillés") }) { Icon(Icons.Default.Lock, null); Text(" Verrouiller maintenant") }
                Button(onClick = { confirmWipe = true }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Supprimer toutes mes données") }
            }
            Text("MY COPILOT — version ${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""} · sans compte, sans publicité.",
                style = MaterialTheme.typography.bodySmall)
        }
    }

    if (confirmWipe) ConfirmDialog(
        "Tout supprimer ?",
        "Tâches, notes, agenda, vidéothèque, journaux, identifiants chiffrés et sessions des sites intégrés seront définitivement effacés de cet appareil. " +
            "La sauvegarde automatique est désactivée ; les fichiers de sauvegarde déjà créés ne sont pas supprimés.",
        "Tout supprimer",
        onConfirm = {
            confirmWipe = false
            scope.launch {
                withContext(Dispatchers.IO) { c.db.clearAllTables() }
                c.vault.wipe()
                c.backup.forget()
                CookieManager.getInstance().removeAllCookies(null)
                WebStorage.getInstance().deleteAllData()
                c.focus.stop()
                c.settings.reset()
                withContext(Dispatchers.IO) { Seed.ensure(c.db) }
                c.reminders.rescheduleAll()
                toast(ctx, "Données supprimées")
            }
        },
        onDismiss = { confirmWipe = false },
    )
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onRequest: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (granted) Icons.Default.CheckCircle else Icons.Default.ErrorOutline, null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        Text(label, Modifier.weight(1f).padding(start = 8.dp))
        if (!granted) TextButton(onClick = onRequest) { Text("Autoriser") }
    }
}

/** SEC-06 : journal des actions automatiques (rappels différés, remplissages d'identifiants, imports…). */
@Composable
fun ActivityLogScreen(nav: NavController) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val items by c.db.history().observeAutomatic().collectAsStateWithLifecycle(emptyList())
    val deliveries by c.db.selfControl().observeDeliveries().collectAsStateWithLifecycle(emptyList())
    AppScreen("Actions automatiques", onBack = { nav.popBackStack() }, actions = {
        TextButton(onClick = { scope.launch { c.db.history().clearAutomatic() } }) { Text("Effacer") }
    }) { padding ->
        ScrollColumn(padding) {
            Text("Ce que l'application a fait sans action directe de votre part.", style = MaterialTheme.typography.bodySmall)
            if (items.isEmpty()) EmptyHint("Rien à signaler.")
            items.forEach { h ->
                Column {
                    Text(h.text)
                    Text("${Dates.formatDateTime(h.at)} · ${h.entityType}", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (deliveries.isNotEmpty()) {
                Text("Rappels livrés", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                deliveries.take(50).forEach { d -> Text("${Dates.formatDateTime(d.at)} — ${d.label} : ${d.outcome.label}", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** UX-01 : mise en route — choix des modules, sans compte. */
@Composable
fun OnboardingScreen() {
    val c = LocalContainer.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    var step by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val restore = rememberRestoreFlow(onBusy = { busy = it }) { summary ->
        toast(ctx, "Sauvegarde du ${Dates.formatDateTime(summary.createdAt)} restaurée")
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { step = 2 }

    Scaffold { padding ->
        ScrollColumn(padding) {
            Text("MY COPILOT", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            when (step) {
                0 -> {
                    Text("Votre copilote personnel : tâches, agenda, concentration, vidéothèque de formation, NeuroCompass et SelfControl.")
                    Text("Sans compte, sans publicité. Vos données restent sur ce téléphone.", style = MaterialTheme.typography.bodyMedium)
                    Text("Choisissez les modules à afficher (modifiable à tout moment) :", style = MaterialTheme.typography.titleSmall)
                    Module.entries.forEach { m ->
                        LabeledSwitch(m.label, m in s.modules, m.description) { on -> c.settings.update { it.copy(modules = if (on) it.modules + m else it.modules - m) } }
                    }
                    Button(onClick = { step = 1 }, Modifier.fillMaxWidth()) { Text("Continuer") }
                    TextButton(onClick = restore, Modifier.fillMaxWidth()) { Text("Vous changez de téléphone ? Restaurer une sauvegarde") }
                }
                1 -> {
                    Text("Rappels discrets", style = MaterialTheme.typography.titleMedium)
                    Text("Les notifications n'affichent aucun contenu sensible sur l'écran verrouillé. Heures silencieuses : ${Dates.formatTime(s.quietStartMin)}–${Dates.formatTime(s.quietEndMin)}.")
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else step = 2
                    }, Modifier.fillMaxWidth()) { Text("Autoriser les notifications") }
                    TextButton(onClick = { step = 2 }) { Text("Plus tard") }
                }
                else -> {
                    Text("Vidéothèque et sites de formation", style = MaterialTheme.typography.titleMedium)
                    Text("Ajoutez vos sites (Udemy, Cantrill, Whizlabs, Pluralsight, AWS Skill Builder…) avec identifiant et mot de passe : ils sont chiffrés sur l'appareil et remplis automatiquement dans le site intégré.")
                    Button(onClick = { c.settings.update { it.copy(onboardingDone = true) } }, Modifier.fillMaxWidth()) { Text("Commencer") }
                }
            }
        }
    }
    busy?.let { text ->
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text(text) })
    }
}
