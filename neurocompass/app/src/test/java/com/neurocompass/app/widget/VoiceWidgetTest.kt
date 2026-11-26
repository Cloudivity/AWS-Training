package com.neurocompass.app.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.view.View
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.R
import com.neurocompass.app.TestApp
import com.neurocompass.app.VoiceCaptureActivity
import com.neurocompass.app.core.NoteStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class, qualifiers = "w411dp-h900dp-xxhdpi")
class VoiceWidgetTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: TestApp get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun onboard() = runBlocking {
        repo.ensureSeeded()
        repo.completeOnboarding(repo.profileNow())
    }

    private fun captureIntent(target: CaptureTarget) =
        Intent(app, VoiceCaptureActivity::class.java).setAction(target.action)

    /** Le panneau démarre l'écoute ; sans service vocal (Robolectric), il reste utilisable au clavier. */
    private fun waitForPanel() {
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("J'écoute…").fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Aucune reconnaissance vocale", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun lesDeuxWidgetsOuvrentLePanneauDeDictee() {
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        listOf(
            Triple(BrainDumpVoiceWidget::class.java, R.layout.widget_voice_note, CaptureTarget.NOTE),
            Triple(TaskVoiceWidget::class.java, R.layout.widget_voice_task, CaptureTarget.TASK),
        ).forEach { (provider, layout, target) ->
            val id = manager.createWidget(provider, layout)
            val view: View = manager.getViewFor(id)
            view.findViewById<View>(R.id.widget_root).performClick()
            val started = shadowOf(app).nextStartedActivity
            assertEquals(VoiceCaptureActivity::class.java.name, started.component?.className)
            assertEquals(target.action, started.action)
        }
    }

    @Test
    fun dicterDansLeVideTeteDepuisLeWidget() {
        onboard()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ActivityScenario.launch<VoiceCaptureActivity>(captureIntent(CaptureTarget.NOTE)).use {
            waitForPanel()
            rule.onAllNodesWithText("Vider ma tête")[0].assertExists()
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("Appeler le plombier\nIdée pour le DAT-G")
            rule.onAllNodesWithText("Enregistrer")[0].performClick()
            rule.waitUntil(10_000) { runBlocking { repo.notes().first().size == 2 } }
        }
        val notes = runBlocking { repo.notes().first() }
        assertTrue(notes.all { it.status == NoteStatus.A_TRIER })
        assertEquals(setOf("Appeler le plombier", "Idée pour le DAT-G"), notes.map { it.text }.toSet())
    }

    @Test
    fun dicterDesTachesDepuisLeWidget() {
        onboard()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val before = runBlocking { repo.tasks().first().size }
        ActivityScenario.launch<VoiceCaptureActivity>(captureIntent(CaptureTarget.TASK)).use {
            waitForPanel()
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("penser à appeler le plombier et réserver le restaurant")
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Sera enregistré en 2 tâches", substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Enregistrer")[0].performClick()
            rule.waitUntil(10_000) { runBlocking { repo.tasks().first().size == before + 2 } }
        }
        val created = runBlocking { repo.tasks().first() }.takeLast(2)
        assertEquals(listOf("Appeler le plombier", "Réserver le restaurant"), created.map { it.title })
        assertTrue("prévues aujourd'hui par défaut", created.all { it.plannedDay == repo.today() })
    }

    @Test
    fun applicationPasEncoreConfiguree() {
        runBlocking { repo.ensureSeeded() }
        ActivityScenario.launch<VoiceCaptureActivity>(captureIntent(CaptureTarget.NOTE)).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Ouvrir NeuroCompass").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Ouvrir NeuroCompass")[0].performClick()
        }
        assertEquals(Intent.ACTION_MAIN, shadowOf(app).nextStartedActivity.action)
    }
}
