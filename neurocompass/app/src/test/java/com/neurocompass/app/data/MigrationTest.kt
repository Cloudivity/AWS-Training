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
}
