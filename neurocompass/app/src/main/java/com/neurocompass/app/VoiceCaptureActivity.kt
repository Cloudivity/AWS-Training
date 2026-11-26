package com.neurocompass.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.capture.VoiceCaptureScreen
import com.neurocompass.app.ui.theme.NeuroCompassTheme
import com.neurocompass.app.widget.CaptureTarget

/**
 * Petit panneau de dictée ouvert par les widgets : il écoute tout de suite, enregistre
 * dans le vide-tête ou les tâches, puis se ferme, sans ouvrir l'application complète.
 */
class VoiceCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val target = CaptureTarget.from(intent?.action)
        val container = (application as NeuroCompassApp).container
        setContent {
            NeuroCompassTheme {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    VoiceCaptureScreen(
                        target = target,
                        onClose = ::finish,
                        onOpenApp = { action ->
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .setAction(action)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                            )
                            finish()
                        },
                    )
                }
            }
        }
    }
}
