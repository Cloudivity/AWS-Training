package fr.mycopilot.app.notify

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationCompat
import fr.mycopilot.app.data.db.AppDatabase
import fr.mycopilot.app.data.db.DeliveryOutcome
import fr.mycopilot.app.data.db.EventEntity
import fr.mycopilot.app.data.db.FloatingMessageEntity
import fr.mycopilot.app.data.db.HistoryEntity
import fr.mycopilot.app.data.db.ReminderDeliveryEntity
import fr.mycopilot.app.data.db.TaskEntity
import fr.mycopilot.app.data.db.TaskStatus
import fr.mycopilot.app.data.db.TreatmentEntity
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.domain.FloatingSchedule
import fr.mycopilot.app.data.db.FloatDisplay
import fr.mycopilot.app.focus.FocusController
import java.time.LocalDate

enum class ReminderKind(val code: Int) {
    TASK(1), FOLLOWUP(2), EVENT(3), FLOAT(4), TREATMENT(5), VIDEO(6),

    /** Moment soucis quotidien. */
    WORRY(7),

    /** Invitation du soir à vider sa tête avant de clore la journée. */
    EVENING(8),

    /** « Comment c'était ? » après une expérience prévu / vécu. */
    EXPERIENCE(9),
}

/** Décision d'arbitrage d'un rappel (AUTO-03, FLOAT-06, POMO-06). */
sealed interface Gate {
    data object Deliver : Gate
    data class Defer(val until: Long, val reason: String) : Gate
    data class Drop(val reason: String) : Gate
}

/**
 * Programmation et arbitrage des rappels. Après redémarrage ou absence, seules les prochaines occurrences
 * sont recalculées : les rappels anciens ne sont jamais rejoués en rafale (AUTO-04, FLOAT-07).
 */
