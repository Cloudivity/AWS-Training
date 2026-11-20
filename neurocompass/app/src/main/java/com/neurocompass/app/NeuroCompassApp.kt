package com.neurocompass.app

import android.app.Application
import android.content.Context
import com.neurocompass.app.core.CoachService
import com.neurocompass.app.data.AppDatabase
import com.neurocompass.app.data.ErrorLog
import com.neurocompass.app.data.PomodoroAlarmGateway
import com.neurocompass.app.data.ReminderGateway
import com.neurocompass.app.data.SupplementAlarmGateway
import com.neurocompass.app.data.Repository
import com.neurocompass.app.notifications.AndroidPomodoroAlarms
import com.neurocompass.app.notifications.AndroidSupplementAlarms
import com.neurocompass.app.notifications.Notifier
import com.neurocompass.app.notifications.WorkManagerReminders

/** Conteneur de dépendances minimal (injection manuelle). */
class AppContainer(
    context: Context,
    database: AppDatabase,
    val reminders: ReminderGateway = WorkManagerReminders(context),
    pomodoroAlarms: PomodoroAlarmGateway = AndroidPomodoroAlarms(context),
    supplementAlarms: SupplementAlarmGateway = AndroidSupplementAlarms(context),
) {
    val repository = Repository(database, reminders, pomodoroAlarms, supplementAlarms)

    /** Coach local uniquement : aucun service distant n'est configuré (EF-07, SEC-03). */
    val coach = CoachService()
}

open class NeuroCompassApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ErrorLog.install(this)
        container = createContainer()
        Notifier.createChannels(this)
        AndroidPomodoroAlarms.createChannels(this)
        AndroidSupplementAlarms.createChannel(this)
    }

    /** Point d'extension pour les tests (base en mémoire, rappels factices). */
    protected open fun createContainer(): AppContainer = AppContainer(this, AppDatabase.open(this))
}
