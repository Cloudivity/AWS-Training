package fr.mycopilot.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

private fun now() = System.currentTimeMillis()

/* ---------------------------------------------------------------------------
 * Conventions : dates calendaires = epochDay (Long), heures = minutes depuis minuit (Int),
 * horodatages = epoch millis (Long). Les valeurs absentes sont null et distinctes de zéro.
 * ------------------------------------------------------------------------- */

/** TASK-01 : capture brute, enregistrée immédiatement, classable plus tard. */
@Entity(tableName = "captures")
data class CaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val source: CaptureSource = CaptureSource.TEXTE,
    val url: String? = null,
    val processed: Boolean = false,
    val createdAt: Long = now(),
)

/** TASK-03 : seul le titre est obligatoire. */
@Entity(tableName = "tasks", indices = [Index("status"), Index("projectId"), Index("dueDate"), Index("goalId")])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val context: String = "",
    val space: Space = Space.PERSONNEL,
    val projectId: Long? = null,
    val goalId: Long? = null,
    val parentId: Long? = null,
    val seriesId: Long? = null,
    val status: TaskStatus = TaskStatus.A_FAIRE,
    val priority: Priority = Priority.NORMALE,
    val dueDate: Long? = null,
    val dueTime: Int? = null,
    val estimateMin: Int? = null,
    val energy: Energy? = null,
    val recurrence: Recurrence = Recurrence.AUCUNE,
    val firstStep: String = "",
    val dependsOn: String = "",
    val waitingFor: String = "",
    val followUpDate: Long? = null,
    val blockReason: String = "",
    val followUpSuspended: Boolean = false,
    val priorityDay: Long? = null,
    val plannedStart: Long? = null,
    val ignoredCount: Int = 0,
    val postponeCount: Int = 0,
    val attachmentUri: String? = null,
    val createdAt: Long = now(),
    val updatedAt: Long = now(),
    val completedAt: Long? = null,
    /** « Où en étais-je ? » : la prochaine étape notée en s'arrêtant, affichée à la reprise. */
    val resumeNote: String = "",
    val resumeAt: Long? = null,
)

/** TASK-08 : objectif avec résultat, échéance, jalons et critère d'achèvement. */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val outcome: String = "",
    val criterion: String = "",
    val milestones: String = "",
    val dueDate: Long? = null,
    val space: Space = Space.PERSONNEL,
    val achieved: Boolean = false,
    val createdAt: Long = now(),
)

/** Historique générique (TASK-04, REC-04, SEC-06). */
@Entity(tableName = "history", indices = [Index("entityType", "entityId")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityType: String,
    val entityId: Long,
    val text: String,
    val automatic: Boolean = false,
    val at: Long = now(),
)

/** SERV-01 : base de connaissances personnelle. */
@Entity(tableName = "notes", indices = [Index("projectId")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String = "",
    val kind: NoteKind = NoteKind.NOTE,
    val space: Space = Space.PERSONNEL,
    val projectId: Long? = null,
    val source: String = "",
    val createdAt: Long = now(),
    val updatedAt: Long = now(),
)

/** SERV-05 : agenda local. */
@Entity(tableName = "events", indices = [Index("start")])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val start: Long,
    val end: Long,
    val location: String = "",
    val notes: String = "",
    val space: Space = Space.PERSONNEL,
    val projectId: Long? = null,
    val reminderMin: Int? = 15,
    val fixed: Boolean = true,
    val communicationIntent: String = "",
    val uid: String? = null,
)

/** PRO-01 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val scope: String = "",
    val role: String = "",
    val status: ProjectStatus = ProjectStatus.ACTIF,
    val stakeholders: String = "",
    val milestones: String = "",
    val links: String = "",
    val archived: Boolean = false,
    val createdAt: Long = now(),
)

/** PRO-02 */
@Entity(tableName = "decisions", indices = [Index("projectId")])
data class DecisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val date: Long,
    val subject: String,
    val context: String = "",
    val decision: String = "",
    val decider: String = "",
    val rationale: String = "",
    val impacts: String = "",
    val alternatives: String = "",
    val status: DecisionStatus = DecisionStatus.PROPOSEE,
    val reference: String = "",
)

