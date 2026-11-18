package com.neurocompass.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.NeuroCompassRoot
import com.neurocompass.app.ui.theme.NeuroCompassTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as NeuroCompassApp).container
        setContent {
            NeuroCompassTheme {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    NeuroCompassRoot()
                }
            }
        }
    }
}
