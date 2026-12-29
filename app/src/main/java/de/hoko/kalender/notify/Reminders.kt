package de.hoko.kalender.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import de.hoko.kalender.R
import de.hoko.kalender.app
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import de.hoko.kalender.ui.Nav
import de.hoko.kalender.ui.whenText
import de.hoko.kalender.widget.Widgets
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Es gibt immer nur einen gestellten Wecker: für die nächste Erinnerung, das Ende des laufenden
 * Termins oder Mitternacht – je nachdem, was zuerst kommt. Danach wird neu gerechnet.
 */
object Reminders {
    private const val CHANNEL = "erinnerungen"
    private const val MAX_LEAD_DAYS = 32L

    class Due(val at: Instant, val occurrence: Occurrence)

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Terminerinnerungen", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    /** Alle Erinnerungen im Zeitraum ([from], [to]]. */
    fun between(s: Snapshot, from: Instant, to: Instant, zone: ZoneId = ZoneId.systemDefault()): List<Due> {
        val first = from.atZone(zone).toLocalDate().minusDays(2)
        val last = to.atZone(zone).toLocalDate().plusDays(MAX_LEAD_DAYS)
        return s.occurrences(first, last).flatMap { o ->
            s.reminders(o).map { Due(o.start.minusMinutes(it.toLong()).atZone(zone).toInstant(), o) }
        }.filter { it.at > from && it.at <= to }.sortedBy { it.at }
    }

    /** Fällige Erinnerungen aus dem Stand [due] zeigen, dann anhand von [next] den Wecker neu stellen. */
    @Synchronized
    fun tick(context: Context, due: Snapshot, next: Snapshot = due) {
        val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        val now = Instant.now()
        // War das Handy länger aus, höchstens einen Tag nachholen.
        val last = Instant.ofEpochMilli(prefs.getLong("last", now.toEpochMilli())).coerceAtLeast(now.minusSeconds(86_400))
        val local = LocalDateTime.now()
        for (d in between(due, last, now)) if (d.occurrence.end > local || d.occurrence.start >= local.minusMinutes(15)) show(context, d.occurrence)
        prefs.edit { putLong("last", now.toEpochMilli()) }

        val zone = ZoneId.systemDefault()
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(zone).toInstant().plusSeconds(1)
        val nextReminder = between(next, now, midnight).firstOrNull()?.at
        val nextEnd = next.on(LocalDate.now()).filter { !it.allDay && it.end > local }.minOfOrNull { it.end }?.atZone(zone)?.toInstant()
        val at = listOfNotNull(midnight, nextReminder, nextEnd).min()
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context, 0, Intent(context, TickReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        setAlarm(alarm, at.toEpochMilli(), pending)
    }

    private fun setAlarm(alarm: AlarmManager, at: Long, pending: PendingIntent) {
        if (alarm.canScheduleExactAlarms()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    private fun show(context: Context, o: Occurrence) {
        val text = listOf(whenText(o), o.event.location).filter { it.isNotBlank() }.joinToString("\n")
        val id = (o.event.uid + o.key).hashCode()
        val open = PendingIntent.getActivity(
            context, id, Nav.openEvent(context, o), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(context, id, o.event.title, text, open)
    }

    private fun post(context: Context, id: Int, title: String, text: String, open: PendingIntent) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val snooze = PendingIntent.getBroadcast(
            context, id,
            Intent(context, SnoozeReceiver::class.java).putExtra("id", id).putExtra("title", title).putExtra("text", text).putExtra("open", open),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(NotificationManager::class.java).notify(
            id,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_event)
                .setContentTitle(title)
                .setContentText(text.lineSequence().first())
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "In 10 Min. erinnern", snooze).build())
                .build(),
        )
    }

    internal fun snooze(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 0)
        context.getSystemService(NotificationManager::class.java).cancel(id)
        val pending = PendingIntent.getBroadcast(
            context, id, Intent(intent).putExtra("again", true).setAction("again"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        setAlarm(context.getSystemService(AlarmManager::class.java), System.currentTimeMillis() + 10 * 60_000, pending)
    }

    internal fun showAgain(context: Context, intent: Intent) {
        val open = androidx.core.content.IntentCompat.getParcelableExtra(intent, "open", PendingIntent::class.java) ?: return
        post(context, intent.getIntExtra("id", 0), intent.getStringExtra("title").orEmpty(), intent.getStringExtra("text").orEmpty(), open)
    }
}

/** Wecker, Neustart, Zeit- oder Zeitzonenwechsel, App-Update: fällige Erinnerungen zeigen und Widget auffrischen. */
class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        context.app.scope.launch {
            try {
                val s = context.app.store.load()
                Reminders.tick(context.app, s)
                Widgets.update(context.app, s)
            } finally {
                result.finish()
            }
        }
    }
}

class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("again", false)) Reminders.showAgain(context, intent) else Reminders.snooze(context, intent)
    }
}
