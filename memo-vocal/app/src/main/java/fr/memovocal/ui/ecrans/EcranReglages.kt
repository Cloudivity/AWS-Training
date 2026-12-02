package fr.memovocal.ui.ecrans

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.memovocal.BuildConfig
import fr.memovocal.app
import fr.memovocal.donnees.EtatReglages
import fr.memovocal.resume.Resumeur
import fr.memovocal.traitement.Avancement
import fr.memovocal.traitement.Tache
import fr.memovocal.traitement.Traitements
import fr.memovocal.transcription.LangueTranscription
import fr.memovocal.ui.composants.Icones
import fr.memovocal.util.Formats

@Composable
fun EcranReglages(onRetour: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val reglages by app.reglages.etat.collectAsStateWithLifecycle()
    val installes by app.modeles.installes.collectAsStateWithLifecycle()
    val avancements by Traitements.avancements.collectAsStateWithLifecycle()
    val erreurs by Traitements.erreurs.collectAsStateWithLifecycle()
    val liste by app.depot.enregistrements.collectAsStateWithLifecycle()

    ContenuReglages(
        reglages = reglages,
        installes = installes,
        avancements = avancements,
        erreurs = erreurs,
        nombreEnregistrements = liste.size,
        tailleEnregistrements = liste.sumOf { it.tailleOctets },
        onRetour = onRetour,
        onEnregistrerCle = { app.reglages.definirCleApi(it) },
        onSupprimerCle = { app.reglages.definirCleApi(null) },
        onOuvrirConsole = {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://console.anthropic.com/settings/keys"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        },
        onChoisirLangue = { app.reglages.definirLangue(it) },
        onTelecharger = { Traitements.lancer(context, Tache.TelechargerModele(it)) },
        onAnnulerTelechargement = { Traitements.annuler(Tache.cleModele(it)) },
        onSupprimerModele = { app.modeles.supprimer(it) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenuReglages(
    reglages: EtatReglages,
    installes: Set<LangueTranscription>,
    avancements: Map<String, Avancement>,
    erreurs: Map<String, String>,
    nombreEnregistrements: Int,
    tailleEnregistrements: Long,
    onRetour: () -> Unit,
    onEnregistrerCle: (String) -> Unit,
    onSupprimerCle: () -> Unit,
    onOuvrirConsole: () -> Unit,
    onChoisirLangue: (LangueTranscription) -> Unit,
    onTelecharger: (LangueTranscription) -> Unit,
    onAnnulerTelechargement: (LangueTranscription) -> Unit,
    onSupprimerModele: (LangueTranscription) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages") },
                navigationIcon = {
                    IconButton(onClick = onRetour) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
            )
        },
    ) { marges ->
        LazyColumn(
            Modifier.fillMaxSize().padding(marges),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { SectionCle(reglages, onEnregistrerCle, onSupprimerCle, onOuvrirConsole) }
            item {
                Section("Transcription hors ligne") {
                    Text(
                        "Choisissez la langue parlée dans vos enregistrements. Chaque langue nécessite " +
                            "un modèle de reconnaissance téléchargé une fois, puis utilisé sans connexion.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    LangueTranscription.entries.forEach { langue ->
                        val cle = Tache.cleModele(langue)
                        LigneLangue(
                            langue = langue,
                            selectionnee = langue == reglages.langue,
                            installee = langue in installes,
                            avancement = avancements[cle],
                            erreur = erreurs[cle],
                            onChoisir = { onChoisirLangue(langue) },
                            onTelecharger = { onTelecharger(langue) },
                            onAnnuler = { onAnnulerTelechargement(langue) },
                            onSupprimer = { onSupprimerModele(langue) },
                        )
                    }
                }
            }
            item {
                Section("Stockage") {
                    Text(
                        "$nombreEnregistrements enregistrement(s) · ${Formats.taille(tailleEnregistrements)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Les enregistrements sont conservés dans l'espace privé de l'application. " +
                            "Utilisez « Enregistrer l'audio dans le téléphone » pour en garder une copie " +
                            "dans le dossier Enregistrements. Désinstaller l'application supprime ses données.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Section("À propos") {
                    Text("Mémo vocal ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Transcription : Vosk (Alpha Cephei, licence Apache 2.0), exécuté sur l'appareil.\n" +
                            "Résumés : Claude, via l'API Anthropic (modèle ${Resumeur.MODELE}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(titre: String, contenu: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(titre, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            contenu()
        }
    }
}

@Composable
private fun SectionCle(
    reglages: EtatReglages,
    onEnregistrer: (String) -> Unit,
    onSupprimer: () -> Unit,
    onOuvrirConsole: () -> Unit,
) {
    var saisie by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    Section("Résumés par Claude") {
        Text(
            "Les résumés sont rédigés par Claude via l'API Anthropic. Seul le texte de la transcription " +
                "est envoyé ; chaque résumé est facturé sur votre compte Anthropic.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (reglages.apercuCle != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    "Clé API enregistrée (${reglages.apercuCle})",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                TextButton(onClick = onSupprimer) { Text("Retirer") }
            }
        }
        OutlinedTextField(
            value = saisie,
            onValueChange = { saisie = it.trim() },
            label = { Text(if (reglages.apercuCle == null) "Clé API Anthropic" else "Remplacer la clé") },
            placeholder = { Text("sk-ant-…") },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { visible = !visible }) { Text(if (visible) "Masquer" else "Afficher") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOuvrirConsole) { Text("Obtenir une clé") }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = saisie.length >= 20,
                onClick = {
                    onEnregistrer(saisie)
                    saisie = ""
                    visible = false
                },
            ) { Text("Enregistrer") }
        }
        Text(
            "La clé est chiffrée sur le téléphone (Android Keystore).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LigneLangue(
    langue: LangueTranscription,
    selectionnee: Boolean,
    installee: Boolean,
    avancement: Avancement?,
    erreur: String?,
    onChoisir: () -> Unit,
    onTelecharger: () -> Unit,
    onAnnuler: () -> Unit,
    onSupprimer: () -> Unit,
) {
    val p = avancement?.progression
    ListItem(
        modifier = Modifier.selectable(selected = selectionnee, role = Role.RadioButton, onClick = onChoisir),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = { RadioButton(selected = selectionnee, onClick = null) },
        headlineContent = { Text(langue.libelle) },
        supportingContent = {
            Text(
                when {
                    erreur != null -> erreur
                    avancement != null -> "Téléchargement… ${((p ?: 0f) * 100).toInt()} %"
                    installee -> "Modèle installé"
                    else -> "Modèle à télécharger · ${langue.tailleMo} Mo"
                },
                color = if (erreur != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            when {
                avancement != null -> Box(contentAlignment = Alignment.Center) {
                    if (p != null) {
                        CircularProgressIndicator(progress = { p }, modifier = Modifier.size(36.dp))
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = onAnnuler) { Text("✕") }
                }
                installee -> IconButton(onClick = onSupprimer) { Icon(Icons.Filled.Delete, "Supprimer le modèle") }
                else -> IconButton(onClick = onTelecharger) { Icon(Icones.Telecharger, "Télécharger le modèle") }
            }
        },
    )
}
