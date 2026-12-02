package fr.memovocal.transcription

import fr.memovocal.donnees.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyseVoskTest {

    @Test
    fun `resultat avec mots horodates donne un segment mis en forme`() {
        val json = """
            {
              "result" : [
                {"conf" : 1.0, "end" : 1.11, "start" : 0.87, "word" : "bonjour"},
                {"conf" : 0.9, "end" : 1.50, "start" : 1.20, "word" : "tout"},
                {"conf" : 0.9, "end" : 1.80, "start" : 1.52, "word" : "le"},
                {"conf" : 0.9, "end" : 2.10, "start" : 1.85, "word" : "monde"}
              ],
              "text" : "bonjour tout le monde"
            }
        """.trimIndent()
        assertEquals(listOf(Segment(870, "Bonjour tout le monde.")), AnalyseVosk.segments(json))
    }

    @Test
    fun `une longue pause coupe le segment`() {
        val json = """
            {"result":[
              {"start":0.5,"end":0.9,"word":"premier"},
              {"start":1.0,"end":1.4,"word":"point"},
              {"start":4.0,"end":4.5,"word":"second"},
              {"start":4.6,"end":5.0,"word":"point"}
            ],"text":"premier point second point"}
        """.trimIndent()
        val segments = AnalyseVosk.segments(json, decalageMs = 10_000)
        assertEquals(listOf(Segment(10_500, "Premier point."), Segment(14_000, "Second point.")), segments)
    }

    @Test
    fun `les segments trop longs sont decoupes`() {
        val mots = (0 until 80).joinToString(",") { i -> """{"start":${i * 0.3},"end":${i * 0.3 + 0.2},"word":"mot$i"}""" }
        val segments = AnalyseVosk.segments("""{"result":[$mots],"text":""}""")
        assertEquals(3, segments.size)
        assertTrue(segments.all { it.texte.split(" ").size <= 35 })
        assertEquals(0L, segments[0].debutMs)
    }

    @Test
    fun `mots inconnus et resultats vides sont ignores`() {
        assertEquals(emptyList<Segment>(), AnalyseVosk.segments("""{"text" : ""}"""))
        assertEquals(emptyList<Segment>(), AnalyseVosk.segments("pas du json"))
        val json = """{"result":[{"start":0.1,"end":0.2,"word":"[unk]"},{"start":0.3,"end":0.5,"word":"oui"}],"text":"[unk] oui"}"""
        assertEquals(listOf(Segment(300, "Oui.")), AnalyseVosk.segments(json))
    }

    @Test
    fun `resultat sans detail des mots`() {
        assertEquals(listOf(Segment(0, "Il fait beau.")), AnalyseVosk.segments("""{"text" : "il fait beau"}"""))
    }

    @Test
    fun `mise en forme`() {
        assertEquals("Été chaud.", AnalyseVosk.mettreEnForme("été chaud"))
        assertEquals("Vraiment ?", AnalyseVosk.mettreEnForme("vraiment ?"))
        assertEquals("", AnalyseVosk.mettreEnForme("  "))
    }
}
