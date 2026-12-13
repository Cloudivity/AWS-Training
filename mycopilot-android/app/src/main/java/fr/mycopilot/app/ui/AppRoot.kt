package fr.mycopilot.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.ui.agenda.AgendaScreen
import fr.mycopilot.app.ui.agenda.EventEditScreen
import fr.mycopilot.app.ui.assistant.AssistantScreen
import fr.mycopilot.app.ui.braindump.BrainDumpScreen
import fr.mycopilot.app.ui.components.LocalContainer
import fr.mycopilot.app.ui.focus.FocusScreen
import fr.mycopilot.app.ui.health.HealthScreen
import fr.mycopilot.app.ui.health.HelpScreen
import fr.mycopilot.app.ui.home.ExpensesScreen
import fr.mycopilot.app.ui.home.HomeListsScreen
import fr.mycopilot.app.ui.home.ListDetailScreen
import fr.mycopilot.app.ui.inbox.InboxScreen
import fr.mycopilot.app.ui.inbox.SearchScreen
import fr.mycopilot.app.ui.inbox.ShareScreen
import fr.mycopilot.app.ui.neuro.CheckInScreen
import fr.mycopilot.app.ui.neuro.HabitsScreen
import fr.mycopilot.app.ui.neuro.NeuroScreen
import fr.mycopilot.app.ui.notes.NoteEditScreen
import fr.mycopilot.app.ui.notes.NotesScreen
import fr.mycopilot.app.ui.projects.BlockerEditScreen
import fr.mycopilot.app.ui.projects.DecisionEditScreen
import fr.mycopilot.app.ui.projects.ProjectDetailScreen
import fr.mycopilot.app.ui.projects.ProjectEditScreen
import fr.mycopilot.app.ui.projects.ProjectsScreen
import fr.mycopilot.app.ui.review.ReviewScreen
import fr.mycopilot.app.ui.selfcontrol.CalmScreen
import fr.mycopilot.app.ui.selfcontrol.FloatingMessageEditScreen
import fr.mycopilot.app.ui.selfcontrol.FloatingMessagesScreen
import fr.mycopilot.app.ui.selfcontrol.IfThenScreen
import fr.mycopilot.app.ui.selfcontrol.JournalEditScreen
import fr.mycopilot.app.ui.selfcontrol.JournalScreen
import fr.mycopilot.app.ui.selfcontrol.SelfControlScreen
import fr.mycopilot.app.ui.selfcontrol.StopScreen
import fr.mycopilot.app.ui.selfcontrol.VocalCoachScreen
import fr.mycopilot.app.ui.settings.ActivityLogScreen
import fr.mycopilot.app.ui.settings.OnboardingScreen
import fr.mycopilot.app.ui.settings.SettingsScreen
import fr.mycopilot.app.ui.spaces.SpacesScreen
import fr.mycopilot.app.ui.tasks.GoalEditScreen
import fr.mycopilot.app.ui.tasks.GoalsScreen
import fr.mycopilot.app.ui.tasks.TaskEditScreen
import fr.mycopilot.app.ui.tasks.TaskListScreen
import fr.mycopilot.app.ui.theme.MyCopilotTheme
import fr.mycopilot.app.ui.today.TodayScreen
import fr.mycopilot.app.ui.video.BrowserScreen
import fr.mycopilot.app.ui.video.PlatformEditScreen
import fr.mycopilot.app.ui.video.PlatformsScreen
import fr.mycopilot.app.ui.video.PlayerScreen
import fr.mycopilot.app.ui.video.VideoDetailScreen
import fr.mycopilot.app.ui.video.VideoEditScreen
import fr.mycopilot.app.ui.video.VideoLibraryScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("today", "Aujourd'hui", Icons.Default.WbSunny),
    Tab("inbox", "Boîte", Icons.Default.Inbox),
    Tab("spaces", "Espaces", Icons.Default.Apps),
    Tab("videos", "Vidéos", Icons.Default.OndemandVideo),
    Tab("review", "Revue", Icons.Default.Insights),
)

