package fr.mycopilot.app.ui.spaces

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.prefs.Module
import fr.mycopilot.app.ui.components.AppScreen
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.go

private data class SpaceTile(val label: String, val hint: String, val icon: ImageVector, val route: String, val module: Module? = null)

private val TILES = listOf(
    SpaceTile("Tâches", "Liste, filtres, relances", Icons.Default.Checklist, "tasks"),
    SpaceTile("Vide-tête", "Tout sortir de la tête, trier ensuite", Icons.Default.Psychology, "braindump"),
    SpaceTile("Moment soucis", "Relire ses soucis, à heure fixe", Icons.Default.Schedule, "worries"),
    SpaceTile("Une chose à la fois", "Mode brouillard : l'application choisit", Icons.Default.FilterCenterFocus, "fog"),
    SpaceTile("Démarreur", "Bloqué ? Un remède et 5 minutes", Icons.Default.PlayCircle, "starter"),
    SpaceTile("Menu d'activités", "Petits plaisirs, même sans envie", Icons.Default.Restaurant, "menu"),
    SpaceTile("Prévu / vécu", "L'envie à l'avance face au vécu", Icons.Default.Insights, "experiences"),
    SpaceTile("Objectifs", "Résultats et jalons", Icons.Default.Flag, "goals"),
    SpaceTile("Projets", "Décisions, blocages, portefeuille", Icons.Default.Work, "projects", Module.PROJETS),
    SpaceTile("Agenda", "Événements, Google, Outlook, ICS", Icons.Default.CalendarMonth, "agenda"),
    SpaceTile("Notes", "Base de connaissances", Icons.AutoMirrored.Filled.Notes, "notes"),
    SpaceTile("Focus", "Pomodoro et sessions", Icons.Default.Timer, "focus", Module.FOCUS),
    SpaceTile("Vidéothèque", "Cours et sites de formation", Icons.Default.VideoLibrary, "videos", Module.VIDEOTHEQUE),
    SpaceTile("NeuroCompass", "Check-in, modes, habitudes", Icons.Default.Explore, "neuro", Module.NEUROCOMPASS),
    SpaceTile("SelfControl", "STOP, calme, journal", Icons.Default.SelfImprovement, "selfcontrol", Module.SELFCONTROL),
    SpaceTile("Rappels flottants", "Messages choisis", Icons.Default.ChatBubble, "floating", Module.FLOTTANTS),
    SpaceTile("Carnet santé", "Privé, protégé", Icons.Default.Favorite, "health", Module.SANTE),
    SpaceTile("Poids", "Courbe et moyenne sur 7 jours", Icons.Default.MonitorWeight, "weight", Module.SANTE),
    SpaceTile("Analyses de sang", "Vos analyses, vos résultats", Icons.Default.Bloodtype, "labs", Module.SANTE),
    SpaceTile("Foyer", "Listes et dépenses", Icons.Default.Home, "home", Module.FOYER),
    SpaceTile("Assistant", "Demande en langage naturel", Icons.Default.AutoAwesome, "assistant"),
    SpaceTile("Recherche", "Tout retrouver", Icons.Default.Search, "search"),
    SpaceTile("Aide immédiate", "Numéros utiles", Icons.Default.LocalHospital, "help"),
    SpaceTile("Paramètres", "Modules, confidentialité", Icons.Default.Settings, "settings"),
)

@Composable
fun SpacesScreen(nav: NavController) {
    val c = LocalContainer.current
    val settings by c.settings.state.collectAsStateWithLifecycle()
    val tiles = TILES.filter { it.module == null || settings.has(it.module) }
    AppScreen("Espaces") { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(tiles, key = { it.route }) { t ->
                ElevatedCard(Modifier.fillMaxWidth().clickable { nav.go(t.route) }) {
                    Column(Modifier.padding(14.dp).fillMaxWidth().heightIn(min = 96.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                        Text(t.label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        Text(t.hint, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
