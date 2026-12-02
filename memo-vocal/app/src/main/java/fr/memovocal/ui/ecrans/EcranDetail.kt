package fr.memovocal.ui.ecrans

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.memovocal.app
import fr.memovocal.donnees.Enregistrement
import fr.memovocal.donnees.EtatReglages
import fr.memovocal.resume.FormatResume
import fr.memovocal.traitement.Avancement
import fr.memovocal.traitement.Etape
import fr.memovocal.traitement.Tache
import fr.memovocal.traitement.Traitements
import fr.memovocal.transcription.LangueTranscription
import fr.memovocal.ui.composants.BarreLecteur
import fr.memovocal.ui.composants.Icones
import fr.memovocal.ui.composants.LecteurAudio
import fr.memovocal.ui.composants.TexteMarkdown
import fr.memovocal.ui.composants.rememberLecteurAudio
import fr.memovocal.util.Export
import fr.memovocal.util.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EcranDetail(id: String, onRetour: () -> Unit, onReglages: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val liste by app.depot.enregistrements.collectAsStateWithLifecycle()
    val avancements by Traitements.avancements.collectAsStateWithLifecycle()
    val erreurs by Traitements.erreurs.collectAsStateWithLifecycle()
    val reglages by app.reglages.etat.collectAsStateWithLifecycle()
    val installes by app.modeles.installes.collectAsStateWithLifecycle()

    val e = liste.firstOrNull { it.id == id }
    if (e == null) {
        // Supprimé (ou pas encore chargé) : rien à afficher.
        IntrouvableOuChargement(onRetour)
        return
    }
    val lecteur = rememberLecteurAudio(app.depot.fichierAudio(e), e.dureeMs)

    ContenuDetail(
        e = e,
        avancement = avancements[id],
        erreur = erreurs[id],
        reglages = reglages,
        modeleInstalle = reglages.langue in installes,
        lecteur = lecteur,
        onRetour = onRetour,
        onReglages = onReglages,
        onRenommer = { titre ->
            app.portee.launch(Dispatchers.IO) { app.depot.modifier(id) { it.copy(titre = titre) } }
        },
        onSupprimer = {
            lecteur.liberer()
            Traitements.annuler(id)
            onRetour()
            app.portee.launch(Dispatchers.IO) { app.depot.supprimer(id) }
        },
        onPartagerAudio = { Export.partagerAudio(context, e, app.depot.fichierAudio(e)) },
        onEnregistrerAudio = {
            app.portee.launch {
                val message = runCatching {
                    withContext(Dispatchers.IO) { Export.enregistrerAudioDansLeTelephone(context, e, app.depot.fichierAudio(e)) }
                }.fold({ "Audio enregistré dans $it" }, { "Échec de l'enregistrement de l'audio : ${it.message}" })
                withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
            }
        },
        onEnregistrerTexte = {
            app.portee.launch {
                val message = runCatching {
                    withContext(Dispatchers.IO) { Export.enregistrerTexteDansLeTelephone(context, e) }
                }.fold({ "Texte enregistré dans $it" }, { "Échec de l'export du texte : ${it.message}" })
                withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
            }
        },
        onChoisirLangue = { app.reglages.definirLangue(it) },
        onTranscrire = { Traitements.lancer(context, Tache.Transcrire(id, reglages.langue)) },
        onResumer = { format ->
            app.reglages.definirFormatResume(format)
            Traitements.lancer(context, Tache.Resumer(id, format, reglages.langue))
        },
        onAnnulerTraitement = { Traitements.annuler(id) },
        onFermerErreur = { Traitements.effacerErreur(id) },
        onCopier = { libelle, texte -> copier(context, libelle, texte) },
        onPartagerTexte = { sujet, texte -> Export.partagerTexte(context, sujet, texte) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntrouvableOuChargement(onRetour: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("") },
                navigationIcon = {
                    IconButton(onClick = onRetour) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
            )
        },
    ) { marges ->
        Box(Modifier.fillMaxSize().padding(marges), contentAlignment = Alignment.Center) {
            Text("Enregistrement introuvable", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenuDetail(
    e: Enregistrement,
    avancement: Avancement?,
    erreur: String?,
    reglages: EtatReglages,
    modeleInstalle: Boolean,
    lecteur: LecteurAudio,
    onRetour: () -> Unit,
    onReglages: () -> Unit,
    onRenommer: (String) -> Unit,
    onSupprimer: () -> Unit,
    onPartagerAudio: () -> Unit,
    onEnregistrerAudio: () -> Unit,
    onEnregistrerTexte: () -> Unit,
    onChoisirLangue: (LangueTranscription) -> Unit,
    onTranscrire: () -> Unit,
    onResumer: (FormatResume) -> Unit,
    onAnnulerTraitement: () -> Unit,
    onFermerErreur: () -> Unit,
    onCopier: (String, String) -> Unit,
    onPartagerTexte: (String, String) -> Unit,
    ongletInitial: Int = 0,
) {
    var onglet by rememberSaveable { mutableIntStateOf(ongletInitial) }
    var menu by remember { mutableStateOf(false) }
    var renommer by remember { mutableStateOf(false) }
    var supprimer by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(e.titre, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onRetour) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
                actions = {
                    IconButton(onClick = onPartagerAudio) { Icon(Icons.Filled.Share, "Partager l'audio") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Plus d'options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Renommer") },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { menu = false; renommer = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Enregistrer l'audio dans le téléphone") },
                                leadingIcon = { Icon(Icones.SauverAppareil, null) },
                                onClick = { menu = false; onEnregistrerAudio() },
                            )
                            DropdownMenuItem(
                                text = { Text("Exporter le texte (.txt)") },
                                leadingIcon = { Icon(Icones.Document, null) },
                                enabled = e.transcription != null || e.resume != null,
                                onClick = { menu = false; onEnregistrerTexte() },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Supprimer") },
                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = { menu = false; supprimer = true },
                            )
                        }
                    }
                },
            )
        },
    ) { marges ->
        LazyColumn(
            Modifier.fillMaxSize().padding(marges),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "entete") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        "${Formats.dateHeure(e.creeLe)} · ${Formats.dureeLongue(e.dureeMs)} · ${Formats.taille(e.tailleOctets)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        BarreLecteur(lecteur, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
            if (erreur != null) {
                item(key = "erreur") { CarteErreur(erreur, onFermerErreur) }
            }
            item(key = "onglets") {
                PrimaryTabRow(selectedTabIndex = onglet, modifier = Modifier.padding(top = 12.dp)) {
                    Tab(
                        selected = onglet == 0,
                        onClick = { onglet = 0 },
                        text = { Text("Transcription") },
                        icon = { Icon(Icones.Document, null) },
                    )
                    Tab(
                        selected = onglet == 1,
                        onClick = { onglet = 1 },
                        text = { Text("Résumé") },
                        icon = { Icon(Icones.Etincelles, null) },
                    )
                }
            }
            val enTranscription = avancement != null && avancement.etape != Etape.RESUME &&
                (avancement.tache is Tache.Transcrire || avancement.tache is Tache.Resumer)
            if (onglet == 0) {
                when {
                    enTranscription -> item(key = "progression") {
                        CarteProgression(avancement, onAnnulerTraitement)
                    }
                    e.transcription == null -> item(key = "transcrire") {
                        CarteTranscrire(reglages.langue, modeleInstalle, onChoisirLangue, onTranscrire)
                    }
                    e.transcription.estVide -> item(key = "vide") {
                        CarteInfo(
                            "Aucune parole n'a été reconnue. Vérifiez la langue choisie (" +
                                LangueTranscription.depuisCode(e.transcription.langue).libelle + ").",
                        ) {
                            OutlinedButton(onClick = onTranscrire) { Text("Retranscrire") }
                        }
                    }
                    else -> {
                        item(key = "actions-transcription") {
                            BarreActions(
                                onCopier = { onCopier("Transcription", Export.texteTranscription(e)) },
                                onPartager = { onPartagerTexte("Transcription — ${e.titre}", Export.texteTranscription(e)) },
                                libelleRefaire = "Retranscrire",
                                onRefaire = onTranscrire,
                                info = "Langue : " + LangueTranscription.depuisCode(e.transcription.langue).libelle,
                            )
                        }
                        itemsIndexed(e.transcription.segments, key = { i, _ -> "segment-$i" }) { _, segment ->
                            LigneSegment(Formats.duree(segment.debutMs), segment.texte) {
                                lecteur.allerA(segment.debutMs)
                                lecteur.lire()
                            }
                        }
                    }
                }
            } else {
                item(key = "resume") {
                    SectionResume(
                        e = e,
                        avancement = avancement,
                        enTranscription = enTranscription,
                        reglages = reglages,
                        onReglages = onReglages,
                        onResumer = onResumer,
                        onAnnuler = onAnnulerTraitement,
                        onCopier = onCopier,
                        onPartagerTexte = onPartagerTexte,
                    )
                }
            }
        }
    }

    if (renommer) {
        var titre by remember { mutableStateOf(e.titre) }
        AlertDialog(
            onDismissRequest = { renommer = false },
            title = { Text("Renommer") },
            text = {
                OutlinedTextField(value = titre, onValueChange = { titre = it }, singleLine = true, label = { Text("Titre") })
            },
            confirmButton = {
                TextButton(
                    enabled = titre.isNotBlank(),
                    onClick = {
                        renommer = false
                        onRenommer(titre.trim())
                    },
                ) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { renommer = false }) { Text("Annuler") } },
        )
    }
    if (supprimer) {
        AlertDialog(
            onDismissRequest = { supprimer = false },
            title = { Text("Supprimer l'enregistrement ?") },
            text = { Text("L'audio, la transcription et le résumé seront définitivement supprimés.") },
            confirmButton = {
                TextButton(onClick = {
                    supprimer = false
                    onSupprimer()
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { supprimer = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun CarteErreur(message: String, onFermer: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onFermer) { Icon(Icons.Filled.Close, "Fermer", tint = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}

@Composable
private fun CarteProgression(avancement: Avancement, onAnnuler: () -> Unit, contenu: @Composable () -> Unit = {}) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            val p = avancement.progression
            val libelle = when (avancement.etape) {
                Etape.TRANSCRIPTION, Etape.TELECHARGEMENT_MODELE ->
                    avancement.etape.libelle + (if (p != null) " — ${(p * 100).toInt()} %" else "")
                else -> avancement.etape.libelle
            }
            Text(libelle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.height(12.dp))
            if (p != null) {
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (avancement.etape == Etape.TRANSCRIPTION) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "La reconnaissance se fait sur le téléphone ; vous pouvez quitter l'application.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            contenu()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onAnnuler) { Text("Annuler") }
            }
        }
    }
}

@Composable
private fun CarteInfo(texte: String, actions: @Composable () -> Unit = {}) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(texte, style = MaterialTheme.typography.bodyMedium)
            actions()
        }
    }
}

@Composable
private fun CarteTranscrire(
    langue: LangueTranscription,
    modeleInstalle: Boolean,
    onChoisirLangue: (LangueTranscription) -> Unit,
    onTranscrire: () -> Unit,
) {
    var menuLangue by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Transcrire l'enregistrement", style = MaterialTheme.typography.titleMedium)
            Text(
                "La parole est convertie en texte directement sur le téléphone : l'audio n'est envoyé nulle part.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                AssistChip(
                    onClick = { menuLangue = true },
                    label = { Text("Langue : ${langue.libelle}") },
                    trailingIcon = { Icon(Icons.Filled.KeyboardArrowDown, null) },
                )
                DropdownMenu(expanded = menuLangue, onDismissRequest = { menuLangue = false }) {
                    LangueTranscription.entries.forEach { l ->
                        DropdownMenuItem(text = { Text(l.libelle) }, onClick = {
                            menuLangue = false
                            onChoisirLangue(l)
                        })
                    }
                }
            }
            if (!modeleInstalle) {
                Text(
                    "Première utilisation en ${langue.libelle.lowercase()} : le modèle de reconnaissance " +
                        "(${langue.tailleMo} Mo) sera téléchargé une seule fois.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onTranscrire, modifier = Modifier.fillMaxWidth()) {
                Icon(Icones.Document, null)
                Spacer(Modifier.width(8.dp))
                Text("Transcrire")
            }
        }
    }
}

