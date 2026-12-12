package fr.mycopilot.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.notify.AlarmScheduler
import fr.mycopilot.app.notify.Channels
import fr.mycopilot.app.notify.Notifier
import fr.mycopilot.app.notify.ReminderEngine
import fr.mycopilot.app.notify.ReminderReceiver
import fr.mycopilot.app.security.SecretCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

/** Dossier de destination des sauvegardes automatiques. */
interface BackupTarget {
    val label: String
    fun list(): List<String>
    fun write(name: String, bytes: ByteArray)
    fun delete(name: String)
}

/** Dossier choisi par l'utilisateur (accès accordé par le sélecteur de fichiers Android, conservé entre redémarrages). */
class TreeBackupTarget(private val ctx: Context, private val tree: Uri) : BackupTarget {
    private val resolver get() = ctx.contentResolver
    private val parent: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override val label: String
        get() = runCatching {
            resolver.query(parent, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':')?.ifBlank { null } ?: "Dossier choisi"

    private fun children(): List<Pair<String, String>> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val out = mutableListOf<Pair<String, String>>()
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) out += c.getString(1) to c.getString(0)
        }
        return out
    }

    override fun list(): List<String> = children().map { it.first }

    override fun write(name: String, bytes: ByteArray) {
        val doc = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
            ?: throw BackupException("Impossible de créer le fichier dans le dossier choisi.")
        resolver.openOutputStream(doc, "w")?.use { it.write(bytes) } ?: throw BackupException("Dossier de sauvegarde inaccessible.")
    }

    override fun delete(name: String) {
        children().filter { it.first == name }.forEach { (_, id) ->
            runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
        }
    }
}

/** État de la sauvegarde automatique, affiché dans les paramètres. */
data class AutoBackupState(
    val enabled: Boolean = false,
    val folder: String? = null,
    val folderLabel: String? = null,
    val hasPassword: Boolean = false,
    val lastAt: Long = 0,
    val lastFile: String? = null,
    val lastError: String? = null,
    val keep: Int = BackupManager.DEFAULT_KEEP,
)

/**
 * Sauvegarde chiffrée par mot de passe, restauration, et sauvegarde automatique hebdomadaire dans un dossier choisi.
 * Le mot de passe de la sauvegarde automatique est conservé chiffré par une clé du Keystore Android (jamais en clair).
 */
