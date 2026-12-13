package fr.mycopilot.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.FloatDisplay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Une base créée par la version 1 de l'application (schéma exporté par Room) s'ouvre avec la version actuelle
 * sans perte : Room valide le schéma final, et les heures fixes des messages flottants deviennent des créneaux.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MigrationTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun createV1(name: String) = create(1, name, listOf(
        "INSERT INTO floating_messages (id, text, category, enabled, timeMinutes, days, jitterMin, contextFilter, shownCount, dismissedCount) VALUES (1, 'Parle calmement.', 'Voix', 1, 840, '1,2,3,4,5', 30, '', 3, 0)",
        "INSERT INTO floating_messages (id, text, category, enabled, timeMinutes, days, jitterMin, contextFilter, shownCount, dismissedCount) VALUES (2, 'Une chose à la fois.', 'Concentration', 0, 525, '2,4', 0, 'SUR_SITE', 0, 0)",
        "INSERT INTO captures (id, text, source, url, processed, createdAt) VALUES (1, 'Appeler le garage', 'VOIX', NULL, 0, 1)",
    ))

    /** Base telle que créée par une ancienne version, d'après le schéma exporté par Room, avec quelques lignes. */
    private fun create(version: Int, name: String, inserts: List<String>) {
        val schema = JSONObject(File("schemas/fr.mycopilot.app.data.db.AppDatabase/$version.json").readText()).getJSONObject("database")
        val file = ctx.getDatabasePath(name).also { it.parentFile?.mkdirs(); it.delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                e.optJSONArray("indices")?.let { idx ->
                    for (j in 0 until idx.length()) db.execSQL(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            inserts.forEach { db.execSQL(it) }
            db.version = version
        }
    }

    @Test
    fun version1DatabaseOpensWithAllDataAndConvertedSlots() = runBlocking {
        val name = "migration-v1.db"
        createV1(name)
        val db = AppDatabase.build(ctx, name)
        try {
            val m1 = db.selfControl().message(1)!!
            assertEquals("840-870", m1.windows)
            assertEquals(0, m1.intervalMin)
            assertTrue(m1.randomize)
            assertEquals(FloatDisplay.BANNIERE, m1.display)
            assertEquals(3, m1.shownCount)
            val m2 = db.selfControl().message(2)!!
            assertEquals("525", m2.windows)
            assertEquals("SUR_SITE", m2.contextFilter)
            assertEquals("Appeler le garage", db.captures().get(1)!!.text)
        } finally {
            db.close()
        }
    }

    @Test
    fun version2DatabaseKeepsTasksAndGetsTheActivityMenu() = runBlocking {
        val name = "migration-v2.db"
        create(2, name, listOf(
            "INSERT INTO tasks (id, title, description, context, space, status, priority, recurrence, firstStep, dependsOn, waitingFor, blockReason, followUpSuspended, ignoredCount, postponeCount, createdAt, updatedAt) " +
                "VALUES (1, 'Rapport mensuel', '', '', 'TRAVAIL', 'A_FAIRE', 'HAUTE', 'AUCUNE', 'Ouvrir le fichier', '', '', '', 0, 0, 4, 1, 1)",
        ))
        val db = AppDatabase.build(ctx, name)
        try {
            val t = db.tasks().get(1)!!
            assertEquals("Rapport mensuel", t.title)
            assertEquals(4, t.postponeCount)
            assertEquals("", t.resumeNote)
            assertEquals(null, t.resumeAt)
            val menu = db.activation().activities()
            assertEquals(fr.mycopilot.app.data.Seed.activities.map { it.title }.toSet(), menu.map { it.title }.toSet())
            assertTrue(db.activation().experiences().isEmpty())
            assertTrue(db.activation().launchers(1).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun version3DatabaseKeepsItsDataAndGetsEmptyWeightAndLabTables() = runBlocking {
        val name = "migration-v3.db"
        create(3, name, listOf(
            "INSERT INTO health_entries (id, type, label, value, unit, context, note, provenance, at) VALUES (1, 'MESURE', 'Tension', 12.5, 'cmHg', '', '', 'MANUELLE', 1)",
        ))
        val db = AppDatabase.build(ctx, name)
        try {
            assertEquals("Tension", db.health().observe().first().single().label)
            val m = db.measures()
            assertTrue(m.weights().isEmpty())
            assertTrue(m.tests().isEmpty())
            // Les nouvelles tables sont utilisables tout de suite.
            val test = m.upsertTest(fr.mycopilot.app.data.db.LabTestEntity(name = "Ferritine", unit = "µg/L", refLow = 20.0))
            val panel = m.upsertPanel(fr.mycopilot.app.data.db.LabPanelEntity(day = 100))
            m.insertResults(listOf(fr.mycopilot.app.data.db.LabResultEntity(panelId = panel, testId = test, value = 42.0, refLow = 20.0)))
            m.upsertWeight(fr.mycopilot.app.data.db.WeightEntity(day = 100, kg = 70.5))
            assertEquals(42.0, m.observeResults().first().single().result.value, 0.0)
            assertEquals(70.5, m.weights().single().kg, 0.0)
        } finally {
            db.close()
        }
    }
}
