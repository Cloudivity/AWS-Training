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

    @Test
    fun floatingMessageDisplayModes() = runBlocking {
        val nm = app.getSystemService(NotificationManager::class.java)
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        // Bannière seule : pas de notification quand la superposition est possible
        val banner = c.db.selfControl().upsertMessage(FloatingMessageEntity(text = "Une chose à la fois.", category = "Concentration", windows = "600"))
        val r1 = c.reminders.showFloating(banner, "Une chose à la fois.", display = fr.mycopilot.app.data.db.FloatDisplay.BANNIERE)
        assertTrue(r1.banner); assertFalse(r1.notification)
        fr.mycopilot.app.notify.FloatingOverlay.dismiss(app)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        // Bannière + notification : les deux, et la notification propose « Plus tard » et « STOP »
        val both = c.db.selfControl().upsertMessage(FloatingMessageEntity(text = "Parle calmement.", category = "Voix", windows = "600"))
        val r2 = c.reminders.showFloating(both, "Parle calmement.", display = fr.mycopilot.app.data.db.FloatDisplay.BANNIERE_NOTIFICATION, title = "Voix")
        assertTrue(r2.banner); assertTrue(r2.notification)
        val posted = shadowOf(nm).activeNotifications.first { it.id == 8000 + both.toInt() }
        assertEquals(listOf("Plus tard", "STOP"), posted.notification.actions.map { it.title.toString() })
        fr.mycopilot.app.notify.FloatingOverlay.dismiss(app)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        // Notification seule
        val notif = c.db.selfControl().upsertMessage(FloatingMessageEntity(text = "Écoute.", category = "Écoute", windows = "600"))
        val r3 = c.reminders.showFloating(notif, "Écoute.", display = fr.mycopilot.app.data.db.FloatDisplay.NOTIFICATION)
        assertFalse(r3.banner); assertTrue(r3.notification)
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
    }

    @Test
    fun floatingMessageWithContextIsSkippedOnOtherDays() = runBlocking {
        val today = Dates.today()
        val other = fr.mycopilot.app.data.db.DayContext.entries.first { it != fr.mycopilot.app.domain.DayDefaults.contextFor(today, c.settings.value.week) }
        val id = c.db.selfControl().upsertMessage(FloatingMessageEntity(text = "Écoute.", category = "Écoute", windows = "600", contextFilter = other.name, display = fr.mycopilot.app.data.db.FloatDisplay.NOTIFICATION))
        c.reminders.fire(ReminderKind.FLOAT, id, deferred = false)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val nm = app.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(nm).activeNotifications.none { it.id == 8000 + id.toInt() })
        assertEquals(0, c.db.selfControl().message(id)!!.shownCount)
    }

    @Test
    fun worryMomentOnlyWhenWorriesArePendingAndEveningInvitationBeforeClosing() = runBlocking {
        val nm = app.getSystemService(NotificationManager::class.java)
        val worryId = ReminderKind.WORRY.code * 10_000_000
        val eveningId = ReminderKind.EVENING.code * 10_000_000

        // Rien à relire : pas de sollicitation.
        c.reminders.fire(ReminderKind.WORRY, 0, deferred = false)
        assertTrue(shadowOf(nm).activeNotifications.none { it.id == worryId })

        c.db.selfControl().upsertJournal(
            fr.mycopilot.app.data.db.JournalEntity(kind = fr.mycopilot.app.data.db.JournalKind.COACHING, context = fr.mycopilot.app.domain.BrainDump.SOUCI_CONTEXT, note = "Le contrôle technique"),
        )
        c.reminders.fire(ReminderKind.WORRY, 0, deferred = false)
        val worry = shadowOf(nm).activeNotifications.first { it.id == worryId }
        assertTrue(worry.notification.extras.getCharSequence("android.text").toString().startsWith("1 souci noté"))

        // Invitation du soir avec ses deux actions, sauf si la journée est déjà close.
        c.reminders.fire(ReminderKind.EVENING, 0, deferred = false)
        val evening = shadowOf(nm).activeNotifications.first { it.id == eveningId }
        assertEquals(listOf("Vider ma tête", "Clore la journée"), evening.notification.actions.map { it.title.toString() })
        nm.cancelAll()
        val today = Dates.todayEpoch()
        c.db.checkIns().upsertDay(fr.mycopilot.app.data.db.DayStateEntity(today, fr.mycopilot.app.data.db.DayContext.entries.first(), closed = true))
        c.reminders.fire(ReminderKind.EVENING, 0, deferred = false)
        assertTrue(shadowOf(nm).activeNotifications.none { it.id == eveningId })

        // En heures silencieuses, l'invitation est abandonnée (pas reportée au lendemain matin).
        c.settings.update { it.copy(quietStartMin = 0, quietEndMin = 24 * 60 - 1) }
        assertTrue(c.reminders.gate(ReminderKind.EVENING, System.currentTimeMillis()) is Gate.Drop)
        assertTrue(c.reminders.gate(ReminderKind.TASK, System.currentTimeMillis()) is Gate.Defer)
    }
}
