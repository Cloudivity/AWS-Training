package fr.mycopilot.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import fr.mycopilot.app.ui.AppRoot

class MainActivity : FragmentActivity() {
    private val container get() = (application as MyCopilotApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        Shortcuts.publish(this)
        addOnPictureInPictureModeChangedListener { info -> container.pipMode.value = info.isInPictureInPictureMode }
        setContent { AppRoot(container) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        container.focus.restore()
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when {
            intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                container.incoming.value = IncomingAction.Shared(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
            }
            intent.action == ACTION_WIDGET_CAPTURE -> container.incoming.value = IncomingAction.Navigate("inbox?capture=true")
            intent.action == ACTION_WIDGET_VOICE -> container.incoming.value = IncomingAction.Navigate("assistant?voice=true")
            intent.action == ACTION_WIDGET_FOCUS -> container.incoming.value = IncomingAction.Navigate("focus")
            intent.action == ACTION_WIDGET_STOP -> container.incoming.value = IncomingAction.Navigate("stop")
            intent.action == ACTION_BRAINDUMP -> {
                Shortcuts.reportUsed(this, "braindump")
                container.incoming.value = IncomingAction.Navigate("braindump?voice=true")
            }
            intent.action == ACTION_FOG -> {
                Shortcuts.reportUsed(this, "fog")
                container.incoming.value = IncomingAction.Navigate("fog")
            }
            intent.hasExtra(EXTRA_ROUTE) -> container.incoming.value = IncomingAction.Navigate(intent.getStringExtra(EXTRA_ROUTE)!!)
        }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
        const val ACTION_WIDGET_CAPTURE = "fr.mycopilot.app.WIDGET_CAPTURE"
        const val ACTION_WIDGET_VOICE = "fr.mycopilot.app.WIDGET_VOICE"
        const val ACTION_WIDGET_FOCUS = "fr.mycopilot.app.WIDGET_FOCUS"
        const val ACTION_WIDGET_STOP = "fr.mycopilot.app.WIDGET_STOP"
        const val ACTION_BRAINDUMP = "fr.mycopilot.app.BRAINDUMP"
        const val ACTION_FOG = "fr.mycopilot.app.FOG"
    }
}
