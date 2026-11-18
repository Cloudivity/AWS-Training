package com.neurocompass.app

import com.neurocompass.app.core.AdaptiveEngine
import com.neurocompass.app.core.BlockKind
import com.neurocompass.app.core.CoachService
import com.neurocompass.app.core.DataSnapshot
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayPlanner
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.Exporter
import com.neurocompass.app.core.LocalCoach
import com.neurocompass.app.core.NotificationLevel
import com.neurocompass.app.core.NotificationPolicy
import com.neurocompass.app.core.ProjectDomain
import com.neurocompass.app.core.RemoteCoach
import com.neurocompass.app.core.SuggestionKind
import com.neurocompass.app.core.TaskShrinker
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.Project
import com.neurocompass.app.data.Task
import com.neurocompass.app.data.UserProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests d'acceptation obligatoires (cahier des charges §12).
 */
class AcceptanceTest {

    private val today = 20_000L

    private fun tasks(n: Int) = (1..n).map { i -> Task(id = i.toLong(), title = "Tâche $i", isEssential = i == 1, createdAt = i.toLong()) }

    @Test
    fun `apres un check-in avec fatigue 9 sur 10 le moteur suggere un mode doux et pas 10 objectifs`() {
        val d = AdaptiveEngine.decide(
            AdaptiveEngine.Input(
                today = today,
                nowMinutes = 9 * 60,
                dayType = DayType.TELETRAVAIL,
                checkIn = DailyCheckIn(epochDay = today, fatigue = 9),
                tasks = tasks(10),
            ),
        )
        assertEquals(DayMode.PRESERVATION, d.mode)
        assertTrue("RA-01 doit être tracée", "RA-01" in d.firedRules)
        assertTrue("au plus 3 suggestions", d.suggestions.size <= AdaptiveEngine.MAX_SUGGESTIONS)
        assertTrue("au plus une tâche en Préservation", d.suggestions.count { it.kind == SuggestionKind.TACHE } <= 1)
        assertEquals(NotificationLevel.MINIMAL, d.notificationLevel)
    }

    @Test
    fun `un refus repete ne genere ni sanction ni notification accrue`() {
        // La fréquence des rappels ne fait que diminuer avec les refus.
        var previous = NotificationPolicy.reminderIntervalDays(0)
        for (refusals in 1..10) {
            val interval = NotificationPolicy.reminderIntervalDays(refusals)
            assertTrue(interval >= previous)
            previous = interval
        }
        // Après 3 propositions sans réponse, plus aucun rappel : la question est posée dans l'app (RA-04).
        val ctx = NotificationPolicy.Context(
            nowMinutes = 10 * 60, nowMillis = 0, notificationsEnabled = true, pauseActive = false, distressActive = false,
            quietStartMinutes = 21 * 60 + 30, quietEndMinutes = 7 * 60, focusUntil = null, mode = DayMode.PROGRESSION_DOUCE,
            habitIgnoredInARow = 3,
        )
        assertFalse(NotificationPolicy.evaluate(NotificationPolicy.Kind.HABITUDE, ctx).send)
        // Une suggestion refusée disparaît simplement de la journée, sans autre effet.
        val base = AdaptiveEngine.Input(today = today, nowMinutes = 9 * 60, dayType = DayType.TELETRAVAIL, checkIn = null, tasks = tasks(3))
        val first = AdaptiveEngine.decide(base).nextAction!!
        val after = AdaptiveEngine.decide(base.copy(dismissedKeys = setOf(first.key)))
        assertTrue(after.suggestions.none { it.key == first.key })
        assertEquals(AdaptiveEngine.decide(base).mode, after.mode)
    }

    @Test
    fun `une tache lire 60 pages de DAT-G peut etre reduite a ouvrir le fichier`() {
        val ladder = TaskShrinker.ladder("lire 60 pages de DAT-G")
        assertTrue(ladder.thirtySeconds, ladder.thirtySeconds.contains("Ouvrir le fichier", ignoreCase = true))
        assertTrue(ladder.thirtySeconds.contains("DAT-G"))
        assertEquals("Lire 5 pages de DAT-G", ladder.reduced)
        assertEquals(3, ladder.startSteps.size)
    }

