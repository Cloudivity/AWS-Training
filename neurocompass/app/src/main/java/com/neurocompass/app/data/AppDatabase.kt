package com.neurocompass.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        UserProfile::class,
        DailyCheckIn::class,
        PlanDay::class,
        Project::class,
        Task::class,
        HabitDefinition::class,
        HabitPlan::class,
        HabitLog::class,
        ActivityExperience::class,
        PlanBlock::class,
        RecommendationAudit::class,
        ConsentRecord::class,
        RevisionCard::class,
        WeeklyReflection::class,
        PomodoroState::class,
        FocusSession::class,
        BrainNote::class,
        Supplement::class,
        SupplementIntake::class,
    ],
    version = 5,
    exportSchema = true,
    autoMigrations = [
        // v2 : Pomodoro (2 nouvelles tables) et tâches enrichies (notes, importance, échéance, récurrence).
        AutoMigration(from = 1, to = 2),
        // v3 : vide-tête, date de dernière sauvegarde, rituels du matin et du soir.
        AutoMigration(from = 2, to = 3),
        // v4 : compléments alimentaires, matrice d'Eisenhower, proposition de tri du vide-tête.
        AutoMigration(from = 3, to = 4),
        // v5 : autorisation de la dictée en ligne.
        AutoMigration(from = 4, to = 5),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        const val NAME = "neurocompass.db"

        /**
         * Base chiffrée au repos (SEC-01) avec SQLCipher. La phrase secrète est générée
         * aléatoirement et protégée par une clé matérielle Android Keystore.
         */
        fun open(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = DatabaseKeyManager(context).getOrCreatePassphrase(NAME)
            return Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
        }

        /** Base en mémoire, non chiffrée, réservée aux tests. */
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