/** PRO-03 */
@Entity(tableName = "blockers", indices = [Index("projectId")])
data class BlockerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val description: String,
    val criticality: Criticality = Criticality.MOYENNE,
    val impact: String = "",
    val owner: String = "",
    val detectedAt: Long,
    val action: String = "",
    val dueDate: Long? = null,
    val status: BlockerStatus = BlockerStatus.OUVERT,
    val followUpDate: Long? = null,
)

/** NC-01 : toutes les valeurs sont facultatives (0–10). */
@Entity(tableName = "checkins", indices = [Index("at")])
data class CheckInEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = now(),
    val motivation: Int? = null,
    val pleasure: Int? = null,
    val fatigue: Int? = null,
    val concentration: Int? = null,
    val energy: Int? = null,
    val mood: Int? = null,
    val sleepQuality: Int? = null,
    val sleepHours: Float? = null,
    val recovery: Int? = null,
    val tension: Int? = null,
    val note: String = "",
)

/** DASH-02 / NC-04 / DASH-06 : état d'une journée. */
@Entity(tableName = "day_states")
data class DayStateEntity(
    @PrimaryKey val epochDay: Long,
    val context: DayContext,
    val support: SupportMode? = null,
    val minimumMode: Boolean = false,
    val closed: Boolean = false,
    val closingNote: String = "",
    val firstStepTomorrow: String = "",
)

/** POMO-08 */
@Entity(tableName = "focus_sessions", indices = [Index("startedAt")])
data class FocusSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val profile: String,
    val taskId: Long? = null,
    val videoId: Long? = null,
    val projectId: Long? = null,
    val plannedFocusMin: Int,
    val plannedCycles: Int,
    val completedCycles: Int = 0,
    val startedAt: Long = now(),
    val endedAt: Long? = null,
    val focusSeconds: Long = 0,
    val interruptions: Int = 0,
    val status: FocusStatus = FocusStatus.EN_COURS,
    val effort: Int? = null,
    val concentration: Int? = null,
    val nextStep: String = "",
)

/* ----------------------------- Vidéothèque (§19) ----------------------------- */

/**
 * Site de formation intégré (Udemy, Cantrill, Whizlabs…). Les identifiants ne sont JAMAIS stockés ici :
 * ils sont chiffrés séparément par [fr.mycopilot.app.security.CredentialVault] (clé Android Keystore).
 */
@Entity(tableName = "platforms")
data class PlatformEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val homeUrl: String,
    val loginUrl: String = "",
    /** Domaines autorisés pour le remplissage automatique, séparés par des virgules. */
    val allowedHosts: String,
    val defaultCollection: String = "",
    val autoSubmit: Boolean = false,
    val desktopMode: Boolean = false,
    val presetKey: String? = null,
    val hint: String = "",
    val lastUrl: String? = null,
    val lastLoginAt: Long? = null,
    val createdAt: Long = now(),
)

@Entity(tableName = "videos", indices = [Index("platformId"), Index("status")])
data class VideoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String = "",
    val url: String? = null,
    val localUri: String? = null,
    val platformId: Long? = null,
    val durationSec: Long? = null,
    val theme: String = "",
    val tags: String = "",
    val source: String = "",
    val language: String = "fr",
    val space: Space = Space.ETUDES,
    val collection: String = "",
    val status: VideoStatus = VideoStatus.A_VOIR,
    val positionMs: Long = 0,
    /** VID-04 : repère manuel pour les plateformes externes (ex. « Section 5 – leçon 42 – 12:40 »). */
    val manualMarker: String = "",
    val markerUrl: String? = null,
    val reviewDate: Long? = null,
    val linkedTaskId: Long? = null,
    val favorite: Boolean = false,
    val lastOpenedAt: Long? = null,
    val addedAt: Long = now(),
)

@Entity(tableName = "video_notes", indices = [Index("videoId")])
data class VideoNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: Long,
    val positionMs: Long? = null,
    val text: String,
    val kind: VideoNoteKind = VideoNoteKind.NOTE,
    val createdAt: Long = now(),
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isQueue: Boolean = false,
)

@Entity(tableName = "playlist_items", indices = [Index("playlistId"), Index("videoId")])
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val videoId: Long,
    val position: Int,
)

