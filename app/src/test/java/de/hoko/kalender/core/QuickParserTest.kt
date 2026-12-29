package de.hoko.kalender.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class QuickParserTest {
    // Dienstag, 29.12.2026, 16:00
    private val now = LocalDateTime.of(2026, 12, 29, 16, 0)

    private fun check(input: String, title: String, from: String, to: String? = null, rrule: String? = null, loc: String = "", default: LocalDate? = null) {
        val q = QuickParser(now).parse(input, default)
        val s = q.date.toString() + (q.startTime?.let { "T$it" } ?: "")
        val e = q.endDate.toString() + (q.endTime?.let { "T$it" } ?: "")
        assertEquals("Titel: $input", title, q.title)
        assertEquals("Beginn: $input", from, s)
        if (to != null) assertEquals("Ende: $input", to, e)
        assertEquals("Serie: $input", rrule, q.rrule)
        assertEquals("Ort: $input", loc, q.location)
    }

    @Test fun datumUndUhrzeit() {
        check("Zahnarzt morgen 14:30", "Zahnarzt", "2026-12-30T14:30", "2026-12-30T15:30")
        check("morgen um 14 Uhr Zahnarzt", "Zahnarzt", "2026-12-30T14:00")
        check("Kino Fr 20 Uhr @Cinemaxx Mitte", "Kino", "2027-01-01T20:00", loc = "Cinemaxx Mitte")
        check("Essen @Luigi übermorgen 19 Uhr", "Essen", "2026-12-31T19:00", loc = "Luigi")
        check("Meeting am Montag von 14 bis 16 Uhr", "Meeting", "2027-01-04T14:00", "2027-01-04T16:00")
        check("Meeting 14-15:30 Uhr 5.1.", "Meeting", "2027-01-05T14:00", "2027-01-05T15:30")
        check("Meeting 5.1. 14:00-15:30", "Meeting", "2027-01-05T14:00", "2027-01-05T15:30")
        check("Friseur 12.3. 9.30 Uhr", "Friseur", "2027-03-12T09:30")
        check("Friseur 12.03.2028 um 9", "Friseur", "2028-03-12T09:00")
        check("Party Samstag 20 Uhr bis 2 Uhr", "Party", "2027-01-02T20:00", "2027-01-03T02:00")
        check("Sport heute 18 Uhr 90 min", "Sport", "2026-12-29T18:00", "2026-12-29T19:30")
        check("Sport heute 18 Uhr für 1,5 Stunden", "Sport", "2026-12-29T18:00", "2026-12-29T19:30")
        check("Arzt in 3 Tagen um halb 9", "Arzt", "2027-01-01T08:30")
        check("Arzt in zwei Wochen viertel nach 10", "Arzt", "2027-01-12T10:15")
        check("Silvester 31. Dezember 23:30", "Silvester", "2026-12-31T23:30", "2027-01-01T00:30")
        check("Call Fr, 8.1. 10 Uhr", "Call", "2027-01-08T10:00")
        check("Treffen 17 Uhr 45", "Treffen", "2026-12-29T17:45")
    }

    @Test fun ohneTag() {
        check("Anruf 18 Uhr", "Anruf", "2026-12-29T18:00")
        check("Anruf 9 Uhr", "Anruf", "2026-12-30T09:00") // heute schon vorbei
        check("Anruf 9 Uhr", "Anruf", "2027-02-02T09:00", default = LocalDate.of(2027, 2, 2))
        check("Müll rausbringen", "Müll rausbringen", "2027-02-02", "2027-02-02", default = LocalDate.of(2027, 2, 2))
        check("Anruf morgen", "Anruf", "2026-12-30", default = LocalDate.of(2027, 2, 2))
    }

    @Test fun ganztaegigUndBereiche() {
        check("Geburtstag Oma 12.3.", "Geburtstag Oma", "2027-03-12", "2027-03-12")
        check("Urlaub 12.7. bis 26.7.", "Urlaub", "2027-07-12", "2027-07-26")
        check("Urlaub vom 12.-26.7.", "Urlaub", "2027-07-12", "2027-07-26")
        check("Urlaub 3. bis 5. Mai", "Urlaub", "2027-05-03", "2027-05-05")
        check("Urlaub 28. März bis 5. April 2028", "Urlaub", "2028-03-28", "2028-04-05")
        check("Skifahren 30.12. - 3.1.", "Skifahren", "2026-12-30", "2027-01-03")
        check("Schaltparty 29.2.", "Schaltparty", "2028-02-29")
    }

    @Test fun tageszeiten() {
        check("Joggen morgen früh", "Joggen", "2026-12-30T08:00")
        check("Joggen heute abend", "Joggen", "2026-12-29T19:00")
        check("Kochen Freitagabend", "Kochen", "2027-01-01T19:00")
        check("Kochen Freitag um 8 abends", "Kochen", "2027-01-01T20:00")
        check("Brunch am Sonntag vormittag", "Brunch", "2027-01-03T10:00")
        check("Laufen Freitag morgen", "Laufen", "2027-01-01T08:00")
    }

    @Test fun serien() {
        check("jeden Montag 19-21 Uhr Training", "Training", "2027-01-04T19:00", "2027-01-04T21:00", "FREQ=WEEKLY;BYDAY=MO")
        check("Yoga jeden Dienstag und Donnerstag 18 Uhr", "Yoga", "2026-12-29T18:00", rrule = "FREQ=WEEKLY;BYDAY=TU,TH")
        check("Putzen jeden zweiten Samstag", "Putzen", "2027-01-02", rrule = "FREQ=WEEKLY;INTERVAL=2;BYDAY=SA")
        check("Tabletten täglich 20 Uhr", "Tabletten", "2026-12-29T20:00", rrule = "FREQ=DAILY")
        check("Geburtstag Tim 4. Mai jedes Jahr", "Geburtstag Tim", "2027-05-04", rrule = "FREQ=YEARLY")
        check("Miete alle 3 Monate ab 1.2.", "Miete", "2027-02-01", rrule = "FREQ=MONTHLY;INTERVAL=3")
        check("montags 7 Uhr Schwimmen", "Schwimmen", "2027-01-04T07:00", rrule = "FREQ=WEEKLY;BYDAY=MO")
    }

    @Test fun laesstNormaleWoerterInRuhe() {
        check("so ein Tag", "So ein Tag", "2026-12-29")
        check("Mit Anna was machen, do it", "Mit Anna was machen, do it", "2026-12-29")
        check("Raum 204 streichen", "Raum 204 streichen", "2026-12-29")
        check("Abendessen mit 5 Leuten morgen 19 Uhr", "Abendessen mit 5 Leuten", "2026-12-30T19:00")
        check("Uhr reparieren", "Uhr reparieren", "2026-12-29")
        check("Elternabend 12.1. 19:30", "Elternabend", "2027-01-12T19:30")
        check("", "", "2026-12-29")
    }

    @Test fun ungueltigesBleibtImTitel() {
        check("Test 35.13.", "Test 35.13.", "2026-12-29")
        check("Test 25:99", "Test 25:99", "2026-12-29")
    }
}
