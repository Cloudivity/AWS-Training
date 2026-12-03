package com.neurocompass.app.widget

import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.R
import com.neurocompass.app.TestApp
import com.neurocompass.app.core.Pomodoro
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.notifications.PomodoroReceiver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class PomodoroWidgetModelTest {
    @Test
    fun `contenu du widget selon l'etat`() {
        val idle = Pomodoro.widgetModel(PomodoroState(focusMinutes = 25), now = 0)
        assertEquals("Prêt · concentration · 1/4", idle.headline)
        assertEquals("25:00", idle.time)
        assertEquals("▶ Démarrer", idle.primaryLabel)
        assertFalse(idle.showStop)

        val running = Pomodoro.widgetModel(PomodoroState(running = true, endsAt = 600_000, completedInCycle = 1), now = 0)
        assertEquals("Concentration · 2/4", running.headline)
        assertEquals("⏸ Pause", running.primaryLabel)
        assertTrue(running.showStop)
        assertEquals(600_000L, running.remainingMs)

        val paused = Pomodoro.widgetModel(PomodoroState(phase = PomodoroPhase.SHORT_BREAK, pausedRemainingMs = 65_000), now = 0)
        assertEquals("Pause courte en pause", paused.headline)
        assertEquals("1:05", paused.time)
        assertEquals("▶ Reprendre", paused.primaryLabel)
        assertTrue(paused.showStop)
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class PomodoroWidgetTest {

    private val app: TestApp get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun inflate(state: PomodoroState, task: String?): View =
        PomodoroWidget.render(app, state, task).apply(app, FrameLayout(app))

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Condition non atteinte" }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test
    fun affichageSelonLEtat() {
        val idle = inflate(PomodoroState(), null)
        assertEquals("25:00", idle.findViewById<TextView>(R.id.pomo_time).text.toString())
        assertEquals("Session libre", idle.findViewById<TextView>(R.id.pomo_task).text.toString())
        assertEquals(View.GONE, idle.findViewById<View>(R.id.pomo_stop).visibility)
        assertEquals(View.GONE, idle.findViewById<View>(R.id.pomo_chrono).visibility)

        val running = inflate(PomodoroState(running = true, endsAt = System.currentTimeMillis() + 120_000), "Synthèse DAT-G")
        assertEquals(View.VISIBLE, running.findViewById<View>(R.id.pomo_chrono).visibility)
        assertEquals(View.GONE, running.findViewById<View>(R.id.pomo_time).visibility)
        assertEquals("⏸ Pause", running.findViewById<TextView>(R.id.pomo_toggle).text.toString())
        assertEquals("Tâche : Synthèse DAT-G", running.findViewById<TextView>(R.id.pomo_task).text.toString())
        assertEquals(View.VISIBLE, running.findViewById<View>(R.id.pomo_stop).visibility)
    }

    @Test
    fun lesBoutonsDuWidgetPilotentLeMinuteur() {
        // Bouton « Démarrer » du widget → diffusion vers le récepteur → minuteur lancé.
        inflate(runBlocking { repo.pomodoro.current() }, null).findViewById<View>(R.id.pomo_toggle).performClick()
        val sent = shadowOf(app).broadcastIntents.last()
        assertEquals(PomodoroReceiver.ACTION_TOGGLE, sent.action)
        assertEquals(PomodoroReceiver::class.java.name, sent.component?.className)
        // Robolectric n'achemine pas seul vers le récepteur du manifeste : on lui remet l'intention reçue.
        PomodoroReceiver().onReceive(app, sent)
        waitFor { runBlocking { repo.pomodoro.current().running } }

        // Même bouton → pause ; puis « Arrêter ».
        PomodoroReceiver().onReceive(app, Intent(app, PomodoroReceiver::class.java).setAction(PomodoroReceiver.ACTION_TOGGLE))
        waitFor { runBlocking { repo.pomodoro.current().pausedRemainingMs != null } }
        inflate(runBlocking { repo.pomodoro.current() }, null).findViewById<View>(R.id.pomo_stop).performClick()
        val stop = shadowOf(app).broadcastIntents.last()
        assertEquals(PomodoroReceiver.ACTION_STOP, stop.action)
        PomodoroReceiver().onReceive(app, stop)
        waitFor { runBlocking { repo.pomodoro.current().let { !it.running && it.pausedRemainingMs == null } } }
    }
}

class PomodoroMiniModelTest {
    @Test
    fun `icone ronde - 25 au repos, compte a rebours en cours`() {
        val idle = Pomodoro.miniWidgetModel(PomodoroState(), now = 0)
        assertEquals("25", idle.label)
        assertEquals("min", idle.caption)
        assertFalse(idle.running)
        assertTrue(idle.description.contains("25 minutes"))

        assertEquals("15", Pomodoro.miniWidgetModel(PomodoroState(focusMinutes = 15), now = 0).label)

        val running = Pomodoro.miniWidgetModel(PomodoroState(running = true, endsAt = 754_000), now = 0)
        assertTrue(running.running)
        assertEquals("12:34", running.label)
        assertEquals("focus", running.caption)

        val paused = Pomodoro.miniWidgetModel(PomodoroState(pausedRemainingMs = 300_000), now = 0)
        assertTrue(paused.paused)
        assertEquals("5:00", paused.label)
        assertEquals("en pause", paused.caption)

        val breakIdle = Pomodoro.miniWidgetModel(PomodoroState(phase = PomodoroPhase.SHORT_BREAK), now = 0)
        assertEquals("5", breakIdle.label)
        assertEquals("pause", breakIdle.caption)
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class PomodoroMiniWidgetTest {

    private val app: TestApp get() = ApplicationProvider.getApplicationContext()
    private val repo get() = app.container.repository

    private fun inflate(state: PomodoroState): View = PomodoroMiniWidget.render(app, state).apply(app, FrameLayout(app))

    @Test
    fun iconeRondeAffichage() {
        val idle = inflate(PomodoroState())
        assertEquals("25", idle.findViewById<TextView>(R.id.mini_label).text.toString())
        assertEquals(View.GONE, idle.findViewById<View>(R.id.mini_chrono).visibility)
        assertTrue(idle.findViewById<View>(R.id.mini_root).contentDescription.contains("25 minutes"))

        val running = inflate(PomodoroState(running = true, endsAt = System.currentTimeMillis() + 120_000))
        assertEquals(View.VISIBLE, running.findViewById<View>(R.id.mini_chrono).visibility)
        assertEquals(View.GONE, running.findViewById<View>(R.id.mini_label).visibility)
        assertEquals("focus", running.findViewById<TextView>(R.id.mini_caption).text.toString())
    }

    @Test
    fun unAppuiDemarrePuisMetEnPause() {
        inflate(runBlocking { repo.pomodoro.current() }).findViewById<View>(R.id.mini_root).performClick()
        val sent = shadowOf(app).broadcastIntents.last()
        assertEquals(PomodoroReceiver.ACTION_TOGGLE, sent.action)
        PomodoroReceiver().onReceive(app, sent)
        waitFor { runBlocking { repo.pomodoro.current().running } }
        assertEquals("session de 25 min", 25, runBlocking { repo.pomodoro.current() }.focusMinutes)

        inflate(runBlocking { repo.pomodoro.current() }).findViewById<View>(R.id.mini_root).performClick()
        PomodoroReceiver().onReceive(app, shadowOf(app).broadcastIntents.last())
        waitFor { runBlocking { repo.pomodoro.current().pausedRemainingMs != null } }
    }

    @Test
    fun lesDeuxTypesDeWidgetsSontMisAJourEnsemble() {
        val manager = shadowOf(android.appwidget.AppWidgetManager.getInstance(app))
        val big = manager.createWidget(PomodoroWidget::class.java, R.layout.widget_pomodoro)
        val mini = manager.createWidget(PomodoroMiniWidget::class.java, R.layout.widget_pomodoro_mini)
        // Laisser se terminer la mise à jour initiale (asynchrone) lancée par l'ajout des widgets.
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        PomodoroWidget.updateAll(app, PomodoroState(focusMinutes = 30), null)
        assertEquals("30", manager.getViewFor(mini).findViewById<TextView>(R.id.mini_label).text.toString())
        assertEquals("30:00", manager.getViewFor(big).findViewById<TextView>(R.id.pomo_time).text.toString())
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Condition non atteinte" }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }
}
