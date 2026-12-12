package fr.mycopilot.app.ui.selfcontrol

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.sqrt

private val CATEGORIES = listOf("Discrétion", "Voix", "Écoute", "Impulsivité", "Calme", "Santé", "Concentration", "Valeurs")
private val DAY_LABELS = listOf("L", "M", "M", "J", "V", "S", "D")

/** FLOAT-01..07 : bibliothèque, présentation, fréquence, contrôle et historique des messages flottants. */
@Composable
fun FloatingMessagesScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val messages by c.db.selfControl().observeMessages().collectAsStateWithLifecycle(emptyList())
    val deliveries by c.db.selfControl().observeDeliveries().collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<FloatingMessageEntity?>(null) }
    var overlayAllowed by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    val overlayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { overlayAllowed = Settings.canDrawOverlays(ctx) }

    AppScreen("Rappels flottants", onBack = { nav.popBackStack() }, fab = {
        ExtendedFloatingActionButton(onClick = { editing = FloatingMessageEntity(text = "", category = CATEGORIES.first(), timeMinutes = 10 * 60) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Message") })
    }) { padding ->
        ScrollColumn(padding) {
            LabeledSwitch("Messages flottants activés", settings.floatingEnabled, "Désactivation globale immédiate.") { on ->
                c.settings.update { it.copy(floatingEnabled = on) }
                scope.launch { c.reminders.rescheduleAll() }
            }
            if (!overlayAllowed) SectionCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("Pour afficher une bannière au-dessus des autres applications, autorisez la superposition. Sinon, une notification discrète est utilisée.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    overlayLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }) { Text("Autoriser la superposition") }
            }
            SectionCard("Présentation") {
                ChoiceChips(listOf(true, false), settings.floatingTop, { if (it) "En haut" else "En bas" }) { v -> v?.let { c.settings.update { s -> s.copy(floatingTop = it) } } }
                Text("Taille du texte", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(16, 18, 22, 26), settings.floatingTextSp, { "$it" }) { v -> v?.let { c.settings.update { s -> s.copy(floatingTextSp = it) } } }
                Text("Durée d'affichage", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(5, 10, 20, 30), settings.floatingDurationSec, { "$it s" }) { v -> v?.let { c.settings.update { s -> s.copy(floatingDurationSec = it) } } }
                LabeledSwitch("Vibration légère", settings.floatingVibrate) { v -> c.settings.update { it.copy(floatingVibrate = v) } }
                OutlinedButton(onClick = { c.reminders.showFloating(null, "Aperçu : parle calmement et lentement.", preview = true) }) { Text("Aperçu") }
            }
            SectionCard("Fréquence") {
                Text("Maximum par jour", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(1, 3, 5, 8), settings.floatingMaxPerDay, { "$it" }) { v -> v?.let { c.settings.update { s -> s.copy(floatingMaxPerDay = it) } } }
                Text("Délai minimum entre deux messages", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(20, 45, 90, 120), settings.floatingMinGapMin, { "$it min" }) { v -> v?.let { c.settings.update { s -> s.copy(floatingMinGapMin = it) } } }
                Text("Jamais pendant : heures silencieuses, mode Pause, bloc de concentration, écran verrouillé (notification neutre).", style = MaterialTheme.typography.bodySmall)
            }

            CATEGORIES.forEach { cat ->
                val inCat = messages.filter { it.category == cat }
                if (inCat.isNotEmpty()) {
                    Text(cat, style = MaterialTheme.typography.titleSmall)
                    inCat.forEach { m ->
                        SectionCard(trailing = null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.text, fontWeight = FontWeight.SemiBold)
                                    val days = m.days.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.joinToString("") { DAY_LABELS[it - 1] }
                                    Text(listOfNotNull(m.timeMinutes?.let { Dates.formatTime(it) + if (m.jitterMin > 0) " (+0–${m.jitterMin} min)" else "" }, days.ifBlank { null },
                                        m.contextFilter.ifBlank { null }?.let { runCatching { DayContext.valueOf(it).label }.getOrNull() }, "affiché ${m.shownCount}×").joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(m.enabled, { on ->
                                    scope.launch {
                                        val updated = m.copy(enabled = on)
                                        c.db.selfControl().upsertMessage(updated)
                                        if (on) c.reminders.scheduleFloating(updated) else c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.FLOAT, m.id)
                                    }
                                })
                            }
                            Row {
                                TextButton(onClick = { editing = m }) { Text("Modifier") }
                                TextButton(onClick = { c.reminders.showFloating(m.id, m.text, preview = true) }) { Text("Tester") }
                            }
                        }
                    }
                }
            }
            messages.filter { it.category !in CATEGORIES }.forEach { m ->
                SectionCard(m.category) { Text(m.text); TextButton(onClick = { editing = m }) { Text("Modifier") } }
            }

            SectionCard("Historique récent") {
                if (deliveries.isEmpty()) EmptyHint("Aucun message livré.")
                deliveries.take(15).forEach { d -> Text("${Dates.formatDateTime(d.at)} — ${d.outcome.label}", style = MaterialTheme.typography.bodySmall) }
                val ignored = deliveries.take(20).count { it.outcome == DeliveryOutcome.IGNORE || it.outcome == DeliveryOutcome.FERME }
                if (ignored >= 10) Text("Beaucoup de messages sont fermés sans suite : réduire la fréquence ou désactiver certains messages ?", color = MaterialTheme.colorScheme.tertiary)
            }
            Spacer(Modifier.height(72.dp))
        }
    }

    editing?.let { m ->
        MessageDialog(m, onDismiss = { editing = null }, onDelete = {
            editing = null
            scope.launch {
                c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.FLOAT, m.id)
                c.db.selfControl().deleteMessage(m)
                c.undo.offer("Message supprimé") { c.db.selfControl().upsertMessage(m); c.reminders.scheduleFloating(m) }
            }
        }) { updated ->
            editing = null
            scope.launch {
                val id = c.db.selfControl().upsertMessage(updated).let { if (it <= 0) updated.id else it }
                c.reminders.scheduleFloating(updated.copy(id = id))
            }
        }
    }
}

