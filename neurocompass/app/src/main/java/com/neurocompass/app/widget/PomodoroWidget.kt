package com.neurocompass.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.neurocompass.app.MainActivity
import com.neurocompass.app.NeuroCompassApp
import com.neurocompass.app.R
import com.neurocompass.app.core.Pomodoro
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.data.ErrorLog
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.notifications.PomodoroReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Widget Pomodoro : phase, compte à rebours (chronomètre système, sans réveil de l'application),
 * tâche liée, boutons Démarrer / Pause / Reprendre et Arrêter. Un appui ailleurs ouvre l'onglet Focus.
 */
class PomodoroWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext as? NeuroCompassApp ?: return
        val result = goAsync()
        scope.launch {
            try {
                val repo = app.container.repository
                val state = repo.pomodoro.current()
                val title = state.taskId?.let { repo.getTask(it)?.title }
                appWidgetManager.updateAppWidget(appWidgetIds, render(context, state, title))
            } catch (e: Throwable) {
                // Un widget ne doit jamais faire planter l'application.
                runCatching { ErrorLog.record(context, "WIDGET POMODORO", e) }
            } finally {
                runCatching { result.finish() }
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Met à jour tous les widgets Pomodoro posés sur l'écran d'accueil (grand et icône ronde). */
        fun updateAll(context: Context, state: PomodoroState, taskTitle: String?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, PomodoroWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, render(context, state, taskTitle))
            val miniIds = manager.getAppWidgetIds(ComponentName(context, PomodoroMiniWidget::class.java))
            if (miniIds.isNotEmpty()) manager.updateAppWidget(miniIds, PomodoroMiniWidget.render(context, state))
        }

        fun render(
            context: Context,
            state: PomodoroState,
            taskTitle: String?,
            nowMillis: Long = System.currentTimeMillis(),
            elapsedRealtime: Long = SystemClock.elapsedRealtime(),
        ): RemoteViews {
            val m = Pomodoro.widgetModel(state, nowMillis)
            return RemoteViews(context.packageName, R.layout.widget_pomodoro).apply {
                setInt(
                    R.id.pomo_root,
                    "setBackgroundResource",
                    when {
                        !m.running && !m.paused -> R.drawable.widget_bg_pomodoro_idle
                        state.phase == PomodoroPhase.FOCUS -> R.drawable.widget_bg_pomodoro_focus
                        else -> R.drawable.widget_bg_pomodoro_break
                    },
                )
                setTextViewText(R.id.pomo_headline, m.headline)
                setTextViewText(R.id.pomo_task, taskTitle?.let { "Tâche : $it" } ?: "Session libre")
                if (m.running) {
                    // Le système fait défiler le compte à rebours lui-même, application fermée.
                    setChronometer(R.id.pomo_chrono, elapsedRealtime + m.remainingMs, null, true)
                    setChronometerCountDown(R.id.pomo_chrono, true)
                    setViewVisibility(R.id.pomo_chrono, View.VISIBLE)
                    setViewVisibility(R.id.pomo_time, View.GONE)
                } else {
                    setChronometer(R.id.pomo_chrono, elapsedRealtime, null, false)
                    setViewVisibility(R.id.pomo_chrono, View.GONE)
                    setViewVisibility(R.id.pomo_time, View.VISIBLE)
                    setTextViewText(R.id.pomo_time, m.time)
                }
                setTextViewText(R.id.pomo_toggle, m.primaryLabel)
                setViewVisibility(R.id.pomo_stop, if (m.showStop) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(R.id.pomo_toggle, broadcast(context, PomodoroReceiver.ACTION_TOGGLE, 310))
                setOnClickPendingIntent(R.id.pomo_stop, broadcast(context, PomodoroReceiver.ACTION_STOP, 311))
                setOnClickPendingIntent(
                    R.id.pomo_root,
                    PendingIntent.getActivity(
                        context,
                        312,
                        Intent(context, MainActivity::class.java)
                            .setAction(MainActivity.ACTION_FOCUS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
        }

        internal fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, PomodoroReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}

/**
 * Icône ronde 1×1 : affiche la durée de concentration (25 par défaut). Un appui démarre la
 * session, un autre la met en pause ou la reprend ; pendant la session, le cercle affiche
 * le compte à rebours.
 */
class PomodoroMiniWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext as? NeuroCompassApp ?: return
        val result = goAsync()
        scope.launch {
            try {
                appWidgetManager.updateAppWidget(appWidgetIds, render(context, app.container.repository.pomodoro.current()))
            } catch (e: Throwable) {
                // Un widget ne doit jamais faire planter l'application.
                runCatching { ErrorLog.record(context, "WIDGET POMODORO", e) }
            } finally {
                runCatching { result.finish() }
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun render(
            context: Context,
            state: PomodoroState,
            nowMillis: Long = System.currentTimeMillis(),
            elapsedRealtime: Long = SystemClock.elapsedRealtime(),
        ): RemoteViews {
            val m = Pomodoro.miniWidgetModel(state, nowMillis)
            return RemoteViews(context.packageName, R.layout.widget_pomodoro_mini).apply {
                setImageViewResource(
                    R.id.mini_circle,
                    when {
                        !m.running && !m.paused -> R.drawable.widget_circle_idle
                        m.isBreak -> R.drawable.widget_circle_break
                        else -> R.drawable.widget_circle_focus
                    },
                )
                if (m.running) {
                    setChronometer(R.id.mini_chrono, elapsedRealtime + m.remainingMs, null, true)
                    setChronometerCountDown(R.id.mini_chrono, true)
                    setViewVisibility(R.id.mini_chrono, View.VISIBLE)
                    setViewVisibility(R.id.mini_label, View.GONE)
                } else {
                    setChronometer(R.id.mini_chrono, elapsedRealtime, null, false)
                    setViewVisibility(R.id.mini_chrono, View.GONE)
                    setViewVisibility(R.id.mini_label, View.VISIBLE)
                    setTextViewText(R.id.mini_label, m.label)
                    // Une durée « 25 » s'affiche en grand ; un temps restant « 12:34 » plus petit.
                    setTextViewTextSize(R.id.mini_label, TypedValue.COMPLEX_UNIT_SP, if (m.paused) 14f else 22f)
                }
                setTextViewText(R.id.mini_caption, m.caption)
                setContentDescription(R.id.mini_root, m.description)
                setOnClickPendingIntent(R.id.mini_root, PomodoroWidget.broadcast(context, PomodoroReceiver.ACTION_TOGGLE, 313))
            }
        }
    }
}
