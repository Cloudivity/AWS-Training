package fr.mycopilot.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.BlockReason
import fr.mycopilot.app.data.db.ExperienceStatus
import fr.mycopilot.app.data.db.LauncherKind
import fr.mycopilot.app.data.db.Remedy
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskLauncherEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.notify.ReminderKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Démarreur, lancement en un geste, mode brouillard, menu d'activités, prévu / vécu et point de reprise. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ActivationFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false, quietStartMin = 0, quietEndMin = 0, pauseUntil = 0) }
    }

    private fun go(route: String) { c.incoming.value = IncomingAction.Navigate(route); compose.waitForIdle() }
    // Les écrans reprennent sur Dispatchers.Main après Room : on vide la file du thread principal en attendant.
    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) { idleMain(); compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    private fun <T> waitFor(block: () -> T?): T {
        var v: T? = null
        compose.waitUntil(5_000) { idleMain(); v = block(); v != null }
        return v!!
    }

    @Test
    fun starterCutsATaskUpStartsFiveMinutesAndOpensTheKit() {
        val id = runBlocking {
            c.db.tasks().upsert(TaskEntity(title = "Préparer la présentation")).also {
                c.db.activation().upsertLauncher(TaskLauncherEntity(taskId = it, kind = LauncherKind.LIEN, target = "https://example.org/slides"))
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            go("starter?taskId=$id")
            waitText("Qu'est-ce qui bloque ?")
            compose.onNodeWithText(BlockReason.TROP_GROS.label).performScrollTo().performClick()
            waitText("Morceau 1 (pour maintenant)")
            compose.onNode(hasSetTextAction() and hasText("Morceau 1 (pour maintenant)")).performTextInput("Faire le plan")
            compose.onNodeWithText("Je fais juste 5 minutes.").assertExists()
            compose.onNodeWithText("C'est parti").performScrollTo().performClick()

            val state = waitFor { c.focus.state.value }
            assertEquals(id, state.taskId)
            assertEquals("Faire le plan", state.goal)
            assertEquals(5, state.config.focusMin)
            val log = waitFor { runBlocking { c.db.activation().observeStarterLogs().first().firstOrNull()?.takeIf { it.focusSessionId != null } } }
            assertEquals(Remedy.DECOUPER, log.remedy)
            assertEquals(state.sessionId, log.focusSessionId)
            runBlocking {
                assertEquals(listOf("Faire le plan"), c.db.tasks().observeSubtasks(id).first().map { it.title })
                assertEquals(TaskStatus.EN_COURS, c.db.tasks().get(id)!!.status)
            }
            // Le kit s'ouvre tout seul : le lien de la présentation.
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertEquals("https://example.org/slides", opened.dataString)
            waitText("Faire le plan")
            c.focus.stop(); c.focus.dismissSummary()
        }
    }

    @Test
    fun aTaskPostponedThreeTimesIsDecidedInsteadOfRemindedAgain() {
        val id = runBlocking { c.db.tasks().upsert(TaskEntity(title = "Trier les papiers", postponeCount = 3)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            go("starter?taskId=$id")
            waitText("Reportée 3 fois")
            compose.onNodeWithText("La lâcher, sans culpabilité").performScrollTo().performClick()
            compose.onNodeWithText("La lâcher").performClick()
            waitFor { runBlocking { c.db.tasks().get(id)?.takeIf { it.status == TaskStatus.ANNULEE } } }
            val h = waitFor { runBlocking { c.db.history().observe("task", id).first().map { it.text }.takeIf { l -> l.any { it.startsWith("Lâchée consciemment") } } } }
            assertTrue(h.toString(), h.any { it == "Lâchée consciemment après 3 reports" })
        }
    }

    @Test
    fun fogModeOpensTheAppShowsOneThingAndCanBeLeft() {
        runBlocking {
            c.db.tasks().upsert(TaskEntity(title = "Rapport mensuel", priorityDay = Dates.todayEpoch(), firstStep = "Ouvrir le fichier"))
            c.db.tasks().upsert(TaskEntity(title = "Payer la cantine", dueDate = Dates.todayEpoch()))
        }
        c.settings.update { it.copy(fogMode = true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitText("Premier geste : Ouvrir le fichier")
            compose.onNodeWithText("Rapport mensuel").assertExists()
            assertTrue("une seule tâche à la fois", compose.onAllNodesWithText("Payer la cantine").fetchSemanticsNodes().isEmpty())
            compose.onNodeWithText("Pas ça").performScrollTo().performClick()
            waitText("Payer la cantine")
            compose.onNodeWithText("C'est déjà fait").performScrollTo().performClick()
            waitFor { runBlocking { c.db.tasks().openTasks().takeIf { open -> open.none { it.title == "Payer la cantine" } } } }
            // Le bandeau « Terminée … / Annuler » recouvre le bas de l'écran : on attend qu'il paraisse, puis on le ferme.
            val snackbar = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)
            compose.waitUntil(5_000) { idleMain(); compose.onAllNodes(snackbar).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(snackbar).onFirst().performSemanticsAction(SemanticsActions.Dismiss)
            compose.onNodeWithText("Quitter le mode brouillard").performScrollTo().performClick()
            waitText("Mode minimum")
            assertEquals(false, c.settings.value.fogMode)
        }
    }

    @Test
    fun menuBetThenRatingShowsTheGapAndTheReminderAsksOnlyOnce() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { runBlocking { c.db.activation().activities().takeIf { it.isNotEmpty() } } }
            go("menu")
            waitText("S'étirer une minute")
            compose.onNodeWithText("Proposez-moi quelque chose", substring = true).performScrollTo().performClick()
            waitText("Je le fais")
            compose.onNodeWithText("Je le fais").performScrollTo().performClick()
            waitText("Votre pari")
            compose.onNodeWithContentDescription("Plaisir attendu : 2 sur 10").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Effort attendu : 8 sur 10").performScrollTo().performClick()
            compose.onNodeWithText("C'est parti").performClick()
            val e = waitFor { runBlocking { c.db.activation().pendingExperiences().firstOrNull() } }
            assertEquals(2, e.expectedPleasure)
            assertEquals(8, e.expectedEffort)
            assertNotNull(e.activityId)

            // La notification « Comment c'était ? » ouvre la notation.
            val nm = app.getSystemService(NotificationManager::class.java)
            runBlocking { c.reminders.fire(ReminderKind.EXPERIENCE, e.id, deferred = false) }
            val n = shadowOf(nm).activeNotifications.first { it.id == ReminderKind.EXPERIENCE.code * 10_000_000 + e.id.toInt() }
            assertEquals("Comment c'était ?", n.notification.extras.getCharSequence("android.title").toString())

            go("experiences?rate=${e.id}")
            waitText("Comment c'était ?")
            compose.onNodeWithContentDescription("Plaisir vécu : 6 sur 10").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Effort vécu : 3 sur 10").performScrollTo().performClick()
            compose.onNodeWithText("Enregistrer").performClick()
            waitText("sous-estimé de 4 points", substring = true)
            compose.onNodeWithText("Fermer").performClick()
            runBlocking {
                val done = c.db.activation().experience(e.id)!!
                assertEquals(ExperienceStatus.VECUE, done.status)
                assertEquals(6, done.actualPleasure)
            }
            waitText("vous prévoyez en moyenne 2/10 de plaisir et vous vivez 6/10", substring = true)

            // Déjà notée : plus de relance.
            nm.cancelAll()
            runBlocking { c.reminders.fire(ReminderKind.EXPERIENCE, e.id, deferred = false) }
            assertTrue(shadowOf(nm).activeNotifications.isEmpty())
        }
    }

    @Test
    fun focusSummaryKeepsTheResumePointShownOnToday() {
        val id = runBlocking { c.db.tasks().upsert(TaskEntity(title = "Mail à la banque")) }
        ActivityScenario.launch(MainActivity::class.java).use {
            c.activation.startTimer("Mail à la banque", 5, id)
            waitFor { c.focus.state.value }
            c.focus.stop()
            waitFor { c.focus.state.value?.takeIf { it.finished } }
            go("focus")
            waitText("Bilan de la session")
            compose.onNode(hasSetTextAction() and hasText("Où en êtes-vous ? (prochaine étape)")).performScrollTo().performTextInput("Joindre le RIB")
            compose.onNodeWithText("Enregistrer et fermer").performScrollTo().performClick()
            val t = waitFor { runBlocking { c.db.tasks().get(id)?.takeIf { it.resumeNote.isNotBlank() } } }
            assertEquals("Joindre le RIB", t.resumeNote)
            assertNotNull(t.resumeAt)
            go("today")
            waitText("Où en étiez-vous ?")
            compose.onNodeWithText("↪ Joindre le RIB").assertExists()
        }
    }
}
