package com.neurocompass.app.data

import com.neurocompass.app.core.NotificationPolicy
import com.neurocompass.app.core.Pomodoro
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.core.TaskStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Accès système du minuteur : alarme exacte de fin de phase et notifications. */
interface PomodoroAlarmGateway {
    fun schedule(endsAt: Long)
    fun cancel()
    fun showRunning(phase: PomodoroPhase, endsAt: Long, taskTitle: String?)
    fun clearRunning()
    fun notifyFinished(title: String, text: String, silent: Boolean, vibrate: Boolean)

    /** Nouvel état du minuteur (mise à jour du widget d'écran d'accueil). */
    fun onStateChanged(state: PomodoroState, taskTitle: String?) {}
}

/**
 * Machine à états du Pomodoro. L'état est persisté (heure de fin absolue) : le minuteur
 * continue écran éteint ou application fermée, et une alarme exacte signale la fin de phase.
 * Toutes les transitions sont sérialisées et la fin de phase est idempotente
 * (elle peut être déclenchée par l'alarme ou par l'écran, sans double comptage).
 */
class PomodoroController(
    private val dao: AppDao,
    private val clock: AppClock,
    private val alarms: PomodoroAlarmGateway,
) {
    private val mutex = Mutex()

    val state: Flow<PomodoroState> = dao.observePomodoro().map { it ?: PomodoroState() }

    suspend fun current(): PomodoroState = dao.getPomodoro() ?: PomodoroState()

    /** Modifie les réglages ; la phase en cours garde sa durée, les suivantes utilisent les nouvelles. */
    suspend fun updateSettings(transform: (PomodoroState) -> PomodoroState) = transition {
        val s = current()
        val t = Pomodoro.sanitize(transform(s))
        dao.upsertPomodoro(
            s.copy(
                focusMinutes = t.focusMinutes,
                shortBreakMinutes = t.shortBreakMinutes,
                longBreakMinutes = t.longBreakMinutes,
                sessionsBeforeLongBreak = t.sessionsBeforeLongBreak,
                autoStartBreaks = t.autoStartBreaks,
                autoStartFocus = t.autoStartFocus,
                alertEnabled = t.alertEnabled,
                vibrate = t.vibrate,
            ),
        )
    }

    suspend fun selectTask(taskId: Long?) = transition {
        val s = current()
        dao.upsertPomodoro(s.copy(taskId = taskId))
        if (s.running && s.endsAt != null) alarms.showRunning(s.phase, s.endsAt, taskTitle(taskId))
    }

    /** Démarre la phase courante, ou reprend après une pause. */
    suspend fun start() = transition {
        val s = current()
        if (!s.running) begin(s)
    }

    /** Démarre une session de concentration pour une tâche (depuis une tâche, l'agenda, l'aide au démarrage). */
    suspend fun startFocusFor(taskId: Long?) = transition {
        var s = current()
        if (s.running || s.pausedRemainingMs != null) s = interruptInternal(s)
        begin(s.copy(phase = PomodoroPhase.FOCUS, taskId = taskId ?: s.taskId))
    }

    suspend fun pause() = transition { pauseInternal(current()) }

    /** Bouton unique du widget : démarrer, mettre en pause ou reprendre. */
    suspend fun toggle() = transition {
        val s = current()
        if (s.running) pauseInternal(s) else begin(s)
    }

    /** Republie l'état (après une restauration ou une suppression des données). */
    suspend fun refreshWidgets() = publish()

    private suspend fun pauseInternal(s: PomodoroState) {
        if (!s.running || s.endsAt == null) return
        dao.upsertPomodoro(s.copy(running = false, endsAt = null, pausedRemainingMs = (s.endsAt - clock.nowMillis()).coerceAtLeast(1_000)))
        alarms.cancel()
        alarms.clearRunning()
        setFocusUntil(null)
    }

    /** Arrêt sans sanction : la session est enregistrée comme interrompue, le cycle est conservé. */
    suspend fun stop() = transition {
        val s = interruptInternal(current())
        dao.upsertPomodoro(s.copy(phase = PomodoroPhase.FOCUS))
    }

    /** Passe à la phase suivante sans la démarrer. */
    suspend fun skip() = transition {
        val s = interruptInternal(current())
        // Une session passée ne compte pas dans le cycle : on propose une pause courte.
        val next = if (s.phase == PomodoroPhase.FOCUS) PomodoroPhase.SHORT_BREAK else PomodoroPhase.FOCUS
        dao.upsertPomodoro(s.copy(phase = next, completedInCycle = if (s.phase == PomodoroPhase.LONG_BREAK) 0 else s.completedInCycle))
    }

    suspend fun resetCycle() = transition {
        dao.upsertPomodoro(current().copy(completedInCycle = 0))
    }

    /**
     * Fin de phase (alarme ou écran). Idempotent : ne fait rien si la phase n'est pas terminée.
     * Retourne true si une transition a eu lieu.
     */
    suspend fun onPhaseFinished(): Boolean = transition {
        val s = current()
        val now = clock.nowMillis()
        val endsAt = s.endsAt
        if (!s.running || endsAt == null || now < endsAt - 1_500) return@transition false

        s.currentSessionId?.let { id ->
            dao.getFocusSession(id)?.let {
                dao.updateFocusSession(it.copy(completed = true, endedAt = endsAt, actualSeconds = it.plannedMinutes * 60))
            }
        }
        val finished = s.phase
        val completed = if (finished == PomodoroPhase.FOCUS) s.completedInCycle + 1 else s.completedInCycle
        val next = Pomodoro.nextPhase(finished, completed, s.sessionsBeforeLongBreak)
        val cycle = if (finished == PomodoroPhase.LONG_BREAK) 0 else completed
        // Si la fin date de plus d'une minute (téléphone éteint…), on n'enchaîne pas automatiquement.
        val late = now - endsAt > 60_000
        val autoStart = !late && ((next.isBreak && s.autoStartBreaks) || (!next.isBreak && s.autoStartFocus))

        var ns = s.copy(
            phase = next,
            running = false,
            endsAt = null,
            pausedRemainingMs = null,
            currentSessionId = null,
            completedInCycle = cycle,
        )
        if (finished == PomodoroPhase.FOCUS) setFocusUntil(null)
        alarms.cancel()
        alarms.clearRunning()
        if (autoStart) ns = begin(ns) else dao.upsertPomodoro(ns)

        if (s.alertEnabled) {
            val profile = dao.getProfile()
            val quiet = profile != null &&
                NotificationPolicy.isQuiet(clock.nowMinutes(), profile.quietStartMinutes, profile.quietEndMinutes)
            val nextMinutes = Pomodoro.durationMinutes(next, ns)
            val title = if (finished == PomodoroPhase.FOCUS) "Session terminée" else "Pause terminée"
            val text = when {
                autoStart && next.isBreak -> "${next.label} de $nextMinutes min commencée."
                autoStart -> "Nouvelle session de $nextMinutes min commencée."
                next.isBreak -> "${next.label} de $nextMinutes min proposée, si tu veux."
                else -> "Une nouvelle session est possible, ou tu peux t'arrêter là."
            }
            alarms.notifyFinished(title, text, silent = quiet, vibrate = s.vibrate && !quiet)
        }
        true
    }

    /** Au démarrage de l'app ou du téléphone : termine une phase échue ou reprogramme l'alarme. */
    suspend fun reconcile() {
        val s = current()
        if (!s.running || s.endsAt == null) return
        if (s.endsAt <= clock.nowMillis()) {
            onPhaseFinished()
        } else {
            alarms.schedule(s.endsAt)
            alarms.showRunning(s.phase, s.endsAt, taskTitle(s.taskId))
            // Après un redémarrage, le chronomètre du widget doit être recalé.
            publish()
        }
    }

    fun cancelSystemAlarms() {
        alarms.cancel()
        alarms.clearRunning()
    }

    // --- Interne (appelé sous verrou) -----------------------------------------------------------

    private suspend fun begin(s: PomodoroState): PomodoroState {
        val now = clock.nowMillis()
        val resuming = s.pausedRemainingMs != null && s.currentSessionId != null
        val duration = s.pausedRemainingMs ?: Pomodoro.durationMillis(s.phase, s)
        val sessionId = if (resuming) {
            s.currentSessionId
        } else {
            dao.insertFocusSession(
                FocusSession(
                    epochDay = clock.today(),
                    taskId = if (s.phase == PomodoroPhase.FOCUS) s.taskId else null,
                    phase = s.phase,
                    plannedMinutes = Pomodoro.durationMinutes(s.phase, s),
                    startedAt = now,
                ),
            )
        }
        val endsAt = now + duration
        val ns = s.copy(running = true, endsAt = endsAt, pausedRemainingMs = null, currentSessionId = sessionId)
        dao.upsertPomodoro(ns)
        if (s.phase == PomodoroPhase.FOCUS) {
            setFocusUntil(endsAt)
            s.taskId?.let { id ->
                dao.getTask(id)?.takeIf { it.status.isOpen }?.let {
                    dao.updateTask(it.copy(status = TaskStatus.EN_COURS, startedAt = it.startedAt ?: now))
                }
            }
        }
        alarms.schedule(endsAt)
        alarms.showRunning(s.phase, endsAt, taskTitle(s.taskId))
        return ns
    }

    /** Enregistre la session en cours comme interrompue et remet le minuteur à l'arrêt. */
    private suspend fun interruptInternal(s: PomodoroState): PomodoroState {
        val now = clock.nowMillis()
        s.currentSessionId?.let { id ->
            dao.getFocusSession(id)?.let { session ->
                val planned = session.plannedMinutes * 60_000L
                val remaining = when {
                    s.running && s.endsAt != null -> (s.endsAt - now).coerceAtLeast(0)
                    else -> s.pausedRemainingMs ?: 0
                }
                val elapsed = ((planned - remaining) / 1000).toInt().coerceAtLeast(0)
                dao.updateFocusSession(session.copy(endedAt = now, actualSeconds = elapsed, completed = false))
            }
        }
        val ns = s.copy(running = false, endsAt = null, pausedRemainingMs = null, currentSessionId = null)
        dao.upsertPomodoro(ns)
        alarms.cancel()
        alarms.clearRunning()
        if (s.phase == PomodoroPhase.FOCUS) setFocusUntil(null)
        return ns
    }

    private suspend fun setFocusUntil(until: Long?) {
        dao.getProfile()?.let { dao.upsertProfile(it.copy(focusUntil = until)) }
    }

    private suspend fun taskTitle(taskId: Long?): String? = taskId?.let { dao.getTask(it)?.title }

    /** Toute transition se fait sous verrou, puis l'état est publié (widget). */
    private suspend fun <T> transition(block: suspend () -> T): T = mutex.withLock {
        val result = block()
        publish()
        result
    }

    private suspend fun publish() {
        val s = current()
        alarms.onStateChanged(s, taskTitle(s.taskId))
    }
}
