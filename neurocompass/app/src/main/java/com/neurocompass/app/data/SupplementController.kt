package com.neurocompass.app.data

import com.neurocompass.app.core.IntakeStatus
import com.neurocompass.app.core.NotificationPolicy
import com.neurocompass.app.core.SupplementSchedule
import com.neurocompass.app.core.hhmm
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Accès système des rappels de compléments. */
interface SupplementAlarmGateway {
    /** Programme (ou annule si null) l'unique alarme du prochain rappel. */
    fun scheduleNext(atMillis: Long?)
    fun scheduleSnooze(slot: SupplementSchedule.Slot, atMillis: Long)
    fun notifyDose(slot: SupplementSchedule.Slot, title: String, text: String, silent: Boolean)
    fun cancelDose(slot: SupplementSchedule.Slot)
}

/**
 * Rappels et confirmations de prise. Une seule alarme exacte est programmée à la fois
 * (la prochaine prise non confirmée) ; elle est recalculée après chaque changement.
 */
class SupplementController(
    private val dao: AppDao,
    private val clock: AppClock,
    private val alarms: SupplementAlarmGateway,
) {
    private val mutex = Mutex()

    fun supplements(): Flow<List<Supplement>> = dao.observeSupplements()
    fun intakes(from: Long, to: Long): Flow<List<SupplementIntake>> = dao.observeIntakesBetween(from, to)

    suspend fun save(s: Supplement): Long {
        val clean = s.copy(
            name = s.name.trim().take(60),
            dose = s.dose.trim().take(60),
            note = s.note.trim().take(120),
            times = SupplementSchedule.formatTimes(SupplementSchedule.parseTimes(s.times)),
        )
        val id = if (clean.id == 0L) dao.insertSupplement(clean.copy(createdAt = clock.nowMillis())) else {
            dao.updateSupplement(clean); clean.id
        }
        reschedule()
        return id
    }

    suspend fun delete(id: Long) {
        dao.deleteIntakesOf(id)
        dao.deleteSupplement(id)
        reschedule()
    }

    suspend fun get(id: Long): Supplement? = dao.getSupplement(id)

    /** Confirme ou non une prise ; null efface la réponse. */
    suspend fun confirm(slot: SupplementSchedule.Slot, status: IntakeStatus?) {
        if (status == null) {
            dao.deleteIntake(slot.supplementId, slot.epochDay, slot.timeMinutes)
        } else {
            dao.upsertIntake(
                SupplementIntake(
                    supplementId = slot.supplementId,
                    epochDay = slot.epochDay,
                    timeMinutes = slot.timeMinutes,
                    status = status,
                    confirmedAt = clock.nowMillis(),
                ),
            )
        }
        alarms.cancelDose(slot)
        reschedule()
    }

    fun snooze(slot: SupplementSchedule.Slot, minutes: Int = 15) {
        alarms.cancelDose(slot)
        alarms.scheduleSnooze(slot, clock.nowMillis() + minutes * 60_000L)
    }

    suspend fun reschedule() = mutex.withLock {
        val next = SupplementSchedule.nextReminder(dao.allSupplements(), dao.intakesBetween(clock.today() - 1, clock.today() + 9), clock.nowMillis())
        alarms.scheduleNext(next?.first)
    }

    /** Alarme déclenchée : notifie les prises dues maintenant (tolérance de 2 minutes), puis reprogramme. */
    suspend fun onAlarm() {
        val today = clock.today()
        val nowMinutes = clock.nowMinutes()
        val supplements = dao.allSupplements().filter { it.remindersEnabled }
        val intakes = dao.intakesBetween(today, today)
        SupplementSchedule.dosesFor(today, supplements, intakes)
            .filter { it.intake == null && it.timeMinutes in (nowMinutes - 2)..(nowMinutes + 1) }
            .forEach { notify(it.supplement, SupplementSchedule.Slot(it.supplement.id, today, it.timeMinutes)) }
        reschedule()
    }

    /** Rappel différé : uniquement si la prise n'a pas été confirmée entre-temps. */
    suspend fun onSnooze(slot: SupplementSchedule.Slot) {
        val already = dao.intakesBetween(slot.epochDay, slot.epochDay)
            .any { it.supplementId == slot.supplementId && it.timeMinutes == slot.timeMinutes }
        if (already) return
        val s = dao.getSupplement(slot.supplementId) ?: return
        notify(s, slot)
    }

    private suspend fun notify(s: Supplement, slot: SupplementSchedule.Slot) {
        val profile = dao.getProfile()
        val quiet = profile != null && NotificationPolicy.isQuiet(clock.nowMinutes(), profile.quietStartMinutes, profile.quietEndMinutes)
        val details = listOf(s.dose, s.note).filter { it.isNotBlank() }.joinToString(" · ")
        alarms.notifyDose(
            slot,
            title = "Complément : ${s.name}",
            text = "Prévu à ${slot.timeMinutes.hhmm()}" + if (details.isNotBlank()) " · $details" else "",
            silent = quiet,
        )
    }
}
