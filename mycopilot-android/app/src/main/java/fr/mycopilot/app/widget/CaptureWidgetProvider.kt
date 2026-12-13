package fr.mycopilot.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.R

/** UX-02 / VOICE-01 / FLOAT-08 : widget Android de capture, dictée, vide-tête, focus et STOP. */
class CaptureWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(ctx.packageName, R.layout.widget_capture)
        fun bind(viewId: Int, action: String, code: Int) {
            val intent = Intent(ctx, MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setOnClickPendingIntent(viewId, PendingIntent.getActivity(ctx, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        bind(R.id.w_capture, MainActivity.ACTION_WIDGET_CAPTURE, 1)
        bind(R.id.w_voice, MainActivity.ACTION_WIDGET_VOICE, 2)
        bind(R.id.w_focus, MainActivity.ACTION_WIDGET_FOCUS, 3)
        bind(R.id.w_stop, MainActivity.ACTION_WIDGET_STOP, 4)
        bind(R.id.w_braindump, MainActivity.ACTION_BRAINDUMP, 5)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
