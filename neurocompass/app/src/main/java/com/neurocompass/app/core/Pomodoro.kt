package com.neurocompass.app.core

import com.neurocompass.app.data.PomodoroState

/**
 * Règles du minuteur Pomodoro (durées réglables, cycle de sessions, pause longue).
 * Logique pure, sans dépendance Android.
 */
object Pomodoro {

    val FOCUS_RANGE = 5..90
    val SHORT_BREAK_RANGE = 1..30
    val LONG_BREAK_RANGE = 5..60
    val CYCLE_RANGE = 2..8

    data class Preset(val name: String, val focus: Int, val shortBreak: Int, val longBreak: Int, val every: Int)

    val presets = listOf(
        Preset("Doux 10/5", 10, 5, 10, 3),
        Preset("Court 15/3", 15, 3, 10, 4),
        Preset("Classique 25/5", 25, 5, 15, 4),
        Preset("Long 45/10", 45, 10, 20, 3),
    )

    fun durationMinutes(phase: PomodoroPhase, s: PomodoroState): Int = when (phase) {
        PomodoroPhase.FOCUS -> s.focusMinutes
        PomodoroPhase.SHORT_BREAK -> s.shortBreakMinutes
        PomodoroPhase.LONG_BREAK -> s.longBreakMinutes
    }

    fun durationMillis(phase: PomodoroPhase, s: PomodoroState): Long = durationMinutes(phase, s) * 60_000L

    /**
     * Phase suivante : après une session de concentration, pause courte, ou pause longue
     * toutes les [every] sessions ; après une pause, retour à la concentration.
     */
    fun nextPhase(finished: PomodoroPhase, completedInCycle: Int, every: Int): PomodoroPhase = when (finished) {
        PomodoroPhase.FOCUS ->
            if (completedInCycle > 0 && completedInCycle % every == 0) PomodoroPhase.LONG_BREAK else PomodoroPhase.SHORT_BREAK
        else -> PomodoroPhase.FOCUS
    }

    /** Temps restant affiché, qu'une phase soit en cours, en pause ou pas encore commencée. */
    fun remainingMillis(s: PomodoroState, now: Long): Long = when {
        s.running && s.endsAt != null -> (s.endsAt - now).coerceAtLeast(0)
        s.pausedRemainingMs != null -> s.pausedRemainingMs
        else -> durationMillis(s.phase, s)
    }

    fun sanitize(s: PomodoroState): PomodoroState = s.copy(
        focusMinutes = s.focusMinutes.coerceIn(FOCUS_RANGE),
        shortBreakMinutes = s.shortBreakMinutes.coerceIn(SHORT_BREAK_RANGE),
        longBreakMinutes = s.longBreakMinutes.coerceIn(LONG_BREAK_RANGE),
        sessionsBeforeLongBreak = s.sessionsBeforeLongBreak.coerceIn(CYCLE_RANGE),
    )

    /**
     * Durée de concentration suggérée selon le mode du jour (§06) ; toujours modifiable.
     * Aucune session n'est suggérée en mode Pause.
     */
    fun suggestedFocusMinutes(mode: DayMode): Int? = when (mode) {
        DayMode.PRESERVATION -> 10
        DayMode.PROGRESSION_DOUCE -> 20
        DayMode.CONSOLIDATION -> 30
        DayMode.PAUSE -> null
    }

    fun format(ms: Long): String {
        val total = (ms + 999) / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }

    /** Contenu du widget d'écran d'accueil (texte uniquement, testable). */
    data class WidgetModel(
        val headline: String,
        val time: String,
        val running: Boolean,
        val paused: Boolean,
        val primaryLabel: String,
        val showStop: Boolean,
        val remainingMs: Long,
    )

    fun widgetModel(s: PomodoroState, now: Long): WidgetModel {
        val remaining = remainingMillis(s, now)
        val paused = !s.running && s.pausedRemainingMs != null
        val cycle = if (s.phase == PomodoroPhase.FOCUS) " · ${(s.completedInCycle % s.sessionsBeforeLongBreak) + 1}/${s.sessionsBeforeLongBreak}" else ""
        return WidgetModel(
            headline = when {
                s.running -> s.phase.label + cycle
                paused -> "${s.phase.label} en pause"
                else -> "Prêt · ${s.phase.label.lowercase()}$cycle"
            },
            time = format(remaining),
            running = s.running,
            paused = paused,
            primaryLabel = when {
                s.running -> "⏸ Pause"
                paused -> "▶ Reprendre"
                else -> "▶ Démarrer"
            },
            showStop = s.running || paused,
            remainingMs = remaining,
        )
    }

    /** Contenu de l'icône ronde 1×1. */
    data class MiniModel(
        val label: String,
        val caption: String,
        val running: Boolean,
        val paused: Boolean,
        val isBreak: Boolean,
        val remainingMs: Long,
        val description: String,
    )

    fun miniWidgetModel(s: PomodoroState, now: Long): MiniModel {
        val remaining = remainingMillis(s, now)
        val paused = !s.running && s.pausedRemainingMs != null
        val minutes = durationMinutes(s.phase, s)
        return when {
            s.running -> MiniModel(
                label = format(remaining),
                caption = if (s.phase.isBreak) "pause" else "focus",
                running = true,
                paused = false,
                isBreak = s.phase.isBreak,
                remainingMs = remaining,
                description = "${s.phase.label} en cours, ${format(remaining)} restantes. Toucher pour mettre en pause.",
            )
            paused -> MiniModel(
                label = format(remaining),
                caption = "en pause",
                running = false,
                paused = true,
                isBreak = s.phase.isBreak,
                remainingMs = remaining,
                description = "${s.phase.label} en pause. Toucher pour reprendre.",
            )
            else -> MiniModel(
                label = minutes.toString(),
                caption = if (s.phase.isBreak) "pause" else "min",
                running = false,
                paused = false,
                isBreak = s.phase.isBreak,
                remainingMs = remaining,
                description = "Pomodoro : démarrer ${if (s.phase.isBreak) "une ${s.phase.label.lowercase()}" else "une session"} de $minutes minutes.",
            )
        }
    }
}
