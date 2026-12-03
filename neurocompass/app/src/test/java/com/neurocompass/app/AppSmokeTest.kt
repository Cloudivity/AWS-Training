package com.neurocompass.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.data.AppDatabase
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.core.SupplementSchedule
import com.neurocompass.app.data.SupplementAlarmGateway
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.PomodoroAlarmGateway
import com.neurocompass.app.data.ReminderGateway
import com.neurocompass.app.data.UserProfile
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Application de test : base Room en mémoire (sans SQLCipher natif) et rappels factices. */
class TestApp : NeuroCompassApp() {
    override fun createContainer(): AppContainer =
        AppContainer(this, AppDatabase.inMemory(this), NoopReminders, NoopPomodoroAlarms, NoopSupplementAlarms)
}

object NoopSupplementAlarms : SupplementAlarmGateway {
    override fun scheduleNext(atMillis: Long?) = Unit
    override fun scheduleSnooze(slot: SupplementSchedule.Slot, atMillis: Long) = Unit
    override fun notifyDose(slot: SupplementSchedule.Slot, title: String, text: String, silent: Boolean) = Unit
    override fun cancelDose(slot: SupplementSchedule.Slot) = Unit
}

object NoopPomodoroAlarms : PomodoroAlarmGateway {
    override fun schedule(endsAt: Long) = Unit
    override fun cancel() = Unit
    override fun showRunning(phase: PomodoroPhase, endsAt: Long, taskTitle: String?) = Unit
    override fun clearRunning() = Unit
    override fun notifyFinished(title: String, text: String, silent: Boolean, vibrate: Boolean) = Unit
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
        rule.waitUntil(30_000) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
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
        org.robolectric.Shadows.shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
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

        // Rituel du matin (heure fictive de Robolectric : la carte peut ne pas être proposée, on passe par « Plus »).
        click("Plus")
        click("Démarrer ma journée")
        waitFor("Étape 1 sur", substring = true)
        click("Continuer")
        waitFor("Ce qui compte aujourd'hui")
        click("Continuer")
        waitFor("Mode du jour :", substring = true)
        click("Plus tard, terminer le rituel")

        // Vide-tête : déposer puis transformer en tâche.
        click("Vider ma tête")
        waitFor("Pose ici tout ce qui t'occupe l'esprit", substring = true)
        // Dictée : le micro est présent ; sans service vocal (Robolectric), un message clair s'affiche.
        org.robolectric.Shadows.shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        rule.onAllNodesWithContentDescription("Dicter")[0].performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("J'écoute…").fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Aucune reconnaissance vocale", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodesWithText("J'écoute…").fetchSemanticsNodes().isNotEmpty()) click("Annuler") else click("OK")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Penser à appeler le plombier")
        click("Pro")
        click("Déposer")
        waitFor("Penser à appeler le plombier")
        waitFor("Veux-tu transformer ces pensées en tâches maintenant ?")
        click("Oui, trier maintenant")
        // Matrice d'Eisenhower : important et urgent → à faire aujourd'hui.
        waitFor("Matrice d'Eisenhower (facultatif)")
        rule.onAllNodesWithText("Oui")[0].performClick()
        rule.onAllNodesWithText("Oui")[1].performClick()
        waitFor("Urgent et important")
        click("En faire une tâche pour aujourd'hui")
        waitFor("Toute première étape")
        waitFor("Ajouter à mes priorités du jour (3 maximum)")
        click("Créer la tâche")
        waitFor("Tri terminé.")
        click("Voir mes tâches")
        waitFor("Appeler le plombier")
        waitFor("à faire", substring = true)
        click("Matrice")
        waitFor("• Appeler le plombier")
        waitFor("Non classées", substring = true)
        click("Mes tâches")
        click("Aujourd'hui")

        // Gestion de tâches : ajout rapide, fiche détaillée.
        click("Tâches")
        waitFor("Ajouter une tâche…")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Dicter").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Préparer la réunion Citrix")
        rule.onAllNodesWithContentDescription("Ajouter")[0].performClick()
        click("Préparer la réunion Citrix")
        waitFor("Intitulé")
        click("Haute")
        click("Chaque semaine")
        click("Enregistrer")
        waitFor("importance haute", substring = true)
        waitFor("chaque semaine", substring = true)

        // Projets → tâche → Aide-moi à commencer.
        click("Projets")
        click("DAT-G")
        rule.onAllNodesWithContentDescription("Actions sur Lire 60 pages de DAT-G")[0].performClick()
        click("Aide-moi à commencer")
        waitFor("Version 2 minutes")
        click("Encore plus petit")
        waitFor("Ouvrir le fichier DAT-G")
        click("Je commence")
        click("J'ai fait l'étape")
        click("Enregistrer")
        waitFor("C'est enregistré.")
        click("Retour à l'accueil")
        waitFor("Mode du jour")

        // Pomodoro avec durées réglables.
        click("Focus")
        waitFor("Démarrer · 25 min")
        click("Court 15/3")
        waitFor("Démarrer · 15 min")
        click("Démarrer · 15 min")
        waitFor("Pause")
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("en cours", substring = true).fetchSemanticsNodes().isNotEmpty() }
        click("Pause")
        waitFor("Reprendre")
        click("Arrêter")
        waitFor("Démarrer · 15 min")

        // Habitudes (depuis « Plus »).
        click("Plus")
        click("Habitudes")
        click("Une petite activité signifiante")
        waitFor("PRÉCAUTIONS")
        // (Les boîtes de dialogue avec champ texte ne sont pas testées ici : sous Robolectric,
        // le curseur clignotant empêche Compose d'atteindre l'état « inactif ».)
        waitFor("Essayer (version minimale)")
        click("Pas pour moi")
        waitFor("Statut actuel : Pas pour moi")
        back()
        back()

        // Écrans secondaires.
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
        // Compléments : définir un complément et confirmer la prise.
        click("Compléments")
        waitFor("Rappel de prise uniquement", substring = true)
        click("Ajouter un complément")
        waitFor("Heures de prise")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Magnésium")
        click("Matin 08:00")
        click("Enregistrer")
        waitFor("Magnésium")
        waitFor("08:00 · tous les jours · rappel activé")
        click("Pris")
        waitFor("Annuler la réponse")
        back()

        click("Sauvegarde et restauration")
        waitFor("Dernière sauvegarde : jamais")
        waitFor("Choisir un fichier de sauvegarde")
        back()
        click("Journal des erreurs")
        waitFor("Exporter")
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
