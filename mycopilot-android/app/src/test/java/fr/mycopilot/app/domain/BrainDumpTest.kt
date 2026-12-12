package fr.mycopilot.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Vide-tête : découpage d'une dictée sans ponctuation et suggestions de rangement. */
class BrainDumpTest {
    // Mardi 15 décembre 2026
    private val today = LocalDate.of(2026, 12, 15)
    private val ctx = ParserContext(today, projectNames = listOf("Citrix", "DAT-G"))

    @Test fun splitsOnPunctuationAndLines() {
        assertEquals(
            listOf("Appeler le garage", "Acheter du pain et du lait", "Il faut que je rappelle maman", "Idée : un podcast"),
            BrainDump.split("Appeler le garage. Acheter du pain et du lait ; il faut que je rappelle maman\nidée : un podcast"),
        )
    }

    @Test fun splitsUnpunctuatedDictationOnSpokenConnectors() {
        assertEquals(
            listOf("Appeler le garage", "Réserver le resto", "Répondre au mail de Paul"),
            BrainDump.split("appeler le garage et puis réserver le resto ensuite répondre au mail de Paul"),
        )
    }

    @Test fun splitsOnLeadPhrasesWithoutPunctuation() {
        assertEquals(
            listOf("Rappeler maman", "Je dois finir le DAT", "J'ai peur de rater l'examen AWS"),
            BrainDump.split("euh rappeler maman je dois finir le DAT j'ai peur de rater l'examen AWS"),
        )
    }

    @Test fun keepsObjectsTogetherButSplitsActions() {
        assertEquals(listOf("Acheter du pain et du lait"), BrainDump.split("acheter du pain et du lait"))
        assertEquals(listOf("Appeler le garage", "Acheter du lait"), BrainDump.split("appeler le garage et acheter du lait"))
        assertEquals(listOf("Envoyer le devis", "Relancer Paul"), BrainDump.split("envoyer le devis, relancer Paul"))
    }

    @Test fun doesNotCutInsideASentence() {
        assertEquals(listOf("Ce que je dois faire c'est ranger le garage"), BrainDump.split("ce que je dois faire c'est ranger le garage"))
        assertEquals(listOf("Il faut penser à arroser les plantes"), BrainDump.split("il faut penser à arroser les plantes"))
    }

    @Test fun understandsSpokenPunctuationAndFillers() {
        assertEquals(
            listOf("Appeler Paul", "Envoyer le devis", "Idée faire un podcast"),
            BrainDump.split("appeler Paul virgule envoyer le devis à la ligne idée faire un podcast"),
        )
        assertEquals(listOf("Appeler le garage"), BrainDump.split("bon alors euh appeler le garage voilà"))
        assertTrue(BrainDump.split("euh… bon").isEmpty())
    }

    @Test fun removesImmediateDuplicates() {
        assertEquals(listOf("Appeler Paul"), BrainDump.split("appeler Paul. Appeler Paul"))
    }

    @Test fun stopPhraseEndsChainedDictation() {
        assertEquals("Acheter du pain" to true, BrainDump.stripStop("Acheter du pain et voilà c'est tout"))
        assertEquals("" to true, BrainDump.stripStop("C'est tout"))
        assertEquals("" to true, BrainDump.stripStop("terminé."))
        assertEquals("Le dossier est fini" to false, BrainDump.stripStop("Le dossier est fini"))
        assertEquals("C'est tout ce que je sais" to false, BrainDump.stripStop("C'est tout ce que je sais"))
    }

    @Test fun suggestsTaskWithDueDateLikeVoiceTaskEntry() {
        val s = BrainDump.suggest("Il faut que je rappelle le garage demain à 14 h", ctx)
        assertEquals(DumpKind.TACHE, s.kind)
        val t = s.tasks.single()
        assertEquals(today.plusDays(1), t.dueDate)
        assertEquals(LocalTime.of(14, 0), t.dueTime)
        assertFalse(t.title.lowercase().contains("demain"))
    }

    @Test fun suggestsAppointment() {
        val s = BrainDump.suggest("Rendez-vous chez le dentiste jeudi à 10 h", ctx)
        assertEquals(DumpKind.RDV, s.kind)
        assertEquals(LocalDate.of(2026, 12, 17), s.event!!.date)
        assertEquals(LocalTime.of(10, 0), s.event!!.time)
    }

    @Test fun suggestsShoppingAndExtractsItems() {
        assertEquals(DumpKind.COURSES, BrainDump.suggest("Acheter du pain et du lait", ctx).kind)
        assertEquals(DumpKind.COURSES, BrainDump.suggest("il n'y a plus de café", ctx).kind)
        assertEquals(listOf("Pain", "Lait"), BrainDump.shoppingItems("Acheter du pain et du lait"))
        assertEquals(listOf("Piles AA", "Huile", "Lessive"), BrainDump.shoppingItems("Penser à acheter des piles AA, de l'huile et de la lessive"))
        assertEquals(listOf("Café"), BrainDump.shoppingItems("il n'y a plus de café"))
        // Un achat daté reste une tâche
        assertEquals(DumpKind.TACHE, BrainDump.suggest("Acheter le cadeau de Léa avant samedi", ctx).kind)
    }

    @Test fun suggestsWorryIdeaAndNote() {
        assertEquals(DumpKind.SOUCI, BrainDump.suggest("J'ai peur de rater l'examen AWS", ctx).kind)
        assertEquals(DumpKind.SOUCI, BrainDump.suggest("Le budget de janvier m'inquiète, ça me stresse", ctx).kind)
        assertEquals(DumpKind.IDEE, BrainDump.suggest("Idée : faire un podcast", ctx).kind)
        assertEquals(DumpKind.IDEE, BrainDump.suggest("Et si on partait en Bretagne au printemps", ctx).kind)
        assertEquals(DumpKind.NOTE, BrainDump.suggest("Je me demande si le projet Citrix va aboutir", ctx).kind)
    }

    @Test fun otherIntentsGoThroughTheAssistant() {
        val s = BrainDump.suggest("Dépense 45 euros courses aujourd'hui", ctx)
        assertEquals(DumpKind.ASSISTANT, s.kind)
        assertTrue(s.other is ExpenseProposal)
    }

    @Test fun unknownStaysToClarify() {
        assertEquals(DumpKind.A_TRIER, BrainDump.suggest("Le dossier CAF", ctx).kind)
        assertEquals(DumpKind.TACHE, BrainDump.suggest("Rendez-vous dentiste", ctx).kind)
    }

    @Test fun voiceCommandOpensBrainDump() {
        val p = VoiceCommandParser.parse("Vider ma tête", ctx).single() as BrainDumpProposal
        assertEquals("", p.text)
        val q = VoiceCommandParser.parse("J'ai besoin de vider ma tête : appeler Paul et réserver le train", ctx).single() as BrainDumpProposal
        assertEquals("appeler Paul et réserver le train", q.text)
        assertTrue(VoiceCommandParser.parse("Lance le vide-tête", ctx).single() is BrainDumpProposal)
    }
}
