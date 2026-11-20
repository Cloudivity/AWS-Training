package com.neurocompass.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    // --- Profil -----------------------------------------------------------------------------
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observeProfile(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getProfile(): UserProfile?

    @Upsert
    suspend fun upsertProfile(profile: UserProfile)

    // --- Journées ---------------------------------------------------------------------------
    @Query("SELECT * FROM plan_day WHERE epochDay = :day")
    fun observePlanDay(day: Long): Flow<PlanDay?>

    @Query("SELECT * FROM plan_day WHERE epochDay = :day")
    suspend fun getPlanDay(day: Long): PlanDay?

    @Query("SELECT * FROM plan_day WHERE epochDay BETWEEN :from AND :to")
    suspend fun planDaysBetween(from: Long, to: Long): List<PlanDay>

    @Query("SELECT * FROM plan_day")
    suspend fun allPlanDays(): List<PlanDay>

    @Upsert
    suspend fun upsertPlanDay(day: PlanDay)

    // --- Check-in ---------------------------------------------------------------------------
    @Query("SELECT * FROM daily_checkin WHERE epochDay = :day")
    fun observeCheckIn(day: Long): Flow<DailyCheckIn?>

    @Query("SELECT * FROM daily_checkin WHERE epochDay = :day")
    suspend fun getCheckIn(day: Long): DailyCheckIn?

    @Query("SELECT * FROM daily_checkin WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay")
    fun observeCheckInsBetween(from: Long, to: Long): Flow<List<DailyCheckIn>>

    @Query("SELECT * FROM daily_checkin WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay")
    suspend fun checkInsBetween(from: Long, to: Long): List<DailyCheckIn>

    @Query("SELECT * FROM daily_checkin ORDER BY epochDay")
    suspend fun allCheckIns(): List<DailyCheckIn>

    @Upsert
    suspend fun upsertCheckIn(checkIn: DailyCheckIn)

    @Query("DELETE FROM daily_checkin")
    suspend fun deleteAllCheckIns()

    // --- Projets ----------------------------------------------------------------------------
    @Query("SELECT * FROM project ORDER BY status, importance DESC, createdAt")
    fun observeProjects(): Flow<List<Project>>

    @Query("SELECT * FROM project WHERE id = :id")
    fun observeProject(id: Long): Flow<Project?>

    @Query("SELECT * FROM project")
    suspend fun allProjects(): List<Project>

    @Insert
    suspend fun insertProject(project: Project): Long

    @Update
    suspend fun updateProject(project: Project)

    @Query("DELETE FROM project WHERE id = :id")
    suspend fun deleteProject(id: Long)

    // --- Tâches -----------------------------------------------------------------------------
    @Query("SELECT * FROM task ORDER BY createdAt")
    fun observeTasks(): Flow<List<Task>>

    @Query("SELECT * FROM task WHERE id = :id")
    fun observeTask(id: Long): Flow<Task?>

    @Query("SELECT * FROM task WHERE id = :id")
    suspend fun getTask(id: Long): Task?

    @Query("SELECT * FROM task")
    suspend fun allTasks(): List<Task>

    @Query("SELECT COUNT(*) FROM task WHERE priorityDay = :day AND status IN ('A_FAIRE','EN_COURS','REPORTEE')")
    suspend fun priorityCount(day: Long): Int

    @Insert
    suspend fun insertTask(task: Task): Long

    @Update
    suspend fun updateTask(task: Task)

    @Query("DELETE FROM task WHERE id = :id OR parentId = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM task WHERE projectId = :projectId")
    suspend fun deleteTasksOfProject(projectId: Long)

    // --- Habitudes --------------------------------------------------------------------------
    @Query("SELECT * FROM habit_definition ORDER BY evidence, name")
    fun observeHabitDefinitions(): Flow<List<HabitDefinition>>

    @Query("SELECT * FROM habit_definition WHERE id = :id")
    fun observeHabit(id: Long): Flow<HabitDefinition?>

    @Query("SELECT * FROM habit_definition")
    suspend fun allHabitDefinitions(): List<HabitDefinition>

    @Query("SELECT COUNT(*) FROM habit_definition")
    suspend fun habitCount(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHabits(habits: List<HabitDefinition>)

    @Query("SELECT * FROM habit_plan")
    fun observeHabitPlans(): Flow<List<HabitPlan>>

    @Query("SELECT * FROM habit_plan")
    suspend fun allHabitPlans(): List<HabitPlan>

    @Query("SELECT * FROM habit_plan WHERE habitId = :habitId")
    suspend fun getPlanForHabit(habitId: Long): HabitPlan?

    @Query("SELECT * FROM habit_plan WHERE habitId = :habitId")
    fun observePlanForHabit(habitId: Long): Flow<HabitPlan?>

    @Upsert
    suspend fun upsertHabitPlan(plan: HabitPlan)

    @Query("SELECT * FROM habit_log WHERE habitId = :habitId ORDER BY createdAt DESC")
    fun observeHabitLogs(habitId: Long): Flow<List<HabitLog>>

    @Query("SELECT * FROM habit_log WHERE epochDay BETWEEN :from AND :to")
    fun observeHabitLogsBetween(from: Long, to: Long): Flow<List<HabitLog>>

    @Query("SELECT * FROM habit_log WHERE epochDay BETWEEN :from AND :to")
    suspend fun habitLogsBetween(from: Long, to: Long): List<HabitLog>

    @Query("SELECT * FROM habit_log")
    suspend fun allHabitLogs(): List<HabitLog>

    @Insert
    suspend fun insertHabitLog(log: HabitLog): Long

    // --- Expériences d'activité -------------------------------------------------------------
    @Insert
    suspend fun insertExperience(e: ActivityExperience): Long

    @Update
    suspend fun updateExperience(e: ActivityExperience)

    @Query("SELECT * FROM activity_experience WHERE id = :id")
    suspend fun getExperience(id: Long): ActivityExperience?

    @Query("SELECT * FROM activity_experience WHERE epochDay BETWEEN :from AND :to ORDER BY createdAt DESC")
    fun observeExperiencesBetween(from: Long, to: Long): Flow<List<ActivityExperience>>

    @Query("SELECT * FROM activity_experience WHERE epochDay BETWEEN :from AND :to")
    suspend fun experiencesBetween(from: Long, to: Long): List<ActivityExperience>

    @Query("SELECT * FROM activity_experience")
    suspend fun allExperiences(): List<ActivityExperience>

    @Query("DELETE FROM activity_experience WHERE id = :id")
    suspend fun deleteExperience(id: Long)

    // --- Agenda -----------------------------------------------------------------------------
    @Query("SELECT * FROM plan_block WHERE epochDay = :day ORDER BY startMinutes")
    fun observeBlocks(day: Long): Flow<List<PlanBlock>>

    @Query("SELECT * FROM plan_block WHERE epochDay = :day ORDER BY startMinutes")
    suspend fun blocksForDay(day: Long): List<PlanBlock>

    @Query("SELECT * FROM plan_block")
    suspend fun allBlocks(): List<PlanBlock>

    @Query("SELECT * FROM plan_block WHERE id = :id")
    suspend fun getBlock(id: Long): PlanBlock?

    @Insert
    suspend fun insertBlocks(blocks: List<PlanBlock>)

    @Insert
    suspend fun insertBlock(block: PlanBlock): Long

    @Update
    suspend fun updateBlock(block: PlanBlock)

    @Delete
    suspend fun deleteBlock(block: PlanBlock)

    /** Supprime les blocs du gabarit non faits qui se terminent après [afterMinutes]. */
    @Query("DELETE FROM plan_block WHERE epochDay = :day AND fromTemplate = 1 AND done = 0 AND endMinutes > :afterMinutes")
    suspend fun deleteTemplateBlocks(day: Long, afterMinutes: Int)

    // --- Traçabilité ------------------------------------------------------------------------
    @Insert
    suspend fun insertAudit(audit: RecommendationAudit): Long

    @Query("SELECT * FROM recommendation_audit ORDER BY timestamp DESC LIMIT :limit")
    fun observeAudits(limit: Int): Flow<List<RecommendationAudit>>

    @Query("SELECT * FROM recommendation_audit WHERE epochDay = :day")
    fun observeAuditsForDay(day: Long): Flow<List<RecommendationAudit>>

    @Query("SELECT * FROM recommendation_audit WHERE epochDay BETWEEN :from AND :to")
    suspend fun auditsBetween(from: Long, to: Long): List<RecommendationAudit>

    @Query("SELECT * FROM recommendation_audit")
    suspend fun allAudits(): List<RecommendationAudit>

    @Query("DELETE FROM recommendation_audit WHERE timestamp < :before")
    suspend fun purgeAuditsBefore(before: Long)

    @Query("UPDATE recommendation_audit SET inputSummary = ''")
    suspend fun clearAuditInputs()

    // --- Consentements ----------------------------------------------------------------------
    @Insert
    suspend fun insertConsent(record: ConsentRecord)

    @Query("SELECT * FROM consent_record ORDER BY timestamp DESC")
    fun observeConsents(): Flow<List<ConsentRecord>>

    @Query("SELECT * FROM consent_record")
    suspend fun allConsents(): List<ConsentRecord>

    // --- Révisions --------------------------------------------------------------------------
    @Query("SELECT * FROM revision_card WHERE projectId = :projectId ORDER BY dueDay")
    fun observeCards(projectId: Long): Flow<List<RevisionCard>>

    @Query("SELECT COUNT(*) FROM revision_card WHERE dueDay <= :today")
    fun observeDueCardCount(today: Long): Flow<Int>

    @Query("SELECT * FROM revision_card WHERE projectId = :projectId AND dueDay <= :today ORDER BY dueDay")
    suspend fun dueCards(projectId: Long, today: Long): List<RevisionCard>

    @Query("SELECT projectId FROM revision_card WHERE dueDay <= :today GROUP BY projectId ORDER BY COUNT(*) DESC LIMIT 1")
    suspend fun projectWithMostDueCards(today: Long): Long?

    @Query("SELECT * FROM revision_card")
    suspend fun allCards(): List<RevisionCard>

    @Insert
    suspend fun insertCards(cards: List<RevisionCard>)

    @Update
    suspend fun updateCard(card: RevisionCard)

    @Delete
    suspend fun deleteCard(card: RevisionCard)

    @Query("DELETE FROM task WHERE status IN ('FAITE','ABANDONNEE')")
    suspend fun deleteClosedTasks()

    // --- Pomodoro ---------------------------------------------------------------------------
    @Query("SELECT * FROM pomodoro_state WHERE id = 1")
    fun observePomodoro(): Flow<PomodoroState?>

    @Query("SELECT * FROM pomodoro_state WHERE id = 1")
    suspend fun getPomodoro(): PomodoroState?

    @Upsert
    suspend fun upsertPomodoro(state: PomodoroState)

    @Insert
    suspend fun insertFocusSession(session: FocusSession): Long

    @Query("SELECT * FROM focus_session WHERE id = :id")
    suspend fun getFocusSession(id: Long): FocusSession?

    @Update
    suspend fun updateFocusSession(session: FocusSession)

    @Query("SELECT * FROM focus_session WHERE epochDay BETWEEN :from AND :to ORDER BY startedAt")
    fun observeFocusSessionsBetween(from: Long, to: Long): Flow<List<FocusSession>>

    @Query("SELECT * FROM focus_session WHERE epochDay BETWEEN :from AND :to")
    suspend fun focusSessionsBetween(from: Long, to: Long): List<FocusSession>

    @Query("SELECT * FROM focus_session")
    suspend fun allFocusSessions(): List<FocusSession>

    @Query(
        "SELECT taskId, COUNT(*) AS sessions, SUM(actualSeconds) AS seconds FROM focus_session " +
            "WHERE completed = 1 AND phase = 'FOCUS' AND taskId IS NOT NULL GROUP BY taskId",
    )
    fun observeTaskFocusStats(): Flow<List<TaskFocusStat>>

    @Query(
        "SELECT taskId, COUNT(*) AS sessions, SUM(actualSeconds) AS seconds FROM focus_session " +
            "WHERE completed = 1 AND phase = 'FOCUS' AND taskId IS NOT NULL GROUP BY taskId",
    )
    suspend fun taskFocusStats(): List<TaskFocusStat>

    // --- Vide-tête --------------------------------------------------------------------------
    @Insert
    suspend fun insertNotes(notes: List<BrainNote>): List<Long>

    @Update
    suspend fun updateNote(note: BrainNote)

    @Query("DELETE FROM brain_note WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("SELECT * FROM brain_note WHERE id = :id")
    suspend fun getNote(id: Long): BrainNote?

    @Query("SELECT * FROM brain_note ORDER BY createdAt DESC")
    fun observeNotes(): Flow<List<BrainNote>>

    @Query("SELECT * FROM brain_note")
    suspend fun allNotes(): List<BrainNote>

    @Query("UPDATE brain_note SET status = 'ARCHIVEE', processedAt = :now WHERE status = 'A_TRIER' AND createdAt < :before")
    suspend fun archiveNotesBefore(before: Long, now: Long): Int

    // --- Compléments -----------------------------------------------------------------------
    @Query("SELECT * FROM supplement ORDER BY name")
    fun observeSupplements(): Flow<List<Supplement>>

    @Query("SELECT * FROM supplement")
    suspend fun allSupplements(): List<Supplement>

    @Query("SELECT * FROM supplement WHERE id = :id")
    suspend fun getSupplement(id: Long): Supplement?

    @Insert
    suspend fun insertSupplement(s: Supplement): Long

    @Update
    suspend fun updateSupplement(s: Supplement)

    @Query("DELETE FROM supplement WHERE id = :id")
    suspend fun deleteSupplement(id: Long)

    @Query("DELETE FROM supplement_intake WHERE supplementId = :id")
    suspend fun deleteIntakesOf(id: Long)

    @Query("SELECT * FROM supplement_intake WHERE epochDay BETWEEN :from AND :to")
    fun observeIntakesBetween(from: Long, to: Long): Flow<List<SupplementIntake>>

    @Query("SELECT * FROM supplement_intake WHERE epochDay BETWEEN :from AND :to")
    suspend fun intakesBetween(from: Long, to: Long): List<SupplementIntake>

    @Query("SELECT * FROM supplement_intake")
    suspend fun allIntakes(): List<SupplementIntake>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIntake(intake: SupplementIntake)

    @Query("DELETE FROM supplement_intake WHERE supplementId = :supplementId AND epochDay = :day AND timeMinutes = :time")
    suspend fun deleteIntake(supplementId: Long, day: Long, time: Int)

    // --- Restauration d'une sauvegarde ------------------------------------------------------
    @Query("DELETE FROM supplement") suspend fun clearSupplements()
    @Query("DELETE FROM supplement_intake") suspend fun clearIntakes()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreSupplements(items: List<Supplement>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreIntakes(items: List<SupplementIntake>)

    @Query("DELETE FROM user_profile") suspend fun clearProfile()
    @Query("DELETE FROM daily_checkin") suspend fun clearCheckIns()
    @Query("DELETE FROM plan_day") suspend fun clearPlanDays()
    @Query("DELETE FROM project") suspend fun clearProjects()
    @Query("DELETE FROM task") suspend fun clearTasks()
    @Query("DELETE FROM habit_definition") suspend fun clearHabitDefinitions()
    @Query("DELETE FROM habit_plan") suspend fun clearHabitPlans()
    @Query("DELETE FROM habit_log") suspend fun clearHabitLogs()
    @Query("DELETE FROM activity_experience") suspend fun clearExperiences()
    @Query("DELETE FROM plan_block") suspend fun clearBlocks()
    @Query("DELETE FROM recommendation_audit") suspend fun clearAudits()
    @Query("DELETE FROM consent_record") suspend fun clearConsents()
    @Query("DELETE FROM revision_card") suspend fun clearCards()
    @Query("DELETE FROM weekly_reflection") suspend fun clearReflections()
    @Query("DELETE FROM pomodoro_state") suspend fun clearPomodoro()
    @Query("DELETE FROM focus_session") suspend fun clearFocusSessions()
    @Query("DELETE FROM brain_note") suspend fun clearNotes()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreCheckIns(items: List<DailyCheckIn>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restorePlanDays(items: List<PlanDay>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreProjects(items: List<Project>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreTasks(items: List<Task>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHabitDefinitions(items: List<HabitDefinition>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHabitPlans(items: List<HabitPlan>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHabitLogs(items: List<HabitLog>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreExperiences(items: List<ActivityExperience>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreBlocks(items: List<PlanBlock>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreAudits(items: List<RecommendationAudit>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreConsents(items: List<ConsentRecord>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreCards(items: List<RevisionCard>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreReflections(items: List<WeeklyReflection>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreFocusSessions(items: List<FocusSession>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreNotes(items: List<BrainNote>)

    // --- Bilan ------------------------------------------------------------------------------
    @Query("SELECT * FROM weekly_reflection WHERE weekStartDay = :week")
    suspend fun getReflection(week: Long): WeeklyReflection?

    @Query("SELECT * FROM weekly_reflection")
    suspend fun allReflections(): List<WeeklyReflection>

    @Upsert
    suspend fun upsertReflection(r: WeeklyReflection)
}