@Composable
private fun BarreActions(
    onCopier: () -> Unit,
    onPartager: () -> Unit,
    libelleRefaire: String,
    onRefaire: () -> Unit,
    info: String? = null,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoutonAction(Icones.Copier, "Copier", onCopier)
            BoutonAction(Icons.Filled.Share, "Partager", onPartager)
            BoutonAction(Icons.Filled.Refresh, libelleRefaire, onRefaire)
        }
        if (info != null) {
            Text(info, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BoutonAction(icone: ImageVector, libelle: String, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(libelle) },
        leadingIcon = { Icon(icone, null, Modifier.size(18.dp)) },
    )
}

@Composable
private fun LigneSegment(horodatage: String, texte: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            horodatage,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(texte, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SectionResume(
    e: Enregistrement,
    avancement: Avancement?,
    enTranscription: Boolean,
    reglages: EtatReglages,
    onReglages: () -> Unit,
    onResumer: (FormatResume) -> Unit,
    onAnnuler: () -> Unit,
    onCopier: (String, String) -> Unit,
    onPartagerTexte: (String, String) -> Unit,
) {
    var choisir by remember(e.resume) { mutableStateOf(false) }
    val resume = e.resume
    when {
        avancement != null && avancement.tache is Tache.Resumer && enTranscription ->
            CarteProgression(avancement, onAnnuler) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Le résumé sera rédigé dès la fin de la transcription.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        avancement != null && avancement.etape == Etape.RESUME -> Column {
            CarteProgression(avancement, onAnnuler)
            if (avancement.texteResume.isNotBlank()) {
                TexteMarkdown(avancement.texteResume, Modifier.padding(horizontal = 20.dp))
            }
        }
        avancement != null && enTranscription ->
            CarteInfo("Transcription en cours. Le résumé pourra être demandé ensuite.")
        resume == null || choisir -> CarteResumer(
            reglages = reglages,
            transcriptionDisponible = e.transcription != null,
            onReglages = onReglages,
            onResumer = onResumer,
            onAnnuler = if (choisir) ({ choisir = false }) else null,
        )
        else -> Column {
            val format = FormatResume.entries.firstOrNull { it.name == resume.format }
            BarreActions(
                onCopier = { onCopier("Résumé", resume.texte) },
                onPartager = { onPartagerTexte("Résumé — ${e.titre}", resume.texte) },
                libelleRefaire = "Régénérer",
                onRefaire = { choisir = true },
                info = "Format : ${format?.libelle ?: resume.format} · rédigé par Claude",
            )
            if (resume.tronque) {
                CarteInfo("Le résumé a été coupé car il dépassait la longueur maximale.")
            }
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                TexteMarkdown(resume.texte, Modifier.padding(16.dp))
            }
        }
    }
}

@Composable
private fun CarteResumer(
    reglages: EtatReglages,
    transcriptionDisponible: Boolean,
    onReglages: () -> Unit,
    onResumer: (FormatResume) -> Unit,
    onAnnuler: (() -> Unit)?,
) {
    var format by remember { mutableStateOf(reglages.formatResume) }
    val cle = reglages.apercuCle != null
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Résumer avec Claude", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                if (transcriptionDisponible) {
                    "Le texte de la transcription est envoyé à Claude (API Anthropic), qui rédige le résumé."
                } else {
                    "L'enregistrement sera d'abord transcrit sur le téléphone, puis le texte sera envoyé à Claude (API Anthropic)."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            FormatResume.entries.forEach { f ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(selected = f == format, role = Role.RadioButton, onClick = { format = f })
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = f == format, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                    Column {
                        Text(f.libelle, style = MaterialTheme.typography.titleSmall)
                        Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (!cle) {
                Text(
                    "Pour utiliser Claude, ajoutez votre clé API Anthropic dans les réglages.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onReglages, modifier = Modifier.fillMaxWidth()) { Text("Ajouter une clé API") }
            } else {
                Button(onClick = { onResumer(format) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icones.Etincelles, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Résumer")
                }
            }
            if (onAnnuler != null) {
                TextButton(onClick = onAnnuler, modifier = Modifier.align(Alignment.End)) { Text("Annuler") }
            }
        }
    }
}

private fun copier(context: Context, libelle: String, texte: String) {
    val presse = context.getSystemService(ClipboardManager::class.java)
    presse.setPrimaryClip(ClipData.newPlainText(libelle, texte))
    Toast.makeText(context, "$libelle copié", Toast.LENGTH_SHORT).show()
}
