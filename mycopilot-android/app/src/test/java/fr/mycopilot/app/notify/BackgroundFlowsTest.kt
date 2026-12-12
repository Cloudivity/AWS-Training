package fr.mycopilot.app.notify

import android.Manifest
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.FocusStatus
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.focus.FocusConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Parcours d'arrière-plan : Pomodoro persistant, rappels avec arbitrage, message flottant de repli. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackgroundFlowsTest {
    private lateinit var app: MyCopilotApp
    private val c get() = app.container

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // Pas d'heures silencieuses pendant le test, quel que soit l'horaire d'exécution.
        c.settings.update { it.copy(quietStartMin = 0, quietEndMin = 0, pauseUntil = 0, floatingEnabled = true) }
    }

    private fun <T> eventually(block: suspend () -> T?): T = runBlocking {
        withTimeout(10_000) {
            var v: T? = block()
            while (v == null) { delay(50); shadowOf(android.os.Looper.getMainLooper()).idle(); v = block() }
            v
        }
    }

    @Test
    fun pomodoroStartsPausesAndStopsWithoutLosingTheSession() {
        val config = FocusConfig(focusMin = 25, shortBreakMin = 5, longBreakMin = 20, cyclesBeforeLong = 4, totalCycles = 2, autoStartNext = false, vibrate = false, sound = false)
        c.focus.start("Réviser S3", "CLASSIQUE", config)
        eventually { c.focus.state.value?.takeIf { it.running } }
        assertTrue(c.focus.isFocusActive())
        c.focus.pause()
        assertFalse(c.focus.isFocusActive())
        c.focus.resume()
        assertTrue(c.focus.isFocusActive())
        c.focus.stop()
        val session = eventually { runBlocking { c.db.focus().observeRecent().first() }.firstOrNull { it.goal == "Réviser S3" && it.status != FocusStatus.EN_COURS } }
        assertEquals(FocusStatus.ABANDONNEE, session.status)
    }

    @Test
    fun taskReminderIsPostedWithActionsAndRespectsFocus() = runBlocking {
        val id = c.db.tasks().upsert(TaskEntity(title = "Appeler le garage", dueDate = Dates.todayEpoch(), dueTime = 23 * 60 + 59, firstStep = "Trouver le numéro"))
        c.reminders.fire(ReminderKind.TASK, id, deferred = false)
        val nm = app.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications
        assertTrue("une notification de rappel est affichée", posted.isNotEmpty())
        assertEquals(2, posted.last().actions.size) // « Fait » et « Plus tard »

        // Pendant un bloc de concentration, le rappel est différé une seule fois.
        val config = FocusConfig(25, 5, 20, 4, 1, false, false, false)
        c.focus.start("Bloc", "CLASSIQUE", config)
        eventually { c.focus.state.value?.takeIf { it.running } }
        c.reminders.fire(ReminderKind.TASK, id, deferred = false)
        val history = c.db.history().observeAutomatic().first()
        assertTrue(history.any { it.text.contains("différé") })
        c.focus.stop()
        c.db.tasks().get(id)!!.let { assertEquals(TaskStatus.A_FAIRE, it.status) }
    }

    @Test
    fun floatingMessageFallsBackToNotificationWithoutOverlayPermission() = runBlocking {
        val id = c.db.selfControl().upsertMessage(FloatingMessageEntity(text = "Parle calmement.", category = "Voix", timeMinutes = 10 * 60))
        c.reminders.fire(ReminderKind.FLOAT, id, deferred = false)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val nm = app.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(nm).allNotifications.any { it.channelId == Channels.FLOTTANTS })
        assertEquals(1, c.db.selfControl().message(id)!!.shownCount)
    }
}
