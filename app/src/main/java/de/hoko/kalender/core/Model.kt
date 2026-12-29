package de.hoko.kalender.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Ein Termin, so wie er in einer ICS-Datei steht.
 *
 * [start]/[end] sind Ortszeit in [zone]; [zone] ist null bei ganztägigen Terminen und bei Terminen
 * ohne Zeitzone (die gelten dann in der Zeitzone des Handys). [end] ist exklusiv.
 */
data class Event(
    val uid: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val zone: ZoneId? = null,
    val location: String = "",
    val notes: String = "",
    val url: String = "",
    val rrule: String? = null,
    val exDates: Set<LocalDateTime> = emptySet(),
    val rDates: Set<LocalDateTime> = emptySet(),
    /** Gesetzt, wenn dieser Termin genau ein Vorkommen einer Serie ersetzt. */
    val recurrenceId: LocalDateTime? = null,
    val cancelled: Boolean = false,
    /** Minuten vor Beginn; negativ = nach Beginn (z. B. -540 = 9 Uhr am Tag eines ganztägigen Termins). */
    val reminders: List<Int> = emptyList(),
) {
    val isRecurring get() = rrule != null || rDates.isNotEmpty()
}

/** Ein konkretes Vorkommen, umgerechnet in die Zeitzone des Handys. */
data class Occurrence(
    val calendarId: String,
    val event: Event,
    val start: LocalDateTime,
    val end: LocalDateTime,
    /** Ursprünglicher Beginn in der Zeitzone des Termins – identifiziert das Vorkommen in der Serie. */
    val key: LocalDateTime,
) {
    val allDay get() = event.allDay
    val firstDay: LocalDate get() = start.toLocalDate()
    val lastDay: LocalDate get() = if (end > start) end.minusNanos(1).toLocalDate() else firstDay
    val isMultiDay get() = lastDay != firstDay
    fun isOn(day: LocalDate) = day in firstDay..lastDay
}

/** Ganztägige zuerst, dann nach Uhrzeit. */
val occurrenceOrder: Comparator<Occurrence> =
    compareBy({ it.firstDay }, { !it.allDay }, { it.start }, { it.event.title.lowercase() })
