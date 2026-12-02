package fr.memovocal.ui

import fr.memovocal.ui.composants.BlocMarkdown
import fr.memovocal.ui.composants.Markdown
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {

    @Test
    fun `titres, puces et paragraphes`() {
        val source = """
            ## Synthèse
            Une réunion sur le budget
            qui a duré une heure.

            ## Points clés
            - Budget **validé**
              - Sous-point
            1. Premier
        """.trimIndent()
        assertEquals(
            listOf(
                BlocMarkdown.Titre("Synthèse"),
                BlocMarkdown.Paragraphe("Une réunion sur le budget qui a duré une heure."),
                BlocMarkdown.Titre("Points clés"),
                BlocMarkdown.Puce("Budget **validé**", 0),
                BlocMarkdown.Puce("Sous-point", 1),
                BlocMarkdown.Puce("1. Premier", 0),
            ),
            Markdown.analyser(source),
        )
    }

    @Test
    fun `gras et italique`() {
        val texte = Markdown.enLigne("Un **mot** et *un autre*")
        assertEquals("Un mot et un autre", texte.text)
        assertEquals(2, texte.spanStyles.size)
    }
}
