package com.neurocompass.app.data

import com.neurocompass.app.BuildConfig
import androidx.room.withTransaction
import com.neurocompass.app.core.ActivityCategory
import com.neurocompass.app.core.BackupCrypto
import com.neurocompass.app.core.BrainDump
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.SafetyDetector
import com.neurocompass.app.core.Sphere
import com.neurocompass.app.core.AdaptiveEngine
import com.neurocompass.app.core.Cadence
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.core.DataSnapshot
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayPlanner
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.Exporter
import com.neurocompass.app.core.HabitOutcome
import com.neurocompass.app.core.HabitPlanStatus
import com.neurocompass.app.core.RecResponse
import com.neurocompass.app.core.SpacedRepetition
import com.neurocompass.app.core.TaskQueries
import com.neurocompass.app.core.TaskStatus
import com.neurocompass.app.core.WeeklyReport
import com.neurocompass.app.core.WeeklyReportBuilder
import com.neurocompass.app.core.BlockKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Horloge injectable (tests). */
open class AppClock {
    open fun today(): Long = LocalDate.now().toEpochDay()
    open fun nowMinutes(): Int = LocalTime.now().let { it.hour * 60 + it.minute }
    open fun nowMillis(): Long = System.currentTimeMillis()
}

/** Accès aux rappels système (implémenté avec WorkManager). */
interface ReminderGateway {
    fun scheduleEssential(block: PlanBlock)
    fun cancelEssential(blockId: Long)
    fun rescheduleDaily(profile: UserProfile)
    fun cancelAll()
}

sealed interface ScheduleResult {
    data class Scheduled(val start: Int, val end: Int) : ScheduleResult
    data object NoSlot : ScheduleResult
}

