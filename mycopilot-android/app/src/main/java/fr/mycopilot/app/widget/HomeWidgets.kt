package fr.mycopilot.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import fr.mycopilot.app.AppContainer
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.R
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.WidgetContent
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Widgets de l'écran d'accueil : vide-tête, tâches du jour, moment soucis.
 * Ils se redessinent quand les données changent (application ouverte) et toutes les 30 minutes sinon.
 */
object HomeWidgets {
    const val ACTION_DONE = "fr.mycopilot.app.widget.DONE"
    const val ACTION_UNDO = "fr.mycopilot.app.widget.UNDO"
    const val EXTRA_TASK_ID = "taskId"

    /** Durée pendant laquelle « Annuler » reste proposé après avoir coché une tâche depuis le widget. */
    const val UNDO_WINDOW_MS = 10 * 60_000L

    internal fun container(ctx: Context): AppContainer = (ctx.applicationContext as MyCopilotApp).container

    private val providers: List<Pair<Class<out DataWidgetProvider>, () -> DataWidgetProvider>> = listOf(
        BrainDumpWidgetProvider::class.java to ::BrainDumpWidgetProvider,
        TasksWidgetProvider::class.java to ::TasksWidgetProvider,
        WorriesWidgetProvider::class.java to ::WorriesWidgetProvider,
    )

    /** Redessine tous les widgets placés sur l'écran d'accueil (aucun travail s'il n'y en a pas). */
    suspend fun refreshAll(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return
        providers.forEach { (cls, make) ->
            val ids = manager.getAppWidgetIds(ComponentName(ctx, cls))
            if (ids.isNotEmpty()) make().render(ctx, manager, ids)
        }
    }

    /** Suit les données affichées par les widgets, tant que l'application tourne. */
    @OptIn(FlowPreview::class)
    suspend fun watch(ctx: Context, c: AppContainer) {
        combine(
            c.db.tasks().observeOpen(),
            c.db.captures().observePending(CaptureSource.VIDE_TETE),
            c.db.selfControl().observePendingCount(BrainDump.SOUCI_CONTEXT),
            c.settings.state,
        ) { tasks, dump, worries, s ->
            listOf(tasks, dump.size, worries, s.lockSensitive, s.confidentialPro, s.voiceEnabled, s.worryEnabled, s.worryMin, s.worryDurationMin)
        }
            .distinctUntilChanged()
            .debounce(300)
            .catch { }
            .collect { runCatching { refreshAll(ctx) } }
    }

    /** Ouvre l'application sur un écran ; l'identifiant distingue chaque lien (sinon Android les confond). */
    fun open(ctx: Context, route: String): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(MainActivity.ACTION_WIDGET_OPEN)
            .putExtra(MainActivity.EXTRA_ROUTE, route)
            .setIdentifier("route:$route")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** « Commencer » : minuteur et kit de lancement, comme le bouton ▶ d'Aujourd'hui. */
    fun startTask(ctx: Context, taskId: Long): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction(MainActivity.ACTION_START_TASK)
            .putExtra(MainActivity.EXTRA_TASK_ID, taskId)
            .setIdentifier("start:$taskId")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Cocher ou annuler sans ouvrir l'application. */
    fun taskAction(ctx: Context, action: String, taskId: Long): PendingIntent {
        val intent = Intent(ctx, TasksWidgetProvider::class.java)
            .setAction(action)
            .putExtra(EXTRA_TASK_ID, taskId)
            .setIdentifier("$action:$taskId")
        return PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** Widget dont le contenu vient de la base : chargé hors du thread principal, puis envoyé au lanceur. */
abstract class DataWidgetProvider : AppWidgetProvider() {
    abstract suspend fun build(ctx: Context, c: AppContainer, manager: AppWidgetManager, id: Int): RemoteViews

    suspend fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        val c = HomeWidgets.container(ctx)
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, build(ctx, c, manager, id)) } }
    }

    protected fun async(ctx: Context, block: suspend () -> Unit) {
        // goAsync() n'existe que pendant une diffusion : nul si le lanceur (ou un test) appelle onUpdate directement.
        val pending: PendingResult? = goAsync()
        HomeWidgets.container(ctx).appScope.launch {
            try { block() } finally { pending?.finish() }
        }
    }

    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = async(ctx) { render(ctx, manager, ids) }

    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        async(ctx) { render(ctx, manager, intArrayOf(id)) }
}

