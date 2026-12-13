package fr.mycopilot.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CaptureDao {
    @Query("SELECT * FROM captures WHERE processed = 0 ORDER BY createdAt DESC")
    fun observeInbox(): Flow<List<CaptureEntity>>

    @Query("SELECT COUNT(*) FROM captures WHERE processed = 0")
    fun observeInboxCount(): Flow<Int>

    @Upsert suspend fun upsert(c: CaptureEntity): Long
    @Delete suspend fun delete(c: CaptureEntity)
    @Query("UPDATE captures SET processed = 1 WHERE id = :id") suspend fun markProcessed(id: Long)
    @Query("UPDATE captures SET text = :text WHERE id = :id") suspend fun updateText(id: Long, text: String)
    @Query("SELECT * FROM captures WHERE id = :id") suspend fun get(id: Long): CaptureEntity?

    /** Vide-tête : éléments d'une séance (traités ou non) et éléments restant à trier, toutes séances confondues. */
    @Query("SELECT * FROM captures WHERE source = :source AND createdAt >= :from ORDER BY createdAt, id")
    fun observeSince(source: CaptureSource, from: Long): Flow<List<CaptureEntity>>
    @Query("SELECT * FROM captures WHERE source = :source AND processed = 0 ORDER BY createdAt, id")
    fun observePending(source: CaptureSource): Flow<List<CaptureEntity>>
    @Query("SELECT COUNT(*) FROM captures WHERE source = :source AND processed = 0")
    suspend fun pendingCount(source: CaptureSource): Int
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE parentId IS NULL ORDER BY status, CASE WHEN dueDate IS NULL THEN 1 ELSE 0 END, dueDate, priority DESC, createdAt DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status NOT IN ('TERMINEE','ANNULEE') ORDER BY CASE WHEN dueDate IS NULL THEN 1 ELSE 0 END, dueDate, createdAt")
    fun observeOpen(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status NOT IN ('TERMINEE','ANNULEE')")
    suspend fun openTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id") fun observe(id: Long): Flow<TaskEntity?>
    @Query("SELECT * FROM tasks WHERE id = :id") suspend fun get(id: Long): TaskEntity?
    @Query("SELECT * FROM tasks WHERE parentId = :parentId ORDER BY id") fun observeSubtasks(parentId: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE projectId = :projectId ORDER BY status, dueDate") fun observeByProject(projectId: Long): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE goalId = :goalId") fun observeByGoal(goalId: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE completedAt >= :from AND completedAt < :to") fun observeCompletedBetween(from: Long, to: Long): Flow<List<TaskEntity>>

    @Query(
        "SELECT * FROM tasks WHERE (title LIKE '%' || :q || '%' OR description LIKE '%' || :q || '%' OR context LIKE '%' || :q || '%') " +
            "AND space IN (:spaces) ORDER BY updatedAt DESC LIMIT 100"
    )
    fun search(q: String, spaces: List<Space>): Flow<List<TaskEntity>>

    @Upsert suspend fun upsert(t: TaskEntity): Long
    @Delete suspend fun delete(t: TaskEntity)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY achieved, dueDate") fun observeAll(): Flow<List<GoalEntity>>
    @Query("SELECT * FROM goals WHERE id = :id") fun observe(id: Long): Flow<GoalEntity?>
    @Query("SELECT * FROM goals WHERE id = :id") suspend fun get(id: Long): GoalEntity?
    @Query("SELECT * FROM goals WHERE achieved = 0") suspend fun active(): List<GoalEntity>
    @Upsert suspend fun upsert(g: GoalEntity): Long
    @Delete suspend fun delete(g: GoalEntity)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history WHERE entityType = :type AND entityId = :id ORDER BY at DESC")
    fun observe(type: String, id: Long): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE automatic = 1 ORDER BY at DESC LIMIT 200")
    fun observeAutomatic(): Flow<List<HistoryEntity>>

    @Upsert suspend fun insert(h: HistoryEntity): Long
    @Query("DELETE FROM history WHERE automatic = 1") suspend fun clearAutomatic()
    @Query("DELETE FROM history WHERE at < :before") suspend fun purgeBefore(before: Long)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE space IN (:spaces) ORDER BY updatedAt DESC") fun observe(spaces: List<Space>): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE projectId = :projectId ORDER BY updatedAt DESC") fun observeByProject(projectId: Long): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE (title LIKE '%' || :q || '%' OR body LIKE '%' || :q || '%') AND space IN (:spaces) ORDER BY updatedAt DESC LIMIT 100")
    fun search(q: String, spaces: List<Space>): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun get(id: Long): NoteEntity?
    @Upsert suspend fun upsert(n: NoteEntity): Long
    @Delete suspend fun delete(n: NoteEntity)
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE `end` >= :from AND start < :to ORDER BY start")
    fun observeBetween(from: Long, to: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE `end` >= :from AND start < :to ORDER BY start")
    suspend fun between(from: Long, to: Long): List<EventEntity>

    @Query("SELECT * FROM events WHERE start >= :from ORDER BY start") suspend fun upcoming(from: Long): List<EventEntity>
    @Query("SELECT * FROM events WHERE `end` >= :from ORDER BY start LIMIT :limit") fun observeUpcoming(from: Long, limit: Int = 50): Flow<List<EventEntity>>
    @Query("SELECT * FROM events ORDER BY start") suspend fun all(): List<EventEntity>
    @Query("SELECT * FROM events WHERE id = :id") suspend fun get(id: Long): EventEntity?
    @Upsert suspend fun upsert(e: EventEntity): Long
    @Delete suspend fun delete(e: EventEntity)
}

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE archived = :archived ORDER BY name") fun observe(archived: Boolean = false): Flow<List<ProjectEntity>>
    @Query("SELECT * FROM projects ORDER BY name") suspend fun all(): List<ProjectEntity>
    @Query("SELECT * FROM projects WHERE id = :id") fun observeOne(id: Long): Flow<ProjectEntity?>
    @Query("SELECT * FROM projects WHERE id = :id") suspend fun get(id: Long): ProjectEntity?
    @Query("SELECT * FROM decisions WHERE id = :id") suspend fun decision(id: Long): DecisionEntity?
    @Query("SELECT * FROM blockers WHERE id = :id") suspend fun blocker(id: Long): BlockerEntity?
    @Query("SELECT * FROM decisions WHERE status = 'PROPOSEE' ORDER BY date DESC") fun observePendingDecisions(): Flow<List<DecisionEntity>>
    @Upsert suspend fun upsert(p: ProjectEntity): Long

    @Query("SELECT * FROM decisions WHERE projectId = :projectId ORDER BY date DESC") fun observeDecisions(projectId: Long): Flow<List<DecisionEntity>>
    @Upsert suspend fun upsertDecision(d: DecisionEntity): Long
    @Delete suspend fun deleteDecision(d: DecisionEntity)

    @Query("SELECT * FROM blockers WHERE projectId = :projectId ORDER BY status, followUpDate") fun observeBlockers(projectId: Long): Flow<List<BlockerEntity>>
    @Query("SELECT * FROM blockers WHERE status IN ('OUVERT','EN_COURS') ORDER BY followUpDate") fun observeOpenBlockers(): Flow<List<BlockerEntity>>
    @Upsert suspend fun upsertBlocker(b: BlockerEntity): Long
    @Delete suspend fun deleteBlocker(b: BlockerEntity)
}

@Dao
interface CheckInDao {
    @Query("SELECT * FROM checkins ORDER BY at DESC LIMIT 1") fun observeLatest(): Flow<CheckInEntity?>
    @Query("SELECT * FROM checkins WHERE at >= :from ORDER BY at") fun observeSince(from: Long): Flow<List<CheckInEntity>>
    @Upsert suspend fun upsert(c: CheckInEntity): Long
    @Delete suspend fun delete(c: CheckInEntity)

    @Query("SELECT * FROM day_states WHERE epochDay = :day") fun observeDay(day: Long): Flow<DayStateEntity?>
    @Query("SELECT * FROM day_states WHERE epochDay = :day") suspend fun day(day: Long): DayStateEntity?
    @Upsert suspend fun upsertDay(d: DayStateEntity)
}

@Dao
interface FocusDao {
    @Query("SELECT * FROM focus_sessions ORDER BY startedAt DESC LIMIT 100") fun observeRecent(): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE startedAt >= :from ORDER BY startedAt") fun observeSince(from: Long): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE id = :id") suspend fun get(id: Long): FocusSessionEntity?
    @Query("SELECT * FROM focus_sessions WHERE id IN (:ids)") fun observeByIds(ids: List<Long>): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE status != 'EN_COURS' ORDER BY startedAt DESC LIMIT 1") fun observeLastFinished(): Flow<FocusSessionEntity?>
    @Upsert suspend fun upsert(s: FocusSessionEntity): Long
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY COALESCE(lastOpenedAt, addedAt) DESC") fun observeAll(): Flow<List<VideoEntity>>
    @Query("SELECT * FROM videos WHERE id = :id") fun observe(id: Long): Flow<VideoEntity?>
    @Query("SELECT * FROM videos WHERE id = :id") suspend fun get(id: Long): VideoEntity?
    @Query("SELECT * FROM videos WHERE platformId = :platformId ORDER BY COALESCE(lastOpenedAt, addedAt) DESC") fun observeByPlatform(platformId: Long): Flow<List<VideoEntity>>
    @Query("SELECT * FROM videos WHERE reviewDate IS NOT NULL") suspend fun withReviewDate(): List<VideoEntity>
    @Query("SELECT DISTINCT collection FROM videos WHERE collection != '' ORDER BY collection") fun observeCollections(): Flow<List<String>>
    @Upsert suspend fun upsert(v: VideoEntity): Long
    @Delete suspend fun delete(v: VideoEntity)
    @Query("UPDATE videos SET positionMs = :pos, status = :status, lastOpenedAt = :at WHERE id = :id")
    suspend fun savePosition(id: Long, pos: Long, status: VideoStatus, at: Long = System.currentTimeMillis())

    @Query("SELECT * FROM video_notes WHERE videoId = :videoId ORDER BY COALESCE(positionMs, 0), createdAt") fun observeNotes(videoId: Long): Flow<List<VideoNoteEntity>>
    @Query("SELECT * FROM video_notes WHERE text LIKE '%' || :q || '%'") fun searchNotes(q: String): Flow<List<VideoNoteEntity>>
    @Upsert suspend fun upsertNote(n: VideoNoteEntity): Long
    @Delete suspend fun deleteNote(n: VideoNoteEntity)
    @Query("DELETE FROM video_notes WHERE videoId = :videoId") suspend fun deleteNotesOf(videoId: Long)

    @Query("SELECT * FROM playlists ORDER BY isQueue DESC, name") fun observePlaylists(): Flow<List<PlaylistEntity>>
    @Query("SELECT * FROM playlists WHERE isQueue = 1 LIMIT 1") suspend fun queue(): PlaylistEntity?
    @Upsert suspend fun upsertPlaylist(p: PlaylistEntity): Long
    @Delete suspend fun deletePlaylist(p: PlaylistEntity)
    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position") fun observeItems(playlistId: Long): Flow<List<PlaylistItemEntity>>
    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position") suspend fun items(playlistId: Long): List<PlaylistItemEntity>
    @Upsert suspend fun upsertItem(i: PlaylistItemEntity): Long
    @Delete suspend fun deleteItem(i: PlaylistItemEntity)
    @Query("DELETE FROM playlist_items WHERE videoId = :videoId") suspend fun deleteItemsOf(videoId: Long)
    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId") suspend fun deleteItemsOfPlaylist(playlistId: Long)

    @Query("SELECT * FROM platforms ORDER BY name") fun observePlatforms(): Flow<List<PlatformEntity>>
    @Query("SELECT * FROM platforms ORDER BY name") suspend fun platforms(): List<PlatformEntity>
    @Query("SELECT * FROM platforms WHERE id = :id") suspend fun platform(id: Long): PlatformEntity?
    @Query("SELECT * FROM platforms WHERE id = :id") fun observePlatform(id: Long): Flow<PlatformEntity?>
    @Upsert suspend fun upsertPlatform(p: PlatformEntity): Long
    @Delete suspend fun deletePlatform(p: PlatformEntity)
    @Query("UPDATE platforms SET lastUrl = :url WHERE id = :id") suspend fun saveLastUrl(id: Long, url: String)
    @Query("UPDATE platforms SET lastLoginAt = :at WHERE id = :id") suspend fun markLogin(id: Long, at: Long = System.currentTimeMillis())
    @Query("UPDATE videos SET platformId = NULL WHERE platformId = :platformId") suspend fun detachPlatform(platformId: Long)
}

