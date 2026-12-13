package fr.mycopilot.app

import android.app.Application
import fr.mycopilot.app.data.Seed
import fr.mycopilot.app.data.TaskRepository
import fr.mycopilot.app.data.UndoBus
import fr.mycopilot.app.data.backup.BackupManager
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.focus.FocusController
import fr.mycopilot.app.notify.AlarmScheduler
import fr.mycopilot.app.notify.Notifier
import fr.mycopilot.app.notify.ReminderEngine
import fr.mycopilot.app.security.CredentialVault
import fr.mycopilot.app.security.KeystoreCipher
import fr.mycopilot.app.security.PrefsKeyValueStore
import fr.mycopilot.app.security.UnlockSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Actions reçues de l'extérieur (partage Android, widget, notifications). */
sealed interface IncomingAction {
    data class Navigate(val route: String) : IncomingAction
    data class Shared(val text: String, val subject: String?) : IncomingAction
}

/** Dépendances de l'application (injection manuelle, sans framework). */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = AppDatabase.build(app)
    val settings = SettingsStore(app)
    val notifier = Notifier(app)
    val alarms = AlarmScheduler(app)
    val focus = FocusController(app, db, settings, alarms, notifier, appScope)
    val reminders = ReminderEngine(app, db, settings, alarms, notifier, focus)
    val undo = UndoBus()
    val tasks = TaskRepository(db, reminders, undo)

    /** Poids et analyses de sang. */
    val measures = fr.mycopilot.app.data.MeasuresRepository(db)

    /** Agir avant l'envie : démarrage en un geste, prévu / vécu, démarreur. */
    val activation = fr.mycopilot.app.data.ActivationService(app, db, settings, tasks, focus, reminders)
    val vault = CredentialVault(PrefsKeyValueStore(app), KeystoreCipher())

    /** Sauvegardes chiffrées ; le mot de passe des sauvegardes automatiques est protégé par sa propre clé Keystore. */
    val backup = BackupManager(app, db, settings, reminders, alarms, notifier, KeystoreCipher("mycopilot_backup_v1"))

    /** Coffre des identifiants vidéo. */
    val vaultLock = UnlockSession { settings.value.vaultRequireUnlock to settings.value.vaultTimeoutMin }

    /** Espaces sensibles (santé, finances, journal). */
    val sensitiveLock = UnlockSession { settings.value.lockSensitive to 5 }

    val deviceCalendar = fr.mycopilot.app.calendar.DeviceCalendar(app, settings)

    val incoming = MutableStateFlow<IncomingAction?>(null)

    /** Fenêtre image dans l'image (lecture vidéo) : l'interface se réduit à la vidéo. */
    val pipMode = MutableStateFlow(false)

    /** Demande d'ouverture du bilan « Clore la journée » (depuis l'invitation du soir). */
    val closeDayRequest = MutableStateFlow(false)
}

class MyCopilotApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        container.appScope.launch {
            Seed.ensure(container.db)
            container.focus.restore()
            container.reminders.rescheduleAll()
            // Sauvegarde hebdomadaire en retard (téléphone éteint au moment prévu) : faite maintenant, sinon reprogrammée.
            runCatching { container.backup.runAuto() }
            val retention = container.settings.value.historyRetentionDays
            container.db.history().purgeBefore(System.currentTimeMillis() - retention * 86_400_000L)
        }
        // Widgets de l'écran d'accueil : redessinés dès qu'une tâche, un élément à trier ou un souci change.
        container.appScope.launch { fr.mycopilot.app.widget.HomeWidgets.watch(this@MyCopilotApp, container) }
    }
}
