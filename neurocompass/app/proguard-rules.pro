# SQLCipher : les classes natives sont appelées par JNI.
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }

# Room : les entités et DAO générés sont conservés par les règles du runtime.
-keep class com.neurocompass.app.data.** { *; }

# WorkManager : workers instanciés par réflexion.
-keep class com.neurocompass.app.notifications.ReminderWorker { *; }
