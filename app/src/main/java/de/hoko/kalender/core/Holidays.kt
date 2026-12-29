package de.hoko.kalender.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Feiertage werden berechnet – funktioniert ohne Internet und für jedes Jahr. */
object Holidays {
    enum class Region(val label: String) {
        DE("Deutschland (nur bundesweite)"),
        BW("Baden-Württemberg"), BY("Bayern"), BE("Berlin"), BB("Brandenburg"), HB("Bremen"),
        HH("Hamburg"), HE("Hessen"), MV("Mecklenburg-Vorpommern"), NI("Niedersachsen"),
        NW("Nordrhein-Westfalen"), RP("Rheinland-Pfalz"), SL("Saarland"), SN("Sachsen"),
        ST("Sachsen-Anhalt"), SH("Schleswig-Holstein"), TH("Thüringen"),
        AT("Österreich"), CH("Schweiz (überregional)"),
    }

    fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100
        val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4; val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(y, n / 31, n % 31 + 1)
    }

    fun publicHolidays(y: Int, r: Region): List<Pair<LocalDate, String>> {
        val easter = easter(y)
        val out = ArrayList<Pair<LocalDate, String>>()
        fun fix(m: Int, d: Int, name: String) { out += LocalDate.of(y, m, d) to name }
        fun rel(days: Long, name: String) { out += easter.plusDays(days) to name }
        when (r) {
            Region.AT -> {
                fix(1, 1, "Neujahr"); fix(1, 6, "Heilige Drei Könige"); rel(1, "Ostermontag")
                fix(5, 1, "Staatsfeiertag"); rel(39, "Christi Himmelfahrt"); rel(50, "Pfingstmontag")
                rel(60, "Fronleichnam"); fix(8, 15, "Mariä Himmelfahrt"); fix(10, 26, "Nationalfeiertag")
                fix(11, 1, "Allerheiligen"); fix(12, 8, "Mariä Empfängnis")
                fix(12, 25, "Christtag"); fix(12, 26, "Stefanitag")
            }
            Region.CH -> {
                fix(1, 1, "Neujahr"); rel(-2, "Karfreitag"); rel(1, "Ostermontag"); rel(39, "Auffahrt")
                rel(50, "Pfingstmontag"); fix(8, 1, "Bundesfeier"); fix(12, 25, "Weihnachten"); fix(12, 26, "Stephanstag")
            }
            else -> {
                fun within(vararg x: Region) = r in x
                fix(1, 1, "Neujahr")
                if (within(Region.BW, Region.BY, Region.ST)) fix(1, 6, "Heilige Drei Könige")
                if ((r == Region.BE && y >= 2019) || (r == Region.MV && y >= 2023)) fix(3, 8, "Internationaler Frauentag")
                rel(-2, "Karfreitag")
                if (r == Region.BB) rel(0, "Ostersonntag")
                rel(1, "Ostermontag")
                fix(5, 1, "Tag der Arbeit")
                if (r == Region.BE && y == 2025) fix(5, 8, "Tag der Befreiung")
                rel(39, "Christi Himmelfahrt")
                if (r == Region.BB) rel(49, "Pfingstsonntag")
                rel(50, "Pfingstmontag")
                if (within(Region.BW, Region.BY, Region.HE, Region.NW, Region.RP, Region.SL)) rel(60, "Fronleichnam")
                if (r == Region.BE && y == 2028) fix(6, 17, "75. Jahrestag des Volksaufstands")
                if (within(Region.BY, Region.SL)) fix(8, 15, "Mariä Himmelfahrt")
                if (r == Region.TH && y >= 2019) fix(9, 20, "Weltkindertag")
                fix(10, 3, "Tag der Deutschen Einheit")
                if (y == 2017 || within(Region.BB, Region.MV, Region.SN, Region.ST, Region.TH) ||
                    (y >= 2018 && within(Region.HB, Region.HH, Region.NI, Region.SH))) fix(10, 31, "Reformationstag")
                if (within(Region.BW, Region.BY, Region.NW, Region.RP, Region.SL)) fix(11, 1, "Allerheiligen")
                if (r == Region.SN) {
                    out += LocalDate.of(y, 11, 23).with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)) to "Buß- und Bettag"
                }
                fix(12, 25, "1. Weihnachtstag"); fix(12, 26, "2. Weihnachtstag")
            }
        }
        return out.sortedBy { it.first }
    }

    /** Keine freien Tage, aber gut zu wissen. */
    fun specialDays(y: Int): List<Pair<LocalDate, String>> {
        val easter = easter(y)
        val advent4 = LocalDate.of(y, 12, 25).with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        fun lastSunday(m: Int) = LocalDate.of(y, m, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY))
        return listOf(
            LocalDate.of(y, 2, 14) to "Valentinstag",
            easter.minusDays(48) to "Rosenmontag",
            easter.minusDays(46) to "Aschermittwoch",
            lastSunday(3) to "Beginn der Sommerzeit",
            easter to "Ostersonntag",
            LocalDate.of(y, 5, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.SUNDAY)) to "Muttertag",
            easter.plusDays(49) to "Pfingstsonntag",
            lastSunday(10) to "Ende der Sommerzeit",
            LocalDate.of(y, 10, 31) to "Halloween",
            advent4.minusWeeks(3) to "1. Advent",
            LocalDate.of(y, 12, 6) to "Nikolaus",
            advent4.minusWeeks(2) to "2. Advent",
            advent4.minusWeeks(1) to "3. Advent",
            advent4 to "4. Advent",
            LocalDate.of(y, 12, 24) to "Heiligabend",
            LocalDate.of(y, 12, 31) to "Silvester",
        )
    }

    fun events(from: LocalDate, to: LocalDate, region: Region, special: Boolean): List<Event> =
        (from.year..to.year).flatMap { y ->
            (publicHolidays(y, region) + if (special) specialDays(y) else emptyList()).distinct()
        }.filter { it.first >= from && it.first < to }.map { (d, name) ->
            Event("feiertag-$d-$name", name, d.atStartOfDay(), d.plusDays(1).atStartOfDay(), allDay = true)
        }
}
