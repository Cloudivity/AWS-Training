package com.neurocompass.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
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
            } catch (e: Exception) {
                ErrorLog.record(context, "WIDGET POMODORO", e)
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Met à jour tous les widgets Pomodoro posés sur l'écran d'accueil. */
        fun updateAll(context: Context, state: PomodoroState, taskTitle: String?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, PomodoroWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, render(context, state, taskTitle))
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

        private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, PomodoroReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
