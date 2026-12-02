package fr.memovocal.enregistrement

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import fr.memovocal.MainActivity
import fr.memovocal.MemoVocalApp
import fr.memovocal.R
import fr.memovocal.app
import fr.memovocal.donnees.Enregistrement
import fr.memovocal.util.Formats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

/**
 * Service au premier plan qui enregistre le micro en AAC (fichier .m4a).
 * Il continue de fonctionner écran éteint ou application en arrière-plan.
 */
class ServiceEnregistrement : Service() {

    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recorder: MediaRecorder? = null
    private var id: String = ""
    private var fichier: File? = null
    private var debutMurale = 0L
    private var accumuleMs = 0L
    private var repriseA = 0L
    private var enPause = false
    private val niveaux = ArrayDeque<Float>()
    private var boucle: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DEMARRER -> demarrer()
            ACTION_PAUSE -> pause()
            ACTION_REPRENDRE -> reprendre()
            ACTION_ARRETER -> arreter(conserver = true)
            ACTION_ANNULER -> arreter(conserver = false)
            else -> if (recorder == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun demarrer() {
        if (recorder != null) return
        debutMurale = System.currentTimeMillis()
        accumuleMs = 0
        enPause = false
        niveaux.clear()

        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } catch (e: Exception) {
            Enregistreur.erreur.value = "Impossible de démarrer l'enregistrement : autorisation du micro manquante."
            Enregistreur.publier(EtatEnregistreur.Inactif)
            stopSelf()
            return
        }

        val (nouvelId, nouveauFichier) = app.depot.nouveauFichier(debutMurale)
        id = nouvelId
        fichier = nouveauFichier

        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(96_000)
            r.setOutputFile(nouveauFichier.absolutePath)
            r.setOnErrorListener { _, _, _ ->
                Enregistreur.erreur.value = "Le micro s'est interrompu. L'enregistrement a été sauvegardé."
                arreter(conserver = true)
            }
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            nouveauFichier.delete()
            Enregistreur.erreur.value = "Le micro est indisponible (utilisé par une autre application ?)."
            Enregistreur.publier(EtatEnregistreur.Inactif)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        recorder = r
        repriseA = SystemClock.elapsedRealtime()
        publierEtat()
        boucle = portee.launch {
            while (isActive) {
                mesurerNiveau()
                publierEtat()
                delay(80)
            }
        }
    }

    private fun pause() {
        val r = recorder ?: return
        if (enPause) return
        runCatching { r.pause() }.onSuccess {
            accumuleMs += SystemClock.elapsedRealtime() - repriseA
            enPause = true
            publierEtat()
            majNotification()
        }
    }

    private fun reprendre() {
        val r = recorder ?: return
        if (!enPause) return
        runCatching { r.resume() }.onSuccess {
            repriseA = SystemClock.elapsedRealtime()
            enPause = false
            publierEtat()
            majNotification()
        }
    }

    private fun arreter(conserver: Boolean) {
        val r = recorder
        if (r == null) {
            stopSelf()
            return
        }
        recorder = null
        boucle?.cancel()
        val dureeEstimee = dureeCourante()
        val arretOk = runCatching { r.stop() }.isSuccess
        r.release()

        val f = fichier
        val idTermine = id
        val debut = debutMurale
        if (conserver && arretOk && f != null && f.length() > 0) {
            // Sauvegarde dans la portée de l'application : elle survit à l'arrêt du service.
            app.portee.launch(Dispatchers.IO) {
                val duree = dureeReelle(f) ?: dureeEstimee
                app.depot.ajouter(
                    Enregistrement(
                        id = idTermine,
                        titre = Formats.titreParDefaut(debut),
                        creeLe = debut,
                        dureeMs = duree,
                        fichierAudio = f.name,
                        tailleOctets = f.length(),
                    )
                )
                Enregistreur.termine.value = idTermine
            }
        } else {
            f?.delete()
            if (conserver) Enregistreur.erreur.value = "Enregistrement trop court : rien n'a été sauvegardé."
        }
        Enregistreur.publier(EtatEnregistreur.Inactif)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // Arrêt inattendu du service : on tente de sauvegarder ce qui a été enregistré.
        if (recorder != null) arreter(conserver = true)
        portee.cancel()
        super.onDestroy()
    }

    private fun dureeCourante(): Long =
        accumuleMs + if (enPause) 0 else SystemClock.elapsedRealtime() - repriseA

    private fun dureeReelle(f: File): Long? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(f.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            retriever.release()
        }
    }.getOrNull()

    private fun mesurerNiveau() {
        val r = recorder ?: return
        val amplitude = if (enPause) 0 else runCatching { r.maxAmplitude }.getOrDefault(0)
        // Racine carrée : rend visibles les voix faibles sans saturer les fortes.
        val niveau = sqrt((amplitude / 32767f).coerceIn(0f, 1f))
        niveaux.addLast(niveau)
        while (niveaux.size > NB_NIVEAUX) niveaux.removeFirst()
    }

    private fun publierEtat() {
        Enregistreur.publier(
            EtatEnregistreur.EnCours(
                id = id,
                dureeMs = dureeCourante(),
                enPause = enPause,
                niveaux = niveaux.toList(),
            )
        )
    }

    private fun majNotification() {
        if (recorder == null) return
        getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val ouvrir = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OUVRIR_ENREGISTREMENT)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val actionPause = if (enPause) {
            NotificationCompat.Action(0, "Reprendre", actionService(ACTION_REPRENDRE, 1))
        } else {
            NotificationCompat.Action(0, "Pause", actionService(ACTION_PAUSE, 2))
        }
        return NotificationCompat.Builder(this, MemoVocalApp.CANAL_ENREGISTREMENT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (enPause) "Enregistrement en pause" else "Enregistrement en cours")
            .setContentText("Touchez pour ouvrir Mémo vocal")
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setUsesChronometer(!enPause)
            .setShowWhen(!enPause)
            .setWhen(System.currentTimeMillis() - dureeCourante())
            .addAction(actionPause)
            .addAction(NotificationCompat.Action(0, "Arrêter", actionService(ACTION_ARRETER, 3)))
            .build()
    }

    private fun actionService(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Enregistreur.intention(this, action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_DEMARRER = "fr.memovocal.DEMARRER"
        const val ACTION_PAUSE = "fr.memovocal.PAUSE"
        const val ACTION_REPRENDRE = "fr.memovocal.REPRENDRE"
        const val ACTION_ARRETER = "fr.memovocal.ARRETER"
        const val ACTION_ANNULER = "fr.memovocal.ANNULER"
        private const val NOTIFICATION_ID = 1
        private const val NB_NIVEAUX = 120
    }
}
