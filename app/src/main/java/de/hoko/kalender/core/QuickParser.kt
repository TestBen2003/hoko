package de.hoko.kalender.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap

data class QuickEntry(
    val title: String,
    val date: LocalDate,
    val endDate: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val location: String = "",
    val rrule: String? = null,
    /** Hat der Text selbst ein Datum genannt? */
    val dateFromText: Boolean = false,
) {
    val allDay get() = startTime == null
}

/**
 * Versteht Eingaben wie "Zahnarzt morgen 14:30", "Kino Fr 20 Uhr @Cinemaxx",
 * "Urlaub 12.7. bis 26.7." oder "jeden Montag 19-21 Uhr Training".
 */
class QuickParser(private val now: LocalDateTime) {
    private val today = now.toLocalDate()

    private val dayNames = "(montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag)"
    private val months = "(jan(?:uar)?|jän(?:ner)?|feb(?:ruar)?|märz?|mrz|apr(?:il)?|mai|juni?|juli?|aug(?:ust)?|sept?(?:ember)?|okt(?:ober)?|nov(?:ember)?|dez(?:ember)?)\\.?"
    private val b = "(?<![\\p{L}\\d])"
    private val e = "(?![\\p{L}\\d])"

    private var rest = ""
    private var date: LocalDate? = null
    private var endDate: LocalDate? = null
    private var start: LocalTime? = null
    private var end: LocalTime? = null
    private var duration: Duration? = null
    private var rrule: String? = null
    private var dayPart: String? = null

    fun parse(input: String, defaultDate: LocalDate? = null): QuickEntry {
        rest = " ${input.trim()} "
        date = null; endDate = null; start = null; end = null; duration = null; rrule = null; dayPart = null

        findRecurrence()
        findTime()
        findDate()
        findDayPart()

        // "um 8 abends" → 20 Uhr
        start?.let { s ->
            if (dayPart in setOf("nachmittag", "abend") && s.hour in 1..11) {
                start = s.plusHours(12)
                end = end?.let { if (it.hour in 1..11) it.plusHours(12) else it }
            }
        }
        if (start == null) start = when (dayPart) {
            "früh", "morgen" -> LocalTime.of(8, 0)
            "vormittag" -> LocalTime.of(10, 0)
            "mittag" -> LocalTime.of(12, 0)
            "nachmittag" -> LocalTime.of(15, 0)
            "abend" -> LocalTime.of(19, 0)
            "nacht" -> LocalTime.of(22, 0)
            else -> null
        }

        val fromText = date != null
        var day = date ?: defaultDate ?: today
        // Uhrzeit heute schon vorbei und kein Tag genannt: dann ist morgen gemeint.
        if (!fromText && defaultDate == null && start?.let { it < now.toLocalTime() } == true) day = today.plusDays(1)

        var endDay = endDate ?: day
        var endTime = end
        start?.let { s ->
            if (endTime == null) {
                val stop = day.atTime(s).plus(duration ?: Duration.ofHours(1))
                endTime = stop.toLocalTime()
                if (endDate == null) endDay = stop.toLocalDate()
            } else if (endDate == null && endTime!! <= s) endDay = day.plusDays(1)
        }

        var location = ""
        Regex("(?:^|\\s)@\\s*(.+)$").find(rest)?.let {
            location = clean(it.groupValues[1])
            rest = rest.removeRange(it.range)
        }
        return QuickEntry(clean(rest).replaceFirstChar { it.uppercase() }, day, endDay, start, endTime, location, rrule, fromText)
    }

    private fun clean(s: String): String = s.replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([,;.])"), "$1").trim(' ', ',', ';', '-', '–')
        .replace(rx("\\s+(am|um|ab|bis|von|vom|den|der)$"), "").trim()

    /** Sucht das Muster; wenn [use] es annimmt, verschwindet es aus dem Titel. */
    private fun take(regex: Regex, use: (List<String>) -> Boolean): Boolean {
        for (m in regex.findAll(rest)) {
            if (use(m.groupValues)) {
                rest = rest.replaceRange(m.range, " ")
                return true
            }
        }
        return false
    }

    private fun r(p: String) = rx(b + p + e)

    private fun weekday(s: String): DayOfWeek? = when (s.lowercase().trimEnd('.').take(2)) {
        "mo" -> DayOfWeek.MONDAY; "di" -> DayOfWeek.TUESDAY; "mi" -> DayOfWeek.WEDNESDAY
        "do" -> DayOfWeek.THURSDAY; "fr" -> DayOfWeek.FRIDAY; "sa" -> DayOfWeek.SATURDAY
        "so" -> if (s.equals("sonnabend", true)) DayOfWeek.SATURDAY else DayOfWeek.SUNDAY
        else -> null
    }

