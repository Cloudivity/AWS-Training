package fr.mycopilot.app.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.widget.BrainDumpTileService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Tablette (rail latéral), image dans l'image et tuile des réglages rapides. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LayoutModesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container

    private fun start() = c.settings.update { it.copy(onboardingDone = true, lockSensitive = false) }

    @Test
    @Config(qualifiers = "w900dp-h600dp")
    fun wideScreenUsesANavigationRailAndStaysReadable() {
        start()
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            // Les cinq onglets sont présents, une seule fois (rail, pas de barre du bas en plus).
            listOf("Aujourd'hui", "Boîte", "Espaces", "Vidéos", "Revue").forEach { label ->
                assertEquals(label, 1, compose.onAllNodesWithText(label).fetchSemanticsNodes().count {
                    it.config.contains(SemanticsProperties.Role) || it.config.contains(SemanticsProperties.Selected)
                })
            }
            // Rail à gauche : « Revue », dernier onglet, est près du bord gauche (dans une barre du bas, il serait à droite).
            val revue = compose.onAllNodesWithText("Revue").fetchSemanticsNodes().first().boundsInRoot
            val density = app.resources.displayMetrics.density
            assertTrue("x=${revue.left / density}dp", revue.left / density < 120)
        }
    }

    @Test
    fun pictureInPictureShowsOnlyTheVideo() {
        start()
        shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val id = runBlocking { c.db.videos().upsert(VideoEntity(title = "Cours VPC", url = "https://example.com/vpc.mp4", durationSec = 600)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("player/$id")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Cours VPC").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodesWithContentDescription("Image dans l'image").fetchSemanticsNodes().isNotEmpty())
            c.pipMode.value = true
            compose.waitForIdle()
            assertTrue("ni titre ni onglets en image dans l'image", compose.onAllNodesWithText("Cours VPC").fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodesWithText("Vitesse").fetchSemanticsNodes().isEmpty())
            c.pipMode.value = false
            compose.waitForIdle()
            compose.onNodeWithText("Vitesse").assertIsDisplayed()
        }
    }

    @Test
    @Config(sdk = [33])
    fun quickSettingsTileOpensBrainDumpWithDictation() {
        val tile = Robolectric.buildService(BrainDumpTileService::class.java).create().get()
        tile.onClick()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity.ACTION_BRAINDUMP, started.action)
        assertEquals(MainActivity::class.java.name, started.component?.className)
    }
}
