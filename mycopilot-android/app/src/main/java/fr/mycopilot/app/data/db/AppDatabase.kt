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
        ActivityEntity::class, ExperienceEntity::class, TaskLauncherEntity::class, StarterLogEntity::class,
        WeightEntity::class, LabTestEntity::class, LabPanelEntity::class, LabResultEntity::class,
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
    abstract fun activation(): ActivationDao
    abstract fun measures(): MeasuresDao

    companion object {
        const val NAME = "mycopilot.db"
        const val VERSION = 4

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
         * v3 : menu d'activités (pré-rempli), prévu / vécu, kit de démarrage des tâches, démarreur,
         * note de reprise « Où en étais-je ? » sur les tâches.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN resumeNote TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE tasks ADD COLUMN resumeAt INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `activities` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `category` TEXT NOT NULL, `minutes` INTEGER NOT NULL, `energy` TEXT NOT NULL, `hint` TEXT NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `experiences` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `activityId` INTEGER, `taskId` INTEGER, `category` TEXT, `expectedPleasure` INTEGER, `expectedEffort` INTEGER, `actualPleasure` INTEGER, `actualEffort` INTEGER, `status` TEXT NOT NULL, `plannedAt` INTEGER NOT NULL, `dueAt` INTEGER NOT NULL, `doneAt` INTEGER, `note` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_experiences_activityId` ON `experiences` (`activityId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_experiences_taskId` ON `experiences` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_experiences_dueAt` ON `experiences` (`dueAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `task_launchers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `target` TEXT NOT NULL, `label` TEXT NOT NULL, `position` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_launchers_taskId` ON `task_launchers` (`taskId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `starter_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `reason` TEXT NOT NULL, `remedy` TEXT NOT NULL, `minutes` INTEGER NOT NULL, `focusSessionId` INTEGER, `at` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_starter_logs_taskId` ON `starter_logs` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_starter_logs_at` ON `starter_logs` (`at`)")
                // Le menu d'activités est pré-rempli, comme pour une nouvelle installation.
                fr.mycopilot.app.data.Seed.activityRows().forEach { db.insert("activities", android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE, it) }
            }
        }

        /** v4 : suivi du poids et des analyses de sang (analyses définies par l'utilisateur). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `weights` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `day` INTEGER NOT NULL, `kg` REAL NOT NULL, `note` TEXT NOT NULL, `at` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_weights_day` ON `weights` (`day`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `lab_tests` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `unit` TEXT NOT NULL, `refLow` REAL, `refHigh` REAL, `category` TEXT NOT NULL, `note` TEXT NOT NULL, `active` INTEGER NOT NULL, `position` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `lab_panels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `day` INTEGER NOT NULL, `lab` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_panels_day` ON `lab_panels` (`day`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `lab_results` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `panelId` INTEGER NOT NULL, `testId` INTEGER NOT NULL, `value` REAL NOT NULL, `refLow` REAL, `refHigh` REAL, `note` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_results_panelId` ON `lab_results` (`panelId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_results_testId` ON `lab_results` (`testId`)")
            }
        }

        /**
         * Migrations explicites : une mise à jour de l'application ne supprime jamais les données.
         * Chaque migration a son équivalent pour les sauvegardes dans `BackupData.upgrade`.
         */
        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                // Les écritures validées sont journalisées (WAL) : aucune perte après fermeture involontaire (SEC-07).
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
