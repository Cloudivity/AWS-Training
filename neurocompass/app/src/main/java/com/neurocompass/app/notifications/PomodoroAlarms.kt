package com.neurocompass.app.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.neurocompass.app.MainActivity
import com.neurocompass.app.NeuroCompassApp
import com.neurocompass.app.R
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.data.ErrorLog
import com.neurocompass.app.data.PomodoroAlarmGateway
import com.neurocompass.app.data.PomodoroState
import com.neurocompass.app.widget.PomodoroWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Alarme exacte de fin de phase et notifications du minuteur.
 * Le compte à rebours est affiché par une notification silencieuse (chronomètre système),
 * sans service au premier plan.
 */
class AndroidPomodoroAlarms(private val context: Context) : PomodoroAlarmGateway {

    private val alarmManager get() = context.getSystemService(AlarmManager::class.java)

    private fun pending(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, PomodoroReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    override fun schedule(endsAt: Long) {
        val pi = pending(PomodoroReceiver.ACTION_FINISH, 300)
        val am = alarmManager
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pi)
        }
    }

    override fun cancel() {
        alarmManager.cancel(pending(PomodoroReceiver.ACTION_FINISH, 300))
    }

    override fun showRunning(phase: PomodoroPhase, endsAt: Long, taskTitle: String?) {
        if (!Notifier.canPost(context)) return
        val open = PendingIntent.getActivity(
            context,
            301,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(phase.label + (taskTitle?.let { " · $it" } ?: ""))
            .setContentText(if (phase.isBreak) "Pause en cours" else "Session de concentration en cours")
            .setWhen(endsAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setContentIntent(open)
            .addAction(0, "Pause", pending(PomodoroReceiver.ACTION_PAUSE, 302))
            .addAction(0, "Arrêter", pending(PomodoroReceiver.ACTION_STOP, 303))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_RUNNING, n)
        } catch (e: SecurityException) {
            // Permission retirée : le minuteur continue dans l'application.
        }
    }

    override fun clearRunning() {
        NotificationManagerCompat.from(context).cancel(ID_RUNNING)
    }

    override fun onStateChanged(state: PomodoroState, taskTitle: String?) {
        runCatching { PomodoroWidget.updateAll(context, state, taskTitle) }
            .onFailure { ErrorLog.record(context, "WIDGET POMODORO", it) }
    }

    override fun notifyFinished(title: String, text: String, silent: Boolean, vibrate: Boolean) {
        if (Notifier.canPost(context)) {
            val open = PendingIntent.getActivity(
                context,
                304,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setSilent(silent)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            try {
                NotificationManagerCompat.from(context).notify(ID_DONE, n)
            } catch (e: SecurityException) {
                // Rien : la fin de phase est visible dans l'application.
            }
        }
        if (vibrate) vibrate()
    }

    private fun vibrate() {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 200, 300), -1)) }
    }

    companion object {
        const val CHANNEL_RUNNING = "pomodoro_en_cours"
        const val CHANNEL_DONE = "pomodoro_fin"
        private const val ID_RUNNING = 3001
        private const val ID_DONE = 3002

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_RUNNING, "Minuteur en cours", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Compte à rebours silencieux de la session Pomodoro."
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Fin de session Pomodoro", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Signale la fin d'une session ou d'une pause que tu as lancée. Silencieux pendant tes heures de repos."
                    enableVibration(false)
                },
            )
        }
    }
}

/** Fin de phase, actions de la notification et reprogrammation après redémarrage. */
class PomodoroReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? NeuroCompassApp ?: return
        val controller = app.container.repository.pomodoro
        // goAsync() est null si onReceive est appelé hors d'une diffusion système (tests).
        val result: PendingResult? = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_FINISH -> controller.onPhaseFinished()
                    ACTION_PAUSE -> controller.pause()
                    ACTION_STOP -> controller.stop()
                    ACTION_TOGGLE -> controller.toggle()
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> controller.reconcile()
                }
            } catch (e: Throwable) {
                runCatching { ErrorLog.record(context, "POMODORO", e) }
            } finally {
                runCatching { result?.finish() }
            }
        }
    }

    companion object {
        const val ACTION_FINISH = "com.neurocompass.app.pomodoro.FINISH"
        const val ACTION_PAUSE = "com.neurocompass.app.pomodoro.PAUSE"
        const val ACTION_STOP = "com.neurocompass.app.pomodoro.STOP"
        const val ACTION_TOGGLE = "com.neurocompass.app.pomodoro.TOGGLE"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
