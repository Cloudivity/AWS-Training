package com.neurocompass.app.core

/**
 * Politique de notifications (EF-04, RA-04, mode Pause, UX-03).
 *
 * - Silence pendant les heures de repos et les sessions de concentration.
 * - Mode Pause / détresse : seuls les rendez-vous essentiels peuvent être signalés.
 * - Un refus ne génère jamais de rappel supplémentaire : la fréquence ne fait que diminuer.
 */
object NotificationPolicy {

    enum class Kind { ESSENTIEL, CHECKIN, HABITUDE, PROCHAINE_ACTION }

    data class Context(
        val nowMinutes: Int,
        val nowMillis: Long,
        val notificationsEnabled: Boolean,
        val pauseActive: Boolean,
        val distressActive: Boolean,
        val quietStartMinutes: Int,
        val quietEndMinutes: Int,
        val focusUntil: Long?,
        val mode: DayMode?,
        val checkInDoneToday: Boolean = false,
        val checkInSkippedToday: Boolean = false,
        val habitIgnoredInARow: Int = 0,
    )

    data class Verdict(val send: Boolean, val silent: Boolean, val reason: String)

    const val RA04_THRESHOLD = 3

    fun evaluate(kind: Kind, ctx: Context): Verdict {
        if (!ctx.notificationsEnabled) return Verdict(false, true, "Rappels désactivés.")
        val quiet = isQuiet(ctx.nowMinutes, ctx.quietStartMinutes, ctx.quietEndMinutes)
        val focus = ctx.focusUntil != null && ctx.focusUntil > ctx.nowMillis

        if (kind == Kind.ESSENTIEL) {
            return Verdict(
                send = true,
                silent = quiet || focus || ctx.pauseActive || ctx.distressActive,
                reason = "Rendez-vous essentiel.",
            )
        }
        if (ctx.pauseActive || ctx.distressActive || ctx.mode == DayMode.PAUSE) {
            return Verdict(false, true, "Mode pause : rappels non essentiels suspendus.")
        }
        if (quiet) return Verdict(false, true, "Heures de repos.")
        if (focus) return Verdict(false, true, "Session de concentration en cours.")

        return when (kind) {
            Kind.CHECKIN -> when {
                ctx.checkInDoneToday -> Verdict(false, true, "Check-in déjà fait.")
                ctx.checkInSkippedToday -> Verdict(false, true, "Check-in passé aujourd'hui : aucune relance.")
                else -> Verdict(true, ctx.mode == DayMode.PRESERVATION, "Check-in facultatif.")
            }
            Kind.HABITUDE -> when {
                ctx.habitIgnoredInARow >= RA04_THRESHOLD ->
                    Verdict(false, true, "Rappel ignoré plusieurs fois : on demande dans l'app s'il faut l'alléger (RA-04).")
                ctx.mode == DayMode.PRESERVATION -> Verdict(false, true, "Mode Préservation : pas de rappel d'habitude.")
                else -> Verdict(true, true, "Rappel d'habitude discret.")
            }
            Kind.PROCHAINE_ACTION -> when (ctx.mode) {
                DayMode.PRESERVATION -> Verdict(false, true, "Mode Préservation : aucune notification insistante.")
                else -> Verdict(true, true, "Prochaine action, discrète.")
            }
            Kind.ESSENTIEL -> error("traité plus haut")
        }
    }

    /** Fenêtre de repos, y compris lorsqu'elle traverse minuit (ex. 21:30 → 07:00). */
    fun isQuiet(now: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> now in start until end
        else -> now >= start || now < end
    }

    /**
     * Intervalle (jours) entre deux rappels d'une même habitude selon le nombre de refus.
     * Fonction non décroissante : un refus n'augmente jamais la fréquence.
     */
    fun reminderIntervalDays(refusals: Int): Int = when {
        refusals <= 0 -> 1
        refusals == 1 -> 2
        refusals == 2 -> 4
        else -> 7
    }
}
