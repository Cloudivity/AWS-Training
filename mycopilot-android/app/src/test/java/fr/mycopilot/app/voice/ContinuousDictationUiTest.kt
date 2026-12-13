package fr.mycopilot.app.voice

import android.Manifest
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.CaptureSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSpeechRecognizer

/** Vide-tête : dictée continue sans fenêtre, phrase après phrase, jusqu'à « c'est tout ». */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ContinuousDictationUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun results(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    private fun shadowRecognizer(): ShadowSpeechRecognizer = Shadow.extract(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    private fun waitText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun sentencesAreAddedWhileListeningUntilStopPhrase() {
        val app = ApplicationProvider.getApplicationContext<MyCopilotApp>()
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false, confidentialPro = false, voiceEnabled = true) }
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)

        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("braindump")
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Dicter le vide-tête").performClick()
            waitText("J'écoute")

            val intent = shadowRecognizer().lastRecognizerIntent
            assertEquals("fr-FR", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))

            shadowRecognizer().triggerOnPartialResults(results("appeler le gar"))
            waitText("appeler le gar")
            shadowRecognizer().triggerOnResults(results("appeler le garage demain"))
            waitText("Appeler le garage demain")
            // Toujours à l'écoute : la phrase suivante arrive sans rouvrir de fenêtre.
            compose.onAllNodesWithText("J'écoute", substring = true).fetchSemanticsNodes().isNotEmpty().let(::assertTrue)
            shadowRecognizer().triggerOnResults(results("acheter du pain c'est tout"))
            waitText("dictée terminée")
            assertTrue(compose.onAllNodesWithText("J'écoute", substring = true).fetchSemanticsNodes().isEmpty())

            val texts = runBlocking { c.db.captures().observePending(CaptureSource.VIDE_TETE).first().map { it.text } }
            assertEquals(listOf("Appeler le garage demain", "Acheter du pain"), texts)
        }
    }

    @Test
    fun confidentialModeNeverOpensTheMicrophone() {
        val app = ApplicationProvider.getApplicationContext<MyCopilotApp>()
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false, confidentialPro = true) }
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        ShadowSpeechRecognizer.reset()
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("braindump")
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Dicter le vide-tête").performClick()
            compose.waitForIdle()
            assertTrue(compose.onAllNodesWithText("J'écoute", substring = true).fetchSemanticsNodes().isEmpty())
            assertEquals(null, ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        }
    }
}