/** Encode un paramètre de route. */
fun enc(s: String?): String = Uri.encode(s ?: "")

fun NavController.go(route: String) = navigate(route) { launchSingleTop = true }

private fun NavBackStackEntry.long(name: String): Long = arguments?.getLong(name) ?: 0L
private fun NavBackStackEntry.str(name: String): String? = arguments?.getString(name)?.takeIf { it.isNotEmpty() }
private fun NavBackStackEntry.bool(name: String): Boolean = arguments?.getBoolean(name) ?: false

private fun longArg(name: String, default: Long = 0L) = navArgument(name) { type = NavType.LongType; defaultValue = default }
private fun strArg(name: String) = navArgument(name) { type = NavType.StringType; defaultValue = "" }
private fun boolArg(name: String) = navArgument(name) { type = NavType.BoolType; defaultValue = false }

@Composable
fun AppRoot(container: AppContainer) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalContainer provides container) {
        MyCopilotTheme(settings.theme) {
            if (!settings.onboardingDone) {
                OnboardingScreen()
            } else {
                MainNav(container)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainNav(container: AppContainer) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val inboxCount by container.db.captures().observeInboxCount().collectAsStateWithLifecycle(0)
    val incoming by container.incoming.collectAsStateWithLifecycle()
    // Ouverture depuis une notification, un widget ou un partage : cette destination prime sur le mode brouillard.
    val openedFor = remember { container.incoming.value }
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route?.substringBefore('?')

    LaunchedEffect(incoming) {
        // Ouverture à froid (notification, widget) : attendre que le graphe de navigation soit prêt.
        if (incoming != null) nav.currentBackStackEntryFlow.first()
        when (val a = incoming) {
            is IncomingAction.Navigate -> if (a.route == "today?close=true") {
                container.closeDayRequest.value = true
                nav.go("today")
            } else nav.go(a.route)
            is IncomingAction.Shared -> nav.go("share")
            null -> Unit
        }
        if (incoming is IncomingAction.Navigate) container.incoming.value = null
    }

    // Mode brouillard : l'application s'ouvre sur « une chose à la fois ».
    LaunchedEffect(Unit) {
        if (container.settings.value.fogMode && openedFor == null) {
            // Attendre que le graphe de navigation soit en place (il est composé dans le contenu de l'écran).
            nav.currentBackStackEntryFlow.first()
            nav.go("fog")
        }
    }

    LaunchedEffect(Unit) {
        container.undo.events.collect { ev ->
            val r = snackbar.showSnackbar(ev.label, actionLabel = "Annuler", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) scope.launch { ev.undo() }
        }
    }

    // Tablette ou téléphone en paysage large : rail de navigation latéral ; image dans l'image : vidéo seule.
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val pip by container.pipMode.collectAsStateWithLifecycle()
    val showTabs = !pip && tabs.any { it.route == currentRoute }
    fun goTab(route: String) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    val tabIcon: @Composable (Tab) -> Unit = { tab ->
        if (tab.route == "inbox" && inboxCount > 0) {
            BadgedBox(badge = { Badge { Text("$inboxCount") } }) { Icon(tab.icon, null) }
        } else Icon(tab.icon, null)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showTabs && !wide) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { goTab(tab.route) },
                            icon = { tabIcon(tab) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { outer ->
        Row(Modifier.padding(bottom = outer.calculateBottomPadding()).consumeWindowInsets(outer)) {
          if (showTabs && wide) {
            NavigationRail(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Top))) {
                Spacer(Modifier.weight(1f))
                tabs.forEach { tab ->
                    NavigationRailItem(
                        selected = currentRoute == tab.route,
                        onClick = { goTab(tab.route) },
                        icon = { tabIcon(tab) },
                        label = { Text(tab.label) },
                    )
                }
                Spacer(Modifier.weight(1f))
            }
          }
          Box(Modifier.weight(1f)) {
            NavHost(navController = nav, startDestination = "today") {
                composable("today") { TodayScreen(nav) }
                composable("inbox?capture={capture}", listOf(boolArg("capture"))) { InboxScreen(nav, it.bool("capture")) }
                composable("spaces") { SpacesScreen(nav) }
                composable("videos") { VideoLibraryScreen(nav) }
                composable("review") { ReviewScreen(nav) }

                composable("braindump?voice={voice}&text={text}&sort={sort}", listOf(boolArg("voice"), strArg("text"), boolArg("sort"))) {
                    BrainDumpScreen(nav, it.bool("voice"), it.str("text"), it.bool("sort"))
                }
                composable("assistant?voice={voice}&text={text}", listOf(boolArg("voice"), strArg("text"))) {
                    AssistantScreen(nav, it.bool("voice"), it.str("text"))
                }
                composable("share") { ShareScreen(nav) }
                composable("search") { SearchScreen(nav) }
                composable("settings") { SettingsScreen(nav) }
                composable("activity") { ActivityLogScreen(nav) }
                composable("deviceCalendars") { fr.mycopilot.app.ui.agenda.DeviceCalendarsScreen(nav) }
                composable("worries") { fr.mycopilot.app.ui.selfcontrol.WorriesScreen(nav) }
                composable("worry/new?voice={voice}", listOf(boolArg("voice"))) { fr.mycopilot.app.ui.selfcontrol.WorryCaptureScreen(nav, it.bool("voice")) }
                composable("backup") { fr.mycopilot.app.ui.settings.BackupScreen(nav) }
                composable("menu") { fr.mycopilot.app.ui.activation.MenuScreen(nav) }
                composable("experiences?rate={rate}", listOf(longArg("rate"))) { fr.mycopilot.app.ui.activation.ExperiencesScreen(nav, it.long("rate").takeIf { r -> r > 0 }) }
                composable("starter?taskId={taskId}", listOf(longArg("taskId"))) { fr.mycopilot.app.ui.activation.StarterScreen(nav, it.long("taskId").takeIf { t -> t > 0 }) }
                composable("fog") { fr.mycopilot.app.ui.activation.FogScreen(nav) }

                composable("tasks") { TaskListScreen(nav) }
                composable(
                    "task/{id}?title={title}&projectId={projectId}&goalId={goalId}",
                    listOf(longArg("id"), strArg("title"), longArg("projectId"), longArg("goalId")),
                ) { TaskEditScreen(nav, it.long("id"), it.str("title"), it.long("projectId").takeIf { p -> p > 0 }, it.long("goalId").takeIf { g -> g > 0 }) }
                composable("goals") { GoalsScreen(nav) }
                composable("goal/{id}", listOf(longArg("id"))) { GoalEditScreen(nav, it.long("id")) }

                composable(
                    "focus?goal={goal}&taskId={taskId}&videoId={videoId}&projectId={projectId}&minutes={minutes}",
                    listOf(strArg("goal"), longArg("taskId"), longArg("videoId"), longArg("projectId"), longArg("minutes")),
                ) {
                    FocusScreen(nav, it.str("goal"), it.long("taskId").takeIf { v -> v > 0 }, it.long("videoId").takeIf { v -> v > 0 },
                        it.long("projectId").takeIf { v -> v > 0 }, it.long("minutes").toInt().takeIf { v -> v > 0 })
                }

                composable("video/{id}", listOf(longArg("id"))) { VideoDetailScreen(nav, it.long("id")) }
                composable(
                    "videoEdit/{id}?url={url}&title={title}&platformId={platformId}&collection={collection}&review={review}",
                    listOf(longArg("id"), strArg("url"), strArg("title"), longArg("platformId"), strArg("collection"), longArg("review", -1)),
                ) {
                    VideoEditScreen(nav, it.long("id"), it.str("url"), it.str("title"), it.long("platformId").takeIf { p -> p > 0 },
                        it.str("collection"), it.long("review").takeIf { r -> r >= 0 })
                }
                composable("player/{id}", listOf(longArg("id"))) { PlayerScreen(nav, it.long("id")) }
                composable("platforms") { PlatformsScreen(nav) }
                composable("platformEdit/{id}?preset={preset}", listOf(longArg("id"), strArg("preset"))) { PlatformEditScreen(nav, it.long("id"), it.str("preset")) }
                composable(
                    "browser/{platformId}?videoId={videoId}&url={url}",
                    listOf(longArg("platformId"), longArg("videoId"), strArg("url")),
                ) { BrowserScreen(nav, it.long("platformId"), it.long("videoId").takeIf { v -> v > 0 }, it.str("url")) }

                composable("projects") { ProjectsScreen(nav) }
                composable("project/{id}", listOf(longArg("id"))) { ProjectDetailScreen(nav, it.long("id")) }
                composable("projectEdit/{id}", listOf(longArg("id"))) { ProjectEditScreen(nav, it.long("id")) }
                composable("decision/{projectId}/{id}", listOf(longArg("projectId"), longArg("id"))) { DecisionEditScreen(nav, it.long("projectId"), it.long("id")) }
                composable("blocker/{projectId}/{id}", listOf(longArg("projectId"), longArg("id"))) { BlockerEditScreen(nav, it.long("projectId"), it.long("id")) }

                composable("agenda") { AgendaScreen(nav) }
                composable("event/{id}?day={day}&title={title}&min={min}", listOf(longArg("id"), longArg("day", -1), strArg("title"), longArg("min", -1))) {
                    EventEditScreen(nav, it.long("id"), it.long("day").takeIf { d -> d >= 0 }, it.str("title"), it.long("min").toInt().takeIf { m -> m >= 0 })
                }
                composable("notes") { NotesScreen(nav) }
                composable("note/{id}?projectId={projectId}", listOf(longArg("id"), longArg("projectId"))) { NoteEditScreen(nav, it.long("id"), it.long("projectId").takeIf { p -> p > 0 }) }

                composable("selfcontrol") { SelfControlScreen(nav) }
                composable("stop") { StopScreen(nav) }
                composable("calm") { CalmScreen(nav) }
                composable("journal") { JournalScreen(nav) }
                composable("journal/{id}", listOf(longArg("id"))) { JournalEditScreen(nav, it.long("id")) }
                composable("floating") { FloatingMessagesScreen(nav) }
                composable("floatingMessage/{id}", listOf(longArg("id"))) { FloatingMessageEditScreen(nav, it.long("id")) }
                composable("vocal") { VocalCoachScreen(nav) }
                composable("ifthen") { IfThenScreen(nav) }

                composable("health") { HealthScreen(nav) }
                composable("weight") { fr.mycopilot.app.ui.health.WeightScreen(nav) }
                composable("labs") { fr.mycopilot.app.ui.health.LabsScreen(nav) }
                composable("labs/panel/{id}", listOf(longArg("id"))) { fr.mycopilot.app.ui.health.LabPanelScreen(nav, it.long("id")) }
                composable("labs/test/{id}", listOf(longArg("id"))) { fr.mycopilot.app.ui.health.LabTestScreen(nav, it.long("id")) }
                composable("help") { HelpScreen(nav) }
                composable("home") { HomeListsScreen(nav) }
                composable("list/{id}", listOf(longArg("id"))) { ListDetailScreen(nav, it.long("id")) }
                composable("expenses") { ExpensesScreen(nav) }

                composable("neuro") { NeuroScreen(nav) }
                composable("checkin") { CheckInScreen(nav) }
                composable("habits") { HabitsScreen(nav) }
            }
          }
        }
    }
}
