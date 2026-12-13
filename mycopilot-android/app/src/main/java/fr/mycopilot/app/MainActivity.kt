package fr.mycopilot.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.EnergyLevel
import fr.mycopilot.app.domain.StartPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
            intent.action == ACTION_START_TASK -> startTask(intent.getLongExtra(EXTRA_TASK_ID, 0))
            intent.hasExtra(EXTRA_ROUTE) -> container.incoming.value = IncomingAction.Navigate(intent.getStringExtra(EXTRA_ROUTE)!!)
        }
    }

    /** ▶ du widget « Tâches du jour » : comme le bouton Commencer d'Aujourd'hui (statut en cours, minuteur, kit). */
    private fun startTask(taskId: Long) {
        lifecycleScope.launch {
            val c = container
            val t = c.tasks.get(taskId)
            if (t == null || !t.status.isOpen) {
                Toast.makeText(this@MainActivity, "Cette tâche n'est plus à faire.", Toast.LENGTH_SHORT).show()
                c.incoming.value = IncomingAction.Navigate("today")
                return@launch
            }
            val checkIn = c.db.checkIns().observeLatest().first()?.takeIf { Dates.epochDayOf(it.at) == Dates.todayEpoch() }
            c.activation.startTask(t, StartPlan.minutesFor(t, EnergyLevel.from(checkIn)))?.let {
                Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
            }
            c.incoming.value = IncomingAction.Navigate("focus")
        }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
        const val EXTRA_TASK_ID = "taskId"
        const val ACTION_WIDGET_OPEN = "fr.mycopilot.app.WIDGET_OPEN"
        const val ACTION_START_TASK = "fr.mycopilot.app.START_TASK"
        const val ACTION_WIDGET_CAPTURE = "fr.mycopilot.app.WIDGET_CAPTURE"
        const val ACTION_WIDGET_VOICE = "fr.mycopilot.app.WIDGET_VOICE"
        const val ACTION_WIDGET_FOCUS = "fr.mycopilot.app.WIDGET_FOCUS"
        const val ACTION_WIDGET_STOP = "fr.mycopilot.app.WIDGET_STOP"
        const val ACTION_BRAINDUMP = "fr.mycopilot.app.BRAINDUMP"
        const val ACTION_FOG = "fr.mycopilot.app.FOG"
    }
}
