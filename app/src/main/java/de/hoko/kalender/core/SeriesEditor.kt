package de.hoko.kalender.core

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class Scope { THIS, FOLLOWING, ALL }

/** Ändern und Löschen in den Terminen eines eigenen Kalenders – auch bei Serien. */
object SeriesEditor {
    /**
     * [edited] enthält die neuen Werte, wie sie im Formular stehen (Handy-Zeitzone, Beginn des
     * angetippten Vorkommens [occ]).
     */
    fun update(events: List<Event>, occ: Occurrence, edited: Event, scope: Scope, device: ZoneId): List<Event> {
        val old = occ.event
        val zone = if (edited.allDay) null else old.zone ?: device
        val new = edited.copy(
            uid = old.uid, zone = zone,
            start = Recurrence.convert(edited.start, if (edited.allDay) null else device, zone),
            end = Recurrence.convert(edited.end, if (edited.allDay) null else device, zone),
        )
        if (!old.isRecurring) {
            return events.map { if (it === old || it == old) new.copy(recurrenceId = old.recurrenceId?.let { r -> moveId(r, old, new) }, rrule = if (old.recurrenceId != null) null else new.rrule) else it }
        }
        val key = occ.key
        val days = ChronoUnit.DAYS.between(key.toLocalDate(), new.start.toLocalDate())
        /** Verschiebt Ausnahmen der Serie um denselben Abstand wie den Termin selbst. */
        fun move(t: LocalDateTime) = t.toLocalDate().plusDays(days).atTime(new.start.toLocalTime())
        val rule = if (new.rrule == old.rrule) shiftWeekdays(old.rrule, days) else new.rrule

        return when (scope) {
            Scope.THIS -> events.filterNot { it.isOverrideOf(old, key) } +
                new.copy(rrule = null, exDates = emptySet(), rDates = emptySet(), recurrenceId = overrideId(key, old, new))

            Scope.ALL -> {
                val start = move(old.start)
                val length = java.time.Duration.between(new.start, new.end)
                events.map {
                    when {
                        it == old -> new.copy(
                            start = start, end = start.plus(length), rrule = rule,
                            exDates = old.exDates.map(::move).toSet(), rDates = old.rDates.map(::move).toSet(),
                        )
                        it.uid == old.uid && it.recurrenceId != null -> it.copy(recurrenceId = move(it.idIn(old)).let { id -> overrideId(id, new, it) })
                        else -> it
                    }
                }
            }

            Scope.FOLLOWING -> {
                val head = Recurrence.endBefore(old, key) ?: return update(events, occ, edited, Scope.ALL, device)
                val uid = UUID.randomUUID().toString()
                val tail = new.copy(
                    uid = uid,
                    rrule = if (new.rrule == old.rrule) reduceCount(rule, Recurrence.countBefore(old, key)) else rule,
                    exDates = old.exDates.filter { it >= key }.map(::move).toSet(),
                    rDates = old.rDates.filter { it > key }.map(::move).toSet(),
                )
                events.map {
                    when {
                        it == old -> head
                        it.uid == old.uid && it.recurrenceId != null && it.idIn(old) >= key ->
                            it.copy(uid = uid, recurrenceId = overrideId(move(it.idIn(old)), new, it))
                        else -> it
                    }
                } + tail
            }
        }
    }

    /** "Jeden Montag" mit Beginn an einem Dienstag: Beginn auf den ersten passenden Tag schieben. */
    fun alignStart(e: Event): Event {
        val rule = e.rrule ?: return e
        if (!rule.contains("FREQ=WEEKLY", true)) return e
        val days = rule.split(';').firstOrNull { it.startsWith("BYDAY=", true) }?.substring(6)?.split(',').orEmpty()
        val shift = (0L..6L).firstOrNull { n -> days.any { e.start.plusDays(n).dayOfWeek.name.startsWith(it, true) } } ?: 0
        return e.copy(start = e.start.plusDays(shift), end = e.end.plusDays(shift))
    }

    fun delete(events: List<Event>, occ: Occurrence, scope: Scope): List<Event> {
        val old = occ.event
        if (old.recurrenceId != null && scope != Scope.ALL) {
            // Verschobenes Einzelstück: weg damit, und auch das Original nicht wieder auftauchen lassen.
            return events.filterNot { it == old }.map {
                if (it.uid == old.uid && it.isRecurring) it.copy(exDates = it.exDates + old.idIn(it)) else it
            }
        }
        if (!old.isRecurring && old.recurrenceId == null) return events.filterNot { it == old }
        return when (scope) {
            Scope.THIS -> events.filterNot { it.isOverrideOf(old, occ.key) }
                .map { if (it == old) old.copy(exDates = old.exDates + occ.key) else it }
            Scope.FOLLOWING -> {
                val head = Recurrence.endBefore(old, occ.key) ?: return delete(events, occ, Scope.ALL)
                events.filterNot { it.uid == old.uid && it.recurrenceId != null && it.idIn(old) >= occ.key }
                    .map { if (it == old) head else it }
            }
            Scope.ALL -> events.filterNot { it.uid == old.uid }
        }
    }

    private fun Event.idIn(master: Event) = Recurrence.convert(recurrenceId!!, zone, master.zone)
    private fun Event.isOverrideOf(master: Event, key: LocalDateTime) =
        uid == master.uid && recurrenceId != null && idIn(master) == key

    /** RECURRENCE-ID steht in der Zeitzone des Einzelstücks. */
    private fun overrideId(key: LocalDateTime, master: Event, override: Event) = Recurrence.convert(key, master.zone, override.zone)
    private fun moveId(id: LocalDateTime, old: Event, new: Event) = Recurrence.convert(id, old.zone, new.zone)

    private fun shiftWeekdays(rrule: String?, days: Long): String? {
        if (rrule == null || days % 7 == 0L || !rrule.contains("FREQ=WEEKLY", true)) return rrule
        return rrule.split(';').joinToString(";") { part ->
            if (!part.startsWith("BYDAY=", true)) part
            else "BYDAY=" + part.substring(6).split(',').joinToString(",") { d ->
                DayOfWeek.entries.firstOrNull { it.name.startsWith(d.trim(), true) }?.plus(days)?.name?.take(2) ?: d
            }
        }
    }

    private fun reduceCount(rrule: String?, before: Int) = rrule?.split(';')?.joinToString(";") {
        if (it.startsWith("COUNT=", true)) "COUNT=" + (it.substring(6).toInt() - before).coerceAtLeast(1) else it
    }
}
