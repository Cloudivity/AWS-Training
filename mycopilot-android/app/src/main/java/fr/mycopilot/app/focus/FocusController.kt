package fr.mycopilot.app.focus

import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.CaptureEntity
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.FocusSessionEntity
import fr.mycopilot.app.data.db.FocusStatus
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.notify.AlarmScheduler
import fr.mycopilot.app.notify.Channels
import fr.mycopilot.app.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Pilote le minuteur : persistance, alarme de fin de phase, notification persistante (POMO-03/04/09).
 * Fonctionne hors connexion et écran éteint ; l'état est restauré après fermeture ou redémarrage.
 */
class FocusController(
    private val ctx: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val scope: CoroutineScope,
) {
    private val prefs = ctx.getSharedPreferences("focus_timer", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FocusTimerState?> = _state.asStateFlow()

    /** Vrai pendant un bloc de concentration actif : filtre des rappels ordinaires (POMO-06). */
    fun isFocusActive(): Boolean = _state.value?.let { !it.finished && it.phase == Phase.FOCUS && it.running } == true
    fun focusEndsAt(): Long? = _state.value?.takeIf { isFocusActive() }?.phaseEndsAt

    fun start(goal: String, profile: String, config: FocusConfig, taskId: Long? = null, videoId: Long? = null, projectId: Long? = null, onStarted: suspend (Long) -> Unit = {}) {
        scope.launch {
            _state.value?.takeIf { !it.finished }?.let { finalize(FocusMachine.stop(it, now()), FocusStatus.PARTIELLE) }
            val id = db.focus().upsert(
                FocusSessionEntity(
                    goal = goal.ifBlank { "Session libre" }, profile = profile, taskId = taskId, videoId = videoId,
                    projectId = projectId, plannedFocusMin = config.focusMin, plannedCycles = config.totalCycles,
                )
            )
            apply(FocusMachine.start(id, goal.ifBlank { "Session libre" }, profile, config, now(), taskId, videoId, projectId))
            onStarted(id)
        }
    }

    fun pause() = mutate { FocusMachine.pause(it, now()) }
    fun resume() = mutate { FocusMachine.resume(it, now()) }
    fun addTime(minutes: Int) = mutate { FocusMachine.addTime(it, minutes, now()) }
    fun skipBreak() = mutate { FocusMachine.skipBreak(it, now()) }
    fun startNext() = mutate { FocusMachine.startNext(it, now()) }

    /** Arrêt ou abandon : aucune pénalité, la session partielle est enregistrée (POMO-07/08). */
    fun stop() {
        val s = _state.value ?: return
        if (s.finished) { clear(); return }
        val stopped = FocusMachine.stop(s, now())
        scope.launch { finalize(stopped, if (stopped.completedCycles > 0) FocusStatus.PARTIELLE else FocusStatus.ABANDONNEE) }
    }

    fun dismissSummary() = clear()

    /** POMO-05 : capture d'une distraction sans arrêter le chronomètre. */
    fun captureDistraction(text: String) {
        if (text.isBlank()) return
        mutate { FocusMachine.recordInterruption(it) }
        scope.launch { db.captures().upsert(CaptureEntity(text = text.trim(), source = CaptureSource.FOCUS)) }
    }

    /** Alarme de fin de phase (ou restauration après redémarrage). */
    fun onAlarm() {
        val s = _state.value ?: return
        val t = now()
        val endsAt = s.phaseEndsAt ?: return
        if (!s.running || t < endsAt - 1_500) { schedule(s); return }
        val stale = t - endsAt > 10 * 60_000L
        val next = FocusMachine.onPhaseEnd(s, t, stale)
        if (next.finished) {
            scope.launch { finalize(next, FocusStatus.TERMINEE) }
        } else {
            apply(next)
            scope.launch { db.focus().get(s.sessionId)?.let { db.focus().upsert(it.copy(completedCycles = next.completedCycles, focusSeconds = next.focusAccumulatedMs / 1000)) } }
        }
        if (!stale) alertPhaseEnd(s.phase, next)
    }

    fun restore() {
        val s = _state.value ?: return
        if (s.finished) return
        if (s.running && s.phaseEndsAt != null && now() >= s.phaseEndsAt) onAlarm() else apply(s)
    }

    /* ------------------------------------------------------------------ */

    private fun mutate(f: (FocusTimerState) -> FocusTimerState) {
        val s = _state.value ?: return
        if (s.finished) return
        apply(f(s))
    }

    private fun apply(s: FocusTimerState) {
        _state.value = s
        persist(s)
        schedule(s)
        refreshNotification(s)
    }

    private suspend fun finalize(s: FocusTimerState, status: FocusStatus) {
        db.focus().get(s.sessionId)?.let {
            db.focus().upsert(
                it.copy(
                    endedAt = now(), focusSeconds = s.focusAccumulatedMs / 1000, completedCycles = s.completedCycles,
                    interruptions = s.interruptions, status = status,
                )
            )
        }
        db.history().insert(HistoryEntity(entityType = "focus", entityId = s.sessionId, text = "Session « ${s.goal} » : ${status.label}, ${Dates.formatDuration(s.focusAccumulatedMs / 1000)} de concentration", automatic = true))
        val done = s.copy(finished = true, running = false, phaseEndsAt = null)
        _state.value = done
        persist(done)
        alarms.cancel(REQ_PHASE_END, alarmIntent())
        notifier.cancel(NOTIF_ONGOING)
    }

    private fun clear() {
        _state.value = null
        prefs.edit().remove("state").apply()
        alarms.cancel(REQ_PHASE_END, alarmIntent())
        notifier.cancel(NOTIF_ONGOING)
    }

    private fun alarmIntent() = Intent(ctx, FocusReceiver::class.java).setAction(FocusReceiver.ACTION_PHASE_END)

    private fun schedule(s: FocusTimerState) {
        val endsAt = s.phaseEndsAt
        if (s.running && endsAt != null && !s.finished) alarms.set(REQ_PHASE_END, endsAt, alarmIntent())
        else alarms.cancel(REQ_PHASE_END, alarmIntent())
    }

    private fun action(label: String, action: String, code: Int) = NotificationCompat.Action(
        0, label,
        android.app.PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, FocusReceiver::class.java).setAction(action),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )

    private fun refreshNotification(s: FocusTimerState) {
        if (s.finished) { notifier.cancel(NOTIF_ONGOING); return }
        val title = "${s.phase.label} · cycle ${s.cycle}/${s.config.totalCycles}"
        val text = when {
            s.awaitingNext -> "Phase terminée. ${s.phase.label} proposée : à démarrer quand vous voulez."
            !s.running -> "En pause — ${Dates.formatTimecode(s.remainingMs)} restantes · ${s.goal}"
            else -> s.goal
        }
        val b = notifier.builder(Channels.FOCUS, title, text)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(notifier.openAppIntent("focus", REQ_OPEN))
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        if (s.running && s.phaseEndsAt != null) {
            b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(s.phaseEndsAt).setShowWhen(true)
            b.addAction(action("Pause", FocusReceiver.ACTION_PAUSE, 11))
        } else if (s.awaitingNext) {
            b.addAction(action("Démarrer", FocusReceiver.ACTION_NEXT, 12))
            if (s.phase != Phase.FOCUS) b.addAction(action("Passer la pause", FocusReceiver.ACTION_SKIP, 14))
        } else {
            b.addAction(action("Reprendre", FocusReceiver.ACTION_RESUME, 13))
        }
        b.addAction(action("Arrêter", FocusReceiver.ACTION_STOP, 15))
        notifier.post(NOTIF_ONGOING, b)
    }

    private fun alertPhaseEnd(ended: Phase, next: FocusTimerState) {
        val text = when {
            next.finished -> "Session terminée : ${Dates.formatDuration(next.focusAccumulatedMs / 1000)} de concentration. Notez la prochaine étape si vous le souhaitez."
            ended == Phase.FOCUS -> "Fin du bloc de concentration. ${next.phase.label} proposée."
            else -> "Fin de la pause. Le cycle suivant attend votre feu vert."
        }
        val channel = if (next.config.sound) Channels.FOCUS_FIN_SON else Channels.FOCUS_FIN
        notifier.post(NOTIF_PHASE, notifier.builder(channel, "Focus", text).setContentIntent(notifier.openAppIntent("focus", REQ_OPEN + 1)).setTimeoutAfter(10 * 60_000L))
    }

    private fun now() = System.currentTimeMillis()

    /* ---------------------------- Persistance ---------------------------- */

    private fun persist(s: FocusTimerState) {
        val c = s.config
        val o = JSONObject().apply {
            put("sessionId", s.sessionId); put("goal", s.goal); put("profile", s.profile)
            put("focusMin", c.focusMin); put("shortBreakMin", c.shortBreakMin); put("longBreakMin", c.longBreakMin)
            put("cyclesBeforeLong", c.cyclesBeforeLong); put("totalCycles", c.totalCycles); put("autoStartNext", c.autoStartNext)
            put("vibrate", c.vibrate); put("sound", c.sound)
            put("phase", s.phase.name); put("cycle", s.cycle); put("running", s.running)
            put("phaseEndsAt", s.phaseEndsAt ?: -1L); put("remainingMs", s.remainingMs)
            put("awaitingNext", s.awaitingNext); put("finished", s.finished)
            put("focusAccumulatedMs", s.focusAccumulatedMs); put("phaseStartedAt", s.phaseStartedAt ?: -1L)
            put("interruptions", s.interruptions); put("completedCycles", s.completedCycles)
            put("taskId", s.taskId ?: -1L); put("videoId", s.videoId ?: -1L); put("projectId", s.projectId ?: -1L)
        }
        prefs.edit().putString("state", o.toString()).commit()
    }

    private fun load(): FocusTimerState? = prefs.getString("state", null)?.let { json ->
        runCatching {
            val o = JSONObject(json)
            fun optId(k: String) = o.optLong(k, -1L).takeIf { it >= 0 }
            FocusTimerState(
                sessionId = o.getLong("sessionId"), goal = o.getString("goal"), profile = o.getString("profile"),
                config = FocusConfig(
                    o.getInt("focusMin"), o.getInt("shortBreakMin"), o.getInt("longBreakMin"), o.getInt("cyclesBeforeLong"),
                    o.getInt("totalCycles"), o.getBoolean("autoStartNext"), o.optBoolean("vibrate", true), o.optBoolean("sound", false),
                ),
                phase = Phase.valueOf(o.getString("phase")), cycle = o.getInt("cycle"), running = o.getBoolean("running"),
                phaseEndsAt = optId("phaseEndsAt"), remainingMs = o.getLong("remainingMs"),
                awaitingNext = o.getBoolean("awaitingNext"), finished = o.getBoolean("finished"),
                focusAccumulatedMs = o.getLong("focusAccumulatedMs"), phaseStartedAt = optId("phaseStartedAt"),
                interruptions = o.getInt("interruptions"), completedCycles = o.getInt("completedCycles"),
                taskId = optId("taskId"), videoId = optId("videoId"), projectId = optId("projectId"),
            )
        }.getOrNull()
    }

    companion object {
        const val NOTIF_ONGOING = 7001
        const val NOTIF_PHASE = 7002
        private const val REQ_PHASE_END = 7100
        private const val REQ_OPEN = 7200
    }
}
