package fr.memovocal.ui.composants

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.memovocal.util.Formats
import kotlinx.coroutines.delay
import java.io.File

/** Lecture d'un fichier audio, avec un état observable par Compose. */
class LecteurAudio(private val fichier: File, dureeConnueMs: Long) {
    var enLecture by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var dureeMs by mutableLongStateOf(dureeConnueMs)
        private set
    var erreur by mutableStateOf(false)
        private set

    private var lecteur: MediaPlayer? = null

    private fun obtenir(): MediaPlayer? {
        lecteur?.let { return it }
        return runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(fichier.absolutePath)
                setOnCompletionListener {
                    enLecture = false
                    positionMs = 0
                    seekTo(0)
                }
                prepare()
            }
        }.onSuccess {
            lecteur = it
            if (it.duration > 0) dureeMs = it.duration.toLong()
        }.onFailure { erreur = true }.getOrNull()
    }

    fun basculer() = if (enLecture) pause() else lire()

    fun lire() {
        val l = obtenir() ?: return
        l.start()
        enLecture = true
    }

    fun pause() {
        lecteur?.takeIf { it.isPlaying }?.pause()
        enLecture = false
    }

    fun allerA(ms: Long) {
        val cible = ms.coerceIn(0, dureeMs)
        obtenir()?.seekTo(cible, MediaPlayer.SEEK_CLOSEST)
        positionMs = cible
    }

    fun deplacer(deltaMs: Long) = allerA(positionMs + deltaMs)

    fun rafraichir() {
        lecteur?.let { if (it.isPlaying) positionMs = it.currentPosition.toLong() }
    }

    fun liberer() {
        lecteur?.release()
        lecteur = null
        enLecture = false
    }
}

@Composable
fun rememberLecteurAudio(fichier: File, dureeMs: Long): LecteurAudio {
    val lecteur = remember(fichier) { LecteurAudio(fichier, dureeMs) }
    DisposableEffect(lecteur) { onDispose { lecteur.liberer() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { lecteur.pause() }
    LaunchedEffect(lecteur, lecteur.enLecture) {
        while (lecteur.enLecture) {
            lecteur.rafraichir()
            delay(100)
        }
    }
    return lecteur
}

@Composable
fun BarreLecteur(lecteur: LecteurAudio, modifier: Modifier = Modifier) {
    var glissement by remember { mutableStateOf<Float?>(null) }
    var dernierePosition by remember { mutableFloatStateOf(0f) }
    val duree = lecteur.dureeMs.coerceAtLeast(1)
    dernierePosition = lecteur.positionMs.toFloat() / duree

    Column(modifier.fillMaxWidth()) {
        Slider(
            value = (glissement ?: dernierePosition).coerceIn(0f, 1f),
            onValueChange = { glissement = it },
            onValueChangeFinished = {
                glissement?.let { lecteur.allerA((it * duree).toLong()) }
                glissement = null
            },
            enabled = !lecteur.erreur,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                Formats.duree(glissement?.let { (it * duree).toLong() } ?: lecteur.positionMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                Formats.duree(lecteur.dureeMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoutonSaut(Icones.Reculer10, "Reculer de 10 secondes") { lecteur.deplacer(-10_000) }
            FilledIconButton(
                onClick = { lecteur.basculer() },
                enabled = !lecteur.erreur,
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    if (lecteur.enLecture) Icones.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (lecteur.enLecture) "Pause" else "Lire",
                    modifier = Modifier.size(36.dp),
                )
            }
            BoutonSaut(Icones.Avancer10, "Avancer de 10 secondes") { lecteur.deplacer(10_000) }
        }
        if (lecteur.erreur) {
            Text(
                "Impossible de lire ce fichier audio.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun BoutonSaut(icone: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icone, contentDescription = description, modifier = Modifier.size(36.dp))
            Text("10", fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
        }
    }
}
