package de.hoko.kalender.ui

import de.hoko.kalender.core.Occurrence
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private fun pattern(p: String) = DateTimeFormatter.ofPattern(p, Locale.GERMANY)
private val month = pattern("LLLL yyyy")
private val shortDay = pattern("EEE, d. MMM")
private val shortDayYear = pattern("EEE, d. MMM yyyy")
private val longDay = pattern("EEEE, d. MMMM yyyy")
private val hhmm = pattern("H:mm")

fun monthTitle(m: YearMonth): String = month.format(m)
fun timeText(t: LocalTime): String = hhmm.format(t)
fun dateLong(d: LocalDate): String = longDay.format(d)
fun dateShort(d: LocalDate): String =
    (if (d.year == LocalDate.now().year) shortDay else shortDayYear).format(d)

/** "Heute · Di., 29. Dez." */
fun dayTitle(d: LocalDate): String = when (ChronoUnit.DAYS.between(LocalDate.now(), d)) {
    -1L -> "Gestern · "
    0L -> "Heute · "
    1L -> "Morgen · "
    2L -> "Übermorgen · "
    else -> ""
} + dateShort(d)

/** Zeitangabe, wie sie an einem bestimmten Tag in der Liste steht. */
fun shortTime(o: Occurrence, day: LocalDate): String = when {
    o.allDay && o.isMultiDay -> "bis ${dateShort(o.lastDay)}"
    o.allDay -> "ganztägig"
    !o.isMultiDay -> if (o.end == o.start) timeText(o.start.toLocalTime()) else "${timeText(o.start.toLocalTime())} – ${timeText(o.end.toLocalTime())}"
    day == o.firstDay -> "ab ${timeText(o.start.toLocalTime())}"
    day == o.lastDay -> "bis ${timeText(o.end.toLocalTime())}"
    else -> "ganztägig"
}

fun whenText(o: Occurrence): String = when {
    o.allDay && o.isMultiDay -> "${dateShort(o.firstDay)} – ${dateShort(o.lastDay)}"
    o.allDay -> "${dayTitle(o.firstDay)}, ganztägig"
    o.isMultiDay -> "${dateShort(o.firstDay)}, ${timeText(o.start.toLocalTime())} – ${dateShort(o.end.toLocalDate())}, ${timeText(o.end.toLocalTime())}"
    else -> "${dayTitle(o.firstDay)}, ${shortTime(o, o.firstDay)}"
}

fun reminderText(minutes: Int?, allDay: Boolean): String = when {
    minutes == null -> "Keine Erinnerung"
    allDay && (minutes <= 0 || (minutes % 1440 != 0)) -> {
        // Ganztägig: gerechnet ab Mitternacht, gezeigt als Uhrzeit
        val days = Math.floorDiv(minutes + 1439, 1440)
        val time = timeText(LocalTime.MIDNIGHT.minusMinutes(minutes.toLong()))
        when (days) { 0 -> "Am Tag um $time"; 1 -> "Am Vortag um $time"; else -> "$days Tage vorher um $time" }
    }
    minutes == 0 -> "Zu Beginn"
    minutes < 0 -> "${-minutes} Min. nach Beginn"
    minutes % 10080 == 0 -> if (minutes == 10080) "1 Woche vorher" else "${minutes / 10080} Wochen vorher"
    minutes % 1440 == 0 -> if (minutes == 1440) "1 Tag vorher" else "${minutes / 1440} Tage vorher"
    minutes % 60 == 0 -> "${minutes / 60} Std. vorher"
    else -> "$minutes Min. vorher"
}

val timedReminders = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080)
/** 9 Uhr am Tag, 18 Uhr am Vortag, 9 Uhr am Vortag, 9 Uhr zwei Tage / eine Woche vorher */
val allDayReminders = listOf(-540, 360, 900, 2340, 9540)

private val weekdayNames = mapOf("MO" to "Mo", "TU" to "Di", "WE" to "Mi", "TH" to "Do", "FR" to "Fr", "SA" to "Sa", "SU" to "So")

fun ruleMap(rrule: String): Map<String, String> =
    rrule.split(';').filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=') }

fun ruleText(rrule: String?): String {
    if (rrule == null) return "Einmalig"
    val r = ruleMap(rrule)
    val n = r["INTERVAL"]?.toIntOrNull() ?: 1
    val days = r["BYDAY"]?.split(',')?.map { d -> weekdayNames[d.takeLast(2).uppercase()]?.let { (d.dropLast(2).toIntOrNull()?.let { i -> if (i == -1) "letzter " else "$i. " } ?: "") + it } ?: d }
    val base = when (r["FREQ"]?.uppercase()) {
        "DAILY" -> if (n == 1) "Jeden Tag" else "Alle $n Tage"
        "WEEKLY" -> if (days?.size == 5 && days.none { it == "Sa" || it == "So" } && n == 1) "Montag bis Freitag" else
            (if (n == 1) "Jede Woche" else "Alle $n Wochen") + (days?.let { " am " + it.joinToString(", ") } ?: "")
        "MONTHLY" -> (if (n == 1) "Jeden Monat" else "Alle $n Monate") + (days?.let { " am " + it.joinToString(", ") } ?: "")
        "YEARLY" -> if (n == 1) "Jedes Jahr" else "Alle $n Jahre"
        else -> "Wiederholt sich"
    }
    val until = r["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
    return base + when {
        r["COUNT"] != null -> ", ${r["COUNT"]}-mal"
        until != null -> ", bis ${dateShort(until)}"
        else -> ""
    }
}
