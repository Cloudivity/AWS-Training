package fr.mycopilot.app.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.R

object Channels {
    const val RAPPELS = "rappels"
    const val FOCUS = "focus"
    const val FOCUS_FIN = "focus_fin"
    const val FOCUS_FIN_SON = "focus_fin_son"
    const val FLOTTANTS = "flottants"
    const val CRITIQUES = "critiques"
}

/**
 * Notifications privées par défaut (UX-05) : sur l'écran verrouillé, seule une version neutre est visible.
 * Aucun son n'est imposé ; les rappels critiques configurés localement ont un canal distinct (§11).
 */
class Notifier(private val ctx: Context) {
    private val nm = NotificationManagerCompat.from(ctx)

    fun createChannels() {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val channels = listOf(
            NotificationChannel(Channels.RAPPELS, "Rappels", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tâches, relances, rendez-vous et vidéos à revoir"
                setSound(null, null)
            },
            NotificationChannel(Channels.FOCUS, "Minuteur en cours", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Notification persistante facultative du Pomodoro"
                setShowBadge(false)
            },
            NotificationChannel(Channels.FOCUS_FIN, "Fin de phase (vibration)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Fin de concentration ou de pause, sans son"
                setSound(null, null)
                enableVibration(true)
            },
            NotificationChannel(Channels.FOCUS_FIN_SON, "Fin de phase (son)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Fin de concentration ou de pause, avec son (option)"
                enableVibration(true)
            },
            NotificationChannel(Channels.FLOTTANTS, "Messages discrets", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Repli des messages flottants lorsque l'affichage par-dessus les applications est indisponible"
                setSound(null, null)
            },
            NotificationChannel(Channels.CRITIQUES, "Rappels critiques configurés", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rappels que vous avez marqués comme critiques (ex. traitement prescrit)"
            },
        )
        manager.createNotificationChannels(channels)
    }

    fun canPost(): Boolean =
        nm.areNotificationsEnabled() && (
            android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            )

    fun openAppIntent(route: String?, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        return PendingIntent.getActivity(ctx, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun builder(channel: String, title: String, text: String, sensitive: Boolean = true): NotificationCompat.Builder {
        val public = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("MY COPILOT")
            .setContentText(if (channel == Channels.FOCUS) "Minuteur en cours" else "Un rappel vous attend")
            .build()
        return NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(if (sensitive) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setPublicVersion(public)
            .setAutoCancel(true)
    }

    fun post(id: Int, builder: NotificationCompat.Builder): Boolean {
        if (!canPost()) return false
        return try {
            nm.notify(id, builder.build()); true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(id: Int) = nm.cancel(id)
}

/** Alarmes exactes si autorisées, sinon inexactes (le système peut alors décaler de quelques minutes). */
class AlarmScheduler(private val ctx: Context) {
    private val am = ctx.getSystemService(AlarmManager::class.java)

    fun exactAllowed(): Boolean = am.canScheduleExactAlarms()

    private fun pending(requestCode: Int, intent: Intent, create: Boolean): PendingIntent? =
        PendingIntent.getBroadcast(
            ctx, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE,
        )

    fun set(requestCode: Int, at: Long, intent: Intent) {
        val pi = pending(requestCode, intent, true) ?: return
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(requestCode: Int, intent: Intent) {
        pending(requestCode, intent, false)?.let { am.cancel(it); it.cancel() }
    }
}
