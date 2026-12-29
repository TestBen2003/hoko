package de.hoko.kalender.core

import de.hoko.kalender.core.Holidays.Region
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HolidaysTest {
    private fun day(y: Int, r: Region, name: String) = Holidays.publicHolidays(y, r).firstOrNull { it.second == name }?.first?.toString()

    @Test fun ostern() {
        assertEquals("2024-03-31", Holidays.easter(2024).toString())
        assertEquals("2025-04-20", Holidays.easter(2025).toString())
        assertEquals("2026-04-05", Holidays.easter(2026).toString())
        assertEquals("2027-03-28", Holidays.easter(2027).toString())
        assertEquals("2038-04-25", Holidays.easter(2038).toString())
    }

    @Test fun bundeslaender() {
        assertEquals(9, Holidays.publicHolidays(2027, Region.DE).size)
        assertEquals("2026-11-18", day(2026, Region.SN, "Buß- und Bettag"))
        assertEquals("2027-11-17", day(2027, Region.SN, "Buß- und Bettag"))
        assertEquals("2027-05-27", day(2027, Region.NW, "Fronleichnam"))
        assertNull(day(2027, Region.BE, "Fronleichnam"))
        assertEquals("2027-10-31", day(2027, Region.HH, "Reformationstag"))
        assertEquals(13, Holidays.publicHolidays(2027, Region.AT).size)
    }

    @Test fun besondereTage() {
        val d = Holidays.specialDays(2026).associate { it.second to it.first.toString() }
        assertEquals("2026-05-10", d["Muttertag"])
        assertEquals("2026-11-29", d["1. Advent"])
        assertEquals("2026-12-20", d["4. Advent"])
        assertEquals("2026-02-16", d["Rosenmontag"])
        assertEquals("2026-03-29", d["Beginn der Sommerzeit"])
    }

    @Test fun ueberJahreswechsel() {
        val e = Holidays.events(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 2), Region.DE, false)
        assertEquals(listOf("1. Weihnachtstag", "2. Weihnachtstag", "Neujahr"), e.map { it.title })
    }
}