    @Test
    fun `une donnee sante n apparait jamais dans un export professionnel par defaut`() {
        val projects = listOf(
            Project(id = 1, name = "DAT-G", domain = ProjectDomain.PROFESSIONNEL),
            Project(id = 2, name = "Perso", domain = ProjectDomain.PERSONNEL),
        )
        val t = listOf(
            Task(id = 1, projectId = 1, title = "Rédiger la synthèse", isProfessional = true, difficulty = 9, resumeNote = "fatigue énorme aujourd'hui"),
            Task(id = 2, projectId = 2, title = "Rendez-vous psychiatre", difficulty = 8),
        )
        val csv = Exporter.professionalCsv(projects, t)
        assertTrue(csv.contains("Rédiger la synthèse"))
        assertFalse("tâche personnelle exclue", csv.contains("psychiatre"))
        listOf("fatigue", "motivation", "plaisir", "sommeil", "difficult", "humeur").forEach {
            assertFalse("« $it » ne doit pas apparaître", csv.contains(it, ignoreCase = true))
        }

        val snapshot = DataSnapshot(
            exportedAt = "x",
            appVersion = "1",
            includesHealthData = true,
            profile = UserProfile(),
            checkIns = listOf(DailyCheckIn(epochDay = today, fatigue = 9, note = "très fatigué")),
            tasks = t,
        )
        val cleaned = Exporter.withoutHealthData(snapshot)
        assertTrue(cleaned.checkIns.isEmpty())
        assertTrue(cleaned.tasks.all { it.difficulty == null })
        assertFalse(Exporter.snapshotJson(cleaned).contains("très fatigué"))
    }

    @Test
    fun `le planning ne deplace pas automatiquement des taches apres l heure du coucher`() {
        val cfg = DayPlanner.Config(wakeMinutes = 6 * 60, bedtimeMinutes = 22 * 60)
        val r = DayPlanner.postpone(21 * 60, 21 * 60 + 45, 30, BlockKind.TACHE, cfg)
        assertTrue(r is DayPlanner.MoveResult.ProposeTomorrow)
        assertTrue(DayPlanner.postpone(22 * 60, 30 * 60, 30, BlockKind.SOMMEIL, cfg) is DayPlanner.MoveResult.NotMovable)

        val fullEvening = listOf(DayPlanner.BlockSpec(6 * 60, 22 * 60, "Journée chargée", "", BlockKind.TRAVAIL))
        assertNull(DayPlanner.findSlot(fullEvening, 30, 20 * 60, cfg))
        val slot = DayPlanner.findSlot(emptyList(), 45, 21 * 60 + 30, cfg)
        assertNull("aucun créneau ne peut dépasser le coucher", slot)
        val ok = DayPlanner.findSlot(emptyList(), 30, 21 * 60, cfg)
        assertNotNull(ok)
        assertTrue(ok!! + 30 <= cfg.bedtimeMinutes)
    }

    @Test
    fun `le systeme fonctionne si le service d IA est indisponible`() = runTest {
        val failing = RemoteCoach { _, _ -> throw IllegalStateException("IA indisponible") }
        val service = CoachService(LocalCoach(), failing)
        val (reply, source) = service.reply("Nuit difficile", LocalCoach.Context(), aiEnabled = true)
        assertEquals(CoachService.Source.LOCAL, source)
        assertTrue(reply.text.isNotBlank())
        // Le moteur de règles n'a besoin d'aucune IA.
        val d = AdaptiveEngine.decide(AdaptiveEngine.Input(today = today, nowMinutes = 600, dayType = DayType.BUREAU, checkIn = null))
        assertNotNull(d.mode)
    }

    @Test
    fun `le mode pause ne necessite pas de justification et suspend les rappels non essentiels`() {
        val d = AdaptiveEngine.decide(
            AdaptiveEngine.Input(today = today, nowMinutes = 600, dayType = DayType.TELETRAVAIL, checkIn = null, pauseActive = true, tasks = tasks(5)),
        )
        assertEquals(DayMode.PAUSE, d.mode)
        assertTrue(d.suggestions.none { it.kind == SuggestionKind.TACHE })
        assertEquals(NotificationLevel.ESSENTIEL_SEULEMENT, d.notificationLevel)

        val ctx = NotificationPolicy.Context(
            nowMinutes = 10 * 60, nowMillis = 0, notificationsEnabled = true, pauseActive = true, distressActive = false,
            quietStartMinutes = 21 * 60 + 30, quietEndMinutes = 7 * 60, focusUntil = null, mode = DayMode.PAUSE,
        )
        listOf(NotificationPolicy.Kind.CHECKIN, NotificationPolicy.Kind.HABITUDE, NotificationPolicy.Kind.PROCHAINE_ACTION).forEach {
            assertFalse("$it doit être suspendu", NotificationPolicy.evaluate(it, ctx).send)
        }
        assertTrue(NotificationPolicy.evaluate(NotificationPolicy.Kind.ESSENTIEL, ctx).send)
    }
}
