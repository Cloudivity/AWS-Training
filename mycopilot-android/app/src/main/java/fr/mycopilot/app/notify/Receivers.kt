package fr.mycopilot.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.TaskStatus
import kotlinx.coroutines.launch

private fun Context.container() = (applicationContext as MyCopilotApp).container

/** Exécute un travail asynchrone court depuis un BroadcastReceiver. */
private fun BroadcastReceiver.async(ctx: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    ctx.container().appScope.launch {
        try { block() } finally { pending.finish() }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val c = ctx.container()
        val id = intent.getLongExtra("id", -1)
        when (intent.action) {
            ACTION_FIRE -> {
                val kind = runCatching { ReminderKind.valueOf(intent.getStringExtra("kind") ?: "") }.getOrNull() ?: return
                async(ctx) { c.reminders.fire(kind, id, intent.getBooleanExtra("deferred", false)) }
            }
            ACTION_BACKUP -> async(ctx) { runCatching { c.backup.runAuto() } }
            ACTION_FLOAT_SNOOZE -> {
                c.reminders.snoozeFloating(id, 15)
                c.notifier.cancel(8000 + id.toInt())
                async(ctx) {
                    c.db.selfControl().insertDelivery(
                        fr.mycopilot.app.data.db.ReminderDeliveryEntity(messageId = id, label = "Message $id", outcome = fr.mycopilot.app.data.db.DeliveryOutcome.REPORTE),
                    )
                }
            }
            ACTION_TASK_DONE -> async(ctx) {
                c.tasks.get(id)?.let { c.tasks.setStatus(it, TaskStatus.TERMINEE) }
                c.notifier.cancel(ReminderKind.TASK.code * 10_000_000 + id.toInt())
                c.notifier.cancel(ReminderKind.FOLLOWUP.code * 10_000_000 + id.toInt())
            }
            ACTION_TASK_SNOOZE -> async(ctx) {
                c.tasks.get(id)?.let { t ->
                    val updated = t.copy(ignoredCount = t.ignoredCount + 1, updatedAt = System.currentTimeMillis())
                    c.db.tasks().upsert(updated)
                    c.db.history().insert(HistoryEntity(entityType = "task", entityId = id, text = "Rappel reporté d'une heure (${updated.ignoredCount} fois)", automatic = true))
                    // Après trois reports, plus de relance automatique : l'assistant propose de revoir la tâche.
                    if (updated.ignoredCount < 3) c.alarms.set(
                        ReminderKind.TASK.code * 10_000_000 + id.toInt(), System.currentTimeMillis() + 3600_000L,
                        Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE)
                            .setData(android.net.Uri.parse("mycopilot://reminder/TASK/$id"))
                            .putExtra("kind", ReminderKind.TASK.name).putExtra("id", id).putExtra("deferred", false),
                    )
                }
                c.notifier.cancel(ReminderKind.TASK.code * 10_000_000 + id.toInt())
                c.notifier.cancel(ReminderKind.FOLLOWUP.code * 10_000_000 + id.toInt())
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "fr.mycopilot.app.REMINDER_FIRE"
        const val ACTION_TASK_DONE = "fr.mycopilot.app.TASK_DONE"
        const val ACTION_TASK_SNOOZE = "fr.mycopilot.app.TASK_SNOOZE"
        const val ACTION_FLOAT_SNOOZE = "fr.mycopilot.app.FLOAT_SNOOZE"
        const val ACTION_BACKUP = "fr.mycopilot.app.AUTO_BACKUP"
    }
}

/** Après redémarrage, changement d'heure ou mise à jour : recalcul des prochaines occurrences uniquement. */
class BootReceiver : BroadcastReceiver() {
    private val handled = setOf(
        Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
    )

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action !in handled) return
        val c = ctx.container()
        async(ctx) {
            c.focus.restore()
            c.reminders.rescheduleAll()
            c.backup.schedule()
            fr.mycopilot.app.widget.HomeWidgets.refreshAll(ctx)
        }
    }
}
