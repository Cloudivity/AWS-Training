package com.neurocompass.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.neurocompass.app.core.ActivityCategory
import com.neurocompass.app.core.BlockKind
import com.neurocompass.app.core.Cadence
import com.neurocompass.app.core.ConsentType
import com.neurocompass.app.core.DayMode
import com.neurocompass.app.core.DayType
import com.neurocompass.app.core.Energy
import com.neurocompass.app.core.EvidenceLevel
import com.neurocompass.app.core.HabitOutcome
import com.neurocompass.app.core.HabitPlanStatus
import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.NoteStatus
import com.neurocompass.app.core.PomodoroPhase
import com.neurocompass.app.core.Quadrant
import com.neurocompass.app.core.ProjectDomain
import com.neurocompass.app.core.ProjectStatus
import com.neurocompass.app.core.RecResponse
import com.neurocompass.app.core.Recurrence
import com.neurocompass.app.core.Sphere
import com.neurocompass.app.core.TaskContext
import com.neurocompass.app.core.TaskStatus
import kotlinx.serialization.Serializable

/**
 * Profil et préférences (entité UserProfile §10). Une seule ligne (id = 1).
 * Les heures sont stockées en minutes depuis minuit.
 */
@Serializable
@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val id: Int = 1,
    val displayName: String = "",
    val wakeMinutes: Int = 6 * 60,
    val bedtimeMinutes: Int = 22 * 60,
    val bedtimeLatestMinutes: Int = 22 * 60 + 30,
    val quietStartMinutes: Int = 21 * 60 + 30,
    val quietEndMinutes: Int = 7 * 60,
    /** Jours (DayOfWeek.name) séparés par des virgules. */
    val teleworkDays: String = "MONDAY,WEDNESDAY,FRIDAY",
    val officeDays: String = "TUESDAY,THURSDAY",
    val commuteMinutes: Int = 20,
    val notificationsEnabled: Boolean = false,
    val checkInReminderMinutes: Int = 7 * 60 + 15,
    val wellbeingConsent: Boolean = false,
    val detailedAuditConsent: Boolean = false,
    val aiEnabled: Boolean = false,
    val auditRetentionDays: Int = 90,
    /** Contraintes rapportées (§02) : modifiables, masquables, supprimables. */
    val constraintAnhedonia: Boolean = true,
    val constraintAdhd: Boolean = true,
    val constraintSleep: Boolean = true,
    val constraintsVisible: Boolean = true,
    val profileNote: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val onboardingDone: Boolean = false,
    val pauseActive: Boolean = false,
    val pauseSince: Long? = null,
    val distressActive: Boolean = false,
    val focusUntil: Long? = null,
    val lastRolloverDay: Long? = null,
    // --- Version 3 ---
    val lastBackupAt: Long? = null,
    // --- Version 5 : dictée vocale ---
    @ColumnInfo(defaultValue = "0")
    val voiceOnlineAllowed: Boolean = false,
)

/** Check-in quotidien (§08) : toutes les mesures sont facultatives. */
@Serializable
@Entity(tableName = "daily_checkin")
data class DailyCheckIn(
    @PrimaryKey val epochDay: Long,
    val motivation: Int? = null,
    val pleasure: Int? = null,
    val fatigue: Int? = null,
    val attention: Int? = null,
    val sleepQuality: Int? = null,
    val sleepHours: Float? = null,
    val note: String = "",
    val distress: Boolean = false,
    val createdAt: Long = 0,
) {
    val isEmpty: Boolean
        get() = motivation == null && pleasure == null && fatigue == null && attention == null &&
            sleepQuality == null && sleepHours == null
}

/** Journée planifiée (PlanDay §10) : type de journée, mode choisi ou suggéré. */
@Serializable
@Entity(tableName = "plan_day")
data class PlanDay(
    @PrimaryKey val epochDay: Long,
    val dayType: DayType,
    val manualMode: DayMode? = null,
    val lastSuggestedMode: DayMode? = null,
    val checkInSkipped: Boolean = false,
    val blocksGenerated: Boolean = false,
    val engineVersion: String = "",
    // --- Version 3 : rituels guidés ---
    @ColumnInfo(defaultValue = "0")
    val morningRitualDone: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val eveningRitualDone: Boolean = false,
    // --- Version 4 ---
    /** « Pas aujourd'hui » répondu à la proposition de transformer le vide-tête en tâches. */
    @ColumnInfo(defaultValue = "0")
    val brainDumpPromptDismissed: Boolean = false,
)

