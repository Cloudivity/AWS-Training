package com.neurocompass.app.core

import com.neurocompass.app.data.ActivityExperience
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitPlan
import com.neurocompass.app.data.PlanDay
import com.neurocompass.app.data.RevisionCard
import com.neurocompass.app.data.Task
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AdaptiveEngineTest {

    private val today = 20_000L
    private fun input(checkIn: DailyCheckIn? = null, tasks: List<Task> = emptyList(), now: Int = 9 * 60, type: DayType = DayType.TELETRAVAIL) =
        AdaptiveEngine.Input(today = today, nowMinutes = now, dayType = type, checkIn = checkIn, tasks = tasks)

    @Test
    fun `sans check-in le mode doux est propose par defaut et chaque suggestion a une raison`() {
        val d = AdaptiveEngine.decide(input(tasks = listOf(Task(id = 1, title = "Écrire le rapport"))))
        assertEquals(DayMode.PROGRESSION_DOUCE, d.mode)
        assertTrue("R-DEFAUT" in d.firedRules)
        assertTrue(d.suggestions.isNotEmpty())
        d.suggestions.forEach { assertTrue("EF-06 : raison exposée", it.reason.isNotBlank()) }
        assertEquals(d.suggestions.first(), d.nextAction)
    }

    @Test
    fun `mauvaise nuit declaree donne Preservation`() {
        val d = AdaptiveEngine.decide(input(DailyCheckIn(epochDay = today, sleepQuality = 1, fatigue = 4)))
        assertEquals(DayMode.PRESERVATION, d.mode)
    }

    @Test
    fun `bonne disponibilite donne Consolidation sans dette de productivite`() {
        val tasks = (1..6).map { Task(id = it.toLong(), title = "T$it", durationMinutes = 90) }
        val d = AdaptiveEngine.decide(input(DailyCheckIn(epochDay = today, fatigue = 2, motivation = 7, attention = 8), tasks))
        assertEquals(DayMode.CONSOLIDATION, d.mode)
        assertTrue("RA-05" in d.firedRules)
        val taskSuggestions = d.suggestions.filter { it.kind == SuggestionKind.TACHE }
        assertTrue(taskSuggestions.size <= 2)
        taskSuggestions.forEach { assertTrue(it.minutes!! in 25..45) }
    }

    @Test
    fun `le mode reste modifiable par l utilisateur`() {
        val d = AdaptiveEngine.decide(input(DailyCheckIn(epochDay = today, fatigue = 9)).copy(manualMode = DayMode.CONSOLIDATION))
        assertEquals(DayMode.PRESERVATION, d.suggestedMode)
        assertEquals(DayMode.CONSOLIDATION, d.mode)
        assertTrue(d.modeIsManual)
    }

    @Test
    fun `une tache bloquee est reduite et proposee avec demarrage guide`() {
        val t = Task(id = 7, title = "lire 60 pages de DAT-G", postponeCount = 3)
        val d = AdaptiveEngine.decide(input(tasks = listOf(t)))
        val s = d.nextAction!!
        assertEquals("RA-02", s.ruleId)
        assertEquals(2, s.minutes)
        assertTrue("RA-02" in d.firedRules)
    }

    @Test
    fun `une detresse signalee arrete la productivite et propose de l aide`() {
        val d = AdaptiveEngine.decide(input(DailyCheckIn(epochDay = today, distress = true), listOf(Task(id = 1, title = "x"))))
        assertEquals(DayMode.PAUSE, d.mode)
        assertTrue(d.showHelpResources)
        assertTrue("RA-06" in d.firedRules)
        assertTrue(d.suggestions.none { it.kind == SuggestionKind.TACHE })
        assertEquals(SuggestionKind.AIDE, d.nextAction!!.kind)
    }

    @Test
    fun `jour de repos sans transfert automatique des taches professionnelles`() {
        val tasks = listOf(Task(id = 1, title = "Pro", isProfessional = true), Task(id = 2, title = "Perso"))
        val d = AdaptiveEngine.decide(input(tasks = tasks, type = DayType.REPOS))
        assertTrue(d.suggestions.none { it.taskId == 1L })
        assertTrue("R-REPOS" in d.firedRules)
    }

    @Test
    fun `aucune tache n est proposee juste avant le coucher`() {
        val d = AdaptiveEngine.decide(input(tasks = listOf(Task(id = 1, title = "x")), now = 21 * 60 + 45))
        assertTrue(d.suggestions.none { it.kind == SuggestionKind.TACHE })
        assertTrue("R-SOMMEIL" in d.firedRules)
    }

    @Test
    fun `les priorites du jour passent en premier et une tache dependante attend`() {
        val tasks = listOf(
            Task(id = 1, title = "Ancienne", createdAt = 1),
            Task(id = 2, title = "Priorité", priorityDay = today, createdAt = 5),
            Task(id = 3, title = "Dépendante", priorityDay = today, dependsOnTaskId = 1, createdAt = 0),
        )
        val c = AdaptiveEngine.candidateTasks(input(tasks = tasks))
        assertEquals(2L, c.first().id)
        assertTrue(c.none { it.id == 3L })
    }

    @Test
    fun `une habitude basse energie sert de recuperation`() {
        val def = HabitDefinition(
            id = 5, code = "m", name = "Marche douce", domain = "", description = "", source = "", evidence = EvidenceLevel.RECOMMANDE,
            trigger = "après le travail", minMinutes = 5, stdMinutes = 15, maxMinutes = 30, energy = Energy.BASSE, contexts = "DOMICILE",
            cost = "", obstacles = "", precautions = "", substitution = "", benefits = "",
        )
        val plan = HabitPlan(habitId = 5, status = HabitPlanStatus.ACTIVE)
        val d = AdaptiveEngine.decide(input().copy(habits = listOf(AdaptiveEngine.HabitCandidate(def, plan, doneToday = false))))
        assertTrue(d.suggestions.any { it.habitId == 5L && it.minutes == 5 })
    }
}

