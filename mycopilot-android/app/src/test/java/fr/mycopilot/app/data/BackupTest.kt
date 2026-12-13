package fr.mycopilot.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.data.backup.BackupCodec
import fr.mycopilot.app.data.backup.BackupData
import fr.mycopilot.app.data.backup.BackupException
import fr.mycopilot.app.data.backup.BackupManager
import fr.mycopilot.app.data.backup.BackupTarget
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.FloatDisplay
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.JournalEntity
import fr.mycopilot.app.data.db.LabPanelEntity
import fr.mycopilot.app.data.db.LabResultEntity
import fr.mycopilot.app.data.db.LabTestEntity
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.WeightEntity
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.security.SecretCipher
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsStore
    private val password = "ma phrase secrète".toCharArray()

    /** AES-GCM logiciel à la place du Keystore, absent sous Robolectric. */
    private class JvmCipher : SecretCipher {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            return iv + c.doFinal(plain)
        }
        override fun decrypt(blob: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }

    private class MemTarget : BackupTarget {
        val files = linkedMapOf<String, ByteArray>()
        override val label = "Mémoire"
        override fun list() = files.keys.toList()
        override fun write(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun delete(name: String) { files.remove(name) }
    }

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsStore(ctx)
        ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun codecRoundTripAndRejectsWrongPasswordOrTampering() {
        val plain = "Données « accentuées » é à ç 🧠".repeat(50).toByteArray()
        val file = BackupCodec.encrypt(plain, password)
        assertTrue(BackupCodec.looksLikeBackup(file))
        // Le contenu n'apparaît pas en clair (ni compressé lisible).
        assertFalse(String(file, Charsets.ISO_8859_1).contains("accentu"))
        assertArrayEquals(plain, BackupCodec.decrypt(file, password))

        assertFails("Mot de passe incorrect") { BackupCodec.decrypt(file, "autre mot de passe".toCharArray()) }
        val tampered = file.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        assertFails("Mot de passe incorrect") { BackupCodec.decrypt(tampered, password) }
        // L'en-tête est authentifié : baisser le nombre d'itérations est détecté.
        val header = file.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }
        assertFails("") { BackupCodec.decrypt(header, password) }
        assertFails("pas une sauvegarde") { BackupCodec.decrypt("{\"application\":\"MY COPILOT\"}".toByteArray(), password) }
    }

    @Test
    fun fullRoundTripRestoresEverythingIncludingSensitiveSpacesAndSettings() = runBlocking {
        val taskId = db.tasks().upsert(TaskEntity(title = "Renouveler le passeport", space = Space.FOYER, dueDate = 20_000, dueTime = 600))
        db.tasks().upsert(TaskEntity(title = "Bilan sanguin", space = Space.SANTE))
        db.selfControl().upsertJournal(JournalEntity(context = "Souci (vide-tête)", thought = "Peur d'oublier le rendez-vous"))
        db.selfControl().upsertMessage(
            FloatingMessageEntity(text = "Respire", category = "Calme", windows = "540-720", intervalMin = 60, display = FloatDisplay.BANNIERE_NOTIFICATION),
        )
        settings.update { it.copy(dayStartMin = 7 * 60 + 30, floatingMaxPerDay = 3) }

        val manager = BackupManager(ctx, db, settings, null, null, null, JvmCipher())
        val file = manager.create(password)

        // Le téléphone « change » : données et réglages différents.
        db.clearAllTables()
        db.tasks().upsert(TaskEntity(title = "Tâche qui doit disparaître"))
        settings.update { it.copy(dayStartMin = 9 * 60, floatingMaxPerDay = 8, onboardingDone = false) }

        val (summary, json) = manager.open(file, password)
        assertEquals(2, summary.counts["tasks"])
        assertEquals(1, summary.counts["journal"])
        assertTrue(summary.describe(), summary.describe().contains("2 tâches"))
        manager.restore(json)

        val tasks = db.tasks().openTasks().sortedBy { it.id }
        assertEquals(listOf("Renouveler le passeport", "Bilan sanguin"), tasks.map { it.title })
        assertEquals(taskId, tasks.first().id)
        assertEquals(600, tasks.first().dueTime)
        assertEquals(Space.SANTE, tasks[1].space)
        assertEquals("Peur d'oublier le rendez-vous", db.selfControl().journal(1)?.thought)
        val m = db.selfControl().messages().single()
        assertEquals("540-720", m.windows)
        assertEquals(FloatDisplay.BANNIERE_NOTIFICATION, m.display)
        assertEquals(7 * 60 + 30, settings.value.dayStartMin)
        assertEquals(3, settings.value.floatingMaxPerDay)
        assertTrue("l'accueil ne doit pas être rejoué", settings.value.onboardingDone)
        // Les nouveaux éléments reçoivent des identifiants libres.
        val newId = db.tasks().upsert(TaskEntity(title = "Après restauration"))
        assertTrue(newId > tasks.maxOf { it.id })
    }

    @Test
    fun weightAndLabResultsAreBackedUpAndRestored() = runBlocking {
        val repo = MeasuresRepository(db)
        db.measures().upsertWeight(WeightEntity(day = 100, kg = 72.4, note = "matin"))
        val test = repo.saveTest(LabTestEntity(name = "Ferritine", unit = "µg/L", refLow = 20.0, refHigh = 200.0))
        val panel = repo.savePanel(LabPanelEntity(day = 100, lab = "Labo"), listOf(LabResultEntity(panelId = 0, testId = test, value = 15.0, refLow = 20.0, refHigh = 200.0)))

        val manager = BackupManager(ctx, db, settings, null, null, null, JvmCipher())
        val file = manager.create(password)
        db.clearAllTables()

        val (summary, json) = manager.open(file, password)
        assertTrue(summary.describe(), summary.describe().contains("pesées") && summary.describe().contains("résultats d'analyses"))
        assertEquals(1, summary.counts["lab_results"])
        manager.restore(json)

        assertEquals(72.4, db.measures().weights().single().kg, 0.0)
        assertEquals("matin", db.measures().weights().single().note)
        val restored = db.measures().test(test)!!
        assertEquals(200.0, restored.refHigh!!, 0.0)
        assertEquals("Labo", db.measures().panel(panel)!!.lab)
        assertEquals(listOf(15.0), db.measures().resultsOf(panel).map { it.value })
    }

    @Test
    fun olderBackupWithoutNewColumnsGetsDefaultsAndNewerBackupIsRefused() = runBlocking {
        assertEquals("chaque migration doit avoir son équivalent pour les sauvegardes", AppDatabase.VERSION, BackupData.UPGRADES_TO)
        db.selfControl().upsertMessage(FloatingMessageEntity(text = "Pause", category = "Calme", timeMinutes = 600, jitterMin = 20))
        db.selfControl().upsertMessage(FloatingMessageEntity(text = "Eau", category = "Santé", timeMinutes = 900))
        val root = JSONObject(BackupData.dump(db, null, "test")).put("dbVersion", 1)
        // Simule une sauvegarde faite en version 1, sans les colonnes des plages horaires.
        val rows = root.getJSONObject("data").getJSONArray("floating_messages")
        for (i in 0 until rows.length()) listOf("windows", "intervalMin", "randomize", "display").forEach { rows.getJSONObject(i).remove(it) }
        root.getJSONObject("data").put("table_disparue", org.json.JSONArray().put(JSONObject().put("x", 1)))
        db.clearAllTables()
        BackupData.restore(db, root.toString(), null)
        val (pause, eau) = db.selfControl().messages().sortedBy { it.id }
        assertEquals("Pause", pause.text)
        assertEquals("600-620", pause.windows)
        assertEquals("900", eau.windows)
        assertEquals(FloatDisplay.BANNIERE, eau.display)
        assertTrue(eau.randomize)
        assertEquals(0, eau.intervalMin)

        val newer = JSONObject(root.toString()).put("dbVersion", 99)
        db.tasks().upsert(TaskEntity(title = "Conservée"))
        assertFails("plus récente") { BackupData.restore(db, newer.toString(), null) }
        assertEquals(listOf("Conservée"), db.tasks().openTasks().map { it.title })
    }

    @Test
    fun version2BackupGetsTheMenuAndVersion3KeepsExperiencesKitAndResumeNotes() = runBlocking {
        val taskId = db.tasks().upsert(TaskEntity(title = "Rapport", resumeNote = "Relire la partie 2", resumeAt = 5L))
        db.activation().upsertActivity(fr.mycopilot.app.data.db.ActivityEntity(title = "Balade", minutes = 15))
        db.activation().upsertExperience(fr.mycopilot.app.data.db.ExperienceEntity(title = "Balade", expectedPleasure = 2, actualPleasure = 6, status = fr.mycopilot.app.data.db.ExperienceStatus.VECUE))
        db.activation().upsertLauncher(fr.mycopilot.app.data.db.TaskLauncherEntity(taskId = taskId, kind = fr.mycopilot.app.data.db.LauncherKind.LIEN, target = "https://docs.aws.amazon.com"))
        db.activation().upsertStarterLog(fr.mycopilot.app.data.db.StarterLogEntity(taskId = taskId, reason = fr.mycopilot.app.data.db.BlockReason.TROP_GROS, remedy = fr.mycopilot.app.data.db.Remedy.DECOUPER, minutes = 5))
        val json = BackupData.dump(db, null, "test")
        assertTrue(BackupData.inspect(json, AppDatabase.VERSION).describe().contains("1 expériences prévu / vécu"))

        // Version 3 : tout revient à l'identique.
        db.clearAllTables()
        BackupData.restore(db, json, null)
        assertEquals("Relire la partie 2", db.tasks().get(taskId)!!.resumeNote)
        assertEquals(listOf("Balade"), db.activation().activities().map { it.title })
        assertEquals(6, db.activation().experiences().single().actualPleasure)
        assertEquals("https://docs.aws.amazon.com", db.activation().launchers(taskId).single().target)

        // Sauvegarde de version 2 : pas de nouvelles tables ni de note de reprise ; le menu de départ est ajouté.
        val v2 = JSONObject(json).put("dbVersion", 2)
        val data = v2.getJSONObject("data")
        listOf("activities", "experiences", "task_launchers", "starter_logs").forEach { data.remove(it) }
        val tasks = data.getJSONArray("tasks")
        for (i in 0 until tasks.length()) { tasks.getJSONObject(i).remove("resumeNote"); tasks.getJSONObject(i).remove("resumeAt") }
        db.clearAllTables()
        BackupData.restore(db, v2.toString(), null)
        val t = db.tasks().get(taskId)!!
        assertEquals("Rapport", t.title)
        assertEquals("", t.resumeNote)
        assertEquals(null, t.resumeAt)
        assertEquals(fr.mycopilot.app.data.Seed.activities.size, db.activation().activities().size)
        assertTrue(db.activation().experiences().isEmpty())
    }

    @Test
    fun weeklyAutomaticBackupWritesEncryptedFilesAndKeepsTheLatest() = runBlocking {
        db.tasks().upsert(TaskEntity(title = "Préparer la réunion"))
        val target = MemTarget()
        var now = 1_760_000_000_000L
        val manager = BackupManager(ctx, db, settings, null, null, null, JvmCipher(), targetFor = { target }, now = { now })

        assertNull("rien tant que ce n'est pas configuré", manager.runAuto())
        manager.setFolder(android.net.Uri.parse("content://test/tree/backups"))
        manager.setPassword(password)
        manager.setKeep(2)
        manager.setEnabled(true)
        val stored = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse("mot de passe jamais en clair", stored.contains("secrète"))

        assertTrue(manager.isDue())
        val first = manager.runAuto()
        assertNotNull(first)
        assertEquals(now, manager.state.value.lastAt)
        assertFalse("pas deux fois dans la semaine", manager.isDue(now + 3 * 86_400_000L))
        now += 2 * 86_400_000L
        assertNull(manager.runAuto())

        repeat(3) {
            now += BackupManager.WEEK_MS
            assertNotNull(manager.runAuto())
        }
        assertEquals("seules les 2 plus récentes sont gardées", 2, target.files.size)
        assertFalse(target.files.containsKey(first))

        // Un fichier automatique se restaure avec le mot de passe choisi.
        val latest = target.files.keys.max()
        assertTrue(latest.startsWith(BackupManager.PREFIX) && latest.endsWith(".mcb"))
        val (summary, _) = manager.open(target.files.getValue(latest), password)
        assertEquals(1, summary.counts["tasks"])

        manager.forget()
        assertFalse(manager.state.value.enabled)
        assertFalse(manager.state.value.hasPassword)
    }

    private fun assertFails(expected: String, block: () -> Unit) {
        try {
            block()
            fail("BackupException attendue")
        } catch (e: BackupException) {
            assertTrue("« ${e.message} »", e.message.orEmpty().contains(expected))
        }
    }
}
