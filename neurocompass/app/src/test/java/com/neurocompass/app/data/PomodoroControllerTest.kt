package com.neurocompass.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.TestApp
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.core.TaskStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private class FakeClock(var now: Long = 1_800_000_000_000L) : AppClock() {
    override fun nowMillis() = now
    override fun today() = 20_000L
    override fun nowMinutes() = 10 * 60
}

private class RecordingAlarms : PomodoroAlarmGateway {
    var scheduled: Long? = null
    var finished = mutableListOf<String>()
    override fun schedule(endsAt: Long) { scheduled = endsAt }
    override fun cancel() { scheduled = null }
    override fun showRunning(phase: PomodoroPhase, endsAt: Long, taskTitle: String?) = Unit
    override fun clearRunning() = Unit
    override fun notifyFinished(title: String, text: String, silent: Boolean, vibrate: Boolean) { finished += title }
    val published = mutableListOf<PomodoroState>()
    override fun onStateChanged(state: PomodoroState, taskTitle: String?) { published += state }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class PomodoroControllerTest {

    private lateinit var db: AppDatabase
    private val clock = FakeClock()
    private val alarms = RecordingAlarms()
    private lateinit var c: PomodoroController

    @Before
    fun setUp() {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        c = PomodoroController(db.dao(), clock, alarms)
        runBlocking { db.dao().upsertProfile(UserProfile()) }
    }

    @After
    fun tearDown() = db.close()

    private fun minutes(m: Int) { clock.now += m * 60_000L }

    @Test
    fun cycleCompletAvecPauseLongue() = runBlocking {
        c.updateSettings { it.copy(focusMinutes = 10, shortBreakMinutes = 2, longBreakMinutes = 7, sessionsBeforeLongBreak = 2, autoStartBreaks = true, autoStartFocus = false) }
        c.start()
        var s = c.current()
        assertTrue(s.running)
        assertEquals(clock.now + 10 * 60_000L, s.endsAt)
        assertEquals(s.endsAt, alarms.scheduled)
        assertEquals("concentration protège des rappels", s.endsAt, db.dao().getProfile()!!.focusUntil)

        minutes(10)
        assertTrue(c.onPhaseFinished())
        assertFalse("idempotent", c.onPhaseFinished())
        s = c.current()
        assertEquals(PomodoroPhase.SHORT_BREAK, s.phase)
        assertTrue("pause enchaînée automatiquement", s.running)
        assertEquals(1, s.completedInCycle)
        assertNull(db.dao().getProfile()!!.focusUntil)

        minutes(2); c.onPhaseFinished()
        s = c.current()
        assertEquals(PomodoroPhase.FOCUS, s.phase)
        assertFalse("la session suivante attend l'utilisateur", s.running)

        c.start(); minutes(10); c.onPhaseFinished()
        s = c.current()
        assertEquals(PomodoroPhase.LONG_BREAK, s.phase)
        assertEquals(7 * 60_000L, s.endsAt!! - clock.now)

        minutes(7); c.onPhaseFinished()
        s = c.current()
        assertEquals(PomodoroPhase.FOCUS, s.phase)
        assertEquals("cycle recommencé", 0, s.completedInCycle)

        val sessions = db.dao().allFocusSessions()
        assertEquals(2, sessions.count { it.phase == PomodoroPhase.FOCUS && it.completed })
        assertEquals(4, alarms.finished.size)
    }

    @Test
    fun pauseEtReprisePreserventLeTempsRestant() = runBlocking {
        c.updateSettings { it.copy(focusMinutes = 25) }
        c.start()
        minutes(10)
        c.pause()
        var s = c.current()
        assertFalse(s.running)
        assertEquals(15 * 60_000L, s.pausedRemainingMs)
        assertNull(alarms.scheduled)
        minutes(60) // le temps de pause ne compte pas
        c.start()
        s = c.current()
        assertEquals(clock.now + 15 * 60_000L, s.endsAt)
        assertEquals("même session reprise", 1, db.dao().allFocusSessions().size)
    }

    @Test
    fun arretSansSanctionEnregistreUneSessionInterrompue() = runBlocking {
        val taskId = db.dao().insertTask(Task(title = "Synthèse DAT-G", createdAt = 1))
        c.startFocusFor(taskId)
        assertEquals(TaskStatus.EN_COURS, db.dao().getTask(taskId)!!.status)
        minutes(4)
        c.stop()
        val s = c.current()
        assertFalse(s.running)
        assertEquals(PomodoroPhase.FOCUS, s.phase)
        assertEquals(0, s.completedInCycle)
        val session = db.dao().allFocusSessions().single()
        assertFalse(session.completed)
        assertEquals(240, session.actualSeconds)
        assertEquals(taskId, session.taskId)
        assertTrue(db.dao().taskFocusStats().isEmpty())
    }

    @Test
    fun finEchueApresRedemarrageSansEnchainement() = runBlocking {
        c.updateSettings { it.copy(focusMinutes = 5, autoStartBreaks = true) }
        c.start()
        minutes(30) // téléphone éteint pendant la fin
        c.reconcile()
        val s = c.current()
        assertEquals(PomodoroPhase.SHORT_BREAK, s.phase)
        assertFalse("pas d'enchaînement sur une fin ancienne", s.running)
        assertEquals(1, db.dao().allFocusSessions().count { it.completed })
    }

    @Test
    fun reglagesBornesEtSansEffetSurLaPhaseEnCours() = runBlocking {
        c.start()
        val endsAt = c.current().endsAt
        c.updateSettings { it.copy(focusMinutes = 500, shortBreakMinutes = 0) }
        val s = c.current()
        assertEquals(90, s.focusMinutes)
        assertEquals(1, s.shortBreakMinutes)
        assertEquals(endsAt, s.endsAt)
        assertNotNull(s.currentSessionId)
    }

    @Test
    fun boutonUniqueDuWidgetEtPublicationDeLEtat() = runBlocking {
        c.toggle()
        assertTrue(c.current().running)
        assertTrue("le widget reçoit l'état lancé", alarms.published.last().running)
        minutes(5)
        c.toggle()
        assertEquals(20 * 60_000L, c.current().pausedRemainingMs)
        assertEquals(20 * 60_000L, alarms.published.last().pausedRemainingMs)
        c.toggle()
        assertTrue(c.current().running)
        assertEquals("même session reprise", 1, db.dao().allFocusSessions().size)
        minutes(20)
        c.onPhaseFinished()
        assertEquals(PomodoroPhase.SHORT_BREAK, alarms.published.last().phase)
    }
}
