package fr.mycopilot.app.focus

/** POMO-01 : profils prédéfinis, tous modifiables. */
enum class FocusProfile(val label: String, val focusMin: Int, val shortBreakMin: Int, val longBreakMin: Int, val cycles: Int) {
    CLASSIQUE("Pomodoro classique", 25, 5, 20, 4),
    DEEP_WORK("Deep Work", 45, 10, 25, 2),
    COURT("10 minutes", 10, 3, 10, 1),
    MICRO("Micro-action 2 min", 2, 0, 0, 1),
    LIBRE("Libre", 25, 5, 15, 1),
}

enum class Phase(val label: String) { FOCUS("Concentration"), SHORT_BREAK("Pause"), LONG_BREAK("Pause longue") }

data class FocusConfig(
    val focusMin: Int = 25,
    val shortBreakMin: Int = 5,
    val longBreakMin: Int = 20,
    val cyclesBeforeLong: Int = 4,
    val totalCycles: Int = 4,
    val autoStartNext: Boolean = false,
    val vibrate: Boolean = true,
    val sound: Boolean = false,
)

/**
 * État persistant du minuteur, fondé sur des horodatages absolus : il survit à la fermeture,
 * au redémarrage et au mode avion (POMO-04). `running == false && awaitingNext == false` = en pause.
 */
data class FocusTimerState(
    val sessionId: Long,
    val goal: String,
    val profile: String,
    val config: FocusConfig,
    val phase: Phase,
    val cycle: Int,
    val running: Boolean,
    val phaseEndsAt: Long?,
    val remainingMs: Long,
    val awaitingNext: Boolean = false,
    val finished: Boolean = false,
    val focusAccumulatedMs: Long = 0,
    val phaseStartedAt: Long? = null,
    val interruptions: Int = 0,
    val completedCycles: Int = 0,
    val taskId: Long? = null,
    val videoId: Long? = null,
    val projectId: Long? = null,
)

object FocusMachine {
    private const val MIN = 60_000L

    fun durationOf(phase: Phase, c: FocusConfig): Long = when (phase) {
        Phase.FOCUS -> c.focusMin * MIN
        Phase.SHORT_BREAK -> c.shortBreakMin * MIN
        Phase.LONG_BREAK -> c.longBreakMin * MIN
    }

    fun start(sessionId: Long, goal: String, profile: String, config: FocusConfig, now: Long,
              taskId: Long? = null, videoId: Long? = null, projectId: Long? = null): FocusTimerState {
        val d = durationOf(Phase.FOCUS, config)
        return FocusTimerState(
            sessionId = sessionId, goal = goal, profile = profile, config = config,
            phase = Phase.FOCUS, cycle = 1, running = true, phaseEndsAt = now + d, remainingMs = d,
            phaseStartedAt = now, taskId = taskId, videoId = videoId, projectId = projectId,
        )
    }

    fun remaining(s: FocusTimerState, now: Long): Long = when {
        s.finished -> 0
        s.running && s.phaseEndsAt != null -> (s.phaseEndsAt - now).coerceAtLeast(0)
        else -> s.remainingMs
    }

    fun progress(s: FocusTimerState, now: Long): Float {
        val total = durationOf(s.phase, s.config).coerceAtLeast(1)
        return (1f - remaining(s, now).toFloat() / total).coerceIn(0f, 1f)
    }

    private fun focusElapsedSinceStart(s: FocusTimerState, now: Long): Long =
        if (s.phase == Phase.FOCUS && s.running && s.phaseStartedAt != null) (now - s.phaseStartedAt).coerceAtLeast(0) else 0

    fun pause(s: FocusTimerState, now: Long): FocusTimerState {
        if (!s.running) return s
        return s.copy(
            running = false, remainingMs = remaining(s, now), phaseEndsAt = null, phaseStartedAt = null,
            focusAccumulatedMs = s.focusAccumulatedMs + focusElapsedSinceStart(s, now),
        )
    }