@Dao
interface SelfControlDao {
    @Query("SELECT * FROM journal WHERE kind = :kind ORDER BY at DESC") fun observeJournal(kind: JournalKind): Flow<List<JournalEntity>>
    @Query("SELECT * FROM journal WHERE kind = :kind AND (note LIKE '%' || :q || '%' OR context LIKE '%' || :q || '%' OR emotion LIKE '%' || :q || '%' OR thought LIKE '%' || :q || '%') ORDER BY at DESC")
    fun searchJournal(kind: JournalKind, q: String): Flow<List<JournalEntity>>
    @Query("SELECT * FROM journal WHERE at >= :from ORDER BY at") fun observeJournalSince(from: Long): Flow<List<JournalEntity>>
    @Query("SELECT * FROM journal WHERE id = :id") suspend fun journal(id: Long): JournalEntity?
    @Query("SELECT * FROM journal WHERE context = :context ORDER BY at DESC") fun observeJournalByContext(context: String): Flow<List<JournalEntity>>
    @Query("SELECT COUNT(*) FROM journal WHERE context = :context AND success IS NULL") suspend fun pendingCount(context: String): Int
    @Query("SELECT COUNT(*) FROM journal WHERE context = :context AND success IS NULL") fun observePendingCount(context: String): Flow<Int>
    @Upsert suspend fun upsertJournal(j: JournalEntity): Long
    @Delete suspend fun deleteJournal(j: JournalEntity)

