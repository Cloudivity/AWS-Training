package com.neurocompass.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.neurocompass.app.core.DayPlanner
import com.neurocompass.app.core.DayType
import com.neurocompass.app.data.UserProfile
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.TimeField
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun SettingsScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val toggleNotifications = rememberNotificationToggle(repo)
    var draft by remember { mutableStateOf<UserProfile?>(null) }
    LaunchedEffect(profile?.notificationsEnabled) {
        val p = profile ?: return@LaunchedEffect
        draft = draft?.copy(notificationsEnabled = p.notificationsEnabled) ?: p
    }

    ScreenScaffold(title = "Réglages", onBack = { nav.popBackStack() }) { padding ->
        val d = draft ?: return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileEditor(d, onChange = { draft = it })

            SectionTitle("Rappels")
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Rappels discrets", style = MaterialTheme.typography.titleSmall)
                        Text("Jamais pendant le repos, la pause ou une session de concentration.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = d.notificationsEnabled, onCheckedChange = { toggleNotifications(it) })
                }
                TimeField("Rappel de check-in facultatif", d.checkInReminderMinutes, { draft = d.copy(checkInReminderMinutes = it) })
            }

            SectionTitle("Contact de confiance")
            AppCard {
                OutlinedTextField(value = d.emergencyContactName, onValueChange = { draft = d.copy(emergencyContactName = it.take(60)) }, label = { Text("Nom") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(
                    value = d.emergencyContactPhone,
                    onValueChange = { draft = d.copy(emergencyContactPhone = it.filter { c -> c.isDigit() || c in "+ ." }.take(20)) },
                    label = { Text("Téléphone") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text("Proposé dans l'écran d'aide. Aucune information n'est envoyée à cette personne.", style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("Profil et contraintes rapportées")
            AppCard {
                Text(
                    "Ces informations ne sont pas des diagnostics : elles servent seulement à personnaliser la configuration. " +
                        "Tu peux les modifier, les masquer ou les supprimer.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Afficher ces informations", modifier = Modifier.weight(1f))
                    Switch(checked = d.constraintsVisible, onCheckedChange = { draft = d.copy(constraintsVisible = it) })
                }
                if (d.constraintsVisible) {
                    ConstraintRow("Anhédonie : faible envie ou plaisir", d.constraintAnhedonia) { draft = d.copy(constraintAnhedonia = it) }
                    ConstraintRow("TDAH : initiation et distractions", d.constraintAdhd) { draft = d.copy(constraintAdhd = it) }
                    ConstraintRow("Sommeil non réparateur / fatigue", d.constraintSleep) { draft = d.copy(constraintSleep = it) }
                    OutlinedTextField(value = d.profileNote, onValueChange = { draft = d.copy(profileNote = it.take(500)) }, label = { Text("Note personnelle") }, modifier = Modifier.fillMaxWidth())
                }
                LightButton("Supprimer ces informations", onClick = {
                    draft = d.copy(constraintAnhedonia = false, constraintAdhd = false, constraintSleep = false, profileNote = "")
                })
            }

            BigButton("Enregistrer", onClick = {
                scope.launch {
                    repo.updateProfile { current -> d.copy(notificationsEnabled = current.notificationsEnabled, pauseActive = current.pauseActive, distressActive = current.distressActive, focusUntil = current.focusUntil, lastRolloverDay = current.lastRolloverDay) }
                    Toast.makeText(context, "Réglages enregistrés.", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
}

@Composable
private fun ConstraintRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Édition des horaires et de l'organisation de la semaine (partagée avec l'accueil initial). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditor(d: UserProfile, onChange: (UserProfile) -> Unit) {
    SectionTitle("Horaires")
    AppCard {
        OutlinedTextField(value = d.displayName, onValueChange = { onChange(d.copy(displayName = it.take(40))) }, label = { Text("Prénom (facultatif)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeField("Réveil", d.wakeMinutes, { onChange(d.copy(wakeMinutes = it)) })
            TimeField("Coucher", d.bedtimeMinutes, { onChange(d.copy(bedtimeMinutes = it, bedtimeLatestMinutes = maxOf(d.bedtimeLatestMinutes, it))) })
            TimeField("Au plus tard", d.bedtimeLatestMinutes, { onChange(d.copy(bedtimeLatestMinutes = it)) })
        }
        Text("Heures de repos (aucune notification)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeField("De", d.quietStartMinutes, { onChange(d.copy(quietStartMinutes = it)) })
            TimeField("À", d.quietEndMinutes, { onChange(d.copy(quietEndMinutes = it)) })
        }
    }
    SectionTitle("Organisation de la semaine")
    AppCard {
        val tele = DayPlanner.parseDays(d.teleworkDays)
        val office = DayPlanner.parseDays(d.officeDays)
        DayOfWeek.entries.forEach { day ->
            val current = when (day) {
                in office -> DayType.BUREAU
                in tele -> DayType.TELETRAVAIL
                else -> DayType.REPOS
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(day.getDisplayName(TextStyle.SHORT, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) }, modifier = Modifier.width(56.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayType.entries.forEach { t ->
                        FilterChip(
                            selected = current == t,
                            onClick = {
                                val newTele = if (t == DayType.TELETRAVAIL) tele + day else tele - day
                                val newOffice = if (t == DayType.BUREAU) office + day else office - day
                                onChange(d.copy(teleworkDays = newTele.joinToString(",") { it.name }, officeDays = newOffice.joinToString(",") { it.name }))
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        }
        Text("Temps de trajet (jours au bureau)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(10, 20, 30, 45, 60).forEach { m -> FilterChip(selected = d.commuteMinutes == m, onClick = { onChange(d.copy(commuteMinutes = m)) }, label = { Text("$m min") }) }
        }
    }
}
