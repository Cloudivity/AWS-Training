package fr.mycopilot.app.data.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.prefs.SettingsStore
import org.json.JSONArray
import org.json.JSONObject

/** Ce que contient une sauvegarde, montré avant de restaurer. */
data class BackupSummary(
    val createdAt: Long,
    val appVersion: String,
    val dbVersion: Int,
    val counts: Map<String, Int>,
) {
    fun describe(): String {
        val parts = LABELS.mapNotNull { (table, label) -> counts[table]?.takeIf { it > 0 }?.let { "$it $label" } }
        return parts.joinToString(" · ").ifEmpty { "aucune donnée" }
    }

    companion object {
        private val LABELS = listOf(
            "tasks" to "tâches", "notes" to "notes", "events" to "rendez-vous", "projects" to "projets",
            "videos" to "vidéos", "journal" to "entrées de journal", "habits" to "habitudes",
            "floating_messages" to "messages flottants", "list_items" to "éléments de liste", "expenses" to "dépenses",
            "health_entries" to "entrées santé", "captures" to "captures",
            "activities" to "activités du menu", "experiences" to "expériences prévu / vécu",
            "weights" to "pesées", "lab_tests" to "analyses suivies", "lab_results" to "résultats d'analyses",
        )
    }
}

/**
 * Contenu d'une sauvegarde complète : toutes les tables (espaces sensibles compris, puisque le fichier est chiffré)
 * et les paramètres. Jamais les identifiants des sites de formation, qui restent dans le coffre de l'appareil.
 */
object BackupData {
    const val FORMAT = 2

    /** Version de base jusqu'à laquelle [upgrade] sait mettre à niveau une sauvegarde (vérifié par les tests). */
    const val UPGRADES_TO = 4
    private val SKIP_TABLES = setOf("room_master_table", "android_metadata", "sqlite_sequence")
    private const val BLOB_KEY = "\$base64"

    fun dump(db: AppDatabase, settings: SettingsStore?, appVersion: String): String {
        val sdb = db.openHelper.readableDatabase
        val data = JSONObject()
        for (t in tables(db)) {
            val rows = JSONArray()
            sdb.query("SELECT * FROM `$t`").use { c -> while (c.moveToNext()) rows.put(row(c)) }
            data.put(t, rows)
        }
        return JSONObject()
            .put("application", "MY COPILOT")
            .put("format", FORMAT)
            .put("dbVersion", sdb.version)
            .put("appVersion", appVersion)
            .put("createdAt", System.currentTimeMillis())
            .put("note", "Les identifiants des sites de formation ne sont jamais sauvegardés.")
            .put("settings", settings?.exportJson()?.let { JSONObject(it) } ?: JSONObject.NULL)
            .put("data", data)
            .toString()
    }

    /** Vérifie le fichier déchiffré et résume son contenu, sans rien modifier. */
    fun inspect(json: String, currentDbVersion: Int): BackupSummary {
        val root = parse(json)
        val dbVersion = root.optInt("dbVersion", 0)
        if (dbVersion > currentDbVersion) {
            throw BackupException("Sauvegarde créée par une version plus récente de MY COPILOT : mettez l'application à jour avant de restaurer.")
        }
        val data = root.getJSONObject("data")
        val counts = data.keys().asSequence().associateWith { data.getJSONArray(it).length() }
        return BackupSummary(root.optLong("createdAt"), root.optString("appVersion"), dbVersion, counts)
    }

    /**
     * Remplace toutes les données par celles de la sauvegarde, en une seule transaction : en cas d'erreur, rien
     * n'est modifié. Les colonnes ajoutées depuis la sauvegarde prennent leur valeur par défaut.
     */
    fun restore(db: AppDatabase, json: String, settings: SettingsStore?): BackupSummary {
        val summary = inspect(json, db.openHelper.readableDatabase.version)
        val root = parse(json)
        val data = root.getJSONObject("data")
        upgrade(data, summary.dbVersion)
        val current = tables(db)
        db.runInTransaction {
            val sdb = db.openHelper.writableDatabase
            for (t in current) sdb.execSQL("DELETE FROM `$t`")
            for (t in current) {
                val rows = data.optJSONArray(t) ?: continue
                val columns = columns(db, t)
                for (i in 0 until rows.length()) {
                    sdb.insert("`$t`", SQLiteDatabase.CONFLICT_REPLACE, values(rows.getJSONObject(i), columns))
                }
            }
        }
        val s = root.optJSONObject("settings")
        if (s != null && settings != null) settings.importJson(s.put("onboardingDone", true).toString())
        return summary
    }