    @Query("SELECT * FROM behavior_events WHERE at >= :from ORDER BY at") fun observeBehaviorSince(from: Long): Flow<List<BehaviorEventEntity>>
    @Upsert suspend fun insertBehavior(b: BehaviorEventEntity): Long
    @Delete suspend fun deleteBehavior(b: BehaviorEventEntity)

    @Query("SELECT * FROM if_then_rules ORDER BY id") fun observeRules(): Flow<List<IfThenRuleEntity>>
    @Upsert suspend fun upsertRule(r: IfThenRuleEntity): Long
    @Delete suspend fun deleteRule(r: IfThenRuleEntity)

    @Query("SELECT * FROM floating_messages ORDER BY category, id") fun observeMessages(): Flow<List<FloatingMessageEntity>>
    @Query("SELECT * FROM floating_messages") suspend fun messages(): List<FloatingMessageEntity>
    @Query("SELECT * FROM floating_messages WHERE id = :id") suspend fun message(id: Long): FloatingMessageEntity?
    @Upsert suspend fun upsertMessage(m: FloatingMessageEntity): Long
    @Delete suspend fun deleteMessage(m: FloatingMessageEntity)

    @Query("SELECT * FROM reminder_deliveries ORDER BY at DESC LIMIT 200") fun observeDeliveries(): Flow<List<ReminderDeliveryEntity>>
    @Query("SELECT * FROM reminder_deliveries WHERE at >= :from") suspend fun deliveriesSince(from: Long): List<ReminderDeliveryEntity>
    @Upsert suspend fun insertDelivery(d: ReminderDeliveryEntity): Long
}

