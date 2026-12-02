package fr.memovocal

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import fr.memovocal.donnees.DepotEnregistrements
import fr.memovocal.donnees.Reglages
import fr.memovocal.transcription.GestionnaireModeles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class MemoVocalApp : Application() {

    /** Portée des travaux qui doivent survivre aux écrans (sauvegardes, traitements). */
    val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var depot: DepotEnregistrements
        private set
    lateinit var reglages: Reglages
        private set
    lateinit var modeles: GestionnaireModeles
        private set

    /** Vrai quand l'interface est à l'écran (inutile alors de notifier la fin d'un traitement). */
    @Volatile
    var interfaceVisible = false

    override fun onCreate() {
        super.onCreate()
        depot = DepotEnregistrements(File(filesDir, "enregistrements"))
        reglages = Reglages(this)
        modeles = GestionnaireModeles(File(filesDir, "modeles"), cacheDir)
        portee.launch(Dispatchers.IO) { depot.charger() }
        creerCanaux()
    }

    private fun creerCanaux() {
        val gestionnaire = getSystemService(NotificationManager::class.java)
        gestionnaire.createNotificationChannel(
            NotificationChannel(CANAL_ENREGISTREMENT, "Enregistrement en cours", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Affichée pendant l'enregistrement" }
        )
        gestionnaire.createNotificationChannel(
            NotificationChannel(CANAL_TRAITEMENT, "Transcriptions et résumés", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Progression des transcriptions, résumés et téléchargements" }
        )
    }

    companion object {
        const val CANAL_ENREGISTREMENT = "enregistrement"
        const val CANAL_TRAITEMENT = "traitement"
    }
}

val Context.app: MemoVocalApp get() = applicationContext as MemoVocalApp
