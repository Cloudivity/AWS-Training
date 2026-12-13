package fr.mycopilot.app.domain

import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.data.db.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Cas concrets du §21 et du §15 du cahier des spécifications. */
class VoiceCommandParserTest {
    // Mardi 15 décembre 2026
    private val today = LocalDate.of(2026, 12, 15)
    private val ctx = ParserContext(today, projectNames = listOf("Citrix", "IBM ELM", "DAT-G"))

    @Test fun checkInFromWords() {
        val p = VoiceCommandParser.parse("Fatigue huit, sommeil cinq, concentration quatre", ctx).single() as CheckInProposal
        assertEquals(8, p.values[CheckField.FATIGUE])
        assertEquals(5, p.values[CheckField.SOMMEIL])
        assertEquals(4, p.values[CheckField.CONCENTRATION])
    }

    @Test fun checkInSleepHours() {
        val p = VoiceCommandParser.parse("sommeil 6 h, énergie 7/10", ctx).single() as CheckInProposal
        assertEquals(6f, p.sleepHours)
        assertEquals(7, p.values[CheckField.ENERGIE])
        assertNull(p.values[CheckField.SOMMEIL])
    }

    @Test fun journalWithTension() {
        val p = VoiceCommandParser.parse("J'ai parlé trop fort en réunion ; tension six", ctx).single() as JournalProposal
        assertEquals(6, p.tension)
        assertEquals("Réunion", p.context)
        assertEquals("J'ai parlé trop fort en réunion", p.text)
    }

    @Test fun expenseWithAmountCategoryAndDate() {
        val p = VoiceCommandParser.parse("Dépense 45 euros courses aujourd'hui", ctx).single() as ExpenseProposal
        assertEquals(45.0, p.amount!!, 0.001)
        assertEquals("EUR", p.currency)
        assertEquals("Courses", p.category)
        assertEquals(today, p.date)
    }

    @Test fun expenseWithoutCurrencyIsNotGuessed() {
        val p = VoiceCommandParser.parse("Dépense 12,50 pharmacie", ctx).single() as ExpenseProposal
        assertEquals(12.5, p.amount!!, 0.001)
        assertNull(p.currency)
        assertTrue(p.warnings.any { it.contains("Devise") })
    }

    @Test fun recurringReminder() {
        val p = VoiceCommandParser.parse("Tous les mardis et jeudis, rappelle-moi de laisser parler les autres à 9 h 30", ctx).single() as ReminderRuleProposal
        assertEquals(setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), p.days)
        assertEquals(LocalTime.of(9, 30), p.time)
        assertEquals("Laisser parler les autres", p.message)
    }

    @Test fun ideaForProject() {
        val p = VoiceCommandParser.parse("Ajoute une idée au projet Citrix : vérifier les droits SQL", ctx).single() as NoteProposal
        assertTrue(p.idea)
        assertEquals("Citrix", p.projectName)
        assertTrue(p.projectFound)
        assertEquals("Vérifier les droits SQL", p.text)
    }

    @Test fun pomodoroOnProject() {
        val p = VoiceCommandParser.parse("Lance un Pomodoro de 25 minutes sur le DAT-G.", ctx).single() as FocusProposal
        assertEquals(25, p.minutes)
        assertEquals("DAT-G", p.projectName)
    }

    @Test fun focusControl() {
        val p = VoiceCommandParser.parse("mets le pomodoro en pause", ctx).single() as FocusControlProposal
        assertEquals(FocusAction.PAUSE, p.action)
    }

    @Test fun captureExampleThursday() {
        val p = VoiceCommandParser.parse("Penser à demander le retour SQL à mon collègue jeudi", ctx).single() as TaskProposal
        assertEquals("Demander le retour SQL à mon collègue", p.title)
        assertEquals(LocalDate.of(2026, 12, 17), p.dueDate)
        assertEquals(Space.TRAVAIL, p.space)
    }

    @Test fun threeIntentsKeepTheirSpaces() {
        val ps = VoiceCommandParser.parse(
            "Je dois préparer mon rendez-vous médical, terminer le DAT et reprendre mes révisions AWS cette semaine.", ctx,
        ).map { it as TaskProposal }
        assertEquals(3, ps.size)
        assertEquals(listOf("Préparer mon rendez-vous médical", "Terminer le DAT", "Reprendre mes révisions AWS"), ps.map { it.title })
        assertEquals(listOf(Space.SANTE, Space.TRAVAIL, Space.ETUDES), ps.map { it.space })
        assertEquals(LocalDate.of(2026, 12, 18), ps.first().dueDate)
    }

    @Test fun videoWithReviewReminder() {
        val p = VoiceCommandParser.parse("Ajoute cette vidéo S3 dans AWS / Maarek ; rappelle-moi de la revoir vendredi", ctx).single() as VideoProposal
        assertEquals("Maarek", p.collection)
        assertEquals("AWS", p.tags)
        assertEquals(LocalDate.of(2026, 12, 18), p.reviewDate)
    }

    @Test fun dayMode() {
        val p = VoiceCommandParser.parse("Passe en mode journée allégée", ctx).single() as DayModeProposal
        assertEquals(DayContext.ALLEGEE, p.context)
    }

    @Test fun eventWithTime() {
        val p = VoiceCommandParser.parse("Rendez-vous dentiste jeudi à 10 h", ctx).single() as EventProposal
        assertEquals(LocalTime.of(10, 0), p.time)
        assertEquals(LocalDate.of(2026, 12, 17), p.date)
        assertEquals("Rendez-vous dentiste", p.title)
        assertEquals(Space.SANTE, p.space)
    }

    @Test fun sameWeekdayIsFlaggedAsAmbiguous() {
        val p = VoiceCommandParser.parse("Appeler le garage mardi", ctx).single() as TaskProposal
        assertEquals(today, p.dueDate)
        assertTrue(p.warnings.any { it.contains("confirmer") })
    }

    @Test fun freeDictationGoesToInbox() {
        val p = VoiceCommandParser.parse("Une pensée sur le livre de ce matin", ctx).single()
        assertTrue(p is InboxProposal)
    }

    @Test fun multipleSentencesGiveMultipleProposals() {
        val ps = VoiceCommandParser.parse("Appeler le garage demain. Idée : un tableau des certifications", ctx)
        assertEquals(2, ps.size)
        assertTrue(ps[0] is TaskProposal)
        assertTrue(ps[1] is NoteProposal)
    }

    @Test fun numbersInLetters() {
        assertEquals(45.0, FrenchText.parseNumber("quarante-cinq")!!, 0.0)
        assertEquals(71.0, FrenchText.parseNumber("soixante et onze")!!, 0.0)
        assertEquals(98.0, FrenchText.parseNumber("quatre-vingt-dix-huit")!!, 0.0)
        assertNotNull(FrenchText.findTime("rendez-vous a neuf heures trente"))
        assertNull(FrenchText.findDate("le 12 septembre".replace("12", "douze").let { "x sept" }, LocalDate.of(2026, 1, 1)))
    }
}