@Serializable
@Entity(tableName = "project")
data class Project(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val domain: ProjectDomain,
    val importance: Int = 2,
    val horizon: String = "",
    val status: ProjectStatus = ProjectStatus.ACTIF,
    val objective: String = "",
    val createdAt: Long = 0,
)

@Serializable
@Entity(tableName = "task", indices = [Index("projectId"), Index("parentId")])
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long? = null,
    val parentId: Long? = null,
    val title: String,
    val durationMinutes: Int = 25,
    val difficulty: Int? = null,
    val context: TaskContext = TaskContext.PARTOUT,
    /** Jour (epochDay) pour lequel la tâche fait partie des 3 priorités. */
    val priorityDay: Long? = null,
    val isEssential: Boolean = false,
    val isProfessional: Boolean = false,
    val status: TaskStatus = TaskStatus.A_FAIRE,
    val plannedDay: Long? = null,
    val postponeCount: Int = 0,
    val firstStep: String = "",
    val resumeNote: String = "",
    val dependsOnTaskId: Long? = null,
    val createdAt: Long = 0,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    // --- Version 2 : gestion de tâches enrichie ---
    @ColumnInfo(defaultValue = "")
    val notes: String = "",
    /** 1 = basse, 2 = normale, 3 = haute. */
    @ColumnInfo(defaultValue = "2")
    val importance: Int = 2,
    /** Échéance éventuelle (epochDay), distincte de la date prévue. */
    val deadlineDay: Long? = null,
    @ColumnInfo(defaultValue = "AUCUNE")
    val recurrence: Recurrence = Recurrence.AUCUNE,
    // --- Version 4 : matrice d'Eisenhower (null = non classée) ---
    val quadrant: Quadrant? = null,
)

/** Fiche d'habitude (§05 « Structure d'une fiche d'habitude »). */
@Serializable
@Entity(tableName = "habit_definition", indices = [Index(value = ["code"], unique = true)])
data class HabitDefinition(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val name: String,
    val domain: String,
    val description: String,
    val source: String,
    val evidence: EvidenceLevel,
    val trigger: String,
    val minMinutes: Int,
    val stdMinutes: Int,
    val maxMinutes: Int,
    val energy: Energy,
    /** Places autorisées (Place.name) séparées par des virgules. */
    val contexts: String,
    val cost: String,
    val obstacles: String,
    val precautions: String,
    val substitution: String,
    val benefits: String,
    val builtIn: Boolean = true,
)

@Serializable
@Entity(tableName = "habit_plan", indices = [Index(value = ["habitId"], unique = true)])
data class HabitPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val habitId: Long,
    val status: HabitPlanStatus,
    val trigger: String = "",
    val cadence: Cadence = Cadence.QUOTIDIENNE,
    val targetMinutes: Int = 2,
    val version: Int = 1,
    /** Nombre de propositions consécutives restées sans réponse (RA-04). */
    val ignoredInARow: Int = 0,
    val startedAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
@Entity(tableName = "habit_log", indices = [Index("habitId"), Index("epochDay")])
data class HabitLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val habitId: Long,
    val epochDay: Long,
    val outcome: HabitOutcome,
    val minutes: Int? = null,
    val usefulness: Int? = null,
    val effort: Int? = null,
    val note: String = "",
    val createdAt: Long = 0,
)

/** Expérience d'une activité : avant / après (§08 « Analyse par activité »). */
@Serializable
@Entity(tableName = "activity_experience", indices = [Index("epochDay")])
data class ActivityExperience(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val label: String,
    val category: ActivityCategory,
    val taskId: Long? = null,
    val habitId: Long? = null,
    val anticipatedPleasure: Int? = null,
    val expectedEffort: Int? = null,
    val relevance: Int? = null,
    val actualPleasure: Int? = null,
    val actualEffort: Int? = null,
    /** Apaisement ou sens ressenti, indépendamment de la réussite. */
    val meaning: Int? = null,
    val context: String = "",
    val stoppedEarly: Boolean = false,
    val createdAt: Long = 0,
)

@Serializable
@Entity(tableName = "plan_block", indices = [Index("epochDay")])
data class PlanBlock(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val startMinutes: Int,
    val endMinutes: Int,
    val title: String,
    val intention: String = "",
    val kind: BlockKind,
    val taskId: Long? = null,
    val isEssential: Boolean = false,
    val isProtected: Boolean = false,
    val optional: Boolean = false,
    val done: Boolean = false,
    val fromTemplate: Boolean = true,
)