@Dao
interface HealthDao {
    @Query("SELECT * FROM health_entries ORDER BY at DESC") fun observe(): Flow<List<HealthEntryEntity>>
    @Upsert suspend fun upsert(e: HealthEntryEntity): Long
    @Delete suspend fun delete(e: HealthEntryEntity)
    @Query("SELECT * FROM treatments ORDER BY active DESC, name") fun observeTreatments(): Flow<List<TreatmentEntity>>
    @Query("SELECT * FROM treatments WHERE active = 1 AND reminderTime IS NOT NULL") suspend fun treatmentsWithReminder(): List<TreatmentEntity>
    @Upsert suspend fun upsertTreatment(t: TreatmentEntity): Long
    @Delete suspend fun deleteTreatment(t: TreatmentEntity)
}

/** Poids et analyses de sang (espace Santé). */
@Dao
interface MeasuresDao {
    @Query("SELECT * FROM weights ORDER BY day DESC, at DESC") fun observeWeights(): Flow<List<WeightEntity>>
    @Query("SELECT * FROM weights ORDER BY day DESC, at DESC") suspend fun weights(): List<WeightEntity>
    @Upsert suspend fun upsertWeight(w: WeightEntity): Long
    @Delete suspend fun deleteWeight(w: WeightEntity)

