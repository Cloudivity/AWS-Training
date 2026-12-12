package fr.mycopilot.app.ui.agenda

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.calendar.DeviceCalendarInfo
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.EmptyHint
import fr.mycopilot.app.ui.components.LabeledSwitch
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Choix des agendas du téléphone affichés en lecture seule dans MY COPILOT. */
@Composable
fun DeviceCalendarsScreen(nav: NavController) {
    val c = LocalContainer.current
    val s by c.settings.state.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var granted by remember { mutableStateOf(c.deviceCalendar.hasPermission()) }
    var calendars by remember { mutableStateOf<List<DeviceCalendarInfo>>(emptyList()) }
    LaunchedEffect(refresh, granted) { calendars = withContext(Dispatchers.IO) { c.deviceCalendar.calendars() } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) c.settings.update { it.copy(deviceCalendarEnabled = true) }
        refresh++
    }

    AppScreen("Agendas du téléphone", onBack = { nav.popBackStack() }) { padding ->
        ScrollColumn(padding) {
            SectionCard {
                Text(
                    "Vos rendez-vous Google, Outlook ou Exchange, Samsung… apparaissent dans l'agenda, sur l'écran Aujourd'hui " +
                        "et comptent comme créneaux occupés dans le plan de la journée.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Lecture seule : rien n'est modifié, copié, sauvegardé ni exporté. Pour Outlook, activez « Synchroniser les calendriers » " +
                        "dans l'application Outlook. Touchez un rendez-vous pour l'ouvrir dans votre application d'agenda.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!granted) {
                Button(onClick = { permission.launch(Manifest.permission.READ_CALENDAR) }) { Text("Autoriser la lecture de l'agenda") }
            } else {
                LabeledSwitch("Afficher les agendas du téléphone", s.deviceCalendarEnabled) { on -> c.settings.update { it.copy(deviceCalendarEnabled = on) } }
                if (s.deviceCalendarEnabled) SectionCard("Agendas affichés") {
                    if (calendars.isEmpty()) EmptyHint("Aucun agenda synchronisé sur ce téléphone.")
                    calendars.groupBy { it.account }.forEach { (account, list) ->
                        Text(account.ifBlank { "Sur l'appareil" }, style = MaterialTheme.typography.labelLarge)
                        list.forEach { cal ->
                            val checked = s.deviceCalendars.isEmpty() || cal.id in s.deviceCalendars
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Checkbox(checked, onCheckedChange = { on ->
                                    c.settings.update { st ->
                                        val current = st.deviceCalendars.ifEmpty { calendars.map { it.id }.toSet() }
                                        val next = if (on) current + cal.id else current - cal.id
                                        // Tout coché = « tous », y compris les agendas ajoutés plus tard.
                                        st.copy(deviceCalendars = if (next.containsAll(calendars.map { it.id })) emptySet() else next.ifEmpty { setOf(-1L) })
                                    }
                                })
                                Box(Modifier.size(12.dp).background(Color(cal.color or 0xFF000000.toInt()), CircleShape))
                                Column { Text(cal.name) }
                            }
                        }
                    }
                }
            }
        }
    }
}
