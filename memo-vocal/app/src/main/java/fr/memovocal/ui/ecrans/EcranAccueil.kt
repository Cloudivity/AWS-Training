package fr.memovocal.ui.ecrans

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.memovocal.app
import fr.memovocal.donnees.Enregistrement
import fr.memovocal.enregistrement.Enregistreur
import fr.memovocal.enregistrement.EtatEnregistreur
import fr.memovocal.traitement.Avancement
import fr.memovocal.traitement.Etape
import fr.memovocal.traitement.Traitements
import fr.memovocal.ui.composants.Icones
import fr.memovocal.ui.theme.RougeEnregistrement
import fr.memovocal.util.Formats
import kotlinx.coroutines.launch

@Composable
fun EcranAccueil(
    onOuvrir: (String) -> Unit,
    onEnregistrement: () -> Unit,
    onReglages: () -> Unit,
) {
    val context = LocalContext.current
    val liste by context.app.depot.enregistrements.collectAsStateWithLifecycle()
    val etat by Enregistreur.etat.collectAsStateWithLifecycle()
    val avancements by Traitements.avancements.collectAsStateWithLifecycle()
    val erreur by Enregistreur.erreur.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val portee = rememberCoroutineScope()

    LaunchedEffect(erreur) {
        erreur?.let {
            snackbars.showSnackbar(it, duration = SnackbarDuration.Long)
            Enregistreur.erreur.value = null
        }
    }

    val demarrer = {
        Enregistreur.demarrer(context)
        onEnregistrement()
    }
    val demandePermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultats ->
        if (resultats[Manifest.permission.RECORD_AUDIO] == true) {
            demarrer()
        } else {
            portee.launch {
                val choix = snackbars.showSnackbar(
                    "L'accès au micro est nécessaire pour enregistrer.",
                    actionLabel = "Autoriser",
                    duration = SnackbarDuration.Long,
                )
                if (choix == SnackbarResult.ActionPerformed) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
    }
    val lancerEnregistrement = {
        val micro = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val notifications = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (micro && notifications) {
            demarrer()
        } else {
            val permissions = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            demandePermissions.launch(permissions.toTypedArray())
        }
    }

    ContenuAccueil(
        liste = liste,
        etat = etat,
        avancements = avancements,
        snackbars = snackbars,
        onOuvrir = onOuvrir,
        onEnregistrer = lancerEnregistrement,
        onEnregistrement = onEnregistrement,
        onReglages = onReglages,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenuAccueil(
    liste: List<Enregistrement>,
    etat: EtatEnregistreur,
    avancements: Map<String, Avancement>,
    snackbars: SnackbarHostState,
    onOuvrir: (String) -> Unit,
    onEnregistrer: () -> Unit,
    onEnregistrement: () -> Unit,
    onReglages: () -> Unit,
) {
    val enCours = etat as? EtatEnregistreur.EnCours
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mémo vocal") },
                actions = {
                    IconButton(onClick = onReglages) {
                        Icon(Icons.Filled.Settings, contentDescription = "Réglages")
                    }
                },
            )
        },
        floatingActionButton = {
            if (enCours == null) {
                LargeFloatingActionButton(
                    onClick = onEnregistrer,
                    shape = CircleShape,
                    containerColor = RougeEnregistrement,
                    contentColor = Color.White,
                ) {
                    Icon(Icones.Micro, contentDescription = "Nouvel enregistrement", modifier = Modifier.size(40.dp))
                }
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        snackbarHost = { SnackbarHost(snackbars) },
    ) { marges ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(marges),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (enCours != null) {
                item(key = "en-cours") { BandeauEnregistrement(enCours, onEnregistrement) }
            }
            if (liste.isEmpty() && enCours == null) {
                item(key = "vide") { EtatVide() }
            }
            items(liste, key = { it.id }) { e ->
                CarteEnregistrement(e, avancements[e.id]) { onOuvrir(e.id) }
            }
        }
    }
}

@Composable
private fun BandeauEnregistrement(etat: EtatEnregistreur.EnCours, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(RougeEnregistrement))
            Spacer(Modifier.width(12.dp))
            Text(
                if (etat.enPause) "Enregistrement en pause" else "Enregistrement en cours",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            Text(
                Formats.duree(etat.dureeMs),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun EtatVide() {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icones.Onde, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text("Aucun enregistrement", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Touchez le micro pour enregistrer. Vous pourrez ensuite obtenir la transcription " +
                "et un résumé de chaque enregistrement.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CarteEnregistrement(e: Enregistrement, avancement: Avancement?, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icones.Onde, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(e.titre, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${Formats.dateHeure(e.creeLe)} · ${Formats.duree(e.dureeMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val etiquettes = buildList {
                    if (avancement != null) {
                        val p = avancement.progression
                        add(
                            when (avancement.etape) {
                                Etape.RESUME -> "Résumé en cours…"
                                Etape.TELECHARGEMENT_MODELE -> "Téléchargement du modèle…"
                                else -> if (p != null) "Transcription ${(p * 100).toInt()} %" else "Transcription…"
                            }
                        )
                    } else {
                        if (e.transcription != null) add("Transcrit")
                        if (e.resume != null) add("Résumé")
                    }
                }
                if (etiquettes.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        etiquettes.forEach { Etiquette(it, enCours = avancement != null) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Etiquette(texte: String, enCours: Boolean) {
    val fond = if (enCours) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    val couleur = if (enCours) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Text(
        texte,
        style = MaterialTheme.typography.labelSmall,
        color = couleur,
        modifier = Modifier.clip(CircleShape).background(fond).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