class BackupManager(
    private val ctx: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val reminders: ReminderEngine?,
    private val alarms: AlarmScheduler?,
    private val notifier: Notifier?,
    private val cipher: SecretCipher,
    private val targetFor: (Uri) -> BackupTarget = { TreeBackupTarget(ctx, it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AutoBackupState> = _state.asStateFlow()

    private fun read() = AutoBackupState(
        enabled = prefs.getBoolean("enabled", false),
        folder = prefs.getString("folder", null),
        folderLabel = prefs.getString("folderLabel", null),
        hasPassword = prefs.contains("password"),
        lastAt = prefs.getLong("lastAt", 0),
        lastFile = prefs.getString("lastFile", null),
        lastError = prefs.getString("lastError", null),
        keep = prefs.getInt("keep", DEFAULT_KEEP),
    )

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).commit()
        _state.value = read()
    }

    private val appVersion: String
        get() = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

    /* ----------------------------------- Manuel ----------------------------------- */

    /** Fichier de sauvegarde complet, chiffré avec [password]. */
    suspend fun create(password: CharArray): ByteArray = withContext(Dispatchers.IO) {
        val json = BackupData.dump(db, settings, appVersion)
        withContext(Dispatchers.Default) { BackupCodec.encrypt(json.toByteArray(Charsets.UTF_8), password) }
    }

    /** Déchiffre et vérifie un fichier ; ne modifie rien. */
    suspend fun open(file: ByteArray, password: CharArray): Pair<BackupSummary, String> = withContext(Dispatchers.Default) {
        val json = BackupCodec.decrypt(file, password).toString(Charsets.UTF_8)
        BackupData.inspect(json, db.openHelper.readableDatabase.version) to json
    }

    /** Remplace toutes les données par celles d'une sauvegarde ouverte avec [open]. */
    suspend fun restore(json: String): BackupSummary = withContext(Dispatchers.IO) {
        reminders?.cancelAll()
        val summary = BackupData.restore(db, json, settings)
        db.history().insert(
            HistoryEntity(entityType = "sauvegarde", entityId = 0, text = "Restauration de la sauvegarde du ${Dates.formatDateTime(summary.createdAt)}", automatic = false),
        )
        reminders?.rescheduleAll()
        summary
    }

    fun suggestedName(at: Long = now()): String = "mycopilot-sauvegarde-${Dates.localDateTime(at).format(NAME_FMT)}.${BackupCodec.EXTENSION}"

    /* --------------------------------- Automatique --------------------------------- */

    /** Dossier choisi dans le sélecteur Android : l'accès est rendu permanent. */
    fun setFolder(tree: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val label = runCatching { targetFor(tree).label }.getOrNull()
        edit { putString("folder", tree.toString()); putString("folderLabel", label); remove("lastError") }
    }

    fun setPassword(password: CharArray) {
        require(password.size >= BackupCodec.MIN_PASSWORD)
        val bytes = String(password).toByteArray(Charsets.UTF_8)
        try {
            val enc = Base64.encodeToString(cipher.encrypt(bytes), Base64.NO_WRAP)
            edit { putString("password", enc) }
        } finally {
            bytes.fill(0)
        }
    }

    fun setKeep(keep: Int) = edit { putInt("keep", keep.coerceIn(1, 12)) }

    fun setEnabled(enabled: Boolean) {
        edit { putBoolean("enabled", enabled) }
        schedule()
    }

    /** Désactivation complète (suppression de toutes les données) : oublie dossier et mot de passe. */
    fun forget() {
        cancelAlarm()
        val folder = prefs.getString("folder", null)
        folder?.let { f ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        prefs.edit().clear().commit()
        _state.value = read()
    }

    fun isDue(at: Long = now()): Boolean {
        val s = _state.value
        return s.enabled && s.folder != null && s.hasPassword && at - s.lastAt >= WEEK_MS - GRACE_MS
    }

    /** Programme le prochain passage : une semaine après la dernière sauvegarde réussie (ou bientôt si elle est due). */
    fun schedule() {
        val s = _state.value
        if (!s.enabled || s.folder == null || !s.hasPassword) { cancelAlarm(); return }
        val at = maxOf(s.lastAt + WEEK_MS, now() + 10 * 60_000L)
        alarms?.set(REQUEST_CODE, at, alarmIntent())
    }

    private fun cancelAlarm() { alarms?.cancel(REQUEST_CODE, alarmIntent()) }

    private fun alarmIntent() = Intent(ctx, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_BACKUP)

    /**
     * Sauvegarde automatique si elle est due (ou tout de suite avec [force]). Conserve les [AutoBackupState.keep]
     * derniers fichiers du dossier. Retourne le nom du fichier écrit, ou null si rien n'était à faire.
     */
    suspend fun runAuto(force: Boolean = false): String? = mutex.withLock {
        val s = _state.value
        if (!force && !isDue()) { schedule(); return null }
        val folder = s.folder ?: throw BackupException("Choisissez d'abord un dossier de sauvegarde.")
        val stored = prefs.getString("password", null) ?: throw BackupException("Définissez d'abord le mot de passe des sauvegardes.")
        try {
            val pwBytes = cipher.decrypt(Base64.decode(stored, Base64.NO_WRAP))
            val password = String(pwBytes, Charsets.UTF_8).toCharArray()
            pwBytes.fill(0)
            val file = try { create(password) } finally { password.fill('\u0000') }
            val name = suggestedName()
            withContext(Dispatchers.IO) {
                val target = targetFor(Uri.parse(folder))
                target.write(name, file)
                prune(target, s.keep)
            }
            edit { putLong("lastAt", now()); putString("lastFile", name); remove("lastError") }
            db.history().insert(HistoryEntity(entityType = "sauvegarde", entityId = 0, text = "Sauvegarde automatique chiffrée : $name", automatic = true))
            schedule()
            name
        } catch (e: Exception) {
            val msg = (e as? BackupException)?.message ?: when (e) {
                is SecurityException -> "Accès au dossier de sauvegarde retiré : choisissez-le de nouveau."
                is java.io.IOException, is IllegalArgumentException -> "Dossier de sauvegarde inaccessible (carte retirée, dossier supprimé ?)."
                is java.security.GeneralSecurityException -> "Mot de passe des sauvegardes illisible sur cet appareil : définissez-le de nouveau."
                else -> "Sauvegarde automatique impossible."
            }
            edit { putString("lastError", msg) }
            if (!force) notifyFailure(msg)
            // Nouvel essai le lendemain plutôt qu'en boucle.
            alarms?.set(REQUEST_CODE, now() + 86_400_000L, alarmIntent())
            if (force) throw BackupException(msg, e)
            null
        }
    }

    private fun prune(target: BackupTarget, keep: Int) {
        val ours = target.list().filter { it.startsWith(PREFIX) && it.endsWith(".${BackupCodec.EXTENSION}") }.sortedDescending()
        ours.drop(keep).forEach { runCatching { target.delete(it) } }
    }

    private fun notifyFailure(msg: String) {
        val n = notifier ?: return
        n.post(NOTIFICATION_ID, n.builder(Channels.RAPPELS, "Sauvegarde non effectuée", msg).setContentIntent(n.openAppIntent("backup", NOTIFICATION_ID)))
    }

    companion object {
        const val DEFAULT_KEEP = 4
        const val PREFIX = "mycopilot-sauvegarde-"
        const val WEEK_MS = 7 * 86_400_000L
        private const val GRACE_MS = 60 * 60_000L
        private const val REQUEST_CODE = 99_000_001
        private const val NOTIFICATION_ID = 99_001
        private val NAME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")
    }
}