/** Vide-tête : dicter ou écrire tout de suite, et ce qu'il reste à trier. */
class BrainDumpWidgetProvider : DataWidgetProvider() {
    override suspend fun build(ctx: Context, c: AppContainer, manager: AppWidgetManager, id: Int): RemoteViews {
        val pending = c.db.captures().pendingCount(CaptureSource.VIDE_TETE)
        val s = c.settings.value
        val micBlocked = s.confidentialPro || !s.voiceEnabled
        return RemoteViews(ctx.packageName, R.layout.widget_braindump).apply {
            setTextViewText(R.id.w_bd_status, WidgetContent.brainDumpLine(pending))
            setOnClickPendingIntent(R.id.w_bd_title, HomeWidgets.open(ctx, "braindump"))
            setOnClickPendingIntent(R.id.w_bd_status, HomeWidgets.open(ctx, if (pending > 0) "braindump?sort=true" else "braindump"))
            // Micro coupé (mode confidentiel ou dictée désactivée) : pas de bouton qui ne mènerait à rien.
            setViewVisibility(R.id.w_bd_voice, if (micBlocked) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.w_bd_voice, HomeWidgets.open(ctx, "braindump?voice=true"))
            setOnClickPendingIntent(R.id.w_bd_write, HomeWidgets.open(ctx, "braindump"))
            setViewVisibility(R.id.w_bd_sort, if (pending > 0) View.VISIBLE else View.GONE)
            setTextViewText(R.id.w_bd_sort, "Trier ($pending)")
            setOnClickPendingIntent(R.id.w_bd_sort, HomeWidgets.open(ctx, "braindump?sort=true"))
        }
    }
}

/** Moment soucis : poser un souci sans ouvrir le journal. Jamais le texte des soucis, seulement leur nombre. */
class WorriesWidgetProvider : DataWidgetProvider() {
    override suspend fun build(ctx: Context, c: AppContainer, manager: AppWidgetManager, id: Int): RemoteViews {
        val pending = c.db.selfControl().pendingCount(BrainDump.SOUCI_CONTEXT)
        val s = c.settings.value
        val micBlocked = s.confidentialPro || !s.voiceEnabled
        return RemoteViews(ctx.packageName, R.layout.widget_worries).apply {
            setTextViewText(R.id.w_wo_status, WidgetContent.worryLine(pending, s.worryMin, s.worryDurationMin, s.worryEnabled, Dates.nowMinutes()))
            setOnClickPendingIntent(R.id.w_wo_title, HomeWidgets.open(ctx, "worries"))
            setOnClickPendingIntent(R.id.w_wo_status, HomeWidgets.open(ctx, "worries"))
            setOnClickPendingIntent(R.id.w_wo_pose, HomeWidgets.open(ctx, "worry/new"))
            setViewVisibility(R.id.w_wo_voice, if (micBlocked) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.w_wo_voice, HomeWidgets.open(ctx, "worry/new?voice=true"))
            setTextViewText(R.id.w_wo_read, if (pending > 0) "📖 Relire ($pending)" else "📖 Relire")
            setOnClickPendingIntent(R.id.w_wo_read, HomeWidgets.open(ctx, "worries"))
        }
    }
}