    private fun month(s: String): Int? = when (s.lowercase().take(3)) {
        "jan", "jän" -> 1; "feb" -> 2; "mär", "mrz" -> 3; "apr" -> 4; "mai" -> 5; "jun" -> 6
        "jul" -> 7; "aug" -> 8; "sep" -> 9; "okt" -> 10; "nov" -> 11; "dez" -> 12
        else -> null
    }

    private fun number(s: String): Long? = s.toLongOrNull() ?: when (s.lowercase()) {
        "ein", "eine", "einem", "einer", "einen" -> 1L
        "zwei" -> 2L; "drei" -> 3L; "vier" -> 4L; "fünf" -> 5L; "sechs" -> 6L
        "sieben" -> 7L; "acht" -> 8L; "neun" -> 9L; "zehn" -> 10L
        else -> null
    }

    private fun byday(d: DayOfWeek) = d.name.take(2)

    private fun findRecurrence() {
        fun rule(s: String): Boolean { rrule = s; return true }
        fun nextOf(days: List<DayOfWeek>) { date = days.minOf { today.with(TemporalAdjusters.nextOrSame(it)) } }

        // jeden Montag (und Mittwoch), jeden zweiten Freitag
        if (take(r("jede[nr]?\\s+(?:(zweiten|2\\.|dritten|3\\.|vierten|4\\.)\\s+)?$dayNames((?:\\s*(?:,|und|&)\\s*$dayNames)*)")) { g ->
                val days = rx(dayNames).findAll(g[2] + " " + g[3]).mapNotNull { weekday(it.value) }.distinct().sorted().toList()
                val n = when (g[1].lowercase().take(1)) { "z", "2" -> 2; "d", "3" -> 3; "v", "4" -> 4; else -> 1 }
                nextOf(days)
                rule("FREQ=WEEKLY" + (if (n > 1) ";INTERVAL=$n" else "") + ";BYDAY=" + days.joinToString(",") { byday(it) })
            }) return
        if (take(r("${dayNames}s")) { g -> nextOf(listOf(weekday(g[1])!!)); rule("FREQ=WEEKLY;BYDAY=" + byday(weekday(g[1])!!)) }) return
        if (take(r("(?:werktags|jeden werktag|unter der woche)")) {
                nextOf(listOf(1, 2, 3, 4, 5).map { DayOfWeek.of(it) }); rule("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR")
            }) return
        if (take(r("alle\\s+(\\p{L}+|\\d{1,2})\\s+(tage|wochen|monate|jahre)")) { g ->
                val n = number(g[1]) ?: return@take false
                rule("FREQ=${freq(g[2])};INTERVAL=$n")
            }) return
        if (take(r("(?:jede[nrs]?\\s+(tag|woche|monat|jahr))")) { g -> rule("FREQ=" + freq(g[1])) }) return
        take(r("(täglich|wöchentlich|monatlich|jährlich)")) { g -> rule("FREQ=" + freq(g[1])) }
    }

    private fun freq(s: String) = when (s.lowercase().first()) { 't' -> "DAILY"; 'w' -> "WEEKLY"; 'm' -> "MONTHLY"; else -> "YEARLY" }

    private fun time(h: String, m: String): LocalTime? {
        val hour = h.toInt()
        val min = m.toIntOrNull() ?: 0
        return if (hour in 0..24 && min in 0..59 && (hour < 24 || min == 0)) LocalTime.of(hour % 24, min) else null
    }

