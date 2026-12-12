package fr.mycopilot.app.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.mycopilot.app.MyCopilotApp

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val focus = (ctx.applicationContext as MyCopilotApp).container.focus
        when (intent.action) {
            ACTION_PHASE_END -> focus.onAlarm()
            ACTION_PAUSE -> focus.pause()
            ACTION_RESUME -> focus.resume()
            ACTION_NEXT -> focus.startNext()
            ACTION_SKIP -> focus.skipBreak()
            ACTION_STOP -> focus.stop()
        }
    }

    companion object {
        const val ACTION_PHASE_END = "fr.mycopilot.app.FOCUS_PHASE_END"
        const val ACTION_PAUSE = "fr.mycopilot.app.FOCUS_PAUSE"
        const val ACTION_RESUME = "fr.mycopilot.app.FOCUS_RESUME"
        const val ACTION_NEXT = "fr.mycopilot.app.FOCUS_NEXT"
        const val ACTION_SKIP = "fr.mycopilot.app.FOCUS_SKIP"
        const val ACTION_STOP = "fr.mycopilot.app.FOCUS_STOP"
    }
}