    /** Applique aux lignes d'une sauvegarde ancienne les mêmes transformations que les migrations de la base. */
    internal fun upgrade(data: JSONObject, fromVersion: Int) {
        if (fromVersion < 2) {
            // Migration 1 → 2 : l'heure fixe (et sa marge aléatoire) d'un message flottant devient une plage horaire.
            val rows = data.optJSONArray("floating_messages") ?: JSONArray()
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                if (!r.has("windows")) {
                    val time = if (r.isNull("timeMinutes")) null else r.optLong("timeMinutes")
                    val jitter = r.optLong("jitterMin", 0)
                    r.put("windows", when { time == null -> ""; jitter > 0 -> "$time-${time + jitter}"; else -> "$time" })
                }
                if (!r.has("intervalMin")) r.put("intervalMin", 0)
                if (!r.has("randomize")) r.put("randomize", 1)
                if (!r.has("display")) r.put("display", "BANNIERE")
            }
        }
        if (fromVersion < 3 && !data.has("activities")) {
            // Migration 2 → 3 : le menu d'activités de départ (les autres nouvelles tables restent vides).
            val rows = JSONArray()
            fr.mycopilot.app.data.Seed.activityRows().forEachIndexed { i, cv ->
                val r = JSONObject().put("id", i + 1L)
                cv.keySet().forEach { k -> r.put(k, cv.get(k)) }
                rows.put(r)
            }
            data.put("activities", rows)
        }
        // Migration 3 → 4 : poids et analyses de sang, tables nouvelles et vides (rien à transformer).
    }

    private fun parse(json: String): JSONObject {
        val root = try { JSONObject(json) } catch (e: org.json.JSONException) { throw BackupException("Sauvegarde illisible.", e) }
        if (root.optString("application") != "MY COPILOT" || !root.has("data")) throw BackupException("Ce fichier n'est pas une sauvegarde MY COPILOT.")
        if (root.optInt("format") > FORMAT) throw BackupException("Sauvegarde créée par une version plus récente de MY COPILOT : mettez l'application à jour.")
        return root
    }

    private fun tables(db: AppDatabase): List<String> {
        val out = mutableListOf<String>()
        db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").use { c ->
            while (c.moveToNext()) c.getString(0).takeIf { it !in SKIP_TABLES && !it.startsWith("sqlite_") }?.let(out::add)
        }
        return out
    }

    private data class Column(val name: String, val type: String, val notNull: Boolean, val hasDefault: Boolean)

    private fun columns(db: AppDatabase, table: String): List<Column> {
        val out = mutableListOf<Column>()
        db.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { c ->
            val name = c.getColumnIndex("name"); val type = c.getColumnIndex("type")
            val notNull = c.getColumnIndex("notnull"); val dflt = c.getColumnIndex("dflt_value")
            while (c.moveToNext()) out += Column(c.getString(name), c.getString(type).uppercase(), c.getInt(notNull) == 1, !c.isNull(dflt))
        }
        return out
    }

    private fun values(o: JSONObject, columns: List<Column>): ContentValues {
        val cv = ContentValues()
        for (col in columns) {
            if (!o.has(col.name)) {
                // Colonne absente de la sauvegarde (version antérieure) : valeur neutre si elle est obligatoire.
                if (col.notNull && !col.hasDefault) when {
                    col.type.contains("INT") -> cv.put(col.name, 0L)
                    col.type.contains("REAL") -> cv.put(col.name, 0.0)
                    else -> cv.put(col.name, "")
                }
                continue
            }
            when (val v = o.get(col.name)) {
                JSONObject.NULL -> cv.putNull(col.name)
                is Boolean -> cv.put(col.name, if (v) 1L else 0L)
                is Int -> cv.put(col.name, v.toLong())
                is Long -> cv.put(col.name, v)
                is Double -> cv.put(col.name, v)
                is Float -> cv.put(col.name, v.toDouble())
                is Number -> cv.put(col.name, v.toLong())
                is JSONObject -> cv.put(col.name, Base64.decode(v.optString(BLOB_KEY), Base64.NO_WRAP))
                else -> cv.put(col.name, v.toString())
            }
        }
        return cv
    }

    private fun row(c: Cursor): JSONObject {
        val o = JSONObject()
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> o.put(name, JSONObject.NULL)
                Cursor.FIELD_TYPE_INTEGER -> o.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> o.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> o.put(name, JSONObject().put(BLOB_KEY, Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP)))
                else -> o.put(name, c.getString(i))
            }
        }
        return o
    }
}
