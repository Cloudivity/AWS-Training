package com.neurocompass.app.ui.screens

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.core.DayPlanner
import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.SupplementSchedule
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.Repository
import com.neurocompass.app.data.Supplement
import com.neurocompass.app.notifications.Notifier
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.ConfirmDialog
import com.neurocompass.app.ui.EmptyHint
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

const val SUPPLEMENT_DISCLAIMER =
    "Rappel de prise uniquement. NeuroCompass ne donne aucun avis sur les compléments, leurs doses, " +
        "leurs effets ou leur arrêt : parles-en à ton médecin ou à ton pharmacien."

class SupplementsViewModel(private val repo: Repository) : ViewModel() {
    val today = repo.today()
    private val controller = repo.supplements

    data class History(val supplement: Supplement, val taken: Int, val planned: Int)
    data class UiState(
        val consent: Boolean,
        val supplements: List<Supplement>,
        val doses: List<SupplementSchedule.Dose>,
        val nowMinutes: Int,
        val history: List<History>,
    )

    private val ticker = flow {
        while (true) {
            emit(repo.clock.nowMinutes())
            delay(60_000)
        }
    }

    val state = combine(repo.profile, controller.supplements(), controller.intakes(today - 6, today), ticker) { p, list, intakes, now ->
        UiState(
            consent = p?.wellbeingConsent == true,
            supplements = list,
            doses = SupplementSchedule.dosesFor(today, list, intakes),
            nowMinutes = now,
            history = list.filter { it.active }.map { s ->
                val (taken, planned) = SupplementSchedule.adherence(today - 6, today, listOf(s), intakes)
                History(s, taken, planned)
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun confirm(dose: SupplementSchedule.Dose, status: IntakeStatus?) = viewModelScope.launch {
        controller.confirm(SupplementSchedule.Slot(dose.supplement.id, dose.epochDay, dose.timeMinutes), status)
    }

    fun enableConsent() = viewModelScope.launch { repo.setConsent(ConsentType.BIEN_ETRE, true) }
}

/** Ligne d'une prise du jour, avec confirmation (utilisée ici et sur l'accueil). */
@Composable
fun DoseRow(dose: SupplementSchedule.Dose, today: Long, nowMinutes: Int, onConfirm: (IntakeStatus?) -> Unit) {
    val status = dose.status(today, nowMinutes)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dose.timeMinutes.hhmm(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.width(56.dp))
            Column(Modifier.weight(1f)) {
                Text(dose.supplement.name, style = MaterialTheme.typography.bodyLarge)
                val details = listOf(dose.supplement.dose, dose.supplement.note).filter { it.isNotBlank() }.joinToString(" · ")
                if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                status.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (status == SupplementSchedule.DoseStatus.PRIS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(Modifier.padding(start = 56.dp)) {
            when (status) {
                SupplementSchedule.DoseStatus.PRIS, SupplementSchedule.DoseStatus.NON_PRIS ->
                    TextButton(onClick = { onConfirm(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Annuler la réponse") }
                else -> {
                    TextButton(onClick = { onConfirm(IntakeStatus.PRIS) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pris") }
                    TextButton(onClick = { onConfirm(IntakeStatus.NON_PRIS) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pas aujourd'hui") }
                }
            }
        }
    }
}

@Composable
fun SupplementsScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: SupplementsViewModel = viewModel { SupplementsViewModel(repo) }
    val ui by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var canNotify by remember { mutableStateOf(Notifier.canPost(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it }

    ScreenScaffold(title = "Compléments", onBack = { nav.popBackStack() }) { padding ->
        val u = ui ?: return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoCard("À savoir", SUPPLEMENT_DISCLAIMER)
            if (!u.consent) {
                Text(
                    "Les prises de compléments sont des données de santé, conservées uniquement sur ce téléphone et chiffrées.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                BigButton("J'accepte l'enregistrement local", onClick = { vm.enableConsent() })
                return@Column
            }
            if (!canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && u.supplements.any { it.remindersEnabled }) {
                AppCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                    Text("Pour recevoir les rappels aux heures choisies, autorise les notifications.")
                    SoftButton("Autoriser les notifications", onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) })
                }
            }

            SectionTitle("Aujourd'hui")
            if (u.doses.isEmpty()) {
                EmptyHint(if (u.supplements.isEmpty()) "Aucun complément enregistré." else "Aucune prise prévue aujourd'hui.")
            } else {
                AppCard { u.doses.forEach { d -> DoseRow(d, vm.today, u.nowMinutes) { s -> vm.confirm(d, s) } } }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Mes compléments", Modifier.weight(1f))
                TextButton(onClick = { nav.navigate(Routes.supplement()) }) { Text("Ajouter") }
            }
            if (u.supplements.isEmpty()) {
                BigButton("Ajouter un complément", onClick = { nav.navigate(Routes.supplement()) })
            }
            u.supplements.forEach { s ->
                AppCard(modifier = Modifier.clickable { nav.navigate(Routes.supplement(s.id)) }) {
                    Text(s.name + if (s.dose.isNotBlank()) " · ${s.dose}" else "", style = MaterialTheme.typography.titleMedium)
                    val times = SupplementSchedule.parseTimes(s.times).joinToString(", ") { it.hhmm() }.ifBlank { "aucune heure" }
                    val info = buildList {
                        add(times)
                        add(SupplementSchedule.daysLabel(s))
                        add(if (s.remindersEnabled) "rappel activé" else "sans rappel")
                        if (!s.active) add("en pause")
                    }.joinToString(" · ")
                    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.note.isNotBlank()) Text(s.note, style = MaterialTheme.typography.bodySmall)
                }
            }

            if (u.history.any { it.planned > 0 }) {
                SectionTitle("7 derniers jours")
                AppCard {
                    u.history.filter { it.planned > 0 }.forEach { h ->
                        Text("${h.supplement.name} : ${h.taken} prise(s) confirmée(s) sur ${h.planned}")
                    }
                    Text(
                        "Repère descriptif, sans objectif ni série. Une prise non confirmée n'est pas forcément une prise oubliée.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// --- Ajout / modification ----------------------------------------------------------------------

class SupplementEditViewModel(private val repo: Repository, private val id: Long) : ViewModel() {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    var draft by mutableStateOf<Supplement?>(null)
        private set

    init {
        viewModelScope.launch {
            draft = if (id > 0) repo.supplements.get(id) else Supplement(name = "")
        }
    }

    fun edit(transform: (Supplement) -> Supplement) {
        draft = draft?.let(transform)
    }

    val times: List<Int> get() = SupplementSchedule.parseTimes(draft?.times.orEmpty())

    fun addTime(minutes: Int) = edit { it.copy(times = SupplementSchedule.formatTimes(times + minutes)) }
    fun removeTime(minutes: Int) = edit { it.copy(times = SupplementSchedule.formatTimes(times - minutes)) }

    fun toggleDay(day: DayOfWeek) = edit { s ->
        val current = DayPlanner.parseDays(s.days).ifEmpty { DayOfWeek.entries.toSet() }
        val next = if (day in current) current - day else current + day
        s.copy(days = if (next.size == 7 || next.isEmpty()) "" else DayOfWeek.entries.filter { it in next }.joinToString(",") { it.name })
    }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        val d = draft ?: return@launch
        when {
            d.name.isBlank() -> messages.emit("Indique le nom du complément.")
            times.isEmpty() -> messages.emit("Ajoute au moins une heure de prise.")
            else -> {
                repo.supplements.save(d)
                onDone()
            }
        }
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        if (id > 0) repo.supplements.delete(id)
        onDone()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupplementEditScreen(nav: NavController, id: Long) {
    val repo = LocalAppContainer.current.repository
    val vm: SupplementEditViewModel = viewModel(key = "supplement-$id") { SupplementEditViewModel(repo, id) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var confirmDelete by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.save { nav.popBackStack() } }

    fun saveWithPermission() {
        val wantsReminders = vm.draft?.remindersEnabled == true
        if (wantsReminders && !Notifier.canPost(context)) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.save { nav.popBackStack() }
        }
    }

    ScreenScaffold(title = if (id > 0) "Modifier le complément" else "Nouveau complément", onBack = { nav.popBackStack() }, snackbar = snackbar) { padding ->
        val s = vm.draft ?: return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value = s.name, onValueChange = { v -> vm.edit { it.copy(name = v.take(60)) } }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.dose, onValueChange = { v -> vm.edit { it.copy(dose = v.take(60)) } }, label = { Text("Dose, telle que tu la prends (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.note, onValueChange = { v -> vm.edit { it.copy(note = v.take(120)) } }, label = { Text("Note (facultatif, ex. pendant le repas)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            SectionTitle("Heures de prise")
            if (vm.times.isEmpty()) Text("Aucune heure pour l'instant.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.times.forEach { t -> AssistChip(onClick = { vm.removeTime(t) }, label = { Text("${t.hhmm()}  ✕") }) }
            }
            Text("Ajouter :", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Matin 08:00" to 8 * 60, "Midi 12:30" to 12 * 60 + 30, "Soir 19:30" to 19 * 60 + 30, "Coucher 21:45" to 21 * 60 + 45)
                    .forEach { (label, t) -> FilterChip(selected = t in vm.times, onClick = { if (t in vm.times) vm.removeTime(t) else vm.addTime(t) }, label = { Text(label) }) }
                FilterChip(
                    selected = false,
                    onClick = { TimePickerDialog(context, { _, h, m -> vm.addTime(h * 60 + m) }, 9, 0, true).show() },
                    label = { Text("Autre heure…") },
                )
            }

            SectionTitle("Jours")
            val days = DayPlanner.parseDays(s.days)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = days.isEmpty(), onClick = { vm.edit { it.copy(days = "") } }, label = { Text("Tous les jours") })
                DayOfWeek.entries.forEach { d ->
                    FilterChip(
                        selected = days.isEmpty() || d in days,
                        onClick = { vm.toggleDay(d) },
                        label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.FRENCH)) },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Rappel à chaque prise", style = MaterialTheme.typography.bodyLarge)
                    Text("Avec « Pris », « Pas aujourd'hui » ou « Dans 15 min » dans la notification.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = s.remindersEnabled, onCheckedChange = { v -> vm.edit { it.copy(remindersEnabled = v) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Actif (sinon en pause)", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = s.active, onCheckedChange = { v -> vm.edit { it.copy(active = v) } })
            }
            Text(SUPPLEMENT_DISCLAIMER, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BigButton("Enregistrer", onClick = { saveWithPermission() })
            if (id > 0) LightButton("Supprimer ce complément", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth())
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Supprimer ce complément ?",
            "Le complément, ses rappels et l'historique de ses prises seront supprimés.",
            "Supprimer",
            onConfirm = { vm.delete { nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
    }
}
