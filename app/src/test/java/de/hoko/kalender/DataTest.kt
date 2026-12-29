package de.hoko.kalender

import android.app.AlarmManager
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.Scope
import de.hoko.kalender.data.CalType
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Store
import de.hoko.kalender.data.Sync
import de.hoko.kalender.notify.Reminders
import de.hoko.kalender.ui.saveEvent
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
class DataTest {
    private val app: App = ApplicationProvider.getApplicationContext()
    private val server = TinyServer()
    private val base = server.base

    @Before fun ready() = runBlocking { app.startup.join() }
    @After fun stop() = server.close()

    private fun ics(vararg titles: String) = "BEGIN:VCALENDAR\nX-WR-CALNAME:Verein\n" + titles.joinToString("") {
        "BEGIN:VEVENT\nUID:$it\nSUMMARY:$it\nDTSTART;VALUE=DATE:20270105\nEND:VEVENT\n"
    } + "END:VCALENDAR"
    private fun titles(s: Store) = s.state.value!!.on(LocalDate.of(2027, 1, 5)).map { it.event.title }

    @Test fun abonnierenAktualisierenUndNeustart() = runBlocking {
        val store = app.store
        store.load()
        var requests = 0
        server.handler = { x ->
            requests++
            if (x.path == "/alt") Reply(302, "", "Location" to "/neu.ics") else Reply(200, ics("Training"), "ETag" to "v1")
        }
        val c = Sync.subscribe(store, "$base/alt", "", 1)
        assertEquals("Verein", c.name)
        assertEquals(listOf("Training"), titles(store))
        assertEquals(2, requests)

        // Unverändert: Server antwortet 304, Termine bleiben
        server.handler = { x -> if (x.headers["if-none-match"] == "v1") Reply(304) else Reply(500) }
        assertTrue(Sync.syncAll(store))
        assertEquals(listOf("Training"), titles(store))

        // Geändert: neuer Termin da, gelöschter weg
        server.handler = { Reply(200, ics("Turnier", "Feier")) }
        assertTrue(Sync.syncAll(store))
        assertEquals(listOf("Feier", "Turnier"), titles(store))

        // Server kaputt oder liefert eine Webseite: alte Termine bleiben, Fehler wird vermerkt
        server.handler = { Reply(500) }
        assertFalse(Sync.syncAll(store))
        server.handler = { Reply(200, "<html>Login</html>") }
        assertFalse(Sync.syncAll(store))
        assertEquals("Unter diesem Link liegt kein Kalender", store.state.value!!.calendar(c.id)!!.error)
        assertEquals(listOf("Feier", "Turnier"), titles(store))

        // App neu gestartet: alles noch da
        val again = Store(app).also { it.load() }
        assertEquals(listOf("Feier", "Turnier"), titles(again))
        assertEquals("$base/alt", again.state.value!!.calendar(c.id)!!.url)

        store.deleteCalendar(c.id)
        assertEquals(emptyList<String>(), titles(store))
    }

    @Test fun falscherLinkLegtNichtsAn() = runBlocking {
        app.store.load()
        val before = app.store.state.value!!.calendars.size
        server.handler = { Reply(404) }
        val e = runCatching { Sync.subscribe(app.store, "$base/x", "", 1) }.exceptionOrNull()!!
        assertEquals("Unter diesem Link gibt es nichts (mehr)", Sync.message(e))
        assertEquals("Das ist kein gültiger Link", Sync.message(runCatching { Sync.subscribe(app.store, "quatsch://x", "", 1) }.exceptionOrNull()!!))
        assertEquals(before, app.store.state.value!!.calendars.size)
    }