    fun resume(s: FocusTimerState, now: Long): FocusTimerState {
        if (s.running || s.finished) return s
        if (s.awaitingNext) return startNext(s, now)
        return s.copy(running = true, phaseEndsAt = now + s.remainingMs, phaseStartedAt = now)
    }

    /** POMO-03 : ajouter du temps à la phase en cours. */
    fun addTime(s: FocusTimerState, minutes: Int, now: Long): FocusTimerState {
        val extra = minutes * MIN
        return if (s.running && s.phaseEndsAt != null) s.copy(phaseEndsAt = s.phaseEndsAt + extra)
        else s.copy(remainingMs = s.remainingMs + extra)
    }

    fun recordInterruption(s: FocusTimerState) = s.copy(interruptions = s.interruptions + 1)

    private fun nextPhase(s: FocusTimerState): Pair<Phase, Int>? = when (s.phase) {
        Phase.FOCUS -> {
            if (s.cycle >= s.config.totalCycles) null
            else if (s.cycle % s.config.cyclesBeforeLong == 0 && s.config.longBreakMin > 0) Phase.LONG_BREAK to s.cycle
            else if (s.config.shortBreakMin > 0) Phase.SHORT_BREAK to s.cycle
            else Phase.FOCUS to s.cycle + 1
        }
        Phase.SHORT_BREAK, Phase.LONG_BREAK -> Phase.FOCUS to s.cycle + 1
    }

    /**
     * Fin de phase. Le cycle suivant ne démarre jamais automatiquement sans option activée (POMO-03).
     * Après une longue absence (appareil éteint), une seule transition est appliquée, sans enchaînement.
     */
    fun onPhaseEnd(s: FocusTimerState, now: Long, stale: Boolean = false): FocusTimerState {
        if (s.finished) return s
        val focusDone = s.phase == Phase.FOCUS
        val accumulated = s.focusAccumulatedMs + if (focusDone) {
            val start = s.phaseStartedAt
            val end = s.phaseEndsAt ?: now
            if (start != null) (minOf(end, now) - start).coerceAtLeast(0) else 0
        } else 0
        val completed = s.completedCycles + if (focusDone) 1 else 0
        val next = nextPhase(s)
            ?: return s.copy(running = false, finished = true, phaseEndsAt = null, remainingMs = 0, focusAccumulatedMs = accumulated, completedCycles = completed, phaseStartedAt = null)
        val (phase, cycle) = next
        val d = durationOf(phase, s.config)
        val auto = s.config.autoStartNext && !stale
        return s.copy(
            phase = phase, cycle = cycle, running = auto, awaitingNext = !auto,
            phaseEndsAt = if (auto) now + d else null, remainingMs = d,
            phaseStartedAt = if (auto) now else null,
            focusAccumulatedMs = accumulated, completedCycles = completed,
        )
    }

    fun startNext(s: FocusTimerState, now: Long): FocusTimerState =
        s.copy(running = true, awaitingNext = false, phaseEndsAt = now + s.remainingMs, phaseStartedAt = now)

    /** POMO-03 : passer la pause. */
    fun skipBreak(s: FocusTimerState, now: Long): FocusTimerState {
        if (s.phase == Phase.FOCUS) return s
        val d = durationOf(Phase.FOCUS, s.config)
        return s.copy(phase = Phase.FOCUS, cycle = s.cycle + 1, running = true, awaitingNext = false,
            phaseEndsAt = now + d, remainingMs = d, phaseStartedAt = now)
    }

    /** Arrêt sans pénalité : le temps déjà concentré est conservé. */
    fun stop(s: FocusTimerState, now: Long): FocusTimerState {
        val acc = s.focusAccumulatedMs + focusElapsedSinceStart(s, now)
        return s.copy(running = false, finished = true, phaseEndsAt = null, remainingMs = 0, focusAccumulatedMs = acc, phaseStartedAt = null)
    }
}