/* ------------------------- SelfControl / coaching ------------------------- */

@Entity(tableName = "journal", indices = [Index("at")])
data class JournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = now(),
    val kind: JournalKind = JournalKind.SELFCONTROL,
    val context: String = "",
    val emotion: String = "",
    val tension: Int? = null,
    val physical: String = "",
    val thought: String = "",
    val trigger: String = "",
    val behaviorConsidered: String = "",
    val behaviorAdopted: String = "",
    val alternative: String = "",
    val success: Boolean? = null,
    val note: String = "",
)

@Entity(tableName = "behavior_events", indices = [Index("at")])
data class BehaviorEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = now(),
    val type: BehaviorType,
    val context: String = "",
    val note: String = "",
)

/** SC-08 : intentions « Si… alors… ». */
@Entity(tableName = "if_then_rules")
data class IfThenRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val condition: String,
    val action: String,
    val active: Boolean = true,
)

/** FLOAT-01/04 : message flottant et sa planification. */
@Entity(tableName = "floating_messages")
data class FloatingMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val category: String,
    val enabled: Boolean = true,
    val timeMinutes: Int? = null,
    /** Jours ISO (1 = lundi … 7 = dimanche) séparés par des virgules. */
    val days: String = "1,2,3,4,5",
    /** Fenêtre semi-aléatoire bornée (minutes) après l'heure fixée. */
    val jitterMin: Int = 0,
    /** Contexte requis (nom de DayContext) ou vide pour tous. */
    val contextFilter: String = "",
    val shownCount: Int = 0,
    val dismissedCount: Int = 0,
    /**
     * Créneaux séparés par « ; » (« 540-720/30;870;J/60 ») : une heure seule est une heure fixe ; « début-fin » est une
     * plage et « J » la journée entière (hors heures silencieuses), suivies de « /fréquence en minutes » (0 = une fois).
     * Remplace [timeMinutes] / [jitterMin] (v1).
     */
    val windows: String = "",
    /** Fréquence des plages écrites sans « /minutes » (v2) : 0 = une fois par plage. */
    val intervalMin: Int = 0,
    /** Moment légèrement variable dans la plage (semi-aléatoire borné, FLOAT-04). */
    val randomize: Boolean = true,
    /** Bannière, bannière et notification, ou notification seule. */
    val display: FloatDisplay = FloatDisplay.BANNIERE,
)

@Entity(tableName = "reminder_deliveries", indices = [Index("at")])
data class ReminderDeliveryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long?,
    val label: String,
    val outcome: DeliveryOutcome,
    val at: Long = now(),
)

/* --------------------------------- Santé ---------------------------------- */

@Entity(tableName = "health_entries", indices = [Index("at")])
data class HealthEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = now(),
    val type: HealthType,
    val label: String,
    val value: Double? = null,
    val unit: String = "",
    val provenance: Provenance = Provenance.MANUELLE,
    val context: String = "",
    val note: String = "",
)

/** HEALTH-05 : traitement confirmé par l'utilisateur ; aucune suggestion de dose. */
@Entity(tableName = "treatments")
data class TreatmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val prescriberInstructions: String = "",
    val reminderTime: Int? = null,
    val active: Boolean = true,
)

/* ------------------------- Poids et analyses de sang ------------------------- */

/** Pesée en kilogrammes, à une date (jour local). Plusieurs par jour possibles : la courbe garde la dernière. */
@Entity(tableName = "weights", indices = [Index("day")])
data class WeightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val kg: Double,
    val note: String = "",
    val at: Long = now(),
)

/**
 * Analyse définie par l'utilisateur (« Ferritine », µg/L), avec l'intervalle de référence recopié de son compte rendu.
 * [active] : proposée à la saisie d'une nouvelle prise de sang.
 */
@Entity(tableName = "lab_tests")
data class LabTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val unit: String = "",
    val refLow: Double? = null,
    val refHigh: Double? = null,
    val category: String = "",
    val note: String = "",
    val active: Boolean = true,
    val position: Int = 0,
    val createdAt: Long = now(),
)

/** Prise de sang : date du prélèvement et laboratoire. */
@Entity(tableName = "lab_panels", indices = [Index("day")])
data class LabPanelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val lab: String = "",
    val note: String = "",
    val createdAt: Long = now(),
)