    @Test fun linksWerdenErkannt() {
        assertEquals("https://a.de/k.ics", Sync.normalize(" webcal://a.de/k.ics\n"))
        assertEquals("https://a.de/k.ics", Sync.normalize("a.de/k.ics"))
        assertEquals("https://calendar.google.com/calendar/ical/abc%40group.calendar.google.com/public/basic.ics",
            Sync.normalize("https://calendar.google.com/calendar/u/0?cid=YWJjQGdyb3VwLmNhbGVuZGFyLmdvb2dsZS5jb20"))
        assertEquals("https://calendar.google.com/calendar/ical/x%40y.de/private-123/basic.ics",
            Sync.normalize("https://calendar.google.com/calendar/ical/x%40y.de/private-123/basic.ics"))
    }

    private fun event(start: LocalDateTime, vararg reminders: Int) =
        Event("u$start", "Zahnarzt", start, start.plusHours(1), false, ZoneId.systemDefault(), reminders = reminders.toList())

    @Test fun erinnerungen() = runBlocking {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val s = app.store.load()
        val local = s.local.first().id
        val start = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).plusMinutes(20)
        val new = app.store.editEvents(local) { listOf(event(start, 15, 1440)) }
        val zone = ZoneId.systemDefault()
        val at = start.minusMinutes(15).atZone(zone).toInstant()
        assertEquals(listOf(at), Reminders.between(new, Instant.now(), Instant.now().plusSeconds(3600)).map { it.at })

        // Der Wecker steht auf der Erinnerung (oder Mitternacht, falls der Test kurz davor läuft)
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertTrue(alarm.triggerAtMs <= at.toEpochMilli())

        // Wecker klingelt: genau eine Benachrichtigung, beim zweiten Mal keine weitere
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        val soon = event(LocalDateTime.now().plusMinutes(10), 11)
        val due = app.store.editEvents(local) { listOf(soon) }
        app.getSharedPreferences("reminders", 0).edit().putLong("last", System.currentTimeMillis() - 5 * 60_000).commit()
        Reminders.tick(app, due)
        val shown = shadowOf(manager).allNotifications
        assertEquals(1, shown.size)
        assertEquals("Zahnarzt", shown[0].extras.getString("android.title"))
        manager.cancelAll()
        Reminders.tick(app, due)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun aboErinnerungGanztaegigAmVorabend() = runBlocking {
        val c = CalendarInfo(name = "Müll", type = CalType.SUBSCRIPTION, color = 1, remind = 30, lastSync = Long.MAX_VALUE)
        app.store.load()
        app.store.saveCalendar(c)
        val s = app.store.applySync(c.id, null, listOf(Event("m", "Restmüll", LocalDateTime.of(2027, 5, 4, 0, 0), LocalDateTime.of(2027, 5, 5, 0, 0), true))) { it }
        val zone = ZoneId.systemDefault()
        fun i(t: String) = LocalDateTime.parse(t).atZone(zone).toInstant()
        assertEquals(listOf(i("2027-05-03T18:00")), Reminders.between(s, i("2027-05-01T00:00"), i("2027-05-06T00:00")).map { it.at })
    }

    @Test fun kalenderWechseln() {
        val zone = ZoneId.systemDefault()
        val series = Event("s", "Kurs", LocalDateTime.of(2027, 1, 4, 9, 0), LocalDateTime.of(2027, 1, 4, 10, 0), false, zone, rrule = "FREQ=WEEKLY;COUNT=4")
        val all = mapOf("a" to listOf(series), "b" to emptyList())
        val occ = de.hoko.kalender.core.Recurrence.expand("a", listOf(series), LocalDate.of(2027, 1, 18), LocalDate.of(2027, 1, 19), zone).single()
        val e = series.copy(start = occ.start, end = occ.end)
        fun count(m: Map<String, List<Event>>, id: String) = de.hoko.kalender.core.Recurrence.expand(id, m.getValue(id), LocalDate.of(2027, 1, 1), LocalDate.of(2028, 1, 1), zone).size
        for ((scope, expected) in mapOf(Scope.THIS to (3 to 1), Scope.FOLLOWING to (2 to 2), Scope.ALL to (0 to 4))) {
            val r = saveEvent(all, occ, "b", e, scope, zone)
            assertEquals("$scope", expected, count(r, "a") to count(r, "b"))
        }
    }
}
