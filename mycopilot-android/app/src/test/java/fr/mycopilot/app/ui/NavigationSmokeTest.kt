package fr.mycopilot.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.*
import fr.mycopilot.app.domain.Dates
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Ouvre chaque écran de l'application (avec des données) pour vérifier qu'aucun ne plante à la composition.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NavigationSmokeTest {

    @get:Rule val compose = createEmptyComposeRule()

    private data class Ids(
        val task: Long, val goal: Long, val project: Long, val decision: Long, val blocker: Long, val event: Long,
        val note: Long, val platform: Long, val video: Long, val localVideo: Long, val list: Long, val journal: Long,
        val labTest: Long, val panel: Long,
    )

    private fun seed(c: AppContainer): Ids = runBlocking {
        fr.mycopilot.app.data.Seed.ensure(c.db)
        val project = c.db.projects().upsert(ProjectEntity(name = "DAT-G", role = "Architecte"))
        val goal = c.db.goals().upsert(GoalEntity(title = "Certification AWS Solutions Architect"))
        val task = c.db.tasks().upsert(TaskEntity(title = "Relire le DAT", projectId = project, goalId = goal, dueDate = Dates.todayEpoch()))
        val decision = c.db.projects().upsertDecision(DecisionEntity(projectId = project, date = Dates.todayEpoch(), subject = "Choix du stockage"))
        val blocker = c.db.projects().upsertBlocker(BlockerEntity(projectId = project, description = "Accès réseau", detectedAt = Dates.todayEpoch()))
        val now = System.currentTimeMillis()
        val event = c.db.events().upsert(EventEntity(title = "Comité", start = now + 3_600_000, end = now + 7_200_000, projectId = project))
        val note = c.db.notes().upsert(NoteEntity(title = "S3", body = "Classes de stockage"))
        val platform = c.db.videos().upsertPlatform(
            PlatformEntity(name = "Udemy", homeUrl = "https://www.udemy.com/home/my-courses/learning/", loginUrl = "https://www.udemy.com/join/login-popup/", allowedHosts = "udemy.com", presetKey = "udemy"),
        )
        val video = c.db.videos().upsert(VideoEntity(title = "S3 Deep Dive", url = "https://www.udemy.com/course/x/learn/lecture/1", platformId = platform, collection = "Maarek", durationSec = 1800))
        val localVideo = c.db.videos().upsert(VideoEntity(title = "Vidéo locale", url = "https://example.com/video.mp4", durationSec = 600))
        val list = c.db.home().upsertList(HomeListEntity(name = "Courses", kind = ListKind.COURSES))
        val journal = c.db.selfControl().upsertJournal(JournalEntity(note = "Test"))
        c.db.checkIns().upsert(CheckInEntity(fatigue = 5, energy = 6))
        c.db.measures().upsertWeight(WeightEntity(day = Dates.todayEpoch() - 3, kg = 71.8))
        c.db.measures().upsertWeight(WeightEntity(day = Dates.todayEpoch(), kg = 72.4))
        val labTest = c.measures.saveTest(LabTestEntity(name = "Ferritine", unit = "µg/L", refLow = 20.0, refHigh = 200.0))
        val panel = c.measures.savePanel(LabPanelEntity(day = Dates.todayEpoch()), listOf(LabResultEntity(panelId = 0, testId = labTest, value = 15.0, refLow = 20.0, refHigh = 200.0)))
        Ids(task, goal, project, decision, blocker, event, note, platform, video, localVideo, list, journal, labTest, panel)
    }

    @Test
    fun everyScreenComposes() {
        val app = ApplicationProvider.getApplicationContext<MyCopilotApp>()
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false) }
        val ids = seed(c)
        val routes = listOf(
            "today", "inbox", "inbox?capture=true", "spaces", "videos", "review",
            "assistant", "assistant?text=${enc("Ajoute une tâche appeler le garage demain à 10h")}", "search", "settings", "activity", "backup", "worries", "deviceCalendars",
            "menu", "experiences", "experiences?rate=999", "starter", "starter?taskId=${ids.task}", "fog", "worry/new", "braindump?sort=true",
            "tasks", "task/0", "task/${ids.task}", "goals", "goal/0", "goal/${ids.goal}",
            "focus", "focus?goal=${enc("Réviser S3")}&videoId=${ids.video}&minutes=25",
            "video/${ids.video}", "videoEdit/0", "videoEdit/${ids.video}", "videoEdit/0?url=${enc("https://www.udemy.com/course/y/")}&title=${enc("Cours")}",
            "player/${ids.localVideo}", "platforms", "platformEdit/0", "platformEdit/0?preset=cantrill", "platformEdit/${ids.platform}",
            "browser/${ids.platform}", "browser/${ids.platform}?videoId=${ids.video}&url=${enc("https://www.udemy.com/course/x/")}",
            "projects", "project/${ids.project}", "projectEdit/0", "projectEdit/${ids.project}",
            "decision/${ids.project}/0", "decision/${ids.project}/${ids.decision}", "blocker/${ids.project}/0", "blocker/${ids.project}/${ids.blocker}",
            "agenda", "event/0", "event/${ids.event}", "notes", "note/0", "note/${ids.note}",
            "selfcontrol", "stop", "calm", "journal", "journal/0", "journal/${ids.journal}", "floating", "vocal", "ifthen",
            "health", "help", "weight", "labs", "labs/panel/0", "labs/panel/${ids.panel}", "labs/test/${ids.labTest}", "labs/test/999", "home", "list/${ids.list}", "expenses",
            "neuro", "checkin", "habits", "share",
            "braindump", "braindump?voice=true", "floatingMessage/0", "floatingMessage/1", "event/0?day=${Dates.todayEpoch()}&title=${enc("Dentiste")}&min=600",
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            for (route in routes) {
                c.incoming.value = IncomingAction.Navigate(route)
                compose.waitForIdle()
            }
            // La navigation a bien lieu : quelques écrans clés affichent leur contenu.
            c.incoming.value = IncomingAction.Navigate("platforms")
            compose.waitForIdle()
            compose.onNodeWithText("Connexion intégrée sécurisée", substring = true).assertIsDisplayed()
            c.incoming.value = IncomingAction.Navigate("platformEdit/0?preset=cantrill")
            compose.waitForIdle()
            compose.onAllNodesWithText("sso.teachable.com", substring = true).onFirst().assertExists()
            c.incoming.value = IncomingAction.Navigate("video/${ids.video}")
            // Chargement asynchrone depuis Room : attendre l'affichage plutôt que le seul repos de Compose.
            compose.waitUntil(5_000) { compose.onAllNodesWithText("S3 Deep Dive").fetchSemanticsNodes().isNotEmpty() }
            // Vide-tête : la dictée transmise est découpée, puis triée un élément à la fois.
            c.incoming.value = IncomingAction.Navigate("braindump?text=${enc("appeler le garage et acheter du pain et du lait")}")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Appeler le garage").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithText("Acheter du pain et du lait").onFirst().assertExists()
            compose.onNodeWithText("2. Trier", substring = true).performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Accepter : Tâche", substring = true).assertIsDisplayed()
        }
    }
}