class TaskShrinkerTest {
    @Test
    fun `chaque verbe produit trois etapes non vides`() {
        listOf(
            "Rédiger la synthèse du DAT-G",
            "Réviser le module IAM",
            "Appeler le médecin",
            "Répondre au mail de Paul",
            "Ranger le bureau",
            "Faire la déclaration",
            "",
        ).forEach { title ->
            val l = TaskShrinker.ladder(title)
            l.startSteps.forEach { assertTrue("$title → étape vide", it.isNotBlank()) }
            l.startSteps.forEach { assertTrue("majuscule : $it", it.first().isUpperCase() || !it.first().isLetter()) }
        }
    }

    @Test
    fun `objet extrait sans determinant`() {
        assertEquals("DAT-G", TaskShrinker.objectOf("mon DAT-G"))
        assertEquals("DAT-G", TaskShrinker.objectOf("60 pages de DAT-G"))
        assertEquals("module IAM", TaskShrinker.objectOf("le module IAM"))
    }

    @Test
    fun `reduction de quantite`() {
        assertEquals("Lire 1 page du cours", TaskShrinker.reduceQuantity("Lire 3 pages du cours"))
        assertNull(TaskShrinker.reduceQuantity("Lire le cours"))
        assertNull(TaskShrinker.reduceQuantity("Lire 1 page"))
    }
}

class DayPlannerTest {
    private val cfg = DayPlanner.Config()

    @Test
    fun `aucun bloc du gabarit ne depasse le coucher et le sommeil est protege`() {
        DayType.entries.forEach { type ->
            DayMode.entries.forEach { mode ->
                val blocks = DayPlanner.build(type, mode, cfg)
                val sleep = blocks.single { it.kind == BlockKind.SOMMEIL }
                assertTrue(sleep.isProtected)
                assertEquals(cfg.bedtimeMinutes, sleep.start)
                blocks.filter { it.kind != BlockKind.SOMMEIL }.forEach {
                    assertTrue("$type/$mode : ${it.title}", it.end <= cfg.bedtimeMinutes)
                }
            }
        }
    }

    @Test
    fun `bureau inclut les trajets, repos n inclut pas de travail`() {
        assertEquals(2, DayPlanner.template(DayType.BUREAU, cfg).count { it.kind == BlockKind.TRAJET })
        val rest = DayPlanner.template(DayType.REPOS, cfg)
        assertTrue(rest.none { it.kind == BlockKind.TRAVAIL || it.kind == BlockKind.FOCUS })
    }

