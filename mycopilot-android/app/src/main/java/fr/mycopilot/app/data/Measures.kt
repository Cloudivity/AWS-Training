package fr.mycopilot.app.data

import androidx.room.withTransaction
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.LabPanelEntity
import fr.mycopilot.app.data.db.LabResultEntity
import fr.mycopilot.app.data.db.LabTestEntity
import fr.mycopilot.app.domain.LabSuggestion

/** Poids et analyses de sang : enregistrements groupés, suppressions annulables. */
class MeasuresRepository(private val db: AppDatabase) {
    private val dao get() = db.measures()

    /** Enregistre une prise de sang et remplace ses résultats, en une seule transaction. Renvoie son identifiant. */
    suspend fun savePanel(panel: LabPanelEntity, results: List<LabResultEntity>): Long = db.withTransaction {
        val id = dao.upsertPanel(panel).let { if (it <= 0) panel.id else it }
        dao.deleteResultsOf(id)
        dao.insertResults(results.map { it.copy(id = 0, panelId = id) })
        id
    }

    /** Supprime une prise de sang et ses résultats ; renvoie l'action qui les rétablit. */
    suspend fun deletePanel(p: LabPanelEntity): suspend () -> Unit {
        val results = dao.resultsOf(p.id)
        db.withTransaction { dao.deleteResultsOf(p.id); dao.deletePanel(p) }
        return { db.withTransaction { dao.upsertPanel(p); dao.insertResults(results) } }
    }

    /** Supprime une analyse et tous ses résultats ; renvoie l'action qui les rétablit. */
    suspend fun deleteTest(t: LabTestEntity): suspend () -> Unit {
        val results = dao.resultsFor(t.id)
        db.withTransaction { dao.deleteResultsFor(t.id); dao.deleteTest(t) }
        return { db.withTransaction { dao.upsertTest(t); dao.insertResults(results) } }
    }

    /** Ajoute des analyses courantes, à la suite des analyses existantes. */
    suspend fun addSuggestions(list: List<LabSuggestion>) {
        val next = (dao.tests().maxOfOrNull { it.position } ?: -1) + 1
        db.withTransaction {
            list.forEachIndexed { i, s -> dao.upsertTest(LabTestEntity(name = s.name, unit = s.unit, category = s.category, position = next + i)) }
        }
    }

    /** Nouvelle analyse en fin de liste, ou mise à jour. Renvoie son identifiant. */
    suspend fun saveTest(t: LabTestEntity): Long {
        val toSave = if (t.id == 0L) t.copy(position = (dao.tests().maxOfOrNull { it.position } ?: -1) + 1) else t
        return dao.upsertTest(toSave).let { if (it <= 0) t.id else it }
    }
}
