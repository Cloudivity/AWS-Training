package fr.mycopilot.app.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.security.BiometricGate
import fr.mycopilot.app.security.findActivity
import java.time.LocalDate

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer absent") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = fab,
        content = content,
    )
}

/** Colonne défilante standard. */
@Composable
fun ScrollColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    // Sur tablette, une colonne de lecture confortable centrée plutôt que des lignes sur toute la largeur.
    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 840.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    trailing?.invoke()
                }
            }
            content()
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Badge d'état : texte + icône facultative, jamais la couleur seule (UX-04). */
@Composable
fun Pill(text: String, icon: ImageVector? = null, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, allowDeselect: Boolean = false, onSelect: (T?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o == selected,
                onClick = { onSelect(if (o == selected && allowDeselect) null else o) },
                label = { Text(label(o)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MultiChips(options: List<T>, selected: Set<T>, label: (T) -> String, onToggle: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o in selected, onClick = { onToggle(o) }, label = { Text(label(o)) }) }
    }
}

@Composable
fun <T> Dropdown(
    label: String,
    options: List<T>,
    selected: T?,
    labelOf: (T) -> String,
    noneLabel: String? = null,
    onSelect: (T?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label : " + (selected?.let(labelOf) ?: noneLabel ?: "—"), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (noneLabel != null) DropdownMenuItem(text = { Text(noneLabel) }, onClick = { onSelect(null); open = false })
            options.forEach { o -> DropdownMenuItem(text = { Text(labelOf(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}

/** Échelle 0–10 facultative : « non renseigné » est distinct de zéro (NC-01). */
@Composable
fun ScaleInput(label: String, value: Int?, onChange: (Int?) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value?.let { "$it/10" } ?: "non renseigné", style = MaterialTheme.typography.labelLarge,
                color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            if (value != null) IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, "Effacer $label") }
        }
        Slider(
            value = (value ?: 5).toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = 0f..10f,
            steps = 9,
            modifier = Modifier.semantics { contentDescription = "$label, ${value ?: "non renseigné"}" },
        )
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, description: String? = null, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun DateButton(label: String, epochDay: Long?, modifier: Modifier = Modifier, clearable: Boolean = true, onChange: (Long?) -> Unit) {
    val ctx = LocalContext.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            val d = epochDay?.let { LocalDate.ofEpochDay(it) } ?: Dates.today()
            DatePickerDialog(ctx, { _, y, m, day -> onChange(LocalDate.of(y, m + 1, day).toEpochDay()) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }, modifier = Modifier.weight(1f)) {
            Text("$label : " + (epochDay?.let { Dates.relativeDay(it) } ?: "aucune"), maxLines = 1)
        }
        if (clearable && epochDay != null) IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, "Effacer $label") }
    }
}

@Composable
fun TimeButton(label: String, minutes: Int?, modifier: Modifier = Modifier, clearable: Boolean = true, onChange: (Int?) -> Unit) {
    val ctx = LocalContext.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            val m = minutes ?: (9 * 60)
            TimePickerDialog(ctx, { _, h, min -> onChange(h * 60 + min) }, m / 60, m % 60, true).show()
        }, modifier = Modifier.weight(1f)) {
            Text("$label : " + (minutes?.let { Dates.formatTime(it) } ?: "aucune"), maxLines = 1)
        }
        if (clearable && minutes != null) IconButton(onClick = { onChange(null) }) { Icon(Icons.Default.Close, "Effacer $label") }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1, number: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = singleLine, minLines = minLines,
        modifier = modifier.fillMaxWidth(),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String = "Confirmer", onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun TextInputDialog(title: String, label: String, initial: String = "", confirmLabel: String = "Enregistrer", singleLine: Boolean = false, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = singleLine, minLines = if (singleLine) 1 else 2, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/**
 * Dictée sur action explicite (VOICE-01) avec la reconnaissance vocale du système, hors ligne de préférence
 * (VOICE-07). Aucun audio n'est conservé (VOICE-06). Coupée en mode professionnel confidentiel (VOICE-08).
 */
@Composable
fun rememberVoiceInput(prompt: String = "Parlez…", onNoResult: () -> Unit = {}, onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val container = LocalContainer.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) onText(text) else onNoResult()
    }
    return {
        val s = container.settings.value
        when {
            s.confidentialPro -> Toast.makeText(ctx, "Mode professionnel confidentiel : micro coupé, saisie clavier disponible.", Toast.LENGTH_LONG).show()
            !s.voiceEnabled -> Toast.makeText(ctx, "Dictée désactivée dans les paramètres.", Toast.LENGTH_SHORT).show()
            !SpeechRecognizer.isRecognitionAvailable(ctx) -> Toast.makeText(ctx, "Reconnaissance vocale indisponible sur cet appareil : utilisez la saisie texte.", Toast.LENGTH_LONG).show()
            else -> runCatching {
                launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
                })
            }.onFailure { Toast.makeText(ctx, "Dictée indisponible : utilisez la saisie texte.", Toast.LENGTH_LONG).show() }
        }
    }
}

@Composable
fun MicButton(prompt: String = "Parlez…", onText: (String) -> Unit) {
    val start = rememberVoiceInput(prompt, onText = onText)
    IconButton(onClick = start) { Icon(Icons.Default.Mic, "Dicter") }
}

/** Accès verrouillé aux espaces sensibles (SEC-01) : déverrouillage par le mécanisme de l'appareil. */
@Composable
fun SensitiveGate(spaceLabel: String, content: @Composable () -> Unit) {
    val container = LocalContainer.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    var unlocked by remember { mutableStateOf(container.sensitiveLock.isUnlocked()) }
    val ctx = LocalContext.current
    if (!settings.lockSensitive || unlocked) {
        content()
        return
    }
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.padding(8.dp))
        Text("Espace « $spaceLabel » protégé", style = MaterialTheme.typography.titleMedium)
        Text("Les données de cet espace restent cloisonnées et ne sont jamais affichées sur l'écran verrouillé.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.padding(8.dp))
        OutlinedButton(onClick = {
            val activity = ctx.findActivity() ?: return@OutlinedButton
            BiometricGate.authenticate(activity, "Déverrouiller « $spaceLabel »", "Authentification de l'appareil") { ok, msg ->
                if (ok) { container.sensitiveLock.markUnlocked(); unlocked = true }
                msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            }
        }) { Text("Déverrouiller") }
    }
}

@Composable
fun KeyValue(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

fun toast(ctx: android.content.Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
