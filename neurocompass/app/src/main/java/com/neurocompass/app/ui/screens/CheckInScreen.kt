package com.neurocompass.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.OptionalScale
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CheckInViewModel(private val repo: Repository) : ViewModel() {
    val today = repo.today()
    var draft by mutableStateOf(DailyCheckIn(epochDay = today))
        private set
    var showMore by mutableStateOf(false)
    val profile = repo.profile.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            repo.checkIn(today).first()?.let {
                draft = it
                showMore = it.sleepQuality != null || it.sleepHours != null || it.note.isNotBlank()
            }
        }
    }

    fun update(transform: (DailyCheckIn) -> DailyCheckIn) {
        draft = transform(draft)
    }

    fun save(onDone: (Boolean) -> Unit) = viewModelScope.launch {
        repo.saveCheckIn(draft)
        onDone(draft.distress)
    }

    fun skip(onDone: () -> Unit) = viewModelScope.launch {
        repo.skipCheckIn(today)
        onDone()
    }

    fun enableConsent() = viewModelScope.launch { repo.setConsent(ConsentType.BIEN_ETRE, true) }
}

@Composable
fun CheckInScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val vm: CheckInViewModel = viewModel { CheckInViewModel(repo) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val d = vm.draft

    ScreenScaffold(title = "Check-in", onBack = { nav.popBackStack() }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (profile?.wellbeingConsent == false) {
                InfoCard(
                    "Consentement",
                    "Le check-in enregistre des données de bien-être, uniquement sur cet appareil et chiffrées. " +
                        "Tu peux l'activer ici et le retirer à tout moment dans Confidentialité.",
                )
                BigButton("J'accepte l'enregistrement local", onClick = { vm.enableConsent() })
                TextButton(onClick = { nav.popBackStack() }) { Text("Non merci") }
                return@Column
            }

            Text(
                "Tout est facultatif : renseigne seulement ce que tu veux. Ce sont des états ressentis, pas des mesures.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppCard {
                OptionalScale("Envie d'agir", d.motivation, { v -> vm.update { it.copy(motivation = v) } }, "aucune", "forte")
                OptionalScale("Plaisir ressenti", d.pleasure, { v -> vm.update { it.copy(pleasure = v) } }, "aucun", "fort", help = "À distinguer du plaisir anticipé.")
                OptionalScale("Fatigue", d.fatigue, { v -> vm.update { it.copy(fatigue = v) } }, "reposé·e", "épuisé·e")
                OptionalScale("Concentration", d.attention, { v -> vm.update { it.copy(attention = v) } }, "dispersée", "stable")
            }

            TextButton(onClick = { vm.showMore = !vm.showMore }) {
                Text(if (vm.showMore) "Masquer les options" else "Options facultatives : sommeil, note")
            }
            if (vm.showMore) {
                AppCard {
                    OptionalScale("Qualité du sommeil perçue", d.sleepQuality, { v -> vm.update { it.copy(sleepQuality = v) } }, "très mauvaise", "très bonne")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Heures de sommeil", modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.update { it.copy(sleepHours = ((it.sleepHours ?: 7f) - 0.5f).coerceAtLeast(0f)) } }) { Text("−") }
                        Text(d.sleepHours?.let { "%.1f h".format(it) } ?: "—")
                        TextButton(onClick = { vm.update { it.copy(sleepHours = ((it.sleepHours ?: 6.5f) + 0.5f).coerceAtMost(14f)) } }) { Text("+") }
                    }
                    OutlinedTextField(
                        value = d.note,
                        onValueChange = { v -> vm.update { it.copy(note = v.take(500)) } },
                        label = { Text("Note (facultative)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = d.distress, onCheckedChange = { v -> vm.update { it.copy(distress = v) } })
                        Text("Je traverse un moment de détresse importante", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            BigButton("Enregistrer", onClick = {
                vm.save { distress ->
                    if (distress) {
                        nav.navigate(Routes.PAUSE) { popUpTo(Routes.CHECKIN) { inclusive = true } }
                    } else {
                        nav.popBackStack()
                    }
                }
            })
            SoftButton("Passer aujourd'hui", onClick = { vm.skip { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
            Text(
                "Une journée sans check-in n'est jamais interprétée comme une rechute.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
