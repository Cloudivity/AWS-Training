package com.neurocompass.app.core

import com.neurocompass.app.data.ActivityExperience
import com.neurocompass.app.data.DailyCheckIn
import com.neurocompass.app.data.FocusSession
import com.neurocompass.app.data.HabitDefinition
import com.neurocompass.app.data.HabitLog
import com.neurocompass.app.data.PlanDay
import com.neurocompass.app.data.RecommendationAudit
import com.neurocompass.app.data.RevisionCard
import com.neurocompass.app.data.Supplement
import com.neurocompass.app.data.SupplementIntake
import com.neurocompass.app.data.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Rapport hebdomadaire (§08) : descriptif, prudent, sans causalité ni diagnostic.
 */
data class WeeklyReport(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val daysWithImportantAction: Int,
    val checkInDays: Int,
    val useful: List<String>,
    val neutral: List<String>,
    val costly: List<String>,
    val modeStats: List<ModeStat>,
    val obstacles: List<String>,
    val proposedChange: String,
    val proposedChangeReason: String,
    val reviews: Int,
    val reviewSuccessRate: Int?,
    val trend: List<TrendPoint>,
    val focusSessions: Int = 0,
    val focusMinutes: Int = 0,
    val supplementsTaken: Int = 0,
    val supplementsPlanned: Int = 0,
) {
    data class ModeStat(val mode: DayMode, val days: Int, val avgFatigue: Double?, val avgMotivation: Double?, val avgPleasure: Double?)
    data class TrendPoint(val epochDay: Long, val motivation: Int?, val pleasure: Int?, val fatigue: Int?, val attention: Int?)

    val caveats: List<String> = listOf(
        "Ces tendances sont descriptives : elles ne prouvent aucune causalité.",
        "Les valeurs sont des états subjectifs déclarés, pas des mesures biologiques ni un diagnostic.",
        "Une journée sans saisie n'est pas une rechute : aucune série n'est perdue.",
    )

    fun summaryText(): String = buildString {
        append("Semaine du ${weekStart.dayOfMonth}/${weekStart.monthValue} : ")
        append("$daysWithImportantAction jour(s) avec au moins une action importante démarrée")
        append(", $checkInDays check-in(s). ")
        if (useful.isNotEmpty()) append("Activités jugées utiles : ${useful.take(3).joinToString()}. ")
        append("Proposition pour la semaine suivante : $proposedChange")
    }
}

object WeeklyReportBuilder {

