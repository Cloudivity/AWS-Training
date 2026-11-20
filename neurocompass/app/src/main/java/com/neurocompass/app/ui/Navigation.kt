package com.neurocompass.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.neurocompass.app.ui.screens.AgendaScreen
import com.neurocompass.app.data.Repository
import com.neurocompass.app.ui.screens.AuditScreen
import com.neurocompass.app.ui.screens.BackupScreen
import com.neurocompass.app.ui.screens.BrainDumpScreen
import com.neurocompass.app.ui.screens.ErrorLogScreen
import com.neurocompass.app.ui.screens.RitualScreen
import com.neurocompass.app.ui.screens.SupplementEditScreen
import com.neurocompass.app.ui.screens.SupplementsScreen
import com.neurocompass.app.ui.screens.TriageScreen
import androidx.compose.runtime.key
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import com.neurocompass.app.ui.screens.CheckInScreen
import com.neurocompass.app.ui.screens.CoachScreen
import com.neurocompass.app.ui.screens.HabitDetailScreen
import com.neurocompass.app.ui.screens.HabitsScreen
import com.neurocompass.app.ui.screens.LifeScreen
import com.neurocompass.app.ui.screens.MoreScreen
import com.neurocompass.app.ui.screens.OnboardingScreen
import com.neurocompass.app.ui.screens.PauseScreen
import com.neurocompass.app.ui.screens.PrivacyScreen
import com.neurocompass.app.ui.screens.ProjectDetailScreen
import com.neurocompass.app.ui.screens.FocusScreen
import com.neurocompass.app.ui.screens.TaskDetailScreen
import com.neurocompass.app.ui.screens.TasksScreen
import com.neurocompass.app.ui.screens.ReportScreen
import com.neurocompass.app.ui.screens.ReviewScreen
import com.neurocompass.app.ui.screens.SettingsScreen
import com.neurocompass.app.ui.screens.StartHelperScreen
import com.neurocompass.app.ui.screens.TodayScreen
import kotlinx.coroutines.launch
import java.net.URLEncoder

object Routes {
    const val TODAY = "today"
    const val AGENDA = "agenda"
    const val TASKS = "tasks"
    const val FOCUS = "focus"
    const val TASK = "task"
    const val HABITS = "habits"
    const val MORE = "more"
    const val CHECKIN = "checkin"
    const val START = "start"
    const val PROJECT = "project"
    const val REVIEW = "review"
    const val HABIT = "habit"
    const val REPORT = "report"
    const val COACH = "coach"
    const val PRIVACY = "privacy"
    const val SETTINGS = "settings"
    const val PAUSE = "pause"
    const val LIFE = "life"
    const val AUDIT = "audit"
    const val CAPTURE = "capture"
    const val TRIAGE = "tri"
    const val RITUAL = "rituel"
    const val BACKUP = "backup"
    const val ERRORS = "erreurs"
    const val SUPPLEMENTS = "complements"
    const val SUPPLEMENT = "complement"

    fun supplement(id: Long = 0) = "$SUPPLEMENT/$id"

    fun ritual(morning: Boolean) = "$RITUAL/${if (morning) "matin" else "soir"}"
    fun triage(noteId: Long? = null) = "$TRIAGE?noteId=${noteId ?: -1}"

    /** Aide-moi à commencer, éventuellement pour une tâche ou un texte libre. */
    fun start(taskId: Long? = null, text: String? = null): String {
        val t = text?.let { URLEncoder.encode(it, "UTF-8") }.orEmpty()
        return "$START?taskId=${taskId ?: -1}&text=$t"
    }

    /** Fiche tâche ; id = 0 pour une nouvelle tâche (éventuellement dans un projet). */
    fun task(id: Long = 0, projectId: Long? = null) = "$TASK/$id?projectId=${projectId ?: -1}"
    fun project(id: Long) = "$PROJECT/$id"
    fun review(projectId: Long) = "$REVIEW/$projectId"
    fun habit(id: Long) = "$HABIT/$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.TODAY, "Aujourd'hui", Icons.Filled.Home),
    Tab(Routes.TASKS, "Tâches", Icons.AutoMirrored.Filled.List),
    Tab(Routes.FOCUS, "Focus", Icons.Filled.PlayArrow),
    Tab(Routes.AGENDA, "Agenda", Icons.Filled.DateRange),
    Tab(Routes.MORE, "Plus", Icons.Filled.Menu),
)

/** Suit le changement de jour quand l'application reste ouverte (minuit). */
class RootViewModel(private val repo: Repository) : ViewModel() {
    val day: StateFlow<Long> = flow {
        while (true) {
            emit(repo.today())
            delay(30_000)
        }
    }
        .distinctUntilChanged()
        .onEach { repo.dailyRollover() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.today())
}

