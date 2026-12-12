package fr.mycopilot.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    version = 1,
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
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "mycopilot.db")
                // Les écritures validées sont journalisées (WAL) : aucune perte après fermeture involontaire (SEC-07).
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
