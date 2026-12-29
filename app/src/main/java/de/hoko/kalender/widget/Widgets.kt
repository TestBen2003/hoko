package de.hoko.kalender.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import de.hoko.kalender.R
import de.hoko.kalender.app
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import de.hoko.kalender.data.Sync
import de.hoko.kalender.ui.Nav
import de.hoko.kalender.ui.dayTitle
import de.hoko.kalender.ui.monthTitle
import de.hoko.kalender.ui.shortTime
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Monat mit Terminen, darunter die nächsten Termine. */
class CalendarWidget : HokoWidget()

/** Nur die Liste der nächsten Termine. */
class AgendaWidget : HokoWidget()

abstract class HokoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widgets.ACTION_MONTH -> {
                val step = intent.getIntExtra("step", 0)
                Widgets.setMonth(context, if (step == 0) YearMonth.now() else Widgets.month(context).plusMonths(step.toLong()))
                refresh(context)
            }
            Widgets.ACTION_SYNC -> async(context) { Sync.syncAll(context.app.store); Widgets.update(context.app, context.app.store.load()) }
            else -> super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context) = async(context) { Widgets.update(context.app, context.app.store.load()) }

    private fun async(context: Context, block: suspend () -> Unit) {
        val result = goAsync()
        context.app.scope.launch { try { block() } finally { result?.finish() } }
    }
}

object Widgets {
    const val ACTION_MONTH = "de.hoko.kalender.MONTH"
    const val ACTION_SYNC = "de.hoko.kalender.SYNC"
    private const val LIST_DAYS = 120L
    private const val LIST_MAX = 60

    // Welcher Monat zu sehen ist, gilt nur für heute – am nächsten Tag steht wieder der aktuelle da.
    private fun prefs(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
    fun setMonth(context: Context, m: YearMonth) =
        prefs(context).edit(commit = true) { putString("month", m.toString()); putString("day", LocalDate.now().toString()) }
    fun month(context: Context): YearMonth = prefs(context).run {
        if (getString("day", null) == LocalDate.now().toString()) YearMonth.parse(getString("month", null)) else YearMonth.now()
    }

    fun update(context: Context, s: Snapshot) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        for (id in manager.getAppWidgetIds(ComponentName(context, CalendarWidget::class.java))) {
            val o = manager.getAppWidgetOptions(id)
            val height = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 420
            manager.updateAppWidget(id, calendar(context, s, height))
        }
        for (id in manager.getAppWidgetIds(ComponentName(context, AgendaWidget::class.java))) {
            manager.updateAppWidget(id, agenda(context, s))
        }
    }

    fun calendar(context: Context, s: Snapshot, heightDp: Int): RemoteViews {
        val month = month(context)
        val today = LocalDate.now()
        val v = RemoteViews(context.packageName, R.layout.widget_calendar)
        header(context, v, monthTitle(month))
        v.setOnClickPendingIntent(R.id.prev, broadcast(context, ACTION_MONTH, -1))
        v.setOnClickPendingIntent(R.id.next, broadcast(context, ACTION_MONTH, 1))
        v.setOnClickPendingIntent(R.id.today, broadcast(context, ACTION_MONTH, 0))
        v.setViewVisibility(R.id.today, if (month == YearMonth.now()) View.GONE else View.VISIBLE)

        val first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val end = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).plusDays(1)
        val weeks = (first.until(end, java.time.temporal.ChronoUnit.DAYS) / 7).toInt()

        val showList = heightDp >= 300
        val listHeight = if (showList) (heightDp * 0.36f).coerceIn(100f, 260f) else 0f
        v.setViewVisibility(R.id.list_area, if (showList) View.VISIBLE else View.GONE)
        v.setViewLayoutHeight(R.id.list_area, listHeight, TypedValue.COMPLEX_UNIT_DIP)
        val row = (heightDp - listHeight - 82) / weeks
        val chips = ((row - 19) / 13).toInt().coerceIn(0, 6)

