package fr.mycopilot.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    version = AppDatabase.VERSION,
    exportSchema = true,
    entities = [
        CaptureEntity::class, TaskEntity::class, GoalEntity::class, HistoryEntity::class, NoteEntity::class,
        EventEntity::class, ProjectEntity::class, DecisionEntity::class, BlockerEntity::class,
        CheckInEntity::class, DayStateEntity::class, FocusSessionEntity::class,
        PlatformEntity::class, VideoEntity::class, VideoNoteEntity::class, PlaylistEntity::class, PlaylistItemEntity::class,
        JournalEntity::class, BehaviorEventEntity::class, IfThenRuleEntity::class,
        FloatingMessageEntity::class, ReminderDeliveryEntity::class,
        HealthEntryEntity::class, TreatmentEntity::class,
        HomeListEntity::class, ListItemEntity::class, ExpenseEntity::class,
        HabitEntity::class, HabitLogEntity::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun captures(): CaptureDao
    abstract fun tasks(): TaskDao
    abstract fun goals(): GoalDao
    abstract fun history(): HistoryDao
    abstract fun notes(): NoteDao
    abstract fun events(): EventDao
    abstract fun projects(): ProjectDao
    abstract fun checkIns(): CheckInDao
    abstract fun focus(): FocusDao
    abstract fun videos(): VideoDao
    abstract fun selfControl(): SelfControlDao
    abstract fun health(): HealthDao
    abstract fun home(): HomeDao
    abstract fun habits(): HabitDao

    companion object {
        const val NAME = "mycopilot.db"
        const val VERSION = 2

        /** v2 : créneaux, fréquence et affichage des messages flottants (l'heure fixe v1 devient un créneau). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE floating_messages ADD COLUMN windows TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE floating_messages ADD COLUMN intervalMin INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE floating_messages ADD COLUMN randomize INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE floating_messages ADD COLUMN display TEXT NOT NULL DEFAULT 'BANNIERE'")
                db.execSQL(
                    "UPDATE floating_messages SET windows = CASE WHEN jitterMin > 0 " +
                        "THEN timeMinutes || '-' || (timeMinutes + jitterMin) ELSE CAST(timeMinutes AS TEXT) END " +
                        "WHERE timeMinutes IS NOT NULL",
                )
            }
        }

        /**
         * Migrations explicites : une mise à jour de l'application ne supprime jamais les données.
         * Chaque migration a son équivalent pour les sauvegardes dans `BackupData.upgrade`.
         */
        val MIGRATIONS = arrayOf(MIGRATION_1_2)

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                // Les écritures validées sont journalisées (WAL) : aucune perte après fermeture involontaire (SEC-07).
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
