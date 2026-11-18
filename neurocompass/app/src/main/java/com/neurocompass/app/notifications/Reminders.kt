package com.neurocompass.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.neurocompass.app.MainActivity
import com.neurocompass.app.NeuroCompassApp
import com.neurocompass.app.R
import com.neurocompass.app.core.NotificationPolicy
import com.neurocompass.app.core.hhmm
import com.neurocompass.app.data.PlanBlock
import com.neurocompass.app.data.ReminderGateway
import com.neurocompass.app.data.UserProfile
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object Notifier {
    const val CHANNEL_ESSENTIAL = "essentiel"
    const val CHANNEL_GENTLE = "doux"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ESSENTIAL, "Rendez-vous essentiels", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Rappels des rendez-vous que tu as marqués comme essentiels."
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GENTLE, "Rappels discrets", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Check-in facultatif. Toujours silencieux, jamais insistant."
            },
        )
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun post(context: Context, id: Int, title: String, text: String, essential: Boolean, silent: Boolean) {
        if (!canPost(context)) return
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, if (essential && !silent) CHANNEL_ESSENTIAL else CHANNEL_GENTLE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setSilent(silent)
            .setOnlyAlertOnce(true)
            .setPriority(if (essential && !silent) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // Permission retirée entre-temps : on n'insiste pas.
        }
    }
}

/** Implémentation WorkManager des rappels (aucun réseau requis). */
class WorkManagerReminders(private val context: Context) : ReminderGateway {

    private val wm get() = WorkManager.getInstance(context)

    override fun scheduleEssential(block: PlanBlock) {
        val at = LocalDate.ofEpochDay(block.epochDay).atStartOfDay().plusMinutes((block.startMinutes - 15).toLong())
        val delay = millisUntil(at)
        if (delay <= 0) return
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_KIND to ReminderWorker.KIND_ESSENTIAL, ReminderWorker.KEY_BLOCK to block.id))
            .build()
        wm.enqueueUniqueWork("essential_${block.id}", ExistingWorkPolicy.REPLACE, req)
    }

    override fun cancelEssential(blockId: Long) {
        wm.cancelUniqueWork("essential_$blockId")
    }

    override fun rescheduleDaily(profile: UserProfile) {
        if (!profile.notificationsEnabled) {
            wm.cancelUniqueWork(DAILY)
            return
        }
        val now = LocalDateTime.now()
        var at = now.toLocalDate().atStartOfDay().plusMinutes(profile.checkInReminderMinutes.toLong())
        if (!at.isAfter(now)) at = at.plusDays(1)
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(millisUntil(at), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_KIND to ReminderWorker.KIND_CHECKIN))
            .build()
        wm.enqueueUniqueWork(DAILY, ExistingWorkPolicy.REPLACE, req)
    }

    override fun cancelAll() {
        wm.cancelAllWork()
    }

    private fun millisUntil(at: LocalDateTime): Long =
        at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis()

    companion object {
        const val DAILY = "daily_checkin"
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as NeuroCompassApp
        val repo = app.container.repository
        val profile = repo.profileNow()
        val today = repo.today()
        val planDay = repo.planDay(today).first()
        val checkIn = repo.checkIn(today).first()
        val ctx = NotificationPolicy.Context(
            nowMinutes = repo.clock.nowMinutes(),
            nowMillis = repo.clock.nowMillis(),
            notificationsEnabled = profile.notificationsEnabled,
            pauseActive = profile.pauseActive,
            distressActive = profile.distressActive,
            quietStartMinutes = profile.quietStartMinutes,
            quietEndMinutes = profile.quietEndMinutes,
            focusUntil = profile.focusUntil,
            mode = planDay?.manualMode ?: planDay?.lastSuggestedMode,
            checkInDoneToday = checkIn != null && !checkIn.isEmpty,
            checkInSkippedToday = planDay?.checkInSkipped == true,
        )
        when (inputData.getString(KEY_KIND)) {
            KIND_CHECKIN -> {
                val v = NotificationPolicy.evaluate(NotificationPolicy.Kind.CHECKIN, ctx)
                if (v.send && profile.wellbeingConsent) {
                    Notifier.post(
                        applicationContext,
                        1001,
                        "Check-in facultatif",
                        "60 secondes si tu veux, ou passer : les deux conviennent.",
                        essential = false,
                        silent = true,
                    )
                }
                app.container.reminders.rescheduleDaily(profile)
            }
            KIND_ESSENTIAL -> {
                val blockId = inputData.getLong(KEY_BLOCK, -1)
                val block = repo.blocks(today).first().firstOrNull { it.id == blockId }
                if (block != null && block.isEssential && !block.done) {
                    val v = NotificationPolicy.evaluate(NotificationPolicy.Kind.ESSENTIEL, ctx)
                    if (v.send) {
                        Notifier.post(
                            applicationContext,
                            2000 + (blockId % 1000).toInt(),
                            block.title,
                            "Rendez-vous essentiel à ${block.startMinutes.hhmm()}.",
                            essential = true,
                            silent = v.silent,
                        )
                    }
                }
            }
        }
        return Result.success()
    }

    companion object {
        const val KEY_KIND = "kind"
        const val KEY_BLOCK = "block"
        const val KIND_CHECKIN = "checkin"
        const val KIND_ESSENTIAL = "essential"
    }
}