/** Traçabilité (§06) : règle, version, données (si consentement), recommandation, réponse. */
@Serializable
@Entity(tableName = "recommendation_audit", indices = [Index("epochDay")])
data class RecommendationAudit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val epochDay: Long,
    val engineVersion: String,
    val ruleIds: String,
    val inputSummary: String,
    val recommendation: String,
    val reason: String,
    val targetKey: String = "",
    val response: RecResponse? = null,
    val feedback: String = "",
)

@Serializable
@Entity(tableName = "consent_record")
data class ConsentRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ConsentType,
    val purpose: String,
    val granted: Boolean,
    val timestamp: Long,
)

/** Carte de révision espacée (M06). */
@Serializable
@Entity(tableName = "revision_card", indices = [Index("projectId")])
data class RevisionCard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val question: String,
    val answer: String,
    val box: Int = 0,
    val dueDay: Long,
    val lastReviewedAt: Long? = null,
    val reviews: Int = 0,
    val successes: Int = 0,
)

/** Retour hebdomadaire : obstacles et unique modification choisie (§08). */
@Serializable
@Entity(tableName = "weekly_reflection")
data class WeeklyReflection(
    @PrimaryKey val weekStartDay: Long,
    val obstacles: String = "",
    val proposedChange: String = "",
    val changeAccepted: Boolean? = null,
)

/**
 * Minuteur Pomodoro : réglages et état courant (une seule ligne, id = 1).
 * L'état est persisté pour survivre à la fermeture de l'application.
 */
@Serializable
@Entity(tableName = "pomodoro_state")
data class PomodoroState(
    @PrimaryKey val id: Int = 1,
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val sessionsBeforeLongBreak: Int = 4,
    val autoStartBreaks: Boolean = true,
    val autoStartFocus: Boolean = false,
    val alertEnabled: Boolean = true,
    val vibrate: Boolean = true,
    /** Phase en cours, ou prochaine phase si le minuteur est arrêté. */
    val phase: PomodoroPhase = PomodoroPhase.FOCUS,
    val running: Boolean = false,
    val endsAt: Long? = null,
    val pausedRemainingMs: Long? = null,
    val completedInCycle: Int = 0,
    val taskId: Long? = null,
    val currentSessionId: Long? = null,
)

/** Historique des sessions du minuteur (concentration et pauses). */
@Serializable
@Entity(tableName = "focus_session", indices = [Index("epochDay"), Index("taskId")])
data class FocusSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val taskId: Long? = null,
    val phase: PomodoroPhase,
    val plannedMinutes: Int,
    val actualSeconds: Int = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val completed: Boolean = false,
)

/** Statistique agrégée des sessions de concentration terminées pour une tâche. */
data class TaskFocusStat(val taskId: Long, val sessions: Int, val seconds: Long)

/** Pensée déposée dans le vide-tête (§03 : externalisation des fonctions exécutives). */
@Serializable
@Entity(tableName = "brain_note", indices = [Index("status")])
data class BrainNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val sphere: Sphere? = null,
    val status: NoteStatus = NoteStatus.A_TRIER,
    val createdAt: Long,
    val processedAt: Long? = null,
    /** Identifiants des tâches créées à partir de cette pensée, séparés par des virgules. */
    val taskIds: String = "",
)

/**
 * Complément alimentaire défini par l'utilisateur : nom, dose libre, heures de prise.
 * L'application rappelle et enregistre la confirmation, sans jamais conseiller.
 */
@Serializable
@Entity(tableName = "supplement")
data class Supplement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Texte libre saisi par l'utilisateur (ex. « 1 gélule »). */
    val dose: String = "",
    val note: String = "",
    /** Heures de prise en minutes depuis minuit, séparées par des virgules. */
    val times: String = "",
    /** Jours (DayOfWeek.name) séparés par des virgules ; vide = tous les jours. */
    val days: String = "",
    val active: Boolean = true,
    val remindersEnabled: Boolean = true,
    val createdAt: Long = 0,
)

/** Confirmation (ou non) d'une prise prévue. */
@Serializable
@Entity(
    tableName = "supplement_intake",
    indices = [Index(value = ["supplementId", "epochDay", "timeMinutes"], unique = true), Index("epochDay")],
)
data class SupplementIntake(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val supplementId: Long,
    val epochDay: Long,
    val timeMinutes: Int,
    val status: IntakeStatus,
    val confirmedAt: Long,
)
