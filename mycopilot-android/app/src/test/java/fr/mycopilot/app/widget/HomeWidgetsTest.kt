package fr.mycopilot.app.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.R
import fr.mycopilot.app.data.db.CaptureEntity
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.JournalEntity
import fr.mycopilot.app.data.db.JournalKind
import fr.mycopilot.app.data.db.LauncherKind
import fr.mycopilot.app.data.db.Recurrence
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskLauncherEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Widgets vide-tête, tâches du jour et moment soucis : contenu, boutons, cocher et annuler, confidentialité. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class HomeWidgetsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container
    private val manager get() = AppWidgetManager.getInstance(app)
    private val shadowManager get() = shadowOf(manager)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        c.settings.update { it.copy(onboardingDone = true, quietStartMin = 0, quietEndMin = 0, pauseUntil = 0) }
        shadowManager.setAlwaysRecreateViewsDuringUpdate(true)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Attend que le widget soit redessiné (le contenu est chargé hors du thread principal). */
    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            if (runCatching(check).getOrDefault(false)) return
            Thread.sleep(20)
        }
        throw AssertionError("Délai dépassé : $what")
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.shown(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
    private fun rows(id: Int) = shadowManager.getViewFor(id).findViewById<ViewGroup>(R.id.w_tasks_list)
    private fun rowTitles(id: Int) = rows(id).let { list -> (0 until list.childCount).map { list.getChildAt(it).text(R.id.w_row_title) } }
    private fun route(i: Intent?) = i?.getStringExtra(MainActivity.EXTRA_ROUTE)

    /** Widget élargi à 4 × 3 par l'utilisateur (sans options, le lanceur le pose en 2 × 2). */
    private fun widen(id: Int) {
        // D'abord le premier rendu (2 × 2), pour qu'il ne passe pas après l'élargissement.
        waitFor("premier rendu") { rows(id).childCount > 0 }
        manager.updateAppWidgetOptions(
            id,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 250)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 250)
            },
        )
        waitFor("widget élargi") {
            runBlocking { HomeWidgets.refreshAll(app) }
            shadowManager.getViewFor(id).let { it.shown(R.id.w_tasks_count) && it.text(R.id.w_tasks_count).isNotEmpty() }
        }
    }

    @Test
    fun tasksWidgetShowsTodayMasksPrivateTasksAndChecksOffWithUndo() {
        val today = Dates.todayEpoch()
        val ids = runBlocking {
            listOf(
                c.db.tasks().upsert(TaskEntity(title = "Rapport mensuel", priorityDay = today)),
                c.db.tasks().upsert(TaskEntity(title = "Arroser les plantes", dueDate = today, recurrence = Recurrence.QUOTIDIENNE)),
                c.db.tasks().upsert(TaskEntity(title = "Prise de sang", space = Space.SANTE, dueDate = today - 2)),
                c.db.tasks().upsert(TaskEntity(title = "Un jour peut-être")),
            )
        }
        val id = shadowManager.createWidget(TasksWidgetProvider::class.java, R.layout.widget_tasks)
        widen(id)
        waitFor("trois tâches du jour") { rowTitles(id).size == 3 }
        // La tâche santé est masquée ; la tâche sans date n'est pas « du jour ».
        assertEquals(listOf("Rapport mensuel", "Tâche privée (Santé)", "Arroser les plantes"), rowTitles(id))
        val view = shadowManager.getViewFor(id)
        assertEquals("3", view.text(R.id.w_tasks_count))
        assertEquals("Commencer : Rapport mensuel", rows(id).getChildAt(0).findViewById<View>(R.id.w_row_start).contentDescription)

        // Un appui sur la ligne ouvre la fiche ; « + » crée une tâche.
        rows(id).getChildAt(0).findViewById<View>(R.id.w_row_open).performClick()
        assertEquals("task/${ids[0]}", route(shadowOf(app).nextStartedActivity))
        view.findViewById<View>(R.id.w_tasks_add).performClick()
        assertEquals("task/0", route(shadowOf(app).nextStartedActivity))

        // ✓ coche sans ouvrir l'application ; la tâche récurrente crée l'occurrence suivante.
        rows(id).getChildAt(2).findViewById<View>(R.id.w_row_done).performClick()
        waitFor("tâche cochée") { runBlocking { c.db.tasks().get(ids[1])!!.status == TaskStatus.TERMINEE } && shadowManager.getViewFor(id).shown(R.id.w_tasks_undo) }
        assertTrue(shadowOf(app).nextStartedActivity == null)
        assertEquals("✓ Arroser les plantes", shadowManager.getViewFor(id).text(R.id.w_tasks_undo_text))
        assertEquals(listOf("Rapport mensuel", "Tâche privée (Santé)"), rowTitles(id))
        val next = runBlocking { c.db.tasks().openTasks().single { it.title == "Arroser les plantes" } }
        assertEquals(today + 1, next.dueDate)

        // « Annuler » : la tâche revient et l'occurrence de demain disparaît.
        shadowManager.getViewFor(id).findViewById<View>(R.id.w_tasks_undo_btn).performClick()
        waitFor("annulation") { runBlocking { c.db.tasks().get(ids[1])!!.status == TaskStatus.A_FAIRE } && !shadowManager.getViewFor(id).shown(R.id.w_tasks_undo) }
        runBlocking {
            assertNull(c.db.tasks().get(next.id))
            val h = c.db.history().observe("task", ids[1]).first().map { it.text }
            assertTrue(h.toString(), h.any { it.endsWith("(annulé depuis le widget)") })
        }
        waitFor("tâche revenue") { rowTitles(id).size == 3 }

        // Sans protection des espaces sensibles, le titre réel s'affiche.
        c.settings.update { it.copy(lockSensitive = false) }
        runBlocking { HomeWidgets.refreshAll(app) }
        waitFor("titre réel") { "Prise de sang" in rowTitles(id) }
    }

    @Test
    fun tasksWidgetIsCompactAtTwoByTwo() {
        val today = Dates.todayEpoch()
        val ids = runBlocking {
            listOf(
                c.db.tasks().upsert(TaskEntity(title = "Rapport mensuel", priorityDay = today)),
                c.db.tasks().upsert(TaskEntity(title = "Appeler la banque", dueDate = today - 1)),
                c.db.tasks().upsert(TaskEntity(title = "Arroser les plantes", dueDate = today)),
            )
        }
        // Posé sans options : 2 × 2, deux tâches, rond à cocher à gauche, pas de ▶ ni de compteur.
        val id = shadowManager.createWidget(TasksWidgetProvider::class.java, R.layout.widget_tasks)
        waitFor("deux tâches") { rowTitles(id).size == 2 }
        assertEquals(listOf("Rapport mensuel", "Appeler la banque"), rowTitles(id))
        val view = shadowManager.getViewFor(id)
        val row = rows(id).getChildAt(0)
        assertNull(row.findViewById<View?>(R.id.w_row_start))
        assertEquals("Terminer : Rapport mensuel", row.findViewById<View>(R.id.w_row_done).contentDescription)
        assertTrue(!view.shown(R.id.w_tasks_count) && !view.shown(R.id.w_tasks_fog))
        assertEquals("+1 · Tout voir", view.text(R.id.w_tasks_more))

        // Cocher depuis le petit widget : la tâche suivante prend la place.
        row.findViewById<View>(R.id.w_row_done).performClick()
        waitFor("tâche cochée") { runBlocking { c.db.tasks().get(ids[0])!!.status == TaskStatus.TERMINEE } && shadowManager.getViewFor(id).shown(R.id.w_tasks_undo) }
        // Avec le bandeau « Annuler », une seule ligne tient en 2 × 2.
        assertEquals(listOf("Appeler la banque"), rowTitles(id))
        assertEquals("+1 · Tout voir", shadowManager.getViewFor(id).text(R.id.w_tasks_more))

        // Élargi, le widget repasse en lignes complètes avec ▶.
        widen(id)
        waitFor("lignes complètes") { rows(id).childCount > 0 && rows(id).getChildAt(0).findViewById<View?>(R.id.w_row_start) != null }
        assertEquals(listOf("Appeler la banque", "Arroser les plantes"), rowTitles(id))
    }

    @Test
    fun startFromTheTasksWidgetRunsTheTimerAndOpensTheKit() {
        val taskId = runBlocking {
            c.db.tasks().upsert(TaskEntity(title = "Déclaration d'impôts", priorityDay = Dates.todayEpoch(), estimateMin = 20)).also {
                c.db.activation().upsertLauncher(TaskLauncherEntity(taskId = it, kind = LauncherKind.LIEN, target = "https://www.impots.gouv.fr"))
            }
        }
        val id = shadowManager.createWidget(TasksWidgetProvider::class.java, R.layout.widget_tasks)
        widen(id)
        waitFor("bouton ▶") { rows(id).childCount == 1 && rows(id).getChildAt(0).findViewById<View>(R.id.w_row_start) != null }
        assertEquals(listOf("Déclaration d'impôts"), rowTitles(id))
        rows(id).getChildAt(0).findViewById<View>(R.id.w_row_start).performClick()
        val start = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity.ACTION_START_TASK, start.action)
        ActivityScenario.launch<MainActivity>(start).use {
            waitFor("minuteur lancé") { c.focus.state.value?.taskId == taskId }
            assertEquals(20, c.focus.state.value!!.config.focusMin)
            assertEquals(TaskStatus.EN_COURS, runBlocking { c.db.tasks().get(taskId)!!.status })
            val kit = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, kit.action)
            assertEquals("https://www.impots.gouv.fr", kit.dataString)
            compose.waitUntil(5_000) { idle(); compose.onAllNodesWithText("Déclaration d'impôts").fetchSemanticsNodes().isNotEmpty() }
            c.focus.stop(); c.focus.dismissSummary()
        }
    }

    @Test
    fun brainDumpWidgetCountsWhatIsLeftAndHidesTheMicWhenItIsOff() {
        runBlocking {
            c.db.captures().upsert(CaptureEntity(text = "Appeler le garage", source = CaptureSource.VIDE_TETE))
            c.db.captures().upsert(CaptureEntity(text = "Acheter du pain", source = CaptureSource.VIDE_TETE))
            c.db.captures().upsert(CaptureEntity(text = "Déjà trié", source = CaptureSource.VIDE_TETE, processed = true))
        }
        val id = shadowManager.createWidget(BrainDumpWidgetProvider::class.java, R.layout.widget_braindump)
        waitFor("compteur") { shadowManager.getViewFor(id).text(R.id.w_bd_status) == "2 éléments à trier" }
        val view = shadowManager.getViewFor(id)
        assertEquals("Trier (2)", view.text(R.id.w_bd_sort))
        view.findViewById<View>(R.id.w_bd_voice).performClick()
        assertEquals("braindump?voice=true", route(shadowOf(app).nextStartedActivity))
        view.findViewById<View>(R.id.w_bd_sort).performClick()
        assertEquals("braindump?sort=true", route(shadowOf(app).nextStartedActivity))

        // Mode professionnel confidentiel : micro coupé, donc pas de bouton « Dicter ».
        c.settings.update { it.copy(confidentialPro = true) }
        runBlocking { HomeWidgets.refreshAll(app) }
        waitFor("micro masqué") { !shadowManager.getViewFor(id).shown(R.id.w_bd_voice) }
        assertTrue(shadowManager.getViewFor(id).shown(R.id.w_bd_write))
    }

    @Test
    fun worriesWidgetNeverShowsTheWorriesAndPosesOneWithoutUnlocking() {
        runBlocking {
            c.db.selfControl().upsertJournal(JournalEntity(kind = JournalKind.COACHING, context = BrainDump.SOUCI_CONTEXT, note = "Peur de rater l'examen"))
        }
        val id = shadowManager.createWidget(WorriesWidgetProvider::class.java, R.layout.widget_worries)
        waitFor("compteur") { shadowManager.getViewFor(id).text(R.id.w_wo_read) == "📖 Relire (1)" }
        val view = shadowManager.getViewFor(id)
        assertTrue(view.text(R.id.w_wo_status), view.text(R.id.w_wo_status).startsWith("1 souci en attente"))
        val all = listOf(R.id.w_wo_title, R.id.w_wo_status, R.id.w_wo_pose, R.id.w_wo_voice, R.id.w_wo_read).joinToString { view.text(it) }
        assertTrue("le texte du souci ne doit jamais apparaître : $all", "examen" !in all)
        view.findViewById<View>(R.id.w_wo_pose).performClick()
        val pose = shadowOf(app).nextStartedActivity
        assertEquals("worry/new", route(pose))

        // Écriture seule : le journal reste verrouillé, mais on peut poser un souci.
        assertTrue(c.settings.value.lockSensitive)
        ActivityScenario.launch<MainActivity>(pose).use {
            compose.waitUntil(5_000) { idle(); compose.onAllNodesWithText("Poser un souci").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodesWithText("Peur de rater l'examen").fetchSemanticsNodes().isEmpty())
            compose.onNode(hasSetTextAction() and hasText("Ce qui vous inquiète")).performTextInput("Le contrôle technique")
            compose.onNodeWithText("Poser").performClick()
            compose.waitUntil(5_000) { idle(); compose.onAllNodesWithText("C'est noté", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2, runBlocking { c.db.selfControl().pendingCount(BrainDump.SOUCI_CONTEXT) })
            waitFor("widget à jour") { shadowManager.getViewFor(id).text(R.id.w_wo_read) == "📖 Relire (2)" }
            compose.onNodeWithText("Terminé").performClick()
        }
    }

    @Test
    fun theSortButtonOpensTheBrainDumpDirectlyOnSorting() {
        runBlocking { c.db.captures().upsert(CaptureEntity(text = "Appeler le garage demain", source = CaptureSource.VIDE_TETE)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("braindump?sort=true")
            compose.waitUntil(5_000) { idle(); compose.onAllNodesWithText("Plus tard").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithText("Appeler le garage demain", substring = true).fetchSemanticsNodes().isNotEmpty().let(::assertTrue)
        }
    }
}
