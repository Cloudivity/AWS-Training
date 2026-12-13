package fr.mycopilot.app.ui.video

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.PlatformEntity
import fr.mycopilot.app.data.db.PlaylistEntity
import fr.mycopilot.app.data.db.PlaylistItemEntity
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.data.db.VideoNoteEntity
import fr.mycopilot.app.data.db.VideoNoteKind
import fr.mycopilot.app.data.db.VideoStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.ui.components.*
import fr.mycopilot.app.ui.enc
import fr.mycopilot.app.ui.go
import fr.mycopilot.app.video.MetadataFetcher
import fr.mycopilot.app.video.OpenTarget
import fr.mycopilot.app.video.PlatformPresets
import fr.mycopilot.app.video.VideoOpen
import fr.mycopilot.app.video.VideoRecommender
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/* ------------------------------------------------------------------ */
/* Bibliothèque                                                        */
/* ------------------------------------------------------------------ */

@Composable
fun VideoLibraryScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val videos by c.db.videos().observeAll().collectAsStateWithLifecycle(emptyList())
    val platforms by c.db.videos().observePlatforms().collectAsStateWithLifecycle(emptyList())
    val collections by c.db.videos().observeCollections().collectAsStateWithLifecycle(emptyList())
    val playlists by c.db.videos().observePlaylists().collectAsStateWithLifecycle(emptyList())
    val goals by c.db.goals().observeAll().collectAsStateWithLifecycle(emptyList())
    val queue = playlists.firstOrNull { it.isQueue }
    val queueItems by remember(queue?.id) { queue?.let { c.db.videos().observeItems(it.id) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val settings by c.settings.state.collectAsStateWithLifecycle()

    var status by rememberSaveable { mutableStateOf<VideoStatus?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var minutes by rememberSaveable { mutableStateOf<Int?>(null) }
    val online = remember { VideoOpen.isOnline(ctx) }
    val withCreds = remember(platforms) { platforms.filter { c.vault.has(it.id) }.map { it.id }.toSet() }

    val noteHits by remember(query) {
        if (query.length >= 3) c.db.videos().searchNotes(query) else flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())

    val visible = videos.filter { v ->
        (status == null || v.status == status) &&
            (collection == null || v.collection == collection) &&
            (!favorites || v.favorite) &&
            (!settings.confidentialPro || v.space != Space.TRAVAIL) &&
            (query.isBlank() || listOf(v.title, v.author, v.tags, v.theme, v.collection, v.manualMarker).any { it.contains(query, true) } ||
                noteHits.any { it.videoId == v.id })
    }

    AppScreen("Vidéothèque", actions = {
        IconButton(onClick = { nav.go("platforms") }) { Icon(Icons.Default.Key, "Sites de formation et identifiants") }
    }, fab = {
        ExtendedFloatingActionButton(onClick = { nav.go("videoEdit/0") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Ajouter") })
    }) { padding ->
        ScrollColumn(padding) {
            if (!online) SectionCard(container = MaterialTheme.colorScheme.errorContainer) {
                Text("Hors connexion : seules les vidéos locales sont lisibles. Les liens et sites de formation nécessitent internet.", style = MaterialTheme.typography.bodySmall)
            }

            // Sites intégrés (connexion directe)
            SectionCard("Mes sites de formation", trailing = { TextButton(onClick = { nav.go("platforms") }) { Text("Gérer") } }) {
                if (platforms.isEmpty()) {
                    Text("Ajoutez Udemy, Cantrill, Whizlabs, Pluralsight, AWS Skill Builder… avec vos identifiants pour les ouvrir directement ici.", style = MaterialTheme.typography.bodySmall)
                    FilledTonalButton(onClick = { nav.go("platforms") }) { Icon(Icons.Default.Add, null); Text(" Configurer un site") }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        platforms.forEach { p ->
                            AssistChip(
                                onClick = { nav.go("browser/${p.id}") },
                                label = { Text(p.name.substringBefore(" (")) },
                                leadingIcon = { Icon(if (p.id in withCreds) Icons.Default.Lock else Icons.Default.Language, null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }

            // Que regarder maintenant ?
            SectionCard("Que regarder maintenant ?") {
                Text("Temps disponible", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(10, 20, 30, 45, 60, 90), minutes, { "$it min" }, allowDeselect = true) { minutes = it }
                minutes?.let { m ->
                    val suggestions = remember(videos, m, goals, queueItems, online) {
                        VideoRecommender.suggest(videos, m, goals.filter { !it.achieved }.map { it.title }, queueItems.map { it.videoId }, online, Dates.todayEpoch())
                    }
                    if (suggestions.isEmpty()) EmptyHint("Aucune proposition : ajoutez des durées ou des vidéos à la file.")
                    suggestions.forEach { s ->
                        Column(Modifier.fillMaxWidth().clickable { nav.go("video/${s.video.id}") }.padding(vertical = 4.dp)) {
                            Text(s.video.title, fontWeight = FontWeight.SemiBold)
                            Text(s.reasons.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (queueItems.isNotEmpty()) SectionCard("File de lecture") {
                queueItems.take(5).forEachIndexed { i, item ->
                    videos.firstOrNull { it.id == item.videoId }?.let { v ->
                        Text("${i + 1}. ${v.title}", Modifier.fillMaxWidth().clickable { nav.go("video/${v.id}") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (queueItems.size > 5) Text("+ ${queueItems.size - 5} autres", style = MaterialTheme.typography.bodySmall)
            }

            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Rechercher (titre, tag, note, repère)") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) })
            ChoiceChips(VideoStatus.entries, status, { it.label }, allowDeselect = true) { status = it }
            val allCollections = (PlatformPresets.COLLECTIONS + collections).distinct().filter { col -> videos.any { it.collection == col } }
            if (allCollections.isNotEmpty()) ChoiceChips(allCollections, collection, { it }, allowDeselect = true) { collection = it }
            FilterChip(favorites, { favorites = !favorites }, label = { Text("Favoris") }, leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) })

            if (visible.isEmpty()) EmptyHint(if (videos.isEmpty()) "Vidéothèque vide. Ajoutez un lien, un fichier local ou partagez une vidéo depuis une autre application." else "Aucune vidéo ne correspond aux filtres.")
            visible.forEach { v -> VideoRow(v, platforms.firstOrNull { it.id == v.platformId }, v.platformId in withCreds, online) { nav.go("video/${v.id}") } }
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun VideoRow(v: VideoEntity, platform: PlatformEntity?, account: Boolean, online: Boolean, onClick: () -> Unit) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when {
                    v.localUri != null -> Icons.Default.VideoFile
                    platform != null -> Icons.Default.School
                    else -> Icons.Default.Link
                }, null,
            )
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(v.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(
                    v.collection.ifBlank { null }, v.author.ifBlank { null }, platform?.name?.substringBefore(" ("),
                    v.durationSec?.let { Dates.formatDuration(it) },
                ).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (v.favorite) Icon(Icons.Default.Star, "Favori", tint = MaterialTheme.colorScheme.tertiary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Pill(v.status.label)
            if (v.localUri != null) Pill("Disponible hors ligne", Icons.Default.OfflinePin)
            else if (!online) Pill("Nécessite internet", Icons.Default.CloudOff, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
            if (platform != null) Pill(if (account) "Compte enregistré" else "Compte requis", Icons.Default.Lock)
            if (v.manualMarker.isNotBlank()) Pill("Repère : ${v.manualMarker}".take(40), Icons.Default.Bookmark)
            else if (v.positionMs > 0 && v.status == VideoStatus.EN_COURS) Pill("Reprise ${Dates.formatTimecode(v.positionMs)}")
            v.reviewDate?.let { Pill("À revoir ${Dates.relativeDay(it)}", Icons.Default.Event) }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Ajout / modification                                                */
/* ------------------------------------------------------------------ */

@Composable
fun VideoEditScreen(nav: NavController, id: Long, url: String?, title: String?, platformId: Long?, collection: String?, review: Long?) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val platforms by c.db.videos().observePlatforms().collectAsStateWithLifecycle(emptyList())
    var v by remember { mutableStateOf<VideoEntity?>(null) }
    var fetching by remember { mutableStateOf(false) }
    var fetchedFor by remember { mutableStateOf<String?>(null) }
    var durationText by remember { mutableStateOf("") }

    LaunchedEffect(id) {
        val loaded = if (id != 0L) c.db.videos().get(id) else null
        val base = loaded ?: VideoEntity(
            title = title.orEmpty(), url = url?.ifBlank { null }, platformId = platformId?.takeIf { it > 0 },
            collection = collection.orEmpty(), reviewDate = review,
        )
        val detected = if (base.platformId == null && base.url != null) VideoOpen.platformFor(base.url, c.db.videos().platforms()) else null
        v = if (detected != null) base.copy(
            platformId = detected.id, collection = base.collection.ifBlank { detected.defaultCollection }, source = base.source.ifBlank { detected.name },
        ) else base
        durationText = v?.durationSec?.let { (it / 60).toString() } ?: ""
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            // VID-08 : pas de copie du fichier, uniquement une autorisation de lecture persistante.
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
            v = v?.let { cur -> cur.copy(localUri = uri.toString(), title = cur.title.ifBlank { name?.substringBeforeLast('.') ?: "Vidéo locale" }, source = cur.source.ifBlank { "Fichier local" }) }
        }
    }

    AppScreen(if (id == 0L) "Ajouter une vidéo" else "Modifier la vidéo", onBack = { nav.popBackStack() }) { padding ->
        val cur = v ?: return@AppScreen
        val urlValid = cur.url.isNullOrBlank() || cur.url.startsWith("https://") || cur.url.startsWith("http://")

        fun fetchMeta() {
            val u = cur.url ?: return
            fetching = true
            scope.launch {
                val meta = MetadataFetcher.fetch(u)
                fetching = false
                fetchedFor = u
                if (meta == null) toast(ctx, "Métadonnées indisponibles (site protégé ou hors ligne). Saisissez le titre.")
                else v = v?.let { x ->
                    x.copy(
                        title = x.title.ifBlank { meta.title.orEmpty() }, author = x.author.ifBlank { meta.author.orEmpty() },
                        source = x.source.ifBlank { meta.siteName.orEmpty() }, durationSec = x.durationSec ?: meta.durationSec,
                    ).also { durationText = it.durationSec?.let { d -> (d / 60).toString() } ?: durationText }
                }
            }
        }

        ScrollColumn(padding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(cur.url.orEmpty(), { s ->
                    val trimmed = s.trim()
                    val detected = VideoOpen.platformFor(trimmed, platforms)
                    v = cur.copy(
                        url = trimmed.ifBlank { null },
                        platformId = detected?.id ?: cur.platformId,
                        collection = cur.collection.ifBlank { detected?.defaultCollection.orEmpty() },
                    )
                }, Modifier.weight(1f), label = { Text("Lien (YouTube, cours, site…)") }, singleLine = true, isError = !urlValid)
                MicButton("Dictez ou collez le lien") { s -> v = cur.copy(url = fr.mycopilot.app.ui.inbox.extractUrl(s) ?: cur.url, title = cur.title.ifBlank { s }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !cur.url.isNullOrBlank() && urlValid && !fetching && fetchedFor != cur.url, onClick = { fetchMeta() }) {
                    if (fetching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Download, null)
                    Text(" Récupérer le titre")
                }
                OutlinedButton(onClick = { pickFile.launch(arrayOf("video/*", "audio/*")) }) { Icon(Icons.Default.FolderOpen, null); Text(" Fichier local") }
            }
            if (cur.localUri != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VideoFile, null)
                Text("  Fichier local lié (non copié)", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { v = cur.copy(localUri = null) }) { Text("Retirer") }
            }
            Text("Les métadonnées sont proposées puis confirmées par vous ; aucun téléchargement de la vidéo.", style = MaterialTheme.typography.bodySmall)

            Field(cur.title, { v = cur.copy(title = it) }, "Titre")
            Field(cur.author, { v = cur.copy(author = it) }, "Auteur / formateur")
            Dropdown("Site de formation", platforms, platforms.firstOrNull { it.id == cur.platformId }, { it.name }, noneLabel = "Aucun (lien public ou local)") {
                v = cur.copy(platformId = it?.id, collection = cur.collection.ifBlank { it?.defaultCollection.orEmpty() })
            }
            Text("Collection", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(PlatformPresets.COLLECTIONS, cur.collection.takeIf { it in PlatformPresets.COLLECTIONS }, { it }, allowDeselect = true) { v = cur.copy(collection = it ?: "") }
            Field(cur.collection, { v = cur.copy(collection = it) }, "Ou collection libre")
            Field(cur.theme, { v = cur.copy(theme = it) }, "Thème (ex. S3, IAM, réseau)")
            Field(cur.tags, { v = cur.copy(tags = it) }, "Tags (séparés par des virgules)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(durationText, { durationText = it.filter(Char::isDigit) }, "Durée (min)", Modifier.weight(1f), number = true)
                Field(cur.language, { v = cur.copy(language = it) }, "Langue", Modifier.weight(1f))
            }
            Field(cur.source, { v = cur.copy(source = it) }, "Source")
            Text("Espace", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(Space.entries.filter { !it.sensitive }, cur.space, { it.label }) { it?.let { s -> v = cur.copy(space = s) } }
            Text("Statut", style = MaterialTheme.typography.labelLarge)
            ChoiceChips(VideoStatus.entries, cur.status, { it.label }) { it?.let { s -> v = cur.copy(status = s) } }
            DateButton("Date de révision", cur.reviewDate) { v = cur.copy(reviewDate = it) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = cur.title.isNotBlank() && urlValid && (cur.url != null || cur.localUri != null), onClick = {
                    scope.launch {
                        val toSave = cur.copy(title = cur.title.trim(), durationSec = durationText.toLongOrNull()?.times(60) ?: cur.durationSec)
                        val newId = c.db.videos().upsert(toSave).let { if (it <= 0) toSave.id else it }
                        c.reminders.scheduleVideo(toSave.copy(id = newId))
                        c.db.history().insert(HistoryEntity(entityType = "video", entityId = newId, text = if (id == 0L) "Vidéo ajoutée" else "Vidéo modifiée"))
                        nav.popBackStack()
                        if (id == 0L) nav.go("video/$newId")
                    }
                }) { Text("Enregistrer") }
                OutlinedButton(onClick = { nav.popBackStack() }) { Text("Annuler") }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Fiche vidéo                                                         */
/* ------------------------------------------------------------------ */

@Composable
fun VideoDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val video by c.db.videos().observe(id).collectAsStateWithLifecycle(null)
    val notes by c.db.videos().observeNotes(id).collectAsStateWithLifecycle(emptyList())
    val platforms by c.db.videos().observePlatforms().collectAsStateWithLifecycle(emptyList())
    val playlists by c.db.videos().observePlaylists().collectAsStateWithLifecycle(emptyList())
    var noteDialog by remember { mutableStateOf(false) }
    var markerDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var playlistDialog by remember { mutableStateOf(false) }
    var noteKind by remember { mutableStateOf(VideoNoteKind.NOTE) }
    val dictateNote = rememberVoiceInput("Votre note") { text ->
        scope.launch { c.db.videos().upsertNote(VideoNoteEntity(videoId = id, positionMs = video?.positionMs?.takeIf { it > 0 }, text = text, kind = noteKind)) }
    }

    AppScreen(video?.title ?: "Vidéo", onBack = { nav.popBackStack() }, actions = {
        video?.let { v ->
            IconButton(onClick = { scope.launch { c.db.videos().upsert(v.copy(favorite = !v.favorite)) } }) {
                Icon(if (v.favorite) Icons.Default.Star else Icons.Default.StarBorder, "Favori")
            }
            IconButton(onClick = { nav.go("videoEdit/${v.id}") }) { Icon(Icons.Default.Edit, "Modifier") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Retirer") }
        }
    }) { padding ->
        val v = video ?: return@AppScreen
        val platform = platforms.firstOrNull { it.id == v.platformId }
        val online = remember { VideoOpen.isOnline(ctx) }

        fun open(resume: Boolean) {
            when (val target = VideoOpen.resolve(v, platforms, resumeAtMarker = resume)) {
                is OpenTarget.Player -> nav.go("player/${v.id}")
                is OpenTarget.Browser -> {
                    if (!online) { toast(ctx, "Hors connexion : ce contenu nécessite internet."); return }
                    nav.go("browser/${target.platformId}?videoId=${v.id}&url=${enc(target.url)}")
                }
                null -> toast(ctx, "Aucun lien ni fichier pour cette vidéo.")
            }
        }

        ScrollColumn(padding) {
            SectionCard {
                Text(v.title, style = MaterialTheme.typography.titleLarge)
                val sub = listOfNotNull(v.author.ifBlank { null }, v.collection.ifBlank { null }, v.theme.ifBlank { null }, v.durationSec?.let { Dates.formatDuration(it) }).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Pill(v.space.label)
                    if (v.localUri != null) Pill("Fichier local", Icons.Default.OfflinePin)
                    platform?.let { Pill(it.name.substringBefore(" ("), Icons.Default.School) }
                    if (v.tags.isNotBlank()) v.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { Pill("#$it") }
                }
                if (v.url != null && v.localUri == null && !online) Text("Lien externe : indisponible hors connexion.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (platform != null && !c.vault.has(platform.id)) {
                    Text("Ce contenu nécessite un compte ${platform.name.substringBefore(" (")}.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { nav.go("platformEdit/${platform.id}") }) { Text("Enregistrer mes identifiants") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { open(true) }) {
                        Icon(Icons.Default.PlayArrow, null)
                        Text(if (v.markerUrl != null || v.positionMs > 0) " Reprendre" else " Ouvrir")
                    }
                    if (v.markerUrl != null && v.url != null) OutlinedButton(onClick = { open(false) }) { Text("Depuis le lien d'origine") }
                }
                if (v.url != null) TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.url))) }.onFailure { toast(ctx, "Aucune application pour ouvrir ce lien") }
                }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Text(" Ouvrir dans le navigateur ou l'application") }
            }

            SectionCard("Progression") {
                ChoiceChips(VideoStatus.entries, v.status, { it.label }) { s -> s?.let { scope.launch { c.db.videos().upsert(v.copy(status = it)) } } }
                if (v.positionMs > 0) KeyValue("Position mémorisée", Dates.formatTimecode(v.positionMs))
                KeyValue("Repère manuel", v.manualMarker.ifBlank { "—" })
                v.lastOpenedAt?.let { KeyValue("Dernière ouverture", Dates.formatDateTime(it)) }
                TextButton(onClick = { markerDialog = true }) { Icon(Icons.Default.Bookmark, null); Text(" Saisir un repère (ex. Section 5 – leçon 42 – 12:40)") }
                DateButton("À revoir le", v.reviewDate) { d ->
                    scope.launch {
                        val updated = v.copy(reviewDate = d, status = if (d != null && v.status == VideoStatus.VU) VideoStatus.A_REVOIR else v.status)
                        c.db.videos().upsert(updated); c.reminders.scheduleVideo(updated)
                    }
                }
            }

            SectionCard("Organisation") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        scope.launch {
                            val q = c.db.videos().queue() ?: PlaylistEntity(name = "File de lecture", isQueue = true).let { it.copy(id = c.db.videos().upsertPlaylist(it)) }
                            val items = c.db.videos().items(q.id)
                            if (items.any { it.videoId == v.id }) toast(ctx, "Déjà dans la file")
                            else { c.db.videos().upsertItem(PlaylistItemEntity(playlistId = q.id, videoId = v.id, position = items.size)); toast(ctx, "Ajoutée à la file de lecture") }
                        }
                    }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null); Text(" File") }
                    OutlinedButton(onClick = { playlistDialog = true }) { Text("Liste…") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val mins = v.durationSec?.let { d -> ((d - v.positionMs / 1000) / 60).toInt().coerceIn(10, 50) } ?: 25
                        nav.go("focus?goal=${enc("Regarder : ${v.title}")}&videoId=${v.id}&minutes=$mins")
                    }) { Icon(Icons.Default.Timer, null); Text(" Pomodoro") }
                    if (v.linkedTaskId != null) OutlinedButton(onClick = { nav.go("task/${v.linkedTaskId}") }) { Text("Tâche liée") }
                    else OutlinedButton(onClick = {
                        scope.launch {
                            val taskId = c.tasks.save(TaskEntity(title = "Regarder : ${v.title}", space = v.space, estimateMin = v.durationSec?.let { (it / 60).toInt() }))
                            c.db.videos().upsert(v.copy(linkedTaskId = taskId))
                            toast(ctx, "Tâche créée et liée")
                        }
                    }) { Icon(Icons.Default.AddTask, null); Text(" Créer une tâche") }
                }
            }

            SectionCard("Notes et marqueurs", trailing = {
                Row {
                    IconButton(onClick = dictateNote) { Icon(Icons.Default.Mic, "Dicter une note") }
                    IconButton(onClick = { noteDialog = true }) { Icon(Icons.Default.Add, "Ajouter une note") }
                }
            }) {
                ChoiceChips(VideoNoteKind.entries, noteKind, { it.label }) { it?.let { k -> noteKind = k } }
                if (notes.isEmpty()) EmptyHint("Aucune note. Les notes prises pendant la lecture sont horodatées.")
                notes.forEach { n ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text(n.positionMs?.let { Dates.formatTimecode(it) } ?: "—", Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium)
                        Column(Modifier.weight(1f)) {
                            Text(n.text)
                            Text("${n.kind.label} · ${Dates.formatDateTime(n.createdAt)}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                c.db.videos().deleteNote(n)
                                c.undo.offer("Note supprimée") { c.db.videos().upsertNote(n) }
                            }
                        }) { Icon(Icons.Default.Close, "Supprimer la note") }
                    }
                }
            }
        }

        if (noteDialog) TextInputDialog("Nouvelle note (${noteKind.label})", "Texte", onConfirm = { text ->
            noteDialog = false
            if (text.isNotBlank()) scope.launch { c.db.videos().upsertNote(VideoNoteEntity(videoId = v.id, positionMs = v.positionMs.takeIf { it > 0 }, text = text.trim(), kind = noteKind)) }
        }, onDismiss = { noteDialog = false })

        if (markerDialog) TextInputDialog("Repère manuel", "Où en êtes-vous ?", initial = v.manualMarker, singleLine = true, onConfirm = { text ->
            markerDialog = false
            scope.launch {
                c.db.videos().upsert(v.copy(manualMarker = text.trim(), status = if (v.status == VideoStatus.A_VOIR) VideoStatus.EN_COURS else v.status, lastOpenedAt = System.currentTimeMillis()))
            }
        }, onDismiss = { markerDialog = false })

        if (playlistDialog) PlaylistDialog(playlists.filter { !it.isQueue }, onPick = { pl ->
            playlistDialog = false
            scope.launch {
                val items = c.db.videos().items(pl.id)
                if (items.none { it.videoId == v.id }) c.db.videos().upsertItem(PlaylistItemEntity(playlistId = pl.id, videoId = v.id, position = items.size))
                toast(ctx, "Ajoutée à « ${pl.name} »")
            }
        }, onCreate = { name ->
            playlistDialog = false
            scope.launch {
                val plId = c.db.videos().upsertPlaylist(PlaylistEntity(name = name))
                c.db.videos().upsertItem(PlaylistItemEntity(playlistId = plId, videoId = v.id, position = 0))
                toast(ctx, "Liste « $name » créée")
            }
        }, onDismiss = { playlistDialog = false })

        if (confirmDelete) ConfirmDialog(
            "Retirer de la vidéothèque ?",
            if (v.localUri != null) "La fiche, ses notes et repères sont supprimés. Le fichier d'origine n'est pas supprimé." else "La fiche, ses notes et repères sont supprimés.",
            "Retirer",
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    val savedNotes = notes
                    c.reminders.cancel(fr.mycopilot.app.notify.ReminderKind.VIDEO, v.id)
                    c.db.videos().deleteNotesOf(v.id)
                    c.db.videos().deleteItemsOf(v.id)
                    c.db.videos().delete(v)
                    v.localUri?.let { u -> runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                    nav.popBackStack()
                    c.undo.offer("Vidéo retirée") {
                        c.db.videos().upsert(v)
                        savedNotes.forEach { c.db.videos().upsertNote(it) }
                        v.localUri?.let { u -> runCatching { ctx.contentResolver.takePersistableUriPermission(Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun PlaylistDialog(playlists: List<PlaylistEntity>, onPick: (PlaylistEntity) -> Unit, onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter à une liste") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                playlists.forEach { p -> Text(p.name, Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 8.dp)) }
                if (playlists.isEmpty()) Text("Aucune liste pour l'instant.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { name = it }, label = { Text("Nouvelle liste") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name.trim()) }) { Text("Créer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