    @Query("SELECT * FROM lab_tests ORDER BY active DESC, position, name COLLATE NOCASE") fun observeTests(): Flow<List<LabTestEntity>>
    @Query("SELECT * FROM lab_tests ORDER BY active DESC, position, name COLLATE NOCASE") suspend fun tests(): List<LabTestEntity>
    @Query("SELECT * FROM lab_tests WHERE id = :id") suspend fun test(id: Long): LabTestEntity?
    @Query("SELECT * FROM lab_tests WHERE id = :id") fun observeTest(id: Long): Flow<LabTestEntity?>
    @Upsert suspend fun upsertTest(t: LabTestEntity): Long
    @Delete suspend fun deleteTest(t: LabTestEntity)

    @Query("SELECT * FROM lab_panels ORDER BY day DESC, id DESC") fun observePanels(): Flow<List<LabPanelEntity>>
    @Query("SELECT * FROM lab_panels WHERE id = :id") suspend fun panel(id: Long): LabPanelEntity?
    @Upsert suspend fun upsertPanel(p: LabPanelEntity): Long
    @Delete suspend fun deletePanel(p: LabPanelEntity)

    @Query("SELECT * FROM lab_results WHERE panelId = :panelId") suspend fun resultsOf(panelId: Long): List<LabResultEntity>
    @Query("SELECT * FROM lab_results WHERE testId = :testId") suspend fun resultsFor(testId: Long): List<LabResultEntity>
    @Insert suspend fun insertResults(r: List<LabResultEntity>)
    @Query("DELETE FROM lab_results WHERE panelId = :panelId") suspend fun deleteResultsOf(panelId: Long)
    @Query("DELETE FROM lab_results WHERE testId = :testId") suspend fun deleteResultsFor(testId: Long)

    /** Tous les résultats avec la date de leur prise de sang, du plus ancien au plus récent. */
    @Query("SELECT r.*, p.day AS day, p.lab AS lab FROM lab_results r JOIN lab_panels p ON p.id = r.panelId ORDER BY p.day, p.id")
    fun observeResults(): Flow<List<LabResultWithDay>>
}

@Dao
interface HomeDao {
    @Query("SELECT * FROM home_lists ORDER BY kind, name") fun observeLists(): Flow<List<HomeListEntity>>
    @Query("SELECT * FROM home_lists WHERE id = :id") suspend fun list(id: Long): HomeListEntity?
    @Upsert suspend fun upsertList(l: HomeListEntity): Long
    @Delete suspend fun deleteList(l: HomeListEntity)
    @Query("SELECT * FROM list_items WHERE listId = :listId ORDER BY done, createdAt") fun observeItems(listId: Long): Flow<List<ListItemEntity>>
    @Upsert suspend fun upsertItem(i: ListItemEntity): Long
    @Delete suspend fun deleteItem(i: ListItemEntity)
    @Query("DELETE FROM list_items WHERE listId = :listId") suspend fun deleteItemsOf(listId: Long)