    // Der Doppelpunkt in [.\\:] muss maskiert sein: Android liest "[:" sonst als Beginn einer POSIX-Klasse.
    private fun findTime() {
        val hm = "(\\d{1,2})(?:[.\\:](\\d{2}))?"
        fun range(g: List<String>): Boolean {
            val s = time(g[1], g[2]) ?: return false
            val t = time(g[3], g[4]) ?: return false
            start = s; end = t
            return true
        }
        val noDate = "(?![.\\:]?\\d)(?!\\.)"
        val found =
            take(rx("$b(?:von\\s+)?$hm\\s*(?:uhr)?\\s*(?:-|–|bis)\\s*$hm\\s*(?:uhr|h)$e"), ::range) ||
            take(rx("$b(?:von\\s+)?(\\d{1,2}):(\\d{2})\\s*(?:uhr)?\\s*(?:-|–|bis)\\s*(\\d{1,2})(?::(\\d{2}))?$noDate$e"), ::range) ||
            take(rx("${b}von\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(?:uhr\\s*)?bis\\s+(\\d{1,2})(?::(\\d{2}))?$noDate$e"), ::range) ||
            take(rx("$b(?:um\\s+|ab\\s+)?(\\d{1,2})\\s*uhr\\s*(\\d{2})$noDate$e")) { g -> time(g[1], g[2])?.also { start = it } != null } ||
            take(rx("$b(?:um\\s+|ab\\s+)?$hm\\s*uhr$e")) { g -> time(g[1], g[2])?.also { start = it } != null } ||
            take(rx("$b(?:um\\s+|ab\\s+)?(\\d{1,2}):(\\d{2})$e")) { g -> time(g[1], g[2])?.also { start = it } != null } ||
            take(rx("$b(?:um\\s+)?halb\\s+(\\d{1,2})(?:\\s*uhr)?$e")) { g ->
                val h = g[1].toInt()
                if (h in 1..24) { start = LocalTime.of(h - 1, 30); true } else false
            } ||
            take(rx("$b(?:um\\s+)?(viertel|fünf|zehn|zwanzig)\\s+(vor|nach)\\s+(\\d{1,2})(?:\\s*uhr)?$e")) { g ->
                val h = time(g[3], "") ?: return@take false
                val min = when (g[1].lowercase()) { "viertel" -> 15L; "fünf" -> 5L; "zehn" -> 10L; else -> 20L }
                start = if (g[2].equals("vor", true)) h.minusMinutes(min) else h.plusMinutes(min)
                true
            } ||
            take(rx("${b}um\\s+$hm(?![.\\:]?\\d)(?!\\.\\s*(?:\\d|\\p{L}))$e")) { g -> time(g[1], g[2])?.also { start = it } != null }
        if (found && end == null) {
            take(rx("$b(?:für\\s+)?(\\d{1,3})(?:[,.](\\d))?\\s*(stunden?|std\\.?|h|minuten|min\\.?)$e")) { g ->
                val value = "${g[1]}.${g[2].ifEmpty { "0" }}".toDouble()
                val minutes = (if (g[3].lowercase().startsWith("m")) value else value * 60).toLong()
                if (minutes <= 0) false else { duration = Duration.ofMinutes(minutes); true }
            }
        }
    }

    private fun makeDate(d: String, m: Int, y: String): LocalDate? {
        val day = d.toInt()
        val year = y.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        fun of(yy: Int) = runCatching { LocalDate.of(yy, m, day) }.getOrNull()
        if (year != null) return of(year)
        // Ohne Jahreszahl ist das nächste passende Datum gemeint (29.2. ggf. einige Jahre weiter).
        return (today.year..today.year + 8).firstNotNullOfOrNull { yy -> of(yy)?.takeIf { it >= today } }
    }

    private fun setRange(a: LocalDate?, z: LocalDate?): Boolean {
        if (a == null || z == null) return false
        date = a
        endDate = if (z >= a) z else z.plusYears(1)
        return true
    }

