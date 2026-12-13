package fr.mycopilot.app.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Poids et analyses de sang : saisie d'une pesée, analyse définie par l'utilisateur, prise de sang et comparaison à l'intervalle. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HealthTrackingFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container

    @Before
    fun setUp() {
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false, quietStartMin = 0, quietEndMin = 0, pauseUntil = 0) }
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) { idleMain(); compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    private fun input(label: String) = compose.onNode(hasSetTextAction() and hasText(label))
    private fun button(label: String) = compose.onNode(hasClickAction() and hasText(label))

    @Test
    fun weighInIsSavedWithAPlausibilityCheck() {
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("weight")
            waitText("Nouvelle pesée")
            waitText("Aucune pesée pour l'instant", substring = true)

            input("Poids (kg)").performTextInput("724")
            waitText("Saisissez un poids en kilos", substring = true)
            button("Enregistrer").performScrollTo().assertIsNotEnabled()

            input("Poids (kg)").performTextReplacement("72,4")
            button("Enregistrer").performScrollTo().assertIsEnabled().performClick()
            waitText("Historique")
            waitText("72,4 kg")
            val saved = runBlocking { c.db.measures().weights() }.single()
            assertEquals(72.4, saved.kg, 0.0)
            assertEquals(Dates.todayEpoch(), saved.day)
            // Pas assez d'historique pour un écart sur 30 jours : on le dit, sans chiffre inventé.
            waitText("historique trop court")
        }
    }

    @Test
    fun userDefinedAnalysisThenBloodDrawShowsPositionAgainstTheRange() {
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("labs")
            waitText("Mes analyses")

            // Une analyse définie par l'utilisateur : nom, unité, intervalle de son compte rendu.
            button("Ajouter une analyse").performScrollTo().performClick()
            waitText("Nouvelle analyse")
            input("Nom (ex. Ferritine)").performTextInput("Ferritine")
            input("Unité (ex. µg/L)").performTextInput("µg/L")
            input("Min").performTextInput("200")
            input("Max").performTextInput("20")
            waitText("Le minimum doit être inférieur ou égal au maximum.")
            button("Enregistrer").assertIsNotEnabled()
            input("Min").performTextReplacement("20")
            input("Max").performTextReplacement("200")
            button("Enregistrer").assertIsEnabled().performClick()
            waitText("Aucun résultat")

            // Une analyse courante, cochée dans la liste.
            button("Analyses courantes…").performScrollTo().performClick()
            waitText("Cochez celles", substring = true)
            button("TSH").performScrollTo().performClick()
            button("Ajouter (1)").performClick()
            waitText("TSH")

            // Prise de sang : une valeur sous l'intervalle, l'autre laissée vide.
            button("Nouvelle prise de sang").performScrollTo().performClick()
            waitText("Date du prélèvement", substring = true)
            waitText("Intervalle : 20 – 200 µg/L")
            input("Ferritine").performTextInput("15")
            waitText("En dessous de l'intervalle")
            button("Enregistrer (1)").performScrollTo().performClick()

            waitText("1 hors intervalle", substring = true)
            val results = runBlocking { c.db.measures().observeResults().first() }
            assertEquals(1, results.size)
            assertEquals(15.0, results.single().result.value, 0.0)
            assertEquals(20.0, results.single().result.refLow!!, 0.0)

            // Détail de l'analyse : dernier résultat, intervalle, courbe et liste.
            compose.onAllNodesWithText("Ferritine").onFirst().performScrollTo().performClick()
            waitText("Dernier résultat")
            waitText("15 µg/L")
            compose.onNodeWithText("Bande grise", substring = true).performScrollTo()
        }
    }
}
