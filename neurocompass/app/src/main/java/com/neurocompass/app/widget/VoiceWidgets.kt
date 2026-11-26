package com.neurocompass.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.neurocompass.app.R
import com.neurocompass.app.VoiceCaptureActivity

/** Destination d'une dictée lancée depuis l'écran d'accueil du téléphone. */
enum class CaptureTarget(val action: String, val title: String, val requestCode: Int) {
    NOTE("com.neurocompass.app.action.VOICE_NOTE", "Vider ma tête", 500),
    TASK("com.neurocompass.app.action.VOICE_TASK", "Nouvelle tâche", 501),
    ;

    companion object {
        fun from(action: String?): CaptureTarget = entries.firstOrNull { it.action == action } ?: NOTE
    }
}

object VoiceCaptureIntents {
    fun intent(context: Context, target: CaptureTarget): Intent =
        Intent(context, VoiceCaptureActivity::class.java)
            .setAction(target.action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    fun pendingIntent(context: Context, target: CaptureTarget): PendingIntent =
        PendingIntent.getActivity(
            context,
            target.requestCode,
            intent(context, target),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/**
 * Widget d'écran d'accueil : un appui ouvre directement le petit panneau de dictée,
 * sans passer par l'application.
 */
abstract class VoiceWidgetProvider(private val target: CaptureTarget, private val layout: Int) : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views(context)) }
    }

    fun views(context: Context): RemoteViews = RemoteViews(context.packageName, layout).apply {
        setOnClickPendingIntent(R.id.widget_root, VoiceCaptureIntents.pendingIntent(context, target))
    }
}

class BrainDumpVoiceWidget : VoiceWidgetProvider(CaptureTarget.NOTE, R.layout.widget_voice_note)

class TaskVoiceWidget : VoiceWidgetProvider(CaptureTarget.TASK, R.layout.widget_voice_task)
