package com.neurocompass.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.TestApp
import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.SupplementSchedule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Horloge fixée au mercredi 18 novembre 2026, heure réglable. */
private class DayClock(var minutes: Int) : AppClock() {
    val date: LocalDate = LocalDate.of(2026, 11, 18)
    override fun today() = date.toEpochDay()
    override fun nowMinutes() = minutes
    override fun nowMillis() = date.atStartOfDay(ZoneId.systemDefault()).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()
    fun at(day: LocalDate, m: Int) = day.atStartOfDay(ZoneId.systemDefault()).plusMinutes(m.toLong()).toInstant().toEpochMilli()
}

private class RecordingSupplementAlarms : SupplementAlarmGateway {
    var next: Long? = null
    val notified = mutableListOf<Pair<SupplementSchedule.Slot, Boolean>>()
    val cancelled = mutableListOf<SupplementSchedule.Slot>()
    val snoozed = mutableListOf<Pair<SupplementSchedule.Slot, Long>>()
    override fun scheduleNext(atMillis: Long?) { next = atMillis }
    override fun scheduleSnooze(slot: SupplementSchedule.Slot, atMillis: Long) { snoozed += slot to atMillis }
    override fun notifyDose(slot: SupplementSchedule.Slot, title: String, text: String, silent: Boolean) { notified += slot to silent }
    override fun cancelDose(slot: SupplementSchedule.Slot) { cancelled += slot }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class SupplementControllerTest {

    private lateinit var db: AppDatabase
    private val clock = DayClock(7 * 60)
    private val alarms = RecordingSupplementAlarms()
    private lateinit var c: SupplementController

    @Before
    fun setUp() {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        c = SupplementController(db.dao(), clock, alarms)
        runBlocking { db.dao().upsertProfile(UserProfile(quietStartMinutes = 21 * 60 + 30, quietEndMinutes = 7 * 60)) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun rappelAuxHeuresChoisiesPuisConfirmation() = runBlocking {
        val id = c.save(Supplement(name = "Magnésium", dose = "1 gélule", note = "pendant le repas", times = "1200,480"))
        assertEquals("heures triées et normalisées", "480,1200", db.dao().getSupplement(id)!!.times)
        assertEquals(clock.at(clock.date, 8 * 60), alarms.next)

        clock.minutes = 8 * 60
        c.onAlarm()
        val slot = SupplementSchedule.Slot(id, clock.today(), 480)
        assertEquals(listOf(slot to false), alarms.notified)
        assertEquals("prochain rappel : le soir", clock.at(clock.date, 20 * 60), alarms.next)

        c.confirm(slot, IntakeStatus.PRIS)
        assertTrue(slot in alarms.cancelled)
        assertEquals(IntakeStatus.PRIS, db.dao().intakesBetween(clock.today(), clock.today()).single().status)

        // Prise du soir confirmée à l'avance : le prochain rappel passe au lendemain matin.
        c.confirm(SupplementSchedule.Slot(id, clock.today(), 1200), IntakeStatus.NON_PRIS)
        assertEquals(clock.at(clock.date.plusDays(1), 8 * 60), alarms.next)

        // Annuler une réponse remet la prise « à confirmer ».
        c.confirm(SupplementSchedule.Slot(id, clock.today(), 1200), null)
        assertEquals(clock.at(clock.date, 20 * 60), alarms.next)
    }

    @Test
    fun reportDeQuinzeMinutesEtSilenceLaNuit() = runBlocking {
        val id = c.save(Supplement(name = "Mélatonine", times = "${21 * 60 + 45}"))
        clock.minutes = 21 * 60 + 45
        c.onAlarm()
        val slot = SupplementSchedule.Slot(id, clock.today(), 21 * 60 + 45)
        assertEquals("heures de repos : rappel silencieux", listOf(slot to true), alarms.notified)

        c.snooze(slot)
        assertEquals(clock.nowMillis() + 15 * 60_000L, alarms.snoozed.single().second)
        c.confirm(slot, IntakeStatus.PRIS)
        alarms.notified.clear()
        c.onSnooze(slot)
        assertTrue("prise déjà confirmée : pas de nouveau rappel", alarms.notified.isEmpty())
    }

    @Test
    fun sansRappelEnPauseOuSupprime() = runBlocking {
        val id = c.save(Supplement(name = "Oméga 3", times = "600", remindersEnabled = false))
        assertNull(alarms.next)
        c.save(db.dao().getSupplement(id)!!.copy(remindersEnabled = true, active = false))
        assertNull("complément en pause", alarms.next)
        c.save(db.dao().getSupplement(id)!!.copy(active = true))
        assertEquals(clock.at(clock.date, 600), alarms.next)
        c.delete(id)
        assertNull(alarms.next)
    }
}
