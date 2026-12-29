package de.hoko.kalender

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.appwidget.AppWidgetHostView
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import de.hoko.kalender.core.Event
import de.hoko.kalender.data.CalType
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Colors
import de.hoko.kalender.data.Snapshot
import de.hoko.kalender.ui.*
import de.hoko.kalender.widget.Widgets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Bedient die echten Oberflächen und legt Bilder davon unter app/build/screenshots ab. */
@RunWith(RobolectricTestRunner::class)
class ScreenTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app: App = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now()

    private fun ev(title: String, day: Long, from: String?, to: String? = null, days: Long = 1, loc: String = "", rrule: String? = null): Event {
        val d = today.plusDays(day)
        return if (from == null) Event("$title$day", title, d.atStartOfDay(), d.plusDays(days).atStartOfDay(), true, location = loc, rrule = rrule)
        else Event("$title$day", title, d.atTime(LocalTime.parse(from)), d.atTime(LocalTime.parse(to!!)), false, ZoneId.systemDefault(), location = loc, rrule = rrule, reminders = listOf(30))
    }

    private lateinit var data: Snapshot
    @Before fun fill() = runBlocking {
        app.startup.join()
        val s = app.store.load()
        app.store.editEvents(s.local.first().id) {
            listOf(
                ev("Zahnarzt", 1, "14:30", "15:30", loc = "Dr. Weber, Hauptstr. 5"), ev("Kino mit Anna", 3, "20:00", "22:30", loc = "Cinemaxx"),
                ev("Yoga", -20, "18:00", "19:30", rrule = "FREQ=WEEKLY"), ev("Skiurlaub", 10, null, days = 6), ev("Teamrunde", 1, "15:00", "16:00"),
                ev("Mittagessen", 1, "12:00", "13:00"), ev("Einkaufen", 1, "17:00", "17:30"), ev("Oma anrufen", 0, "23:00", "23:30"),
                ev("Friseur", -10, "10:00", "11:00"), ev("Steuer", -15, "09:00", "12:00"),
            )
        }
        val c = CalendarInfo(id = "verein", name = "SV Musterstadt", type = CalType.SUBSCRIPTION, color = Colors.palette[4], url = "https://x", lastSync = System.currentTimeMillis())
        app.store.saveCalendar(c)
        data = app.store.applySync("verein", null, listOf(ev("Heimspiel", 4, "15:00", "17:00", loc = "Stadion"), ev("Training", -6, "19:00", "20:30", rrule = "FREQ=WEEKLY;BYDAY=TU,TH"))) { it }
    }

    private fun save(b: Bitmap, name: String) = File("build/screenshots").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } }

    private fun shoot(a: ActivityScenario<*>, name: String) {
        rule.waitForIdle()
        a.onActivity { act ->
            val v = act.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b)); save(b, name)
        }
    }

    private fun widget(views: RemoteViews, w: Int, h: Int, name: String): View {
        val density = app.resources.displayMetrics.density
        val parent = AppWidgetHostView(app)
        val v = views.apply(app, parent)
        parent.addView(v)
        fun layout() {
            parent.measure(View.MeasureSpec.makeMeasureSpec((w * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * density).toInt(), View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        }
        layout(); layout()
        val b = Bitmap.createBitmap(parent.width, parent.height, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(b)); save(b, name)
        return v
    }

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun widgetGross() {
        val v = widget(Widgets.calendar(app, data, 640), 360, 640, "widget_gross")
        val all = texts(v)
        assertTrue(all.contains(monthTitle(YearMonth.now())))
        assertTrue(all.toString(), all.contains("Zahnarzt"))
        assertTrue(v.findViewById<ListView>(R.id.list).adapter.count > 10)
    }

    @Test fun widgetKlein() {
        widget(Widgets.calendar(app, data, 230), 360, 230, "widget_klein")
        widget(Widgets.agenda(app, data), 360, 260, "widget_liste")
    }

    @Test fun widgetDunkelUndBlaettern() {
        RuntimeEnvironment.setQualifiers("+night")
        widget(Widgets.calendar(app, data, 640), 360, 640, "widget_dunkel")
        Widgets.setMonth(app, YearMonth.now().plusMonths(1))
        val v = widget(Widgets.calendar(app, data, 480), 360, 480, "widget_naechster_monat")
        assertTrue(texts(v).contains(monthTitle(YearMonth.now().plusMonths(1))))
    }

    @Test fun schnelleingabe() {
        ActivityScenario.launch<QuickAddActivity>(Nav.quickAdd(app)).use { a ->
            rule.onNode(hasSetTextAction()).performTextInput("Pizza mit Tim übermorgen 19 Uhr @Luigi")
            rule.onNodeWithText("19:00 – 20:00", substring = true).assertExists()
            shoot(a, "schnelleingabe")
            rule.onNodeWithContentDescription("Speichern").performClick()
            rule.waitUntil(5000) { app.store.state.value!!.on(today.plusDays(2)).any { it.event.title == "Pizza mit Tim" } }
            val o = app.store.state.value!!.on(today.plusDays(2)).first { it.event.title == "Pizza mit Tim" }
            assertEquals("Luigi", o.event.location)
            assertEquals(today.plusDays(2).atTime(19, 0), o.start)
            assertEquals(listOf(30), o.event.reminders)
        }
    }

    @Test fun tagesblatt() {
        ActivityScenario.launch<QuickAddActivity>(Nav.day(app, today.plusDays(1))).use { a ->
            rule.onNodeWithText("Zahnarzt").assertExists()
            shoot(a, "tagesblatt")
        }
    }

    private fun main(extra: Intent = Nav.home(app), block: (ActivityScenario<MainActivity>) -> Unit) =
        ActivityScenario.launch<MainActivity>(extra).use { rule.waitForIdle(); block(it) }

    @Test fun ansichten() = main { a ->
        shoot(a, "app_monat")
        for (t in listOf("Woche", "Tag", "Liste")) { rule.onNodeWithText(t).performClick(); shoot(a, "app_${t.lowercase()}") }
        rule.onNodeWithContentDescription("Suchen").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("kino")
        rule.onNodeWithText("Kino mit Anna").assertExists()
        shoot(a, "app_suche")
    }

    @Test fun einstellungen() = main { a ->
        rule.onNodeWithContentDescription("Kalender & Einstellungen").performClick()
        shoot(a, "app_kalender")
    }

    @Test fun bearbeitenAusBenachrichtigung() {
        val o = data.on(today.plusDays(1)).first { it.event.title == "Zahnarzt" }
        main(Nav.openEvent(app, o)) { a ->
            rule.onNodeWithText("Bearbeiten").performClick()
            shoot(a, "app_bearbeiten")
            rule.onNode(hasSetTextAction() and hasText("Zahnarzt")).performTextReplacement("Zahnreinigung")
            rule.onNodeWithText("Speichern").performClick()
            rule.waitUntil(5000) { app.store.state.value!!.on(today.plusDays(1)).any { it.event.title == "Zahnreinigung" } }
            assertFalse(app.store.state.value!!.on(today.plusDays(1)).any { it.event.title == "Zahnarzt" })
        }
    }

    @Test fun serieLoeschenUndRueckgaengig() {
        val o = data.occurrences(today, today.plusDays(14)).first { it.event.title == "Yoga" }
        fun there() = app.store.state.value!!.on(o.firstDay).any { it.event.title == "Yoga" }
        main(Nav.openEvent(app, o)) {
            rule.onNodeWithText("Löschen").performClick()
            rule.onNodeWithText("Nur diesen Termin").performClick()
            rule.waitUntil(5000) { !there() }
            rule.onNodeWithText("Rückgängig").performClick()
            rule.waitUntil(5000) { there() }
        }
    }

    @Test fun mehrOeffnetFormular() {
        val e = QuickEntryHelper.entry("Miete jeden Monat")
        main(Nav.editDraft(app, app.store.state.value!!.local.first().id, e)) { a ->
            rule.onNodeWithText("Jeden Monat").performClick()
            shoot(a, "app_wiederholen_hintergrund")
            rule.onNodeWithText("Jährlich").performClick()
            rule.onNodeWithText("OK").performClick()
            rule.onNodeWithText("Jedes Jahr").assertExists()
        }
    }

    private object QuickEntryHelper {
        fun entry(t: String) = de.hoko.kalender.core.QuickParser(LocalDateTime.now()).parse(t).toEvent(ApplicationProvider.getApplicationContext<App>().store.settings)
    }
}
