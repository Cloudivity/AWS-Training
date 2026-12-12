package fr.mycopilot.app.domain

import fr.mycopilot.app.data.Seed
import fr.mycopilot.app.data.db.ActivityCategory
import fr.mycopilot.app.data.db.ActivityEntity
import fr.mycopilot.app.data.db.BlockReason
import fr.mycopilot.app.data.db.CheckInEntity
import fr.mycopilot.app.data.db.Energy
import fr.mycopilot.app.data.db.ExperienceEntity
import fr.mycopilot.app.data.db.ExperienceStatus
import fr.mycopilot.app.data.db.FocusSessionEntity
import fr.mycopilot.app.data.db.FocusStatus
import fr.mycopilot.app.data.db.Priority
import fr.mycopilot.app.data.db.Remedy
import fr.mycopilot.app.data.db.StarterLogEntity
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ActivationTest {
    private val now = 1_800_000_000_000L
    private val today = 20_000L

    private fun lived(title: String, ep: Int?, ap: Int?, ee: Int? = null, ae: Int? = null, activityId: Long? = null) = ExperienceEntity(
        title = title, activityId = activityId, expectedPleasure = ep, actualPleasure = ap, expectedEffort = ee, actualEffort = ae,
        status = ExperienceStatus.VECUE, plannedAt = now - 3_600_000, doneAt = now - 3_000_000,
    )

    @Test
    fun energyComesFromTheCheckInAndHighFatigueLowersIt() {
        assertNull(EnergyLevel.from(null))
        assertNull(EnergyLevel.from(CheckInEntity(mood = 5)))
        assertEquals(Energy.FAIBLE, EnergyLevel.from(CheckInEntity(energy = 2)))
        assertEquals(Energy.MOYENNE, EnergyLevel.from(CheckInEntity(energy = 5)))
        assertEquals(Energy.ELEVEE, EnergyLevel.from(CheckInEntity(energy = 8)))
        assertEquals("fatigue forte", Energy.FAIBLE, EnergyLevel.from(CheckInEntity(energy = 8, fatigue = 9)))
        assertEquals("sans énergie déclarée, l'inverse de la fatigue", Energy.MOYENNE, EnergyLevel.from(CheckInEntity(fatigue = 5)))
        assertTrue(EnergyLevel.fits(Energy.FAIBLE, Energy.FAIBLE))
        assertFalse(EnergyLevel.fits(Energy.MOYENNE, Energy.FAIBLE))
        assertTrue(EnergyLevel.fits(Energy.ELEVEE, null))
        assertTrue(EnergyLevel.foggy(CheckInEntity(concentration = 3)))
        assertFalse(EnergyLevel.foggy(CheckInEntity(concentration = 4)))
        assertFalse(EnergyLevel.foggy(CheckInEntity(energy = 1)))
    }

    @Test
    fun gapsCompareExpectedAndLivedAndIgnorePendingOrIncomplete() {
        val list = listOf(
            lived("Balade", 2, 6, ee = 8, ae = 4),
            lived("Balade", 3, 5, ee = 7, ae = 5),
            lived("Musique", 4, 4),
            lived("Sans pari", null, 7),
            ExperienceEntity(title = "Pas encore", expectedPleasure = 1, status = ExperienceStatus.PREVUE),
            ExperienceEntity(title = "Pas faite", expectedPleasure = 1, actualPleasure = 9, status = ExperienceStatus.ANNULEE),
        )
        val g = ExperienceInsights.pleasureGap(list)!!
        assertEquals(3, g.count)
        assertEquals(3.0, g.expected, 1e-9)
        assertEquals(5.0, g.actual, 1e-9)
        assertTrue(ExperienceInsights.pleasureHeadline(g).contains("sous-estime"))
        assertTrue(ExperienceInsights.pleasureHeadline(g).contains("3/10"))

        val e = ExperienceInsights.effortGap(list)!!
        assertEquals(2, e.count)
        assertEquals(-3.0, e.delta, 1e-9)
        assertTrue(ExperienceInsights.effortHeadline(e).contains("moins dur que prévu"))

        val byTitle = ExperienceInsights.byTitle(list)
        assertEquals(listOf("Balade"), byTitle.map { it.first })
        assertEquals("7,5", ExperienceInsights.fmt(7.5))
        assertEquals("3", ExperienceInsights.fmt(3.0))
        assertNull(ExperienceInsights.pleasureGap(emptyList()))
    }

    @Test
    fun feedbackNamesTheGapWithoutBlame() {
        assertTrue(ExperienceInsights.feedback(lived("x", 2, 6)).contains("sous-estimé de 4 points"))
        assertTrue(ExperienceInsights.feedback(lived("x", 6, 3)).contains("pas un échec"))
        assertTrue(ExperienceInsights.feedback(lived("x", 5, 5, ee = 8, ae = 3)).contains("moins dur que prévu"))
        assertTrue(ExperienceInsights.feedback(lived("x", null, 5)).contains("noté"))
        val worse = ExperienceInsights.pleasureHeadline(Gap(4, 6.0, 3.0))
        assertTrue(worse.contains("moins bien que prévu") && worse.contains("pas un échec"))
    }

    @Test
    fun pickerFiltersByEnergyDurationAndCategoryAndFavoursLivedPleasureOrNovelty() {
        val a = ActivityEntity(id = 1, title = "Eau", category = ActivityCategory.SOIN, minutes = 1)
        val b = ActivityEntity(id = 2, title = "Marche", category = ActivityCategory.BOUGER, minutes = 15, energy = Energy.MOYENNE)
        val cc = ActivityEntity(id = 3, title = "Chanson", category = ActivityCategory.SENS, minutes = 5)
        val hidden = ActivityEntity(id = 4, title = "Masquée", minutes = 1, archived = true)
        val all = listOf(a, b, cc, hidden)
        assertEquals(listOf(a, cc), ActivityPicker.filter(all, Energy.FAIBLE, null, null))
        assertEquals(listOf(a), ActivityPicker.filter(all, null, 1, null))
        assertEquals(listOf(b), ActivityPicker.filter(all, Energy.ELEVEE, 15, ActivityCategory.BOUGER))

        val stats = mapOf(1L to ActivityStats(3, 9.0, 2.0, now - 86_400_000), 3L to ActivityStats(2, 1.0, 5.0, now - 86_400_000))
        assertEquals(10.0, ActivityPicker.weight(a, stats[1], now), 1e-9)
        assertEquals("jamais essayé : bonus de nouveauté", 6.0, ActivityPicker.weight(b, null, now), 1e-9)
        assertEquals("faite il y a peu : moitié moins", 5.0, ActivityPicker.weight(a, stats[1]!!.copy(lastAt = now - 3_600_000), now), 1e-9)

        val counts = mutableMapOf<Long, Int>()
        val r = Random(42)
        repeat(2_000) { ActivityPicker.pick(listOf(a, cc), stats, emptySet(), now, r)?.let { counts[it.id] = (counts[it.id] ?: 0) + 1 } }
        assertTrue("le plaisir vécu pèse : $counts", counts.getValue(1) > counts.getValue(3) * 2)
        assertEquals(cc, ActivityPicker.pick(listOf(a, cc), stats, setOf(1), now, Random(1)))
        assertEquals("tout refusé : on repart de tout le choix", a, ActivityPicker.pick(listOf(a), stats, setOf(1), now, Random(1)))
        assertNull(ActivityPicker.pick(emptyList(), stats, emptySet(), now))
    }

    @Test
    fun starterRemediesTalliesAndStalledTasks() {
        BlockReason.entries.forEach { assertTrue(StarterAdvisor.remediesFor(it).isNotEmpty()) }
        assertEquals(listOf(Remedy.PLAISIR_ASSOCIE, Remedy.DEFI_CHRONO), StarterAdvisor.remediesFor(BlockReason.ENNUI))
        Remedy.entries.forEach { assertTrue(StarterAdvisor.explain(it).isNotBlank()); assertTrue(StarterAdvisor.defaultMinutes(it) in 2..10) }

        val sessions = mapOf(
            1L to FocusSessionEntity(id = 1, goal = "a", profile = "LIBRE", plannedFocusMin = 5, plannedCycles = 1, status = FocusStatus.TERMINEE, focusSeconds = 300),
            2L to FocusSessionEntity(id = 2, goal = "b", profile = "LIBRE", plannedFocusMin = 5, plannedCycles = 1, status = FocusStatus.ABANDONNEE, focusSeconds = 150),
            3L to FocusSessionEntity(id = 3, goal = "c", profile = "LIBRE", plannedFocusMin = 5, plannedCycles = 1, status = FocusStatus.ABANDONNEE, focusSeconds = 30),
            4L to FocusSessionEntity(id = 4, goal = "d", profile = "LIBRE", plannedFocusMin = 5, plannedCycles = 1, status = FocusStatus.EN_COURS),
        )
        val logs = listOf(
            StarterLogEntity(reason = BlockReason.TROP_GROS, remedy = Remedy.DECOUPER, minutes = 5, focusSessionId = 1),
            StarterLogEntity(reason = BlockReason.TROP_GROS, remedy = Remedy.DECOUPER, minutes = 5, focusSessionId = 2),
            StarterLogEntity(reason = BlockReason.TROP_GROS, remedy = Remedy.DECOUPER, minutes = 5, focusSessionId = 3),
            StarterLogEntity(reason = BlockReason.ENNUI, remedy = Remedy.DEFI_CHRONO, minutes = 10, focusSessionId = 4),
            StarterLogEntity(reason = BlockReason.ENNUI, remedy = Remedy.PLAISIR_ASSOCIE, minutes = 10),
        )
        val tally = StarterAdvisor.tally(logs, sessions)
        assertEquals(StarterAdvisor.Tally(2, 3), tally[Remedy.DECOUPER])
        assertNull("session en cours ou absente : pas encore de résultat", tally[Remedy.DEFI_CHRONO])
        assertNull(tally[Remedy.PLAISIR_ASSOCIE])
        assertEquals("a aidé 2 fois sur 3", StarterAdvisor.tallyText(tally.getValue(Remedy.DECOUPER)))

        assertFalse(StarterAdvisor.isStalled(TaskEntity(title = "x", postponeCount = 2)))
        assertTrue(StarterAdvisor.isStalled(TaskEntity(title = "x", postponeCount = 3)))
        assertFalse(StarterAdvisor.isStalled(null))
    }

    @Test
    fun startDurationFollowsEnergyAndEstimate() {
        assertEquals(5, StartPlan.minutesFor(TaskEntity(title = "x", estimateMin = 60), Energy.FAIBLE))
        assertEquals(25, StartPlan.minutesFor(TaskEntity(title = "x", estimateMin = 60), Energy.MOYENNE))
        assertEquals(5, StartPlan.minutesFor(TaskEntity(title = "x", estimateMin = 2), null))
        assertEquals(10, StartPlan.minutesFor(TaskEntity(title = "x"), Energy.ELEVEE))
    }

    @Test
    fun fogModeOrdersResumeThenPrioritiesThenDueAndEndsWithAPause() {
        val activities = Seed.activities.mapIndexed { i, a -> a.copy(id = i + 1L) }
        val tasks = listOf(
            TaskEntity(id = 1, title = "Vieille tâche", dueDate = today - 2, priority = Priority.NORMALE),
            TaskEntity(id = 2, title = "Rapport", priorityDay = today, firstStep = "Ouvrir le fichier"),
            TaskEntity(id = 3, title = "Mail banque", resumeNote = "Joindre le RIB", resumeAt = now - 60_000),
            TaskEntity(id = 4, title = "Attendre Paul", status = TaskStatus.EN_ATTENTE, priorityDay = today),
            TaskEntity(id = 5, title = "Urgent", dueDate = today, priority = Priority.CRITIQUE),
            TaskEntity(id = 6, title = "Sous-tâche", parentId = 2, priorityDay = today),
            TaskEntity(id = 7, title = "Finie", status = TaskStatus.TERMINEE, priorityDay = today),
        )
        val list = FogAdvisor.suggestions(tasks, activities, emptyMap(), Energy.MOYENNE, today, now, Random(3))
        val taskOrder = list.filter { it.kind == FogSuggestion.Kind.TACHE }.map { it.taskId }
        assertEquals(listOf(3L, 2L, 5L, 1L), taskOrder)
        assertEquals("Joindre le RIB", list.first().step)
        assertEquals("Ouvrir le fichier", list.first { it.taskId == 2L }.step)
        assertEquals(FogSuggestion.Kind.RECHARGE, list[2].kind)
        assertEquals(FogSuggestion.Kind.PAUSE, list.last().kind)
        assertTrue(list.filter { it.kind == FogSuggestion.Kind.RECHARGE }.all { s -> activities.first { it.id == s.activityId }.minutes <= 5 })
        assertTrue(list.first().spoken().contains("Premier geste : Joindre le RIB"))

        val low = FogAdvisor.suggestions(tasks, activities, emptyMap(), Energy.FAIBLE, today, now, Random(3))
        assertEquals("énergie basse : d'abord recharger", FogSuggestion.Kind.RECHARGE, low.first().kind)
        assertEquals(2, low.first { it.kind == FogSuggestion.Kind.TACHE }.minutes)

        val empty = FogAdvisor.suggestions(emptyList(), emptyList(), emptyMap(), null, today, now)
        assertEquals(listOf(FogSuggestion.Kind.PAUSE), empty.map { it.kind })
    }

    @Test
    fun defaultMenuIsShortConcreteAndCoversEveryFamily() {
        val menu = Seed.activities
        assertTrue(menu.size >= 30)
        assertEquals(menu.size, menu.map { it.title }.toSet().size)
        assertEquals(ActivityCategory.entries.toSet(), menu.map { it.category }.toSet())
        assertTrue(menu.all { it.minutes <= 15 })
        assertTrue("assez d'activités pour une énergie faible", menu.count { it.energy == Energy.FAIBLE } >= 20)
        assertEquals(menu.size, Seed.activityRows().size)
    }
}
