package com.neurocompass.app.core

import com.neurocompass.app.data.BrainNote
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.Task
import com.neurocompass.app.data.UserProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BrainDumpTest {
    @Test
    fun `une ligne une pensee`() {
        assertEquals(listOf("Appeler le plombier", "Idée DAT-G", "Acheter du pain"), BrainDump.splitLines("Appeler le plombier\n\n- Idée DAT-G\n• Acheter du pain  "))
        assertTrue(BrainDump.splitLines("   \n  ").isEmpty())
    }

    @Test
    fun `titre nettoye des formules de rappel`() {
        assertEquals("Appeler le plombier", BrainDump.cleanTitle("penser à appeler le plombier."))
        assertEquals("Envoyer le devis", BrainDump.cleanTitle("Il faut envoyer le devis"))
        assertEquals("Réserver le restaurant", BrainDump.cleanTitle("ne pas oublier de réserver le restaurant"))
        assertEquals("Idée pour le DAT-G", BrainDump.cleanTitle("idée pour le DAT-G"))
    }

    @Test
    fun `suggestion de tache et de decoupage`() {
        val d = BrainDump.suggestTask("Penser à lire 60 pages de DAT-G", Sphere.PRO)
        assertEquals("Lire 60 pages de DAT-G", d.title)
        assertTrue(d.firstStep.isNotBlank())
        assertTrue(d.isProfessional)
        assertEquals(listOf("Appeler le plombier", "Réserver le restaurant"), BrainDump.suggestSplit("appeler le plombier et réserver le restaurant"))
        assertEquals(listOf("Acheter pain et lait"), BrainDump.suggestSplit("acheter pain et lait"))
        assertEquals(listOf("Mail à Paul", "Relire la note"), BrainDump.suggestSplit("mail à Paul; relire la note"))
    }
}

class BackupCryptoTest {
    private val snapshot = DataSnapshot(
        exportedAt = "2026-11-19T08:00:00Z",
        appVersion = "1.2.0",
        includesHealthData = true,
        profile = UserProfile(displayName = "Moi", onboardingDone = true),
        checkIns = listOf(DailyCheckIn(epochDay = 20_000, fatigue = 7, note = "nuit moyenne")),
        tasks = listOf(Task(id = 3, title = "Synthèse DAT-G", recurrence = Recurrence.HEBDOMADAIRE)),
        brainNotes = listOf(BrainNote(id = 1, text = "Appeler le plombier", sphere = Sphere.PERSO, createdAt = 5)),
    )

    @Test
    fun `aller-retour chiffre`() {
        val sealed = BackupCrypto.seal(snapshot, "mot de passe solide".toCharArray())
        assertFalse("rien en clair", String(sealed, Charsets.ISO_8859_1).contains("plombier"))
        val opened = BackupCrypto.open(sealed, "mot de passe solide".toCharArray())
        assertEquals(snapshot, opened)
    }

    @Test
    fun `mauvais mot de passe, fichier etranger, fichier altere`() {
        val sealed = BackupCrypto.seal(snapshot, "mot de passe solide".toCharArray())
        expect(BackupException.Reason.WRONG_PASSWORD) { BackupCrypto.open(sealed, "autre mot de passe".toCharArray()) }
        expect(BackupException.Reason.NOT_A_BACKUP) { BackupCrypto.open("bonjour, ceci n'est pas une sauvegarde".toByteArray(), "x".toCharArray()) }
        val tampered = sealed.copyOf().also { it[it.size - 5] = (it[it.size - 5].toInt() xor 1).toByte() }
        expect(BackupException.Reason.WRONG_PASSWORD) { BackupCrypto.open(tampered, "mot de passe solide".toCharArray()) }
        val header = sealed.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }
        expect(BackupException.Reason.WRONG_PASSWORD) { BackupCrypto.open(header, "mot de passe solide".toCharArray()) }
    }

    @Test
    fun `chiffrement bas niveau`() {
        val data = ByteArray(1000) { it.toByte() }
        val enc = BackupCrypto.encrypt(data, "abcdefgh".toCharArray(), iterations = 10_000)
        assertArrayEquals(data, BackupCrypto.decrypt(enc, "abcdefgh".toCharArray()))
    }

    @Test
    fun `export sans sante retire le vide-tete`() {
        assertTrue(Exporter.withoutHealthData(snapshot).brainNotes.isEmpty())
    }

    private fun expect(reason: BackupException.Reason, block: () -> Unit) {
        try {
            block()
            fail("exception attendue : $reason")
        } catch (e: BackupException) {
            assertEquals(reason, e.reason)
        }
    }
}
