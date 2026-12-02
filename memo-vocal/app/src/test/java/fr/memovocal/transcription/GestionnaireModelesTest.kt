package fr.memovocal.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GestionnaireModelesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun zip(vararg entrees: Pair<String, String?>): File {
        val f = temp.newFile("modele.zip")
        ZipOutputStream(f.outputStream()).use { z ->
            entrees.forEach { (nom, contenu) ->
                z.putNextEntry(ZipEntry(nom))
                contenu?.let { z.write(it.toByteArray()) }
                z.closeEntry()
            }
        }
        return f
    }

    @Test
    fun `installe une archive Vosk avec dossier racine`() {
        val gestionnaire = GestionnaireModeles(temp.newFolder("modeles"), temp.newFolder("cache"))
        val langue = LangueTranscription.FRANCAIS
        assertFalse(gestionnaire.estInstalle(langue))
        gestionnaire.installerDepuisZip(
            langue,
            zip(
                "${langue.modele}/" to null,
                "${langue.modele}/am/final.mdl" to "modele",
                "${langue.modele}/conf/model.conf" to "--sample-frequency=16000",
                "${langue.modele}/graph/HCLr.fst" to "graphe",
            ),
        )
        assertTrue(gestionnaire.estInstalle(langue))
        assertEquals(setOf(langue), gestionnaire.installes.value)
        val dossier = gestionnaire.dossierModele(langue)
        assertEquals("modele", File(dossier, "am/final.mdl").readText())
        assertTrue(gestionnaire.tailleInstallee(langue) > 0)

        gestionnaire.supprimer(langue)
        assertFalse(gestionnaire.estInstalle(langue))
        assertFalse(dossier.exists())
    }

    @Test
    fun `refuse une archive qui sort du dossier`() {
        val gestionnaire = GestionnaireModeles(temp.newFolder("modeles"), temp.newFolder("cache"))
        try {
            gestionnaire.installerDepuisZip(LangueTranscription.ANGLAIS, zip("../../evasion.txt" to "x"))
            fail("Une exception était attendue")
        } catch (e: IOException) {
            // attendu
        }
        assertFalse(File(temp.root, "evasion.txt").exists())
        assertFalse(gestionnaire.estInstalle(LangueTranscription.ANGLAIS))
    }

    @Test
    fun `refuse une archive sans modele`() {
        val gestionnaire = GestionnaireModeles(temp.newFolder("modeles"), temp.newFolder("cache"))
        try {
            gestionnaire.installerDepuisZip(LangueTranscription.ESPAGNOL, zip("lisezmoi.txt" to "rien"))
            fail("Une exception était attendue")
        } catch (e: IOException) {
            // attendu
        }
        assertFalse(gestionnaire.estInstalle(LangueTranscription.ESPAGNOL))
    }
}