        val byDay = s.occurrences(first, end)
        v.removeAllViews(R.id.grid)
        for (w in 0 until weeks) {
            val week = RemoteViews(context.packageName, R.layout.widget_week)
            for (d in 0 until 7) {
                val day = first.plusDays(w * 7L + d)
                week.addView(R.id.week, day(context, s, day, byDay.filter { it.isOn(day) }, day == today, YearMonth.from(day) == month, chips))
            }
            v.addView(R.id.grid, week)
        }
        if (showList) list(context, v, s)
        return v
    }

    fun agenda(context: Context, s: Snapshot): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_agenda)
        header(context, v, "Nächste Termine")
        list(context, v, s)
        return v
    }

    private fun header(context: Context, v: RemoteViews, title: String) {
        v.setInt(R.id.background, "setImageAlpha", context.app.store.settings.widgetOpacity * 255 / 100)
        v.setTextViewText(R.id.title, title)
        v.setOnClickPendingIntent(R.id.title, activity(context, 1, Nav.home(context)))
        v.setOnClickPendingIntent(R.id.add, activity(context, 2, Nav.quickAdd(context)))
        v.setOnClickPendingIntent(R.id.sync, broadcast(context, ACTION_SYNC, 0))
    }

    private fun day(context: Context, s: Snapshot, day: LocalDate, events: List<Occurrence>, today: Boolean, inMonth: Boolean, max: Int): RemoteViews {
        val c = RemoteViews(context.packageName, R.layout.widget_day)
        c.setTextViewText(R.id.number, day.dayOfMonth.toString())
        c.setContentDescription(R.id.day, "${dayTitle(day)}, ${events.size} Termine")
        when {
            today -> {
                c.setInt(R.id.number, "setBackgroundResource", R.drawable.widget_today)
                c.setTextColorRes(R.id.number, R.color.widget_on_accent)
            }
            !inMonth -> c.setTextColorRes(R.id.number, R.color.widget_text_faint)
            day.dayOfWeek == DayOfWeek.SUNDAY -> c.setTextColorRes(R.id.number, R.color.widget_sunday)
        }
        c.setOnClickPendingIntent(R.id.day, activity(context, 1000 + day.toEpochDay().toInt(), Nav.day(context, day)))
        if (max == 0) {
            // Kein Platz für Text: ein Strich in der Farbe des ersten Termins
            events.firstOrNull()?.let {
                c.addView(R.id.chips, RemoteViews(context.packageName, R.layout.widget_dot).apply {
                    setColorStateList(R.id.dot, "setBackgroundTintList", ColorStateList.valueOf(s.color(it)))
                })
            }
            return c
        }
        val shown = if (events.size > max) events.take(max - 1) else events
        for (o in shown) c.addView(R.id.chips, RemoteViews(context.packageName, R.layout.widget_chip).apply {
            val color = s.color(o)
            val solid = o.allDay || o.isMultiDay
            setTextViewText(R.id.chip, o.event.title)
            setColorStateList(R.id.chip, "setBackgroundTintList", ColorStateList.valueOf(if (solid) color else (color and 0xFFFFFF) or 0x48000000))
            if (solid) setTextColor(R.id.chip, 0xFFFFFFFF.toInt()) else setTextColorRes(R.id.chip, R.color.widget_text)
        })
        if (events.size > shown.size) c.addView(R.id.chips, RemoteViews(context.packageName, R.layout.widget_more).apply {
            setTextViewText(R.id.more, "+${events.size - shown.size}")
        })
        return c
    }

    /** Farbe als Ressource setzen, damit sie dem Hell/Dunkel-Wechsel folgt. */
    private fun RemoteViews.setTextColorRes(view: Int, color: Int) = setColor(view, "setTextColor", color)

    private fun list(context: Context, v: RemoteViews, s: Snapshot) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(false).setViewTypeCount(2)
        var lastDay: LocalDate? = null
        val upcoming = s.occurrences(today, today.plusDays(LIST_DAYS)).filter { it.allDay || it.end > now }
            .sortedWith(compareBy({ maxOf(it.firstDay, today) }, { !it.allDay }, { it.start })).take(LIST_MAX)
        var n = 0L
        for (o in upcoming) {
            val day = maxOf(o.firstDay, today)
            if (day != lastDay) {
                lastDay = day
                items.addItem(n++, RemoteViews(context.packageName, R.layout.widget_list_day).apply {
                    setTextViewText(R.id.list_day, dayTitle(day))
                    if (day == today) setTextColorRes(R.id.list_day, R.color.widget_accent_text)
                    setOnClickFillInIntent(R.id.list_day, Nav.fillDay(day))
                })
            }
            items.addItem(n++, RemoteViews(context.packageName, R.layout.widget_list_event).apply {
                setTextViewText(R.id.event_title, o.event.title)
                setTextViewText(R.id.event_time, shortTime(o, day))
                val place = o.event.location.lineSequence().firstOrNull().orEmpty()
                setTextViewText(R.id.event_place, place)
                setViewVisibility(R.id.event_place, if (place.isBlank()) View.GONE else View.VISIBLE)
                setColorStateList(R.id.event_color, "setBackgroundTintList", ColorStateList.valueOf(s.color(o)))
                setOnClickFillInIntent(R.id.event, Nav.fillEvent(o))
            })
        }
        v.setRemoteAdapter(R.id.list, items.build())
        v.setEmptyView(R.id.list, R.id.empty)
        v.setPendingIntentTemplate(
            R.id.list,
            PendingIntent.getActivity(context, 3, Nav.home(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE),
        )
    }

    private fun activity(context: Context, code: Int, intent: Intent) =
        PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun broadcast(context: Context, action: String, step: Int) = PendingIntent.getBroadcast(
        context, step, Intent(context, CalendarWidget::class.java).setAction(action).putExtra("step", step),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