    fun build(
        weekStart: LocalDate,
        checkIns: List<DailyCheckIn>,
        planDays: List<PlanDay>,
        tasks: List<Task>,
        experiences: List<ActivityExperience>,
        habitLogs: List<HabitLog>,
        habits: List<HabitDefinition>,
        audits: List<RecommendationAudit>,
        cards: List<RevisionCard>,
        focusSessions: List<FocusSession> = emptyList(),
        supplements: List<Supplement> = emptyList(),
        intakes: List<SupplementIntake> = emptyList(),
        today: Long = Long.MAX_VALUE,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeeklyReport {
        val from = weekStart.toEpochDay()
        val to = from + 6
        fun dayOf(ms: Long?): Long? = ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        fun inWeek(d: Long?) = d != null && d in from..to

        val weekCheckIns = checkIns.filter { it.epochDay in from..to }
        val weekExperiences = experiences.filter { it.epochDay in from..to }

        // Journées avec au moins une action importante initiée (sans objectif imposé).
        val actionDays = buildSet {
            tasks.forEach { t ->
                val important = t.isEssential || t.priorityDay != null || t.isProfessional
                if (important) {
                    dayOf(t.startedAt)?.takeIf { inWeek(it) }?.let { add(it) }
                    dayOf(t.completedAt)?.takeIf { inWeek(it) }?.let { add(it) }
                }
            }
            weekExperiences.filter { it.category == ActivityCategory.TACHE || it.category == ActivityCategory.APPRENTISSAGE }
                .forEach { add(it.epochDay) }
            focusSessions.filter { it.phase == PomodoroPhase.FOCUS && it.completed && it.epochDay in from..to }
                .forEach { add(it.epochDay) }
        }
        val weekFocus = focusSessions.filter { it.phase == PomodoroPhase.FOCUS && it.completed && it.epochDay in from..to }

        // Activités utiles / neutres / coûteuses (indépendamment de la réussite).
        val useful = mutableListOf<String>()
        val neutral = mutableListOf<String>()
        val costly = mutableListOf<String>()
        weekExperiences.groupBy { it.label }.forEach { (label, list) ->
            val meaning = list.mapNotNull { it.meaning }.averageOrNull()
            val pleasure = list.mapNotNull { it.actualPleasure }.averageOrNull()
            val effort = list.mapNotNull { it.actualEffort }.averageOrNull()
            when {
                (meaning ?: 0.0) >= 6 || (pleasure ?: 0.0) >= 6 -> useful += label
                (effort ?: 0.0) >= 7 && (meaning ?: 0.0) <= 3 -> costly += label
                meaning != null || pleasure != null || effort != null -> neutral += label
            }
        }
        val weekHabitLogs = habitLogs.filter { it.epochDay in from..to }
        weekHabitLogs.groupBy { it.habitId }.forEach { (habitId, logs) ->
            val name = habits.firstOrNull { it.id == habitId }?.name ?: return@forEach
            val u = logs.mapNotNull { it.usefulness }.averageOrNull() ?: return@forEach
            val e = logs.mapNotNull { it.effort }.averageOrNull()
            when {
                u >= 6 -> useful += name
                u <= 3 && (e ?: 5.0) >= 6 -> costly += name
                else -> neutral += name
            }
        }

        // Comparaison descriptive des modes.
        val modeByDay = planDays.filter { it.epochDay in from..to }
            .associate { it.epochDay to (it.manualMode ?: it.lastSuggestedMode) }
        val modeStats = listOf(DayMode.PRESERVATION, DayMode.PROGRESSION_DOUCE, DayMode.CONSOLIDATION, DayMode.PAUSE)
            .map { mode ->
                val days = modeByDay.filterValues { it == mode }.keys
                val ci = weekCheckIns.filter { it.epochDay in days }
                WeeklyReport.ModeStat(
                    mode = mode,
                    days = days.size,
                    avgFatigue = ci.mapNotNull { it.fatigue }.averageOrNull(),
                    avgMotivation = ci.mapNotNull { it.motivation }.averageOrNull(),
                    avgPleasure = ci.mapNotNull { it.pleasure }.averageOrNull(),
                )
            }
            .filter { it.days > 0 }

        // Obstacles rencontrés.
        val obstacles = buildList {
            tasks.filter { it.status.isOpen && it.postponeCount >= 2 }
                .sortedByDescending { it.postponeCount }
                .take(2)
                .forEach { add("« ${it.title} » reportée ${it.postponeCount} fois") }
            val refused = audits.filter { it.epochDay in from..to && it.response == RecResponse.REFUSEE }
            if (refused.size >= 3) add("${refused.size} suggestions refusées : elles étaient peut-être trop ambitieuses")
            val stopped = weekExperiences.count { it.stoppedEarly }
            if (stopped >= 2) add("$stopped activités arrêtées en cours (c'est permis)")
            if (costly.isNotEmpty()) add("Activité(s) coûteuse(s) : ${costly.joinToString()}")
        }.take(4)

        // Une seule modification proposée pour la semaine suivante.
        val blocked = tasks.filter { it.status.isOpen && it.postponeCount >= 2 }.maxByOrNull { it.postponeCount }
        val preservationDays = modeStats.firstOrNull { it.mode == DayMode.PRESERVATION }?.days ?: 0
        val (change, why) = when {
            blocked != null -> {
                val step = blocked.firstStep.ifBlank { TaskShrinker.ladder(blocked.title).twoMinutes }
                "Réduire « ${blocked.title} » à : ${step.replaceFirstChar { it.lowercase() }}." to
                    "Tâche reportée plusieurs fois (RA-02)."
            }
            costly.isNotEmpty() -> "Raccourcir ou arrêter « ${costly.first()} »." to
                "Activité jugée coûteuse à plusieurs reprises."
            preservationDays >= 4 -> "Garder une seule priorité par jour la semaine prochaine." to
                "Plusieurs journées en mode Préservation : on protège l'énergie."
            refusedCount(audits, from, to) >= 3 -> "Diminuer la durée des blocs proposés (10 min)." to
                "Plusieurs suggestions refusées."
            else -> "Garder le rythme actuel, sans ajouter d'objectif." to "Aucun signal particulier."
        }

        val weekReviews = cards.filter { inWeek(dayOf(it.lastReviewedAt)) }
        val totalReviews = weekReviews.sumOf { it.reviews.coerceAtMost(1) }
        val rate = if (weekReviews.isEmpty()) null else
            (weekReviews.sumOf { it.successes } * 100 / weekReviews.sumOf { it.reviews }.coerceAtLeast(1))

        // Compléments : uniquement les jours écoulés de la semaine, sans jugement.
        val lastDay = minOf(to, today)
        val supplementStats = if (supplements.isEmpty() || lastDay < from) 0 to 0 else
            SupplementSchedule.adherence(from, lastDay, supplements, intakes)

        val trend = (from..to).map { d ->
            val c = weekCheckIns.firstOrNull { it.epochDay == d }
            WeeklyReport.TrendPoint(d, c?.motivation, c?.pleasure, c?.fatigue, c?.attention)
        }

        return WeeklyReport(
            weekStart = weekStart,
            weekEnd = weekStart.plusDays(6),
            daysWithImportantAction = actionDays.size,
            checkInDays = weekCheckIns.count { !it.isEmpty },
            useful = useful.distinct(),
            neutral = neutral.distinct().filterNot { it in useful },
            costly = costly.distinct(),
            modeStats = modeStats,
            obstacles = obstacles,
            proposedChange = change,
            proposedChangeReason = why,
            reviews = totalReviews,
            reviewSuccessRate = rate,
            trend = trend,
            focusSessions = weekFocus.size,
            focusMinutes = weekFocus.sumOf { it.actualSeconds } / 60,
            supplementsTaken = supplementStats.first,
            supplementsPlanned = supplementStats.second,
        )
    }

    private fun refusedCount(audits: List<RecommendationAudit>, from: Long, to: Long) =
        audits.count { it.epochDay in from..to && it.response == RecResponse.REFUSEE }

    private fun List<Int>.averageOrNull(): Double? = if (isEmpty()) null else average()
}
