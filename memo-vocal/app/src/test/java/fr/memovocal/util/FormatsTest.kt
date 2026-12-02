package fr.memovocal.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {

    @Test
    fun durees() {
        assertEquals("00:00", Formats.duree(0))
        assertEquals("01:15", Formats.duree(75_000))
        assertEquals("1:02:03", Formats.duree(3_723_000))
        assertEquals("45 s", Formats.dureeLongue(45_000))
        assertEquals("3 min 05 s", Formats.dureeLongue(185_000))
        assertEquals("1 h 02 min", Formats.dureeLongue(3_723_000))
    }

    @Test
    fun tailles() {
        assertEquals("512 o", Formats.taille(512))
        assertEquals("2 Ko", Formats.taille(1_536))
        assertEquals("1,5 Mo", Formats.taille(1_500_000))
    }

    @Test
    fun `nom de fichier sur`() {
        assertEquals("Réunion 2_3 _ budget_", Formats.nomFichier("Réunion 2/3 : budget?"))
        assertEquals("enregistrement", Formats.nomFichier("   "))
    }
}
