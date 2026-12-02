package fr.memovocal.donnees

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DepotEnregistrementsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun nouveau(depot: DepotEnregistrements, creeLe: Long, titre: String): Enregistrement {
        val (id, fichier) = depot.nouveauFichier(creeLe)
        fichier.writeBytes(ByteArray(10))
        return Enregistrement(id, titre, creeLe, 5_000, fichier.name, 10).also { depot.ajouter(it) }
    }

    @Test
    fun `ajout, tri, modification, relecture et suppression`() {
        val dossier = temp.newFolder("enregistrements")
        val depot = DepotEnregistrements(dossier)
        val ancien = nouveau(depot, 1_000_000L, "Ancien")
        val recent = nouveau(depot, 2_000_000L, "Récent")
        assertEquals(listOf("Récent", "Ancien"), depot.enregistrements.value.map { it.titre })

        depot.modifier(ancien.id) {
            it.copy(
                transcription = Transcription("fr", "vosk-model-small-fr-0.22", listOf(Segment(0, "Bonjour.")), 3L),
                resume = Resume("COURT", "Un salut.", "claude-opus-5-5", 4L),
            )
        }

        // Un nouveau dépôt relit les mêmes fichiers.
        val relu = DepotEnregistrements(dossier).apply { charger() }
        val e = relu.obtenir(ancien.id)!!
        assertEquals("Bonjour.", e.transcription!!.texte)
        assertEquals("Un salut.", e.resume!!.texte)
        assertEquals(2, relu.enregistrements.value.size)

        relu.supprimer(recent.id)
        assertNull(relu.obtenir(recent.id))
        assertFalse(File(dossier, recent.fichierAudio).exists())
        assertFalse(File(dossier, "${recent.id}.json").exists())
        assertTrue(File(dossier, ancien.fichierAudio).exists())
    }

    @Test
    fun `fichiers de metadonnees illisibles ignores`() {
        val dossier = temp.newFolder("enregistrements")
        File(dossier, "casse.json").writeText("{ pas valide")
        val depot = DepotEnregistrements(dossier).apply { charger() }
        assertTrue(depot.enregistrements.value.isEmpty())
    }

    @Test
    fun `identifiants uniques`() {
        val depot = DepotEnregistrements(temp.newFolder("e"))
        val ids = (1..50).map { depot.nouveauFichier(1_000L).first }.toSet()
        assertTrue(ids.size > 45)
    }
}
