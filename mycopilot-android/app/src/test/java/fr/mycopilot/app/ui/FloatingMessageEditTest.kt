package fr.mycopilot.app.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.FloatingSchedule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Message flottant : fréquence en minutes propre à une plage, et plage « journée entière » hors heures silencieuses. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class FloatingMessageEditTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container

    @Before
    fun setUp() {
        c.settings.update { it.copy(onboardingDone = true, quietStartMin = 21 * 60 + 30, quietEndMin = 7 * 60, pauseUntil = 0) }
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) { idleMain(); compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    private fun allDayChip() = compose.onNode(hasClickAction() and hasText("Journée entière"))
    private fun frequency() = compose.onNode(hasSetTextAction() and hasText("Toutes les"))

    @Test
    fun rangeFrequencyInMinutesAndWholeDay() {
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("floatingMessage/0")
            waitText("Nouveau message")
            compose.onNode(hasSetTextAction() and hasText("Texte court (80 caractères max)")).performTextInput("Respire.")

            // Une plage de 10 h à 13 h, répétée : la fréquence se saisit en minutes.
            compose.onNodeWithText(" Plage").performScrollTo().performClick()
            waitText("De : 10 h")
            compose.onNodeWithText("Répéter").performScrollTo().performClick()
            frequency().performScrollTo().performTextReplacement("3")
            waitText("Entre 5 et 720 minutes")
            compose.onNodeWithText("Enregistrer").performScrollTo().assertIsNotEnabled()
            frequency().performTextReplacement("20")
            waitText("10 passages dans la plage") // 10 h, 10 h 20… 13 h
            compose.onNodeWithText("Enregistrer").assertIsEnabled()

            // Journée entière : de la fin à la reprise des heures silencieuses ; décocher rend les heures choisies.
            allDayChip().performScrollTo().performClick()
            waitText("De 7 h à 21 h 30, en dehors des heures silencieuses.")
            waitText("44 passages dans la journée") // toutes les 20 min de 7 h à 21 h 20
            assertTrue(compose.onAllNodesWithText("De : 10 h").fetchSemanticsNodes().isEmpty())
            waitText("Jusqu'à 44 passages par jour", substring = true)
            allDayChip().performScrollTo().performClick()
            waitText("De : 10 h")
            allDayChip().performScrollTo().performClick()
            waitText("De 7 h à 21 h 30, en dehors des heures silencieuses.")

            compose.onNodeWithText("Enregistrer").performScrollTo().performClick()
            val saved = run {
                var m: fr.mycopilot.app.data.db.FloatingMessageEntity? = null
                compose.waitUntil(5_000) { idleMain(); m = runBlocking { c.db.selfControl().messages().firstOrNull { it.text == "Respire." } }; m != null }
                m!!
            }
            assertEquals("J/20;600", saved.windows)
            assertEquals(20, saved.intervalMin)
            assertEquals(
                "En semaine · journée entière toutes les 20 min, 10 h",
                FloatingSchedule.describe(FloatingSchedule.parseDays(saved.days), FloatingSchedule.parseWindows(saved.windows), saved.intervalMin),
            )
            // Le prochain passage tombe hors des heures silencieuses.
            val next = c.reminders.nextFloatingAt(saved, System.currentTimeMillis())!!
            assertTrue(Dates.formatClock(next), !c.settings.value.inQuietHours(Dates.minutesOfDay(next)))
        }
    }
}
