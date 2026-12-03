package com.neurocompass.app.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.neurocompass.app.MainActivity
import com.neurocompass.app.NeuroCompassApp
import com.neurocompass.app.R
import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.SupplementSchedule
import com.neurocompass.app.data.ErrorLog
import com.neurocompass.app.data.SupplementAlarmGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Alarmes exactes et notifications de rappel des compléments. */
class AndroidSupplementAlarms(private val context: Context) : SupplementAlarmGateway {

    private val alarmManager get() = context.getSystemService(AlarmManager::class.java)

    private fun broadcast(action: String, requestCode: Int, slot: SupplementSchedule.Slot? = null): PendingIntent {
        val intent = Intent(context, SupplementReceiver::class.java).setAction(action)
        slot?.let {
            intent.putExtra(EXTRA_SUPPLEMENT, it.supplementId).putExtra(EXTRA_DAY, it.epochDay).putExtra(EXTRA_TIME, it.timeMinutes)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun setExact(at: Long, pi: PendingIntent) {
        val am = alarmManager
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    override fun scheduleNext(atMillis: Long?) {
        val pi = broadcast(SupplementReceiver.ACTION_FIRE, 400)
        if (atMillis == null) alarmManager.cancel(pi) else setExact(atMillis, pi)
    }

    override fun scheduleSnooze(slot: SupplementSchedule.Slot, atMillis: Long) {
        setExact(atMillis, broadcast(SupplementReceiver.ACTION_SNOOZE_FIRE, notificationId(slot) + 1_000_000, slot))
    }

    override fun notifyDose(slot: SupplementSchedule.Slot, title: String, text: String, silent: Boolean) {
        if (!Notifier.canPost(context)) return
        val id = notificationId(slot)
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SUPPLEMENTS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "Pris", broadcast(SupplementReceiver.ACTION_TAKEN, id + 2_000_000, slot))
            .addAction(0, "Pas aujourd'hui", broadcast(SupplementReceiver.ACTION_SKIPPED, id + 3_000_000, slot))
            .addAction(0, "Dans 15 min", broadcast(SupplementReceiver.ACTION_SNOOZE, id + 4_000_000, slot))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // Notifications refusées : la prise reste à confirmer dans l'application.
        }
    }

    override fun cancelDose(slot: SupplementSchedule.Slot) {
        NotificationManagerCompat.from(context).cancel(notificationId(slot))
    }

    companion object {
        const val CHANNEL = "complements"
        const val EXTRA_SUPPLEMENT = "supplement"
        const val EXTRA_DAY = "day"
        const val EXTRA_TIME = "time"

        fun notificationId(slot: SupplementSchedule.Slot): Int =
            40_000 + ((slot.supplementId % 400).toInt() * 1440 + slot.timeMinutes)

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Rappels de compléments", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Rappels aux heures que tu as choisies, avec confirmation de prise. Silencieux pendant tes heures de repos."
                },
            )
        }
    }
}

class SupplementReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? NeuroCompassApp ?: return
        val controller = app.container.repository.supplements
        val slot = if (intent.hasExtra(AndroidSupplementAlarms.EXTRA_SUPPLEMENT)) {
            SupplementSchedule.Slot(
                intent.getLongExtra(AndroidSupplementAlarms.EXTRA_SUPPLEMENT, -1),
                intent.getLongExtra(AndroidSupplementAlarms.EXTRA_DAY, -1),
                intent.getIntExtra(AndroidSupplementAlarms.EXTRA_TIME, -1),
            )
        } else {
            null
        }
        // goAsync() est null si onReceive est appelé hors d'une diffusion système (tests).
        val result: PendingResult? = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    ACTION_FIRE -> controller.onAlarm()
                    ACTION_SNOOZE_FIRE -> slot?.let { controller.onSnooze(it) }
                    ACTION_TAKEN -> slot?.let { controller.confirm(it, IntakeStatus.PRIS) }
                    ACTION_SKIPPED -> slot?.let { controller.confirm(it, IntakeStatus.NON_PRIS) }
                    ACTION_SNOOZE -> slot?.let { controller.snooze(it) }
                    else -> controller.reschedule() // démarrage, mise à jour, changement d'heure
                }
            } catch (e: Exception) {
                ErrorLog.record(context, "RAPPEL COMPLÉMENT", e)
            } finally {
                runCatching { result?.finish() }
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.neurocompass.app.supplement.FIRE"
        const val ACTION_SNOOZE_FIRE = "com.neurocompass.app.supplement.SNOOZE_FIRE"
        const val ACTION_TAKEN = "com.neurocompass.app.supplement.TAKEN"
        const val ACTION_SKIPPED = "com.neurocompass.app.supplement.SKIPPED"
        const val ACTION_SNOOZE = "com.neurocompass.app.supplement.SNOOZE"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
