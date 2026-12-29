package de.hoko.kalender.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SeriesEditorTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun t(s: String) = LocalDateTime.parse(s)
    private val series = Event("s", "Training", t("2027-01-04T19:00"), t("2027-01-04T20:00"), false, berlin, rrule = "FREQ=WEEKLY;COUNT=5;BYDAY=MO")
    private val other = Event("o", "Anderes", t("2027-01-05T10:00"), t("2027-01-05T11:00"), false, berlin)

    private fun all(events: List<Event>) =
        // Einmal durch die Datei schicken: so wird auch das Speichern mitgeprüft.
        Recurrence.expand("c", IcsParser.parse(IcsWriter.write("x", events)).events, LocalDate.of(2026, 1, 1), LocalDate.of(2028, 1, 1), berlin)
            .sortedWith(occurrenceOrder)
    private fun show(events: List<Event>) = all(events).filter { it.event.uid != "o" }.map { "${it.start} ${it.event.title}" }
    private fun occ(events: List<Event>, start: String) = all(events).first { it.start == t(start) }
        .let { o -> o.copy(event = events.first { it == o.event }) }

    @Test fun nurDieses() {
        val o = occ(listOf(series, other), "2027-01-11T19:00")
        val r = SeriesEditor.update(listOf(series, other), o, series.copy(title = "Turnier", start = t("2027-01-12T18:00"), end = t("2027-01-12T21:00")), Scope.THIS, berlin)
        val expected = listOf("2027-01-04T19:00 Training", "2027-01-12T18:00 Turnier", "2027-01-18T19:00 Training", "2027-01-25T19:00 Training", "2027-02-01T19:00 Training")
        assertEquals(expected, show(r))
        assertTrue(other in r)
        // Das Einzelstück nochmal ändern, dann löschen: Original darf nicht wiederkommen.
        val o2 = occ(r, "2027-01-12T18:00")
        val r2 = SeriesEditor.update(r, o2, o2.event.copy(title = "Finale"), Scope.THIS, berlin)
        assertEquals(expected.map { it.replace("Turnier", "Finale") }, show(r2))
        assertEquals(expected - "2027-01-12T18:00 Turnier", show(SeriesEditor.delete(r, o2, Scope.THIS)))
        assertEquals(emptyList<String>(), show(SeriesEditor.delete(r, o2, Scope.ALL)))
    }

    @Test fun alleVerschiebenNimmtAusnahmenMit() {
        val events = SeriesEditor.delete(listOf(series), occ(listOf(series), "2027-01-11T19:00"), Scope.THIS)
        val o = occ(events, "2027-01-18T19:00")
        val r = SeriesEditor.update(events, o, o.event.copy(start = t("2027-01-19T20:00"), end = t("2027-01-19T22:00")), Scope.ALL, berlin)
        assertEquals(listOf("2027-01-05T20:00", "2027-01-19T20:00", "2027-01-26T20:00", "2027-02-02T20:00"), all(r).map { it.start.toString() })
        assertEquals("2027-01-05T22:00", all(r).first().end.toString())
    }

    @Test fun diesesUndFolgende() {
        val o = occ(listOf(series), "2027-01-18T19:00")
        val r = SeriesEditor.update(listOf(series), o, o.event.copy(title = "Neu", start = t("2027-01-18T17:00"), end = t("2027-01-18T18:00")), Scope.FOLLOWING, berlin)
        assertEquals(listOf("2027-01-04T19:00 Training", "2027-01-11T19:00 Training", "2027-01-18T17:00 Neu", "2027-01-25T17:00 Neu", "2027-02-01T17:00 Neu"), show(r))
    }

    @Test fun loeschen() {
        val e = listOf(series, other)
        val o = occ(e, "2027-01-18T19:00")
        assertEquals(4, show(SeriesEditor.delete(e, o, Scope.THIS)).size)
        assertEquals(listOf("2027-01-04T19:00 Training", "2027-01-11T19:00 Training"), show(SeriesEditor.delete(e, o, Scope.FOLLOWING)))
        assertEquals(listOf(other), SeriesEditor.delete(e, o, Scope.ALL))
        assertEquals(listOf(other), SeriesEditor.delete(e, occ(e, "2027-01-04T19:00"), Scope.FOLLOWING))
    }

    @Test fun serieGanztaegigMachen() {
        val o = occ(listOf(series), "2027-01-11T19:00")
        val r = SeriesEditor.update(listOf(series), o, o.event.copy(allDay = true, start = t("2027-01-11T00:00"), end = t("2027-01-12T00:00")), Scope.ALL, berlin)
        assertEquals(5, all(r).size)
        assertTrue(all(r).all { it.allDay && !it.isMultiDay })
    }

    @Test fun andereZeitzone() {
        val ny = Event("n", "Call", t("2027-01-04T10:00"), t("2027-01-04T11:00"), false, ZoneId.of("America/New_York"), rrule = "FREQ=WEEKLY;COUNT=2")
        val o = occ(listOf(ny), "2027-01-04T16:00")
        val r = SeriesEditor.update(listOf(ny), o, ny.copy(start = t("2027-01-04T17:00"), end = t("2027-01-04T18:00")), Scope.THIS, berlin)
        assertEquals(listOf("2027-01-04T17:00", "2027-01-11T16:00"), all(r).map { it.start.toString() })
    }
}
