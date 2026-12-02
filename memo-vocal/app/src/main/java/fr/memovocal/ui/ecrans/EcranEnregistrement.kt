package fr.memovocal.ui.ecrans

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.memovocal.enregistrement.Enregistreur
import fr.memovocal.enregistrement.EtatEnregistreur
import fr.memovocal.ui.composants.FormeOnde
import fr.memovocal.ui.composants.Icones
import fr.memovocal.ui.theme.RougeEnregistrement
import fr.memovocal.util.Formats

@Composable
fun EcranEnregistrement(onRetour: () -> Unit) {
    val context = LocalContext.current
    val etat by Enregistreur.etat.collectAsStateWithLifecycle()

    // Enregistrement terminé ou annulé : retour à la liste.
    val inactif = etat is EtatEnregistreur.Inactif
    LaunchedEffect(inactif) {
        if (inactif) onRetour()
    }
    val enCours = etat as? EtatEnregistreur.EnCours ?: return
    BackHandler(onBack = onRetour)

    ContenuEnregistrement(
        etat = enCours,
        onRetour = onRetour,
        onPause = { Enregistreur.pause(context) },
        onReprendre = { Enregistreur.reprendre(context) },
        onArreter = { Enregistreur.arreter(context) },
        onAnnuler = { Enregistreur.annuler(context) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenuEnregistrement(
    etat: EtatEnregistreur.EnCours,
    onRetour: () -> Unit,
    onPause: () -> Unit,
    onReprendre: () -> Unit,
    onArreter: () -> Unit,
    onAnnuler: () -> Unit,
) {
    var confirmerAnnulation by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nouvel enregistrement") },
                navigationIcon = {
                    IconButton(onClick = onRetour) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Revenir à la liste")
                    }
                },
            )
        },
    ) { marges ->
        Column(
            Modifier.fillMaxSize().padding(marges).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            IndicateurStatut(etat.enPause)
            Spacer(Modifier.height(12.dp))
            Text(
                Formats.duree(etat.dureeMs),
                style = TextStyle(
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Light,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(32.dp))
            FormeOnde(
                niveaux = etat.niveaux,
                couleur = if (etat.enPause) MaterialTheme.colorScheme.outline else RougeEnregistrement,
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                BoutonLegende("Annuler") {
                    FilledTonalIconButton(onClick = { confirmerAnnulation = true }, modifier = Modifier.size(64.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Annuler l'enregistrement")
                    }
                }
                BoutonLegende("Terminer") {
                    FilledIconButton(
                        onClick = onArreter,
                        modifier = Modifier.size(88.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = RougeEnregistrement,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(Icones.Stop, contentDescription = "Terminer et sauvegarder", modifier = Modifier.size(40.dp))
                    }
                }
                BoutonLegende(if (etat.enPause) "Reprendre" else "Pause") {
                    FilledTonalIconButton(
                        onClick = if (etat.enPause) onReprendre else onPause,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Icon(
                            if (etat.enPause) Icons.Filled.PlayArrow else Icones.Pause,
                            contentDescription = if (etat.enPause) "Reprendre" else "Mettre en pause",
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "L'enregistrement continue écran éteint ou si vous quittez l'application.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (confirmerAnnulation) {
        AlertDialog(
            onDismissRequest = { confirmerAnnulation = false },
            title = { Text("Abandonner l'enregistrement ?") },
            text = { Text("L'audio enregistré jusqu'ici sera supprimé.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmerAnnulation = false
                    onAnnuler()
                }) { Text("Supprimer") }
            },
            dismissButton = {
                TextButton(onClick = { confirmerAnnulation = false }) { Text("Continuer") }
            },
        )
    }
}

@Composable
private fun IndicateurStatut(enPause: Boolean) {
    val transition = rememberInfiniteTransition(label = "clignotement")
    val opacite by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "opacite",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(12.dp)
                .alpha(if (enPause) 1f else opacite)
                .clip(CircleShape)
                .background(if (enPause) MaterialTheme.colorScheme.outline else RougeEnregistrement)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (enPause) "En pause" else "Enregistrement",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BoutonLegende(legende: String, bouton: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        bouton()
        Spacer(Modifier.height(8.dp))
        Text(legende, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
