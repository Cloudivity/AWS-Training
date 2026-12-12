package fr.mycopilot.app.ui.activation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.EnergyLevel
import fr.mycopilot.app.domain.ExperienceInsights
import fr.mycopilot.app.domain.FogAdvisor
import fr.mycopilot.app.domain.FogSuggestion
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.components.ScrollColumn
import fr.mycopilot.app.ui.components.toast
import fr.mycopilot.app.ui.go
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Mode brouillard : une seule chose à la fois, choisie par l'application. Gros boutons, phrases courtes,
 * lecture à voix haute sur demande. « Pas ça » passe à la suivante, sans justification.
 */
@Composable
fun FogScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val tasks by c.db.tasks().observeOpen().collectAsStateWithLifecycle(emptyList())
    val activities by c.db.activation().observeActivities().collectAsStateWithLifecycle(emptyList())
    val experiences by c.db.activation().observeExperiences().collectAsStateWithLifecycle(emptyList())
    val latest by c.db.checkIns().observeLatest().collectAsStateWithLifecycle(null)
    val energy = EnergyLevel.from(latest?.takeIf { Dates.epochDayOf(it.at) == Dates.todayEpoch() })
    val seed = remember { System.currentTimeMillis() }
    val stats = remember(experiences) { ExperienceInsights.statsByActivity(experiences) }
    val list = remember(tasks, activities, stats, energy) {
        FogAdvisor.suggestions(tasks, activities, stats, energy, Dates.todayEpoch(), System.currentTimeMillis(), Random(seed))
    }
    var index by remember { mutableIntStateOf(0) }
    val current = list[index.mod(list.size)]
    val speak = rememberSpeaker()
    var betOn by remember { mutableStateOf<FogSuggestion?>(null) }
    LaunchedEffect(current.title, settings.fogSpeak) { if (settings.fogSpeak) speak(current.spoken()) }

    fun next() { index = (index + 1).mod(list.size) }
    fun leave() {
        c.settings.update { it.copy(fogMode = false) }
        nav.popBackStack(); nav.go("today")
    }

    AppScreen(
        "Une chose à la fois", onBack = { if (!nav.popBackStack()) nav.go("today") },
        actions = { IconButton(onClick = { speak(current.spoken()) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "Lire à voix haute") } },
    ) { padding ->
        ScrollColumn(padding) {
            Text("Mode brouillard : l'application choisit, vous n'avez qu'à dire oui ou « pas ça ».", style = MaterialTheme.typography.bodyMedium)
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = when (current.kind) {
                        FogSuggestion.Kind.TACHE -> MaterialTheme.colorScheme.primaryContainer
                        FogSuggestion.Kind.RECHARGE -> MaterialTheme.colorScheme.tertiaryContainer
                        FogSuggestion.Kind.PAUSE -> MaterialTheme.colorScheme.secondaryContainer
                    },
                ),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        when (current.kind) {
                            FogSuggestion.Kind.TACHE -> "Maintenant"
                            FogSuggestion.Kind.RECHARGE -> "Pour recharger"
                            FogSuggestion.Kind.PAUSE -> "Pause"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(current.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                    Text(current.why, style = MaterialTheme.typography.bodyLarge)
                    current.step?.let { Text("Premier geste : $it", style = MaterialTheme.typography.titleMedium) }
                }
            }
            val big = Modifier.fillMaxWidth().heightIn(min = 60.dp)
            when (current.kind) {
                FogSuggestion.Kind.TACHE -> {
                    Button(modifier = big, onClick = {
                        scope.launch(Dispatchers.Main) {
                            val t = current.taskId?.let { c.tasks.get(it) } ?: return@launch
                            c.activation.startTask(t, current.minutes)?.let { toast(ctx, it) }
                            nav.go("focus")
                        }
                    }) { Text("Je commence (${current.minutes} min)", style = MaterialTheme.typography.titleMedium) }
                    OutlinedButton(modifier = big, onClick = {
                        scope.launch(Dispatchers.Main) {
                            current.taskId?.let { id -> c.tasks.get(id)?.let { c.tasks.setStatus(it, TaskStatus.TERMINEE, offerUndo = true) } }
                            toast(ctx, "Fait. Bravo d'avoir avancé dans le brouillard.")
                        }
                    }) { Text("C'est déjà fait") }
                }
                FogSuggestion.Kind.RECHARGE -> Button(modifier = big, onClick = { betOn = current }) {
                    Text("Je le fais (${current.minutes} min)", style = MaterialTheme.typography.titleMedium)
                }
                FogSuggestion.Kind.PAUSE -> Button(modifier = big, onClick = {
                    c.activation.startTimer("Pause sans écran", current.minutes)
                    nav.go("focus")
                }) { Text("Lancer 5 minutes de pause", style = MaterialTheme.typography.titleMedium) }
            }
            OutlinedButton(modifier = big, onClick = { next() }) { Text(if (current.kind == FogSuggestion.Kind.PAUSE) "Recommencer" else "Pas ça", style = MaterialTheme.typography.titleMedium) }
            TextButton(onClick = { leave() }, modifier = Modifier.fillMaxWidth()) { Text(if (settings.fogMode) "Quitter le mode brouillard" else "Revenir à Aujourd'hui") }
        }
    }

    betOn?.let { s ->
        BetDialog(s.title, "C'est parti", askEffort = false, onBet = { p, _ ->
            scope.launch(Dispatchers.Main) {
                val a = s.activityId?.let { c.db.activation().activity(it) }
                c.activation.bet(s.title, p, null, s.minutes, activity = a)
                toast(ctx, "C'est parti. Je vous demanderai comment c'était.")
            }
            betOn = null; next()
        }, onDismiss = { betOn = null })
    }
}