/** Tâches du jour : ouvrir, commencer (▶) ou cocher (✓) chaque tâche ; « Annuler » pendant 10 minutes. */
class TasksWidgetProvider : DataWidgetProvider() {
    override suspend fun build(ctx: Context, c: AppContainer, manager: AppWidgetManager, id: Int): RemoteViews {
        val items = WidgetContent.tasks(c.db.tasks().openTasks(), Dates.todayEpoch(), c.settings.value.lockSensitive)
        val undo = WidgetUndo.read(ctx)?.takeIf { System.currentTimeMillis() - it.at < HomeWidgets.UNDO_WINDOW_MS }
        // Taille réelle en mode portrait (largeur minimale, hauteur maximale) ; 2 × 2 par défaut.
        val options = manager.getAppWidgetOptions(id)
        val width = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)?.takeIf { it > 0 } ?: DEFAULT_WIDTH_DP
        val height = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.takeIf { it > 0 } ?: DEFAULT_HEIGHT_DP
        val compact = isCompact(width)
        val rows = rowsFor(height, undo != null, compact)
        return RemoteViews(ctx.packageName, R.layout.widget_tasks).apply {
            setOnClickPendingIntent(R.id.w_tasks_title, HomeWidgets.open(ctx, "today"))
            setOnClickPendingIntent(R.id.w_tasks_add, HomeWidgets.open(ctx, "task/0"))
            setOnClickPendingIntent(R.id.w_tasks_fog, HomeWidgets.open(ctx, "fog"))
            setOnClickPendingIntent(R.id.w_tasks_more, HomeWidgets.open(ctx, "today"))
            setTextViewText(R.id.w_tasks_count, if (items.isEmpty()) "" else items.size.toString())
            if (compact) {
                // 2 × 2 : titre plus petit, ronds à cocher alignés sur le titre, sans compteur ni lien brouillard (sauf liste vide).
                setTextViewTextSize(R.id.w_tasks_title, TypedValue.COMPLEX_UNIT_SP, 14f)
                setViewPadding(R.id.w_tasks_root, dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
                setViewPadding(R.id.w_tasks_title, dp(ctx, 8), 0, 0, 0)
                setViewVisibility(R.id.w_tasks_count, View.GONE)
                setViewVisibility(R.id.w_tasks_fog, if (items.isEmpty()) View.VISIBLE else View.GONE)
            }

            if (undo != null) {
                setViewVisibility(R.id.w_tasks_undo, View.VISIBLE)
                setTextViewText(R.id.w_tasks_undo_text, "✓ ${undo.title}")
                setContentDescription(R.id.w_tasks_undo_btn, "Annuler : ${undo.title} redevient à faire")
                setOnClickPendingIntent(R.id.w_tasks_undo_btn, HomeWidgets.taskAction(ctx, HomeWidgets.ACTION_UNDO, undo.taskId))
            } else setViewVisibility(R.id.w_tasks_undo, View.GONE)

            removeAllViews(R.id.w_tasks_list)
            items.take(rows).forEach { t ->
                val row = RemoteViews(ctx.packageName, if (compact) R.layout.widget_task_row_compact else R.layout.widget_task_row).apply {
                    setTextViewText(R.id.w_row_title, t.title)
                    setTextViewText(R.id.w_row_detail, t.detail)
                    setOnClickPendingIntent(R.id.w_row_open, HomeWidgets.open(ctx, "task/${t.id}"))
                    if (!compact) {
                        setContentDescription(R.id.w_row_start, "Commencer : ${t.title}")
                        setOnClickPendingIntent(R.id.w_row_start, HomeWidgets.startTask(ctx, t.id))
                    }
                    setContentDescription(R.id.w_row_done, "Terminer : ${t.title}")
                    setOnClickPendingIntent(R.id.w_row_done, HomeWidgets.taskAction(ctx, HomeWidgets.ACTION_DONE, t.id))
                }
                addView(R.id.w_tasks_list, row)
            }
            if (items.isEmpty()) {
                setViewVisibility(R.id.w_tasks_empty, View.VISIBLE)
                setTextViewText(
                    R.id.w_tasks_empty,
                    if (compact) "Rien d'urgent aujourd'hui." else "Rien d'urgent aujourd'hui. Envie d'une petite chose ? « Une chose à la fois » choisit pour vous.",
                )
            } else setViewVisibility(R.id.w_tasks_empty, View.GONE)
            val hidden = items.size - rows
            setTextViewText(R.id.w_tasks_more, if (hidden > 0) "+$hidden · Tout voir" else "Tout voir")
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        val taskId = intent.getLongExtra(HomeWidgets.EXTRA_TASK_ID, 0)
        when (intent.action) {
            HomeWidgets.ACTION_DONE -> async(ctx) { complete(ctx, taskId); HomeWidgets.refreshAll(ctx) }
            HomeWidgets.ACTION_UNDO -> async(ctx) { undo(ctx, taskId); HomeWidgets.refreshAll(ctx) }
            else -> super.onReceive(ctx, intent)
        }
    }

    companion object {
        /** Taille par défaut (2 × 2) quand le lanceur ne la donne pas. */
        const val DEFAULT_WIDTH_DP = 150
        const val DEFAULT_HEIGHT_DP = 180

        /** En dessous de 220 dp de large (2 colonnes), lignes compactes : rond à cocher et titre, sans ▶. */
        fun isCompact(widthDp: Int): Boolean = widthDp < 220

        /**
         * Nombre de lignes qui tiennent : en-tête et pied de 92 dp (84 en compact), bandeau « Annuler » de 40 dp
         * (36 en compact), 48 dp par tâche (40 en compact).
         */
        fun rowsFor(heightDp: Int, undoShown: Boolean, compact: Boolean = false): Int {
            val fixed = (if (compact) 84 else 92) + (if (undoShown) (if (compact) 36 else 40) else 0)
            return ((heightDp - fixed) / (if (compact) 40 else 48)).coerceIn(1, 8)
        }

        private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

        suspend fun complete(ctx: Context, taskId: Long) {
            val c = HomeWidgets.container(ctx)
            val t = c.tasks.get(taskId) ?: return
            if (!t.status.isOpen) return
            val next = c.tasks.setStatus(t, TaskStatus.TERMINEE)
            WidgetUndo.save(ctx, WidgetUndo(t.id, t.status, next, WidgetContent.displayTitle(t, c.settings.value.lockSensitive), System.currentTimeMillis()))
        }

        suspend fun undo(ctx: Context, taskId: Long) {
            val c = HomeWidgets.container(ctx)
            val u = WidgetUndo.read(ctx)?.takeIf { it.taskId == taskId } ?: return
            WidgetUndo.clear(ctx)
            val t = c.tasks.get(taskId) ?: return
            if (t.status != TaskStatus.TERMINEE) return
            c.tasks.restore(t.copy(status = u.previous, completedAt = null, updatedAt = System.currentTimeMillis()), u.nextId)
            c.db.history().insert(HistoryEntity(entityType = "task", entityId = t.id, text = "Statut : Terminée → ${u.previous.label} (annulé depuis le widget)"))
        }
    }
}

/** Dernière tâche cochée depuis le widget, pour pouvoir l'annuler. */
data class WidgetUndo(val taskId: Long, val previous: TaskStatus, val nextId: Long?, val title: String, val at: Long) {
    companion object {
        private const val PREFS = "home_widgets"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun save(ctx: Context, u: WidgetUndo) = prefs(ctx).edit()
            .putLong("undoTask", u.taskId).putString("undoPrevious", u.previous.name).putLong("undoNext", u.nextId ?: 0L)
            .putString("undoTitle", u.title).putLong("undoAt", u.at).apply()

        fun read(ctx: Context): WidgetUndo? {
            val p = prefs(ctx)
            val id = p.getLong("undoTask", 0L).takeIf { it > 0 } ?: return null
            val previous = runCatching { TaskStatus.valueOf(p.getString("undoPrevious", null) ?: "") }.getOrNull() ?: return null
            return WidgetUndo(id, previous, p.getLong("undoNext", 0L).takeIf { it > 0 }, p.getString("undoTitle", "") ?: "", p.getLong("undoAt", 0L))
        }

        fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()
    }
}