class Repository(
    private val db: AppDatabase,
    private val reminders: ReminderGateway,
    pomodoroAlarms: PomodoroAlarmGateway,
    supplementAlarms: SupplementAlarmGateway,
    val clock: AppClock = AppClock(),
) {
    private val dao = db.dao()

    /** Minuteur Pomodoro (durées réglables, état persistant). */
    val pomodoro = PomodoroController(dao, clock, pomodoroAlarms)

    /** Compléments alimentaires : rappels et confirmations de prise (aucun conseil). */
    val supplements = SupplementController(dao, clock, supplementAlarms)

    /** Sérialise la génération des blocs d'agenda (évite les doublons). */
    private val blocksMutex = Mutex()

    fun today(): Long = clock.today()

    // --- Initialisation -----------------------------------------------------------------------

    suspend fun ensureSeeded() {
        if (dao.habitCount() == 0) dao.insertHabits(Seed.habits)
        if (dao.getProfile() == null) {
            dao.upsertProfile(UserProfile(lastRolloverDay = today()))
            val now = clock.nowMillis()
            Seed.projects(now).forEach { seed ->
                val projectId = dao.insertProject(seed.project)
                seed.tasks.forEach { dao.insertTask(it.copy(projectId = projectId)) }
                dao.insertCards(seed.cards.map { (q, a) -> RevisionCard(projectId = projectId, question = q, answer = a, dueDay = today()) })
            }
        }
    }

    /**
     * Passage à un nouveau jour : comptage des propositions d'habitudes restées sans réponse
     * (uniquement pour proposer d'alléger, RA-04), purge de la traçabilité selon la rétention,
     * fin des sessions de concentration expirées. Une journée sans saisie n'est jamais une rechute.
     */
    private val rolloverMutex = Mutex()

    suspend fun dailyRollover() = rolloverMutex.withLock { rolloverLocked() }

    private suspend fun rolloverLocked() {
        val p = dao.getProfile() ?: return
        val today = today()
        val last = p.lastRolloverDay
        if (last != null && last < today) {
            val plans = dao.allHabitPlans().filter { it.status == HabitPlanStatus.ACTIVE }
            val from = maxOf(last, today - 7)
            val logs = dao.habitLogsBetween(from, today - 1)
            for (plan in plans) {
                val startDay = Instant.ofEpochMilli(plan.startedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
                var ignored = plan.ignoredInARow
                for (d in from until today) {
                    if (d < startDay || !isScheduled(plan, d)) continue
                    if (logs.any { it.habitId == plan.habitId && it.epochDay == d }) ignored = 0 else ignored++
                }
                if (ignored != plan.ignoredInARow) dao.upsertHabitPlan(plan.copy(ignoredInARow = ignored))
            }
        }
        val retentionLimit = clock.nowMillis() - p.auditRetentionDays * 86_400_000L
        dao.purgeAuditsBefore(retentionLimit)
        // Vide-tête : les pensées non triées depuis 30 jours passent en archives, sans être supprimées.
        dao.archiveNotesBefore(clock.nowMillis() - BrainDump.ARCHIVE_AFTER_DAYS * 86_400_000L, clock.nowMillis())
        val focus = p.focusUntil?.takeIf { it > clock.nowMillis() }
        if (last != today || focus != p.focusUntil) {
            dao.upsertProfile(p.copy(lastRolloverDay = today, focusUntil = focus))
        }
    }

    // --- Profil et consentements -----------------------------------------------------------

    val profile: Flow<UserProfile?> = dao.observeProfile()

    suspend fun profileNow(): UserProfile = dao.getProfile() ?: UserProfile()

    suspend fun updateProfile(transform: (UserProfile) -> UserProfile) {
        val before = profileNow()
        val after = transform(before)
        dao.upsertProfile(after)
        if (before.notificationsEnabled != after.notificationsEnabled ||
            before.checkInReminderMinutes != after.checkInReminderMinutes
        ) {
            reminders.rescheduleDaily(after)
        }
    }

    suspend fun completeOnboarding(profile: UserProfile) {
        dao.upsertProfile(profile.copy(onboardingDone = true))
        val now = clock.nowMillis()
        dao.insertConsent(ConsentRecord(type = ConsentType.BIEN_ETRE, purpose = ConsentType.BIEN_ETRE.purpose, granted = profile.wellbeingConsent, timestamp = now))
        dao.insertConsent(ConsentRecord(type = ConsentType.TRACABILITE_DETAILLEE, purpose = ConsentType.TRACABILITE_DETAILLEE.purpose, granted = profile.detailedAuditConsent, timestamp = now))
        dao.insertConsent(ConsentRecord(type = ConsentType.NOTIFICATIONS, purpose = ConsentType.NOTIFICATIONS.purpose, granted = profile.notificationsEnabled, timestamp = now))
        reminders.rescheduleDaily(profile)
    }

    suspend fun setConsent(type: ConsentType, granted: Boolean) {
        updateProfile { p ->
            when (type) {
                ConsentType.BIEN_ETRE -> p.copy(wellbeingConsent = granted)
                ConsentType.TRACABILITE_DETAILLEE -> p.copy(detailedAuditConsent = granted)
                ConsentType.NOTIFICATIONS -> p.copy(notificationsEnabled = granted)
                ConsentType.IA -> p.copy(aiEnabled = granted)
                ConsentType.VOIX_EN_LIGNE -> p.copy(voiceOnlineAllowed = granted)
            }
        }
        if (type == ConsentType.TRACABILITE_DETAILLEE && !granted) dao.clearAuditInputs()
        dao.insertConsent(ConsentRecord(type = type, purpose = type.purpose, granted = granted, timestamp = clock.nowMillis()))
    }

    fun consents(): Flow<List<ConsentRecord>> = dao.observeConsents()

    /** Le mode pause ne demande aucune justification et suspend les rappels non essentiels. */
    suspend fun setPause(active: Boolean) {
        updateProfile { it.copy(pauseActive = active, pauseSince = if (active) clock.nowMillis() else null) }
        val day = today()
        val pd = dao.getPlanDay(day)
        if (pd?.blocksGenerated == true) regenerateBlocks(day)
    }

    suspend fun setDistress(active: Boolean) {
        updateProfile { it.copy(distressActive = active) }
        if (!active) {
            dao.getCheckIn(today())?.takeIf { it.distress }?.let { dao.upsertCheckIn(it.copy(distress = false)) }
        }
    }

    suspend fun startFocus(minutes: Int) =
        updateProfile { it.copy(focusUntil = clock.nowMillis() + minutes * 60_000L) }

    suspend fun stopFocus() = updateProfile { it.copy(focusUntil = null) }

    // --- Journée -----------------------------------------------------------------------------

    fun planDay(day: Long): Flow<PlanDay?> = dao.observePlanDay(day)

    suspend fun ensurePlanDay(day: Long): PlanDay {
        dao.getPlanDay(day)?.let { return it }
        val p = profileNow()
        val type = DayPlanner.dayTypeFor(
            LocalDate.ofEpochDay(day),
            DayPlanner.parseDays(p.teleworkDays),
            DayPlanner.parseDays(p.officeDays),
        )
        return PlanDay(epochDay = day, dayType = type).also { dao.upsertPlanDay(it) }
    }

    suspend fun setDayType(day: Long, type: DayType) {
        val pd = ensurePlanDay(day)
        dao.upsertPlanDay(pd.copy(dayType = type))
        if (pd.blocksGenerated) regenerateBlocks(day)
    }

    suspend fun setManualMode(day: Long, mode: DayMode?) {
        val pd = ensurePlanDay(day)
        dao.upsertPlanDay(pd.copy(manualMode = mode))
        if (pd.blocksGenerated) regenerateBlocks(day)
    }

    /** Enregistre le mode suggéré (traçabilité) ; replanifie l'agenda si le mode effectif change. */
    suspend fun recordSuggestedMode(day: Long, decision: AdaptiveEngine.Decision) {
        val pd = ensurePlanDay(day)
        if (pd.lastSuggestedMode == decision.suggestedMode && pd.engineVersion == decision.engineVersion) return
        dao.upsertPlanDay(pd.copy(lastSuggestedMode = decision.suggestedMode, engineVersion = decision.engineVersion))
        audit(day, decision, null, null)
        if (pd.blocksGenerated && pd.manualMode == null && pd.lastSuggestedMode != decision.suggestedMode) regenerateBlocks(day)
    }

    suspend fun dismissBrainDumpPrompt(day: Long) {
        val pd = ensurePlanDay(day)
        dao.upsertPlanDay(pd.copy(brainDumpPromptDismissed = true))
    }

    suspend fun markRitualDone(day: Long, morning: Boolean) {
        val pd = ensurePlanDay(day)
        dao.upsertPlanDay(if (morning) pd.copy(morningRitualDone = true) else pd.copy(eveningRitualDone = true))
    }

    fun checkIn(day: Long): Flow<DailyCheckIn?> = dao.observeCheckIn(day)

    fun checkInsBetween(from: Long, to: Long): Flow<List<DailyCheckIn>> = dao.observeCheckInsBetween(from, to)

    suspend fun saveCheckIn(c: DailyCheckIn) {
        dao.upsertCheckIn(c.copy(createdAt = clock.nowMillis()))
        val pd = ensurePlanDay(c.epochDay)
        if (pd.checkInSkipped) dao.upsertPlanDay(pd.copy(checkInSkipped = false))
        if (c.distress) setDistress(true)
    }

    suspend fun skipCheckIn(day: Long) {
        val pd = ensurePlanDay(day)
        dao.upsertPlanDay(pd.copy(checkInSkipped = true))
    }

    // --- Tâches ------------------------------------------------------------------------------

    fun tasks(): Flow<List<Task>> = dao.observeTasks()
    fun task(id: Long): Flow<Task?> = dao.observeTask(id)
    suspend fun getTask(id: Long): Task? = dao.getTask(id)

    suspend fun saveTask(task: Task): Long =
        if (task.id == 0L) dao.insertTask(task.copy(createdAt = clock.nowMillis())) else {
            dao.updateTask(task); task.id
        }

    suspend fun deleteTask(id: Long) = dao.deleteTask(id)

    suspend fun startTask(id: Long) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(status = TaskStatus.EN_COURS, startedAt = t.startedAt ?: clock.nowMillis()))
    }

    /** Termine une tâche ; si elle est récurrente, crée l'occurrence suivante. Retourne sa date. */
    suspend fun completeTask(id: Long): Long? {
        val t = dao.getTask(id) ?: return null
        if (t.status == TaskStatus.FAITE) return null
        val now = clock.nowMillis()
        dao.updateTask(t.copy(status = TaskStatus.FAITE, completedAt = now, startedAt = t.startedAt ?: now))
        val next = TaskQueries.nextInstance(t, today(), now) ?: return null
        dao.insertTask(next)
        return next.plannedDay
    }

    /** Ajout rapide (capture en une ligne). */
    suspend fun quickAddTask(title: String, plannedDay: Long?, projectId: Long? = null): Long {
        val project = projectId?.let { id -> dao.allProjects().firstOrNull { it.id == id } }
        return dao.insertTask(
            Task(
                title = title.trim().take(120),
                plannedDay = plannedDay,
                projectId = projectId,
                isProfessional = project?.domain == com.neurocompass.app.core.ProjectDomain.PROFESSIONNEL,
                durationMinutes = 25,
                createdAt = clock.nowMillis(),
            ),
        )
    }

    /** Change la date prévue sans compter de report ni de pénalité. */
    suspend fun setPlannedDay(id: Long, day: Long?) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(plannedDay = day, status = if (t.status == TaskStatus.REPORTEE) TaskStatus.A_FAIRE else t.status))
    }

    suspend fun clearClosedTasks() = dao.deleteClosedTasks()

    fun taskFocusStats(): Flow<Map<Long, TaskFocusStat>> = dao.observeTaskFocusStats().map { list -> list.associateBy { it.taskId } }

    fun focusSessionsBetween(from: Long, to: Long): Flow<List<FocusSession>> = dao.observeFocusSessionsBetween(from, to)

    suspend fun reopenTask(id: Long) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(status = TaskStatus.A_FAIRE, completedAt = null))
    }

    /** US-05 : reporter sans message culpabilisant. */
    suspend fun postponeTask(id: Long, toDay: Long = today() + 1) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(
            t.copy(
                status = TaskStatus.REPORTEE,
                plannedDay = toDay,
                postponeCount = t.postponeCount + 1,
                priorityDay = if (t.priorityDay == today()) null else t.priorityDay,
            ),
        )
    }

    suspend fun dropTask(id: Long) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(status = TaskStatus.ABANDONNEE, priorityDay = null))
    }

    /** Trois priorités maximum par jour. Retourne false si la limite est atteinte. */
    suspend fun togglePriority(id: Long, day: Long = today()): Boolean {
        val t = dao.getTask(id) ?: return false
        if (t.priorityDay == day) {
            dao.updateTask(t.copy(priorityDay = null))
            return true
        }
        if (dao.priorityCount(day) >= 3) return false
        dao.updateTask(t.copy(priorityDay = day, plannedDay = if ((t.plannedDay ?: 0) > day) day else t.plannedDay))
        return true
    }

    suspend fun saveResumeNote(id: Long, note: String) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(resumeNote = note))
    }

    suspend fun setFirstStep(id: Long, step: String) {
        val t = dao.getTask(id) ?: return
        dao.updateTask(t.copy(firstStep = step))
    }

    suspend fun addSubtasks(parentId: Long, titles: List<String>) {
        val parent = dao.getTask(parentId) ?: return
        titles.filter { it.isNotBlank() }.forEachIndexed { i, title ->
            dao.insertTask(
                Task(
                    projectId = parent.projectId,
                    parentId = parentId,
                    title = title.trim(),
                    durationMinutes = 10,
                    isProfessional = parent.isProfessional,
                    isEssential = parent.isEssential,
                    plannedDay = parent.plannedDay,
                    createdAt = clock.nowMillis() + i,
                ),
            )
        }
    }

    /** Décision du moteur pour l'instant présent (utilisée par les rituels et le coach). */
    suspend fun currentDecision(): AdaptiveEngine.Decision {
        val day = today()
        val profile = profileNow()
        val planDay = ensurePlanDay(day)
        return AdaptiveEngine.decide(
            AdaptiveEngine.Input(
                today = day,
                nowMinutes = clock.nowMinutes(),
                dayType = planDay.dayType,
                checkIn = if (profile.wellbeingConsent) dao.getCheckIn(day) else null,
                manualMode = planDay.manualMode,
                pauseActive = profile.pauseActive,
                distressActive = profile.distressActive,
                bedtimeMinutes = profile.bedtimeMinutes,
                tasks = dao.allTasks(),
                habits = habitCandidates(day).first(),
                dismissedKeys = dismissedKeys(day).first(),
            ),
        )
    }

    // --- Vide-tête -------------------------------------------------------------------------------

    fun notes(): Flow<List<BrainNote>> = dao.observeNotes()

    data class CaptureResult(val count: Int, val mayIndicateDistress: Boolean)

    /** Dépose une ou plusieurs pensées (une par ligne). */
    suspend fun captureNotes(text: String, sphere: Sphere?): CaptureResult {
        val lines = BrainDump.splitLines(text)
        if (lines.isEmpty()) return CaptureResult(0, false)
        val now = clock.nowMillis()
        dao.insertNotes(lines.mapIndexed { i, l -> BrainNote(text = l, sphere = sphere, createdAt = now + i) })
        return CaptureResult(lines.size, SafetyDetector.isDistress(text))
    }

    suspend fun setNoteStatus(id: Long, status: NoteStatus) {
        val n = dao.getNote(id) ?: return
        dao.updateNote(n.copy(status = status, processedAt = if (status == NoteStatus.A_TRIER) null else clock.nowMillis()))
    }

    suspend fun editNote(id: Long, text: String, sphere: Sphere?) {
        val n = dao.getNote(id) ?: return
        dao.updateNote(n.copy(text = text.trim().take(500), sphere = sphere))
    }

    suspend fun deleteNote(id: Long) = dao.deleteNote(id)

    /** Transforme une pensée en une ou plusieurs tâches ; la pensée est conservée comme « transformée ». */
    suspend fun noteToTasks(noteId: Long, tasks: List<Task>): List<Long> {
        val note = dao.getNote(noteId) ?: return emptyList()
        val now = clock.nowMillis()
        val ids = tasks.filter { it.title.isNotBlank() }.mapIndexed { i, t ->
            dao.insertTask(t.copy(id = 0, title = t.title.trim().take(120), createdAt = now + i))
        }
        if (ids.isNotEmpty()) {
            dao.updateNote(note.copy(status = NoteStatus.TRANSFORMEE, processedAt = now, taskIds = ids.joinToString(",")))
        }
        return ids
    }

    // --- Projets -----------------------------------------------------------------------------

    fun projects(): Flow<List<Project>> = dao.observeProjects()
    fun project(id: Long): Flow<Project?> = dao.observeProject(id)

    suspend fun saveProject(p: Project): Long =
        if (p.id == 0L) dao.insertProject(p.copy(createdAt = clock.nowMillis())) else {
            dao.updateProject(p); p.id
        }

    suspend fun deleteProject(id: Long) {
        dao.deleteTasksOfProject(id)
        dao.allCards().filter { it.projectId == id }.forEach { dao.deleteCard(it) }
        dao.deleteProject(id)
    }

    // --- Habitudes ---------------------------------------------------------------------------

    fun habitDefinitions(): Flow<List<HabitDefinition>> = dao.observeHabitDefinitions()
    fun habit(id: Long): Flow<HabitDefinition?> = dao.observeHabit(id)
    fun habitPlans(): Flow<List<HabitPlan>> = dao.observeHabitPlans()
    fun planForHabit(id: Long): Flow<HabitPlan?> = dao.observePlanForHabit(id)
    fun habitLogs(id: Long): Flow<List<HabitLog>> = dao.observeHabitLogs(id)
    fun habitLogsBetween(from: Long, to: Long): Flow<List<HabitLog>> = dao.observeHabitLogsBetween(from, to)

    fun habitCandidates(day: Long): Flow<List<AdaptiveEngine.HabitCandidate>> = combine(
        dao.observeHabitDefinitions(),
        dao.observeHabitPlans(),
        dao.observeHabitLogsBetween(day, day),
    ) { defs, plans, logs ->
        val byId = defs.associateBy { it.id }
        plans.filter { it.status == HabitPlanStatus.ACTIVE && isScheduled(it, day) }
            .mapNotNull { plan ->
                byId[plan.habitId]?.let { def ->
                    AdaptiveEngine.HabitCandidate(def, plan, logs.any { it.habitId == plan.habitId })
                }
            }
    }

    private fun isScheduled(plan: HabitPlan, day: Long): Boolean {
        val dow = LocalDate.ofEpochDay(day).dayOfWeek
        return when (plan.cadence) {
            Cadence.QUOTIDIENNE -> true
            Cadence.JOURS_OUVRES -> dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY
            Cadence.HEBDOMADAIRE ->
                Instant.ofEpochMilli(plan.startedAt).atZone(ZoneId.systemDefault()).dayOfWeek == dow
            Cadence.LIBRE -> false
        }
    }

    suspend fun adoptHabit(habitId: Long, trigger: String, cadence: Cadence, minutes: Int) {
        val now = clock.nowMillis()
        val existing = dao.getPlanForHabit(habitId)
        dao.upsertHabitPlan(
            (existing ?: HabitPlan(habitId = habitId, status = HabitPlanStatus.ACTIVE, startedAt = now)).copy(
                status = HabitPlanStatus.ACTIVE,
                trigger = trigger,
                cadence = cadence,
                targetMinutes = minutes,
                version = (existing?.version ?: 0) + 1,
                ignoredInARow = 0,
                startedAt = if (existing?.status == HabitPlanStatus.ACTIVE) existing.startedAt else now,
                updatedAt = now,
            ),
        )
    }

    /** Refuser, mettre en pause ou arrêter une habitude, sans pénalité (EF-01). */
    suspend fun setHabitStatus(habitId: Long, status: HabitPlanStatus) {
        val now = clock.nowMillis()
        val existing = dao.getPlanForHabit(habitId)
            ?: HabitPlan(habitId = habitId, status = status, startedAt = now)
        dao.upsertHabitPlan(existing.copy(status = status, ignoredInARow = 0, updatedAt = now))
    }

    suspend fun logHabit(habitId: Long, outcome: HabitOutcome, minutes: Int?, usefulness: Int?, effort: Int?, note: String = "") {
        dao.insertHabitLog(
            HabitLog(
                habitId = habitId,
                epochDay = today(),
                outcome = outcome,
                minutes = minutes,
                usefulness = usefulness,
                effort = effort,
                note = note,
                createdAt = clock.nowMillis(),
            ),
        )
        dao.getPlanForHabit(habitId)?.let { dao.upsertHabitPlan(it.copy(ignoredInARow = 0)) }
    }

    /** RA-04 : réduire la fréquence d'une habitude ignorée. */
    suspend fun reduceHabitFrequency(habitId: Long) {
        val plan = dao.getPlanForHabit(habitId) ?: return
        val cadence = when (plan.cadence) {
            Cadence.QUOTIDIENNE -> Cadence.JOURS_OUVRES
            Cadence.JOURS_OUVRES -> Cadence.HEBDOMADAIRE
            else -> Cadence.LIBRE
        }
        dao.upsertHabitPlan(plan.copy(cadence = cadence, ignoredInARow = 0, updatedAt = clock.nowMillis(), version = plan.version + 1))
    }

    suspend fun keepHabit(habitId: Long) {
        val plan = dao.getPlanForHabit(habitId) ?: return
        dao.upsertHabitPlan(plan.copy(ignoredInARow = 0))
    }

    suspend fun addCustomHabit(def: HabitDefinition) = dao.insertHabits(listOf(def.copy(builtIn = false)))

    // --- Expériences --------------------------------------------------------------------------

    suspend fun startExperience(
        label: String,
        category: ActivityCategory,
        taskId: Long?,
        habitId: Long? = null,
        anticipatedPleasure: Int? = null,
        expectedEffort: Int? = null,
        relevance: Int? = null,
    ): Long = dao.insertExperience(
        ActivityExperience(
            epochDay = today(),
            label = label,
            category = category,
            taskId = taskId,
            habitId = habitId,
            anticipatedPleasure = anticipatedPleasure,
            expectedEffort = expectedEffort,
            relevance = relevance,
            createdAt = clock.nowMillis(),
        ),
    )

    suspend fun finishExperience(id: Long, stoppedEarly: Boolean, actualEffort: Int?, actualPleasure: Int?, meaning: Int?) {
        val e = dao.getExperience(id) ?: return
        dao.updateExperience(e.copy(stoppedEarly = stoppedEarly, actualEffort = actualEffort, actualPleasure = actualPleasure, meaning = meaning))
    }

    suspend fun logMoment(label: String, category: ActivityCategory, meaning: Int?, pleasure: Int?) {
        dao.insertExperience(
            ActivityExperience(
                epochDay = today(),
                label = label,
                category = category,
                meaning = meaning,
                actualPleasure = pleasure,
                createdAt = clock.nowMillis(),
            ),
        )
    }

    suspend fun deleteExperience(id: Long) = dao.deleteExperience(id)

    fun experiencesBetween(from: Long, to: Long): Flow<List<ActivityExperience>> = dao.observeExperiencesBetween(from, to)

    // --- Agenda -------------------------------------------------------------------------------

    fun blocks(day: Long): Flow<List<PlanBlock>> = dao.observeBlocks(day)

    suspend fun plannerConfig(): DayPlanner.Config = profileNow().let {
        DayPlanner.Config(it.wakeMinutes, it.bedtimeMinutes, it.bedtimeLatestMinutes, it.commuteMinutes)
    }

    private suspend fun effectiveMode(pd: PlanDay): DayMode {
        val p = profileNow()
        return when {
            p.pauseActive || p.distressActive -> DayMode.PAUSE
            else -> pd.manualMode ?: pd.lastSuggestedMode ?: DayMode.PROGRESSION_DOUCE
        }
    }

    suspend fun ensureBlocks(day: Long) = blocksMutex.withLock {
        val pd = ensurePlanDay(day)
        if (pd.blocksGenerated) return@withLock
        val specs = DayPlanner.build(pd.dayType, effectiveMode(pd), plannerConfig())
        dao.insertBlocks(specs.map { it.toBlock(day) })
        dao.upsertPlanDay(pd.copy(blocksGenerated = true))
    }

    /** Replanification sans sanction : on reconstruit le reste de la journée selon le mode. */
    suspend fun regenerateBlocks(day: Long) = blocksMutex.withLock {
        val pd = ensurePlanDay(day)
        // Aujourd'hui, la partie déjà passée de la journée reste visible telle quelle :
        // seule la suite est reconstruite. Les autres jours sont entièrement replanifiés.
        val after = if (day == today()) clock.nowMinutes() else -1
        dao.deleteTemplateBlocks(day, after)
        val kept = dao.blocksForDay(day)
        val specs = DayPlanner.build(pd.dayType, effectiveMode(pd), plannerConfig())
            .filter { s -> s.end > after }
            .filter { s -> kept.none { it.fromTemplate && it.kind == s.kind && it.startMinutes == s.start } }
        dao.insertBlocks(specs.map { it.toBlock(day) })
        dao.upsertPlanDay(pd.copy(blocksGenerated = true))
    }

    suspend fun postponeBlock(id: Long, minutes: Int): DayPlanner.MoveResult {
        val b = dao.getBlock(id) ?: return DayPlanner.MoveResult.NotMovable("Bloc introuvable.")
        val result = DayPlanner.postpone(b.startMinutes, b.endMinutes, minutes, b.kind, plannerConfig())
        if (result is DayPlanner.MoveResult.Moved) {
            val moved = b.copy(startMinutes = result.start, endMinutes = result.end, fromTemplate = false)
            dao.updateBlock(moved)
            if (moved.isEssential) reminders.scheduleEssential(moved)
        }
        return result
    }

    suspend fun moveBlockToTomorrow(id: Long) {
        val b = dao.getBlock(id) ?: return
        ensurePlanDay(b.epochDay + 1)
        val moved = b.copy(epochDay = b.epochDay + 1, fromTemplate = false, done = false)
        dao.updateBlock(moved)
        b.taskId?.let { taskId ->
            dao.getTask(taskId)?.let { dao.updateTask(it.copy(plannedDay = b.epochDay + 1)) }
        }
        if (moved.isEssential) reminders.scheduleEssential(moved)
    }

    suspend fun toggleBlockDone(id: Long) {
        val b = dao.getBlock(id) ?: return
        dao.updateBlock(b.copy(done = !b.done))
    }

    suspend fun deleteBlock(id: Long) {
        val b = dao.getBlock(id) ?: return
        dao.deleteBlock(b)
        reminders.cancelEssential(id)
    }

    suspend fun addAppointment(day: Long, title: String, start: Int, end: Int, essential: Boolean) {
        ensurePlanDay(day)
        val block = PlanBlock(
            epochDay = day,
            startMinutes = start,
            endMinutes = maxOf(end, start + 5),
            title = title.ifBlank { "Rendez-vous" },
            intention = if (essential) "Rendez-vous essentiel" else "Rendez-vous",
            kind = BlockKind.RENDEZ_VOUS,
            isEssential = essential,
            fromTemplate = false,
        )
        val id = dao.insertBlock(block)
        if (essential) reminders.scheduleEssential(block.copy(id = id))
    }

    /** Planifie un bloc pour une tâche, jamais après l'heure du coucher (RA-03). */
    suspend fun scheduleTaskBlock(day: Long, taskId: Long, minutes: Int): ScheduleResult {
        val task = dao.getTask(taskId) ?: return ScheduleResult.NoSlot
        ensureBlocks(day)
        val cfg = plannerConfig()
        val busy = dao.blocksForDay(day).map {
            DayPlanner.BlockSpec(it.startMinutes, it.endMinutes, it.title, it.intention, it.kind, it.isProtected, it.isEssential, it.optional)
        }
        val earliest = if (day == today()) clock.nowMinutes() + 5 else cfg.wakeMinutes
        val start = DayPlanner.findSlot(busy, minutes, earliest, cfg) ?: return ScheduleResult.NoSlot
        dao.insertBlock(
            PlanBlock(
                epochDay = day,
                startMinutes = start,
                endMinutes = start + minutes,
                title = task.title,
                intention = "Tâche planifiée",
                kind = BlockKind.TACHE,
                taskId = taskId,
                isEssential = task.isEssential,
                fromTemplate = false,
            ),
        )
        dao.updateTask(task.copy(plannedDay = day))
        return ScheduleResult.Scheduled(start, start + minutes)
    }

    // --- Traçabilité ------------------------------------------------------------------------------

    suspend fun audit(
        day: Long,
        decision: AdaptiveEngine.Decision,
        suggestion: AdaptiveEngine.Suggestion?,
        response: RecResponse?,
        feedback: String = "",
    ): Long {
        val p = profileNow()
        return dao.insertAudit(
            RecommendationAudit(
                timestamp = clock.nowMillis(),
                epochDay = day,
                engineVersion = decision.engineVersion,
                ruleIds = (suggestion?.let { listOf(it.ruleId) } ?: decision.firedRules).joinToString(", "),
                inputSummary = if (p.detailedAuditConsent) decision.inputSummary else "",
                recommendation = suggestion?.title ?: "Mode ${decision.mode.label}",
                reason = suggestion?.reason ?: decision.modeReasons.joinToString(" "),
                targetKey = suggestion?.key ?: "mode",
                response = response,
                feedback = feedback,
            ),
        )
    }

    fun audits(limit: Int = 200): Flow<List<RecommendationAudit>> = dao.observeAudits(limit)

    fun dismissedKeys(day: Long): Flow<Set<String>> = dao.observeAuditsForDay(day).map { list ->
        list.filter { it.response == RecResponse.REFUSEE || it.response == RecResponse.REPORTEE }
            .map { it.targetKey }
            .toSet()
    }

    // --- Révisions ------------------------------------------------------------------------------

    fun cards(projectId: Long): Flow<List<RevisionCard>> = dao.observeCards(projectId)
    fun dueCardCount(): Flow<Int> = dao.observeDueCardCount(today())
    suspend fun dueCards(projectId: Long): List<RevisionCard> = dao.dueCards(projectId, today())
    suspend fun projectWithMostDueCards(): Long? = dao.projectWithMostDueCards(today())

    suspend fun reviewCard(card: RevisionCard, success: Boolean) =
        dao.updateCard(SpacedRepetition.review(card, success, today(), clock.nowMillis()))

    suspend fun addCard(projectId: Long, question: String, answer: String) =
        dao.insertCards(listOf(RevisionCard(projectId = projectId, question = question.trim(), answer = answer.trim(), dueDay = today())))

    suspend fun deleteCard(card: RevisionCard) = dao.deleteCard(card)

    // --- Bilan ----------------------------------------------------------------------------------

    suspend fun weeklyReport(weekStart: LocalDate): WeeklyReport {
        val from = weekStart.toEpochDay()
        val to = from + 6
        return WeeklyReportBuilder.build(
            weekStart = weekStart,
            checkIns = dao.checkInsBetween(from, to),
            planDays = dao.planDaysBetween(from, to),
            tasks = dao.allTasks(),
            experiences = dao.experiencesBetween(from, to),
            habitLogs = dao.habitLogsBetween(from, to),
            habits = dao.allHabitDefinitions(),
            audits = dao.auditsBetween(from, to),
            cards = dao.allCards(),
            focusSessions = dao.focusSessionsBetween(from, to),
            supplements = dao.allSupplements(),
            intakes = dao.intakesBetween(from, to),
            today = today(),
        )
    }

    suspend fun reflection(weekStart: Long): WeeklyReflection? = dao.getReflection(weekStart)
    suspend fun saveReflection(r: WeeklyReflection) = dao.upsertReflection(r)

    // --- Export et suppression --------------------------------------------------------------------

    suspend fun snapshot(includeHealth: Boolean): DataSnapshot {
        val s = DataSnapshot(
            exportedAt = Instant.ofEpochMilli(clock.nowMillis()).toString(),
            appVersion = BuildConfig.VERSION_NAME,
            includesHealthData = true,
            profile = dao.getProfile(),
            checkIns = dao.allCheckIns(),
            planDays = dao.allPlanDays(),
            projects = dao.allProjects(),
            tasks = dao.allTasks(),
            habitPlans = dao.allHabitPlans(),
            habitLogs = dao.allHabitLogs(),
            customHabits = dao.allHabitDefinitions().filter { !it.builtIn },
            experiences = dao.allExperiences(),
            blocks = dao.allBlocks(),
            audits = dao.allAudits(),
            consents = dao.allConsents(),
            cards = dao.allCards(),
            reflections = dao.allReflections(),
            pomodoro = dao.getPomodoro(),
            focusSessions = dao.allFocusSessions(),
            allHabits = dao.allHabitDefinitions(),
            brainNotes = dao.allNotes(),
            supplements = dao.allSupplements(),
            supplementIntakes = dao.allIntakes(),
        )
        return if (includeHealth) s else Exporter.withoutHealthData(s)
    }

    suspend fun professionalCsv(): String =
        Exporter.professionalCsv(dao.allProjects(), dao.allTasks(), focusStats = dao.taskFocusStats().associateBy { it.taskId })
    suspend fun checkInsCsv(): String = Exporter.checkInsCsv(dao.allCheckIns())
    suspend fun intakesCsv(): String = Exporter.intakesCsv(dao.allSupplements(), dao.allIntakes())
    suspend fun experiencesCsv(): String = Exporter.experiencesCsv(dao.allExperiences())

    /** Crée le contenu d'une sauvegarde chiffrée (calcul coûteux : hors du thread principal). */
    suspend fun createBackup(password: CharArray): ByteArray {
        val snapshot = snapshot(includeHealth = true)
        return withContext(Dispatchers.Default) { BackupCrypto.seal(snapshot, password) }
    }

    suspend fun markBackupDone() = updateProfile { it.copy(lastBackupAt = clock.nowMillis()) }

    /** Restaure une sauvegarde : remplace toutes les données actuelles. */
    suspend fun restoreBackup(data: ByteArray, password: CharArray) {
        val snapshot = withContext(Dispatchers.Default) { BackupCrypto.open(data, password) }
        restoreSnapshot(snapshot)
    }

    suspend fun restoreSnapshot(s: DataSnapshot) {
        reminders.cancelAll()
        pomodoro.cancelSystemAlarms()
        val today = today()
        db.withTransaction {
            dao.clearProfile(); dao.clearCheckIns(); dao.clearPlanDays(); dao.clearProjects(); dao.clearTasks()
            dao.clearHabitPlans(); dao.clearHabitLogs(); dao.clearExperiences(); dao.clearBlocks(); dao.clearAudits()
            dao.clearConsents(); dao.clearCards(); dao.clearReflections(); dao.clearPomodoro(); dao.clearFocusSessions()
            dao.clearNotes(); dao.clearSupplements(); dao.clearIntakes()
            if (s.allHabits.isNotEmpty()) {
                dao.clearHabitDefinitions()
                dao.restoreHabitDefinitions(s.allHabits)
            } else if (s.customHabits.isNotEmpty()) {
                dao.restoreHabitDefinitions(s.customHabits)
            }
            s.profile?.let {
                dao.upsertProfile(it.copy(onboardingDone = true, focusUntil = null, lastRolloverDay = today))
            }
            dao.restoreCheckIns(s.checkIns)
            dao.restorePlanDays(s.planDays)
            dao.restoreProjects(s.projects)
            dao.restoreTasks(s.tasks)
            dao.restoreHabitPlans(s.habitPlans)
            dao.restoreHabitLogs(s.habitLogs)
            dao.restoreExperiences(s.experiences)
            dao.restoreBlocks(s.blocks)
            dao.restoreAudits(s.audits)
            dao.restoreConsents(s.consents)
            dao.restoreCards(s.cards)
            dao.restoreReflections(s.reflections)
            dao.restoreFocusSessions(s.focusSessions)
            dao.restoreNotes(s.brainNotes)
            dao.restoreSupplements(s.supplements)
            dao.restoreIntakes(s.supplementIntakes)
            s.pomodoro?.let {
                dao.upsertPomodoro(it.copy(running = false, endsAt = null, pausedRemainingMs = null, currentSessionId = null))
            }
        }
        ensureSeeded()
        val profile = profileNow()
        reminders.rescheduleDaily(profile)
        supplements.reschedule()
        pomodoro.refreshWidgets()
        dao.allBlocks().filter { it.isEssential && it.epochDay >= today && !it.done }.forEach { reminders.scheduleEssential(it) }
    }

    /** US-07 : suppression de toutes les données personnelles. */
    suspend fun wipeAll() {
        reminders.cancelAll()
        pomodoro.cancelSystemAlarms()
        supplementsCancel()
        withContext(Dispatchers.IO) { db.clearAllTables() }
        ensureSeeded()
        pomodoro.refreshWidgets()
    }

    private suspend fun supplementsCancel() {
        dao.clearSupplements()
        supplements.reschedule()
    }

    private fun DayPlanner.BlockSpec.toBlock(day: Long) = PlanBlock(
        epochDay = day,
        startMinutes = start,
        endMinutes = end,
        title = title,
        intention = intention,
        kind = kind,
        isEssential = isEssential,
        isProtected = isProtected,
        optional = optional,
        fromTemplate = true,
    )
}