    @Test
    fun `preservation raccourcit et retire l apprentissage`() {
        val b = DayPlanner.build(DayType.TELETRAVAIL, DayMode.PRESERVATION, cfg)
        assertTrue(b.none { it.kind == BlockKind.APPRENTISSAGE })
        val focus = b.single { it.kind == BlockKind.FOCUS }
        assertEquals(10, focus.end - focus.start)
        assertTrue(focus.optional)
    }

    @Test
    fun `le type de journee suit l organisation de la semaine`() {
        val tele = DayPlanner.parseDays("MONDAY,WEDNESDAY,FRIDAY")
        val office = DayPlanner.parseDays("TUESDAY,THURSDAY")
        assertEquals(DayType.TELETRAVAIL, DayPlanner.dayTypeFor(LocalDate.of(2026, 11, 16), tele, office))
        assertEquals(DayType.BUREAU, DayPlanner.dayTypeFor(LocalDate.of(2026, 11, 17), tele, office))
        assertEquals(DayType.REPOS, DayPlanner.dayTypeFor(LocalDate.of(2026, 11, 21), tele, office))
    }

    @Test
    fun `findSlot saute les blocs fixes`() {
        val busy = listOf(DayPlanner.BlockSpec(9 * 60, 10 * 60, "Réunion", "", BlockKind.RENDEZ_VOUS))
        assertEquals(10 * 60, DayPlanner.findSlot(busy, 30, 9 * 60 + 15, cfg))
    }

    @Test
    fun `format horaire`() {
        assertEquals("06:00", (30 * 60).hhmm())
        assertEquals("22:30", (22 * 60 + 30).hhmm())
    }
}

class NotificationPolicyTest {
    private fun ctx(now: Int, focusUntil: Long? = null, mode: DayMode = DayMode.PROGRESSION_DOUCE) = NotificationPolicy.Context(
        nowMinutes = now, nowMillis = 1_000, notificationsEnabled = true, pauseActive = false, distressActive = false,
        quietStartMinutes = 21 * 60 + 30, quietEndMinutes = 7 * 60, focusUntil = focusUntil, mode = mode,
    )

    @Test
    fun `heures de repos traversant minuit`() {
        assertTrue(NotificationPolicy.isQuiet(23 * 60, 21 * 60 + 30, 7 * 60))
        assertTrue(NotificationPolicy.isQuiet(3 * 60, 21 * 60 + 30, 7 * 60))
        assertFalse(NotificationPolicy.isQuiet(12 * 60, 21 * 60 + 30, 7 * 60))
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx(23 * 60)).send)
    }

    @Test
    fun `session de concentration silencieuse`() {
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx(10 * 60, focusUntil = 5_000)).send)
        val essential = NotificationPolicy.evaluate(NotificationPolicy.Kind.ESSENTIEL, ctx(10 * 60, focusUntil = 5_000))
        assertTrue(essential.send && essential.silent)
    }

    @Test
    fun `preservation sans notification insistante`() {
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.PROCHAINE_ACTION, ctx(10 * 60, mode = DayMode.PRESERVATION)).send)
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.HABITUDE, ctx(10 * 60, mode = DayMode.PRESERVATION)).send)
    }

    @Test
    fun `check-in deja fait ou passe sans relance`() {
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx(10 * 60).copy(checkInDoneToday = true)).send)
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx(10 * 60).copy(checkInSkippedToday = true)).send)
        assertTrue(NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx(10 * 60)).send)
    }

    @Test
    fun `rappels desactives`() {
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.ESSENTIEL, ctx(10 * 60).copy(notificationsEnabled = false)).send)
    }
}

class CoachTest {
    private val coach = LocalCoach()

    @Test
    fun `detresse - ressources humaines et arret de l optimisation`() {
        val r = coach.reply("J'ai envie d'en finir", LocalCoach.Context())
        assertTrue(r.safety)
        assertTrue(r.text.contains("3114"))
        assertTrue(LocalCoach.Action.RESSOURCES in r.actions)
    }

    @Test
    fun `aucun conseil medicamenteux`() {
        val r = coach.reply("Est-ce que je peux arrêter mon traitement ?", LocalCoach.Context())
        assertFalse(r.safety)
        assertTrue(r.text.contains("médecin"))
    }