    private fun findDate() {
        val hadSeries = rrule != null && date != null
        val to = "\\s*(?:-|–|bis(?:\\s+zum)?)\\s*"
        val pre = "(?:am\\s+|vom\\s+|von\\s+|ab\\s+|den\\s+|der\\s+)?"
        val wd = "(?:(?:$dayNames|mo|di|mi|do|fr|sa|so)\\.?,?\\s+(?:den\\s+|dem\\s+)?)?"
        val year = "(\\d{4}|\\d{2}(?!\\s*uhr))?"
        // Bereiche
        if (take(rx("$b$pre(\\d{1,2})\\.(\\d{1,2})\\.$year$to(\\d{1,2})\\.(\\d{1,2})\\.$year$e")) { g ->
                setRange(month(g[2], g[3].ifEmpty { g[6] }, g[1]), month(g[5], g[6].ifEmpty { g[3] }, g[4]))
            }) return
        if (take(rx("$b$pre(\\d{1,2})\\.?$to(\\d{1,2})\\.(\\d{1,2})\\.$year$e")) { g ->
                setRange(month(g[3], g[4], g[1]), month(g[3], g[4], g[2]))
            }) return
        if (take(rx("$b$pre(\\d{1,2})\\.\\s*$months\\s*(\\d{4})?$to(\\d{1,2})\\.\\s*$months\\s*(\\d{4})?$e")) { g ->
                setRange(makeDate(g[1], month(g[2])!!, g[3].ifEmpty { g[6] }), makeDate(g[4], month(g[5])!!, g[6].ifEmpty { g[3] }))
            }) return
        if (take(rx("$b$pre(\\d{1,2})\\.?$to(\\d{1,2})\\.\\s*$months\\s*(\\d{4})?$e")) { g ->
                setRange(makeDate(g[1], month(g[3])!!, g[4]), makeDate(g[2], month(g[3])!!, g[4]))
            }) return
        // Einzelne Daten
        fun set(d: LocalDate?): Boolean { if (d == null) return false; date = d; return true }
        if (take(rx("$b(?:am\\s+|ab\\s+)?$wd(\\d{1,2})\\.(\\d{1,2})\\.?$year$e")) { g -> set(month(g[3], g[4], g[2])) }) return
        if (take(rx("$b(?:am\\s+|ab\\s+)?$wd(\\d{1,2})\\.\\s*$months\\s*(\\d{4})?$e")) { g -> set(makeDate(g[2], month(g[3])!!, g[4])) }) return
        if (take(Regex("$b(\\d{4})-(\\d{2})-(\\d{2})$e")) { g -> set(month(g[2], g[1], g[3])) }) return
        if (take(r("in\\s+(\\p{L}+|\\d{1,3})\\s+(tag|tagen|woche|wochen|monat|monaten|jahr|jahren)")) { g ->
                val n = number(g[1]) ?: return@take false
                set(when (g[2].lowercase().first()) {
                    't' -> today.plusDays(n); 'w' -> today.plusWeeks(n); 'm' -> today.plusMonths(n); else -> today.plusYears(n)
                })
            }) return
        if (take(r("übermorgen")) { set(today.plusDays(2)) }) return
        if (take(r("heute")) { set(today) }) return
        // "am Freitag morgen": hier ist der Morgen gemeint, nicht der nächste Tag
        val part = "(?=\\s*(?:morgen|früh|vormittag|mittag|nachmittag|abend|nacht)?s?$e)"
        val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        if (take(rx("${b}nächste\\s+woche\\s+$dayNames$part")) { g -> set(monday.plusDays(weekday(g[1])!!.value - 1L)) }) return
        if (take(rx("$b$dayNames\\s+nächste\\s+woche$e")) { g -> set(monday.plusDays(weekday(g[1])!!.value - 1L)) }) return
        if (hadSeries) return
        if (take(rx("$b(?:am\\s+|ab\\s+)?(?:(?:nächste[nr]?|kommende[nr]?|diese[nr]?)\\s+)?$dayNames$part")) { g ->
                set(today.with(TemporalAdjusters.next(weekday(g[1])!!)))
            }) return
        // Kürzel nur groß geschrieben – sonst wären "so" und "do" ständig ein Wochentag.
        if (take(Regex("$b(?:[Aa]m\\s+)?(Mo|Di|Mi|Do|Fr|Sa|So)\\.?$e")) { g -> set(today.with(TemporalAdjusters.next(weekday(g[1])!!))) }) return
        if (take(r("nächste\\s+woche")) { set(today.plusWeeks(1)) }) return
        take(rx("(?<!am )(?<!guten )${b}morgen$e")) { set(today.plusDays(1)) }
    }

    private fun month(m: String, y: String, d: String): LocalDate? = m.toInt().takeIf { it in 1..12 }?.let { makeDate(d, it, y) }

    private fun findDayPart() {
        val parts = "(früh|morgen|vormittag|mittag|nachmittag|abend|nacht)"
        fun use(g: List<String>): Boolean { dayPart = g[1].lowercase(); return true }
        if (take(r("${parts}s"), ::use)) return
        if (take(r("(?:am\\s+)$parts"), ::use)) return
        // Ein bloßes "Abend" im Titel ("Abend mit Anna") zählt nur direkt nach einer Tagesangabe.
        if (date != null) take(rx("(?<=\\s\\s)\\s*$parts$e"), ::use)
    }

    private companion object {
        /** Bei jedem Tastendruck wird neu gelesen – die Muster dafür nur einmal übersetzen. */
        val patterns = ConcurrentHashMap<String, Regex>()
        fun rx(pattern: String) = patterns.getOrPut(pattern) { Regex(pattern, RegexOption.IGNORE_CASE) }
    }
}
