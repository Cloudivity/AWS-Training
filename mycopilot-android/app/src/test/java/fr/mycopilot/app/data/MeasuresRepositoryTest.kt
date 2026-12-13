package fr.mycopilot.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.LabPanelEntity
import fr.mycopilot.app.data.db.LabResultEntity
import fr.mycopilot.app.data.db.LabTestEntity
import fr.mycopilot.app.data.db.WeightEntity
import fr.mycopilot.app.domain.LabSuggestions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MeasuresRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: MeasuresRepository
    private val dao get() = db.measures()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        repo = MeasuresRepository(db)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun analysesAreAddedInOrderAndSuggestionsGoAfterThem() = runBlocking {
        val mine = repo.saveTest(LabTestEntity(name = "Ma vitamine", unit = "ng/mL", refLow = 30.0))
        repo.addSuggestions(LabSuggestions.ALL.filter { it.name == "Ferritine" || it.name == "TSH" })
        val tests = dao.tests()
        assertEquals(listOf("Ma vitamine", "Ferritine", "TSH"), tests.map { it.name })
        assertEquals(listOf(0, 1, 2), tests.map { it.position })
        // Les suggestions n'ont pas d'intervalle : il se recopie depuis le compte rendu.
        assertNull(tests[1].refLow); assertNull(tests[1].refHigh)
        // Mise à jour : même identifiant, même position.
        assertEquals(mine, repo.saveTest(tests[0].copy(refHigh = 100.0)))
        assertEquals(100.0, dao.test(mine)!!.refHigh!!, 0.0)
        assertEquals(0, dao.test(mine)!!.position)
        // Une analyse mise en pause passe après les autres.
        dao.upsertTest(dao.test(mine)!!.copy(active = false))
        assertEquals("Ma vitamine", dao.tests().last().name)
    }

    @Test
    fun savingAPanelReplacesItsResultsAndDeletingCanBeUndone() = runBlocking {
        val ferritine = repo.saveTest(LabTestEntity(name = "Ferritine", unit = "µg/L", refLow = 20.0, refHigh = 200.0))
        val tsh = repo.saveTest(LabTestEntity(name = "TSH", unit = "mUI/L", refLow = 0.4, refHigh = 4.0))
        val id = repo.savePanel(
            LabPanelEntity(day = 100, lab = "Laboratoire du centre"),
            listOf(LabResultEntity(panelId = 0, testId = ferritine, value = 15.0, refLow = 20.0, refHigh = 200.0),
                LabResultEntity(panelId = 0, testId = tsh, value = 1.8, refLow = 0.4, refHigh = 4.0)),
        )
        assertEquals(2, dao.resultsOf(id).size)

        // Correction : une seule valeur, modifiée ; l'autre disparaît.
        assertEquals(id, repo.savePanel(dao.panel(id)!!.copy(note = "à jeun"), listOf(LabResultEntity(panelId = 0, testId = ferritine, value = 18.0, refLow = 20.0, refHigh = 200.0))))
        assertEquals(listOf(18.0), dao.resultsOf(id).map { it.value })
        assertEquals("à jeun", dao.panel(id)!!.note)

        val second = repo.savePanel(LabPanelEntity(day = 200), listOf(LabResultEntity(panelId = 0, testId = ferritine, value = 45.0, refLow = 30.0, refHigh = 300.0)))
        val history = dao.observeResults().first().filter { it.result.testId == ferritine }
        assertEquals(listOf(100L, 200L), history.map { it.day })
        assertEquals("Laboratoire du centre", history.first().lab)
        // Chaque résultat garde l'intervalle de son compte rendu.
        assertEquals(30.0, history.last().result.refLow!!, 0.0)

        val undo = repo.deletePanel(dao.panel(second)!!)
        assertNull(dao.panel(second))
        assertTrue(dao.resultsOf(second).isEmpty())
        undo()
        assertEquals(listOf(45.0), dao.resultsOf(second).map { it.value })
    }

    @Test
    fun deletingAnAnalysisRemovesItsResultsAndUndoRestoresThem() = runBlocking {
        val ferritine = repo.saveTest(LabTestEntity(name = "Ferritine", unit = "µg/L"))
        val crp = repo.saveTest(LabTestEntity(name = "CRP", unit = "mg/L", refHigh = 5.0))
        val panel = repo.savePanel(LabPanelEntity(day = 100), listOf(
            LabResultEntity(panelId = 0, testId = ferritine, value = 80.0),
            LabResultEntity(panelId = 0, testId = crp, value = 2.0, refHigh = 5.0),
        ))
        val undo = repo.deleteTest(dao.test(ferritine)!!)
        assertNull(dao.test(ferritine))
        assertEquals(listOf(crp), dao.resultsOf(panel).map { it.testId })
        undo()
        assertEquals("Ferritine", dao.test(ferritine)!!.name)
        assertEquals(setOf(ferritine, crp), dao.resultsOf(panel).map { it.testId }.toSet())
    }

    @Test
    fun weightsAreListedNewestFirst() = runBlocking {
        dao.upsertWeight(WeightEntity(day = 10, kg = 72.0, at = 1))
        dao.upsertWeight(WeightEntity(day = 12, kg = 71.5, at = 2))
        dao.upsertWeight(WeightEntity(day = 12, kg = 71.2, at = 3))
        assertEquals(listOf(71.2, 71.5, 72.0), dao.weights().map { it.kg })
        dao.deleteWeight(dao.weights().first())
        assertEquals(2, dao.observeWeights().first().size)
    }

    @Test
    fun weightAndLabResultsLeaveInTheJsonExportOnlyWhenSensitiveDataIsIncluded() = runBlocking {
        dao.upsertWeight(WeightEntity(day = 10, kg = 72.0))
        val t = repo.saveTest(LabTestEntity(name = "Ferritine", unit = "µg/L"))
        repo.savePanel(LabPanelEntity(day = 10), listOf(LabResultEntity(panelId = 0, testId = t, value = 40.0)))

        val without = org.json.JSONObject(DataExport.export(db, includeSensitive = false)).getJSONObject("data")
        listOf("weights", "lab_tests", "lab_panels", "lab_results").forEach { assertTrue(it, !without.has(it)) }
        assertTrue(without.has("tasks"))

        val with = org.json.JSONObject(DataExport.export(db, includeSensitive = true)).getJSONObject("data")
        assertEquals(72.0, with.getJSONArray("weights").getJSONObject(0).getDouble("kg"), 0.0)
        assertEquals(40.0, with.getJSONArray("lab_results").getJSONObject(0).getDouble("value"), 0.0)
    }
}
