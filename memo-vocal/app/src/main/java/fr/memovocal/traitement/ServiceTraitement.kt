package fr.memovocal.traitement

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.memovocal.MainActivity
import fr.memovocal.MemoVocalApp
import fr.memovocal.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Garde l'application active (service au premier plan + verrou de veille partiel)
 * tant que des transcriptions, résumés ou téléchargements sont en cours,
 * et affiche leur progression dans une notification.
 */
class ServiceTraitement : Service() {

    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var demarre = false
    private var verrouVeille: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        // Toujours repasser au premier plan : le service peut être relancé juste après un arrêt.
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(Traitements.avancements.value), type)
        } catch (e: Exception) {
            // Démarrage au premier plan refusé : les traitements continuent tant que l'application est ouverte.
            stopSelf()
            return START_NOT_STICKY
        }
        if (demarre) return START_NOT_STICKY
        demarre = true
        verrouVeille = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MemoVocal:traitement")
            .apply { acquire(3 * 60 * 60 * 1000L) }

        portee.launch {
            Traitements.avancements.sample(700).collect { avancements ->
                if (avancements.isEmpty()) {
                    arreter()
                } else {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification(avancements))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Limite de durée du système atteinte (Android 15+).
        arreter()
    }

    private fun arreter() {
        Traitements.libererModele()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        verrouVeille?.takeIf { it.isHeld }?.release()
        portee.cancel()
        super.onDestroy()
    }

    private fun notification(avancements: Map<String, Avancement>): Notification {
        val ouvrir = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val constructeur = NotificationCompat.Builder(this, MemoVocalApp.CANAL_TRAITEMENT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(ouvrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        val principal = avancements.values.firstOrNull { it.etape != Etape.ATTENTE } ?: avancements.values.firstOrNull()
        if (principal == null) {
            return constructeur.setContentTitle("Préparation…").setProgress(0, 0, true).build()
        }
        val titre = when (principal.etape) {
            Etape.TELECHARGEMENT_MODELE -> "Téléchargement du modèle de reconnaissance"
            Etape.CHARGEMENT_MODELE, Etape.TRANSCRIPTION -> "Transcription en cours"
            Etape.RESUME -> "Résumé en cours"
            Etape.ATTENTE -> "En attente"
        }
        constructeur.setContentTitle(titre)
        val p = principal.progression
        if (p != null) {
            constructeur.setProgress(1000, (p * 1000).toInt(), false)
            constructeur.setContentText("${(p * 100).toInt()} %")
        } else {
            constructeur.setProgress(0, 0, true)
        }
        if (avancements.size > 1) {
            constructeur.setSubText("${avancements.size} traitements")
        }
        return constructeur.build()
    }

    companion object {
        private const val NOTIFICATION_ID = 2

        fun demarrer(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, ServiceTraitement::class.java))
            }
        }
    }
}
