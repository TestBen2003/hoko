package de.hoko.kalender.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

class IcsFile(val name: String?, val events: List<Event>)

class NotACalendarException : Exception("Unter diesem Link liegt kein Kalender")

/** Liest ICS (RFC 5545), nachsichtig gegenüber den üblichen Eigenheiten echter Kalender-Links. */
object IcsParser {
    private class Prop(val name: String, val params: Map<String, String>, val value: String)
    private class Component(val name: String) {
        val props = ArrayList<Prop>()
        val children = ArrayList<Component>()
        fun get(n: String) = props.firstOrNull { it.name == n }
        fun all(n: String) = props.filter { it.name == n }
        fun text(n: String) = get(n)?.let { unescape(it.value).trim() }.orEmpty()
    }

    private class Time(val local: LocalDateTime, val zone: ZoneId?, val isDate: Boolean) {
        fun inZone(target: ZoneId?): LocalDateTime =
            if (isDate || zone == null || target == null || zone == target) local
            else local.atZone(zone).withZoneSameInstant(target).toLocalDateTime()
    }

    fun parse(text: String): IcsFile {
        val roots = readComponents(text)
        val calendars = roots.filter { it.name == "VCALENDAR" }
        if (calendars.isEmpty()) throw NotACalendarException()
        val name = calendars.firstNotNullOfOrNull { c ->
            c.text("X-WR-CALNAME").ifEmpty { c.text("NAME") }.ifEmpty { null }
        }
        val events = calendars.flatMap { cal ->
            val zones = cal.children.filter { it.name == "VTIMEZONE" }.mapNotNull(::readZone).toMap()
            val calZone = cal.get("X-WR-TIMEZONE")?.let { Zones.byName(it.value) }
            cal.children.filter { it.name == "VEVENT" }.mapNotNull { c ->
                // Ein einzelner kaputter Termin darf nicht den ganzen Kalender verhindern.
                runCatching { readEvent(c, zones, calZone) }.getOrNull()
            }
        }
        return IcsFile(name, events)
    }

