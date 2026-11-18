package com.neurocompass.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.neurocompass.app.core.HelpResources
import com.neurocompass.app.ui.AppCard
import com.neurocompass.app.ui.BigButton
import com.neurocompass.app.ui.InfoCard
import com.neurocompass.app.ui.LightButton
import com.neurocompass.app.ui.LocalAppContainer
import com.neurocompass.app.ui.Routes
import com.neurocompass.app.ui.ScreenScaffold
import com.neurocompass.app.ui.SectionTitle
import com.neurocompass.app.ui.SoftButton
import kotlinx.coroutines.launch
import java.util.Locale

/** Mode Pause / sécurité (§06, §09) : aucune justification, aide humaine accessible. */
@Composable
fun PauseScreen(nav: NavController) {
    val repo = LocalAppContainer.current.repository
    val profile by repo.profile.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val p = profile

    fun dial(number: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' }))
        runCatching { context.startActivity(intent) }
    }

    ScreenScaffold(title = "Pause et aide", onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p?.distressActive == true) {
                InfoCard(
                    "Ta sécurité d'abord",
                    "Les suggestions de productivité sont arrêtées. Si tu es en danger ou si des idées suicidaires sont présentes, " +
                        "appelle maintenant un des numéros ci-dessous ou la personne de confiance que tu as choisie.",
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                )
            }

            SectionTitle("Aide humaine")
            val country = Locale.getDefault().country
            HelpResources.forCountry(country).forEach { r ->
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.name} — ${r.number}", style = MaterialTheme.typography.titleMedium)
                            Text(r.description, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { dial(r.number) }) { Icon(Icons.Filled.Call, contentDescription = "Appeler ${r.name}") }
                    }
                }
            }
            if (p != null && p.emergencyContactPhone.isNotBlank()) {
                BigButton("Appeler ${p.emergencyContactName.ifBlank { "mon contact de confiance" }}", onClick = { dial(p.emergencyContactPhone) })
            } else {
                LightButton("Choisir un contact de confiance", onClick = { nav.navigate(Routes.SETTINGS) }, modifier = Modifier.fillMaxWidth())
            }

            SectionTitle("Mode pause")
            Text(
                "Le mode pause ne demande aucune justification. Il arrête les suggestions et suspend tous les rappels non essentiels.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (p?.pauseActive == true) {
                Text("La pause est active.", style = MaterialTheme.typography.titleMedium)
                SoftButton("Reprendre quand je veux : maintenant", onClick = { scope.launch { repo.setPause(false) } }, modifier = Modifier.fillMaxWidth())
            } else {
                BigButton("Activer la pause", onClick = { scope.launch { repo.setPause(true) } })
            }
            if (p?.distressActive == true) {
                SoftButton("Je me sens en sécurité : réactiver les suggestions", onClick = { scope.launch { repo.setDistress(false) } }, modifier = Modifier.fillMaxWidth())
            }
            Text(
                "NeuroCompass est un outil d'accompagnement : il ne pose aucun diagnostic et ne remplace pas un professionnel de santé.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