/** Résultat d'une analyse lors d'une prise de sang, avec l'intervalle imprimé sur ce compte rendu. */
@Entity(tableName = "lab_results", indices = [Index("panelId"), Index("testId")])
data class LabResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val panelId: Long,
    val testId: Long,
    val value: Double,
    val refLow: Double? = null,
    val refHigh: Double? = null,
    val note: String = "",
)

/** Résultat et date de sa prise de sang, pour les courbes et l'historique. */
data class LabResultWithDay(
    @Embedded val result: LabResultEntity,
    val day: Long,
    val lab: String,
)

/* --------------------------------- Foyer ---------------------------------- */

@Entity(tableName = "home_lists")
data class HomeListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: ListKind = ListKind.AUTRE,
)

@Entity(tableName = "list_items", indices = [Index("listId")])
data class ListItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    val text: String,
    val done: Boolean = false,
    val createdAt: Long = now(),
)

@Entity(tableName = "expenses", indices = [Index("date")])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val currency: String = "EUR",
    val category: String = "",
    val date: Long,
    val status: ExpenseStatus = ExpenseStatus.PAYEE,
    val note: String = "",
)

/* ------------------------- NeuroCompass : habitudes ------------------------ */

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val domain: String,
    val description: String = "",
    val source: String = "",
    val evidence: EvidenceLevel = EvidenceLevel.PRAGMATIQUE,
    val limits: String = "",
    val minMinutes: Int = 1,
    val stdMinutes: Int = 5,
    val maxMinutes: Int = 15,
    val trigger: String = "",
    val energy: Energy = Energy.FAIBLE,
    val context: String = "",
    val substitution: String = "",
    val active: Boolean = false,
    val cadence: String = "",
    val routineSlot: String = "",
)

@Entity(tableName = "habit_logs", indices = [Index("habitId")])
data class HabitLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val habitId: Long,
    val at: Long = now(),
    val done: Boolean,
    val shortVersion: Boolean = false,
    val feeling: Int? = null,
    val note: String = "",
)

/* ------------------------ Plaisir, démarrage, reprise ------------------------ */

/** Activité du menu : courte, classée par durée et par énergie nécessaire, avec le plaisir réellement vécu. */
@Entity(tableName = "activities")
data class ActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: ActivityCategory = ActivityCategory.SENS,
    val minutes: Int = 5,
    val energy: Energy = Energy.FAIBLE,
    val hint: String = "",
    val archived: Boolean = false,
    val createdAt: Long = now(),
)

/**
 * Expérience « prévu / vécu » : le plaisir et l'effort attendus avant une activité ou une tâche, puis vécus après.
 * L'écart, accumulé, montre que l'envie à l'avance sous-estime souvent ce qui est vécu.
 */
@Entity(tableName = "experiences", indices = [Index("activityId"), Index("taskId"), Index("dueAt")])
data class ExperienceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val activityId: Long? = null,
    val taskId: Long? = null,
    val category: ActivityCategory? = null,
    val expectedPleasure: Int? = null,
    val expectedEffort: Int? = null,
    val actualPleasure: Int? = null,
    val actualEffort: Int? = null,
    val status: ExperienceStatus = ExperienceStatus.PREVUE,
    val plannedAt: Long = now(),
    /** Moment où demander « Comment c'était ? ». */
    val dueAt: Long = now(),
    val doneAt: Long? = null,
    val note: String = "",
)

/** Ce qu'il faut ouvrir pour commencer une tâche en un geste. */
@Entity(tableName = "task_launchers", indices = [Index("taskId")])
data class TaskLauncherEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val kind: LauncherKind,
    /** URL, adresse du fichier (content://), nom du paquet de l'application ou numéro de téléphone. */
    val target: String,
    val label: String = "",
    val position: Int = 0,
)

/** Passage par le démarreur : ce qui bloquait, le remède choisi et la session lancée (pour savoir ce qui aide). */
@Entity(tableName = "starter_logs", indices = [Index("taskId"), Index("at")])
data class StarterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long? = null,
    val reason: BlockReason,
    val remedy: Remedy,
    val minutes: Int,
    val focusSessionId: Long? = null,
    val at: Long = now(),
)
