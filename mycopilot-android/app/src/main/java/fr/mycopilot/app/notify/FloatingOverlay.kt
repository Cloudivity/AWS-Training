package fr.mycopilot.app.notify

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.DeliveryOutcome
import fr.mycopilot.app.data.db.ReminderDeliveryEntity
import kotlinx.coroutines.launch

/**
 * Bannière flottante au-dessus des autres applications (FLOAT-02/03). Un seul message à la fois,
 * fermeture/report/STOP en un geste, contenu protégé contre les captures d'écran (FLOAT-06).
 * Aucun clignotement ni message subliminal : durée d'affichage lisible et réglable.
 */
object FloatingOverlay {
    private var current: View? = null
    private val handler = Handler(Looper.getMainLooper())

    fun isShowing() = current != null

    fun show(ctx: Context, messageId: Long?, text: String, durationSec: Int, top: Boolean, textSp: Int, vibrate: Boolean) {
        handler.post { showOnMain(ctx.applicationContext, messageId, text, durationSec, top, textSp, vibrate) }
    }

    private fun dp(ctx: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    private fun showOnMain(ctx: Context, messageId: Long?, text: String, durationSec: Int, top: Boolean, textSp: Int, vibrate: Boolean) {
        if (current != null) return // ne pas superposer plusieurs messages
        val wm = ctx.getSystemService(WindowManager::class.java)
        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bg = if (night) 0xF2263238.toInt() else 0xF2FFFFFF.toInt()
        val fg = if (night) 0xFFFFFFFF.toInt() else 0xFF1B2733.toInt()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 8))
            background = GradientDrawable().apply { cornerRadius = dp(ctx, 18).toFloat(); setColor(bg); setStroke(dp(ctx, 1), 0x331F4E79) }
            elevation = dp(ctx, 6).toFloat()
            contentDescription = "Message flottant : $text"
        }
        root.addView(TextView(ctx).apply {
            this.text = text
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp.toFloat())
        })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        fun button(label: String, onClick: () -> Unit) = Button(ctx, null, android.R.attr.borderlessButtonStyle).apply {
            this.text = label
            setTextColor(0xFF1F6FB2.toInt())
            setOnClickListener { onClick() }
        }
        row.addView(button("STOP") {
            record(ctx, messageId, DeliveryOutcome.STOP)
            dismiss(ctx)
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_ROUTE, "stop"))
        })
        row.addView(button("Plus tard") {
            record(ctx, messageId, DeliveryOutcome.REPORTE)
            messageId?.let { (ctx as? MyCopilotApp ?: ctx.applicationContext as MyCopilotApp).container.reminders.snoozeFloating(it, 15) }
            dismiss(ctx)
        })
        row.addView(button("Fermer") { record(ctx, messageId, DeliveryOutcome.FERME); dismiss(ctx) })
        root.addView(row)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = if (top) Gravity.TOP else Gravity.BOTTOM
            x = 0; y = dp(ctx, 48)
            horizontalMargin = 0.03f
            windowAnimations = android.R.style.Animation_Toast
        }
        try {
            wm.addView(root, params)
            current = root
            if (messageId != null) record(ctx, messageId, DeliveryOutcome.AFFICHE)
            if (vibrate) ctx.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
            handler.postDelayed({ if (current === root) dismiss(ctx) }, durationSec.coerceIn(3, 120) * 1000L)
        } catch (_: Exception) {
            current = null
        }
    }

    fun dismiss(ctx: Context) {
        handler.post {
            val v = current ?: return@post
            runCatching { ctx.getSystemService(WindowManager::class.java).removeView(v) }
            current = null
        }
    }

    private fun record(ctx: Context, messageId: Long?, outcome: DeliveryOutcome) {
        val app = ctx.applicationContext as? MyCopilotApp ?: return
        app.container.appScope.launch {
            app.container.db.selfControl().insertDelivery(ReminderDeliveryEntity(messageId = messageId, label = "Message ${messageId ?: "aperçu"}", outcome = outcome))
            if (outcome == DeliveryOutcome.FERME && messageId != null) {
                app.container.db.selfControl().message(messageId)?.let { app.container.db.selfControl().upsertMessage(it.copy(dismissedCount = it.dismissedCount + 1)) }
            }
        }
    }
}
