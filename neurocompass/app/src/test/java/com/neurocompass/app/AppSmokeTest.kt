package com.neurocompass.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.data.AppDatabase
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.ReminderGateway
import com.neurocompass.app.data.UserProfile
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Application de test : base Room en mémoire (sans SQLCipher natif) et rappels factices. */
class TestApp : NeuroCompassApp() {
    override fun createContainer(): AppContainer = AppContainer(this, AppDatabase.inMemory(this), NoopReminders)
}

object NoopReminders : ReminderGateway {
    override fun scheduleEssential(block: PlanBlock) = Unit
    override fun cancelEssential(blockId: Long) = Unit
    override fun rescheduleDaily(profile: UserProfile) = Unit
    override fun cancelAll() = Unit
}

/**
 * Parcours complet de l'application dans Robolectric : chaque écran doit s'afficher sans erreur
 * et la boucle check-in → moteur → accueil doit fonctionner.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class, qualifiers = "w411dp-h2400dp-xxhdpi")
class AppSmokeTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String, substring: Boolean = false) {
        rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun node(text: String, substring: Boolean = false): SemanticsNodeInteraction {
        waitFor(text, substring)
        return rule.onAllNodesWithText(text, substring = substring)[0]
    }

    private fun click(text: String, substring: Boolean = false) {
        val n = node(text, substring)
        runCatching { n.performScrollTo() }
        n.performClick()
        rule.waitForIdle()
    }

    private fun back() {
        rule.onAllNodesWithContentDescription("Retour")[0].performClick()
        rule.waitForIdle()
    }

    @Test
    fun parcoursComplet() {
        // Accueil initial.
        waitFor("Bienvenue")
        click("Enregistrer localement mes données de bien-être", substring = true)
        click("Commencer")

        // Cockpit.
        waitFor("Mode du jour")
        waitFor("Prochaine action")
        waitFor("Progression douce")

        // Check-in avec fatigue 9/10 → Préservation (RA-01).
        click("Faire le check-in")
        waitFor("Envie d'agir")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Fatigue", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithContentDescription("Fatigue", substring = true)[0]
            .performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }
        click("Enregistrer")
        waitFor("Préservation")
        rule.onAllNodesWithContentDescription("Pourquoi ce mode ?")[0].performClick()
        waitFor("Fatigue déclarée à 9/10.", substring = true)
        click("Compris")

        // Agenda adaptatif.
        click("Agenda")
        waitFor("Réveil, hydratation, bref point sur l'état")
        waitFor("Replanifier sans sanction")

        // Projets → tâche → Aide-moi à commencer.
        click("Projets")
        click("DAT-G")
        click("Lire 60 pages de DAT-G")
        waitFor("Version 2 minutes")
        click("Encore plus petit")
        waitFor("Ouvrir le fichier DAT-G")
        click("Je commence")
        click("J'ai fait l'étape")
        click("Enregistrer")
        waitFor("C'est enregistré.")
        click("Retour à l'accueil")
        waitFor("Mode du jour")

        // Habitudes.
        click("Habitudes")
        click("Une petite activité signifiante")
        waitFor("PRÉCAUTIONS")
        // (Les boîtes de dialogue avec champ texte ne sont pas testées ici : sous Robolectric,
        // le curseur clignotant empêche Compose d'atteindre l'état « inactif ».)
        waitFor("Essayer (version minimale)")
        click("Pas pour moi")
        waitFor("Statut actuel : Pas pour moi")
        back()

        // Écrans secondaires.
        click("Plus")
        click("Bilan")
        waitFor("Activités")
        back()
        click("Santé et vie personnelle")
        waitFor("Noter un moment", substring = true)
        back()
        click("Coach")
        click("Nuit difficile")
        waitFor("Je te propose le mode Préservation", substring = true)
        back()
        click("Confidentialité")
        waitFor("OÙ SONT MES DONNÉES ?")
        click("Journal des recommandations")
        waitFor("Règle(s)", substring = true)
        back()
        back()
        click("Réglages")
        waitFor("Organisation de la semaine")
        back()
        click("Pause et aide")
        waitFor("3114", substring = true)
        click("Activer la pause")
        waitFor("La pause est active.")
        back()

        // La pause se reflète sur l'accueil.
        click("Aujourd'hui")
        waitFor("Reprendre")
    }
}