    private fun readComponents(text: String): List<Component> {
        val roots = ArrayList<Component>()
        val stack = ArrayDeque<Component>()
        for (line in unfold(text)) {
            val p = readProp(line) ?: continue
            when (p.name) {
                "BEGIN" -> {
                    val c = Component(p.value.trim().uppercase())
                    if (stack.isEmpty()) roots += c else stack.last().children += c
                    stack.addLast(c)
                }
                "END" -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.lastOrNull()?.props?.add(p)
            }
        }
        return roots
    }

    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.startsWith(' ') || line.startsWith('\t')) {
                current.append(line, 1, line.length)
            } else {
                if (current.isNotEmpty()) out += current.toString()
                current.setLength(0)
                current.append(line)
            }
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    private fun readProp(line: String): Prop? {
        var quoted = false
        val cuts = ArrayList<Int>()
        var colon = -1
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ';' -> if (!quoted) cuts += i
                ':' -> if (!quoted) { colon = i; break }
            }
        }
        if (colon < 0) return null
        cuts += colon
        val name = line.substring(0, cuts[0]).trim().uppercase().substringAfterLast('.')
        val params = HashMap<String, String>()
        for (i in 0 until cuts.size - 1) {
            val part = line.substring(cuts[i] + 1, cuts[i + 1])
            params[part.substringBefore('=').trim().uppercase()] = part.substringAfter('=', "").trim().trim('"')
        }
        return Prop(name, params, line.substring(colon + 1))
    }

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                i++
                out.append(if (s[i] == 'n' || s[i] == 'N') '\n' else s[i])
            } else out.append(c)
            i++
        }
        return out.toString()
    }

    private fun readZone(c: Component): Pair<String, ZoneId>? {
        val id = c.get("TZID")?.value?.trim() ?: return null
        Zones.byName(id)?.let { return id to it }
        c.get("X-LIC-LOCATION")?.let { Zones.byName(it.value) }?.let { return id to it }
        fun offset(kind: String) = c.children.lastOrNull { it.name == kind }?.get("TZOFFSETTO")
            ?.let { runCatching { ZoneOffset.of(it.value.trim()) }.getOrNull() }
        val standard = offset("STANDARD") ?: offset("DAYLIGHT") ?: return null
        return id to Zones.byOffsets(standard, offset("DAYLIGHT"))
    }

    private val dateRegex = Regex("""(\d{4})-?(\d{2})-?(\d{2})""")
    private val dateTimeRegex = Regex("""(\d{4})-?(\d{2})-?(\d{2})T(\d{2}):?(\d{2})(?::?(\d{2}))?(Z?)""", RegexOption.IGNORE_CASE)

    private fun readTime(value: String, params: Map<String, String>, zones: Map<String, ZoneId>, calZone: ZoneId?): Time? {
        val v = value.trim()
        dateRegex.matchEntire(v)?.let { m ->
            val (y, mo, d) = m.destructured
            return Time(LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).atStartOfDay(), null, true)
        }
        val m = dateTimeRegex.matchEntire(v) ?: return null
        val g = m.groupValues
        val local = LocalDateTime.of(
            LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()),
            LocalTime.of(g[4].toInt() % 24, g[5].toInt()),
        )
        val zone = when {
            g[7].isNotEmpty() -> ZoneOffset.UTC
            params["TZID"] != null -> params.getValue("TZID").let { zones[it] ?: Zones.byName(it) } ?: calZone
            else -> null
        }
        return Time(local, zone, false)
    }

    private fun readEvent(c: Component, zones: Map<String, ZoneId>, calZone: ZoneId?): Event? {
        fun times(name: String) = c.all(name).flatMap { p ->
            p.value.split(',').mapNotNull { readTime(it.substringBefore('/'), p.params, zones, calZone) }
        }
        val rrule = c.get("RRULE")?.value?.trim()?.ifEmpty { null }
        val start = times("DTSTART").firstOrNull() ?: return null
        // Einzeltermine in UTC bleiben UTC; Serien in UTC sollen der Kalender-Zeitzone folgen.
        val zone = if (start.zone == ZoneOffset.UTC && calZone != null && rrule != null) calZone else start.zone
        val from = start.inZone(zone)
        val endTime = times("DTEND").firstOrNull()
        val duration = c.get("DURATION")?.let { parseDuration(it.value) }
        var end = when {
            endTime != null -> endTime.inZone(zone)
            duration != null -> from.plus(duration)
            start.isDate -> from.plusDays(1)
            else -> from
        }
        val allDay = start.isDate || (c.text("X-MICROSOFT-CDO-ALLDAYEVENT").equals("TRUE", true) &&
            from.toLocalTime() == LocalTime.MIDNIGHT && end.toLocalTime() == LocalTime.MIDNIGHT)
        if (allDay && end <= from) end = from.plusDays(1)
        if (end < from) end = from

        return Event(
            uid = c.text("UID").ifEmpty { UUID.nameUUIDFromBytes("$from${c.text("SUMMARY")}".toByteArray()).toString() },
            title = c.text("SUMMARY").ifEmpty { "(Ohne Titel)" },
            start = from,
            end = end,
            allDay = allDay,
            zone = if (allDay) null else zone,
            location = c.text("LOCATION"),
            notes = htmlToText(c.text("DESCRIPTION")),
            url = c.text("URL"),
            rrule = rrule,
            exDates = times("EXDATE").map { it.inZone(zone) }.toSet(),
            rDates = times("RDATE").map { it.inZone(zone) }.toSet(),
            recurrenceId = times("RECURRENCE-ID").firstOrNull()?.inZone(zone),
            cancelled = c.text("STATUS").equals("CANCELLED", true),
            reminders = c.children.filter { it.name == "VALARM" }.mapNotNull { a ->
                val t = a.get("TRIGGER") ?: return@mapNotNull null
                if (t.params["RELATED"].equals("END", true)) return@mapNotNull null
                parseDuration(t.value)?.let { -it.toMinutes().toInt() }
            }.distinct().sorted(),
        )
    }

    private fun htmlToText(s: String): String {
        if (!s.contains(Regex("<(br|p|a|div|span|html|b|ul|li)\\b", RegexOption.IGNORE_CASE))) return s
        return s.replace(Regex("<br\\s*/?>|</p>|</div>|</li>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&amp;", "&")
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private val durationRegex =
        Regex("""([+-]?)P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?""", RegexOption.IGNORE_CASE)

    fun parseDuration(s: String): Duration? {
        val g = durationRegex.matchEntire(s.trim())?.groupValues ?: return null
        fun n(i: Int) = g[i].toLongOrNull() ?: 0
        val d = Duration.ofDays(n(2) * 7 + n(3)).plusHours(n(4)).plusMinutes(n(5)).plusSeconds(n(6))
        return if (g[1] == "-") d.negated() else d
    }
}

object IcsWriter {
    private val date = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val dateTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun write(name: String, events: List<Event>, now: Instant = Instant.now()): String = buildString {
        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//Hoko//Kalender//DE")
        line("X-WR-CALNAME:${escape(name)}")
        val stamp = dateTime.format(now.atZone(ZoneOffset.UTC)) + "Z"
        for (e in events) {
            line("BEGIN:VEVENT")
            line("UID:${e.uid}")
            line("DTSTAMP:$stamp")
            line("DTSTART${time(e, e.start)}")
            line("DTEND${time(e, e.end)}")
            line("SUMMARY:${escape(e.title)}")
            if (e.location.isNotEmpty()) line("LOCATION:${escape(e.location)}")
            if (e.notes.isNotEmpty()) line("DESCRIPTION:${escape(e.notes)}")
            if (e.url.isNotEmpty()) line("URL:${e.url.replace("\n", "")}")
            e.rrule?.let { line("RRULE:$it") }
            e.exDates.sorted().forEach { line("EXDATE${time(e, it)}") }
            e.rDates.sorted().forEach { line("RDATE${time(e, it)}") }
            e.recurrenceId?.let { line("RECURRENCE-ID${time(e, it)}") }
            if (e.cancelled) line("STATUS:CANCELLED")
            for (m in e.reminders) {
                line("BEGIN:VALARM")
                line("ACTION:DISPLAY")
                line("DESCRIPTION:${escape(e.title)}")
                line("TRIGGER:${if (m >= 0) "-" else ""}PT${kotlin.math.abs(m)}M")
                line("END:VALARM")
            }
            line("END:VEVENT")
        }
        line("END:VCALENDAR")
    }

    private fun time(e: Event, t: LocalDateTime) = when {
        e.allDay -> ";VALUE=DATE:${date.format(t)}"
        e.zone == null -> ":${dateTime.format(t)}"
        e.zone == ZoneOffset.UTC || e.zone.id == "UTC" -> ":${dateTime.format(t)}Z"
        // Feste Abstände wie "+02:00" sind keine gültige TZID.
        e.zone is ZoneOffset -> ":${dateTime.format(t.atZone(e.zone).withZoneSameInstant(ZoneOffset.UTC))}Z"
        else -> ";TZID=${e.zone.id}:${dateTime.format(t)}"
    }

    private fun escape(s: String) =
        s.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    /** Zeilen werden nach höchstens 75 Byte umbrochen, ohne Zeichen zu zerteilen. */
    private fun StringBuilder.line(s: String) {
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val size = when { cp < 0x80 -> 1; cp < 0x800 -> 2; cp < 0x10000 -> 3; else -> 4 }
            if (bytes + size > 74) { append("\r\n "); bytes = 1 }
            appendCodePoint(cp)
            bytes += size
            i += Character.charCount(cp)
        }
        append("\r\n")
    }
}
