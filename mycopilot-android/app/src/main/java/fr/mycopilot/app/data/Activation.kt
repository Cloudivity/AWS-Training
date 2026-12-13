package fr.mycopilot.app.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import fr.mycopilot.app.data.db.ActivityEntity
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.ExperienceEntity
import fr.mycopilot.app.data.db.ExperienceStatus
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.LauncherKind
import fr.mycopilot.app.data.db.StarterLogEntity
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskLauncherEntity
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.focus.FocusConfig
import fr.mycopilot.app.focus.FocusController
import fr.mycopilot.app.focus.FocusProfile
import fr.mycopilot.app.notify.ReminderEngine
import fr.mycopilot.app.notify.ReminderKind

/** Ouverture de ce qu'il faut pour commencer une tâche : lien, fichier, application, numéro (jamais d'appel direct). */
object Launchers {
    /** Accepte « exemple.fr/page » ou une URL http(s) ; refuse les autres schémas. */
    fun normalizeUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || t.contains(' ')) return null
        val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) t else "https://$t"
        val uri = Uri.parse(withScheme)
        return withScheme.takeIf { (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank() }
    }

    fun normalizePhone(input: String): String? = input.filter { it.isDigit() || it == '+' }.takeIf { it.count(Char::isDigit) >= 3 }

    fun describe(l: TaskLauncherEntity): String = l.label.ifBlank {
        when (l.kind) {
            LauncherKind.LIEN -> Uri.parse(l.target).host ?: l.target
            LauncherKind.FICHIER -> Uri.parse(l.target).lastPathSegment?.substringAfterLast('/') ?: "Fichier"
            else -> l.target
        }
    }

    fun intentFor(ctx: Context, l: TaskLauncherEntity): Intent? = when (l.kind) {
        LauncherKind.LIEN -> Intent(Intent.ACTION_VIEW, Uri.parse(l.target))
        LauncherKind.FICHIER -> Uri.parse(l.target).let { u ->
            Intent(Intent.ACTION_VIEW).setDataAndType(u, runCatching { ctx.contentResolver.getType(u) }.getOrNull() ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        LauncherKind.APPLI -> ctx.packageManager.getLaunchIntentForPackage(l.target)
        LauncherKind.TELEPHONE -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:${l.target}"))
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Retourne un message d'erreur en français, ou null si l'ouverture a réussi. */
    fun open(ctx: Context, l: TaskLauncherEntity): String? {
        val intent = intentFor(ctx, l) ?: return "Application introuvable : elle a peut-être été désinstallée."
        return try {
            ctx.startActivity(intent); null
        } catch (_: ActivityNotFoundException) {
            "Aucune application ne sait ouvrir « ${describe(l)} »."
        } catch (_: SecurityException) {
            "Accès au fichier perdu : choisissez-le à nouveau."
        }
    }

    data class App(val label: String, val packageName: String)

    fun installedApps(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
            .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != ctx.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}

/**
 * Agir avant l'envie : démarrer une tâche en un geste, parier sur le plaisir et l'effort, noter ce qui est vécu.
 */
class ActivationService(
    private val ctx: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val tasks: TaskRepository,
    private val focus: FocusController,
    private val reminders: ReminderEngine,
) {
    private fun now() = System.currentTimeMillis()

    /**
     * Commencer en un geste : minuteur de [minutes] lié à la tâche, tâche « En cours », et ouverture du premier
     * élément du kit. Retourne un message à afficher si l'ouverture a échoué.
     */
    suspend fun startTask(task: TaskEntity, minutes: Int, goal: String? = null, openKit: Boolean = true, onSession: suspend (Long) -> Unit = {}): String? {
        tasks.markStarted(task.id)
        startTimer(goal ?: task.title, minutes, task.id, onSession)
        if (!openKit) return null
        val first = db.activation().launchers(task.id).firstOrNull() ?: return null
        return Launchers.open(ctx, first)
    }

    fun startTimer(goal: String, minutes: Int, taskId: Long? = null, onSession: suspend (Long) -> Unit = {}) {
        val s = settings.value
        val m = minutes.coerceIn(1, 180)
        val config = FocusConfig(
            focusMin = m, shortBreakMin = 0, longBreakMin = 0, cyclesBeforeLong = 1, totalCycles = 1,
            autoStartNext = false, vibrate = s.focusVibrate, sound = s.focusSound,
        )
        focus.start(goal, (if (m <= 2) FocusProfile.MICRO else FocusProfile.LIBRE).name, config, taskId, onStarted = onSession)
    }

    /** Pari prévu / vécu ; « Comment c'était ? » est demandé après [minutes] (+ 2 min de marge). */
    suspend fun bet(
        title: String, expectedPleasure: Int?, expectedEffort: Int?, minutes: Int,
        activity: ActivityEntity? = null, taskId: Long? = null,
    ): ExperienceEntity {
        val t = now()
        val e = ExperienceEntity(
            title = title, activityId = activity?.id, taskId = taskId, category = activity?.category,
            expectedPleasure = expectedPleasure, expectedEffort = expectedEffort,
            plannedAt = t, dueAt = t + (minutes.coerceAtLeast(1) + 2) * 60_000L,
        )
        val saved = e.copy(id = db.activation().upsertExperience(e))
        reminders.scheduleExperience(saved)
        return saved
    }

    suspend fun rate(e: ExperienceEntity, pleasure: Int?, effort: Int?, note: String = ""): ExperienceEntity {
        val done = e.copy(actualPleasure = pleasure, actualEffort = effort, status = ExperienceStatus.VECUE, doneAt = now(), note = note.trim())
        db.activation().upsertExperience(done)
        reminders.cancel(ReminderKind.EXPERIENCE, e.id)
        return done
    }

    suspend fun skip(e: ExperienceEntity) {
        db.activation().upsertExperience(e.copy(status = ExperienceStatus.ANNULEE, doneAt = now()))
        reminders.cancel(ReminderKind.EXPERIENCE, e.id)
    }

    suspend fun logStarter(log: StarterLogEntity): Long {
        val id = db.activation().upsertStarterLog(log)
        log.taskId?.let { tid ->
            db.history().insert(HistoryEntity(entityType = "task", entityId = tid, text = "Démarreur : ${log.reason.label} → ${log.remedy.label} (${log.minutes} min)", automatic = true))
        }
        return id
    }

    /** Remet le menu de départ (activités absentes seulement). */
    suspend fun restoreDefaultActivities(): Int {
        val existing = db.activation().activities().map { it.title }.toSet()
        val missing = fr.mycopilot.app.data.Seed.activities.filter { it.title !in existing }
        missing.forEach { db.activation().upsertActivity(it.copy(createdAt = now())) }
        return missing.size
    }
}
