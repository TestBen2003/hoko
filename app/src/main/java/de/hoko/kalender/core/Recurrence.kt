package de.hoko.kalender.core

import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

object Recurrence {
    private const val MAX_STEPS = 50_000

    /** Alle Vorkommen der Termine eines Kalenders, die [from] (inkl.) bis [to] (exkl.) berühren. */
    fun expand(calendarId: String, events: List<Event>, from: LocalDate, to: LocalDate, device: ZoneId): List<Occurrence> {
        val overrides = events.filter { it.recurrenceId != null }.groupBy { it.uid }
        val out = ArrayList<Occurrence>()
        for (e in events) {
            if (e.cancelled) continue
            if (!e.isRecurring || e.recurrenceId != null) {
                occurrence(calendarId, e, e.start, device).takeIf { it.touches(from, to) }?.let(out::add)
                continue
            }
            val skip = overrides[e.uid].orEmpty().map { convert(it.recurrenceId!!, it.zone, e.zone) }.toSet()
            val length = Duration.between(e.start, e.end)
            // Zwei Tage Puffer für Zeitzonen-Unterschiede
            val lower = from.atStartOfDay().minus(length).minusDays(2)
            val upper = to.atStartOfDay().plusDays(2)
            for (s in starts(e, lower, upper)) {
                if (s in e.exDates || s.toLocalDate().atStartOfDay() in e.exDates || s in skip) continue
                occurrence(calendarId, e, s, device).takeIf { it.touches(from, to) }?.let(out::add)
            }
        }
        return out
    }

    private fun Occurrence.touches(from: LocalDate, to: LocalDate) = firstDay < to && lastDay >= from

    private fun occurrence(calendarId: String, e: Event, start: LocalDateTime, device: ZoneId): Occurrence {
        val end = if (start == e.start) e.end else start.plus(Duration.between(e.start, e.end))
        return Occurrence(calendarId, e, convert(start, e.zone, device), convert(end, e.zone, device), start)
    }

    /** Rechnet Ortszeit um; ohne Zeitzone (ganztägig, "schwebend") bleibt sie, wie sie ist. */
    fun convert(t: LocalDateTime, from: ZoneId?, to: ZoneId?): LocalDateTime =
        if (from == null || to == null || from == to) t else t.atZone(from).withZoneSameInstant(to).toLocalDateTime()

    /** Beginnzeiten der Serie in Ortszeit des Termins, aufsteigend. */
    private fun starts(e: Event, lower: LocalDateTime, upper: LocalDateTime): Collection<LocalDateTime> {
        val out = sortedSetOf<LocalDateTime>()
        e.rDates.filterTo(out) { it >= lower && it < upper }
        // Der erste Termin zählt laut Standard immer dazu, auch wenn er nicht zur Regel passt.
        if (e.start >= lower && e.start < upper) out += e.start
        val rule = e.rrule?.let { runCatching { rule(it, e) }.getOrNull() } ?: return out
        val it = rule.iterator(e.start.toDmfs(e.allDay))
        if (lower > e.start) it.fastForward(lower.toDmfs(e.allDay))
        var steps = 0
        while (it.hasNext() && steps++ < MAX_STEPS) {
            val t = it.nextDateTime().toLocal()
            if (t >= upper) break
            if (t >= lower) out += t
        }
        return out
    }

    /** Die Regel wird komplett in Ortszeit gerechnet; nur UNTIL muss dafür umgerechnet werden. */
    private fun rule(text: String, e: Event): RecurrenceRule {
        val rule = RecurrenceRule(text, RecurrenceRule.RfcMode.RFC2445_LAX)
        rule.until?.let { u ->
            val local = u.toLocal()
            rule.until = when {
                e.allDay -> local.toDmfs(true)
                u.isAllDay -> local.toLocalDate().atTime(23, 59, 59).toDmfs(false)
                !u.isFloating && e.zone != null ->
                    local.atZone(ZoneOffset.UTC).withZoneSameInstant(e.zone).toLocalDateTime().toDmfs(false)
                else -> local.toDmfs(false)
            }
        }
        return rule
    }

    /** Serie so kürzen, dass das Vorkommen [key] und alle danach entfallen. null = nichts bleibt übrig. */
    fun endBefore(e: Event, key: LocalDateTime): Event? {
        if (key <= e.start) return null
        val parts = e.rrule.orEmpty().split(';')
            .filterNot { it.startsWith("UNTIL=", true) || it.startsWith("COUNT=", true) || it.isBlank() }
        return e.copy(
            rrule = (parts + "UNTIL=${until(key.minusSeconds(1), e.allDay, e.zone)}").joinToString(";"),
            rDates = e.rDates.filter { it < key }.toSet(),
        )
    }

    /** UNTIL-Wert: bei Terminen mit Zeitzone verlangt der Standard UTC. */
    fun until(last: LocalDateTime, allDay: Boolean, zone: ZoneId?): String {
        fun p(n: Int) = n.toString().padStart(2, '0')
        val t = if (allDay || zone == null) last else last.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()
        val date = "${t.year}${p(t.monthValue)}${p(t.dayOfMonth)}"
        return if (allDay) date else "${date}T${p(t.hour)}${p(t.minute)}${p(t.second)}" + if (zone != null) "Z" else ""
    }

    /** Wie viele Vorkommen liegen vor [key]? Gebraucht, um COUNT beim Teilen einer Serie richtig aufzuteilen. */
    fun countBefore(e: Event, key: LocalDateTime): Int = starts(e, e.start, key).count { it < key }

    private fun LocalDateTime.toDmfs(allDay: Boolean) =
        if (allDay) DateTime(year, monthValue - 1, dayOfMonth)
        else DateTime(year, monthValue - 1, dayOfMonth, hour, minute, second)

    private fun DateTime.toLocal(): LocalDateTime =
        if (isAllDay) LocalDate.of(year, month + 1, dayOfMonth).atStartOfDay()
        else LocalDateTime.of(year, month + 1, dayOfMonth, hours, minutes, seconds)
}
