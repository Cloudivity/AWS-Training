package fr.mycopilot.app.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import fr.mycopilot.app.data.prefs.SettingsStore
import fr.mycopilot.app.domain.Busy
import fr.mycopilot.app.domain.Dates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Agenda synchronisé sur le téléphone (Google, Outlook/Exchange, Samsung…). */
data class DeviceCalendarInfo(val id: Long, val name: String, val account: String, val color: Int)

/** Occurrence d'un rendez-vous d'un agenda du téléphone (récurrences déjà développées). */
data class DeviceEvent(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean,
    val location: String,
    val calendarName: String,
    val color: Int,
    val uid: String?,
) {
    /** Créneau occupé ce jour-là, en minutes depuis minuit ; null pour un événement « toute la journée ». */
    fun busyOn(epochDay: Long): Busy? {
        if (allDay) return null
        val dayStart = Dates.startOfDay(epochDay)
        val dayEnd = Dates.startOfDay(epochDay + 1)
        if (end <= dayStart || start >= dayEnd) return null
        val s = if (start <= dayStart) 0 else Dates.minutesOfDay(start)
        val e = if (end >= dayEnd) 24 * 60 else Dates.minutesOfDay(end)
        return Busy(title, s, e)
    }

    fun occursOn(epochDay: Long): Boolean = start < Dates.startOfDay(epochDay + 1) && end > Dates.startOfDay(epochDay)
}

/**
 * Lecture seule des agendas du téléphone (CalendarContract) : rien n'est modifié, copié en base, sauvegardé ni exporté.
 * Activée par l'utilisateur, avec l'autorisation « Agenda » ; agendas choisis un par un (aucun = tous).
 */
class DeviceCalendar(private val ctx: Context, private val settings: SettingsStore) {

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(): List<DeviceCalendarInfo> {
        if (!hasPermission()) return emptyList()
        val out = mutableListOf<DeviceCalendarInfo>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR,
        )
        runCatching {
            ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, "${CalendarContract.Calendars.VISIBLE} = 1", null, null)?.use { c ->
                while (c.moveToNext()) out += DeviceCalendarInfo(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3))
            }
        }
        return out.sortedWith(compareBy({ it.account }, { it.name }))
    }

    /** Occurrences entre [from] et [to] (ms) ; [calendarIds] vide = tous les agendas visibles. Rendez-vous refusés exclus. */
    fun events(from: Long, to: Long, calendarIds: Set<Long>): List<DeviceEvent> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.UID_2445,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val selection = buildString {
            append("${CalendarContract.Instances.VISIBLE} = 1")
            if (calendarIds.isNotEmpty()) append(" AND ${CalendarContract.Instances.CALENDAR_ID} IN (${calendarIds.joinToString(",")})")
        }
        val out = mutableListOf<DeviceEvent>()
        runCatching {
            ctx.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    if (!c.isNull(10) && c.getInt(10) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val allDay = c.getInt(5) == 1
                    var begin = c.getLong(3)
                    var end = c.getLong(4)
                    if (allDay) { begin = utcDayToLocal(begin); end = utcDayToLocal(end) }
                    out += DeviceEvent(
                        eventId = c.getLong(0), calendarId = c.getLong(1), title = c.getString(2)?.ifBlank { null } ?: "(sans titre)",
                        start = begin, end = maxOf(end, begin), allDay = allDay, location = c.getString(6).orEmpty(),
                        calendarName = c.getString(7).orEmpty(), color = c.getInt(8), uid = c.getString(9),
                    )
                }
            }
        }
        return out
    }

    /** Suivi en direct (synchronisation, modifications dans l'application d'agenda, choix dans les paramètres). */
    fun observe(from: Long, to: Long): Flow<List<DeviceEvent>> {
        val changes = callbackFlow {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { trySend(Unit) }
            }
            val registered = runCatching { ctx.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer) }.isSuccess
            trySend(Unit)
            awaitClose { if (registered) ctx.contentResolver.unregisterContentObserver(observer) }
        }
        val choice = settings.state.map { it.deviceCalendarEnabled to it.deviceCalendars }.distinctUntilChanged()
        return combine(changes, choice) { _, c -> c }
            .map { (enabled, ids) -> if (enabled) events(from, to, ids) else emptyList() }
            .flowOn(Dispatchers.IO)
    }

    /** Ouvre l'occurrence dans l'application d'agenda (la modification se fait là-bas). */
    fun viewIntent(e: DeviceEvent): Intent =
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.start)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        /** Les événements « toute la journée » sont stockés à minuit UTC : on les ramène à minuit local. */
        fun utcDayToLocal(utcMillis: Long): Long =
            Dates.startOfDay(LocalDate.ofInstant(Instant.ofEpochMilli(utcMillis), ZoneOffset.UTC))
    }
}