@Composable
fun NeuroCompassRoot(pendingRoute: String? = null, onRouteConsumed: () -> Unit = {}) {
    val repo = LocalAppContainer.current.repository
    val rootVm: RootViewModel = viewModel { RootViewModel(repo) }
    val day by rootVm.day.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        repo.ensureSeeded()
        repo.dailyRollover()
        repo.pomodoro.reconcile()
        repo.supplements.reschedule()
        ready = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (ready) scope.launch {
            repo.dailyRollover()
            repo.pomodoro.reconcile()
            repo.supplements.reschedule()
        }
    }
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val p = profile
    when {
        !ready || p == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        !p.onboardingDone -> OnboardingScreen()
        // Au changement de jour, la navigation est recréée : chaque écran repart sur la bonne date.
        else -> key(day) { MainNavigation(pendingRoute, onRouteConsumed) }
    }
}

/**
 * Navigation vers un onglet. Depuis la racine d'un onglet, son état est conservé (défilement…).
 * Depuis un écran de parcours (tri, aide au démarrage…), le parcours est terminé : l'onglet quitté
 * rouvrira sur sa racine plutôt que sur l'écran de fin du parcours.
 */
fun NavController.navigateTab(route: String) {
    val atTabRoot = tabs.any { it.route == currentDestination?.route }
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = atTabRoot }
        launchSingleTop = true
        restoreState = true
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainNavigation(pendingRoute: String?, onRouteConsumed: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            if (tabs.any { it.route == pendingRoute }) nav.navigateTab(pendingRoute) else nav.navigate(pendingRoute)
            onRouteConsumed()
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (tabs.any { it.route == current }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = current == tab.route,
                            onClick = { nav.navigateTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.TODAY,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Routes.TODAY) { TodayScreen(nav) }
            composable(Routes.AGENDA) { AgendaScreen(nav) }
            composable(Routes.TASKS) { TasksScreen(nav) }
            composable(Routes.FOCUS) { FocusScreen(nav) }
            composable(Routes.HABITS) { HabitsScreen(nav) }
            composable(
                "${Routes.TASK}/{id}?projectId={projectId}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("projectId") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { e ->
                TaskDetailScreen(nav, e.arguments!!.getLong("id"), e.arguments?.getLong("projectId")?.takeIf { it > 0 })
            }
            composable(Routes.MORE) { MoreScreen(nav) }
            composable(Routes.CHECKIN) { CheckInScreen(nav) }
            composable(
                "${Routes.START}?taskId={taskId}&text={text}",
                arguments = listOf(
                    navArgument("taskId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("text") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { e ->
                val taskId = e.arguments?.getLong("taskId")?.takeIf { it > 0 }
                StartHelperScreen(nav, taskId, e.arguments?.getString("text").orEmpty())
            }
            composable(
                "${Routes.PROJECT}/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { e -> ProjectDetailScreen(nav, e.arguments!!.getLong("id")) }
            composable(
                "${Routes.REVIEW}/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { e -> ReviewScreen(nav, e.arguments!!.getLong("id")) }
            composable(
                "${Routes.HABIT}/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { e -> HabitDetailScreen(nav, e.arguments!!.getLong("id")) }
            composable(Routes.REPORT) { ReportScreen(nav) }
            composable(Routes.COACH) { CoachScreen(nav) }
            composable(Routes.PRIVACY) { PrivacyScreen(nav) }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.PAUSE) { PauseScreen(nav) }
            composable(Routes.LIFE) { LifeScreen(nav) }
            composable(Routes.AUDIT) { AuditScreen(nav) }
            composable(Routes.CAPTURE) { BrainDumpScreen(nav) }
            composable(
                "${Routes.TRIAGE}?noteId={noteId}",
                arguments = listOf(navArgument("noteId") { type = NavType.LongType; defaultValue = -1L }),
            ) { e -> TriageScreen(nav, e.arguments?.getLong("noteId")?.takeIf { it > 0 }) }
            composable(Routes.BACKUP) { BackupScreen(nav) }
            composable(Routes.ERRORS) { ErrorLogScreen(nav) }
            composable(Routes.SUPPLEMENTS) { SupplementsScreen(nav) }
            composable(
                "${Routes.SUPPLEMENT}/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { e -> SupplementEditScreen(nav, e.arguments!!.getLong("id")) }
            composable(
                "${Routes.RITUAL}/{kind}",
                arguments = listOf(navArgument("kind") { type = NavType.StringType }),
            ) { e -> RitualScreen(nav, morning = e.arguments?.getString("kind") != "soir") }
        }
    }
}
