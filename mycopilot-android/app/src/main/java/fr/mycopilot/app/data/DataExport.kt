package fr.mycopilot.app.data

import android.database.Cursor
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.Space
import org.json.JSONArray
import org.json.JSONObject

/**
 * SEC-04 : export lisible (JSON) des données locales. Les identifiants des sites de formation ne sont
 * jamais exportés (ils ne sont pas dans la base) ; les espaces sensibles ne le sont que sur choix explicite.
 */
object DataExport {
    // Santé (carnet, traitements, poids, analyses de sang), journal et dépenses : seulement sur choix explicite.
    internal val SENSITIVE_TABLES = setOf(
        "journal", "health_entries", "treatments", "expenses",
        "weights", "lab_tests", "lab_panels", "lab_results",
    )
    private val SKIP_TABLES = setOf("room_master_table", "android_metadata", "sqlite_sequence")

    fun export(db: AppDatabase, includeSensitive: Boolean): String {
        val sdb = db.openHelper.readableDatabase
        val root = JSONObject()
            .put("application", "MY COPILOT")
            .put("format", 1)
            .put("exportedAt", System.currentTimeMillis())
            .put("includesSensitive", includeSensitive)
            .put("note", "Les identifiants des sites de formation ne sont jamais exportés.")
        val tables = mutableListOf<String>()
        sdb.query("SELECT name FROM sqlite_master WHERE type='table'").use { c -> while (c.moveToNext()) tables += c.getString(0) }
        val sensitiveSpaces = Space.entries.filter { it.sensitive }.joinToString(",") { "'${it.name}'" }
        val data = JSONObject()
        for (t in tables.sorted()) {
            if (t in SKIP_TABLES || t.startsWith("sqlite_")) continue
            if (!includeSensitive && t in SENSITIVE_TABLES) continue
            val hasSpace = sdb.query("PRAGMA table_info(`$t`)").use { c ->
                var found = false
                val idx = c.getColumnIndex("name")
                while (c.moveToNext()) if (c.getString(idx) == "space") found = true
                found
            }
            val sql = if (!includeSensitive && hasSpace) "SELECT * FROM `$t` WHERE space NOT IN ($sensitiveSpaces)" else "SELECT * FROM `$t`"
            val rows = JSONArray()
            sdb.query(sql).use { c -> while (c.moveToNext()) rows.put(row(c)) }
            data.put(t, rows)
        }
        root.put("data", data)
        return root.toString(2)
    }

    private fun row(c: Cursor): JSONObject {
        val o = JSONObject()
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> o.put(name, JSONObject.NULL)
                Cursor.FIELD_TYPE_INTEGER -> o.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> o.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> o.put(name, "<binaire>")
                else -> o.put(name, c.getString(i))
            }
        }
        return o
    }
}
