package com.neurocompass.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.neurocompass.app.NoopPomodoroAlarms
import com.neurocompass.app.NoopReminders
import com.neurocompass.app.NoopSupplementAlarms
import com.neurocompass.app.TestApp
import com.neurocompass.app.core.BackupException
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.Sphere
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private class MovableClock(var now: Long = 1_800_000_000_000L) : AppClock() {
    override fun nowMillis() = now
    override fun today() = now / 86_400_000L
    override fun nowMinutes() = 10 * 60
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class BackupRestoreTest {

    private fun newRepo(clock: AppClock = AppClock()): Repository =
        Repository(AppDatabase.inMemory(ApplicationProvider.getApplicationContext()), NoopReminders, NoopPomodoroAlarms, NoopSupplementAlarms, clock)

    @Test
    fun sauvegardePuisRestaurationSurUnNouveauTelephone() = runBlocking {
        val source = newRepo()
        source.ensureSeeded()
        source.completeOnboarding(source.profileNow().copy(displayName = "Moi", wellbeingConsent = true))
        val taskId = source.quickAddTask("Préparer la réunion Citrix", source.today())
        source.saveCheckIn(DailyCheckIn(epochDay = source.today(), fatigue = 6, note = "ok"))
        source.captureNotes("Appeler le plombier\nIdée pour le DAT-G", Sphere.PERSO)
        source.pomodoro.startFocusFor(taskId)
        source.pomodoro.stop()
        val habitId = source.habitDefinitions().first().first().id
        source.adoptHabit(habitId, "après le café", com.neurocompass.app.core.Cadence.QUOTIDIENNE, 2)

        val suppId = source.supplements.save(Supplement(name = "Vitamine D", dose = "1 capsule", times = "480"))
        source.supplements.confirm(
            com.neurocompass.app.core.SupplementSchedule.Slot(suppId, source.today(), 480),
            com.neurocompass.app.core.IntakeStatus.PRIS,
        )

        val file = source.createBackup("une phrase secrète".toCharArray())

        val target = newRepo()
        target.ensureSeeded()
        target.quickAddTask("Donnée qui doit disparaître", null)
        target.restoreBackup(file, "une phrase secrète".toCharArray())

        val profile = target.profileNow()
        assertEquals("Moi", profile.displayName)
        assertTrue(profile.onboardingDone)
        val tasks = target.tasks().first()
        assertTrue(tasks.any { it.id == taskId && it.title == "Préparer la réunion Citrix" })
        assertTrue(tasks.none { it.title == "Donnée qui doit disparaître" })
        assertEquals(6, target.checkIn(target.today()).first()?.fatigue)
        assertEquals(2, target.notes().first().size)
        assertEquals(1, target.focusSessionsBetween(target.today(), target.today()).first().size)
        assertEquals(habitId, target.habitPlans().first().single().habitId)
        assertEquals(17, target.habitDefinitions().first().size)
        assertEquals("Vitamine D", target.supplements.supplements().first().single().name)
        assertEquals(1, target.supplements.intakes(target.today(), target.today()).first().size)
        val pomodoro = target.pomodoro.current()
        assertTrue(!pomodoro.running && pomodoro.endsAt == null)
    }

    @Test
    fun mauvaisMotDePasseNeModifieRien() = runBlocking {
        val source = newRepo()
        source.ensureSeeded()
        val file = source.createBackup("une phrase secrète".toCharArray())
        val target = newRepo()
        target.ensureSeeded()
        target.quickAddTask("À conserver", null)
        try {
            target.restoreBackup(file, "erreur".toCharArray())
            fail("exception attendue")
        } catch (e: BackupException) {
            assertEquals(BackupException.Reason.WRONG_PASSWORD, e.reason)
        }
        assertTrue(target.tasks().first().any { it.title == "À conserver" })
    }

    @Test
    fun videTeteTriEtArchivage() = runBlocking {
        val clock = MovableClock()
        val repo = newRepo(clock)
        repo.ensureSeeded()
        val r = repo.captureNotes("Penser à appeler le plombier et réserver le restaurant\nIdée vague", null)
        assertEquals(2, r.count)
        val notes = repo.notes().first().sortedBy { it.createdAt }
        val ids = repo.noteToTasks(notes[0].id, listOf(Task(title = "Appeler le plombier"), Task(title = "Réserver le restaurant")))
        assertEquals(2, ids.size)
        val transformed = repo.notes().first().first { it.id == notes[0].id }
        assertEquals(NoteStatus.TRANSFORMEE, transformed.status)
        assertEquals(ids.joinToString(","), transformed.taskIds)

        // 31 jours plus tard, la pensée non triée passe en archives (sans être supprimée).
        clock.now += 31L * 86_400_000L
        repo.dailyRollover()
        val after = repo.notes().first()
        assertEquals(NoteStatus.ARCHIVEE, after.first { it.id == notes[1].id }.status)
        assertEquals(NoteStatus.TRANSFORMEE, after.first { it.id == notes[0].id }.status)
        assertTrue(repo.captureNotes("je n'en peux plus", null).mayIndicateDistress)
    }
}