@Composable
private fun MessageDialog(m: FloatingMessageEntity, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (FloatingMessageEntity) -> Unit) {
    var cur by remember(m) { mutableStateOf(m) }
    val days = cur.days.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (m.id == 0L) "Nouveau message" else "Modifier le message") },
        text = {
            Column(Modifier.verticalScrollCompat(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cur.text, { if (it.length <= 80) cur = cur.copy(text = it) }, label = { Text("Texte court (80 car. max)") })
                ChoiceChips(CATEGORIES, cur.category, { it }) { it?.let { k -> cur = cur.copy(category = k) } }
                TimeButton("Heure", cur.timeMinutes) { cur = cur.copy(timeMinutes = it) }
                Text("Jours", style = MaterialTheme.typography.labelLarge)
                MultiChips((1..7).toList(), days, { DAY_LABELS[it - 1] }) { d ->
                    val nd = if (d in days) days - d else days + d
                    cur = cur.copy(days = nd.sorted().joinToString(","))
                }
                Text("Fenêtre semi-aléatoire", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(0, 15, 30, 60), cur.jitterMin, { if (it == 0) "Heure fixe" else "+0–$it min" }) { it?.let { j -> cur = cur.copy(jitterMin = j) } }
                Text("Contexte", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(DayContext.entries, cur.contextFilter.takeIf { it.isNotBlank() }?.let { runCatching { DayContext.valueOf(it) }.getOrNull() }, { it.label }, allowDeselect = true) {
                    cur = cur.copy(contextFilter = it?.name ?: "")
                }
            }
        },
        confirmButton = { TextButton(enabled = cur.text.isNotBlank() && days.isNotEmpty(), onClick = { onSave(cur.copy(text = cur.text.trim())) }) { Text("Enregistrer") } },
        dismissButton = {
            Row {
                if (m.id != 0L) TextButton(onClick = onDelete) { Text("Supprimer") }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        },
    )
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.heightIn(max = 480.dp).verticalScroll(rememberScrollState())

/* ------------------------------ Coach vocal (SC-05/06/07) ------------------------------ */

private enum class VoiceMode(val label: String, val hint: String) {
    LECTURE("Lecture", "Lisez le texte à voix posée, en marquant les pauses aux points."),
    LIBRE("Expression libre", "Présentez votre journée ou un sujet en 1 minute."),
    REUNION("Simulation de réunion", "Exposez un point en 3 phrases, puis laissez un silence de 3 secondes."),
    DISCRET("Mode discret (sans micro)", "Aucun micro : repères de posture et de rythme uniquement."),
}

private const val READING_TEXT = "Le projet avance selon le planning. Deux points restent ouverts : la validation de l'architecture et le calendrier de migration. " +
    "Je propose d'en discuter jeudi, après avoir recueilli l'avis de chacun. Merci pour vos retours."

/**
 * Session micro déclenchée et arrêtée explicitement ; niveau relatif calculé en mémoire, aucun audio conservé.
 * Ce n'est pas un sonomètre.
 */
@SuppressLint("MissingPermission")
@Composable
fun VocalCoachScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val prefs = remember { ctx.getSharedPreferences("selfcontrol", android.content.Context.MODE_PRIVATE) }
    var mode by remember { mutableStateOf(VoiceMode.LECTURE) }
    var running by remember { mutableStateOf(false) }
    var calibrating by remember { mutableStateOf(false) }
    var baseline by remember { mutableFloatStateOf(prefs.getFloat("voice_baseline", Float.NaN)) }
    var threshold by remember { mutableIntStateOf(prefs.getInt("voice_threshold", 10)) }
    var vibrate by remember { mutableStateOf(prefs.getBoolean("voice_vibrate", true)) }
    var level by remember { mutableFloatStateOf(-90f) }
    var noise by remember { mutableFloatStateOf(-90f) }
    var aboveMs by remember { mutableLongStateOf(0L) }
    var totalMs by remember { mutableLongStateOf(0L) }
    var alerts by remember { mutableIntStateOf(0) }
    var summary by remember { mutableStateOf<String?>(null) }
    var hasPermission by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }

    fun vibrateOnce() {
        val vm = ctx.getSystemService(VibratorManager::class.java) ?: return
        vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    // Boucle de mesure : uniquement tant que la session est active.
    LaunchedEffect(running, calibrating) {
        if (!running && !calibrating) return@LaunchedEffect
        val rate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2048)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2) }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { running = false; calibrating = false; toast(ctx, "Micro indisponible"); return@LaunchedEffect }
        val buf = ShortArray(rate / 10) // 100 ms
        val samples = mutableListOf<Float>()
        var smooth = -90f
        var sustained = 0L
        try {
            rec.startRecording()
            withContext(Dispatchers.Default) {
                val start = System.currentTimeMillis()
                while (isActive) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var sum = 0.0
                    for (i in 0 until n) { val s = buf[i] / 32768.0; sum += s * s }
                    val db = (20 * log10(sqrt(sum / n) + 1e-9)).toFloat()
                    smooth = smooth * 0.7f + db * 0.3f
                    level = smooth
                    if (calibrating) {
                        samples += db
                        if (System.currentTimeMillis() - start > 5000) {
                            // Référence : niveau médian de la voix posée pendant la calibration.
                            val sorted = samples.sorted()
                            val base = sorted[sorted.size / 2]
                            noise = sorted[sorted.size / 10]
                            baseline = base
                            prefs.edit().putFloat("voice_baseline", base).apply()
                            calibrating = false
                            break
                        }
                    } else {
                        totalMs += 100
                        if (!baseline.isNaN() && smooth > baseline + threshold) {
                            aboveMs += 100; sustained += 100
                            if (sustained >= 2000) { alerts++; sustained = 0; if (vibrate) vibrateOnce() }
                        } else sustained = 0
                    }
                }
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            level = -90f
        }
    }

    AppScreen("Coach vocal", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            if (settings.confidentialPro) SectionCard(container = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("Mode professionnel confidentiel : le micro est coupé. Le mode discret reste disponible.")
            }
            Text("Exercice volontaire. Le micro ne s'active que pendant la séance, aucun son n'est enregistré, aucune conversation réelle n'est mesurée. Indicateur relatif, pas un sonomètre.",
                style = MaterialTheme.typography.bodySmall)
            ChoiceChips(VoiceMode.entries, mode, { it.label }) { it?.let { m -> if (!running) mode = m } }
            Text(mode.hint)
            if (mode == VoiceMode.LECTURE) SectionCard { Text(READING_TEXT, style = MaterialTheme.typography.bodyLarge) }
            if (mode == VoiceMode.DISCRET) SectionCard {
                Text("• Expirez avant de parler.")
                Text("• Une idée par phrase, puis une pause.")
                Text("• Baissez légèrement le menton : la voix se pose.")
                Text("• Observez l'autre ; laissez-le finir.")
            } else if (!settings.confidentialPro) {
                if (!hasPermission) Button(onClick = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Autoriser le micro pour l'exercice") }
                else {
                    SectionCard("Calibration") {
                        Text(if (baseline.isNaN()) "Non calibré : parlez 5 secondes d'une voix normale et posée." else "Référence : %.0f dB relatifs".format(baseline), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(enabled = !running && !calibrating, onClick = { calibrating = true }) { Text(if (calibrating) "Parlez normalement…" else "Calibrer (5 s)") }
                        if (noise > -50f && !calibrating && !baseline.isNaN()) Text("Environnement bruyant : la mesure est moins fiable. Recalibrez dans un lieu calme.", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Seuil d'alerte : +$threshold dB au-dessus de la référence", style = MaterialTheme.typography.labelLarge)
                    Slider(threshold.toFloat(), { threshold = it.toInt(); prefs.edit().putInt("voice_threshold", threshold).apply() }, valueRange = 4f..20f, steps = 15)
                    LabeledSwitch("Vibrer en cas de dépassement prolongé (2 s)", vibrate) { vibrate = it; prefs.edit().putBoolean("voice_vibrate", it).apply() }

                    val rel = if (baseline.isNaN()) 0f else (level - baseline)
                    val frac = ((rel + 20f) / 40f).coerceIn(0f, 1f)
                    LinearProgressIndicator(progress = { frac }, Modifier.fillMaxWidth().height(14.dp),
                        color = if (!baseline.isNaN() && rel > threshold) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text(if (!running) "—" else if (baseline.isNaN()) "Calibrez d'abord" else if (rel > threshold) "Ralentissez, baissez légèrement" else "Voix posée", fontWeight = FontWeight.SemiBold)

                    Button(enabled = !calibrating && !baseline.isNaN(), onClick = {
                        if (running) {
                            running = false
                            val pct = if (totalMs > 0) aboveMs * 100 / totalMs else 0
                            summary = "Séance ${mode.label} : ${totalMs / 1000} s, ${pct}% au-dessus du seuil, $alerts alerte(s)."
                        } else { aboveMs = 0; totalMs = 0; alerts = 0; summary = null; running = true }
                    }, modifier = Modifier.fillMaxWidth()) { Icon(if (running) Icons.Default.Stop else Icons.Default.Mic, null); Text(if (running) " Arrêter la séance" else " Démarrer la séance") }
                }
            }
            summary?.let { s ->
                SectionCard("Bilan de séance") {
                    Text(s)
                    Text("Exercices de modulation : lire une phrase en descendant le volume à chaque virgule ; marquer 1 s de pause à chaque point.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        scope.launch {
                            c.db.selfControl().upsertJournal(JournalEntity(kind = JournalKind.SELFCONTROL, context = "Exercice vocal", note = s))
                            summary = null; toast(ctx, "Bilan ajouté au journal")
                        }
                    }) { Text("Ajouter au journal") }
                }
            }
        }
    }
}
