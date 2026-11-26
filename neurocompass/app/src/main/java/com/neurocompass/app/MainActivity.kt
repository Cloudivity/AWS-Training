package com.neurocompass.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.NeuroCompassRoot
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.theme.NeuroCompassTheme

class MainActivity : ComponentActivity() {

    /** Destination demandée par un raccourci de l'icône (vide-tête, minuteur). */
    private val pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingRoute.value = routeFor(intent)
        val container = (application as NeuroCompassApp).container
        setContent {
            NeuroCompassTheme {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    NeuroCompassRoot(pendingRoute = pendingRoute.value, onRouteConsumed = { pendingRoute.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFor(intent)?.let { pendingRoute.value = it }
    }

    private fun routeFor(intent: Intent?): String? = when (intent?.action) {
        ACTION_CAPTURE -> Routes.CAPTURE
        ACTION_FOCUS -> Routes.FOCUS
        ACTION_SUPPLEMENTS -> Routes.SUPPLEMENTS
        ACTION_TASKS -> Routes.TASKS
        ACTION_HELP -> Routes.PAUSE
        else -> null
    }

    companion object {
        const val ACTION_CAPTURE = "com.neurocompass.app.action.CAPTURE"
        const val ACTION_FOCUS = "com.neurocompass.app.action.FOCUS"
        const val ACTION_SUPPLEMENTS = "com.neurocompass.app.action.SUPPLEMENTS"
        const val ACTION_TASKS = "com.neurocompass.app.action.TASKS"
        const val ACTION_HELP = "com.neurocompass.app.action.HELP"
    }
}
