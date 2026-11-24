package com.neurocompass.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.neurocompass.app.TestApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** La mise à jour depuis la version 1 installée conserve toutes les données. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migration1vers2ConserveLesTaches() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL(
                "INSERT INTO task (id, title, durationMinutes, context, isEssential, isProfessional, status, postponeCount, " +
                    "firstStep, resumeNote, createdAt) VALUES (7, 'Lire 60 pages de DAT-G', 45, 'PARTOUT', 0, 1, 'A_FAIRE', 2, '', 'p. 12', 1)",
            )
            execSQL("INSERT INTO daily_checkin (epochDay, fatigue, note, distress, createdAt) VALUES (20000, 9, 'nuit courte', 0, 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test", 2, true)
        db.query("SELECT title, resumeNote, notes, importance, recurrence, deadlineDay FROM task WHERE id = 7").use { c ->
            c.moveToFirst()
            assertEquals("Lire 60 pages de DAT-G", c.getString(0))
            assertEquals("p. 12", c.getString(1))
            assertEquals("", c.getString(2))
            assertEquals(2, c.getInt(3))
            assertEquals("AUCUNE", c.getString(4))
            assertEquals(true, c.isNull(5))
        }
        db.query("SELECT fatigue FROM daily_checkin WHERE epochDay = 20000").use { c ->
            c.moveToFirst()
            assertEquals(9, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM focus_session").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
        db.close()
    }

    @Test
    fun migration2vers3EtChaineDepuis1() {
        helper.createDatabase("migration-v2", 2).apply {
            execSQL("INSERT INTO plan_day (epochDay, dayType, checkInSkipped, blocksGenerated, engineVersion) VALUES (20000, 'BUREAU', 0, 1, '1.0.0')")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-v2", 3, true)
        db.query("SELECT dayType, morningRitualDone, eveningRitualDone FROM plan_day WHERE epochDay = 20000").use { c ->
            c.moveToFirst()
            assertEquals("BUREAU", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals(0, c.getInt(2))
        }
        db.close()

        helper.createDatabase("migration-v1-v3", 1).apply {
            execSQL("INSERT INTO user_profile (id, displayName, wakeMinutes, bedtimeMinutes, bedtimeLatestMinutes, quietStartMinutes, quietEndMinutes, teleworkDays, officeDays, commuteMinutes, notificationsEnabled, checkInReminderMinutes, wellbeingConsent, detailedAuditConsent, aiEnabled, auditRetentionDays, constraintAnhedonia, constraintAdhd, constraintSleep, constraintsVisible, profileNote, emergencyContactName, emergencyContactPhone, onboardingDone, pauseActive, distressActive) VALUES (1, 'Moi', 360, 1320, 1350, 1290, 420, 'MONDAY', 'TUESDAY', 20, 0, 435, 1, 0, 0, 90, 1, 1, 1, 1, '', '', '', 1, 0, 0)")
            close()
        }
        val chained = helper.runMigrationsAndValidate("migration-v1-v3", 3, true)
        chained.query("SELECT displayName, lastBackupAt FROM user_profile WHERE id = 1").use { c ->
            c.moveToFirst()
            assertEquals("Moi", c.getString(0))
            assertEquals(true, c.isNull(1))
        }
        chained.close()
    }

    @Test
    fun migration3vers4() {
        helper.createDatabase("migration-v3", 3).apply {
            execSQL(
                "INSERT INTO task (id, title, durationMinutes, context, isEssential, isProfessional, status, postponeCount, " +
                    "firstStep, resumeNote, createdAt, notes, importance, recurrence) VALUES (1, 'Rapport', 25, 'PARTOUT', 0, 1, 'A_FAIRE', 0, '', '', 1, '', 3, 'AUCUNE')",
            )
            execSQL("INSERT INTO brain_note (id, text, status, createdAt, taskIds) VALUES (1, 'Appeler le plombier', 'A_TRIER', 1, '')")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-v3", 4, true)
        db.query("SELECT title, importance, quadrant FROM task WHERE id = 1").use { c ->
            c.moveToFirst()
            assertEquals("Rapport", c.getString(0))
            assertEquals(3, c.getInt(1))
            assertEquals(true, c.isNull(2))
        }
        db.query("SELECT COUNT(*) FROM brain_note").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM supplement").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.close()
    }

    @Test
    fun migration4vers5() {
        helper.createDatabase("migration-v4", 4).apply {
            execSQL("INSERT INTO supplement (id, name, dose, note, times, days, active, remindersEnabled, createdAt) VALUES (1, 'Vitamine D', '', '', '480', '', 1, 1, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-v4", 5, true)
        db.query("SELECT name FROM supplement WHERE id = 1").use { c -> c.moveToFirst(); assertEquals("Vitamine D", c.getString(0)) }
        db.close()
    }
}