    @Query("SELECT * FROM expenses ORDER BY date DESC, id DESC") fun observeExpenses(): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM expenses WHERE date = :date AND amount = :amount") suspend fun sameDayAmount(date: Long, amount: Double): List<ExpenseEntity>
    @Upsert suspend fun upsertExpense(e: ExpenseEntity): Long
    @Delete suspend fun deleteExpense(e: ExpenseEntity)
}

@Dao
interface HabitDao {
    @Query("SELECT * FROM habits ORDER BY active DESC, domain, name") fun observe(): Flow<List<HabitEntity>>
    @Query("SELECT COUNT(*) FROM habits") suspend fun count(): Int
    @Upsert suspend fun upsert(h: HabitEntity): Long
    @Delete suspend fun delete(h: HabitEntity)
    @Query("SELECT * FROM habit_logs WHERE at >= :from ORDER BY at DESC") fun observeLogsSince(from: Long): Flow<List<HabitLogEntity>>
    @Upsert suspend fun upsertLog(l: HabitLogEntity): Long
}

/** Menu d'activités, prévu / vécu, kit de démarrage et démarreur. */
@Dao
interface ActivationDao {
    @Query("SELECT * FROM activities WHERE archived = 0 ORDER BY minutes, title") fun observeActivities(): Flow<List<ActivityEntity>>
    @Query("SELECT * FROM activities ORDER BY archived, minutes, title") fun observeAllActivities(): Flow<List<ActivityEntity>>
    @Query("SELECT * FROM activities WHERE archived = 0") suspend fun activities(): List<ActivityEntity>
    @Query("SELECT * FROM activities WHERE id = :id") suspend fun activity(id: Long): ActivityEntity?
    @Query("SELECT COUNT(*) FROM activities") suspend fun activityCount(): Int
    @Upsert suspend fun upsertActivity(a: ActivityEntity): Long
    @Delete suspend fun deleteActivity(a: ActivityEntity)

    @Query("SELECT * FROM experiences ORDER BY plannedAt DESC") fun observeExperiences(): Flow<List<ExperienceEntity>>
    @Query("SELECT * FROM experiences") suspend fun experiences(): List<ExperienceEntity>
    @Query("SELECT * FROM experiences WHERE status = 'PREVUE' ORDER BY dueAt") fun observePendingExperiences(): Flow<List<ExperienceEntity>>
    @Query("SELECT * FROM experiences WHERE status = 'PREVUE'") suspend fun pendingExperiences(): List<ExperienceEntity>
    @Query("SELECT * FROM experiences WHERE id = :id") suspend fun experience(id: Long): ExperienceEntity?
    @Query("SELECT * FROM experiences WHERE taskId = :taskId AND status = 'PREVUE' ORDER BY plannedAt DESC LIMIT 1") suspend fun pendingForTask(taskId: Long): ExperienceEntity?
    @Upsert suspend fun upsertExperience(e: ExperienceEntity): Long
    @Delete suspend fun deleteExperience(e: ExperienceEntity)

    @Query("SELECT * FROM task_launchers WHERE taskId = :taskId ORDER BY position, id") fun observeLaunchers(taskId: Long): Flow<List<TaskLauncherEntity>>
    @Query("SELECT * FROM task_launchers WHERE taskId = :taskId ORDER BY position, id") suspend fun launchers(taskId: Long): List<TaskLauncherEntity>
    @Query("SELECT DISTINCT taskId FROM task_launchers") fun observeTasksWithLaunchers(): Flow<List<Long>>
    @Upsert suspend fun upsertLauncher(l: TaskLauncherEntity): Long
    @Delete suspend fun deleteLauncher(l: TaskLauncherEntity)
    @Query("DELETE FROM task_launchers WHERE taskId = :taskId") suspend fun deleteLaunchersOf(taskId: Long)

    @Query("SELECT * FROM starter_logs ORDER BY at DESC") fun observeStarterLogs(): Flow<List<StarterLogEntity>>
    @Upsert suspend fun upsertStarterLog(l: StarterLogEntity): Long
    @Query("UPDATE starter_logs SET focusSessionId = :sessionId WHERE id = :id") suspend fun linkSession(id: Long, sessionId: Long)
}
