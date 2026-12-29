package de.hoko.kalender.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class IcsTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun cal(body: String, head: String = "") =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n$head${body.trimIndent().replace("\n", "\r\n")}\r\nEND:VCALENDAR\r\n"
    private fun expand(text: String, from: String, to: String) =
        Recurrence.expand("c", IcsParser.parse(text).events, LocalDate.parse(from), LocalDate.parse(to), berlin).sortedWith(occurrenceOrder)
    private fun starts(text: String, from: String, to: String) = expand(text, from, to).map { it.start.toString() }

    @Test fun gefalteteZeilenUndSonderzeichen() {
        val e = IcsParser.parse(cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY;LANGUAGE="de:x;y":Käse\, Wurst\; und
              Br
             ot
            DESCRIPTION:Zeile 1\nZeile 2
            DTSTART:20260701T100000Z
            DTEND:20260701T113000Z
            END:VEVENT""", "X-WR-CALNAME:Mein Kalender\r\n"))
        assertEquals("Mein Kalender", e.name)
        assertEquals("Käse, Wurst; und Brot", e.events[0].title)
        assertEquals("Zeile 1\nZeile 2", e.events[0].notes)
        val o = Recurrence.expand("c", e.events, LocalDate.parse("2026-07-01"), LocalDate.parse("2026-07-02"), berlin).single()
        assertEquals("2026-07-01T12:00", o.start.toString())
        assertEquals("2026-07-01T13:30", o.end.toString())
    }

    @Test fun outlookZeitzoneUndSommerzeit() {
        val t = cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY:Jour fixe
            DTSTART;TZID=W. Europe Standard Time:20260302T090000
            DTEND;TZID=W. Europe Standard Time:20260302T100000
            RRULE:FREQ=WEEKLY;UNTIL=20260406T070000Z;BYDAY=MO
            EXDATE;TZID=W. Europe Standard Time:20260309T090000
            END:VEVENT
            BEGIN:VEVENT
            UID:1
            SUMMARY:Jour fixe (verschoben)
            RECURRENCE-ID;TZID=W. Europe Standard Time:20260316T090000
            DTSTART;TZID=W. Europe Standard Time:20260317T110000
            DTEND;TZID=W. Europe Standard Time:20260317T120000
            END:VEVENT""")
        assertEquals(listOf("2026-03-02T09:00", "2026-03-17T11:00", "2026-03-23T09:00", "2026-03-30T09:00", "2026-04-06T09:00"),
            starts(t, "2026-01-01", "2027-01-01"))
    }

    @Test fun eigeneZeitzonenDefinition() {
        val t = cal("""
            BEGIN:VTIMEZONE
            TZID:Irgendwas
            BEGIN:STANDARD
            DTSTART:19701025T030000
            TZOFFSETFROM:+0200
            TZOFFSETTO:+0100
            END:STANDARD
            BEGIN:DAYLIGHT
            DTSTART:19700329T020000
            TZOFFSETFROM:+0100
            TZOFFSETTO:+0200
            END:DAYLIGHT
            END:VTIMEZONE
            BEGIN:VEVENT
            UID:1
            SUMMARY:x
            DTSTART;TZID=Irgendwas:20260701T100000
            END:VEVENT""")
        assertEquals(listOf("2026-07-01T10:00"), starts(t, "2026-07-01", "2026-07-02"))
        assertEquals(ZoneId.of("Europe/Berlin"), Zones.byName("/mozilla.org/20050126_1/Europe/Berlin"))
    }

    @Test fun ganztaegigMehrtaegig() {
        val o = expand(cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY:Ferien
            DTSTART;VALUE=DATE:20260706
            DTEND;VALUE=DATE:20260710
            END:VEVENT"""), "2026-07-08", "2026-07-09").single()
        assertTrue(o.allDay)
        assertEquals("2026-07-09", o.lastDay.toString())
    }

    @Test fun ganztaegigeSerieMitUntilAlsZeitpunkt() {
        val t = cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY:Müll
            DTSTART;VALUE=DATE:20260105
            RRULE:FREQ=WEEKLY;INTERVAL=2;UNTIL=20260202T000000Z
            EXDATE;VALUE=DATE:20260119
            END:VEVENT""")
        assertEquals(listOf("2026-01-05T00:00", "2026-02-02T00:00"), starts(t, "2026-01-01", "2026-12-31"))
    }

    @Test fun abgesagtesVorkommen() {
        val t = cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY:Kurs
            DTSTART;TZID=Europe/Berlin:20260105T180000
            RRULE:FREQ=WEEKLY;COUNT=3
            END:VEVENT
            BEGIN:VEVENT
            UID:1
            SUMMARY:Kurs
            STATUS:CANCELLED
            RECURRENCE-ID:20260112T170000Z
            DTSTART;TZID=Europe/Berlin:20260112T180000
            END:VEVENT""")
        assertEquals(listOf("2026-01-05T18:00", "2026-01-19T18:00"), starts(t, "2026-01-01", "2027-01-01"))
    }

    @Test fun alteSerieWirdSchnellVorgespult() {
        val t = cal("""
            BEGIN:VEVENT
            UID:1
            SUMMARY:Täglich
            DTSTART;TZID=Europe/Berlin:19900101T080000
            RRULE:FREQ=DAILY
            END:VEVENT
            BEGIN:VEVENT
            UID:2
            SUMMARY:Geburtstag
            DTSTART;VALUE=DATE:19600229
            RRULE:FREQ=YEARLY
            END:VEVENT""")
        assertEquals(29, starts(t, "2028-02-01", "2028-03-01").count { it.endsWith("08:00") })
        assertEquals(1, starts(t, "2028-02-01", "2028-03-01").count { it.endsWith("00:00") })
    }

    @Test fun kaputteTermineStoerenNicht() {
        val t = cal("""
            BEGIN:VEVENT
            SUMMARY:ohne Datum
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:Unsinn
            DTSTART:20261399T990000
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:kaputte Regel
            DTSTART:20260701T100000
            RRULE:FREQ=QUATSCH
            END:VEVENT
            Müllzeile""")
        assertEquals(listOf("2026-07-01T10:00"), starts(t, "2026-07-01", "2026-08-01"))
    }

    @Test(expected = NotACalendarException::class) fun webseiteIstKeinKalender() {
        IcsParser.parse("<!doctype html><html><body>Login</body></html>")
    }

    @Test fun schreibenUndWiederLesen() {
        val e = Event(
            uid = "a", title = "Ä, ö; \\ Test ".repeat(12).trim() + " 🎉", start = LocalDateTime.of(2026, 5, 4, 10, 15),
            end = LocalDateTime.of(2026, 5, 4, 11, 0), allDay = false, zone = berlin, location = "Köln",
            notes = "a\nb", rrule = "FREQ=WEEKLY;BYDAY=MO", exDates = setOf(LocalDateTime.of(2026, 5, 11, 10, 15)),
            reminders = listOf(-30, 0, 15, 1440),
        )
        val g = Event("b", "Ganztag", LocalDateTime.of(2026, 5, 4, 0, 0), LocalDateTime.of(2026, 5, 6, 0, 0), true, reminders = listOf(-540))
        val text = IcsWriter.write("Mein, Kalender", listOf(e, g))
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 })
        val back = IcsParser.parse(text)
        assertEquals("Mein, Kalender", back.name)
        assertEquals(listOf(e, g), back.events)
    }

    @Test fun serieTeilen() {
        val e = Event("a", "x", LocalDateTime.of(2026, 3, 2, 9, 0), LocalDateTime.of(2026, 3, 2, 10, 0), false, berlin, rrule = "FREQ=WEEKLY;COUNT=10")
        val key = LocalDateTime.of(2026, 4, 6, 9, 0)
        assertEquals(5, Recurrence.countBefore(e, key))
        val cut = Recurrence.endBefore(e, key)!!
        val o = Recurrence.expand("c", listOf(cut), LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), berlin)
        assertEquals(5, o.size)
        assertEquals("2026-03-30T09:00", o.last().start.toString())
        assertNull(Recurrence.endBefore(e, e.start))
    }
}
