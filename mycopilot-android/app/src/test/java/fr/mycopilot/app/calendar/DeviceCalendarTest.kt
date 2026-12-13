package fr.mycopilot.app.calendar

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.IncomingAction
import fr.mycopilot.app.MainActivity
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.domain.Dates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** Agendas du téléphone : lecture via un fournisseur d'agenda simulé (Google, Outlook…). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DeviceCalendarTest {
    @get:Rule val compose = createEmptyComposeRule()

    class FakeCalendarProvider : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            val cols = projection!!.map { it }.toTypedArray()
            val cursor = MatrixCursor(cols)
            val rows: List<Map<String, Any?>> = when {
                uri.path.orEmpty().startsWith("/calendars") -> calendars
                uri.path.orEmpty().startsWith("/instances/when") -> {
                    lastSelection = selection
                    val ids = Regex("IN \\(([^)]*)\\)").find(selection.orEmpty())?.groupValues?.get(1)?.split(',')?.map { it.trim().toLong() }
                    instances.filter { ids == null || (it[CalendarContract.Instances.CALENDAR_ID] as Long) in ids }
                }
                else -> emptyList()
            }
            rows.forEach { r -> cursor.addRow(cols.map { r[it] }.toTypedArray()) }
            return cursor
        }

        companion object {
            var lastSelection: String? = null
            var calendars: List<Map<String, Any?>> = emptyList()
            var instances: List<Map<String, Any?>> = emptyList()
        }
    }

    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val today = Dates.today()

    private fun instance(id: Long, cal: Long, title: String, start: Long, end: Long, allDay: Boolean = false, status: Int? = null, uid: String? = null) = mapOf(
        CalendarContract.Instances.EVENT_ID to id, CalendarContract.Instances.CALENDAR_ID to cal, CalendarContract.Instances.TITLE to title,
        CalendarContract.Instances.BEGIN to start, CalendarContract.Instances.END to end, CalendarContract.Instances.ALL_DAY to if (allDay) 1 else 0,
        CalendarContract.Instances.EVENT_LOCATION to "Salle 3", CalendarContract.Instances.CALENDAR_DISPLAY_NAME to if (cal == 1L) "Travail (Outlook)" else "Perso (Google)",
        CalendarContract.Instances.DISPLAY_COLOR to 0x3366CC, CalendarContract.Instances.UID_2445 to uid,
        CalendarContract.Instances.SELF_ATTENDEE_STATUS to status,
    )

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(FakeCalendarProvider::class.java, CalendarContract.AUTHORITY)
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        FakeCalendarProvider.calendars = listOf(
            mapOf(CalendarContract.Calendars._ID to 1L, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME to "Travail", CalendarContract.Calendars.ACCOUNT_NAME to "pro@exemple.fr", CalendarContract.Calendars.CALENDAR_COLOR to 0x3366CC),
            mapOf(CalendarContract.Calendars._ID to 2L, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME to "Perso", CalendarContract.Calendars.ACCOUNT_NAME to "perso@exemple.fr", CalendarContract.Calendars.CALENDAR_COLOR to 0x33AA66),
        )
        val tenOClock = Dates.at(today, 10 * 60)
        val utcMidnight = today.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        FakeCalendarProvider.instances = listOf(
            instance(10, 1, "Réunion d'équipe", tenOClock, tenOClock + 3_600_000),
            instance(11, 2, "Anniversaire de Léa", utcMidnight, utcMidnight + 86_400_000, allDay = true),
            instance(12, 1, "Point refusé", tenOClock + 7_200_000, tenOClock + 9_000_000, status = CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED),
        )
    }

    @Test
    fun readsCalendarsAndOccurrencesWithAllDayAndDeclinedHandling() {
        val dc = app.container.deviceCalendar
        assertEquals("triés par compte", listOf("Perso", "Travail"), dc.calendars().map { it.name })

        val from = Dates.startOfDay(today)
        val events = dc.events(from, from + 86_400_000, emptySet())
        assertEquals(listOf("Réunion d'équipe", "Anniversaire de Léa"), events.map { it.title })
        val meeting = events[0]
        assertEquals(10 * 60 to 11 * 60, meeting.busyOn(today.toEpochDay())!!.let { it.startMin to it.endMin })
        // « Toute la journée » : minuit local, jamais un créneau occupé.
        val birthday = events[1]
        assertEquals(Dates.startOfDay(today), birthday.start)
        assertTrue(birthday.occursOn(today.toEpochDay()))
        assertNull(birthday.busyOn(today.toEpochDay()))

        // Un seul agenda choisi.
        assertEquals(listOf("Anniversaire de Léa"), dc.events(from, from + 86_400_000, setOf(2L)).map { it.title })
        assertTrue(FakeCalendarProvider.lastSelection!!.contains("IN (2)"))
    }

    @Test
    fun nothingIsReadWithoutPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        val dc = app.container.deviceCalendar
        assertTrue(dc.calendars().isEmpty())
        assertTrue(dc.events(0, Long.MAX_VALUE / 2, emptySet()).isEmpty())
    }

    @Test
    fun phoneEventsAppearInAgendaAndTodayOnlyWhenEnabled() {
        val c = app.container
        c.settings.update { it.copy(onboardingDone = true, lockSensitive = false, deviceCalendarEnabled = true) }
        ActivityScenario.launch(MainActivity::class.java).use {
            c.incoming.value = IncomingAction.Navigate("agenda")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Réunion d'équipe").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodesWithText("Point refusé").fetchSemanticsNodes().isEmpty())
            c.settings.update { it.copy(deviceCalendarEnabled = false) }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Réunion d'équipe").fetchSemanticsNodes().isEmpty() }
        }
    }
}
