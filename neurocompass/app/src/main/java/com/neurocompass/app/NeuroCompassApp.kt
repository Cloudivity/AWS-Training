package com.neurocompass.app

import android.app.Application
import android.content.Context
import com.neurocompass.app.core.CoachService
import com.neurocompass.app.data.AppDatabase
import com.neurocompass.app.data.ReminderGateway
import com.neurocompass.app.data.Repository
import com.neurocompass.app.notifications.Notifier
import com.neurocompass.app.notifications.WorkManagerReminders

/** Conteneur de dépendances minimal (injection manuelle). */
class AppContainer(
    context: Context,
    database: AppDatabase,
    val reminders: ReminderGateway = WorkManagerReminders(context),
) {
    val repository = Repository(database, reminders)

    /** Coach local uniquement : aucun service distant n'est configuré (EF-07, SEC-03). */
    val coach = CoachService()
}

open class NeuroCompassApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        Notifier.createChannels(this)
    }

    /** Point d'extension pour les tests (base en mémoire, rappels factices). */
    protected open fun createContainer(): AppContainer = AppContainer(this, AppDatabase.open(this))
}