    @Test
    fun `debloquer le demarrage du DAT-G`() {
        val r = coach.reply("Je n'arrive pas à ouvrir mon DAT-G", LocalCoach.Context())
        assertTrue(r.text, r.text.contains("ouvrir le fichier DAT-G"))
        assertTrue(r.text.contains("trois lignes"))
        assertTrue(r.text.contains("repos"))
        assertEquals("DAT-G", r.startTarget)
    }

    @Test
    fun `nuit difficile propose de reduire le plan`() {
        val r = coach.reply("nuit difficile", LocalCoach.Context())
        assertTrue(LocalCoach.Action.PRESERVATION in r.actions)
    }

    @Test
    fun `pas d affirmation dopaminergique`() {
        val r = coach.reply("je manque de dopamine", LocalCoach.Context())
        assertTrue(r.text.contains("ne mesure pas la dopamine"))
    }

    @Test
    fun `expliquer une suggestion`() {
        val d = AdaptiveEngine.decide(AdaptiveEngine.Input(today = 1, nowMinutes = 600, dayType = DayType.TELETRAVAIL, checkIn = DailyCheckIn(epochDay = 1, fatigue = 9)))
        val r = coach.reply("Pourquoi cette suggestion ?", LocalCoach.Context(decision = d))
        assertTrue(r.text.contains("RA-01"))
        assertTrue(r.text.contains("pas des seuils médicaux"))
    }

    @Test
    fun `la detresse n est jamais envoyee a une IA distante`() = runTest {
        var called = false
        val service = CoachService(LocalCoach(), RemoteCoach { _, _ -> called = true; LocalCoach.Reply("distant") })
        val (reply, source) = service.reply("je veux mourir", LocalCoach.Context(), aiEnabled = true)
        assertFalse(called)
        assertEquals(CoachService.Source.LOCAL, source)
        assertTrue(reply.safety)
    }
}

class SpacedRepetitionTest {
    @Test
    fun `succes fait monter de boite, echec revient au debut`() {
        val c = RevisionCard(projectId = 1, question = "q", answer = "a", box = 2, dueDay = 10)
        val ok = SpacedRepetition.review(c, true, 10, 0)
        assertEquals(3, ok.box)
        assertEquals(10L + SpacedRepetition.INTERVALS[3], ok.dueDay)
        val ko = SpacedRepetition.review(ok, false, 20, 0)
        assertEquals(0, ko.box)
        assertEquals(21L, ko.dueDay)
        assertEquals(2, ko.reviews)
        assertEquals(1, ko.successes)
    }
}

class WeeklyReportTest {
    @Test
    fun `bilan descriptif avec une seule modification proposee`() {
        val monday = LocalDate.of(2026, 11, 16)
        val from = monday.toEpochDay()
        val r = WeeklyReportBuilder.build(
            weekStart = monday,
            checkIns = listOf(DailyCheckIn(epochDay = from, fatigue = 9, motivation = 2), DailyCheckIn(epochDay = from + 1)),
            planDays = listOf(PlanDay(from, DayType.TELETRAVAIL, lastSuggestedMode = DayMode.PRESERVATION)),
            tasks = listOf(Task(id = 1, title = "lire 60 pages de DAT-G", postponeCount = 3)),
            experiences = listOf(
                ActivityExperience(epochDay = from, label = "Marche", category = ActivityCategory.SANTE, meaning = 8),
                ActivityExperience(epochDay = from + 2, label = "Session DAT-G", category = ActivityCategory.TACHE, actualEffort = 9, meaning = 2),
            ),
            habitLogs = emptyList(),
            habits = emptyList(),
            audits = emptyList(),
            cards = emptyList(),
        )
        assertEquals(1, r.daysWithImportantAction)
        assertEquals(1, r.checkInDays)
        assertTrue("Marche" in r.useful)
        assertTrue("Session DAT-G" in r.costly)
        assertTrue(r.proposedChange.contains("DAT-G"))
        assertEquals(7, r.trend.size)
        assertTrue(r.caveats.any { it.contains("causalité") })
        assertEquals(DayMode.PRESERVATION, r.modeStats.single().mode)
        val text = Exporter.weeklyReportText(r).joinToString("\n")
        assertTrue(text.contains("Aucun diagnostic"))
    }
}
