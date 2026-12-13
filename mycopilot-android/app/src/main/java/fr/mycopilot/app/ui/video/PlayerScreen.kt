package fr.mycopilot.app.ui.video

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Rational
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.data.db.VideoNoteEntity
import fr.mycopilot.app.data.db.VideoNoteKind
import fr.mycopilot.app.data.db.VideoStatus
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.security.findActivity
import fr.mycopilot.app.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** VID-03/04/05 : lecteur intégré (fichiers locaux, liens directs), sans autoplay, position mémorisée. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var video by remember { mutableStateOf<VideoEntity?>(null) }
    val notes by c.db.videos().observeNotes(id).collectAsStateWithLifecycle(emptyList())
    var error by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var noteDialog by remember { mutableStateOf<Long?>(null) }
    var noteKind by remember { mutableStateOf(VideoNoteKind.NOTE) }
    val pip by c.pipMode.collectAsStateWithLifecycle()
    val pipSupported = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    /** Image dans l'image : automatique en quittant l'application pendant la lecture, ou sur demande. */
    var videoBounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    fun pipParams(autoEnter: Boolean): PictureInPictureParams =
        PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setAutoEnterEnabled(autoEnter).setSeamlessResizeEnabled(true)
            .apply { videoBounds?.let { setSourceRectHint(it) } } // transition fluide depuis la vidéo
            .build()

    LaunchedEffect(id) { video = c.db.videos().get(id) }
    val v = video

    val player = remember(v?.id) {
        v ?: return@remember null
        val source = v.localUri ?: v.url ?: return@remember null
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(source)))
            playWhenReady = false // aucun autoplay imposé
            prepare()
            if (v.positionMs > 0 && v.status != VideoStatus.VU) seekTo(v.positionMs)
        }
    }

    suspend fun persist(p: ExoPlayer) {
        val cur = video ?: return
        val pos = p.currentPosition
        val dur = p.duration.takeIf { it > 0 }
        val status = when {
            dur != null && pos >= dur * 0.95 -> VideoStatus.VU
            pos > 0 && cur.status == VideoStatus.A_VOIR -> VideoStatus.EN_COURS
            else -> cur.status
        }
        c.db.videos().savePosition(cur.id, if (status == VideoStatus.VU) 0 else pos, status)
        if (cur.durationSec == null && dur != null) {
            val updated = cur.copy(durationSec = dur / 1000, positionMs = pos, status = status)
            c.db.videos().upsert(updated); video = updated
        } else video = cur.copy(positionMs = pos, status = status)
    }

    if (player != null) {
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = if (v?.localUri != null) "Fichier illisible ou autorisation retirée. Choisissez à nouveau le fichier." else "Lecture impossible dans le lecteur intégré. Ouvrez la source d'origine."
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    ctx.findActivity()?.window?.let { w ->
                        if (isPlaying) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    if (!isPlaying) scope.launch { persist(player) }
                    if (pipSupported) runCatching { ctx.findActivity()?.setPictureInPictureParams(pipParams(isPlaying)) }
                }
            }
            player.addListener(listener)
            // Pause quand l'application n'est plus visible (fenêtre image dans l'image fermée comprise),
            // mais pas en passant en image dans l'image.
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                player.removeListener(listener)
                val pos = player.currentPosition
                val dur = player.duration.takeIf { it > 0 }
                video?.let { cur ->
                    val status = if (dur != null && pos >= dur * 0.95) VideoStatus.VU else if (pos > 0 && cur.status == VideoStatus.A_VOIR) VideoStatus.EN_COURS else cur.status
                    c.appScope.launch { c.db.videos().savePosition(cur.id, if (status == VideoStatus.VU) 0 else pos, status) }
                }
                ctx.findActivity()?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (pipSupported) runCatching { ctx.findActivity()?.setPictureInPictureParams(pipParams(false)) }
                player.release()
            }
        }
        // Sauvegarde périodique de la position (VID-04).
        LaunchedEffect(player) {
            while (true) {
                delay(5000)
                if (player.isPlaying) persist(player)
            }
        }
    }

    if (pip && player != null) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { context -> PlayerView(context).apply { this.player = player; useController = false } },
                onRelease = { pv -> pv.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    AppScreen(v?.title ?: "Lecteur", onBack = { nav.popBackStack() }, actions = {
        if (pipSupported && player != null) IconButton(onClick = {
            runCatching { ctx.findActivity()?.enterPictureInPictureMode(pipParams(player.isPlaying)) }
        }) { Icon(Icons.Default.PictureInPictureAlt, "Image dans l'image") }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (v == null) return@Column
            if (player == null) {
                EmptyHint("Aucune source lisible pour cette vidéo.")
                return@Column
            }
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        this.player = player
                        useController = true
                        setShowSubtitleButton(true)
                        setFullscreenButtonClickListener { full ->
                            ctx.findActivity()?.requestedOrientation = if (full) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }
                },
                onRelease = { pv ->
                    pv.player = null
                    ctx.findActivity()?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    videoBounds = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                },
            )
            error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            ScrollColumn(PaddingValues(0.dp)) {
                Text("Vitesse", style = MaterialTheme.typography.labelLarge)
                ChoiceChips(listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), speed, { "×" + it.toString().removeSuffix(".0") }) { s ->
                    s?.let { speed = it; player.setPlaybackSpeed(it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { player.pause(); noteDialog = player.currentPosition }) {
                        Icon(Icons.Default.EditNote, null); Text(" Note à ${Dates.formatTimecode(player.currentPosition)}")
                    }
                    MicButton("Note à ${Dates.formatTimecode(player.currentPosition)}") { text ->
                        val pos = player.currentPosition
                        scope.launch { c.db.videos().upsertNote(VideoNoteEntity(videoId = id, positionMs = pos, text = text, kind = noteKind)) }
                    }
                }
                ChoiceChips(VideoNoteKind.entries, noteKind, { it.label }) { it?.let { k -> noteKind = k } }
                SectionCard("Notes et marqueurs") {
                    if (notes.isEmpty()) EmptyHint("Touchez « Note » pendant la lecture pour horodater une remarque.")
                    notes.forEach { n ->
                        Row(Modifier.fillMaxWidth().clickable { n.positionMs?.let { player.seekTo(it) } }, verticalAlignment = Alignment.CenterVertically) {
                            Text(n.positionMs?.let { Dates.formatTimecode(it) } ?: "—", Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium)
                            Text("${n.text} (${n.kind.label})", Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    noteDialog?.let { pos ->
        TextInputDialog("Note à ${Dates.formatTimecode(pos)}", "Texte", onConfirm = { text ->
            noteDialog = null
            if (text.isNotBlank()) scope.launch { c.db.videos().upsertNote(VideoNoteEntity(videoId = id, positionMs = pos, text = text.trim(), kind = noteKind)) }
        }, onDismiss = { noteDialog = null })
    }
}
