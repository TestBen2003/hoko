package de.hoko.kalender.ui

import android.content.Context
import android.content.Intent
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.IcsParser
import de.hoko.kalender.core.IcsWriter
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Wege in die App – von Widget, Benachrichtigung und Schnelleingabe. */
object Nav {
    fun home(context: Context): Intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun fillDay(day: LocalDate): Intent = Intent().putExtra("day", day.toString())
    fun fillEvent(o: Occurrence): Intent = Intent().putExtra("calendar", o.calendarId).putExtra("uid", o.event.uid)
        .putExtra("key", o.key.toString()).putExtra("day", o.firstDay.toString())

    fun openEvent(context: Context, o: Occurrence): Intent = home(context).putExtras(fillEvent(o))

    /** Schnelleingabe mit offener Tastatur. */
    fun quickAdd(context: Context, day: LocalDate? = null, time: LocalTime? = null): Intent =
        Intent(context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("day", day?.toString()).putExtra("time", time?.toString()).putExtra("keyboard", true)

    /** Tagesübersicht mit Eingabefeld. */
    fun day(context: Context, day: LocalDate): Intent =
        Intent(context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("day", day.toString()).putExtra("list", true)

    fun editDraft(context: Context, calendarId: String, event: Event): Intent =
        home(context).putExtra("draft", IcsWriter.write("", listOf(event))).putExtra("calendar", calendarId)

    fun readDraft(intent: Intent): Pair<String, Event>? {
        val text = intent.getStringExtra("draft") ?: return null
        return intent.getStringExtra("calendar").orEmpty() to IcsParser.parse(text).events.first()
    }

    fun readDay(intent: Intent): LocalDate? = intent.getStringExtra("day")?.let(LocalDate::parse)

    fun readOccurrence(intent: Intent, s: Snapshot): Occurrence? {
        val uid = intent.getStringExtra("uid") ?: return null
        val calendar = intent.getStringExtra("calendar")
        val key = LocalDateTime.parse(intent.getStringExtra("key") ?: return null)
        val day = readDay(intent) ?: return null
        return s.occurrences(day.minusDays(1), day.plusDays(2)).firstOrNull { it.calendarId == calendar && it.event.uid == uid && it.key == key }
    }
}