class ReminderEngine(
    private val ctx: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val focus: FocusController,
) {
    private val counters = ctx.getSharedPreferences("reminder_counters", Context.MODE_PRIVATE)

    private fun requestCode(kind: ReminderKind, id: Long) = kind.code * 10_000_000 + (id % 10_000_000).toInt()

    private fun intent(kind: ReminderKind, id: Long, deferred: Boolean = false) =
        Intent(ctx, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_FIRE)
            .setData(android.net.Uri.parse("mycopilot://reminder/${kind.name}/$id"))
            .putExtra("kind", kind.name).putExtra("id", id).putExtra("deferred", deferred)

    private fun set(kind: ReminderKind, id: Long, at: Long, deferred: Boolean = false) {
        if (at <= System.currentTimeMillis()) return
        alarms.set(requestCode(kind, id), at, intent(kind, id, deferred))
    }

    fun cancel(kind: ReminderKind, id: Long) = alarms.cancel(requestCode(kind, id), intent(kind, id))

    /* ------------------------------- Programmation ------------------------------- */

    fun scheduleTask(t: TaskEntity) {
        cancel(ReminderKind.TASK, t.id); cancel(ReminderKind.FOLLOWUP, t.id)
        if (!t.status.isOpen) return
        if (t.dueDate != null && t.dueTime != null) set(ReminderKind.TASK, t.id, Dates.at(LocalDate.ofEpochDay(t.dueDate), t.dueTime))
        if (t.followUpDate != null && !t.followUpSuspended) {
            set(ReminderKind.FOLLOWUP, t.id, Dates.at(LocalDate.ofEpochDay(t.followUpDate), settings.value.dayStartMin + 60))
        }
    }

    fun scheduleEvent(e: EventEntity) {
        cancel(ReminderKind.EVENT, e.id)
        e.reminderMin?.let { set(ReminderKind.EVENT, e.id, e.start - it * 60_000L) }
    }

    fun scheduleVideo(v: VideoEntity) {
        cancel(ReminderKind.VIDEO, v.id)
        v.reviewDate?.let { set(ReminderKind.VIDEO, v.id, Dates.at(LocalDate.ofEpochDay(it), settings.value.dayStartMin + 30)) }
    }

    fun scheduleTreatment(t: TreatmentEntity) {
        cancel(ReminderKind.TREATMENT, t.id)
        val time = t.reminderTime ?: return
        if (!t.active) return
        val today = Dates.today()
        val todayAt = Dates.at(today, time)
        set(ReminderKind.TREATMENT, t.id, if (todayAt > System.currentTimeMillis()) todayAt else Dates.at(today.plusDays(1), time))
    }

    fun scheduleFloating(m: FloatingMessageEntity) {
        cancel(ReminderKind.FLOAT, m.id)
        nextFloatingAt(m, System.currentTimeMillis())?.let { set(ReminderKind.FLOAT, m.id, it) }
    }

    /** Prochain passage : jours, heures fixes, plages horaires et journée entière, contexte de la semaine type (FLOAT-04/05). */
    fun nextFloatingAt(m: FloatingMessageEntity, now: Long): Long? {
        if (!m.enabled) return null
        val s = settings.value
        return FloatingSchedule.next(
            m.id, FloatingSchedule.parseDays(m.days), FloatingSchedule.windowsOf(m.windows, m.timeMinutes, m.jitterMin),
            m.intervalMin, m.randomize, now,
            allowedOn = { day -> m.contextFilter.isBlank() || DayDefaults.contextFor(day, s.week).name == m.contextFilter },
            // Journée entière : en dehors des heures silencieuses, où les messages flottants seraient abandonnés.
            wholeDay = FloatingSchedule.wakingHours(s.quietStartMin, s.quietEndMin),
        )
    }

    /** Rendez-vous quotidiens : moment soucis et invitation du soir (id 0, une seule alarme chacun). */
    fun scheduleDaily(now: Long = System.currentTimeMillis()) {
        val s = settings.value
        cancel(ReminderKind.WORRY, 0); cancel(ReminderKind.EVENING, 0)
        fun next(min: Int): Long {
            val today = Dates.today()
            val t = Dates.at(today, min)
            return if (t > now + 30_000) t else Dates.at(today.plusDays(1), min)
        }
        if (s.worryEnabled) set(ReminderKind.WORRY, 0, next(s.worryMin))
        if (s.eveningDumpEnabled) set(ReminderKind.EVENING, 0, next(s.eveningDumpMin))
    }

    /** « Comment c'était ? » au moment prévu, si l'expérience n'a pas encore été notée. */
    fun scheduleExperience(e: fr.mycopilot.app.data.db.ExperienceEntity) {
        cancel(ReminderKind.EXPERIENCE, e.id)
        if (e.status == fr.mycopilot.app.data.db.ExperienceStatus.PREVUE && settings.value.experienceAsk) set(ReminderKind.EXPERIENCE, e.id, e.dueAt)
    }

    suspend fun rescheduleAll() {
        scheduleDaily()
        db.activation().pendingExperiences().forEach { scheduleExperience(it) }
        db.tasks().openTasks().forEach { scheduleTask(it) }
        db.events().upcoming(System.currentTimeMillis()).forEach { scheduleEvent(it) }
        db.selfControl().messages().forEach { scheduleFloating(it) }
        db.health().treatmentsWithReminder().forEach { scheduleTreatment(it) }
        db.videos().withReviewDate().filter { (it.reviewDate ?: 0) >= Dates.todayEpoch() }.forEach { scheduleVideo(it) }
    }

    /** Annule toutes les alarmes en place (avant une restauration : les identifiants vont changer de sens). */
    suspend fun cancelAll() {
        db.tasks().openTasks().forEach { cancel(ReminderKind.TASK, it.id); cancel(ReminderKind.FOLLOWUP, it.id) }
        db.events().upcoming(System.currentTimeMillis()).forEach { cancel(ReminderKind.EVENT, it.id) }
        db.selfControl().messages().forEach { cancel(ReminderKind.FLOAT, it.id) }
        db.health().treatmentsWithReminder().forEach { cancel(ReminderKind.TREATMENT, it.id) }
        db.videos().withReviewDate().forEach { cancel(ReminderKind.VIDEO, it.id) }
        cancel(ReminderKind.WORRY, 0); cancel(ReminderKind.EVENING, 0)
        db.activation().pendingExperiences().forEach { cancel(ReminderKind.EXPERIENCE, it.id) }
    }

    /* --------------------------------- Arbitrage --------------------------------- */

    private fun todayKey() = "count_${Dates.todayEpoch()}"
    private fun deliveredToday() = counters.getInt(todayKey(), 0)
    private fun floatingToday() = counters.getInt("float_${Dates.todayEpoch()}", 0)
    private fun countDelivery(floating: Boolean) {
        counters.edit().putInt(todayKey(), deliveredToday() + 1).apply()
        if (floating) counters.edit().putInt("float_${Dates.todayEpoch()}", floatingToday() + 1).putLong("last_float", System.currentTimeMillis()).apply()
    }

    fun gate(kind: ReminderKind, now: Long): Gate {
        val s = settings.value
        if (kind == ReminderKind.TREATMENT) return Gate.Deliver // rappel critique configuré localement
        if (kind == ReminderKind.EVENT) return if (s.isPaused(now)) Gate.Drop("mode Pause") else Gate.Deliver
        // Message flottant et invitations quotidiennes : sans intérêt plus tard, ils sont abandonnés plutôt que reportés.
        val dropInstead = kind == ReminderKind.FLOAT || kind == ReminderKind.WORRY || kind == ReminderKind.EVENING || kind == ReminderKind.EXPERIENCE
        if (s.isPaused(now)) return if (dropInstead) Gate.Drop("mode Pause") else Gate.Defer(s.pauseUntil + 60_000, "mode Pause")
        if (s.inQuietHours(Dates.minutesOfDay(now))) {
            if (dropInstead) return Gate.Drop("heures silencieuses")
            val today = Dates.today()
            val endToday = Dates.at(today, s.quietEndMin)
            return Gate.Defer(if (endToday > now) endToday else Dates.at(today.plusDays(1), s.quietEndMin), "heures silencieuses")
        }
        if (focus.isFocusActive()) {
            val end = focus.focusEndsAt() ?: (now + 25 * 60_000L)
            return Gate.Defer(end + 60_000, "bloc de concentration en cours")
        }
        if (deliveredToday() >= s.maxNotificationsPerDay) return Gate.Drop("plafond quotidien atteint")
        if (kind == ReminderKind.FLOAT) {
            if (!s.floatingEnabled) return Gate.Drop("messages flottants désactivés")
            if (floatingToday() >= s.floatingMaxPerDay) return Gate.Drop("plafond quotidien des messages flottants")
            val last = counters.getLong("last_float", 0)
            if (now - last < s.floatingMinGapMin * 60_000L) return Gate.Defer(last + s.floatingMinGapMin * 60_000L, "délai minimum entre messages")
        }
        return Gate.Deliver
    }

    /* --------------------------------- Exécution --------------------------------- */

    /** Contexte réel du jour (choisi sur l'écran Aujourd'hui, sinon semaine type). */
    private suspend fun todayContext(): String {
        val today = Dates.today()
        return (db.checkIns().day(today.toEpochDay())?.context ?: DayDefaults.contextFor(today, settings.value.week)).name
    }

    suspend fun fire(kind: ReminderKind, id: Long, deferred: Boolean) {
        val now = System.currentTimeMillis()
        if (kind == ReminderKind.FLOAT) {
            val m = db.selfControl().message(id) ?: return
            if (!m.enabled) return
            if (m.contextFilter.isNotBlank() && m.contextFilter != todayContext()) {
                log(kind, id, "non affiché (contexte du jour différent)", DeliveryOutcome.IGNORE)
                rescheduleRecurring(kind, id)
                return
            }
        }
        if (kind == ReminderKind.WORRY && db.selfControl().pendingCount(BrainDump.SOUCI_CONTEXT) == 0) {
            log(kind, id, "aucun souci en attente : pas de rappel", DeliveryOutcome.IGNORE)
            rescheduleRecurring(kind, id)
            return
        }
        if (kind == ReminderKind.EXPERIENCE && db.activation().experience(id)?.status != fr.mycopilot.app.data.db.ExperienceStatus.PREVUE) return
        if (kind == ReminderKind.EVENING && db.checkIns().day(Dates.todayEpoch())?.closed == true) {
            log(kind, id, "journée déjà close : pas d'invitation", DeliveryOutcome.IGNORE)
            rescheduleRecurring(kind, id)
            return
        }
        when (val g = gate(kind, now)) {
            is Gate.Drop -> {
                log(kind, id, "non affiché (${g.reason})", DeliveryOutcome.IGNORE)
                rescheduleRecurring(kind, id)
            }
            is Gate.Defer -> {
                if (deferred) { // un seul report : pas de boucle (AUTO-03)
                    log(kind, id, "abandonné après report (${g.reason})", DeliveryOutcome.IGNORE)
                    rescheduleRecurring(kind, id)
                } else {
                    log(kind, id, "différé (${g.reason})", DeliveryOutcome.DIFFERE)
                    set(kind, id, g.until, deferred = true)
                }
            }
            Gate.Deliver -> {
                deliver(kind, id)
                rescheduleRecurring(kind, id)
            }
        }
    }

    private suspend fun rescheduleRecurring(kind: ReminderKind, id: Long) {
        when (kind) {
            ReminderKind.FLOAT -> db.selfControl().message(id)?.let { scheduleFloating(it) }
            ReminderKind.TREATMENT -> db.health().treatmentsWithReminder().firstOrNull { it.id == id }?.let { scheduleTreatment(it) }
            ReminderKind.WORRY, ReminderKind.EVENING -> scheduleDaily()
            else -> Unit
        }
    }

    private suspend fun log(kind: ReminderKind, id: Long, text: String, outcome: DeliveryOutcome) {
        db.history().insert(HistoryEntity(entityType = "rappel_${kind.name.lowercase()}", entityId = id, text = text, automatic = true))
        if (kind == ReminderKind.FLOAT) db.selfControl().insertDelivery(ReminderDeliveryEntity(messageId = id, label = "Message $id", outcome = outcome))
    }

    private fun notificationId(kind: ReminderKind, id: Long) = requestCode(kind, id)

    private fun taskAction(label: String, action: String, id: Long, code: Int) = NotificationCompat.Action(
        0, label,
        PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra("id", id)
                .setData(android.net.Uri.parse("mycopilot://task/$action/$id")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )

    private suspend fun deliver(kind: ReminderKind, id: Long) {
        val nid = notificationId(kind, id)
        when (kind) {
            ReminderKind.TASK, ReminderKind.FOLLOWUP -> {
                val t = db.tasks().get(id) ?: return
                if (!t.status.isOpen) return
                if (kind == ReminderKind.FOLLOWUP && t.followUpSuspended) return
                val text = when {
                    t.ignoredCount >= 3 -> "« ${t.title} » a été reportée ${t.ignoredCount} fois. Revoir son utilité, la découper ou l'annuler ?"
                    kind == ReminderKind.FOLLOWUP -> "Relance : ${t.title}" + (t.waitingFor.takeIf { it.isNotBlank() }?.let { " (attendu de $it)" } ?: "")
                    else -> t.title + (t.firstStep.takeIf { it.isNotBlank() }?.let { "\nPremier pas : $it" } ?: "")
                }
                val b = notifier.builder(Channels.RAPPELS, if (kind == ReminderKind.FOLLOWUP) "Relance" else "Rappel", text, sensitive = t.space.sensitive || t.space.name == "TRAVAIL")
                    .setContentIntent(notifier.openAppIntent("task/${t.id}", nid))
                if (t.ignoredCount < 3) {
                    b.addAction(taskAction("Fait", ReminderReceiver.ACTION_TASK_DONE, t.id, nid + 1))
                    b.addAction(taskAction("Plus tard", ReminderReceiver.ACTION_TASK_SNOOZE, t.id, nid + 2))
                }
                if (notifier.post(nid, b)) countDelivery(false)
                log(kind, id, "rappel affiché", DeliveryOutcome.NOTIFICATION)
            }
            ReminderKind.EVENT -> {
                val e = db.events().get(id) ?: return
                val text = "${Dates.formatClock(e.start)} · ${e.title}" + (e.communicationIntent.takeIf { it.isNotBlank() }?.let { "\nIntention : $it" } ?: "")
                if (notifier.post(nid, notifier.builder(Channels.RAPPELS, "Bientôt", text).setContentIntent(notifier.openAppIntent("agenda", nid)))) countDelivery(false)
            }
            ReminderKind.VIDEO -> {
                val v = db.videos().get(id) ?: return
                if (notifier.post(nid, notifier.builder(Channels.RAPPELS, "Vidéo à revoir", v.title).setContentIntent(notifier.openAppIntent("video/${v.id}", nid)))) countDelivery(false)
            }
            ReminderKind.TREATMENT -> {
                val t = db.health().treatmentsWithReminder().firstOrNull { it.id == id } ?: return
                // Texte neutre : aucune donnée de santé sur l'écran verrouillé.
                notifier.post(nid, notifier.builder(Channels.CRITIQUES, "Rappel personnel", "Rappel configuré : ${t.name}").setContentIntent(notifier.openAppIntent("health", nid)))
            }
            ReminderKind.WORRY -> {
                val n = db.selfControl().pendingCount(BrainDump.SOUCI_CONTEXT)
                val minutes = settings.value.worryDurationMin
                val text = (if (n == 1) "1 souci noté vous attend." else "$n soucis notés vous attendent.") +
                    " Relisez-les pendant $minutes minutes, puis refermez le carnet jusqu'à demain."
                val b = notifier.builder(Channels.RAPPELS, "Moment soucis", text).setContentIntent(notifier.openAppIntent("worries", nid))
                if (notifier.post(nid, b)) countDelivery(false)
                log(kind, id, "moment soucis proposé ($n)", DeliveryOutcome.NOTIFICATION)
            }
            ReminderKind.EVENING -> {
                val b = notifier.builder(Channels.RAPPELS, "Avant de clore la journée", "Deux minutes pour vider votre tête : tout ce qui traîne, sans trier. Ensuite, clore la journée.")
                    .setContentIntent(notifier.openAppIntent("braindump", nid))
                    .addAction(NotificationCompat.Action(0, "Vider ma tête", notifier.openAppIntent("braindump", nid + 1)))
                    .addAction(NotificationCompat.Action(0, "Clore la journée", notifier.openAppIntent("today?close=true", nid + 2)))
                if (notifier.post(nid, b)) countDelivery(false)
                log(kind, id, "invitation du soir au vide-tête", DeliveryOutcome.NOTIFICATION)
            }
            ReminderKind.EXPERIENCE -> {
                val e = db.activation().experience(id) ?: return
                val b = notifier.builder(Channels.RAPPELS, "Comment c'était ?", "« ${e.title} » : notez ce que vous avez vécu, en un geste. Même « pas fait » est utile.")
                    .setContentIntent(notifier.openAppIntent("experiences?rate=${e.id}", nid))
                    .setTimeoutAfter(6 * 3_600_000L)
                if (notifier.post(nid, b)) countDelivery(false)
                log(kind, id, "« Comment c'était ? » proposé", DeliveryOutcome.NOTIFICATION)
            }
            ReminderKind.FLOAT -> {
                val m = db.selfControl().message(id) ?: return
                val shown = showFloating(m.id, m.text, display = m.display, title = m.category)
                db.selfControl().upsertMessage(m.copy(shownCount = m.shownCount + 1))
                val how = listOfNotNull("bannière".takeIf { shown.banner }, "notification".takeIf { shown.notification }).joinToString(" + ")
                db.history().insert(HistoryEntity(entityType = "rappel_float", entityId = id, text = "message affiché ($how)", automatic = true))
                // La bannière enregistre elle-même « Affiché » ; une notification seule est tracée ici.
                if (!shown.banner && shown.notification) {
                    db.selfControl().insertDelivery(ReminderDeliveryEntity(messageId = id, label = "Message $id", outcome = DeliveryOutcome.NOTIFICATION))
                }
            }
        }
    }

    /**
     * FLOAT-02 : bannière par-dessus les autres applications si autorisée, et/ou notification selon [display].
     * En mode « Bannière », la notification n'est qu'un repli (superposition refusée ou écran verrouillé).
     * Retourne la façon dont le message a été montré.
     */
    fun showFloating(id: Long?, text: String, preview: Boolean = false, display: FloatDisplay = FloatDisplay.BANNIERE, title: String? = null): FloatShown {
        val s = settings.value
        val locked = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val overlayOk = AndroidSettings.canDrawOverlays(ctx) && !locked
        val banner = display != FloatDisplay.NOTIFICATION && overlayOk
        val notification = display != FloatDisplay.BANNIERE || !banner
        if (banner) FloatingOverlay.show(ctx, id, text, s.floatingDurationSec, s.floatingTop, s.floatingTextSp, s.floatingVibrate)
        var posted = false
        if (notification) {
            val nid = 8000 + (id ?: 0L).toInt()
            // Texte masqué sur l'écran verrouillé (FLOAT-05) ; ouvre les messages flottants.
            val b = notifier.builder(Channels.FLOTTANTS, title?.takeIf { it.isNotBlank() } ?: "Intention", text, sensitive = true)
                .setContentIntent(notifier.openAppIntent("floating", 9000 + (id ?: 0L).toInt()))
                .setOnlyAlertOnce(true)
            // Repli : disparaît après 30 min ; notification choisie : reste jusqu'à ce qu'on la balaie.
            if (display == FloatDisplay.BANNIERE) b.setTimeoutAfter(30 * 60_000L)
            if (id != null) b.addAction(
                NotificationCompat.Action(
                    0, "Plus tard",
                    PendingIntent.getBroadcast(
                        ctx, 7000 + id.toInt(),
                        Intent(ctx, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FLOAT_SNOOZE).putExtra("id", id)
                            .setData(android.net.Uri.parse("mycopilot://float/snooze/$id")),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ),
            )
            b.addAction(NotificationCompat.Action(0, "STOP", notifier.openAppIntent("stop", 7500 + (id ?: 0L).toInt())))
            posted = notifier.post(nid, b)
        }
        if (!preview && (banner || posted)) countDelivery(true)
        return FloatShown(banner, posted)
    }

    data class FloatShown(val banner: Boolean, val notification: Boolean)

    /** Rappel ponctuel « dans N minutes » pour un message reporté. */
    fun snoozeFloating(id: Long, minutes: Int) = set(ReminderKind.FLOAT, id, System.currentTimeMillis() + minutes * 60_000L, deferred = true)

    companion object {
        fun weekDefaults() = DayDefaults.DEFAULT_WEEK
    }
}
